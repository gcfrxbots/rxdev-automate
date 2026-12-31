package com.rxdev.automate.darker

import android.accessibilityservice.AccessibilityService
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
import android.view.animation.DecelerateInterpolator
import androidx.core.content.ContextCompat
import com.rxdev.automate.AutomateApplication
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Full-screen screen dimmer using TYPE_ACCESSIBILITY_OVERLAY — covers status bar,
 * navigation/gesture bar, notification shade, and lock screen identically to Darker.
 *
 * Self-heals automatically on screen on/off, unlock, and configuration changes so
 * HyperOS 4 never leaves the dimmer stuck off or detached overnight.
 */
class DarkerAccessibilityService : AccessibilityService() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var overlayView: View? = null
    private var currentAlpha: Float = 0f
    private var fadeAnimator: ValueAnimator? = null
    private var receiverRegistered = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            val action = intent?.action ?: return
            if (action == Intent.ACTION_SCREEN_ON ||
                action == Intent.ACTION_USER_PRESENT ||
                action == Intent.ACTION_SCREEN_OFF
            ) {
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
        // Periodic zero-cost sanity check when window state changes (catches silent HyperOS detaches).
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val cfg = (application as? AutomateApplication)?.darkerPreferences?.load() ?: return
            if (cfg.enabled && overlayView?.isAttachedToWindow != true) {
                mainHandler.post { ensureOverlayMatchesPrefs(fromSelfHeal = true) }
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        mainHandler.post {
            val cfg = (application as? AutomateApplication)?.darkerPreferences?.load() ?: return@post
            if (cfg.enabled) {
                reattachOverlay(cfg.dimPercent, animate = false, countAsHeal = false)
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
        fadeAnimator?.cancel()
        fadeAnimator = null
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
            addAction(Intent.ACTION_SCREEN_OFF)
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
            animateOutAndRemove()
            return
        }
        val view = overlayView
        if (view == null || !view.isAttachedToWindow) {
            reattachOverlay(cfg.dimPercent, animate = !fromSelfHeal, countAsHeal = fromSelfHeal)
        } else {
            val targetAlpha = DarkerMath.percentToAlpha(cfg.dimPercent)
            if (kotlin.math.abs(currentAlpha - targetAlpha) > 0.005f) {
                animateAlpha(targetAlpha, durationMs = 120L)
            }
            // Refresh layout flags safely in case Display Cutout/orientation changed.
            runCatching {
                windowManager?.updateViewLayout(view, buildLayoutParams())
            }
        }
    }

    private fun reattachOverlay(dimPercent: Int, animate: Boolean, countAsHeal: Boolean) {
        val wm = windowManager ?: getSystemService(WindowManager::class.java).also { windowManager = it } ?: return
        removeOverlayViewImmediate()

        val targetAlpha = DarkerMath.percentToAlpha(dimPercent)
        val startAlpha = if (animate) 0f else targetAlpha

        val view = View(this).apply {
            setBackgroundColor(Color.BLACK)
            alpha = startAlpha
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
            currentAlpha = startAlpha
            if (animate) {
                animateAlpha(targetAlpha, durationMs = 220L)
            }
            if (countAsHeal) {
                (application as? AutomateApplication)?.darkerController?.notifyReattached()
                Log.i(TAG, "Self-healed Darker accessibility overlay (${dimPercent}%)")
            }
        }
    }

    private fun animateAlpha(target: Float, durationMs: Long) {
        val view = overlayView ?: return
        fadeAnimator?.cancel()
        val from = currentAlpha
        if (kotlin.math.abs(from - target) < 0.002f) {
            view.alpha = target
            currentAlpha = target
            return
        }
        fadeAnimator = ValueAnimator.ofFloat(from, target).apply {
            duration = durationMs
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                val v = anim.animatedValue as Float
                currentAlpha = v
                overlayView?.alpha = v
            }
            start()
        }
    }

    private fun animateOutAndRemove() {
        val view = overlayView ?: return
        fadeAnimator?.cancel()
        fadeAnimator = ValueAnimator.ofFloat(currentAlpha, 0f).apply {
            duration = 180L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                val v = anim.animatedValue as Float
                currentAlpha = v
                view.alpha = v
                if (v <= 0.01f) {
                    removeOverlayViewImmediate()
                }
            }
            start()
        }
        mainHandler.postDelayed({ removeOverlayViewImmediate() }, 230L)
    }

    private fun removeOverlayViewImmediate() {
        val view = overlayView ?: return
        overlayView = null
        currentAlpha = 0f
        runCatching {
            windowManager?.removeViewImmediate(view)
        }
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
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                alpha = 1.0f // View alpha controls exact dimming percentage.
            }
        }
    }

    companion object {
        private const val TAG = "DarkerA11y"

        @Volatile
        private var instance: DarkerAccessibilityService? = null

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        fun showOrUpdate(dimPercent: Int) {
            val svc = instance ?: return
            svc.mainHandler.post {
                val view = svc.overlayView
                if (view == null || !view.isAttachedToWindow) {
                    svc.reattachOverlay(dimPercent, animate = true, countAsHeal = false)
                } else {
                    svc.animateAlpha(DarkerMath.percentToAlpha(dimPercent), durationMs = 120L)
                }
            }
        }

        fun updateIntensity(dimPercent: Int) {
            val svc = instance ?: return
            svc.mainHandler.post {
                val view = svc.overlayView
                if (view == null || !view.isAttachedToWindow) {
                    svc.reattachOverlay(dimPercent, animate = false, countAsHeal = false)
                } else {
                    svc.fadeAnimator?.cancel()
                    val a = DarkerMath.percentToAlpha(dimPercent)
                    svc.currentAlpha = a
                    view.alpha = a
                }
            }
        }

        fun hideOverlay() {
            val svc = instance ?: return
            svc.mainHandler.post { svc.animateOutAndRemove() }
        }

        fun verifyAttachedNow() {
            val svc = instance ?: return
            svc.mainHandler.post { svc.ensureOverlayMatchesPrefs(fromSelfHeal = true) }
        }
    }
}
