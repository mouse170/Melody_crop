package com.musiccrop.medley.worker

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.musiccrop.medley.MedleyApplication
import com.musiccrop.medley.media.FfmpegVideoDubBuilder
import com.musiccrop.medley.media.MediaStoreVideoSaver
import java.io.File

/**
 * Renders the dubbed MP4 using lossless video copy (-c:v copy).
 * - Preview mode: saves into cacheDir/previews/ for instant in-app ExoPlayer playback.
 * - Export mode: saves to filesDir/exports/ AND inserts into Android Gallery (Movies/MedleyCrop).
 */
class VideoExportWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val projectId = inputData.getLong(KEY_PROJECT_ID, -1L)
        val isPreview = inputData.getBoolean(KEY_IS_PREVIEW, false)
        val dualTrackSyncCheck = inputData.getBoolean(KEY_DUAL_TRACK_SYNC_CHECK, false)
        if (projectId <= 0L) return Result.failure()

        val app = applicationContext as MedleyApplication
        val repo = app.repository
        val project = repo.getProject(projectId) ?: return Result.failure()
        val videoPath = project.videoFilePath
        if (videoPath.isNullOrBlank() || !File(videoPath).exists()) {
            return Result.failure(workDataOf(KEY_ERROR to "找不到原始拍攝影片"))
        }

        val segments = repo.getSegments(projectId)
        val tracks = repo.getTracks(projectId).associateBy { it.id }

        val label = when {
            isPreview && dualTrackSyncCheck -> "正在合成雙軌對拍預覽（原錄音 + 乾淨音樂）..."
            isPreview -> "正在合成預覽影片（無損畫質）..."
            else -> "正在匯出換音影片至相簿..."
        }
        setForeground(createForegroundInfo(label))

        val outDir = if (isPreview) app.downloadManager.previewsDir else app.downloadManager.exportsDir
        val safeName = project.name.replace(Regex("[^a-zA-Z0-9\\u4e00-\\u9fa5_-]"), "_").take(24)
        val fileName = if (isPreview) {
            "preview_dub_${projectId}_${System.currentTimeMillis() % 10000}.mp4"
        } else {
            "${safeName}_clean_${System.currentTimeMillis() / 1000}.mp4"
        }

        // Clean older preview files for this project to save cache space
        if (isPreview) {
            outDir.listFiles()?.filter { it.name.startsWith("preview_dub_${projectId}_") }?.forEach { it.delete() }
        }

        val outputFile = File(outDir, fileName)
        val args = try {
            FfmpegVideoDubBuilder.buildVideoDubArgs(
                videoFile = File(videoPath),
                project = project,
                segments = segments,
                trackById = tracks,
                outputMp4File = outputFile,
                forceDualTrackSyncCheck = isPreview && dualTrackSyncCheck
            )
        } catch (t: Throwable) {
            return Result.failure(workDataOf(KEY_ERROR to (t.message ?: "參數建立失敗")))
        }

        val exec = app.ffmpegExecutor.run(args)
        if (exec.isFailure || !outputFile.exists()) {
            val err = exec.exceptionOrNull()?.message ?: "FFmpeg 影片合成失敗"
            return Result.failure(workDataOf(KEY_ERROR to err))
        }

        var galleryUriStr: String? = null
        if (!isPreview) {
            val saveRes = MediaStoreVideoSaver.saveMp4ToGallery(
                context = applicationContext,
                sourceFile = outputFile,
                displayName = fileName
            )
            galleryUriStr = saveRes.getOrNull()?.toString()
        }

        return Result.success(
            workDataOf(
                KEY_OUTPUT_PATH to outputFile.absolutePath,
                KEY_GALLERY_URI to (galleryUriStr ?: "")
            )
        )
    }

    private fun createForegroundInfo(text: String): ForegroundInfo {
        val notification = NotificationCompat.Builder(
            applicationContext,
            MedleyApplication.CHANNEL_PROCESSING
        )
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("MedleyCrop 影片換音匯出")
            .setContentText(text)
            .setProgress(0, 0, true)
            .setOngoing(true)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val KEY_PROJECT_ID = "project_id"
        const val KEY_IS_PREVIEW = "is_preview"
        const val KEY_DUAL_TRACK_SYNC_CHECK = "dual_track_sync_check"
        const val KEY_OUTPUT_PATH = "output_path"
        const val KEY_GALLERY_URI = "gallery_uri"
        const val KEY_ERROR = "error"
        private const val NOTIFICATION_ID = 2003
    }
}
