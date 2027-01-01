package com.rxdev.automate.darker

import android.content.ComponentName
import android.content.Context
import android.service.quicksettings.TileService
import android.util.Log
import com.rxdev.automate.system.HyperOsHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class DarkerStatus {
    OFF,
    ACTIVE,
    PAUSED,
    NEEDS_OVERLAY_PERMISSION,
}

data class DarkerUiState(
    val config: DarkerConfig = DarkerConfig(),
    val canDrawOverlays: Boolean = false,
    val hasNotificationPermission: Boolean = true,
    val batteryUnrestricted: Boolean = false,
    val status: DarkerStatus = DarkerStatus.OFF,
    val statusNote: String? = null,
)

/**
 * Single source of truth coordinating Darker settings, standalone overlay service,
 * smooth fades, ongoing notification actions, Quick Settings tile, and schedule alarms.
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
        if (enabled && !HyperOsHelper.canDrawOverlays(appContext)) {
            val current = prefs.update { it.copy(enabled = false, paused = false) }
            _uiState.value = buildUiState(current, "Enable Display Over Other Apps first")
            requestTileUpdate()
            return current
        }

        val next = prefs.update { it.copy(enabled = enabled, paused = false) }
        val note = if (enabled) {
            "Active (${next.dimPercent}% filter)"
        } else {
            "Screen dimmer off"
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
        val note = if (paused) "Paused (${next.dimPercent}%)" else "Active (${next.dimPercent}% filter)"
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
            return
        }
        if (HyperOsHelper.canDrawOverlays(appContext)) {
            DarkerOverlayService.applyState(appContext, cfg.dimPercent, cfg.paused, animate)
        } else {
            Log.w(TAG, "Darker enabled but Display Over Other Apps permission is missing")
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

    private fun resolveStatus(cfg: DarkerConfig, canOverlay: Boolean): DarkerStatus = when {
        !canOverlay -> DarkerStatus.NEEDS_OVERLAY_PERMISSION
        !cfg.enabled -> DarkerStatus.OFF
        cfg.paused -> DarkerStatus.PAUSED
        else -> DarkerStatus.ACTIVE
    }

    private fun buildUiState(cfg: DarkerConfig, note: String?): DarkerUiState {
        val canOverlay = HyperOsHelper.canDrawOverlays(appContext)
        return DarkerUiState(
            config = cfg,
            canDrawOverlays = canOverlay,
            hasNotificationPermission = HyperOsHelper.hasNotificationPermission(appContext),
            batteryUnrestricted = HyperOsHelper.isIgnoringBatteryOptimizations(appContext),
            status = resolveStatus(cfg, canOverlay),
            statusNote = note,
        )
    }

    companion object {
        private const val TAG = "DarkerController"
    }
}
