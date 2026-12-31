package com.rxdev.automate.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

data class UpdateDownloadProgress(
    val downloadedBytes: Long,
    val totalBytes: Long,
)

data class AutomateUpdateUiState(
    val installedVersionCode: Long,
    val installedVersionName: String,
    val repo: String,
    val branch: String,
    val autoCheckEnabled: Boolean,
    val checking: Boolean = false,
    val lastCheckedMs: Long? = null,
    val lastError: String? = null,
    val statusMessage: String? = null,
    val manifest: AutomateReleaseManifest? = null,
    val updateAvailable: Boolean = false,
    val downloadProgress: UpdateDownloadProgress? = null,
    val needsUnknownSourcesPermission: Boolean = false,
)

class UpdateManager(
    context: Context,
    private val repository: UpdateRepository = UpdateRepository(),
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val checkMutex = Mutex()
    private val downloadMutex = Mutex()

    private val _uiState: MutableStateFlow<AutomateUpdateUiState>
    val uiState: StateFlow<AutomateUpdateUiState>
        get() = _uiState.asStateFlow()

    init {
        val (code, name) = readInstalledVersion()
        val branch = prefs.getString(KEY_BRANCH, UpdateRepository.DEFAULT_BRANCH)
            ?.takeIf { it == "main" || it == "dev" } ?: UpdateRepository.DEFAULT_BRANCH
        val autoCheck = prefs.getBoolean(KEY_AUTO_CHECK, true)
        val lastChecked = prefs.getLong(KEY_LAST_CHECKED_MS, 0L).takeIf { it > 0L }
        val cached = prefs.getString(KEY_CACHED_MANIFEST, null)?.let { raw ->
            runCatching { json.decodeFromString(AutomateReleaseManifest.serializer(), raw) }.getOrNull()
        }
        _uiState = MutableStateFlow(
            recompute(
                AutomateUpdateUiState(
                    installedVersionCode = code,
                    installedVersionName = name,
                    repo = UpdateRepository.DEFAULT_REPO,
                    branch = branch,
                    autoCheckEnabled = autoCheck,
                    lastCheckedMs = lastChecked,
                    manifest = cached,
                    needsUnknownSourcesPermission = !canInstallPackages(),
                ),
            ),
        )
    }

    fun refreshPermissionState() {
        _uiState.update { it.copy(needsUnknownSourcesPermission = !canInstallPackages()) }
    }

    fun canInstallPackages(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || appContext.packageManager.canRequestPackageInstalls()

    fun openUnknownSourcesSettings(context: Context = appContext) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${appContext.packageName}"),
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    fun setAutoCheckEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_CHECK, enabled).apply()
        _uiState.update { it.copy(autoCheckEnabled = enabled) }
    }

    suspend fun setBranch(branch: String): Result<AutomateReleaseManifest> {
        val next = if (branch.equals("main", ignoreCase = true)) "main" else "dev"
        prefs.edit().putString(KEY_BRANCH, next).apply()
        _uiState.update {
            it.copy(
                branch = next,
                lastError = null,
                statusMessage = "Switched channel to $next",
            )
        }
        return checkForUpdates(silent = false)
    }

    suspend fun checkIfStale(minIntervalMs: Long = STALE_INTERVAL_MS) {
        val st = _uiState.value
        if (!st.autoCheckEnabled) return
        val elapsed = System.currentTimeMillis() - (st.lastCheckedMs ?: 0L)
        if (st.lastCheckedMs == null || elapsed >= minIntervalMs) {
            checkForUpdates(silent = true)
        }
    }

    suspend fun checkForUpdates(silent: Boolean = false): Result<AutomateReleaseManifest> = checkMutex.withLock {
        _uiState.update {
            it.copy(
                checking = true,
                lastError = if (silent) it.lastError else null,
                statusMessage = if (silent) it.statusMessage else null,
            )
        }
        val st = _uiState.value
        val result = repository.fetchManifest(st.repo, st.branch)
        result.onSuccess { manifest ->
            val now = System.currentTimeMillis()
            prefs.edit()
                .putLong(KEY_LAST_CHECKED_MS, now)
                .putString(KEY_CACHED_MANIFEST, json.encodeToString(manifest))
                .apply()
            _uiState.update { cur ->
                val updated = recompute(
                    cur.copy(
                        checking = false,
                        lastCheckedMs = now,
                        lastError = null,
                        manifest = manifest,
                        needsUnknownSourcesPermission = !canInstallPackages(),
                    ),
                )
                if (!silent) {
                    updated.copy(
                        statusMessage = if (updated.updateAvailable) {
                            "Update available: v${manifest.versionName} (${manifest.versionCode})"
                        } else {
                            "Up to date (v${cur.installedVersionName})"
                        },
                    )
                } else {
                    updated
                }
            }
        }.onFailure { err ->
            Log.w(TAG, "Update check failed: ${err.message}")
            _uiState.update { cur ->
                cur.copy(
                    checking = false,
                    lastError = if (silent) cur.lastError else (err.message ?: "Failed to check GitHub"),
                )
            }
        }
        result
    }

    suspend fun downloadAndInstall(activityContext: Context): Result<Unit> = downloadMutex.withLock {
        val st = _uiState.value
        val manifest = st.manifest ?: return Result.failure(IllegalStateException("Check for updates first"))

        if (!canInstallPackages()) {
            _uiState.update {
                it.copy(
                    needsUnknownSourcesPermission = true,
                    statusMessage = "Allow 'Install unknown apps', then tap Install again.",
                )
            }
            openUnknownSourcesSettings(activityContext)
            return Result.failure(SecurityException("Install unknown apps permission required"))
        }

        val url = manifest.downloadUrl.replace(Regex("/(main|dev)/Releases/"), "/${st.branch}/Releases/")
        val fileName = manifest.file.substringAfterLast('/').replace(Regex("[^A-Za-z0-9._-]"), "_")
            .ifBlank { "rxdev-automate.apk" }
        val destFile = File(File(appContext.cacheDir, "updates"), fileName)

        _uiState.update {
            it.copy(
                lastError = null,
                statusMessage = "Downloading v${manifest.versionName}...",
                downloadProgress = UpdateDownloadProgress(0L, manifest.sizeBytes),
            )
        }

        val dl = repository.downloadVerifiedFile(
            downloadUrl = url,
            expectedSha256 = manifest.sha256,
            destinationFile = destFile,
            expectedSizeBytes = manifest.sizeBytes,
            onProgress = { d, t ->
                _uiState.update { cur -> cur.copy(downloadProgress = UpdateDownloadProgress(d, t)) }
            },
        )
        dl.onFailure { err ->
            _uiState.update { cur ->
                cur.copy(
                    downloadProgress = null,
                    lastError = err.message ?: "Download failed",
                )
            }
            return Result.failure(err)
        }

        return try {
            withContext(Dispatchers.Main) {
                val uri = FileProvider.getUriForFile(
                    appContext,
                    "${appContext.packageName}.fileprovider",
                    destFile,
                )
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                activityContext.startActivity(intent)
            }
            _uiState.update {
                it.copy(
                    downloadProgress = null,
                    statusMessage = "Installer opened for v${manifest.versionName}.",
                )
            }
            Result.success(Unit)
        } catch (t: Throwable) {
            _uiState.update {
                it.copy(
                    downloadProgress = null,
                    lastError = "Unable to launch installer: ${t.message}",
                )
            }
            Result.failure(t)
        }
    }

    private fun recompute(state: AutomateUpdateUiState): AutomateUpdateUiState {
        val m = state.manifest
        val available = m != null && m.versionCode.toLong() > state.installedVersionCode
        return state.copy(updateAvailable = available)
    }

    private fun readInstalledVersion(): Pair<Long, String> = runCatching {
        val info = appContext.packageManager.getPackageInfo(appContext.packageName, 0)
        PackageInfoCompat.getLongVersionCode(info) to (info.versionName ?: "1.0.0")
    }.getOrDefault(1L to "1.0.0")

    companion object {
        private const val TAG = "AutomateUpdater"
        private const val PREFS_NAME = "rxdev_automate_updates"
        private const val KEY_BRANCH = "branch"
        private const val KEY_AUTO_CHECK = "auto_check"
        private const val KEY_LAST_CHECKED_MS = "last_checked_ms"
        private const val KEY_CACHED_MANIFEST = "cached_manifest"
        private const val STALE_INTERVAL_MS = 6L * 60L * 60L * 1000L
    }
}
