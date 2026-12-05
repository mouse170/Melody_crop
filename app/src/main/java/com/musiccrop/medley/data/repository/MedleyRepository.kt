package com.musiccrop.medley.data.repository

import com.musiccrop.medley.data.local.MatchedSegmentEntity
import com.musiccrop.medley.data.local.MedleyDatabase
import com.musiccrop.medley.data.local.ReferenceTrackEntity
import com.musiccrop.medley.data.local.VideoProjectEntity
import com.musiccrop.medley.domain.model.TrackStatus
import kotlinx.coroutines.flow.Flow
import java.io.File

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

    fun observeAllReadyTracks(): Flow<List<ReferenceTrackEntity>> =
        db.referenceTrackDao().observeAllReadyTracks()

    suspend fun countTracksUsingFile(localAudioPath: String): Int =
        db.referenceTrackDao().countTracksUsingFile(localAudioPath)

    suspend fun clearAudioPathReferences(localAudioPath: String) {
        db.referenceTrackDao().clearAudioPathReferences(
            localAudioPath = localAudioPath,
            status = TrackStatus.PENDING,
            errorMessage = "本機歌曲檔案已刪除，點擊重試可重新下載"
        )
    }

    /**
     * Adds a reference URL to [projectId]. If an identical normalized URL (without tracking params)
     * has already been downloaded and its local audio file exists, reuses the cached file directly
     * and returns `trackId to true` (skipping download).
     */
    suspend fun addOrReuseReferenceUrl(projectId: Long, rawUrl: String): Pair<Long, Boolean> {
        val extracted = extractFirstUrl(rawUrl) ?: rawUrl.trim()
        val cleanUrl = normalizeSourceUrl(extracted)
        val platform = detectPlatform(cleanUrl)

        val cached = db.referenceTrackDao().findLatestReadyByUrl(cleanUrl)
        val cachedPath = cached?.localAudioPath
        if (cached != null && !cachedPath.isNullOrBlank() && File(cachedPath).let { it.exists() && it.length() > 0L }) {
            val reusedId = db.referenceTrackDao().insert(
                ReferenceTrackEntity(
                    projectId = projectId,
                    sourceUrl = cleanUrl,
                    platform = platform,
                    title = cached.title,
                    localAudioPath = cachedPath,
                    durationMs = cached.durationMs,
                    status = TrackStatus.READY,
                    errorMessage = null
                )
            )
            return reusedId to true
        }

        val trackId = db.referenceTrackDao().insert(
            ReferenceTrackEntity(
                projectId = projectId,
                sourceUrl = cleanUrl,
                platform = platform,
                title = "等待下載...",
                status = TrackStatus.PENDING
            )
        )
        return trackId to false
    }

    suspend fun addLocalReferenceTrack(
        projectId: Long,
        title: String,
        localAudioPath: String,
        durationMs: Long
    ): Long {
        return db.referenceTrackDao().insert(
            ReferenceTrackEntity(
                projectId = projectId,
                sourceUrl = "local://${File(localAudioPath).name}",
                platform = "LOCAL",
                title = title,
                localAudioPath = localAudioPath,
                durationMs = durationMs,
                status = TrackStatus.READY,
                errorMessage = null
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
        private val YOUTU_BE_ID_REGEX = Regex("""youtu\.be/([A-Za-z0-9_-]{11})""")
        private val YT_SHORTS_ID_REGEX = Regex("""youtube\.com/shorts/([A-Za-z0-9_-]{11})""")
        private val IG_PATH_REGEX = Regex("""^(https?://(?:www\.)?(?:instagram\.com|instagr\.am)/[^?#]+)""", RegexOption.IGNORE_CASE)

        fun extractFirstUrl(text: String): String? = URL_REGEX.find(text)?.value

        /**
         * Strips tracking & radio-mix playlist params (si=, list=, feature=, igsh=, utm_*, etc.)
         * from YouTube, YouTube Music, and Instagram URLs for reliable deduplication & fast resolving.
         */
        fun normalizeSourceUrl(url: String): String {
            val trimmed = url.trim()
            val lower = trimmed.lowercase()
            when {
                "music.youtube.com/watch" in lower -> {
                    val vid = YT_VIDEO_ID_REGEX.find(trimmed)?.groupValues?.getOrNull(1)
                    if (!vid.isNullOrBlank()) return "https://music.youtube.com/watch?v=$vid"
                }
                "youtu.be/" in lower -> {
                    val vid = YOUTU_BE_ID_REGEX.find(trimmed)?.groupValues?.getOrNull(1)
                    if (!vid.isNullOrBlank()) return "https://www.youtube.com/watch?v=$vid"
                }
                "youtube.com/shorts/" in lower -> {
                    val vid = YT_SHORTS_ID_REGEX.find(trimmed)?.groupValues?.getOrNull(1)
                    if (!vid.isNullOrBlank()) return "https://www.youtube.com/watch?v=$vid"
                }
                "youtube.com/watch" in lower -> {
                    val vid = YT_VIDEO_ID_REGEX.find(trimmed)?.groupValues?.getOrNull(1)
                    if (!vid.isNullOrBlank()) return "https://www.youtube.com/watch?v=$vid"
                }
                "instagram.com/" in lower || "instagr.am/" in lower -> {
                    val base = IG_PATH_REGEX.find(trimmed)?.groupValues?.getOrNull(1)
                    if (!base.isNullOrBlank()) return base.trimEnd('/') + "/"
                }
            }
            return trimmed.substringBefore("?utm_").substringBefore("&utm_")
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
