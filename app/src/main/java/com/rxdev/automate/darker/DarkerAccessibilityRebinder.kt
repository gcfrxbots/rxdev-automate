package com.rxdev.automate.darker

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat

/**
 * Optional self-healing helper that safely forces Android/HyperOS to rebind
 * [DarkerAccessibilityService] when the user has granted WRITE_SECURE_SETTINGS via ADB.
 * Never modifies or removes any other enabled accessibility services.
 */
object DarkerAccessibilityRebinder {
    private const val TAG = "DarkerRebinder"
    private const val MIN_REBIND_INTERVAL_MS = 10_000L
    private const val REENABLE_DELAY_MS = 200L

    @Volatile
    private var lastRebindAttemptMs: Long = 0L

    fun removeServiceFromEnabledList(currentFlat: String?, targetFlat: String): String {
        if (currentFlat.isNullOrBlank()) return ""
        return currentFlat
            .split(':')
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.equals(targetFlat, ignoreCase = true) }
            .joinToString(":")
    }

    fun addServiceToEnabledList(currentFlat: String?, targetFlat: String): String {
        val entries = currentFlat
            .orEmpty()
            .split(':')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toMutableList()
        if (entries.none { it.equals(targetFlat, ignoreCase = true) }) {
            entries.add(targetFlat)
        }
        return entries.joinToString(":")
    }

    fun hasWriteSecureSettings(context: Context): Boolean = runCatching {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_SECURE_SETTINGS,
        ) == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    fun tryAutoRebind(context: Context, handler: Handler): Boolean {
        val appContext = context.applicationContext
        if (DarkerAccessibilityService.isConnected.value) return false
        if (!hasWriteSecureSettings(appContext)) return false

        val now = SystemClock.elapsedRealtime()
        if (now - lastRebindAttemptMs < MIN_REBIND_INTERVAL_MS) return false
        lastRebindAttemptMs = now

        val targetFlat = ComponentName(appContext, DarkerAccessibilityService::class.java).flattenToString()
        val resolver = appContext.contentResolver
        val current = runCatching {
            Settings.Secure.getString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        }.getOrNull()

        val withoutTarget = removeServiceFromEnabledList(current, targetFlat)
        val withTarget = addServiceToEnabledList(withoutTarget, targetFlat)

        return runCatching {
            Settings.Secure.putString(
                resolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                withoutTarget,
            )
            handler.postDelayed(
                {
                    runCatching {
                        val latest = Settings.Secure.getString(
                            resolver,
                            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                        )
                        val restored = addServiceToEnabledList(latest, targetFlat)
                        Settings.Secure.putString(
                            resolver,
                            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                            restored.ifEmpty { withTarget },
                        )
                        Settings.Secure.putInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
                        Log.i(TAG, "Auto-rebound DarkerAccessibilityService")
                    }.onFailure { err ->
                        Log.w(TAG, "Failed to restore accessibility service entry: ${err.message}")
                    }
                },
                REENABLE_DELAY_MS,
            )
            true
        }.onFailure { err ->
            Log.w(TAG, "Unable to auto-rebind DarkerAccessibilityService: ${err.message}")
        }.getOrDefault(false)
    }
}
