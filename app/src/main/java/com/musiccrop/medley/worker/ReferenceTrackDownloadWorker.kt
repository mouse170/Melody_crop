package com.musiccrop.medley.worker

import android.content.Context
import android.content.pm.ServiceInfo
import android.media.MediaMetadataRetriever
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.musiccrop.medley.MedleyApplication
import com.musiccrop.medley.domain.model.TrackStatus

/**
 * Downloads clean audio-only reference tracks from YouTube or Instagram via yt-dlp.
 */
class ReferenceTrackDownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val trackId = inputData.getLong(KEY_TRACK_ID, -1L)
        if (trackId <= 0L) return Result.failure()

        val app = applicationContext as MedleyApplication
        val repo = app.repository
        val track = repo.getTrack(trackId) ?: return Result.failure()

        setForeground(createForegroundInfo("正在下載已知歌曲音源..."))
        repo.updateTrack(track.copy(status = TrackStatus.DOWNLOADING, errorMessage = null))

        val downloadResult = app.downloadManager.downloadAudioOnly(
            url = track.sourceUrl,
            trackId = trackId
        )

        if (downloadResult.isFailure) {
            val msg = downloadResult.exceptionOrNull()?.message ?: "下載失敗"
            repo.updateTrack(track.copy(status = TrackStatus.FAILED, errorMessage = msg))
            return Result.failure(workDataOf(KEY_ERROR to msg))
        }

        val downloaded = downloadResult.getOrThrow()
        val durationMs = readMediaDurationMs(downloaded.file.absolutePath)

        val latest = repo.getTrack(trackId) ?: track
        repo.updateTrack(
            latest.copy(
                title = downloaded.title,
                localAudioPath = downloaded.file.absolutePath,
                durationMs = durationMs,
                status = TrackStatus.READY,
                errorMessage = null
            )
        )
        return Result.success()
    }

    private fun readMediaDurationMs(path: String): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(path)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Throwable) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun createForegroundInfo(text: String): ForegroundInfo {
        val notification = NotificationCompat.Builder(
            applicationContext,
            MedleyApplication.CHANNEL_PROCESSING
        )
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("MedleyCrop 音源下載")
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
        const val KEY_TRACK_ID = "track_id"
        const val KEY_ERROR = "error"
        private const val NOTIFICATION_ID = 2001
    }
}
