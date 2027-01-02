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
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.DisplayMetrics
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.animation.PathInterpolator
import androidx.core.content.ContextCompat
import com.rxdev.automate.AutomateApplication
import com.rxdev.automate.blocker.AppBlockerEngine
import com.rxdev.automate.blocker.AppBlockerPauseActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs

/**
 * Full-screen screen dimmer using TYPE_ACCESSIBILITY_OVERLAY with explicit physical display
 * dimensions, zero insets, and continuous geometry self-healing so the dimming filter always
 * covers the status bar, display cutout, navigation bar, notification shade, and lock screen.
 *
 * Never removes the overlay on ACTION_SCREEN_OFF so the lock screen is immediately dimmed on wake
 * with no bright flash.
 */
class DarkerAccessibilityService : AccessibilityService() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var displayManager: DisplayManager? = null
    private var overlayView: View? = null
    private var blockerShieldView: View? = null
    private var blockerShieldTimeoutRunnable: Runnable? = null
    private var pendingBlockerPackage: String? = null
    private var pendingBlockerLabel: String? = null
    private var pendingBlockerSeconds: Int = 8
    private var pendingBlockerOpens: Int = 1
    private var pendingBlockerTimeSpentMs: Long = 0L
    private var currentAlpha: Float = 0f
    private var fadeAnimator: ValueAnimator? = null
    private var receiverRegistered: Boolean = false
    private var displayListenerRegistered: Boolean = false
    private var lastGeometryHealMs: Long = 0L
    private var lastLayoutRefreshMs: Long = 0L

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            val action = intent?.action ?: return
            if (action == Intent.ACTION_SCREEN_OFF) {
                (application as? AutomateApplication)?.appBlockerController?.onScreenOff()
                mainHandler.post { dismissBlockerShieldInternal() }
            } else if (action == Intent.ACTION_SCREEN_ON || action == Intent.ACTION_USER_PRESENT) {
                mainHandler.post { verifyFullScreenCoverage(fromSelfHeal = true, forceLayoutRefresh = true) }
            }
        }
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            mainHandler.post { verifyFullScreenCoverage(fromSelfHeal = true, forceLayoutRefresh = true) }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        windowManager = getSystemService(WindowManager::class.java)
        displayManager = getSystemService(DisplayManager::class.java)
        _isConnected.value = true
        registerScreenReceiver()
        registerDisplayListener()
        Log.i(TAG, "DarkerAccessibilityService connected")
        // Controller hands off cleanly from fallback overlay to full-screen overlay without racing fades.
        (application as? AutomateApplication)?.darkerController?.onServiceStateChanged()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val app = application as? AutomateApplication ?: return

        // 1. App Blocker instant interception (runs purely on TYPE_WINDOW_STATE_CHANGED for ~0% battery cost).
        val pkg = event.packageName?.toString().orEmpty()
        val cls = event.className?.toString()
        if (pkg.isNotEmpty() && app.appBlockerController.onWindowStateChanged(pkg, cls) == AppBlockerEngine.InterceptionAction.BLOCK) {
            val (pauseSec, opensToday) = app.appBlockerController.recordBlockedOpen(pkg)
            val timeSpentMs = app.appBlockerController.getTimeSpentTodayMs(pkg)
            val label = app.appBlockerController.getAppLabel(pkg)
            mainHandler.post { triggerBlockerInterception(pkg, label, pauseSec, opensToday, timeSpentMs) }
        }

        // 2. Darker full-screen dimmer geometry self-healing.
        val cfg = app.darkerPreferences.load()
        if (!cfg.enabled || cfg.paused) return

        val view = overlayView
        if (view == null || !view.isAttachedToWindow) {
            mainHandler.post { verifyFullScreenCoverage(fromSelfHeal = true, forceLayoutRefresh = true) }
            return
        }

        val now = SystemClock.elapsedRealtime()
        val isSystemUi = pkg == SYSTEM_UI_PACKAGE
        if (now - lastGeometryHealMs >= EVENT_CHECK_THROTTLE_MS || isSystemUi) {
            mainHandler.post {
                verifyFullScreenCoverage(fromSelfHeal = true, forceLayoutRefresh = isSystemUi)
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        mainHandler.post {
            verifyFullScreenCoverage(fromSelfHeal = true, forceLayoutRefresh = true)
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
        dismissBlockerShieldInternal()
        removeOverlayViewImmediate()
        unregisterScreenReceiver()
        unregisterDisplayListener()
        if (instance === this) {
            instance = null
        }
        _isConnected.value = false
        (application as? AutomateApplication)?.darkerController?.onServiceStateChanged()
    }

    private fun triggerBlockerInterception(
        pkg: String,
        label: String,
        pauseSec: Int,
        opensToday: Int,
        timeSpentMs: Long,
    ) {
        pendingBlockerPackage = pkg
        pendingBlockerLabel = label
        pendingBlockerSeconds = pauseSec
        pendingBlockerOpens = opensToday
        pendingBlockerTimeSpentMs = timeSpentMs

        // Frame-0 opaque shield so the blocked app never flashes while the pause Activity comes up.
        showBlockerShieldInternal()
        launchPauseActivity(pkg, label, pauseSec, opensToday, timeSpentMs)

        blockerShieldTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        val fallback = Runnable {
            blockerShieldTimeoutRunnable = null
            if (blockerShieldView != null) {
                // If HyperOS blocked background activity launch, push Home and retry once.
                performGlobalAction(GLOBAL_ACTION_HOME)
                val retryPkg = pendingBlockerPackage ?: return@Runnable
                val retryLabel = pendingBlockerLabel ?: retryPkg
                launchPauseActivity(
                    retryPkg,
                    retryLabel,
                    pendingBlockerSeconds,
                    pendingBlockerOpens,
                    pendingBlockerTimeSpentMs,
                )
                mainHandler.postDelayed({ dismissBlockerShieldInternal() }, 1200L)
            }
        }
        blockerShieldTimeoutRunnable = fallback
        mainHandler.postDelayed(fallback, BLOCKER_SHIELD_TIMEOUT_MS)
    }

    private fun launchPauseActivity(
        pkg: String,
        label: String,
        pauseSec: Int,
        opensToday: Int,
        timeSpentMs: Long,
    ) {
        val intent = Intent(this, AppBlockerPauseActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(AppBlockerPauseActivity.EXTRA_TARGET_PACKAGE, pkg)
            putExtra(AppBlockerPauseActivity.EXTRA_TARGET_LABEL, label)
            putExtra(AppBlockerPauseActivity.EXTRA_PAUSE_SECONDS, pauseSec)
            putExtra(AppBlockerPauseActivity.EXTRA_OPENS_TODAY, opensToday)
            putExtra(AppBlockerPauseActivity.EXTRA_TIME_SPENT_MS, timeSpentMs)
        }
        runCatching { startActivity(intent) }
            .onFailure { err -> Log.w(TAG, "Failed to launch AppBlockerPauseActivity: ${err.message}") }
    }

    private fun showBlockerShieldInternal() {
        val wm = windowManager ?: getSystemService(WindowManager::class.java).also { windowManager = it } ?: return
        if (blockerShieldView?.isAttachedToWindow == true) return
        val view = View(this).apply {
            setBackgroundColor(Color.parseColor("#FF06101B"))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val (fullW, fullH) = getPhysicalDisplayBounds()
        val lp = WindowManager.LayoutParams(
            if (fullW > 0) fullW else WindowManager.LayoutParams.MATCH_PARENT,
            if (fullH > 0) fullH else WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS,
            PixelFormat.OPAQUE,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                fitInsetsTypes = 0
                fitInsetsSides = 0
                isFitInsetsIgnoringVisibility = true
            }
        }
        val ok = runCatching {
            wm.addView(view, lp)
            true
        }.getOrDefault(false)
        if (ok) {
            blockerShieldView = view
        }
    }

    private fun dismissBlockerShieldInternal() {
        blockerShieldTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        blockerShieldTimeoutRunnable = null
        val view = blockerShieldView ?: return
        blockerShieldView = null
        runCatching { windowManager?.removeViewImmediate(view) }
    }

    private fun registerScreenReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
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

    private fun registerDisplayListener() {
        if (displayListenerRegistered) return
        val dm = displayManager ?: getSystemService(DisplayManager::class.java).also { displayManager = it } ?: return
        runCatching {
            dm.registerDisplayListener(displayListener, mainHandler)
            displayListenerRegistered = true
        }.onFailure { err ->
            Log.w(TAG, "Failed to register display listener: ${err.message}")
        }
    }

    private fun unregisterDisplayListener() {
        if (!displayListenerRegistered) return
        runCatching { displayManager?.unregisterDisplayListener(displayListener) }
        displayListenerRegistered = false
    }

    private fun verifyFullScreenCoverage(fromSelfHeal: Boolean, forceLayoutRefresh: Boolean) {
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

        val targetAlpha = DarkerMath.percentToAlpha(cfg.dimPercent)
        val view = overlayView
        if (view == null || !view.isAttachedToWindow) {
            if (fromSelfHeal) {
                ensureOverlayAttached(initialAlpha = targetAlpha)
                app.darkerController.notifyReattached()
                Log.i(TAG, "Self-healed detached Darker full-screen overlay (${cfg.dimPercent}% visible)")
            } else {
                ensureOverlayAttached(initialAlpha = 0f)
                animateToAlpha(target = targetAlpha, durationMs = FADE_IN_DURATION_MS)
            }
            return
        }

        val (fullW, fullH) = getPhysicalDisplayBounds()
        val loc = IntArray(2)
        view.getLocationOnScreen(loc)
        val drifted = DarkerOverlayGeometry.needsReattach(
            locX = loc[0],
            locY = loc[1],
            viewWidth = view.width,
            viewHeight = view.height,
            fullWidth = fullW,
            fullHeight = fullH,
        )

        val now = SystemClock.elapsedRealtime()
        lastGeometryHealMs = now
        if (drifted) {
            // Re-attach fresh at currentAlpha (zero bright flash) to restore edge-to-edge bounds and top z-order.
            val preserveAlpha = if (currentAlpha > 0.005f) currentAlpha else targetAlpha
            ensureOverlayAttached(initialAlpha = preserveAlpha)
            app.darkerController.notifyReattached()
            Log.i(
                TAG,
                "Re-attached drifted overlay loc=(${loc[0]},${loc[1]}) size=(${view.width}x${view.height}) full=(${fullW}x${fullH})",
            )
            if (abs(preserveAlpha - targetAlpha) > 0.005f) {
                animateToAlpha(target = targetAlpha, durationMs = FADE_STEP_DURATION_MS)
            }
            return
        }

        if (abs(currentAlpha - targetAlpha) > 0.005f && fadeAnimator == null) {
            animateToAlpha(target = targetAlpha, durationMs = FADE_STEP_DURATION_MS)
        }

        if (fromSelfHeal && (forceLayoutRefresh || now - lastLayoutRefreshMs >= LAYOUT_REFRESH_INTERVAL_MS)) {
            lastLayoutRefreshMs = now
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
        val existing = overlayView
        val wasUnattached = (existing == null || !existing.isAttachedToWindow)
        if (wasUnattached) {
            ensureOverlayAttached(initialAlpha = if (animate) 0f else targetAlpha)
        } else {
            // Confirm existing overlay still spans full physical display including status bar.
            val (fullW, fullH) = getPhysicalDisplayBounds()
            val loc = IntArray(2)
            existing.getLocationOnScreen(loc)
            if (DarkerOverlayGeometry.needsReattach(loc[0], loc[1], existing.width, existing.height, fullW, fullH)) {
                ensureOverlayAttached(initialAlpha = if (animate && currentAlpha < 0.01f) 0f else currentAlpha)
            } else {
                runCatching { windowManager?.updateViewLayout(existing, buildLayoutParams()) }
            }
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
            setPadding(0, 0, 0, 0)
            setOnApplyWindowInsetsListener { v, insets ->
                v.setPadding(0, 0, 0, 0)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    WindowInsets.CONSUMED
                } else {
                    @Suppress("DEPRECATION")
                    insets.consumeSystemWindowInsets()
                }
            }
            addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
                if (left == oldLeft && top == oldTop && right == oldRight && bottom == oldBottom) return@addOnLayoutChangeListener
                val now = SystemClock.elapsedRealtime()
                if (now - lastGeometryHealMs >= LAYOUT_HEAL_THROTTLE_MS) {
                    lastGeometryHealMs = now
                    mainHandler.post { verifyFullScreenCoverage(fromSelfHeal = true, forceLayoutRefresh = false) }
                }
            }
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
            lastGeometryHealMs = SystemClock.elapsedRealtime()
            lastLayoutRefreshMs = lastGeometryHealMs
            view.requestApplyInsets()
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

    private fun getPhysicalDisplayBounds(): Pair<Int, Int> {
        val wm = windowManager ?: getSystemService(WindowManager::class.java).also { windowManager = it }
            ?: return 0 to 0
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.maximumWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            dm.widthPixels to dm.heightPixels
        }
    }

    private fun buildLayoutParams(): WindowManager.LayoutParams {
        val (fullW, fullH) = getPhysicalDisplayBounds()
        val lpWidth = if (fullW > 0) fullW else WindowManager.LayoutParams.MATCH_PARENT
        val lpHeight = if (fullH > 0) fullH else WindowManager.LayoutParams.MATCH_PARENT

        @Suppress("DEPRECATION")
        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_LAYOUT_INSET_DECOR or
            WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS

        return WindowManager.LayoutParams(
            lpWidth,
            lpHeight,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 0
            alpha = 1.0f
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                fitInsetsTypes = 0
                fitInsetsSides = 0
                isFitInsetsIgnoringVisibility = true
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    companion object {
        private const val TAG = "DarkerA11y"
        private const val SYSTEM_UI_PACKAGE = "com.android.systemui"

        const val FADE_IN_DURATION_MS = 3000L
        const val FADE_OUT_DURATION_MS = 1200L
        const val FADE_PAUSE_DURATION_MS = 900L
        const val FADE_STEP_DURATION_MS = 850L
        private const val EVENT_CHECK_THROTTLE_MS = 1500L
        private const val LAYOUT_HEAL_THROTTLE_MS = 2000L
        private const val LAYOUT_REFRESH_INTERVAL_MS = 30_000L
        private const val BLOCKER_SHIELD_TIMEOUT_MS = 1500L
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
                svc.verifyFullScreenCoverage(fromSelfHeal = true, forceLayoutRefresh = true)
            }
        }

        fun dismissBlockerShield() {
            val svc = instance ?: return
            svc.mainHandler.post {
                svc.dismissBlockerShieldInternal()
            }
        }
    }
}
