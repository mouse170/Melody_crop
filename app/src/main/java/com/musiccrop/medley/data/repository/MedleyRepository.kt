package com.musiccrop.medley.data.repository

import com.musiccrop.medley.data.local.MatchedSegmentEntity
import com.musiccrop.medley.data.local.MedleyDatabase
import com.musiccrop.medley.data.local.ReferenceTrackEntity
import com.musiccrop.medley.data.local.VideoProjectEntity
import com.musiccrop.medley.domain.model.TrackStatus
import kotlinx.coroutines.flow.Flow

class MedleyRepository(private val db: MedleyDatabase) {

    fun observeAllProjects(): Flow<List<VideoProjectEntity>> =
        db.videoProjectDao().observeAllProjects()

    fun observeProject(projectId: Long): Flow<VideoProjectEntity?> =
        db.videoProjectDao().observeProject(projectId)

    suspend fun getProject(projectId: Long): VideoProjectEntity? =
        db.videoProjectDao().getProject(projectId)

    suspend fun createProject(name: String): Long {
        val now = System.currentTimeMillis()
        return db.videoProjectDao().insert(
            VideoProjectEntity(
                name = name.ifBlank { "未命名影片換音" },
                createdAt = now,
                updatedAt = now
            )
        )
    }

    suspend fun updateProject(project: VideoProjectEntity) {
        db.videoProjectDao().update(project.copy(updatedAt = System.currentTimeMillis()))
    }

    suspend fun deleteProject(project: VideoProjectEntity) {
        db.videoProjectDao().delete(project)
    }

    fun observeTracks(projectId: Long): Flow<List<ReferenceTrackEntity>> =
        db.referenceTrackDao().observeTracks(projectId)

    suspend fun getTracks(projectId: Long): List<ReferenceTrackEntity> =
        db.referenceTrackDao().getTracks(projectId)

    suspend fun getTrack(trackId: Long): ReferenceTrackEntity? =
        db.referenceTrackDao().getTrack(trackId)

    suspend fun addReferenceUrl(projectId: Long, rawUrl: String): Long {
        val extracted = extractFirstUrl(rawUrl) ?: rawUrl.trim()
        val cleanUrl = normalizeSourceUrl(extracted)
        val platform = detectPlatform(cleanUrl)
        return db.referenceTrackDao().insert(
            ReferenceTrackEntity(
                projectId = projectId,
                sourceUrl = cleanUrl,
                platform = platform,
                title = "等待下載...",
                status = TrackStatus.PENDING
            )
        )
    }

    suspend fun updateTrack(track: ReferenceTrackEntity) {
        db.referenceTrackDao().update(track)
    }

    suspend fun deleteTrack(track: ReferenceTrackEntity) {
        db.referenceTrackDao().delete(track)
    }

    fun observeSegments(projectId: Long): Flow<List<MatchedSegmentEntity>> =
        db.matchedSegmentDao().observeSegments(projectId)

    suspend fun getSegments(projectId: Long): List<MatchedSegmentEntity> =
        db.matchedSegmentDao().getSegments(projectId)

    suspend fun replaceSegments(projectId: Long, segments: List<MatchedSegmentEntity>) {
        db.matchedSegmentDao().replaceSegments(projectId, segments)
    }

    suspend fun updateSegment(segment: MatchedSegmentEntity) {
        db.matchedSegmentDao().update(segment)
    }

    companion object {
        private val URL_REGEX = Regex("""https?://[^\s"'<>]+""")
        private val YT_VIDEO_ID_REGEX = Regex("""[?&]v=([A-Za-z0-9_-]{11})""")

        fun extractFirstUrl(text: String): String? = URL_REGEX.find(text)?.value

        /**
         * Strips tracking & radio-mix playlist params (list=, si=, feature=) from YouTube / YouTube Music URLs
         * so yt-dlp resolves single tracks reliably and rapidly.
         */
        fun normalizeSourceUrl(url: String): String {
            val trimmed = url.trim()
            val lower = trimmed.lowercase()
            if ("music.youtube.com/watch" in lower) {
                val vid = YT_VIDEO_ID_REGEX.find(trimmed)?.groupValues?.getOrNull(1)
                if (!vid.isNullOrBlank()) return "https://music.youtube.com/watch?v=$vid"
            } else if ("youtube.com/watch" in lower) {
                val vid = YT_VIDEO_ID_REGEX.find(trimmed)?.groupValues?.getOrNull(1)
                if (!vid.isNullOrBlank()) return "https://www.youtube.com/watch?v=$vid"
            }
            return trimmed
        }

        fun detectPlatform(url: String): String {
            val lower = url.lowercase()
            return when {
                "music.youtube.com" in lower -> "YT_MUSIC"
                "youtube.com" in lower || "youtu.be" in lower -> "YOUTUBE"
                "instagram.com" in lower || "instagr.am" in lower -> "INSTAGRAM"
                else -> "OTHER"
            }
        }
    }
}
