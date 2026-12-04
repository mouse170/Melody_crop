package com.musiccrop.medley.domain.model

enum class TrackStatus {
    PENDING,
    DOWNLOADING,
    READY,
    FAILED
}

enum class MatchStatus {
    IDLE,
    MATCHING,
    DONE,
    FAILED
}

/**
 * Result of acoustic fingerprint alignment between a recorded video segment and a clean reference song.
 */
data class DetectedSegmentMatch(
    val referenceTrackId: Long,
    val videoStartMs: Long,
    val videoEndMs: Long,
    /** Position in the clean reference song corresponding to [videoStartMs] */
    val songStartMs: Long,
    /** Normalized match confidence score in [0.0, 1.0] */
    val confidence: Float,
    val matchedHashCount: Int
)
