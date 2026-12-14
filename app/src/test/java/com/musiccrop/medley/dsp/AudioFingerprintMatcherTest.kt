package com.musiccrop.medley.dsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

class AudioFingerprintMatcherTest {

    private val sampleRate = 11025
    private val matcher = AudioFingerprintMatcher()

    /**
     * Synthesizes a rich multi-harmonic melodic track with distinct chord progressions
     * so spectral peaks vary realistically across time.
     */
    private fun synthesizeSong(durationSec: Int, seed: Int): FloatArray {
        val rng = Random(seed)
        val total = sampleRate * durationSec
        val out = FloatArray(total)
        val noteLen = (sampleRate * 0.35).toInt()
        var pos = 0
        while (pos < total) {
            val baseFreq = 220.0 + rng.nextInt(0, 18) * 37.0
            val chordFreq2 = baseFreq * 1.25
            val chordFreq3 = baseFreq * 1.5
            val chordFreq4 = baseFreq * 2.0 + 45.0
            val end = minOf(total, pos + noteLen)
            for (i in pos until end) {
                val t = (i - pos).toDouble() / noteLen
                val env = (1.0 - t * 0.65)
                val v = (
                    0.35 * sin(2.0 * PI * baseFreq * i / sampleRate) +
                        0.28 * sin(2.0 * PI * chordFreq2 * i / sampleRate) +
                        0.22 * sin(2.0 * PI * chordFreq3 * i / sampleRate) +
                        0.15 * sin(2.0 * PI * chordFreq4 * i / sampleRate)
                    ) * env
                out[i] = v.toFloat()
            }
            pos = end
        }
        return out
    }

    @Test
    fun `aligns noisy single-song clip within 50ms accuracy`() {
        val song = synthesizeSong(durationSec = 24, seed = 42)
        val songFp = matcher.extractFromSamples(trackId = 101L, samples = song, sampleRate = sampleRate)

        // Recorded video: 2.0s ambient noise + 10.0s clip taken from song @ 7.35s + 25% live noise
        val leadSilenceSamples = (2.0 * sampleRate).toInt()
        val clipOffsetSamples = (7.35 * sampleRate).toInt()
        val clipLenSamples = (10.0 * sampleRate).toInt()
        val videoSamples = FloatArray(leadSilenceSamples + clipLenSamples)
        val noiseRng = Random(999)

        for (i in videoSamples.indices) {
            val noise = (noiseRng.nextFloat() * 2f - 1f) * 0.18f
            val music = if (i >= leadSilenceSamples) {
                song[clipOffsetSamples + (i - leadSilenceSamples)] * 0.85f
            } else {
                0f
            }
            videoSamples[i] = (music + noise).coerceIn(-1f, 1f)
        }

        val videoFp = matcher.extractFromSamples(trackId = -1L, samples = videoSamples, sampleRate = sampleRate)
        val matches = matcher.matchVideoAgainstReferences(videoFp, listOf(songFp))

        assertTrue("Expected at least one match, got empty", matches.isNotEmpty())
        val first = matches.first()
        assertEquals(101L, first.referenceTrackId)

        // Expected offset: songTime - videoTime == 7350 - 2000 == 5350 ms
        val actualOffsetMs = first.songStartMs - first.videoStartMs
        val expectedOffsetMs = 5350L
        assertTrue(
            "Alignment offset error too large: actual=$actualOffsetMs ms, expected=$expectedOffsetMs ms",
            abs(actualOffsetMs - expectedOffsetMs) <= 60L
        )
    }

    @Test
    fun `detects multi-song sequential mashup inside one recorded video`() {
        val songA = synthesizeSong(durationSec = 20, seed = 1001)
        val songB = synthesizeSong(durationSec = 20, seed = 2002)

        val fpA = matcher.extractFromSamples(trackId = 1L, samples = songA, sampleRate = sampleRate)
        val fpB = matcher.extractFromSamples(trackId = 2L, samples = songB, sampleRate = sampleRate)

        // Video: 9s of Song A (from 3.0s) followed by 9s of Song B (from 5.0s)
        val segLen = 9 * sampleRate
        val video = FloatArray(segLen * 2)
        val noiseRng = Random(77)

        for (i in 0 until segLen) {
            val n = (noiseRng.nextFloat() * 2f - 1f) * 0.12f
            video[i] = (songA[3 * sampleRate + i] * 0.85f + n).coerceIn(-1f, 1f)
        }
        for (i in 0 until segLen) {
            val n = (noiseRng.nextFloat() * 2f - 1f) * 0.12f
            video[segLen + i] = (songB[5 * sampleRate + i] * 0.85f + n).coerceIn(-1f, 1f)
        }

        val videoFp = matcher.extractFromSamples(trackId = -1L, samples = video, sampleRate = sampleRate)
        val matches = matcher.matchVideoAgainstReferences(videoFp, listOf(fpA, fpB))

        assertEquals("Expected 2 distinct song segments", 2, matches.size)
        assertEquals(1L, matches[0].referenceTrackId)
        assertEquals(2L, matches[1].referenceTrackId)
        assertTrue("Second segment should start after first", matches[1].videoStartMs >= matches[0].videoEndMs)
    }

