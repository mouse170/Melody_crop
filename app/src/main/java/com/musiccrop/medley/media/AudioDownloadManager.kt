package com.musiccrop.medley.media

import android.content.Context
import android.net.Uri
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class DownloadedAudio(
    val title: String,
    val file: File
)

/**
 * Wraps youtubedl-android for audio-only downloads from YouTube and Instagram,
 * yt-dlp in-app self-updates, and optional cookies.txt import for gated Instagram links.
 */
class AudioDownloadManager(private val context: Context) {

    val downloadsDir: File
        get() = File(context.filesDir, "downloads").apply { mkdirs() }

    val exportsDir: File
        get() = File(context.filesDir, "exports").apply { mkdirs() }

    val previewsDir: File
        get() = File(context.cacheDir, "previews").apply { mkdirs() }

    val cookiesFile: File
        get() = File(context.filesDir, "cookies.txt")

    fun hasCookies(): Boolean = cookiesFile.exists() && cookiesFile.length() > 0L

    suspend fun importCookies(sourceUri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                cookiesFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            } ?: error("無法讀取所選的 cookies.txt 檔案")
            Unit
        }
    }

    suspend fun clearCookies() = withContext(Dispatchers.IO) {
        if (cookiesFile.exists()) cookiesFile.delete()
    }

    suspend fun updateYtDlp(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val status = YoutubeDL.getInstance()
                .updateYoutubeDL(context, YoutubeDL.UpdateChannel.STABLE)
            when (status) {
                YoutubeDL.UpdateStatus.DONE -> "yt-dlp 已更新至最新版本"
                YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE -> "yt-dlp 目前已是最新版本"
                else -> "更新狀態：$status"
            }
        }
    }

    /**
     * Downloads audio-only stream as M4A for a YouTube, YouTube Music, or Instagram URL.
     * If a music.youtube.com download fails (e.g., YTM-specific restriction), automatically retries
     * via standard www.youtube.com with the same video ID.
     */
    suspend fun downloadAudioOnly(
        url: String,
        trackId: Long,
        onProgress: (Float) -> Unit = {}
    ): Result<DownloadedAudio> = withContext(Dispatchers.IO) {
        val primary = executeDownload(url, trackId, onProgress)
        if (primary.isSuccess) return@withContext primary

        val fallbackUrl = buildYoutubeMusicFallbackUrl(url)
        if (fallbackUrl != null) {
            return@withContext executeDownload(fallbackUrl, trackId, onProgress)
        }
        primary
    }

    private fun buildYoutubeMusicFallbackUrl(url: String): String? {
        if (!url.contains("music.youtube.com", ignoreCase = true)) return null
        return url.replace("music.youtube.com", "www.youtube.com", ignoreCase = true)
    }

    private fun executeDownload(
        url: String,
        trackId: Long,
        onProgress: (Float) -> Unit
    ): Result<DownloadedAudio> = runCatching {
        val outDir = File(downloadsDir, "track_$trackId").apply {
            if (exists()) deleteRecursively()
            mkdirs()
        }

        // 1. Fetch title metadata first
        val info = runCatching {
            val infoReq = YoutubeDLRequest(url).apply {
                addOption("--no-playlist")
                if (hasCookies()) addOption("--cookies", cookiesFile.absolutePath)
            }
            YoutubeDL.getInstance().getInfo(infoReq)
        }.getOrNull()

        val resolvedTitle = info?.title?.takeIf { it.isNotBlank() } ?: "Track #$trackId"

        // 2. Download audio-only stream and remux/extract to m4a
        val outTemplate = File(outDir, "audio.%(ext)s").absolutePath
        val request = YoutubeDLRequest(url).apply {
            addOption("--no-playlist")
            addOption("-f", "bestaudio[ext=m4a]/bestaudio/best")
            addOption("-x")
            addOption("--audio-format", "m4a")
            addOption("--audio-quality", "0")
            addOption("-o", outTemplate)
            if (hasCookies()) {
                addOption("--cookies", cookiesFile.absolutePath)
            }
        }

        YoutubeDL.getInstance().execute(request, "track_$trackId") { progress, _, _ ->
            if (progress >= 0f) {
                onProgress((progress / 100f).coerceIn(0f, 1f))
            }
        }

        val audioFile = outDir.listFiles()
            ?.firstOrNull { it.isFile && it.length() > 0L && it.name.startsWith("audio.") }
            ?: error("下載完成但找不到音檔輸出，請確認連結是否有效或需要匯入 cookies.txt")

        DownloadedAudio(title = resolvedTitle, file = audioFile)
    }
}
