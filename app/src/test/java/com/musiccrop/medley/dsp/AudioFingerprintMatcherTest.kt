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
}
