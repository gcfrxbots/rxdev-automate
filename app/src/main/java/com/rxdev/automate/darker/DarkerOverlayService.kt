package com.rxdev.automate.darker

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.rxdev.automate.AutomateApplication
import com.rxdev.automate.R
import com.rxdev.automate.system.HyperOsHelper
import com.rxdev.automate.ui.MainActivity

/**
 * START_STICKY foreground service serving two roles:
 * 1. Fallback TYPE_APPLICATION_OVERLAY dimmer when Accessibility Service isn't enabled.
 * 2. Lightweight self-healing sentinel when Accessibility Service IS enabled, nudging it
 *    to re-attach after screen wakes/unlocks so HyperOS 4 never leaves Darker stuck off.
 */
class DarkerOverlayService : Service() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var fallbackView: View? = null
    private var receiverRegistered = false

    private val healReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            val action = intent?.action ?: return
            if (action == Intent.ACTION_SCREEN_ON || action == Intent.ACTION_USER_PRESENT) {
                val cfg = DarkerPreferences(context).load()
                if (!cfg.enabled) return
                if (DarkerAccessibilityService.isConnected.value) {
                    removeFallbackView()
                    DarkerAccessibilityService.verifyAttachedNow()
                } else if (HyperOsHelper.canDrawOverlays(context)) {
                    showOrUpdateFallback(cfg.dimPercent)
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureNotificationChannel()
        val action = intent?.action ?: ACTION_SENTINEL
        val dimPercent = DarkerMath.clampPercent(
            intent?.getIntExtra(EXTRA_DIM_PERCENT, DarkerPreferences(this).load().dimPercent)
                ?: DarkerPreferences(this).load().dimPercent,
        )

        val notification = buildNotification(dimPercent)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceCompat.startForeground(
                    this,
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Unable to promote DarkerOverlayService: ${t.message}")
            stopSelf()
            return START_NOT_STICKY
        }

        when (action) {
            ACTION_STOP -> {
                removeFallbackView()
                unregisterHealReceiver()
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_SENTINEL -> {
                registerHealReceiver()
                removeFallbackView()
                DarkerAccessibilityService.verifyAttachedNow()
            }
            ACTION_FALLBACK_OVERLAY -> {
                registerHealReceiver()
                if (DarkerAccessibilityService.isConnected.value) {
                    removeFallbackView()
                    DarkerAccessibilityService.showOrUpdate(dimPercent)
                } else if (HyperOsHelper.canDrawOverlays(this)) {
                    showOrUpdateFallback(dimPercent)
                }
            }
            ACTION_UPDATE_INTENSITY -> {
                if (!DarkerAccessibilityService.isConnected.value && fallbackView != null) {
                    fallbackView?.alpha = DarkerMath.percentToAlpha(dimPercent)
                }
                val nm = getSystemService(NotificationManager::class.java)
                runCatching { nm?.notify(NOTIFICATION_ID, buildNotification(dimPercent)) }
            }
        }

        return START_STICKY
    }

    override fun onDestroy() {
        removeFallbackView()
        unregisterHealReceiver()
        super.onDestroy()
    }

    private fun showOrUpdateFallback(dimPercent: Int) {
        mainHandler.post {
            val wm = windowManager ?: getSystemService(WindowManager::class.java).also { windowManager = it } ?: return@post
            val alpha = DarkerMath.percentToAlpha(dimPercent)
            val existing = fallbackView
            if (existing != null && existing.isAttachedToWindow) {
                existing.alpha = alpha
                return@post
            }
            removeFallbackView()
            val view = View(this).apply {
                setBackgroundColor(Color.BLACK)
                this.alpha = alpha
            }
            @Suppress("DEPRECATION")
            val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS

            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                flags,
                PixelFormat.TRANSLUCENT,
            ).apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }

            runCatching {
                wm.addView(view, lp)
                fallbackView = view
            }.onFailure { err ->
                Log.w(TAG, "Failed to add fallback overlay: ${err.message}")
            }
        }
    }

    private fun removeFallbackView() {
        val view = fallbackView ?: return
        fallbackView = null
        runCatching { windowManager?.removeViewImmediate(view) }
    }

    private fun registerHealReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        runCatching {
            ContextCompat.registerReceiver(this, healReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
            receiverRegistered = true
        }
    }

    private fun unregisterHealReceiver() {
        if (!receiverRegistered) return
        runCatching { unregisterReceiver(healReceiver) }
        receiverRegistered = false
    }

    private fun ensureNotificationChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Darker Screen Dimmer",
                NotificationManager.IMPORTANCE_MIN,
            ).apply {
                description = "Keeps the Darker screen filter active and self-healing overnight"
                setShowBadge(false)
                enableLights(false)
                enableVibration(false)
            }
            nm.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(dimPercent: Int): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_OPEN_AUTOMATION, MainActivity.AUTOMATION_DARKER)
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_darker)
            .setContentTitle("Darker active (${dimPercent}%)")
            .setContentText("Tap to adjust brightness filter")
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()
    }

    companion object {
        private const val TAG = "DarkerOverlaySvc"
        private const val CHANNEL_ID = "rxdev_darker_channel"
        private const val NOTIFICATION_ID = 7101

        const val ACTION_SENTINEL = "com.rxdev.automate.action.DARKER_SENTINEL"
        const val ACTION_FALLBACK_OVERLAY = "com.rxdev.automate.action.DARKER_FALLBACK"
        const val ACTION_UPDATE_INTENSITY = "com.rxdev.automate.action.DARKER_UPDATE_INTENSITY"
        const val ACTION_STOP = "com.rxdev.automate.action.DARKER_STOP"
        const val EXTRA_DIM_PERCENT = "dim_percent"

        fun startSentinel(context: Context, dimPercent: Int) {
            startSafe(context, ACTION_SENTINEL, dimPercent)
        }

        fun startOverlayFallback(context: Context, dimPercent: Int) {
            startSafe(context, ACTION_FALLBACK_OVERLAY, dimPercent)
        }

        fun updateIntensity(context: Context, dimPercent: Int) {
            val cfg = DarkerPreferences(context).load()
            if (!cfg.enabled) return
            startSafe(context, ACTION_UPDATE_INTENSITY, dimPercent)
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, DarkerOverlayService::class.java))
            }
        }

        private fun startSafe(context: Context, action: String, dimPercent: Int) {
            runCatching {
                val intent = Intent(context, DarkerOverlayService::class.java).apply {
                    this.action = action
                    putExtra(EXTRA_DIM_PERCENT, dimPercent)
                }
                ContextCompat.startForegroundService(context, intent)
            }.onFailure { err ->
                Log.w(TAG, "Unable to start DarkerOverlayService ($action): ${err.message}")
            }
        }
    }
}
