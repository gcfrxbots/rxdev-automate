package com.rxdev.automate.darker

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.quicksettings.TileService
import android.util.Log
import com.rxdev.automate.system.HyperOsHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class DarkerActiveBackend {
    NONE,
    ACCESSIBILITY_FULL,
    OVERLAY_FALLBACK,
    NEEDS_PERMISSION,
}

data class DarkerUiState(
    val config: DarkerConfig = DarkerConfig(),
    val accessibilityEnabledInSettings: Boolean = false,
    val accessibilityServiceConnected: Boolean = false,
    val canDrawOverlays: Boolean = false,
    val batteryUnrestricted: Boolean = false,
    val activeBackend: DarkerActiveBackend = DarkerActiveBackend.NONE,
    val statusNote: String? = null,
)

/**
 * Single source of truth coordinating Darker settings, active overlay backend selection,
 * Quick Settings tile refreshes, self-healing re-attach, and schedule alarms.
 */
class DarkerDimmerController(
    context: Context,
    private val prefs: DarkerPreferences,
) {
    private val appContext = context.applicationContext

    private val _uiState = MutableStateFlow(buildUiState(prefs.load(), null))
    val uiState: StateFlow<DarkerUiState> = _uiState.asStateFlow()

    fun refreshState() {
        val cfg = prefs.load()
        _uiState.value = buildUiState(cfg, _uiState.value.statusNote)
        requestTileUpdate()
    }

    fun setEnabled(enabled: Boolean): DarkerConfig {
        val next = prefs.update { it.copy(enabled = enabled) }
        val backend = resolveBackend(next.enabled)
        val note = when {
            !enabled -> "Screen dimmer off"
            backend == DarkerActiveBackend.ACCESSIBILITY_FULL -> "Active (full screen incl. bars)"
            backend == DarkerActiveBackend.OVERLAY_FALLBACK -> "Active (standard overlay)"
            else -> "Enable Accessibility or Display Over Other Apps to dim screen"
        }
        _uiState.value = buildUiState(next, note)
        applyToServices(next)
        requestTileUpdate()
        return next
    }

    fun toggle(): DarkerConfig {
        val cur = prefs.load()
        return setEnabled(!cur.enabled)
    }

    fun setDimPercent(percent: Int): DarkerConfig {
        val clamped = DarkerMath.clampPercent(percent)
        val next = prefs.update { it.copy(dimPercent = clamped) }
        _uiState.value = buildUiState(next, _uiState.value.statusNote)
        if (next.enabled) {
            DarkerAccessibilityService.updateIntensity(clamped)
            DarkerOverlayService.updateIntensity(appContext, clamped)
        }
        requestTileUpdate()
        return next
    }

    fun updateSchedule(
        enabled: Boolean? = null,
        startHour: Int? = null,
        startMinute: Int? = null,
        endHour: Int? = null,
        endMinute: Int? = null,
    ): DarkerConfig {
        val next = prefs.update { cur ->
            cur.copy(
                scheduleEnabled = enabled ?: cur.scheduleEnabled,
                startHour = startHour ?: cur.startHour,
                startMinute = startMinute ?: cur.startMinute,
                endHour = endHour ?: cur.endHour,
                endMinute = endMinute ?: cur.endMinute,
            )
        }
        if (next.scheduleEnabled) {
            DarkerScheduleReceiver.scheduleNextAlarms(appContext, next)
        } else {
            DarkerScheduleReceiver.cancelAlarms(appContext)
        }
        _uiState.value = buildUiState(
            next,
            if (next.scheduleEnabled) {
                "Schedule set: ${DarkerMath.formatTime12h(next.startHour, next.startMinute)} to ${DarkerMath.formatTime12h(next.endHour, next.endMinute)}"
            } else {
                "Schedule disabled"
            },
        )
        return next
    }

    fun onServiceStateChanged() {
        val cfg = prefs.load()
        applyToServices(cfg)
        _uiState.value = buildUiState(cfg, _uiState.value.statusNote)
        requestTileUpdate()
    }

    fun notifyReattached() {
        val updated = prefs.recordReattach()
        _uiState.update { buildUiState(updated, it.statusNote) }
    }

    fun applyCurrentState() {
        val cfg = prefs.load()
        applyToServices(cfg)
        if (cfg.scheduleEnabled) {
            DarkerScheduleReceiver.scheduleNextAlarms(appContext, cfg)
        }
        _uiState.value = buildUiState(cfg, null)
        requestTileUpdate()
    }

    fun applyToServices(cfg: DarkerConfig) {
        val a11yConnected = DarkerAccessibilityService.isConnected.value
        val canOverlay = HyperOsHelper.canDrawOverlays(appContext)

        if (!cfg.enabled) {
            DarkerAccessibilityService.hideOverlay()
            DarkerOverlayService.stop(appContext)
            return
        }

        if (a11yConnected) {
            // Accessibility overlay covers status bar, gesture bar, notifications, and lock screen.
            DarkerAccessibilityService.showOrUpdate(cfg.dimPercent)
            // Keep lightweight FGS sentinel running so HyperOS won't silently kill our process overnight.
            DarkerOverlayService.startSentinel(appContext, cfg.dimPercent)
        } else if (canOverlay) {
            DarkerOverlayService.startOverlayFallback(appContext, cfg.dimPercent)
        } else {
            Log.w(TAG, "Darker enabled but neither Accessibility nor Overlay permission is active")
            DarkerOverlayService.stop(appContext)
        }
    }

    fun requestTileUpdate() {
        runCatching {
            TileService.requestListeningState(
                appContext,
                ComponentName(appContext, DarkerTileService::class.java),
            )
        }
    }

    fun isAccessibilityEnabledInSettings(): Boolean {
        val flat = Settings.Secure.getString(
            appContext.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false
        val target = ComponentName(appContext, DarkerAccessibilityService::class.java).flattenToString()
        return flat.split(':').any { it.equals(target, ignoreCase = true) }
    }

    private fun resolveBackend(enabled: Boolean): DarkerActiveBackend {
        if (!enabled) return DarkerActiveBackend.NONE
        return when {
            DarkerAccessibilityService.isConnected.value -> DarkerActiveBackend.ACCESSIBILITY_FULL
            HyperOsHelper.canDrawOverlays(appContext) -> DarkerActiveBackend.OVERLAY_FALLBACK
            else -> DarkerActiveBackend.NEEDS_PERMISSION
        }
    }

    private fun buildUiState(cfg: DarkerConfig, note: String?): DarkerUiState {
        return DarkerUiState(
            config = cfg,
            accessibilityEnabledInSettings = isAccessibilityEnabledInSettings(),
            accessibilityServiceConnected = DarkerAccessibilityService.isConnected.value,
            canDrawOverlays = HyperOsHelper.canDrawOverlays(appContext),
            batteryUnrestricted = HyperOsHelper.isIgnoringBatteryOptimizations(appContext),
            activeBackend = resolveBackend(cfg.enabled),
            statusNote = note,
        )
    }

    companion object {
        private const val TAG = "DarkerController"
    }
}
