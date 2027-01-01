package com.rxdev.automate.darker

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.rxdev.automate.AutomateApplication
import java.util.Calendar

/**
 * Handles BOOT_COMPLETED / MY_PACKAGE_REPLACED restoration and optional bedtime
 * auto-enable / morning auto-disable schedule alarms for Darker.
 */
class DarkerScheduleReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val appCtx = context.applicationContext
        val app = appCtx as? AutomateApplication
        val prefs = DarkerPreferences(appCtx)
        val cfg = prefs.load()

        when (action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            -> {
                if (cfg.scheduleEnabled) {
                    val cal = Calendar.getInstance()
                    val inside = DarkerMath.isWithinSchedule(
                        cal.get(Calendar.HOUR_OF_DAY),
                        cal.get(Calendar.MINUTE),
                        cfg.startHour,
                        cfg.startMinute,
                        cfg.endHour,
                        cfg.endMinute,
                    )
                    if (inside != cfg.enabled) {
                        app?.darkerController?.setEnabled(inside) ?: prefs.update { it.copy(enabled = inside) }
                    }
                    scheduleNextAlarms(appCtx, cfg)
                }
                val latest = prefs.load()
                if (latest.enabled) {
                    app?.darkerController?.applyCurrentState()
                        ?: DarkerOverlayService.applyState(appCtx, latest.dimPercent, latest.paused, animate = true)
                }
            }

            ACTION_SCHEDULE_START -> {
                if (!cfg.scheduleEnabled) return
                Log.i(TAG, "Schedule start fired — enabling Darker (${cfg.dimPercent}%)")
                app?.darkerController?.setEnabled(true) ?: run {
                    prefs.update { it.copy(enabled = true, paused = false) }
                    DarkerOverlayService.applyState(appCtx, cfg.dimPercent, paused = false, animate = true)
                }
                scheduleNextAlarms(appCtx, prefs.load())
            }

            ACTION_SCHEDULE_STOP -> {
                if (!cfg.scheduleEnabled) return
                Log.i(TAG, "Schedule stop fired — disabling Darker")
                app?.darkerController?.setEnabled(false) ?: run {
                    prefs.update { it.copy(enabled = false, paused = false) }
                    DarkerOverlayService.fadeOutAndStop(appCtx)
                }
                scheduleNextAlarms(appCtx, prefs.load())
            }
        }
    }

    companion object {
        private const val TAG = "DarkerSchedule"
        const val ACTION_SCHEDULE_START = "com.rxdev.automate.action.DARKER_SCHEDULE_START"
        const val ACTION_SCHEDULE_STOP = "com.rxdev.automate.action.DARKER_SCHEDULE_STOP"
        private const val REQ_START = 7201
        private const val REQ_STOP = 7202

        fun scheduleNextAlarms(context: Context, cfg: DarkerConfig) {
            val am = context.getSystemService(AlarmManager::class.java) ?: return
            scheduleOne(context, am, ACTION_SCHEDULE_START, REQ_START, cfg.startHour, cfg.startMinute)
            scheduleOne(context, am, ACTION_SCHEDULE_STOP, REQ_STOP, cfg.endHour, cfg.endMinute)
        }

        fun cancelAlarms(context: Context) {
            val am = context.getSystemService(AlarmManager::class.java) ?: return
            am.cancel(buildPendingIntent(context, ACTION_SCHEDULE_START, REQ_START))
            am.cancel(buildPendingIntent(context, ACTION_SCHEDULE_STOP, REQ_STOP))
        }

        private fun scheduleOne(
            context: Context,
            am: AlarmManager,
            action: String,
            requestCode: Int,
            hour: Int,
            minute: Int,
        ) {
            val triggerAt = nextOccurrenceMs(hour, minute)
            val pi = buildPendingIntent(context, action, requestCode)
            val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
            runCatching {
                if (canExact) {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                } else {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                }
            }.onFailure { err ->
                Log.w(TAG, "Failed to schedule alarm $action: ${err.message}")
            }
        }

        private fun nextOccurrenceMs(hour: Int, minute: Int): Long {
            val cal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
                set(Calendar.MINUTE, minute.coerceIn(0, 59))
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                if (timeInMillis <= System.currentTimeMillis() + 1_000L) {
                    add(Calendar.DAY_OF_YEAR, 1)
                }
            }
            return cal.timeInMillis
        }

        private fun buildPendingIntent(context: Context, action: String, requestCode: Int): PendingIntent {
            val intent = Intent(context, DarkerScheduleReceiver::class.java).setAction(action)
            return PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }
}
