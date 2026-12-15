package com.musiccrop.medley.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.musiccrop.medley.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class AppReleaseInfo(
    val tagName: String,
    val versionName: String,
    val releaseNotes: String,
    val apkDownloadUrl: String,
    val apkSizeBytes: Long
)

/**
 * Checks GitHub Releases (`mouse170/Melody_crop`) for newer signed APK builds,
 * downloads the APK with progress callbacks, and launches the Android package installer.
 */
class AppUpdateManager(private val context: Context) {

    suspend fun checkLatestRelease(): Result<AppReleaseInfo?> = withContext(Dispatchers.IO) {
        runCatching {
            val url = URL(LATEST_RELEASE_API)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 15_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "MedleyCrop-Android/${BuildConfig.VERSION_NAME}")
            }

            val code = conn.responseCode
            if (code == 404) {
                return@runCatching null
            }
            if (code !in 200..299) {
                error("檢查更新失敗（HTTP $code）")
            }

            val bodyText = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()

            val parsed = parseReleaseJson(bodyText) ?: return@runCatching null
            if (isNewerVersion(parsed.versionName, BuildConfig.VERSION_NAME)) {
                parsed
            } else {
                null
            }
        }
    }

    suspend fun downloadUpdateApk(
        downloadUrl: String,
        onProgress: (Float) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val updateDir = File(context.cacheDir, "updates").apply {
                if (exists()) deleteRecursively()
                mkdirs()
            }
            val targetApk = File(updateDir, "medleycrop_update.apk")

            var currentUrl = downloadUrl
            var conn: HttpURLConnection
            var redirects = 0
            while (true) {
                conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    setRequestProperty("User-Agent", "MedleyCrop-Android/${BuildConfig.VERSION_NAME}")
                }
                val code = conn.responseCode
                if (code in 301..308) {
                    val loc = conn.getHeaderField("Location") ?: error("無效的重導向網址")
                    conn.disconnect()
                    currentUrl = loc
                    redirects++
                    if (redirects > 8) error("下載重導向次數過多")
                } else {
                    break
                }
            }

            if (conn.responseCode !in 200..299) {
                error("下載更新失敗（HTTP ${conn.responseCode}）")
            }

            val totalBytes = conn.contentLengthLong
            var downloadedBytes = 0L
            val buf = ByteArray(16 * 1024)

            conn.inputStream.use { input ->
                FileOutputStream(targetApk).use { output ->
                    while (true) {
                        val read = input.read(buf)
                        if (read < 0) break
                        output.write(buf, 0, read)
                        downloadedBytes += read
                        if (totalBytes > 0L) {
                            onProgress((downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                }
            }
            conn.disconnect()

            require(targetApk.exists() && targetApk.length() > 1024L) {
                "下載的 APK 檔案不完整"
            }
            onProgress(1f)
            targetApk
        }
    }

    fun canRequestPackageInstalls(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun buildInstallPermissionSettingsIntent(): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildInstallApkIntent(apkFile: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    companion object {
        const val GITHUB_OWNER = "mouse170"
        const val GITHUB_REPO = "Melody_crop"
        const val LATEST_RELEASE_API = "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"

        private val TAG_NAME_REGEX = Regex(""""tag_name"\s*:\s*"([^"]+)"""")
        private val BODY_REGEX = Regex(""""body"\s*:\s*"((?:[^"\\]|\\.)*)"""")
        private val ASSET_URL_REGEX = Regex(""""browser_download_url"\s*:\s*"([^"]+\.apk)"""", RegexOption.IGNORE_CASE)
        private val ASSET_SIZE_REGEX = Regex(""""size"\s*:\s*(\d+)""")

        fun parseReleaseJson(jsonText: String): AppReleaseInfo? {
            val tagName = TAG_NAME_REGEX.find(jsonText)?.groupValues?.getOrNull(1)?.trim()
                ?: return null
            val apkMatch = ASSET_URL_REGEX.find(jsonText) ?: return null
            val apkUrl = apkMatch.groupValues[1].trim()
            if (apkUrl.isBlank()) return null

            // Look for "size" near the matched APK asset block
            val searchStart = (apkMatch.range.first - 500).coerceAtLeast(0)
            val searchEnd = (apkMatch.range.last + 250).coerceAtMost(jsonText.length)
            val windowSlice = jsonText.substring(searchStart, searchEnd)
            val apkSize = ASSET_SIZE_REGEX.findAll(windowSlice).lastOrNull()
                ?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L

            val rawBody = BODY_REGEX.find(jsonText)?.groupValues?.getOrNull(1).orEmpty()
            val releaseNotes = rawBody
                .replace("\\r\\n", "\n")
                .replace("\\n", "\n")
                .replace("\\\"", "\"")
                .replace("\\\\", "\\")
                .trim()

            return AppReleaseInfo(
                tagName = tagName,
                versionName = tagName.removePrefix("v").removePrefix("V"),
                releaseNotes = releaseNotes,
                apkDownloadUrl = apkUrl,
                apkSizeBytes = apkSize
            )
        }

        /**
         * Compares dotted numeric version strings (e.g. "0.1.0.12" vs "0.1.0.11" or "0.1.0").
         */
        fun isNewerVersion(remoteVersion: String, currentVersion: String): Boolean {
            val rParts = remoteVersion.removePrefix("v").removePrefix("V")
                .split(".").map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
            val cParts = currentVersion.removePrefix("v").removePrefix("V")
                .split(".").map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
            val maxLen = maxOf(rParts.size, cParts.size)
            for (i in 0 until maxLen) {
                val r = rParts.getOrElse(i) { 0 }
                val c = cParts.getOrElse(i) { 0 }
                if (r > c) return true
                if (r < c) return false
            }
            return false
        }
    }
}
