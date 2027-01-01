package com.rxdev.automate.darker

import android.content.Context
import android.content.SharedPreferences

data class DarkerConfig(
    val enabled: Boolean = false,
    val paused: Boolean = false,
    val dimPercent: Int = DarkerMath.DEFAULT_DIM_PERCENT,
    val scheduleEnabled: Boolean = false,
    val startHour: Int = 22,
    val startMinute: Int = 0,
    val endHour: Int = 7,
    val endMinute: Int = 0,
    val reattachCount: Int = 0,
    val lastReattachAtMs: Long = 0L,
)

object DarkerMath {
    const val MIN_DIM_PERCENT = 20
    const val MAX_DIM_PERCENT = 80
    const val DEFAULT_DIM_PERCENT = 60
    const val STEP_DIM_PERCENT = 10

    fun clampPercent(percent: Int): Int = percent.coerceIn(MIN_DIM_PERCENT, MAX_DIM_PERCENT)

    fun stepPercent(current: Int, delta: Int): Int = clampPercent(current + delta)

    fun percentToAlpha(percent: Int): Float = (100 - clampPercent(percent)) / 100f

    fun computeSafeWindowAlpha(maxObscuringOpacity: Float): Float {
        val cap = maxObscuringOpacity.coerceIn(0.20f, 1.0f)
        return if (cap >= 0.70f) {
            0.65f
        } else {
            (cap - 0.02f).coerceIn(0.20f, 0.65f)
        }
    }

    fun effectiveAlphaToViewAlpha(effectiveAlpha: Float, windowAlpha: Float): Float =
        if (windowAlpha <= 0.001f) 0f else (effectiveAlpha / windowAlpha).coerceIn(0f, 1f)

    fun formatTime12h(hour24: Int, minute: Int): String {
        val h = hour24.coerceIn(0, 23)
        val m = minute.coerceIn(0, 59)
        val suffix = if (h >= 12) "PM" else "AM"
        val h12 = when {
            h == 0 -> 12
            h > 12 -> h - 12
            else -> h
        }
        return "%d:%02d %s".format(h12, m, suffix)
    }

    fun isWithinSchedule(
        nowHour: Int,
        nowMinute: Int,
        startHour: Int,
        startMinute: Int,
        endHour: Int,
        endMinute: Int,
    ): Boolean {
        val now = nowHour * 60 + nowMinute
        val start = startHour * 60 + startMinute
        val end = endHour * 60 + endMinute
        return if (start == end) {
            false
        } else if (start < end) {
            now in start until end
        } else {
            // Overnight window (e.g. 22:00 -> 07:00)
            now >= start || now < end
        }
    }
}

class DarkerPreferences(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): DarkerConfig = DarkerConfig(
        enabled = prefs.getBoolean(KEY_ENABLED, false),
        paused = prefs.getBoolean(KEY_PAUSED, false),
        dimPercent = DarkerMath.clampPercent(prefs.getInt(KEY_DIM_PERCENT, DarkerMath.DEFAULT_DIM_PERCENT)),
        scheduleEnabled = prefs.getBoolean(KEY_SCHEDULE_ENABLED, false),
        startHour = prefs.getInt(KEY_START_HOUR, 22).coerceIn(0, 23),
        startMinute = prefs.getInt(KEY_START_MINUTE, 0).coerceIn(0, 59),
        endHour = prefs.getInt(KEY_END_HOUR, 7).coerceIn(0, 23),
        endMinute = prefs.getInt(KEY_END_MINUTE, 0).coerceIn(0, 59),
        reattachCount = prefs.getInt(KEY_REATTACH_COUNT, 0),
        lastReattachAtMs = prefs.getLong(KEY_LAST_REATTACH_MS, 0L),
    )

    fun update(transform: (DarkerConfig) -> DarkerConfig): DarkerConfig {
        val next = transform(load()).let { it.copy(dimPercent = DarkerMath.clampPercent(it.dimPercent)) }
        prefs.edit()
            .putBoolean(KEY_ENABLED, next.enabled)
            .putBoolean(KEY_PAUSED, next.paused)
            .putInt(KEY_DIM_PERCENT, next.dimPercent)
            .putBoolean(KEY_SCHEDULE_ENABLED, next.scheduleEnabled)
            .putInt(KEY_START_HOUR, next.startHour.coerceIn(0, 23))
            .putInt(KEY_START_MINUTE, next.startMinute.coerceIn(0, 59))
            .putInt(KEY_END_HOUR, next.endHour.coerceIn(0, 23))
            .putInt(KEY_END_MINUTE, next.endMinute.coerceIn(0, 59))
            .putInt(KEY_REATTACH_COUNT, next.reattachCount)
            .putLong(KEY_LAST_REATTACH_MS, next.lastReattachAtMs)
            .apply()
        return next
    }

    fun recordReattach(nowMs: Long = System.currentTimeMillis()): DarkerConfig =
        update { it.copy(reattachCount = it.reattachCount + 1, lastReattachAtMs = nowMs) }

    companion object {
        private const val PREFS_NAME = "rxdev_darker_prefs"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_PAUSED = "paused"
        private const val KEY_DIM_PERCENT = "dim_percent"
        private const val KEY_SCHEDULE_ENABLED = "schedule_enabled"
        private const val KEY_START_HOUR = "start_hour"
        private const val KEY_START_MINUTE = "start_minute"
        private const val KEY_END_HOUR = "end_hour"
        private const val KEY_END_MINUTE = "end_minute"
        private const val KEY_REATTACH_COUNT = "reattach_count"
        private const val KEY_LAST_REATTACH_MS = "last_reattach_ms"
    }
}
