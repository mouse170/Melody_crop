package com.musiccrop.medley.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.musiccrop.medley.domain.model.MatchStatus
import com.musiccrop.medley.domain.model.TrackStatus

@Entity(tableName = "video_projects")
data class VideoProjectEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** Local private copy of the user's recorded video so FFmpeg & ExoPlayer always have stable file access */
    val videoFilePath: String? = null,
    val videoDisplayName: String? = null,
    val videoDurationMs: Long = 0L,
    /** 0.0f = 100% clean replacement; 0.0f..0.5f = retain ambient live sound (applause, footsteps) */
    val ambientRetentionRatio: Float = 0.0f,
    /** Default false: completely mute original recorded audio and replace with matched YouTube/IG tracks */
    val keepOriginalOnUnmatched: Boolean = false,
    /** Fade duration (ms) at segment boundaries for smooth audio transitions */
    val boundaryFadeMs: Long = 350L,
    val matchStatus: MatchStatus = MatchStatus.IDLE,
    val matchError: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "reference_tracks",
    foreignKeys = [
        ForeignKey(
            entity = VideoProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("projectId")]
)
data class ReferenceTrackEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val sourceUrl: String,
    val platform: String, // "YOUTUBE", "INSTAGRAM", "OTHER"
    val title: String = "等待下載...",
    val localAudioPath: String? = null,
    val durationMs: Long = 0L,
    val status: TrackStatus = TrackStatus.PENDING,
    val errorMessage: String? = null,
    val addedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "matched_segments",
    foreignKeys = [
        ForeignKey(
            entity = VideoProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = ReferenceTrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["referenceTrackId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("projectId"), Index("referenceTrackId")]
)
data class MatchedSegmentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val referenceTrackId: Long,
    val orderIndex: Int,
    /** Segment boundaries on the recorded video's timeline (ms) */
    val videoStartMs: Long,
    val videoEndMs: Long,
    /** Base aligned start position in the clean reference song (ms) */
    val songStartMs: Long,
    /** User millisecond fine-tuning offset (+/- ms applied to songStartMs) */
    val fineOffsetMs: Long = 0L,
    val confidence: Float = 0f,
    val matchedHashCount: Int = 0,
    val enabled: Boolean = true
) {
    val effectiveSongStartMs: Long
        get() = (songStartMs + fineOffsetMs).coerceAtLeast(0L)
}
