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
import com.musiccrop.medley.data.local.MatchedSegmentEntity
import com.musiccrop.medley.domain.model.MatchStatus
import com.musiccrop.medley.domain.model.TrackStatus
import com.musiccrop.medley.dsp.AudioFingerprint
import com.musiccrop.medley.media.FfmpegVideoDubBuilder
import java.io.File

/**
 * Extracts acoustic fingerprints from the recorded video and all ready reference songs,
 * then detects single or multi-song matched segments with millisecond-level alignment.
 */
class VideoAudioMatchWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val projectId = inputData.getLong(KEY_PROJECT_ID, -1L)
        if (projectId <= 0L) return Result.failure()

        val app = applicationContext as MedleyApplication
        val repo = app.repository
        val project = repo.getProject(projectId) ?: return Result.failure()
        val videoPath = project.videoFilePath
        if (videoPath.isNullOrBlank() || !File(videoPath).exists()) {
            val err = "尚未選擇拍攝影片，請先從相簿匯入影片"
            repo.updateProject(project.copy(matchStatus = MatchStatus.FAILED, matchError = err))
            return Result.failure(workDataOf(KEY_ERROR to err))
        }

        val readyTracks = repo.getTracks(projectId).filter {
            it.status == TrackStatus.READY && !it.localAudioPath.isNullOrBlank() && File(it.localAudioPath).exists()
        }
        if (readyTracks.isEmpty()) {
            val err = "尚未有下載完成的已知歌曲音源"
            repo.updateProject(project.copy(matchStatus = MatchStatus.FAILED, matchError = err))
            return Result.failure(workDataOf(KEY_ERROR to err))
        }

        repo.updateProject(project.copy(matchStatus = MatchStatus.MATCHING, matchError = null))
        setForeground(createForegroundInfo("正在解碼影片音軌並萃取聲紋...", 15))

        val videoWav = File(applicationContext.cacheDir, "fp_video_${projectId}.wav")
        return try {
            val decodeVideoArgs = FfmpegVideoDubBuilder.buildDecodeToFingerprintWavArgs(
                inputFile = File(videoPath),
                outputWavFile = videoWav
            )
            val videoDecode = app.ffmpegExecutor.run(decodeVideoArgs)
            if (videoDecode.isFailure) {
                throw videoDecode.exceptionOrNull() ?: IllegalStateException("影片音軌解碼失敗（請確認影片包含聲音）")
            }

            val videoFp = app.fingerprintMatcher.extractFromWav(trackId = -1L, wavFile = videoWav)
            videoWav.delete()

            val refFingerprints = mutableListOf<AudioFingerprint>()
            readyTracks.forEachIndexed { idx, track ->
                val pct = 25 + ((idx + 1) * 50) / readyTracks.size
                setForeground(createForegroundInfo("正在分析已知歌曲 (${idx + 1}/${readyTracks.size})：${track.title}", pct))
                val songWav = File(applicationContext.cacheDir, "fp_song_${track.id}.wav")
                try {
                    val args = FfmpegVideoDubBuilder.buildDecodeToFingerprintWavArgs(
                        inputFile = File(track.localAudioPath!!),
                        outputWavFile = songWav
                    )
                    val res = app.ffmpegExecutor.run(args)
                    if (res.isSuccess && songWav.exists()) {
                        refFingerprints.add(app.fingerprintMatcher.extractFromWav(track.id, songWav))
                    }
                } finally {
                    if (songWav.exists()) songWav.delete()
                }
            }

            setForeground(createForegroundInfo("正在比對聲紋與精修對齊時間...", 85))
            val matches = app.fingerprintMatcher.matchVideoAgainstReferences(videoFp, refFingerprints)

            val entities = matches.mapIndexed { idx, m ->
                MatchedSegmentEntity(
                    projectId = projectId,
                    referenceTrackId = m.referenceTrackId,
                    orderIndex = idx,
                    videoStartMs = m.videoStartMs,
                    videoEndMs = m.videoEndMs,
                    songStartMs = m.songStartMs,
                    fineOffsetMs = 0L,
                    confidence = m.confidence,
                    matchedHashCount = m.matchedHashCount,
                    enabled = true
                )
            }

            repo.replaceSegments(projectId, entities)
            val latestProject = repo.getProject(projectId) ?: project
            if (entities.isEmpty()) {
                repo.updateProject(
                    latestProject.copy(
                        matchStatus = MatchStatus.FAILED,
                        matchError = "未在影片中辨識到相符的已知歌曲區段，請確認已匯入正確歌曲或現場音樂音量足夠清晰"
                    )
                )
                Result.failure(workDataOf(KEY_ERROR to "未辨識到相符區段"))
            } else {
                repo.updateProject(
                    latestProject.copy(
                        videoDurationMs = videoFp.durationMs,
                        matchStatus = MatchStatus.DONE,
                        matchError = null
                    )
                )
                Result.success(workDataOf(KEY_MATCH_COUNT to entities.size))
            }
        } catch (t: Throwable) {
            val msg = t.message ?: "聲紋辨識失敗"
            val latestProject = repo.getProject(projectId) ?: project
            repo.updateProject(latestProject.copy(matchStatus = MatchStatus.FAILED, matchError = msg))
            Result.failure(workDataOf(KEY_ERROR to msg))
        } finally {
            if (videoWav.exists()) videoWav.delete()
        }
    }

    private fun createForegroundInfo(text: String, progress: Int): ForegroundInfo {
        val notification = NotificationCompat.Builder(
            applicationContext,
            MedleyApplication.CHANNEL_PROCESSING
        )
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("MedleyCrop 聲紋辨識對齊")
            .setContentText(text)
            .setProgress(100, progress, false)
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
        const val KEY_MATCH_COUNT = "match_count"
        const val KEY_ERROR = "error"
        private const val NOTIFICATION_ID = 2002
    }
}
