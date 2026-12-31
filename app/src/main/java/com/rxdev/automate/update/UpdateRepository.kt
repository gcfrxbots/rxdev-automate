package com.rxdev.automate.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

@Serializable
data class AutomateReleaseManifest(
    val schemaVersion: Int = 1,
    val repo: String = UpdateRepository.DEFAULT_REPO,
    val branch: String = UpdateRepository.DEFAULT_BRANCH,
    val updatedAtUtc: String = "",
    val versionCode: Int,
    val versionName: String,
    val file: String = "rxdev-automate.apk",
    val downloadUrl: String,
    val sha256: String,
    val sizeBytes: Long = 0L,
    val notes: String = "",
)

class UpdateRepository(
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val json: Json = defaultJson,
) {
    suspend fun fetchManifest(
        repo: String = DEFAULT_REPO,
        branch: String = DEFAULT_BRANCH,
    ): Result<AutomateReleaseManifest> = withContext(Dispatchers.IO) {
        val url = manifestUrl(repo, branch)
        runCatching {
            val bustUrl = "$url?_t=${System.currentTimeMillis()}"
            val req = Request.Builder()
                .url(bustUrl)
                .header("Cache-Control", "no-cache")
                .header("Accept", "application/json")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IOException("HTTP ${resp.code} fetching $url")
                }
                val body = resp.body?.string() ?: throw IOException("Empty manifest body")
                json.decodeFromString(AutomateReleaseManifest.serializer(), body)
            }
        }
    }

    suspend fun downloadVerifiedFile(
        downloadUrl: String,
        expectedSha256: String,
        destinationFile: File,
        expectedSizeBytes: Long = 0L,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): Result<File> = withContext(Dispatchers.IO) {
        val parent = destinationFile.parentFile
        if (parent != null && !parent.exists()) parent.mkdirs()
        val tempFile = File(parent ?: File("."), "${destinationFile.name}.tmp")
        if (tempFile.exists()) tempFile.delete()

        try {
            val normalizedExpected = expectedSha256.trim().lowercase()
            require(normalizedExpected.isNotBlank()) { "Missing expected SHA-256 checksum" }

            val req = Request.Builder()
                .url(downloadUrl)
                .header("Cache-Control", "no-cache")
                .get()
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IOException("HTTP ${resp.code} downloading $downloadUrl")
                }
                val body = resp.body ?: throw IOException("Empty download body")
                val headerLen = body.contentLength().takeIf { it > 0L } ?: 0L
                val totalBytes = if (headerLen > 0L) headerLen else expectedSizeBytes

                val digest = MessageDigest.getInstance("SHA-256")
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var downloaded = 0L

                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            downloaded += read
                            onProgress(downloaded, totalBytes)
                        }
                        output.fd.sync()
                    }
                }

                val actual = digest.digest().toHexLower()
                if (!actual.equals(normalizedExpected, ignoreCase = true)) {
                    tempFile.delete()
                    return@withContext Result.failure(
                        IllegalStateException("SHA-256 mismatch: expected $normalizedExpected, got $actual"),
                    )
                }
            }

            if (destinationFile.exists()) destinationFile.delete()
            if (!tempFile.renameTo(destinationFile)) {
                tempFile.copyTo(destinationFile, overwrite = true)
                tempFile.delete()
            }
            Result.success(destinationFile)
        } catch (t: Throwable) {
            tempFile.delete()
            Result.failure(t)
        }
    }

    companion object {
        const val DEFAULT_REPO = "gcfrxbots/rxdev-automate"
        const val DEFAULT_BRANCH = "main"

        fun manifestUrl(
            repo: String = DEFAULT_REPO,
            branch: String = DEFAULT_BRANCH,
        ): String = "https://raw.githubusercontent.com/$repo/$branch/Releases/manifest.json"

        private val defaultJson = Json { ignoreUnknownKeys = true }

        private fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .build()

        private fun ByteArray.toHexLower(): String {
            val chars = CharArray(size * 2)
            val hex = "0123456789abcdef"
            for (i in indices) {
                val v = this[i].toInt() and 0xFF
                chars[i * 2] = hex[v ushr 4]
                chars[i * 2 + 1] = hex[v and 0x0F]
            }
            return String(chars)
        }
    }
}
