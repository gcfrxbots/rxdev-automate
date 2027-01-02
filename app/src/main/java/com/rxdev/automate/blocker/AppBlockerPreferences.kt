package com.rxdev.automate.blocker

import android.content.Context
import android.content.SharedPreferences
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Serializable
enum class RelockMode {
    EVERY_EXIT,
    TIMED_SESSION,
}

@Serializable
data class AppBlockerConfig(
    val enabled: Boolean = false,
    val blockedPackages: Set<String> = emptySet(),
    val pauseSeconds: Int = AppBlockerMath.DEFAULT_PAUSE_SECONDS,
    val progressiveExtraSeconds: Int = 0,
    val relockMode: RelockMode = RelockMode.EVERY_EXIT,
    val sessionMinutes: Int = 5,
    val statsDayKey: String = "",
    val opensToday: Map<String, Int> = emptyMap(),
    val timeSpentMsToday: Map<String, Long> = emptyMap(),
    val resistedToday: Int = 0,
) {
    val totalBlockedToday: Int
        get() = opensToday.values.sum()
}

object AppBlockerMath {
    const val MIN_PAUSE_SECONDS = 3
    const val MAX_PAUSE_SECONDS = 60
    const val DEFAULT_PAUSE_SECONDS = 8

    fun clampPauseSeconds(seconds: Int): Int = seconds.coerceIn(MIN_PAUSE_SECONDS, MAX_PAUSE_SECONDS)

    fun effectivePauseSeconds(config: AppBlockerConfig, packageName: String): Int {
        val base = clampPauseSeconds(config.pauseSeconds)
        val opens = config.opensToday[packageName] ?: 0
        val extra = if (config.progressiveExtraSeconds > 0) opens * config.progressiveExtraSeconds else 0
        return (base + extra).coerceIn(MIN_PAUSE_SECONDS, 120)
    }

    fun dayKey(nowMs: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMs))

    /**
     * Single smooth breathing tide synced to the countdown timer progress (`0f..1f`).
     * Uses quintic smootherstep (C^2 continuous) so the tide accelerates gently from the bottom,
     * slows to a calm pause across the top crest (`0.44..0.56`), and settles cleanly back to `0f`
     * at the end of the timer.
     */
    fun computeBreathTide(progress: Float): Float {
        if (progress <= 0f || progress >= 1f) return 0f
        return when {
            progress < 0.44f -> smootherstep(progress / 0.44f)
            progress <= 0.56f -> 1f
            else -> 1f - smootherstep((progress - 0.56f) / 0.44f)
        }
    }

    private fun smootherstep(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return x * x * x * (x * (x * 6f - 15f) + 10f)
    }

    fun formatAttemptsLabel(opensToday: Int, appLabel: String): String {
        val safe = opensToday.coerceAtLeast(1)
        val unit = if (safe == 1) "attempt" else "attempts"
        return "$safe $unit to open $appLabel today"
    }

    fun formatTimeSpentLabel(durationMs: Long, appLabel: String): String {
        val clamped = durationMs.coerceAtLeast(0L)
        if (clamped == 0L) return "0 minutes spent on $appLabel today"
        if (clamped < 60_000L) return "Less than 1 minute spent on $appLabel today"
        val totalMinutes = clamped / 60_000L
        if (totalMinutes < 60L) {
            val unit = if (totalMinutes == 1L) "minute" else "minutes"
            return "$totalMinutes $unit spent on $appLabel today"
        }
        val hours = totalMinutes / 60L
        val mins = totalMinutes % 60L
        val hUnit = if (hours == 1L) "hour" else "hours"
        if (mins == 0L) return "$hours $hUnit spent on $appLabel today"
        val mUnit = if (mins == 1L) "minute" else "minutes"
        return "$hours $hUnit $mins $mUnit spent on $appLabel today"
    }
}

class AppBlockerPreferences(context: Context) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(nowMs: Long = System.currentTimeMillis()): AppBlockerConfig {
        val raw = prefs.getString(KEY_CONFIG_JSON, null)
        val loaded = if (raw.isNullOrBlank()) {
            AppBlockerConfig(statsDayKey = AppBlockerMath.dayKey(nowMs))
        } else {
            runCatching { json.decodeFromString<AppBlockerConfig>(raw) }
                .getOrDefault(AppBlockerConfig(statsDayKey = AppBlockerMath.dayKey(nowMs)))
        }
        val today = AppBlockerMath.dayKey(nowMs)
        return if (loaded.statsDayKey != today) {
            loaded.copy(
                statsDayKey = today,
                opensToday = emptyMap(),
                timeSpentMsToday = emptyMap(),
                resistedToday = 0,
            ).also { save(it) }
        } else {
            loaded.copy(pauseSeconds = AppBlockerMath.clampPauseSeconds(loaded.pauseSeconds))
        }
    }

    fun update(nowMs: Long = System.currentTimeMillis(), transform: (AppBlockerConfig) -> AppBlockerConfig): AppBlockerConfig {
        val next = transform(load(nowMs)).let {
            it.copy(
                pauseSeconds = AppBlockerMath.clampPauseSeconds(it.pauseSeconds),
                statsDayKey = AppBlockerMath.dayKey(nowMs),
            )
        }
        save(next)
        return next
    }

    private fun save(config: AppBlockerConfig) {
        prefs.edit().putString(KEY_CONFIG_JSON, json.encodeToString(config)).apply()
    }

    companion object {
        private const val PREFS_NAME = "rxdev_app_blocker_prefs"
        private const val KEY_CONFIG_JSON = "config_json"
    }
}