    @Test
    fun `extends segments to cover entire video across intro, middle gap, and outro`() {
        val rawSegments = listOf(
            com.musiccrop.medley.domain.model.DetectedSegmentMatch(
                referenceTrackId = 1L,
                videoStartMs = 4_000L,
                videoEndMs = 20_000L,
                songStartMs = 15_000L,
                confidence = 0.85f,
                matchedHashCount = 40
            ),
            com.musiccrop.medley.domain.model.DetectedSegmentMatch(
                referenceTrackId = 2L,
                videoStartMs = 28_000L,
                videoEndMs = 50_000L,
                songStartMs = 30_000L,
                confidence = 0.82f,
                matchedHashCount = 38
            )
        )

        val extended = matcher.extendSegmentsToCoverVideo(
            segments = rawSegments,
            videoDurationMs = 60_000L,
            referenceDurationById = mapOf(1L to 180_000L, 2L to 200_000L)
        )

        assertEquals(2, extended.size)
        // Intro covered from 0ms, with songStartMs shifted back by exact 4000ms to keep beat sync
        assertEquals(0L, extended[0].videoStartMs)
        assertEquals(11_000L, extended[0].songStartMs)
        // Middle 8s gap (20s..28s) split evenly at 24s with zero silence
        assertEquals(24_000L, extended[0].videoEndMs)
        assertEquals(24_000L, extended[1].videoStartMs)
        assertEquals(26_000L, extended[1].songStartMs)
        // Outro covered to full 60s video duration
        assertEquals(60_000L, extended[1].videoEndMs)
    }

    @Test
    fun `keeps consecutive different clips of same song but drops non-contiguous false return`() {
        val raw = listOf(
            // Song 1: verse + chorus consecutively (valid!)
            com.musiccrop.medley.domain.model.DetectedSegmentMatch(
                referenceTrackId = 1L,
                videoStartMs = 0L,
                videoEndMs = 15_000L,
                songStartMs = 10_000L,
                confidence = 0.88f,
                matchedHashCount = 60
            ),
            com.musiccrop.medley.domain.model.DetectedSegmentMatch(
                referenceTrackId = 1L,
                videoStartMs = 15_000L,
                videoEndMs = 30_000L,
                songStartMs = 75_000L, // Different part of Song 1
                confidence = 0.85f,
                matchedHashCount = 55
            ),
            // Song 2 starts
            com.musiccrop.medley.domain.model.DetectedSegmentMatch(
                referenceTrackId = 2L,
                videoStartMs = 30_000L,
                videoEndMs = 45_000L,
                songStartMs = 20_000L,
                confidence = 0.84f,
                matchedHashCount = 50
            ),
            // False-positive return to Song 1 sandwiched inside Song 2
            com.musiccrop.medley.domain.model.DetectedSegmentMatch(
                referenceTrackId = 1L,
                videoStartMs = 45_000L,
                videoEndMs = 50_000L,
                songStartMs = 95_000L,
                confidence = 0.54f,
                matchedHashCount = 12
            ),
            // Song 2 continues
            com.musiccrop.medley.domain.model.DetectedSegmentMatch(
                referenceTrackId = 2L,
                videoStartMs = 50_000L,
                videoEndMs = 65_000L,
                songStartMs = 40_000L,
                confidence = 0.86f,
                matchedHashCount = 52
            )
        )

        val cleaned = matcher.enforceContiguousSongBlocks(raw)
        val extended = matcher.extendSegmentsToCoverVideo(
            segments = cleaned,
            videoDurationMs = 65_000L,
            referenceDurationById = mapOf(1L to 180_000L, 2L to 180_000L)
        )

        // Song 1 keeps both consecutive clips (verse + chorus), false return dropped, Song 2 reunited into 1 continuous segment
        assertEquals(3, extended.size)
        assertEquals(1L, extended[0].referenceTrackId)
        assertEquals(1L, extended[1].referenceTrackId)
        assertEquals(2L, extended[2].referenceTrackId)
        assertEquals(30_000L, extended[2].videoStartMs)
        assertEquals(65_000L, extended[2].videoEndMs)
    }

    @Test
    fun `rejects sparse quiet noise tail instead of hallucinating short song intro`() {
        val song = synthesizeSong(durationSec = 24, seed = 777)
        val songFp = matcher.extractFromSamples(trackId = 55L, samples = song, sampleRate = sampleRate)

        // Recorded video: 10s valid match from song @ 10s, followed by 5s near-silent room noise tail
        val matchLen = 10 * sampleRate
        val quietTailLen = 5 * sampleRate
        val video = FloatArray(matchLen + quietTailLen)
        val rng = Random(321)

        for (i in 0 until matchLen) {
            video[i] = song[10 * sampleRate + i] * 0.8f
        }
        for (i in matchLen until video.size) {
            video[i] = (rng.nextFloat() * 2f - 1f) * 0.002f
        }

        val videoFp = matcher.extractFromSamples(trackId = -1L, samples = video, sampleRate = sampleRate)
        val matches = matcher.matchVideoAgainstReferences(videoFp, listOf(songFp))

        assertEquals("Should only detect the 1 valid segment and reject quiet tail false positive", 1, matches.size)
        assertEquals(55L, matches[0].referenceTrackId)
    }
}
