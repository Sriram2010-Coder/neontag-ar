package com.neontag.ar.updater

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.FileProvider
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class ReleaseInfo(
    val tagName: String,
    val title: String,
    val changelog: String,
    val apkDownloadUrl: String,
    val apkFileName: String,
    val apkSizeBytes: Long
)

sealed class UpdateCheckResult {
    data class Available(val release: ReleaseInfo) : UpdateCheckResult()
    data object UpToDate : UpdateCheckResult()
    data object NotConfigured : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

object AppUpdateManager {

    private const val PREFS_NAME = "neontag_updater"
    private const val KEY_REPO = "github_repo" // format: "owner/repo"

    /**
     * Default repository slug (e.g. "your-username/neontag-ar").
     * Leave blank until you publish a GitHub repo, or set it inside Settings → HELP → SET REPO.
     */
    const val DEFAULT_GITHUB_REPO = "Sriram2010-Coder/neontag-ar"

    fun getConfiguredRepo(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_REPO, DEFAULT_GITHUB_REPO).orEmpty().trim()
    }

    fun setConfiguredRepo(context: Context, repoSlug: String) {
        val normalized = normalizeRepoSlug(repoSlug)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_REPO, normalized)
            .apply()
    }

    /** Accepts "owner/repo" or "https://github.com/owner/repo" and returns "owner/repo". */
    fun normalizeRepoSlug(input: String): String {
        return input.trim()
            .removePrefix("https://github.com/")
            .removePrefix("http://github.com/")
            .removeSuffix("/")
            .removeSuffix(".git")
            .trim()
    }

    /**
     * Compares two semantic version tags (e.g., "v1.2.0" vs "1.0.3").
     * Returns true strictly when [remoteTag] is newer than [currentVersion].
     */
    fun isNewerVersion(remoteTag: String, currentVersion: String): Boolean {
        val remoteParts = parseVersionParts(remoteTag)
        val localParts = parseVersionParts(currentVersion)
        val maxLen = maxOf(remoteParts.size, localParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val l = localParts.getOrElse(i) { 0 }
            if (r != l) return r > l
        }
        return false
    }

    private fun parseVersionParts(raw: String): List<Int> {
        val cleaned = raw.trim().removePrefix("v").removePrefix("V")
            .substringBefore('-')
            .substringBefore('+')
        return cleaned.split('.').map { part ->
            part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
        }.ifEmpty { listOf(0) }
    }

    /**
     * Parses a GitHub Releases API JSON response into [ReleaseInfo], picking the first .apk asset.
     */
    fun parseReleaseJson(json: String): ReleaseInfo? {
        val obj = runCatching { JsonParser.parseString(json).asJsonObject }.getOrNull() ?: return null
        val tagName = obj.get("tag_name")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
        if (tagName.isEmpty()) return null

        val assets = obj.getAsJsonArray("assets") ?: return null
        for (el in assets) {
            if (!el.isJsonObject) continue
            val asset = el.asJsonObject
            val name = asset.get("name")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
            val url = asset.get("browser_download_url")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
            if (name.endsWith(".apk", ignoreCase = true) && url.startsWith("https://")) {
                val title = obj.get("name")?.takeIf { !it.isJsonNull }?.asString?.takeIf { it.isNotBlank() }
                    ?: "NeonTag AR $tagName"
                val changelog = obj.get("body")?.takeIf { !it.isJsonNull }?.asString?.takeIf { it.isNotBlank() }
                    ?: "Bug fixes and improvements."
                val size = asset.get("size")?.takeIf { !it.isJsonNull }?.asLong ?: 0L
                return ReleaseInfo(
                    tagName = tagName,
                    title = title,
                    changelog = changelog,
                    apkDownloadUrl = url,
                    apkFileName = name,
                    apkSizeBytes = size
                )
            }
        }
        return null
    }

    suspend fun checkForUpdate(
        context: Context,
        currentVersionName: String,
        repoOverride: String? = null
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        val repo = normalizeRepoSlug(repoOverride ?: getConfiguredRepo(context))
        if (repo.isEmpty() || !repo.contains("/")) {
            return@withContext UpdateCheckResult.NotConfigured
        }

        val apiUrl = "https://api.github.com/repos/$repo/releases/latest"
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 8_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "NeonTagAR-Updater/$currentVersionName")
            }
            val code = conn.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                return@withContext UpdateCheckResult.Error("GitHub returned HTTP $code")
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val release = parseReleaseJson(body)
                ?: return@withContext UpdateCheckResult.Error("Latest release has no .apk asset.")
            if (isNewerVersion(release.tagName, currentVersionName)) {
                UpdateCheckResult.Available(release)
            } else {
                UpdateCheckResult.UpToDate
            }
        } catch (e: Exception) {
            UpdateCheckResult.Error(e.message ?: "Network error while checking updates")
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * Downloads the release APK straight into app-scoped storage and reports progress (0..100).
     */
    suspend fun downloadApk(
        context: Context,
        release: ReleaseInfo,
        onProgress: (percent: Int, downloadedBytes: Long, totalBytes: Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        val baseDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
        val dir = File(baseDir, "updates").apply { mkdirs() }
        val safeName = release.apkFileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val tempFile = File(dir, "$safeName.part")
        val targetFile = File(dir, safeName)

        var conn: HttpURLConnection? = null
        try {
            conn = (URL(release.apkDownloadUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "NeonTagAR-Updater")
            }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                return@withContext Result.failure(IllegalStateException("Download failed: HTTP ${conn.responseCode}"))
            }

            val total = conn.contentLengthLong.takeIf { it > 0 } ?: release.apkSizeBytes
            var downloaded = 0L
            var lastPct = -1

            conn.inputStream.use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        val pct = if (total > 0) ((downloaded * 100L) / total).toInt().coerceIn(0, 100) else 0
                        if (pct != lastPct) {
                            lastPct = pct
                            onProgress(pct, downloaded, total)
                        }
                    }
                    output.flush()
                }
            }
            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
            onProgress(100, downloaded, total.coerceAtLeast(downloaded))
            Result.success(targetFile)
        } catch (e: Exception) {
            tempFile.delete()
            Result.failure(e)
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * Checks Android 8+ "Install unknown apps" permission and either opens that setting once
     * or immediately launches Android's in-app package installer for [apkFile].
     * Returns true if the installer was launched, false if user must grant unknown-sources permission first.
     */
    /**
     * Checks Android 8+ "Install unknown apps" permission, then streams [apkFile] into
     * Android's native PackageInstaller Session API (clean BitChord-style in-app update),
     * falling back to FileProvider ACTION_VIEW if a session cannot be opened.
     */
    fun installApk(context: Context, apkFile: File): Boolean {
        if (!context.packageManager.canRequestPackageInstalls()) {
            val opened = runCatching {
                val permIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(permIntent)
                true
            }.getOrDefault(false)
            if (!opened) {
                runCatching {
                    val fallback = Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:${context.packageName}")
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(fallback)
                }
            }
            return false
        }

        val sessionOk = runCatching {
            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            val sessionId = installer.createSession(params)
            installer.openSession(sessionId).use { session ->
                FileInputStream(apkFile).use { input ->
                    session.openWrite("neontag_update", 0, apkFile.length()).use { out ->
                        input.copyTo(out)
                        session.fsync(out)
                    }
                }
                val callbackIntent = Intent(context, UpdateInstallReceiver::class.java)
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                val sender = PendingIntent.getBroadcast(context, sessionId, callbackIntent, flags).intentSender
                session.commit(sender)
            }
            true
        }.getOrDefault(false)

        if (sessionOk) return true

        val apkUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(installIntent)
        return true
    }
}
