package com.rxdev.automate.darker

import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.quicksettings.TileService
import android.util.Log
import com.rxdev.automate.system.HyperOsHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class DarkerStatus {
    OFF,
    ACTIVE_FULL_SCREEN,
    ACTIVE_STANDARD_OVERLAY,
    PAUSED,
    NEEDS_PERMISSION,
}

data class DarkerUiState(
    val config: DarkerConfig = DarkerConfig(),
    val accessibilityEnabledInSettings: Boolean = false,
    val accessibilityServiceConnected: Boolean = false,
    val canDrawOverlays: Boolean = false,
    val hasNotificationPermission: Boolean = true,
    val hasAutoRebindPermission: Boolean = false,
    val batteryUnrestricted: Boolean = false,
    val status: DarkerStatus = DarkerStatus.OFF,
    val statusNote: String? = null,
) {
    val accessibilityNeedsRebind: Boolean
        get() = accessibilityEnabledInSettings && !accessibilityServiceConnected
}

/**
 * Single source of truth coordinating Darker settings, dual-engine overlay backend
 * (TYPE_ACCESSIBILITY_OVERLAY with fitInsetsTypes = 0 for lock screen/bars/shade, plus
 * TYPE_APPLICATION_OVERLAY instant fallback), smooth fades, ongoing notification controls,
 * Quick Settings tile, and schedule alarms.
 */
