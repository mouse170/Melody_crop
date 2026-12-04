package com.musiccrop.medley.media

import com.musiccrop.medley.data.local.MatchedSegmentEntity
import com.musiccrop.medley.data.local.ReferenceTrackEntity
import com.musiccrop.medley.data.local.VideoProjectEntity
import com.musiccrop.medley.domain.model.TrackStatus
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class FfmpegVideoDubBuilderTest {

    @Test
    fun `builds lossless video copy command with ambient mix and adelay`() {
        val project = VideoProjectEntity(
            id = 1L,
            name = "Dance Cover",
            videoFilePath = "/data/videos/project_1.mp4",
            ambientRetentionRatio = 0.15f,
            keepOriginalOnUnmatched = true,
            boundaryFadeMs = 300L
        )
        val tracks = mapOf(
            10L to ReferenceTrackEntity(
                id = 10L,
                projectId = 1L,
                sourceUrl = "https://youtu.be/songA",
                platform = "YOUTUBE",
                title = "Song A",
                localAudioPath = "/data/downloads/track_10/audio.m4a",
                durationMs = 180_000L,
                status = TrackStatus.READY
            )
        )
        val segments = listOf(
            MatchedSegmentEntity(
                id = 1L,
                projectId = 1L,
                referenceTrackId = 10L,
                orderIndex = 0,
                videoStartMs = 2_000L,
                videoEndMs = 15_000L,
                songStartMs = 42_500L,
                fineOffsetMs = -30L,
                confidence = 0.92f,
                enabled = true
            )
        )

        val args = FfmpegVideoDubBuilder.buildVideoDubArgs(
            videoFile = File("/data/videos/project_1.mp4"),
            project = project,
            segments = segments,
            trackById = tracks,
            outputMp4File = File("/data/exports/out.mp4")
        )

        assertTrue(args.contains("-c:v"))
        assertTrue(args.contains("copy"))
        val filterGraph = args[args.indexOf("-filter_complex") + 1]
        assertTrue(filterGraph.contains("between(t,2.000,15.000)"))
        assertTrue(filterGraph.contains("0.150,1.000"))
        assertTrue(filterGraph.contains("atrim=start=42.470:duration=13.000"))
        assertTrue(filterGraph.contains("adelay=2000|2000"))
        assertTrue(filterGraph.contains("amix=inputs=2:duration=first:normalize=0"))
    }
}
