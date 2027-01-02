package com.rxdev.automate.system

import android.Manifest
import android.app.AppOpsManager
import android.app.StatusBarManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.rxdev.automate.R
import com.rxdev.automate.darker.DarkerTileService
import java.util.Calendar

object HyperOsHelper {

    fun isXiaomiHyperOs(context: Context): Boolean {
        val mfr = Build.MANUFACTURER.orEmpty()
        val brand = Build.BRAND.orEmpty()
        if (mfr.equals("xiaomi", ignoreCase = true) ||
            brand.equals("xiaomi", ignoreCase = true) ||
            brand.equals("redmi", ignoreCase = true) ||
            brand.equals("poco", ignoreCase = true)
        ) {
            return true
        }
        return runCatching {
            context.packageManager.getPackageInfo("com.miui.securitycenter", 0)
            true
        }.getOrDefault(false)
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(PowerManager::class.java) ?: return false
        return runCatching { pm.isIgnoringBatteryOptimizations(context.packageName) }
            .getOrDefault(false)
    }

    fun canDrawOverlays(context: Context): Boolean = runCatching {
        Settings.canDrawOverlays(context)
    }.getOrDefault(false)

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun openNotificationSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (tryStart(context, intent)) return
        openAppDetails(context)
    }

    fun requestIgnoreBatteryOptimizations(context: Context) {
        val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (tryStart(context, direct)) return

        val listSettings = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (tryStart(context, listSettings)) return
        openAppDetails(context)
    }

    fun openOverlaySettings(context: Context) {
        val direct = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}"),
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (tryStart(context, direct)) return
        openAppDetails(context)
    }

    fun openAccessibilitySettings(context: Context) {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (tryStart(context, intent)) return
        openAppDetails(context)
    }

    fun hasUsageStatsPermission(context: Context): Boolean = runCatching {
        val appOps = context.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
        }
        mode == AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)

    fun openUsageAccessSettings(context: Context) {
        val direct = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (tryStart(context, direct)) return
        val generic = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (tryStart(context, generic)) return
        openAppDetails(context)
    }

    fun queryAppUsageTodayMs(
        context: Context,
        packageName: String,
        nowMs: Long = System.currentTimeMillis(),
    ): Long {
        if (packageName.isBlank() || !hasUsageStatsPermission(context)) return 0L
        return runCatching {
            val usm = context.getSystemService(UsageStatsManager::class.java) ?: return 0L
            val cal = Calendar.getInstance().apply {
                timeInMillis = nowMs
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val startOfDayMs = cal.timeInMillis
            val events = usm.queryEvents(startOfDayMs, nowMs) ?: return 0L
            val ev = UsageEvents.Event()
            var totalMs = 0L
            var sessionStartMs: Long? = null
            var activeClass: String? = null

            while (events.hasNextEvent()) {
                events.getNextEvent(ev)
                val ts = ev.timeStamp
                val type = ev.eventType
                val evPkg = ev.packageName

                if (type == UsageEvents.Event.SCREEN_NON_INTERACTIVE ||
                    type == UsageEvents.Event.KEYGUARD_SHOWN
                ) {
                    val start = sessionStartMs
                    if (start != null) {
                        totalMs += (ts - start).coerceAtLeast(0L)
                        sessionStartMs = null
                        activeClass = null
                    }
                    continue
                }

                if (evPkg == packageName) {
                    when (type) {
                        UsageEvents.Event.ACTIVITY_RESUMED -> {
                            if (sessionStartMs == null) {
                                sessionStartMs = ts
                            }
                            activeClass = ev.className
                        }
                        UsageEvents.Event.ACTIVITY_PAUSED,
                        UsageEvents.Event.ACTIVITY_STOPPED,
                        -> {
                            val start = sessionStartMs
                            if (start != null && (activeClass == null || ev.className == activeClass || type == UsageEvents.Event.ACTIVITY_STOPPED)) {
                                totalMs += (ts - start).coerceAtLeast(0L)
                                sessionStartMs = null
                                activeClass = null
                            }
                        }
                    }
                } else if (type == UsageEvents.Event.ACTIVITY_RESUMED && sessionStartMs != null) {
                    // User switched to a different app; close open session cleanly.
                    totalMs += (ts - sessionStartMs).coerceAtLeast(0L)
                    sessionStartMs = null
                    activeClass = null
                }
            }
            totalMs
        }.getOrDefault(0L)
    }

    fun openXiaomiAutostartSettings(context: Context) {
        val candidates = listOf(
            Intent().apply {
                component = ComponentName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.autostart.AutoStartManagementActivity",
                )
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent("miui.intent.action.APP_PERM_EDITOR").apply {
                setClassName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.permissions.PermissionsEditorActivity",
                )
                putExtra("extra_pkgname", context.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
        )
        if (candidates.any { tryStart(context, it) }) return
        openAppDetails(context)
    }

    fun openXiaomiBatterySettings(context: Context) {
        val label = runCatching {
            val ai = context.packageManager.getApplicationInfo(context.packageName, 0)
            context.packageManager.getApplicationLabel(ai).toString()
        }.getOrDefault("RxDev Automate")

        val candidates = listOf(
            Intent().apply {
                component = ComponentName(
                    "com.miui.powerkeeper",
                    "com.miui.powerkeeper.ui.HiddenAppsConfigActivity",
                )
                putExtra("package_name", context.packageName)
                putExtra("package_label", label)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent().apply {
                component = ComponentName(
                    "com.miui.powerkeeper",
                    "com.miui.powerkeeper.ui.PowerHideModeActivity",
                )
                putExtra("package_name", context.packageName)
                putExtra("package_label", label)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
        )
        if (candidates.any { tryStart(context, it) }) return
        openAppDetails(context)
    }

    fun openXiaomiOtherPermissions(context: Context) {
        val candidates = listOf(
            Intent("miui.intent.action.APP_PERM_EDITOR").apply {
                setClassName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.permissions.PermissionsEditorActivity",
                )
                putExtra("extra_pkgname", context.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent("miui.intent.action.APP_PERM_EDITOR").apply {
                setClassName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.permissions.AppPermissionsEditorActivity",
                )
                putExtra("extra_pkgname", context.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
        )
        if (candidates.any { tryStart(context, it) }) return
        openAppDetails(context)
    }

    fun openAppDetails(context: Context) {
        val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        tryStart(context, details)
    }

    fun requestAddDarkerTile(context: Context, onResult: (String) -> Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val sbm = context.getSystemService(StatusBarManager::class.java)
            if (sbm != null) {
                runCatching {
                    sbm.requestAddTileService(
                        ComponentName(context, DarkerTileService::class.java),
                        "Darker",
                        Icon.createWithResource(context, R.drawable.ic_tile_darker),
                        context.mainExecutor,
                    ) { code ->
                        val msg = when (code) {
                            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ->
                                "Darker tile added to Quick Settings"
                            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED ->
                                "Darker tile is already in Quick Settings"
                            else -> "Edit Quick Settings to drag the Darker tile in"
                        }
                        onResult(msg)
                    }
                    return
                }
            }
        }
        onResult("Swipe down twice, tap Edit, and drag the Darker tile into Quick Settings.")
    }

    private fun tryStart(context: Context, intent: Intent): Boolean = runCatching {
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}
