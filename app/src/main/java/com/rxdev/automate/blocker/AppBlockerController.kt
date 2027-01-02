package com.rxdev.automate.blocker

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.provider.Settings
import android.content.ComponentName
import com.rxdev.automate.darker.DarkerAccessibilityService
import com.rxdev.automate.system.HyperOsHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class InstalledAppInfo(
    val packageName: String,
    val label: String,
    val icon: Bitmap? = null,
)

data class AppBlockerUiState(
    val config: AppBlockerConfig = AppBlockerConfig(),
    val accessibilityConnected: Boolean = false,
    val accessibilityEnabledInSettings: Boolean = false,
    val canDrawOverlays: Boolean = false,
    val batteryUnrestricted: Boolean = false,
    val hasUsageAccess: Boolean = false,
    val clairvoyanceInstalled: Boolean = false,
    val clairvoyanceQuestCount: Int = 0,
    val clairvoyanceHasActive: Boolean = false,
    val clairvoyanceStatusMessage: String? = null,
)

class AppBlockerController(
    context: Context,
    private val prefs: AppBlockerPreferences,
) {
    private val appContext = context.applicationContext
    private val engine = AppBlockerEngine(
        ownPackage = appContext.packageName,
        onUsageRecorded = { pkg, elapsedMs -> recordTimeSpent(pkg, elapsedMs) },
    )

    private val _uiState = MutableStateFlow(buildUiState(prefs.load()))
    val uiState: StateFlow<AppBlockerUiState> = _uiState.asStateFlow()

    fun refreshState() {
        _uiState.value = buildUiState(prefs.load())
    }

    fun setEnabled(enabled: Boolean): AppBlockerConfig {
        val next = prefs.update { it.copy(enabled = enabled) }
        if (!enabled) engine.clearSessions()
        _uiState.value = buildUiState(next)
        return next
    }

    fun togglePackageBlocked(packageName: String): AppBlockerConfig {
        val next = prefs.update { cur ->
            val updated = cur.blockedPackages.toMutableSet().apply {
                if (!add(packageName)) remove(packageName)
            }
            cur.copy(blockedPackages = updated)
        }
        if (packageName !in next.blockedPackages) {
            engine.onUserExited(packageName)
        }
        _uiState.value = buildUiState(next)
        return next
    }

    fun setPauseSeconds(seconds: Int): AppBlockerConfig {
        val next = prefs.update { it.copy(pauseSeconds = AppBlockerMath.clampPauseSeconds(seconds)) }
        _uiState.value = buildUiState(next)
        return next
    }

    fun setProgressiveExtraSeconds(seconds: Int): AppBlockerConfig {
        val next = prefs.update { it.copy(progressiveExtraSeconds = seconds.coerceIn(0, 30)) }
        _uiState.value = buildUiState(next)
        return next
    }

    fun setRelockMode(mode: RelockMode, sessionMinutes: Int? = null): AppBlockerConfig {
        val next = prefs.update { cur ->
            cur.copy(
                relockMode = mode,
                sessionMinutes = (sessionMinutes ?: cur.sessionMinutes).coerceIn(1, 60),
            )
        }
        engine.clearSessions()
        _uiState.value = buildUiState(next)
        return next
    }

    fun onWindowStateChanged(packageName: String, className: String?): AppBlockerEngine.InterceptionAction {
        val cfg = prefs.load()
        return engine.onWindowStateChanged(
            packageName = packageName,
            className = className,
            config = cfg,
            nowMs = System.currentTimeMillis(),
        )
    }

    fun recordBlockedOpen(packageName: String): Pair<Int, Int> {
        val next = prefs.update { cur ->
            val count = (cur.opensToday[packageName] ?: 0) + 1
            cur.copy(opensToday = cur.opensToday + (packageName to count))
        }
        _uiState.value = buildUiState(next)
        val opens = next.opensToday[packageName] ?: 1
        // Compute pause duration based on opens *before* this one so 1st open is exact base delay.
        val beforeCfg = next.copy(opensToday = next.opensToday + (packageName to (opens - 1).coerceAtLeast(0)))
        val pauseSec = AppBlockerMath.effectivePauseSeconds(beforeCfg, packageName)
        return pauseSec to opens
    }

    fun onCountdownCompleted(packageName: String) {
        engine.onCountdownCompleted(packageName, System.currentTimeMillis())
    }

    fun recordTimeSpent(packageName: String, elapsedMs: Long) {
        if (packageName.isBlank() || elapsedMs <= 0L) return
        val next = prefs.update { cur ->
            val prev = cur.timeSpentMsToday[packageName] ?: 0L
            cur.copy(timeSpentMsToday = cur.timeSpentMsToday + (packageName to (prev + elapsedMs)))
        }
        _uiState.value = buildUiState(next)
    }

    fun getTimeSpentTodayMs(packageName: String): Long {
        if (packageName.isBlank()) return 0L
        val localMs = prefs.load().timeSpentMsToday[packageName] ?: 0L
        val usageStatsMs = HyperOsHelper.queryAppUsageTodayMs(appContext, packageName)
        return maxOf(localMs, usageStatsMs)
    }

    fun recordResisted(packageName: String?) {
        val next = prefs.update { cur ->
            cur.copy(resistedToday = cur.resistedToday + 1)
        }
        if (!packageName.isNullOrBlank()) {
            engine.onUserExited(packageName)
        }
        _uiState.value = buildUiState(next)
    }

    fun onScreenOff() {
        engine.onScreenOff()
    }

    fun getAppLabel(packageName: String): String = runCatching {
        val pm = appContext.packageManager
        val info = pm.getApplicationInfo(packageName, 0)
        pm.getApplicationLabel(info).toString()
    }.getOrDefault(packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() })

    fun loadInstalledLaunchableApps(): List<InstalledAppInfo> {
        val pm = appContext.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }

        val seen = HashSet<String>()
        val selected = prefs.load().blockedPackages
        val list = ArrayList<InstalledAppInfo>(resolved.size)
        for (ri in resolved) {
            val pkg = ri.activityInfo?.packageName ?: continue
            if (pkg == appContext.packageName || !seen.add(pkg)) continue
            val label = runCatching { ri.loadLabel(pm).toString() }.getOrDefault(pkg)
            val iconBmp = runCatching { drawableToSmallBitmap(ri.loadIcon(pm), 96) }.getOrNull()
            list.add(InstalledAppInfo(packageName = pkg, label = label, icon = iconBmp))
        }
        return list.sortedWith(
            compareByDescending<InstalledAppInfo> { it.packageName in selected }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.label },
        )
    }

    private fun drawableToSmallBitmap(drawable: Drawable, sizePx: Int): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            val b = drawable.bitmap
            return if (b.width == sizePx && b.height == sizePx) b
            else Bitmap.createScaledBitmap(b, sizePx, sizePx, true)
        }
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        drawable.setBounds(0, 0, sizePx, sizePx)
        drawable.draw(canvas)
        return bmp
    }

    private fun isAccessibilityEnabledInSettings(): Boolean {
        val flat = Settings.Secure.getString(
            appContext.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false
        val target = ComponentName(appContext, DarkerAccessibilityService::class.java).flattenToString()
        return flat.split(':').any { it.equals(target, ignoreCase = true) }
    }

    private fun buildUiState(cfg: AppBlockerConfig): AppBlockerUiState {
        val snapshot = ClairvoyanceQuestBridge.fetchSnapshot(appContext)
        return AppBlockerUiState(
            config = cfg,
            accessibilityConnected = DarkerAccessibilityService.isConnected.value,
            accessibilityEnabledInSettings = isAccessibilityEnabledInSettings(),
            canDrawOverlays = HyperOsHelper.canDrawOverlays(appContext),
            batteryUnrestricted = HyperOsHelper.isIgnoringBatteryOptimizations(appContext),
            hasUsageAccess = HyperOsHelper.hasUsageStatsPermission(appContext),
            clairvoyanceInstalled = snapshot.installed,
            clairvoyanceQuestCount = snapshot.topQuests.size + if (snapshot.activeQuest != null) 1 else 0,
            clairvoyanceHasActive = snapshot.activeQuest != null,
            clairvoyanceStatusMessage = snapshot.statusMessage,
        )
    }
}
