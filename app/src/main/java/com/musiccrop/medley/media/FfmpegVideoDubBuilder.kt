package com.musiccrop.medley.media

import com.musiccrop.medley.data.local.MatchedSegmentEntity
import com.musiccrop.medley.data.local.ReferenceTrackEntity
import com.musiccrop.medley.data.local.VideoProjectEntity
import java.io.File
import java.util.Locale

/**
 * Builds FFmpeg commands for:
 *  1) Fast 11.025 kHz mono WAV decoding for acoustic fingerprinting
 *  2) Lossless video stream copy (-c:v copy) with precision-aligned audio track replacement
 */
object FfmpegVideoDubBuilder {

    /**
     * Decodes a video or audio file into 11.025 kHz Mono 16-bit PCM WAV for fast fingerprinting.
     */
    fun buildDecodeToFingerprintWavArgs(inputFile: File, outputWavFile: File): List<String> {
        return listOf(
            "-y",
            "-i", inputFile.absolutePath,
            "-vn",
            "-ac", "1",
            "-ar", "11025",
            "-acodec", "pcm_s16le",
            outputWavFile.absolutePath
        )
    }

    /**
     * Builds a lossless-video (-c:v copy) FFmpeg command that replaces matched segments
     * of [videoFile] with aligned clean reference tracks, respecting ambient retention
     * and unmatched-segment original audio preservation.
     */
    fun buildVideoDubArgs(
        videoFile: File,
        project: VideoProjectEntity,
        segments: List<MatchedSegmentEntity>,
        trackById: Map<Long, ReferenceTrackEntity>,
        outputMp4File: File,
        forceDualTrackSyncCheck: Boolean = false
    ): List<String> {
        val activeSegments = segments
            .filter { it.enabled && it.confidence >= 0.50f && it.videoEndMs > it.videoStartMs }
            .mapNotNull { seg ->
                val path = trackById[seg.referenceTrackId]?.localAudioPath
                if (path.isNullOrBlank()) null else seg to path
            }
            .sortedBy { it.first.videoStartMs }

        require(activeSegments.isNotEmpty()) { "沒有信心度達 50% 以上且已啟用的匹配音訊片段可供替換" }

        val args = mutableListOf(
            "-y",
            "-i", videoFile.absolutePath
        )

        activeSegments.forEach { (_, audioPath) ->
            args.add("-i")
            args.add(audioPath)
        }

        val ambientVol = project.ambientRetentionRatio.coerceIn(0f, 0.5f)
        val unmatchedVol = if (project.keepOriginalOnUnmatched) 1.0f else ambientVol
        val fadeSec = (project.boundaryFadeMs.coerceIn(50L, 1500L)) / 1000.0

        val filterParts = mutableListOf<String>()

        // 1. Original video audio track:
        //    - In dual-track sync-check preview mode: keep original recorded audio at 0.50 volume
        //      throughout the video so the user can hear both tracks simultaneously to verify sync.
        //    - When fully replacing original audio (ambientVol == 0 and !keepOriginalOnUnmatched),
        //      strictly mute [0:a] to 0 so zero recorded noise leaks through while preserving exact duration.
        if (forceDualTrackSyncCheck) {
            filterParts.add(
                "[0:a]aformat=sample_rates=44100:channel_layouts=stereo,volume=0.500[orig]"
            )
        } else if (ambientVol <= 0.001f && !project.keepOriginalOnUnmatched) {
            filterParts.add(
                "[0:a]aformat=sample_rates=44100:channel_layouts=stereo,volume=0[orig]"
            )
        } else {
            val insideExpr = activeSegments.joinToString("+") { (seg, _) ->
                val s = formatSec(seg.videoStartMs / 1000.0)
                val e = formatSec(seg.videoEndMs / 1000.0)
                "between(t,$s,$e)"
            }
            val ambStr = String.format(Locale.US, "%.3f", ambientVol)
            val unmStr = String.format(Locale.US, "%.3f", unmatchedVol)
            val volExpr = "if(gt($insideExpr,0),$ambStr,$unmStr)"

            filterParts.add(
                "[0:a]aformat=sample_rates=44100:channel_layouts=stereo," +
                    "volume='$volExpr':eval=frame[orig]"
            )
        }

        // 2. Each matched clean song segment: trim -> smooth crossfade overlap -> adelay to videoStartMs
        val mixInputs = mutableListOf("[orig]")
        val halfFadeMs = (project.boundaryFadeMs.coerceIn(50L, 1500L)) / 2L
        activeSegments.forEachIndexed { idx, (seg, _) ->
            val inputIdx = idx + 1
            val hasAdjacentPrev = idx > 0 && (seg.videoStartMs - activeSegments[idx - 1].first.videoEndMs) <= 50L
            val hasAdjacentNext = idx < activeSegments.lastIndex && (activeSegments[idx + 1].first.videoStartMs - seg.videoEndMs) <= 50L

            // Overlap adjacent boundaries by halfFadeMs so crossfades stay seamless with no volume dip
            val leadPadMs = if (hasAdjacentPrev) minOf(halfFadeMs, seg.videoStartMs, seg.effectiveSongStartMs) else 0L
            val tailPadMs = if (hasAdjacentNext) halfFadeMs else 0L

            val effectiveVideoStartMs = (seg.videoStartMs - leadPadMs).coerceAtLeast(0L)
            val effectiveSongStartMs = (seg.effectiveSongStartMs - leadPadMs).coerceAtLeast(0L)
            val segDurSec = (((seg.videoEndMs - seg.videoStartMs) + leadPadMs + tailPadMs) / 1000.0).coerceAtLeast(0.1)
            val songStartSec = (effectiveSongStartMs / 1000.0).coerceAtLeast(0.0)
            val actualFade = minOf(fadeSec, segDurSec / 3.0)
            val fadeOutStart = (segDurSec - actualFade).coerceAtLeast(0.0)
            val delayMs = effectiveVideoStartMs

            val segLabel = "[seg$idx]"
            filterParts.add(
                "[$inputIdx:a]atrim=start=${formatSec(songStartSec)}:duration=${formatSec(segDurSec)}," +
                    "asetpts=PTS-STARTPTS," +
                    "aformat=sample_rates=44100:channel_layouts=stereo," +
                    "afade=t=in:st=0:d=${formatSec(actualFade)}," +
                    "afade=t=out:st=${formatSec(fadeOutStart)}:d=${formatSec(actualFade)}," +
                    "adelay=${delayMs}|${delayMs}$segLabel"
            )
            mixInputs.add(segLabel)
        }

        // 3. Mix original ambient envelope + all delayed clean segments, keeping exact video duration
        filterParts.add(
            "${mixInputs.joinToString("")}amix=inputs=${mixInputs.size}:duration=first:normalize=0," +
                "alimiter=limit=0.95[aout]"
        )

        args.add("-filter_complex")
        args.add(filterParts.joinToString(";"))
        args.add("-map")
        args.add("0:v:0")
        args.add("-map")
        args.add("[aout]")
        args.add("-c:v")
        args.add("copy")
        args.add("-c:a")
        args.add("aac")
        args.add("-b:a")
        args.add("256k")
        args.add("-movflags")
        args.add("+faststart")
        args.add(outputMp4File.absolutePath)

        return args
    }

    private fun formatSec(sec: Double): String = String.format(Locale.US, "%.3f", sec.coerceAtLeast(0.0))
}
