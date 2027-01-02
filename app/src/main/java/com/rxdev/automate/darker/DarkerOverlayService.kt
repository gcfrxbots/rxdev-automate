package com.rxdev.automate.darker

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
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
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.input.InputManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.rxdev.automate.AutomateApplication
import com.rxdev.automate.R
import com.rxdev.automate.system.HyperOsHelper
import com.rxdev.automate.ui.MainActivity
import kotlin.math.abs

/**
 * Standalone screen dimmer overlay service using TYPE_APPLICATION_OVERLAY (no Accessibility Service).
 *
 * Keeps LayoutParams.alpha strictly below InputManager.maximumObscuringOpacityForTouch on Android 12+
 * so touches always pass through safely, while driving all smooth fades on RenderThread via View.alpha.
 */
class DarkerOverlayService : Service() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var overlayView: View? = null
    private var currentEffectiveAlpha: Float = 0f
    private var windowAlpha: Float = DEFAULT_SAFE_WINDOW_ALPHA
    private var fadeAnimator: ValueAnimator? = null
    private var pendingStopAfterFade: Boolean = false
    private var receiverRegistered: Boolean = false
    private var fallbackRetryRunnable: Runnable? = null

    private val healReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            val action = intent?.action ?: return
            if (action == Intent.ACTION_SCREEN_ON || action == Intent.ACTION_USER_PRESENT) {
                mainHandler.post {
                    val cfg = DarkerPreferences(this@DarkerOverlayService).load()
                    if (!cfg.enabled || cfg.paused) return@post
                    if (DarkerAccessibilityService.isConnected.value) {
                        cancelFade()
                        removeOverlayViewImmediate()
                        DarkerAccessibilityService.verifyAttachedNow()
                        return@post
                    }
                    if (!HyperOsHelper.canDrawOverlays(this@DarkerOverlayService)) return@post
                    val view = overlayView
                    if (view == null || !view.isAttachedToWindow) {
                        ensureOverlayAttached(initialEffectiveAlpha = 0f)
                        animateToEffectiveAlpha(
                            target = DarkerMath.percentToAlpha(cfg.dimPercent),
                            durationMs = FADE_IN_DURATION_MS,
                        )
                        (application as? AutomateApplication)?.darkerController?.notifyReattached()
                        Log.i(TAG, "Self-healed Darker fallback overlay (${cfg.dimPercent}%)")
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        windowManager = getSystemService(WindowManager::class.java)
        windowAlpha = computeCurrentSafeWindowAlpha()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureNotificationChannel()
        val cfg = DarkerPreferences(this).load()
        val action = intent?.action ?: ACTION_APPLY_STATE
        val dimPercent = DarkerMath.clampPercent(
            intent?.getIntExtra(EXTRA_DIM_PERCENT, cfg.dimPercent) ?: cfg.dimPercent,
        )
        val paused = intent?.getBooleanExtra(EXTRA_PAUSED, cfg.paused) ?: cfg.paused
        val animate = intent?.getBooleanExtra(EXTRA_ANIMATE, true) ?: true

        val initialNotification = buildNotification(
            dimPercent = dimPercent,
            paused = if (action == ACTION_PAUSE) true else if (action == ACTION_RESUME) false else paused,
        )
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceCompat.startForeground(
                    this,
                    NOTIFICATION_ID,
                    initialNotification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                )
            } else {
                startForeground(NOTIFICATION_ID, initialNotification)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Unable to promote DarkerOverlayService: ${t.message}")
            isRunning = false
            stopSelf()
            return START_NOT_STICKY
        }

        val controller = (application as? AutomateApplication)?.darkerController

        when (action) {
            ACTION_STEP_LIGHTER -> {
                if (controller != null) {
                    controller.adjustDimPercent(DarkerMath.STEP_DIM_PERCENT)
                } else {
                    val next = DarkerMath.stepPercent(cfg.dimPercent, DarkerMath.STEP_DIM_PERCENT)
                    DarkerPreferences(this).update { it.copy(dimPercent = next) }
                    applyOverlayState(next, paused = false, animate = true)
                    updateNotification(next, paused = false)
                }
                return START_STICKY
            }

            ACTION_STEP_DARKER -> {
                if (controller != null) {
                    controller.adjustDimPercent(-DarkerMath.STEP_DIM_PERCENT)
                } else {
                    val next = DarkerMath.stepPercent(cfg.dimPercent, -DarkerMath.STEP_DIM_PERCENT)
                    DarkerPreferences(this).update { it.copy(dimPercent = next) }
                    applyOverlayState(next, paused = false, animate = true)
                    updateNotification(next, paused = false)
                }
                return START_STICKY
            }

            ACTION_PAUSE -> {
                if (controller != null) {
                    controller.setPaused(true)
                } else {
                    DarkerPreferences(this).update { it.copy(paused = true) }
                    applyOverlayState(cfg.dimPercent, paused = true, animate = true)
                    updateNotification(cfg.dimPercent, paused = true)
                }
                return START_STICKY
            }

            ACTION_RESUME -> {
                if (controller != null) {
                    controller.setPaused(false)
                } else {
                    DarkerPreferences(this).update { it.copy(paused = false) }
                    applyOverlayState(cfg.dimPercent, paused = false, animate = true)
                    updateNotification(cfg.dimPercent, paused = false)
                }
                return START_STICKY
            }

            ACTION_TURN_OFF -> {
                if (controller != null) {
                    controller.setEnabled(false)
                } else {
                    DarkerPreferences(this).update { it.copy(enabled = false, paused = false) }
                    fadeOutAndStopSelf()
                }
                return START_NOT_STICKY
            }

            ACTION_FADE_OUT_AND_STOP -> {
                fadeOutAndStopSelf()
                return START_NOT_STICKY
            }

            ACTION_APPLY_STATE -> {
                registerHealReceiver()
                if (!cfg.enabled && intent == null) {
                    stopImmediate()
                    return START_NOT_STICKY
                }
                applyOverlayState(dimPercent, paused, animate)
                updateNotification(dimPercent, paused)
            }
        }

        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        mainHandler.post {
            val view = overlayView ?: return@post
            if (view.isAttachedToWindow) {
                windowAlpha = computeCurrentSafeWindowAlpha()
                view.alpha = DarkerMath.effectiveAlphaToViewAlpha(currentEffectiveAlpha, windowAlpha)
                runCatching {
                    windowManager?.updateViewLayout(view, buildLayoutParams())
                }
            }
        }
    }

    override fun onDestroy() {
        isRunning = false
        cancelFallbackRetry()
        cancelFade()
        removeOverlayViewImmediate()
        unregisterHealReceiver()
        super.onDestroy()
    }

    private fun scheduleFallbackRetry() {
        if (fallbackRetryRunnable != null) return
        val runnable = object : Runnable {
            override fun run() {
                fallbackRetryRunnable = null
                val cfg = DarkerPreferences(this@DarkerOverlayService).load()
                if (!cfg.enabled || cfg.paused || pendingStopAfterFade) return
                if (DarkerAccessibilityService.isConnected.value) {
                    applyOverlayState(cfg.dimPercent, paused = false, animate = false)
                    updateNotification(cfg.dimPercent, paused = false)
                    return
                }
                DarkerAccessibilityRebinder.tryAutoRebind(this@DarkerOverlayService, mainHandler)
                mainHandler.postDelayed(this, FALLBACK_RETRY_INTERVAL_MS)
                fallbackRetryRunnable = this
            }
        }
        fallbackRetryRunnable = runnable
        mainHandler.postDelayed(runnable, FALLBACK_RETRY_INTERVAL_MS)
    }

    private fun cancelFallbackRetry() {
        fallbackRetryRunnable?.let { mainHandler.removeCallbacks(it) }
        fallbackRetryRunnable = null
    }

    private fun applyOverlayState(dimPercent: Int, paused: Boolean, animate: Boolean) {
        mainHandler.post {
            pendingStopAfterFade = false
            if (DarkerAccessibilityService.isConnected.value) {
                // Full-screen Accessibility overlay handles lock screen, status bar, nav bar, and shade.
                cancelFallbackRetry()
                cancelFade()
                removeOverlayViewImmediate()
                DarkerAccessibilityService.applyState(dimPercent, paused, animate)
                updateNotification(dimPercent, paused)
                return@post
            }

            if (paused) {
                cancelFallbackRetry()
                val view = overlayView
                if (view == null || !view.isAttachedToWindow) {
                    currentEffectiveAlpha = 0f
                    return@post
                }
                if (!animate) {
                    cancelFade()
                    removeOverlayViewImmediate()
                } else {
                    animateToEffectiveAlpha(
                        target = 0f,
                        durationMs = FADE_PAUSE_DURATION_MS,
                        removeOnComplete = true,
                    )
                }
                return@post
            }

            // Try silent rebind immediately if ADB WRITE_SECURE_SETTINGS was granted.
            DarkerAccessibilityRebinder.tryAutoRebind(this, mainHandler)
            scheduleFallbackRetry()

            if (!HyperOsHelper.canDrawOverlays(this)) {
                Log.w(TAG, "Cannot draw overlay — SYSTEM_ALERT_WINDOW not granted")
                updateNotification(dimPercent, paused = false)
                return@post
            }

            val targetAlpha = DarkerMath.percentToAlpha(dimPercent)
            val wasUnattached = (overlayView == null || overlayView?.isAttachedToWindow != true)
            if (wasUnattached) {
                ensureOverlayAttached(initialEffectiveAlpha = if (animate) 0f else targetAlpha)
            }

            if (!animate) {
                cancelFade()
                setEffectiveAlphaImmediate(targetAlpha)
                updateNotification(dimPercent, paused = false)
                return@post
            }

            val duration = if (wasUnattached || currentEffectiveAlpha < 0.01f) {
                FADE_IN_DURATION_MS
            } else {
                FADE_STEP_DURATION_MS
            }
            animateToEffectiveAlpha(target = targetAlpha, durationMs = duration)
            updateNotification(dimPercent, paused = false)
        }
    }

    private fun fadeOutAndStopSelf() {
        mainHandler.post {
            pendingStopAfterFade = true
            cancelFallbackRetry()
            if (DarkerAccessibilityService.isConnected.value) {
                cancelFade()
                removeOverlayViewImmediate()
                DarkerAccessibilityService.fadeOutAndHide {
                    mainHandler.post {
                        if (pendingStopAfterFade) {
                            stopImmediate()
                        }
                    }
                }
                return@post
            }
            val view = overlayView
            if (view == null || !view.isAttachedToWindow || currentEffectiveAlpha <= 0.005f) {
                stopImmediate()
                return@post
            }
            animateToEffectiveAlpha(
                target = 0f,
                durationMs = FADE_OUT_DURATION_MS,
                removeOnComplete = true,
                stopServiceOnComplete = true,
            )
        }
    }

    private fun stopImmediate() {
        pendingStopAfterFade = false
        cancelFallbackRetry()
        cancelFade()
        removeOverlayViewImmediate()
        unregisterHealReceiver()
        isRunning = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun ensureOverlayAttached(initialEffectiveAlpha: Float) {
        val wm = windowManager ?: getSystemService(WindowManager::class.java).also { windowManager = it } ?: return
        windowAlpha = computeCurrentSafeWindowAlpha()
        removeOverlayViewImmediate()

        val view = View(this).apply {
            setBackgroundColor(Color.BLACK)
            alpha = DarkerMath.effectiveAlphaToViewAlpha(initialEffectiveAlpha, windowAlpha)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        val added = runCatching {
            wm.addView(view, buildLayoutParams())
            true
        }.onFailure { err ->
            Log.w(TAG, "Failed to add Darker overlay: ${err.message}")
        }.getOrDefault(false)

        if (added) {
            overlayView = view
            currentEffectiveAlpha = initialEffectiveAlpha
        }
    }

    private fun setEffectiveAlphaImmediate(effectiveAlpha: Float) {
        val clamped = effectiveAlpha.coerceIn(0f, windowAlpha)
        currentEffectiveAlpha = clamped
        overlayView?.alpha = DarkerMath.effectiveAlphaToViewAlpha(clamped, windowAlpha)
    }

    private fun animateToEffectiveAlpha(
        target: Float,
        durationMs: Long,
        removeOnComplete: Boolean = false,
        stopServiceOnComplete: Boolean = false,
    ) {
        val view = overlayView ?: run {
            if (stopServiceOnComplete) stopImmediate()
            return
        }
        cancelFade()

        val clampedTarget = target.coerceIn(0f, windowAlpha)
        val from = currentEffectiveAlpha
        if (abs(from - clampedTarget) < 0.002f) {
            setEffectiveAlphaImmediate(clampedTarget)
            if (removeOnComplete) removeOverlayViewImmediate()
            if (stopServiceOnComplete) stopImmediate()
            return
        }

        var wasCancelled = false
        fadeAnimator = ValueAnimator.ofFloat(from, clampedTarget).apply {
            duration = durationMs
            interpolator = FADE_INTERPOLATOR
            addUpdateListener { anim ->
                val v = anim.animatedValue as Float
                currentEffectiveAlpha = v
                if (overlayView === view) {
                    view.alpha = DarkerMath.effectiveAlphaToViewAlpha(v, windowAlpha)
                }
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationCancel(animation: Animator) {
                    wasCancelled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (wasCancelled) return
                    fadeAnimator = null
                    if (removeOnComplete) {
                        removeOverlayViewImmediate()
                    }
                    if (stopServiceOnComplete && pendingStopAfterFade) {
                        stopImmediate()
                    }
                }
            })
            start()
        }
    }

    private fun cancelFade() {
        fadeAnimator?.cancel()
        fadeAnimator = null
    }

    private fun removeOverlayViewImmediate() {
        val view = overlayView ?: return
        overlayView = null
        currentEffectiveAlpha = 0f
        runCatching { windowManager?.removeViewImmediate(view) }
    }

    private fun computeCurrentSafeWindowAlpha(): Float {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val im = getSystemService(InputManager::class.java)
            if (im != null) {
                return runCatching {
                    DarkerMath.computeSafeWindowAlpha(im.maximumObscuringOpacityForTouch)
                }.getOrDefault(DEFAULT_SAFE_WINDOW_ALPHA)
            }
        }
        return DEFAULT_SAFE_WINDOW_ALPHA
    }

    private fun buildLayoutParams(): WindowManager.LayoutParams {
        @Suppress("DEPRECATION")
        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS

        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT,
        ).apply {
            alpha = windowAlpha
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                fitInsetsTypes = 0
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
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
        }.onFailure { err ->
            Log.w(TAG, "Failed to register screen receiver: ${err.message}")
        }
    }

    private fun unregisterHealReceiver() {
        if (!receiverRegistered) return
        runCatching { unregisterReceiver(healReceiver) }
        receiverRegistered = false
    }

    private fun ensureNotificationChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        runCatching {
            if (nm.getNotificationChannel(LEGACY_CHANNEL_ID) != null) {
                nm.deleteNotificationChannel(LEGACY_CHANNEL_ID)
            }
        }
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Darker Controls",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Ongoing Darker dimmer status with up, down, and pause controls"
                setShowBadge(false)
                enableLights(false)
                enableVibration(false)
                setSound(null, null)
            }
            nm.createNotificationChannel(ch)
        }
    }

    private fun updateNotification(dimPercent: Int, paused: Boolean) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        runCatching { nm.notify(NOTIFICATION_ID, buildNotification(dimPercent, paused)) }
    }

    private fun buildNotification(dimPercent: Int, paused: Boolean): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_OPEN_AUTOMATION, MainActivity.AUTOMATION_DARKER)
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val remoteViews = RemoteViews(packageName, R.layout.notification_darker_controls)
        val inFallback = !DarkerAccessibilityService.isConnected.value
        val activeSubtitle = if (inFallback) {
            "$dimPercent% • Tap to cover status bar"
        } else {
            "$dimPercent% screen visible"
        }
        if (paused) {
            remoteViews.setTextViewText(R.id.notif_darker_title, "Darker • Paused")
            remoteViews.setTextViewText(R.id.notif_darker_subtitle, "$dimPercent% screen visible")
            remoteViews.setViewVisibility(R.id.notif_controls_active, View.GONE)
            remoteViews.setViewVisibility(R.id.notif_controls_paused, View.VISIBLE)
            remoteViews.setOnClickPendingIntent(
                R.id.btn_darker_resume,
                serviceActionPendingIntent(ACTION_RESUME, REQ_RESUME),
            )
            remoteViews.setOnClickPendingIntent(
                R.id.btn_darker_off,
                serviceActionPendingIntent(ACTION_TURN_OFF, REQ_TURN_OFF),
            )
        } else {
            remoteViews.setTextViewText(R.id.notif_darker_title, "Darker • $dimPercent%")
            remoteViews.setTextViewText(R.id.notif_darker_subtitle, activeSubtitle)
            remoteViews.setViewVisibility(R.id.notif_controls_active, View.VISIBLE)
            remoteViews.setViewVisibility(R.id.notif_controls_paused, View.GONE)
            remoteViews.setOnClickPendingIntent(
                R.id.btn_darker_down,
                serviceActionPendingIntent(ACTION_STEP_DARKER, REQ_DARKER),
            )
            remoteViews.setOnClickPendingIntent(
                R.id.btn_darker_up,
                serviceActionPendingIntent(ACTION_STEP_LIGHTER, REQ_LIGHTER),
            )
            remoteViews.setOnClickPendingIntent(
                R.id.btn_darker_pause,
                serviceActionPendingIntent(ACTION_PAUSE, REQ_PAUSE),
            )
        }

        val fallbackTitle = if (paused) {
            "Darker • Paused ($dimPercent% visible)"
        } else {
            "Darker • $dimPercent% visible"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_darker)
            .setContentTitle(fallbackTitle)
            .setContentIntent(openIntent)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(remoteViews)
            .setCustomBigContentView(remoteViews)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    private fun serviceActionPendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, DarkerOverlayService::class.java).setAction(action)
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    companion object {
        private const val TAG = "DarkerOverlaySvc"
        private const val LEGACY_CHANNEL_ID = "rxdev_darker_channel"
        private const val CHANNEL_ID = "rxdev_darker_controls_v2"
        private const val NOTIFICATION_ID = 7101

        private const val DEFAULT_SAFE_WINDOW_ALPHA = 0.65f
        private const val FADE_IN_DURATION_MS = 3000L
        private const val FADE_OUT_DURATION_MS = 1200L
        private const val FADE_PAUSE_DURATION_MS = 900L
        private const val FADE_STEP_DURATION_MS = 850L
        private const val FALLBACK_RETRY_INTERVAL_MS = 15_000L
        private val FADE_INTERPOLATOR = PathInterpolator(0.25f, 0.1f, 0.25f, 1.0f)

        const val ACTION_APPLY_STATE = "com.rxdev.automate.action.DARKER_APPLY_STATE"
        const val ACTION_FADE_OUT_AND_STOP = "com.rxdev.automate.action.DARKER_FADE_OUT_STOP"
        const val ACTION_STEP_LIGHTER = "com.rxdev.automate.action.DARKER_STEP_LIGHTER"
        const val ACTION_STEP_DARKER = "com.rxdev.automate.action.DARKER_STEP_DARKER"
        const val ACTION_PAUSE = "com.rxdev.automate.action.DARKER_PAUSE"
        const val ACTION_RESUME = "com.rxdev.automate.action.DARKER_RESUME"
        const val ACTION_TURN_OFF = "com.rxdev.automate.action.DARKER_TURN_OFF"

        const val EXTRA_DIM_PERCENT = "dim_percent"
        const val EXTRA_PAUSED = "paused"
        const val EXTRA_ANIMATE = "animate"

        private const val REQ_LIGHTER = 7111
        private const val REQ_DARKER = 7112
        private const val REQ_PAUSE = 7113
        private const val REQ_RESUME = 7114
        private const val REQ_TURN_OFF = 7115

        @Volatile
        var isRunning: Boolean = false
            private set

        fun applyState(context: Context, dimPercent: Int, paused: Boolean, animate: Boolean) {
            val intent = Intent(context, DarkerOverlayService::class.java).apply {
                action = ACTION_APPLY_STATE
                putExtra(EXTRA_DIM_PERCENT, DarkerMath.clampPercent(dimPercent))
                putExtra(EXTRA_PAUSED, paused)
                putExtra(EXTRA_ANIMATE, animate)
            }
            runCatching {
                if (isRunning) {
                    context.startService(intent)
                } else {
                    ContextCompat.startForegroundService(context, intent)
                }
            }.onFailure { err ->
                Log.w(TAG, "Unable to apply state to DarkerOverlayService: ${err.message}")
            }
        }

        fun fadeOutAndStop(context: Context) {
            if (!isRunning) return
            runCatching {
                val intent = Intent(context, DarkerOverlayService::class.java).apply {
                    action = ACTION_FADE_OUT_AND_STOP
                }
                context.startService(intent)
            }.onFailure { err ->
                Log.w(TAG, "Unable to fade out DarkerOverlayService: ${err.message}")
            }
        }
    }
}