class DarkerDimmerController(
    context: Context,
    private val prefs: DarkerPreferences,
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _uiState = MutableStateFlow(buildUiState(prefs.load(), null))
    val uiState: StateFlow<DarkerUiState> = _uiState.asStateFlow()

    fun refreshState() {
        val cfg = prefs.load()
        _uiState.value = buildUiState(cfg, _uiState.value.statusNote)
        requestTileUpdate()
    }

    fun setEnabled(enabled: Boolean): DarkerConfig {
        if (enabled && !DarkerAccessibilityService.isConnected.value && isAccessibilityEnabledInSettings()) {
            DarkerAccessibilityRebinder.tryAutoRebind(appContext, mainHandler)
        }
        val hasEngine = DarkerAccessibilityService.isConnected.value || HyperOsHelper.canDrawOverlays(appContext)
        if (enabled && !hasEngine) {
            val current = prefs.update { it.copy(enabled = false, paused = false) }
            _uiState.value = buildUiState(current, "Enable Accessibility or Display Over Other Apps first")
            requestTileUpdate()
            return current
        }

        val next = prefs.update { it.copy(enabled = enabled, paused = false) }
        val status = resolveStatus(next, DarkerAccessibilityService.isConnected.value, HyperOsHelper.canDrawOverlays(appContext))
        val note = when (status) {
            DarkerStatus.ACTIVE_FULL_SCREEN -> "Fading to ${next.dimPercent}% visible (full screen incl. lock screen & bars)"
            DarkerStatus.ACTIVE_STANDARD_OVERLAY -> "Fading to ${next.dimPercent}% visible (standard overlay)"
            DarkerStatus.OFF -> "Screen dimmer fading off"
            else -> null
        }
        _uiState.value = buildUiState(next, note)
        applyToServices(next, animate = true)
        requestTileUpdate()
        return next
    }

    fun setPaused(paused: Boolean): DarkerConfig {
        val cur = prefs.load()
        if (!cur.enabled) return cur
        val next = prefs.update { it.copy(paused = paused) }
        val note = if (paused) "Paused (${next.dimPercent}% visible)" else "Resuming to ${next.dimPercent}% visible"
        _uiState.value = buildUiState(next, note)
        applyToServices(next, animate = true)
        requestTileUpdate()
        return next
    }

    fun togglePause(): DarkerConfig {
        val cur = prefs.load()
        if (!cur.enabled) return cur
        return setPaused(!cur.paused)
    }

    fun toggle(): DarkerConfig {
        val cur = prefs.load()
        return if (cur.enabled && cur.paused) {
            setPaused(false)
        } else {
            setEnabled(!cur.enabled)
        }
    }

    fun setDimPercent(percent: Int, animate: Boolean = false): DarkerConfig {
        val clamped = DarkerMath.clampPercent(percent)
        val next = prefs.update { it.copy(dimPercent = clamped) }
        _uiState.value = buildUiState(next, _uiState.value.statusNote)
        if (next.enabled) {
            DarkerOverlayService.applyState(
                context = appContext,
                dimPercent = next.dimPercent,
                paused = next.paused,
                animate = animate && !next.paused,
            )
        }
        requestTileUpdate()
        return next
    }

    fun adjustDimPercent(delta: Int): DarkerConfig {
        val cur = prefs.load()
        val nextPct = DarkerMath.stepPercent(cur.dimPercent, delta)
        return setDimPercent(nextPct, animate = true)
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
        if (cfg.enabled && !DarkerAccessibilityService.isConnected.value && isAccessibilityEnabledInSettings()) {
            DarkerAccessibilityRebinder.tryAutoRebind(appContext, mainHandler)
        }
        // When Accessibility connects while Darker is active, upgrade immediately (no competing fade)
        // and refresh the notification subtitle so any degraded warning clears.
        applyToServices(cfg, animate = false)
        _uiState.value = buildUiState(cfg, _uiState.value.statusNote)
        requestTileUpdate()
    }

    fun notifyReattached() {
        val updated = prefs.recordReattach()
        _uiState.update { buildUiState(updated, it.statusNote) }
    }

    fun applyCurrentState() {
        val cfg = prefs.load()
        applyToServices(cfg, animate = true)
        if (cfg.scheduleEnabled) {
            DarkerScheduleReceiver.scheduleNextAlarms(appContext, cfg)
        }
        _uiState.value = buildUiState(cfg, null)
        requestTileUpdate()
    }

    fun applyToServices(cfg: DarkerConfig, animate: Boolean = true) {
        if (!cfg.enabled) {
            DarkerOverlayService.fadeOutAndStop(appContext)
            if (!DarkerOverlayService.isRunning) {
                DarkerAccessibilityService.fadeOutAndHide(onComplete = null)
            }
            return
        }
        val a11yConnected = DarkerAccessibilityService.isConnected.value
        val canOverlay = HyperOsHelper.canDrawOverlays(appContext)
        if (a11yConnected || canOverlay) {
            DarkerOverlayService.applyState(appContext, cfg.dimPercent, cfg.paused, animate)
        } else {
            Log.w(TAG, "Darker enabled but neither Accessibility nor Overlay permission is active")
            DarkerOverlayService.fadeOutAndStop(appContext)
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

    private fun resolveStatus(
        cfg: DarkerConfig,
        a11yConnected: Boolean,
        canOverlay: Boolean,
    ): DarkerStatus = when {
        !a11yConnected && !canOverlay -> DarkerStatus.NEEDS_PERMISSION
        !cfg.enabled -> DarkerStatus.OFF
        cfg.paused -> DarkerStatus.PAUSED
        a11yConnected -> DarkerStatus.ACTIVE_FULL_SCREEN
        else -> DarkerStatus.ACTIVE_STANDARD_OVERLAY
    }

    private fun buildUiState(cfg: DarkerConfig, note: String?): DarkerUiState {
        val a11yConnected = DarkerAccessibilityService.isConnected.value
        val canOverlay = HyperOsHelper.canDrawOverlays(appContext)
        return DarkerUiState(
            config = cfg,
            accessibilityEnabledInSettings = isAccessibilityEnabledInSettings(),
            accessibilityServiceConnected = a11yConnected,
            canDrawOverlays = canOverlay,
            hasNotificationPermission = HyperOsHelper.hasNotificationPermission(appContext),
            hasAutoRebindPermission = DarkerAccessibilityRebinder.hasWriteSecureSettings(appContext),
            batteryUnrestricted = HyperOsHelper.isIgnoringBatteryOptimizations(appContext),
            status = resolveStatus(cfg, a11yConnected, canOverlay),
            statusNote = note,
        )
    }

    companion object {
        private const val TAG = "DarkerController"
    }
}
