package com.rxdev.automate.blocker

/**
 * Pure, zero-polling state machine for ScreenZen-style app interception.
 *
 * Guarantees the pause screen appears:
 * - Every time a blocked app opens (and after exiting or turning the screen off).
 * - Immediately again if the user tries to bypass the countdown before it hits zero.
 * - Without false triggers from keyboards, permission dialogs, or system overlays.
 */
class AppBlockerEngine(
    private val ownPackage: String = "com.rxdev.automate",
    private val onUsageRecorded: ((String, Long) -> Unit)? = null,
) {
    enum class InterceptionAction { NONE, BLOCK }

    private var activeSessionPackage: String? = null
    private var activeSessionUnlockedAtMs: Long = 0L
    private var activePausePackage: String? = null
    private var lastLaunchDispatchAtMs: Long = 0L
    private var foregroundBlockedPackage: String? = null
    private var foregroundStartedAtMs: Long = 0L

    fun onWindowStateChanged(
        packageName: String,
        className: String?,
        config: AppBlockerConfig,
        nowMs: Long,
    ): InterceptionAction {
        if (!config.enabled || config.blockedPackages.isEmpty()) {
            flushForegroundUsage(nowMs)
            return InterceptionAction.NONE
        }
        if (packageName.isBlank()) return InterceptionAction.NONE
        // Ignore transient IME/keyboard and SystemUI overlay popups so typing/notifications never reset a session.
        if (isTransientSystemPackage(packageName, className)) return InterceptionAction.NONE
        // Never intercept ourselves (including AppBlockerPauseActivity), but flush any open blocked session.
        if (packageName == ownPackage) {
            flushForegroundUsage(nowMs)
            return InterceptionAction.NONE
        }

        if (packageName in config.blockedPackages) {
            if (isSessionUnlocked(packageName, config, nowMs)) {
                if (foregroundBlockedPackage != packageName) {
                    flushForegroundUsage(nowMs)
                    foregroundBlockedPackage = packageName
                    foregroundStartedAtMs = nowMs
                }
                return InterceptionAction.NONE
            }
            flushForegroundUsage(nowMs)
            // Prevent duplicate back-to-back launches within 450ms for the exact same opening transition.
            if (activePausePackage == packageName && (nowMs - lastLaunchDispatchAtMs) in 0L..LAUNCH_DEBOUNCE_MS) {
                return InterceptionAction.NONE
            }
            activePausePackage = packageName
            lastLaunchDispatchAtMs = nowMs
            return InterceptionAction.BLOCK
        }

        // User navigated to a real non-blocked app (or home launcher).
        flushForegroundUsage(nowMs)
        if (config.relockMode == RelockMode.EVERY_EXIT) {
            activeSessionPackage = null
            activeSessionUnlockedAtMs = 0L
        }
        activePausePackage = null
        return InterceptionAction.NONE
    }

    fun onScreenOff(nowMs: Long = System.currentTimeMillis()) {
        flushForegroundUsage(nowMs)
        activeSessionPackage = null
        activeSessionUnlockedAtMs = 0L
        activePausePackage = null
        lastLaunchDispatchAtMs = 0L
    }

    fun onCountdownCompleted(packageName: String, nowMs: Long) {
        if (foregroundBlockedPackage != null && foregroundBlockedPackage != packageName) {
            flushForegroundUsage(nowMs)
        }
        activeSessionPackage = packageName
        activeSessionUnlockedAtMs = nowMs
        activePausePackage = null
        foregroundBlockedPackage = packageName
        foregroundStartedAtMs = nowMs
    }

    fun onUserExited(packageName: String, nowMs: Long = System.currentTimeMillis()) {
        if (foregroundBlockedPackage == packageName) {
            flushForegroundUsage(nowMs)
        }
        if (activeSessionPackage == packageName) {
            activeSessionPackage = null
            activeSessionUnlockedAtMs = 0L
        }
        if (activePausePackage == packageName) {
            activePausePackage = null
        }
    }

    fun clearSessions() {
        onScreenOff()
    }

    private fun flushForegroundUsage(nowMs: Long) {
        val pkg = foregroundBlockedPackage ?: return
        val startedAt = foregroundStartedAtMs
        foregroundBlockedPackage = null
        foregroundStartedAtMs = 0L
        if (startedAt <= 0L) return
        val elapsed = (nowMs - startedAt).coerceIn(0L, MAX_SINGLE_SESSION_MS)
        if (elapsed > 0L) {
            onUsageRecorded?.invoke(pkg, elapsed)
        }
    }

    private fun isSessionUnlocked(packageName: String, config: AppBlockerConfig, nowMs: Long): Boolean {
        if (activeSessionPackage != packageName) return false
        return when (config.relockMode) {
            RelockMode.EVERY_EXIT -> true
            RelockMode.TIMED_SESSION -> {
                val windowMs = config.sessionMinutes.coerceIn(1, 60) * 60_000L
                val elapsed = nowMs - activeSessionUnlockedAtMs
                elapsed in 0L..windowMs
            }
        }
    }

    companion object {
        private const val LAUNCH_DEBOUNCE_MS = 450L
        private const val MAX_SINGLE_SESSION_MS = 4 * 3_600_000L

        internal fun isTransientSystemPackage(packageName: String, className: String?): Boolean {
            val pkg = packageName.lowercase()
            if (pkg == "com.android.systemui" ||
                pkg == "android" ||
                pkg == "com.google.android.permissioncontroller" ||
                pkg == "com.android.permissioncontroller" ||
                pkg.contains("inputmethod") ||
                pkg.contains("gboard") ||
                pkg.contains("swiftkey") ||
                pkg.contains("latinime") ||
                pkg.contains("honeyboard") ||
                pkg.contains("sogou") ||
                pkg.contains("facemoji") ||
                pkg.contains("miinput") ||
                pkg.contains("autofill")
            ) {
                return true
            }
            val cls = className.orEmpty().lowercase()
            if (cls.contains("inputmethod") || cls.contains("toast")) {
                return true
            }
            return false
        }
    }
}
