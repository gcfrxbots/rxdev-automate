package com.rxdev.automate.darker

import android.accessibilityservice.AccessibilityService
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.animation.PathInterpolator
import androidx.core.content.ContextCompat
import com.rxdev.automate.AutomateApplication
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs

/**
 * Full-screen screen dimmer using TYPE_ACCESSIBILITY_OVERLAY with fitInsetsTypes = 0 (API 30+)
 * so the dimming filter covers the lock screen, status bar, navigation bar, and notification shade.
 *
 * Self-heals on screen wake, unlock, configuration changes, and window state changes so HyperOS
 * cannot leave the dimmer stuck detached. Never removes the overlay on ACTION_SCREEN_OFF so the
 * lock screen is immediately dimmed on wake with no bright flash.
 */
class DarkerAccessibilityService : AccessibilityService() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var overlayView: View? = null
    private var currentAlpha: Float = 0f
    private var fadeAnimator: ValueAnimator? = null
    private var receiverRegistered: Boolean = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            val action = intent?.action ?: return
            if (action == Intent.ACTION_SCREEN_ON || action == Intent.ACTION_USER_PRESENT) {
                mainHandler.post { ensureOverlayMatchesPrefs(fromSelfHeal = true) }
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        windowManager = getSystemService(WindowManager::class.java)
        _isConnected.value = true
        registerScreenReceiver()
        Log.i(TAG, "DarkerAccessibilityService connected")
        (application as? AutomateApplication)?.darkerController?.onServiceStateChanged()
        mainHandler.post { ensureOverlayMatchesPrefs(fromSelfHeal = false) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val cfg = (application as? AutomateApplication)?.darkerPreferences?.load() ?: return
            if (cfg.enabled && !cfg.paused && overlayView?.isAttachedToWindow != true) {
                mainHandler.post { ensureOverlayMatchesPrefs(fromSelfHeal = true) }
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        mainHandler.post {
            val cfg = (application as? AutomateApplication)?.darkerPreferences?.load() ?: return@post
            if (cfg.enabled && !cfg.paused) {
                val view = overlayView
                if (view != null && view.isAttachedToWindow) {
                    runCatching { windowManager?.updateViewLayout(view, buildLayoutParams()) }
                } else {
                    ensureOverlayAttached(initialAlpha = DarkerMath.percentToAlpha(cfg.dimPercent))
                }
            }
        }
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        teardown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        teardown()
        super.onDestroy()
    }

    private fun teardown() {
        cancelFade()
        removeOverlayViewImmediate()
        unregisterScreenReceiver()
        if (instance === this) {
            instance = null
        }
        _isConnected.value = false
        (application as? AutomateApplication)?.darkerController?.onServiceStateChanged()
    }

    private fun registerScreenReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        runCatching {
            ContextCompat.registerReceiver(this, screenReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
            receiverRegistered = true
        }.onFailure { err ->
            Log.w(TAG, "Failed to register screen receiver: ${err.message}")
        }
    }

    private fun unregisterScreenReceiver() {
        if (!receiverRegistered) return
        runCatching { unregisterReceiver(screenReceiver) }
        receiverRegistered = false
    }

    private fun ensureOverlayMatchesPrefs(fromSelfHeal: Boolean) {
        val app = application as? AutomateApplication ?: return
        val cfg = app.darkerPreferences.load()
        if (!cfg.enabled) {
            fadeOutAndHideInternal(onComplete = null)
            return
        }
        if (cfg.paused) {
            applyStateInternal(cfg.dimPercent, paused = true, animate = false)
            return
        }
        val view = overlayView
        if (view == null || !view.isAttachedToWindow) {
            val targetAlpha = DarkerMath.percentToAlpha(cfg.dimPercent)
            if (fromSelfHeal) {
                ensureOverlayAttached(initialAlpha = targetAlpha)
                (application as? AutomateApplication)?.darkerController?.notifyReattached()
                Log.i(TAG, "Self-healed Darker full-screen overlay (${cfg.dimPercent}%)")
            } else {
                ensureOverlayAttached(initialAlpha = 0f)
                animateToAlpha(target = targetAlpha, durationMs = FADE_IN_DURATION_MS)
            }
        } else {
            val targetAlpha = DarkerMath.percentToAlpha(cfg.dimPercent)
            if (abs(currentAlpha - targetAlpha) > 0.005f) {
                animateToAlpha(target = targetAlpha, durationMs = FADE_STEP_DURATION_MS)
            }
            runCatching {
                windowManager?.updateViewLayout(view, buildLayoutParams())
            }
        }
    }

    private fun applyStateInternal(dimPercent: Int, paused: Boolean, animate: Boolean) {
        if (paused) {
            val view = overlayView
            if (view == null || !view.isAttachedToWindow) {
                currentAlpha = 0f
                return
            }
            if (!animate) {
                cancelFade()
                removeOverlayViewImmediate()
            } else {
                animateToAlpha(
                    target = 0f,
                    durationMs = FADE_PAUSE_DURATION_MS,
                    removeOnComplete = true,
                )
            }
            return
        }

        val targetAlpha = DarkerMath.percentToAlpha(dimPercent)
        val wasUnattached = (overlayView == null || overlayView?.isAttachedToWindow != true)
        if (wasUnattached) {
            ensureOverlayAttached(initialAlpha = if (animate) 0f else targetAlpha)
        }

        if (!animate) {
            cancelFade()
            setAlphaImmediate(targetAlpha)
            return
        }

        val duration = if (wasUnattached || currentAlpha < 0.01f) {
            FADE_IN_DURATION_MS
        } else {
            FADE_STEP_DURATION_MS
        }
        animateToAlpha(target = targetAlpha, durationMs = duration)
    }

    private fun fadeOutAndHideInternal(onComplete: (() -> Unit)?) {
        val view = overlayView
        if (view == null || !view.isAttachedToWindow || currentAlpha <= 0.005f) {
            cancelFade()
            removeOverlayViewImmediate()
            onComplete?.invoke()
            return
        }
        animateToAlpha(
            target = 0f,
            durationMs = FADE_OUT_DURATION_MS,
            removeOnComplete = true,
            onComplete = onComplete,
        )
    }

    private fun ensureOverlayAttached(initialAlpha: Float) {
        val wm = windowManager ?: getSystemService(WindowManager::class.java).also { windowManager = it } ?: return
        removeOverlayViewImmediate()

        val view = View(this).apply {
            setBackgroundColor(Color.BLACK)
            alpha = initialAlpha.coerceIn(0f, 1f)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        val added = runCatching {
            wm.addView(view, buildLayoutParams())
            true
        }.onFailure { err ->
            Log.w(TAG, "Failed to add accessibility dimmer overlay: ${err.message}")
        }.getOrDefault(false)

        if (added) {
            overlayView = view
            currentAlpha = initialAlpha.coerceIn(0f, 1f)
        }
    }

    private fun setAlphaImmediate(target: Float) {
        val clamped = target.coerceIn(0f, 1f)
        currentAlpha = clamped
        overlayView?.alpha = clamped
    }

    private fun animateToAlpha(
        target: Float,
        durationMs: Long,
        removeOnComplete: Boolean = false,
        onComplete: (() -> Unit)? = null,
    ) {
        val view = overlayView ?: run {
            onComplete?.invoke()
            return
        }
        cancelFade()

        val clampedTarget = target.coerceIn(0f, 1f)
        val from = currentAlpha
        if (abs(from - clampedTarget) < 0.002f) {
            setAlphaImmediate(clampedTarget)
            if (removeOnComplete) removeOverlayViewImmediate()
            onComplete?.invoke()
            return
        }

        var wasCancelled = false
        fadeAnimator = ValueAnimator.ofFloat(from, clampedTarget).apply {
            duration = durationMs
            interpolator = FADE_INTERPOLATOR
            addUpdateListener { anim ->
                val v = anim.animatedValue as Float
                currentAlpha = v
                if (overlayView === view) {
                    view.alpha = v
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
                    onComplete?.invoke()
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
        currentAlpha = 0f
        runCatching { windowManager?.removeViewImmediate(view) }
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
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT,
        ).apply {
            alpha = 1.0f
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                fitInsetsTypes = 0
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    companion object {
        private const val TAG = "DarkerA11y"

        const val FADE_IN_DURATION_MS = 3000L
        const val FADE_OUT_DURATION_MS = 1200L
        const val FADE_PAUSE_DURATION_MS = 900L
        const val FADE_STEP_DURATION_MS = 850L
        private val FADE_INTERPOLATOR = PathInterpolator(0.25f, 0.1f, 0.25f, 1.0f)

        @Volatile
        private var instance: DarkerAccessibilityService? = null

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        fun applyState(dimPercent: Int, paused: Boolean, animate: Boolean) {
            val svc = instance ?: return
            svc.mainHandler.post {
                svc.applyStateInternal(dimPercent, paused, animate)
            }
        }

        fun fadeOutAndHide(onComplete: (() -> Unit)? = null) {
            val svc = instance ?: run {
                onComplete?.invoke()
                return
            }
            svc.mainHandler.post {
                svc.fadeOutAndHideInternal(onComplete)
            }
        }

        fun verifyAttachedNow() {
            val svc = instance ?: return
            svc.mainHandler.post {
                svc.ensureOverlayMatchesPrefs(fromSelfHeal = true)
            }
        }
    }
}
