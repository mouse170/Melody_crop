package com.musiccrop.medley.dsp

import com.musiccrop.medley.domain.model.DetectedSegmentMatch
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sqrt

/**
 * Compact acoustic fingerprint extracted from 11.025 kHz Mono PCM audio.
 */
data class AudioFingerprint(
    val trackId: Long,
    val sampleRate: Int,
    val hopSize: Int,
    val durationMs: Long,
    /** Parallel primitive arrays for low-GC hash storage */
    val hashes: IntArray,
    val anchorFrames: IntArray,
    /** Per-frame RMS energy envelope for millisecond-level cross-correlation refinement */
    val frameRms: FloatArray
) {
    val msPerFrame: Double get() = (hopSize * 1000.0) / sampleRate.toDouble()
}

/**
 * Pure Kotlin Shazam-style constellation spectral-peak fingerprinter and multi-segment aligner.
 * Supports:
 *  - Single-song clip alignment with ambient noise / room reverb resistance
 *  - Multi-song sequential mashup/performance detection inside one recorded video
 *  - Sub-frame envelope cross-correlation refinement (+/- 20 ms precision)
 */
class AudioFingerprintMatcher(
    private val fftSize: Int = 1024,
    private val hopSize: Int = 256,
    private val minHashVotesPerWindow: Int = 14,
    private val minConfidence: Float = 0.50f,
    private val minSegmentDurationMs: Long = 3_000L,
    private val minQuietRmsGate: Float = 0.004f
) {
    private val window = Fft.hannWindow(fftSize)

    // 6 logarithmic frequency bands (bin indices for 11025 Hz / 1024 FFT -> ~10.77 Hz/bin)
    // Covers ~150 Hz to ~4800 Hz, rejecting low-end handling rumble and high-end hiss.
    private val bandEdges = intArrayOf(14, 28, 56, 112, 224, 340, 450)

    fun extractFromWav(trackId: Long, wavFile: File): AudioFingerprint {
        val header = PcmWaveReader.parseHeader(wavFile)
        val totalFrames = header.totalFrames
        val estimatedSpecFrames = max(16, (totalFrames / hopSize).toInt())

        val peaksPerFrame = ArrayList<IntArray>(estimatedSpecFrames)
        val rmsList = ArrayList<Float>(estimatedSpecFrames)

        val ring = FloatArray(fftSize)
        var ringFill = 0
        var hopCounter = 0
        val real = FloatArray(fftSize)
        val imag = FloatArray(fftSize)
        val mag = FloatArray(fftSize / 2)

        PcmWaveReader.streamMonoChunks(wavFile, header) { chunk, count ->
            for (i in 0 until count) {
                val s = chunk[i]
                if (ringFill < fftSize) {
                    ring[ringFill++] = s
                } else {
                    System.arraycopy(ring, 1, ring, 0, fftSize - 1)
                    ring[fftSize - 1] = s
                }
                hopCounter++
                if (ringFill == fftSize && hopCounter >= hopSize) {
                    hopCounter = 0
                    extractFramePeaks(ring, real, imag, mag, peaksPerFrame, rmsList)
                }
            }
        }

        return buildFingerprintFromPeaks(
            trackId = trackId,
            sampleRate = header.sampleRate,
            durationMs = header.durationMs,
            peaksPerFrame = peaksPerFrame,
            rmsList = rmsList
        )
    }

    /**
     * In-memory PCM overload for fast JUnit testing.
     */
    fun extractFromSamples(trackId: Long, samples: FloatArray, sampleRate: Int): AudioFingerprint {
        val durationMs = (samples.size.toLong() * 1000L) / sampleRate
        val peaksPerFrame = ArrayList<IntArray>(max(16, samples.size / hopSize))
        val rmsList = ArrayList<Float>(max(16, samples.size / hopSize))

        val frame = FloatArray(fftSize)
        val real = FloatArray(fftSize)
        val imag = FloatArray(fftSize)
        val mag = FloatArray(fftSize / 2)

        var pos = 0
        while (pos + fftSize <= samples.size) {
            System.arraycopy(samples, pos, frame, 0, fftSize)
            extractFramePeaks(frame, real, imag, mag, peaksPerFrame, rmsList)
            pos += hopSize
        }

        return buildFingerprintFromPeaks(
            trackId = trackId,
            sampleRate = sampleRate,
            durationMs = durationMs,
            peaksPerFrame = peaksPerFrame,
            rmsList = rmsList
        )
    }

    private fun extractFramePeaks(
        frame: FloatArray,
        real: FloatArray,
        imag: FloatArray,
        mag: FloatArray,
        peaksOut: MutableList<IntArray>,
        rmsOut: MutableList<Float>
    ) {
        var energySum = 0.0
        for (i in 0 until fftSize) {
            val s = frame[i]
            energySum += s * s
            real[i] = s * window[i]
            imag[i] = 0f
        }
        val rms = sqrt(energySum / fftSize).toFloat()
        rmsOut.add(rms)

        // Skip near-silent / background-hiss frames so quiet intro/outro tails don't generate noise hashes
        if (rms < minQuietRmsGate) {
            peaksOut.add(IntArray(0))
            return
        }

        Fft.fft(real, imag)
        Fft.magnitudeSpectrum(real, imag, mag)

        val bandPeaks = IntArray(bandEdges.size - 1) { -1 }
        val bandMags = FloatArray(bandEdges.size - 1)
        var magSum = 0f
        var validBands = 0

        for (b in 0 until bandEdges.size - 1) {
            val startBin = bandEdges[b].coerceAtMost(mag.size - 1)
            val endBin = bandEdges[b + 1].coerceAtMost(mag.size - 1)
            var maxBin = -1
            var maxVal = 0f
            for (k in startBin until endBin) {
                if (mag[k] > maxVal) {
                    maxVal = mag[k]
                    maxBin = k
                }
            }
            if (maxBin >= 0 && maxVal > 1e-4f) {
                bandPeaks[b] = maxBin
                bandMags[b] = maxVal
                magSum += maxVal
                validBands++
            }
        }

        val threshold = if (validBands > 0) (magSum / validBands) * 0.72f else Float.MAX_VALUE
        val kept = IntArray(validBands)
        var count = 0
        for (b in bandPeaks.indices) {
            if (bandPeaks[b] >= 0 && bandMags[b] >= threshold) {
                kept[count++] = bandPeaks[b]
            }
        }
        peaksOut.add(if (count == kept.size) kept else kept.copyOf(count))
    }

    private fun buildFingerprintFromPeaks(
        trackId: Long,
        sampleRate: Int,
        durationMs: Long,
        peaksPerFrame: List<IntArray>,
        rmsList: List<Float>
    ): AudioFingerprint {
        val hashBuf = ArrayList<Int>(peaksPerFrame.size * 6)
        val frameBuf = ArrayList<Int>(peaksPerFrame.size * 6)

        val minDelta = 3
        val maxDelta = 42
        val maxFanOut = 5

        for (t1 in peaksPerFrame.indices) {
            val anchors = peaksPerFrame[t1]
            if (anchors.isEmpty()) continue
            val tEnd = min(peaksPerFrame.size - 1, t1 + maxDelta)

            for (f1 in anchors) {
                var pairs = 0
                for (t2 in (t1 + minDelta)..tEnd) {
                    val targets = peaksPerFrame[t2]
                    for (f2 in targets) {
                        val dt = t2 - t1
                        val hash = ((f1 and 0x3FF) shl 20) or ((f2 and 0x3FF) shl 10) or (dt and 0x3FF)
                        hashBuf.add(hash)
                        frameBuf.add(t1)
                        pairs++
                        if (pairs >= maxFanOut) break
                    }
                    if (pairs >= maxFanOut) break
                }
            }
        }

        return AudioFingerprint(
            trackId = trackId,
            sampleRate = sampleRate,
            hopSize = hopSize,
            durationMs = durationMs,
            hashes = hashBuf.toIntArray(),
            anchorFrames = frameBuf.toIntArray(),
            frameRms = rmsList.toFloatArray()
        )
    }

    private data class WindowHit(
        val windowStartFrame: Int,
        val windowEndFrame: Int,
        val refIndex: Int,
        val offsetFrames: Int, // songFrame - videoFrame
        val votes: Int,
        val confidence: Float
    )

    /**
     * Matches a recorded video fingerprint against one or more clean reference song fingerprints.
     * Returns non-overlapping, time-ordered [DetectedSegmentMatch] segments with millisecond precision.
     */
    fun matchVideoAgainstReferences(
        videoFp: AudioFingerprint,
        references: List<AudioFingerprint>
    ): List<DetectedSegmentMatch> {
        if (references.isEmpty() || videoFp.hashes.isEmpty()) return emptyList()

        // 1. Build inverted index: hash -> packed (refIndex << 32 | songFrame)
        val index = HashMap<Int, LongArrayList>(references.sumOf { it.hashes.size } / 2 + 16)
        references.forEachIndexed { refIdx, refFp ->
            val refHi = refIdx.toLong() shl 32
            val hashes = refFp.hashes
            val frames = refFp.anchorFrames
            for (i in hashes.indices) {
                val h = hashes[i]
                val list = index.getOrPut(h) { LongArrayList(4) }
                // Cap overly common hashes to prevent noise explosion
                if (list.size < 64) {
                    list.add(refHi or (frames[i].toLong() and 0xFFFFFFFFL))
                }
            }
        }

        val msPerFrame = videoFp.msPerFrame
        val totalVideoFrames = videoFp.frameRms.size
        val windowFrames = max(32, (6_000.0 / msPerFrame).roundToInt())
        val stepFrames = max(16, (2_000.0 / msPerFrame).roundToInt())

        // Group video hashes by anchor frame for fast sliding-window lookup
        val totalHashes = videoFp.hashes.size
        val hits = mutableListOf<WindowHit>()

        var winStart = 0
        var hashCursor = 0
        while (winStart < totalVideoFrames) {
            val winEnd = min(totalVideoFrames, winStart + windowFrames)

            while (hashCursor < totalHashes && videoFp.anchorFrames[hashCursor] < winStart) {
                hashCursor++
            }

            // Per-reference offset histogram: refIndex -> (offsetBucket -> count)
            val histograms = Array(references.size) { HashMap<Int, Int>() }
            var totalWindowHashes = 0
            var k = hashCursor
            while (k < totalHashes && videoFp.anchorFrames[k] < winEnd) {
                val vh = videoFp.hashes[k]
                val vf = videoFp.anchorFrames[k]
                totalWindowHashes++

                val postings = index[vh]
                if (postings != null) {
                    for (p in 0 until postings.size) {
                        val packed = postings[p]
                        val refIdx = (packed ushr 32).toInt()
                        val sf = (packed and 0xFFFFFFFFL).toInt()
                        val offset = sf - vf
                        // Quantize offset to 2-frame buckets (~46 ms) to absorb minor jitter
                        val bucket = if (offset >= 0) offset / 2 else (offset - 1) / 2
                        val map = histograms[refIdx]
                        map[bucket] = (map[bucket] ?: 0) + 1
                    }
                }
                k++
            }

            // Pick best (refIdx, bucket) across all references for this window
            var bestRef = -1
            var bestBucket = 0
            var bestVotes = 0

            for (r in histograms.indices) {
                for ((bucket, cnt) in histograms[r]) {
                    // Combine immediate adjacent bucket for boundary safety
                    val score = cnt + (histograms[r][bucket + 1] ?: 0)
                    if (score > bestVotes) {
                        bestVotes = score
                        bestRef = r
                        bestBucket = bucket
                    }
                }
            }

            // Compute second-best peak EXCLUDING buckets within +/- 3 of the winning peak
            // so adjacent jitter doesn't artificially deflate prominence, while true competing peaks do.
            var secondVotes = 0
            if (bestRef >= 0) {
                for (r in histograms.indices) {
                    for ((bucket, cnt) in histograms[r]) {
                        if (r == bestRef && abs(bucket - bestBucket) <= 3) continue
                        val score = cnt + (histograms[r][bucket + 1] ?: 0)
                        if (score > secondVotes) {
                            secondVotes = score
                        }
                    }
                }
            }

            if (bestRef >= 0 && bestVotes >= minHashVotesPerWindow && totalWindowHashes >= 40) {
                val prominence = ((bestVotes - secondVotes).coerceAtLeast(0)) / max(1f, bestVotes.toFloat())
                // Use a minimum baseline of 120 hashes per window so sparse/tail sections cannot inflate density
                val densityBase = max(120, totalWindowHashes).toFloat()
                val density = (bestVotes.toFloat() / densityBase) * 14f
                val confidence = (0.45f * prominence + 0.55f * density.coerceIn(0f, 1f)).coerceIn(0.15f, 0.99f)
                if (confidence >= minConfidence) {
                    hits.add(
                        WindowHit(
                            windowStartFrame = winStart,
                            windowEndFrame = winEnd,
                            refIndex = bestRef,
                            offsetFrames = bestBucket * 2,
                            votes = bestVotes,
                            confidence = confidence
                        )
                    )
                }
            }

            if (winEnd >= totalVideoFrames) break
            winStart += stepFrames
        }

        if (hits.isEmpty()) return emptyList()

        // 2. Merge adjacent windows matching the same song with consistent time offset
        val merged = mutableListOf<MutableList<WindowHit>>()
        for (hit in hits) {
            val prevGroup = merged.lastOrNull()
            val prevLast = prevGroup?.lastOrNull()
            if (prevLast != null &&
                prevLast.refIndex == hit.refIndex &&
                abs(prevLast.offsetFrames - hit.offsetFrames) <= 6 &&
                hit.windowStartFrame <= prevLast.windowEndFrame + stepFrames
            ) {
                prevGroup.add(hit)
            } else {
                merged.add(mutableListOf(hit))
            }
        }

        // 3. Refine each merged segment to millisecond precision using envelope cross-correlation
        val results = mutableListOf<DetectedSegmentMatch>()
        for (group in merged) {
            val refIdx = group.first().refIndex
            val refFp = references[refIdx]
            val segStartFrame = group.first().windowStartFrame
            val segEndFrame = group.last().windowEndFrame

            // Weighted median offset across windows in this segment
            val sortedOffsets = group.map { it.offsetFrames }.sorted()
            val coarseOffsetFrames = sortedOffsets[sortedOffsets.size / 2]

            val refinedOffsetFrames = refineOffsetByEnvelopeCorrelation(
                videoRms = videoFp.frameRms,
                songRms = refFp.frameRms,
                videoStartFrame = segStartFrame,
                videoEndFrame = segEndFrame,
                coarseOffsetFrames = coarseOffsetFrames
            )

            var videoStartMs = (segStartFrame * msPerFrame).roundToLong().coerceIn(0L, videoFp.durationMs)
            var videoEndMs = (segEndFrame * msPerFrame).roundToLong().coerceIn(videoStartMs, videoFp.durationMs)
            var songStartMs = ((segStartFrame + refinedOffsetFrames) * msPerFrame).roundToLong()

            // Clamp if song starts after video segment start
            if (songStartMs < 0L) {
                videoStartMs = (videoStartMs - songStartMs).coerceAtMost(videoEndMs)
                songStartMs = 0L
            }
            // Clamp if song ends before video segment end
            val maxPlayableMs = (refFp.durationMs - songStartMs).coerceAtLeast(0L)
            if (videoEndMs - videoStartMs > maxPlayableMs) {
                videoEndMs = videoStartMs + maxPlayableMs
            }

            val segDurMs = videoEndMs - videoStartMs
            if (segDurMs >= minSegmentDurationMs) {
                val avgConf = group.map { it.confidence }.average().toFloat().coerceIn(0f, 1f)
                val totalVotes = group.sumOf { it.votes }
                // Guard against isolated short tail/intro false-positive collisions (< 5s must have strong evidence)
                val isShortTailOrIntro = segDurMs < 5_000L
                val passesThreshold = if (isShortTailOrIntro) {
                    avgConf >= 0.65f && totalVotes >= 22
                } else {
                    avgConf >= minConfidence
                }
                if (passesThreshold) {
                    results.add(
                        DetectedSegmentMatch(
                            referenceTrackId = refFp.trackId,
                            videoStartMs = videoStartMs,
                            videoEndMs = videoEndMs,
                            songStartMs = songStartMs,
                            confidence = avgConf,
                            matchedHashCount = totalVotes
                        )
                    )
                }
            }
        }

        // 4. First resolve any slight overlaps between consecutive segments cleanly at midpoint
        for (i in 1 until results.size) {
            val prev = results[i - 1]
            val curr = results[i]
            if (curr.videoStartMs < prev.videoEndMs) {
                val mid = (prev.videoEndMs + curr.videoStartMs) / 2L
                val delta = mid - curr.videoStartMs
                results[i - 1] = prev.copy(videoEndMs = mid)
                results[i] = curr.copy(
                    videoStartMs = mid,
                    songStartMs = (curr.songStartMs + delta).coerceAtLeast(0L)
                )
            }
        }

        val filtered = results.filter {
            it.videoEndMs - it.videoStartMs >= minSegmentDurationMs && it.confidence >= minConfidence
        }
        if (filtered.isEmpty()) return emptyList()

        // 5. Enforce contiguous song blocks (a song never returns after another song has played),
        //    and keep multi-segment clips per song while rejecting false rollbacks to the song intro.
        val contiguous = enforceContiguousSongBlocks(filtered)
        return filterIntroRollbacksAndMergeSameOffset(contiguous)
    }

    /**
     * Preserves legitimate multi-segment edits of the same song (e.g., verse followed by chorus),
     * merges tiny noise splits with identical alignment offset, and rejects false-positive jumps
     * back to the song intro (< 12s) once the song has already progressed past 15s.
     */
    fun filterIntroRollbacksAndMergeSameOffset(
        segments: List<DetectedSegmentMatch>,
        offsetToleranceMs: Long = 300L,
        maxSameOffsetGapMs: Long = 2_500L
    ): List<DetectedSegmentMatch> {
        if (segments.size <= 1) return segments

        val sorted = segments.sortedBy { it.videoStartMs }
        val noIntroRollbacks = mutableListOf<DetectedSegmentMatch>()
        val maxSongPosByTrack = HashMap<Long, Long>()

        for (seg in sorted) {
            val prevMaxSongPos = maxSongPosByTrack[seg.referenceTrackId] ?: -1L
            // Once a song has progressed past 15s, a subsequent detection jumping back to < 12s intro
            // is a classic sparse/percussive intro false positive.
            if (prevMaxSongPos >= 15_000L && seg.songStartMs < 12_000L) {
                continue
            }
            noIntroRollbacks.add(seg)
            val segSongEnd = seg.songStartMs + (seg.videoEndMs - seg.videoStartMs)
            if (segSongEnd > prevMaxSongPos) {
                maxSongPosByTrack[seg.referenceTrackId] = segSongEnd
            }
        }

        // Merge consecutive same-song segments only when they share the exact same alignment offset
        // across a small noise gap (preserving distinct clips like verse + chorus as separate segments).
        val merged = mutableListOf<DetectedSegmentMatch>()
        for (seg in noIntroRollbacks) {
            val prev = merged.lastOrNull()
            if (prev != null &&
                prev.referenceTrackId == seg.referenceTrackId &&
                seg.videoStartMs - prev.videoEndMs <= maxSameOffsetGapMs
            ) {
                val prevOffset = prev.songStartMs - prev.videoStartMs
                val currOffset = seg.songStartMs - seg.videoStartMs
                if (abs(prevOffset - currOffset) <= offsetToleranceMs) {
                    val totalVotes = prev.matchedHashCount + seg.matchedHashCount
                    val weightedConf = ((prev.confidence * prev.matchedHashCount.coerceAtLeast(1) +
                        seg.confidence * seg.matchedHashCount.coerceAtLeast(1)) /
                        totalVotes.coerceAtLeast(1)).coerceIn(0f, 1f)
                    merged[merged.lastIndex] = prev.copy(
                        videoEndMs = max(prev.videoEndMs, seg.videoEndMs),
                        confidence = weightedConf,
                        matchedHashCount = totalVotes
                    )
                    continue
                }
            }
            merged.add(seg)
        }
        return merged
    }

    /**
     * Ensures every reference song appears in at most one contiguous block of segments.
     * Consecutive segments from the same song (even from different parts of that song) are kept intact,
     * while weaker non-contiguous re-occurrences separated by another song are discarded as false positives.
     */
    fun enforceContiguousSongBlocks(
        segments: List<DetectedSegmentMatch>
    ): List<DetectedSegmentMatch> {
        if (segments.size <= 1) return segments

        var current = segments.sortedBy { it.videoStartMs }

        // Iterate until every trackId appears in only one contiguous run
        repeat(10) {
            // Group consecutive segments with the same referenceTrackId into runs
            val runs = mutableListOf<MutableList<DetectedSegmentMatch>>()
            for (seg in current) {
                val lastRun = runs.lastOrNull()
                if (lastRun != null && lastRun.first().referenceTrackId == seg.referenceTrackId) {
                    lastRun.add(seg)
                } else {
                    runs.add(mutableListOf(seg))
                }
            }

            // Find all trackIds that appear in more than one non-contiguous run
            val runIndicesByTrack = HashMap<Long, MutableList<Int>>()
            runs.forEachIndexed { runIdx, run ->
                runIndicesByTrack.getOrPut(run.first().referenceTrackId) { mutableListOf() }.add(runIdx)
            }

            val duplicatedTracks = runIndicesByTrack.filterValues { it.size > 1 }
            if (duplicatedTracks.isEmpty()) return current

            fun runScore(run: List<DetectedSegmentMatch>): Double =
                run.sumOf { (it.matchedHashCount.coerceAtLeast(1) * it.confidence).toDouble() }

            // Among all non-primary duplicate runs, remove the weakest one first so if it was
            // sandwiched inside another song (e.g., B -> weak A -> B), removing it lets B reunite cleanly.
            var weakestRunIdx = -1
            var weakestScore = Double.POSITIVE_INFINITY

            for ((_, indices) in duplicatedTracks) {
                val bestIdx = indices.maxByOrNull { runScore(runs[it]) } ?: continue
                for (idx in indices) {
                    if (idx == bestIdx) continue
                    val score = runScore(runs[idx])
                    if (score < weakestScore) {
                        weakestScore = score
                        weakestRunIdx = idx
                    }
                }
            }

            if (weakestRunIdx < 0) return current

            val next = mutableListOf<DetectedSegmentMatch>()
            runs.forEachIndexed { idx, run ->
                if (idx != weakestRunIdx) next.addAll(run)
            }
            current = next
        }

        return current
    }

    /**
     * Extends matched segments backward/forward along their aligned reference song timelines
     * to fill unmatched intro, inter-song gaps, and outro regions without losing beat sync.
     */
    fun extendSegmentsToCoverVideo(
        segments: List<DetectedSegmentMatch>,
        videoDurationMs: Long,
        referenceDurationById: Map<Long, Long>
    ): List<DetectedSegmentMatch> {
        if (segments.isEmpty() || videoDurationMs <= 0L) return segments

        val mutable = segments.sortedBy { it.videoStartMs }.toMutableList()

        // 1) Merge consecutive segments from the SAME song with matching offset across any gap
        var idx = 1
        while (idx < mutable.size) {
            val prev = mutable[idx - 1]
            val curr = mutable[idx]
            val prevOffset = prev.songStartMs - prev.videoStartMs
            val currOffset = curr.songStartMs - curr.videoStartMs
            if (prev.referenceTrackId == curr.referenceTrackId && abs(prevOffset - currOffset) <= 250L) {
                val mergedEnd = max(prev.videoEndMs, curr.videoEndMs)
                val refDur = referenceDurationById[prev.referenceTrackId] ?: Long.MAX_VALUE
                val clampedEnd = min(mergedEnd, prev.videoStartMs + (refDur - prev.songStartMs).coerceAtLeast(0L))
                mutable[idx - 1] = prev.copy(
                    videoEndMs = clampedEnd,
                    confidence = max(prev.confidence, curr.confidence),
                    matchedHashCount = prev.matchedHashCount + curr.matchedHashCount
                )
                mutable.removeAt(idx)
            } else {
                idx++
            }
        }

        // 2) Extend first segment backward toward video 0 ms along its aligned song timeline
        val first = mutable[0]
        if (first.videoStartMs > 0L && first.songStartMs > 0L) {
            val extIntro = min(first.videoStartMs, first.songStartMs)
            mutable[0] = first.copy(
                videoStartMs = first.videoStartMs - extIntro,
                songStartMs = first.songStartMs - extIntro
            )
        }

        // 3) Fill gaps between consecutive segments by extending prev forward & curr backward
        for (i in 1 until mutable.size) {
            val prev = mutable[i - 1]
            val curr = mutable[i]
            val gap = curr.videoStartMs - prev.videoEndMs
            if (gap <= 0L) continue

            val prevRefDur = referenceDurationById[prev.referenceTrackId] ?: Long.MAX_VALUE
            val prevSongEnd = prev.songStartMs + (prev.videoEndMs - prev.videoStartMs)
            val maxExtPrev = (prevRefDur - prevSongEnd).coerceAtLeast(0L)
            val maxExtCurr = curr.songStartMs.coerceAtLeast(0L)

            val halfGap = gap / 2L
            var extPrev = min(halfGap, maxExtPrev)
            var extCurr = min(gap - extPrev, maxExtCurr)
            // If curr hit song start (0 ms) and gap remains, let prev cover the rest
            val remaining = gap - extPrev - extCurr
            if (remaining > 0L && maxExtPrev > extPrev) {
                extPrev += min(remaining, maxExtPrev - extPrev)
            }

            mutable[i - 1] = prev.copy(videoEndMs = prev.videoEndMs + extPrev)
            mutable[i] = curr.copy(
                videoStartMs = curr.videoStartMs - extCurr,
                songStartMs = curr.songStartMs - extCurr
            )
        }

        // 4) Extend last segment forward toward videoDurationMs along its aligned song timeline
        val lastIdx = mutable.lastIndex
        val last = mutable[lastIdx]
        if (last.videoEndMs < videoDurationMs) {
            val lastRefDur = referenceDurationById[last.referenceTrackId] ?: Long.MAX_VALUE
            val lastSongEnd = last.songStartMs + (last.videoEndMs - last.videoStartMs)
            val maxExtOutro = (lastRefDur - lastSongEnd).coerceAtLeast(0L)
            val extOutro = min(videoDurationMs - last.videoEndMs, maxExtOutro)
            if (extOutro > 0L) {
                mutable[lastIdx] = last.copy(videoEndMs = last.videoEndMs + extOutro)
            }
        }

        return mutable
    }

    /**
     * Zero-mean normalized cross-correlation (ZNCC) on short-time RMS envelopes within +/- 3 frames
     * (~70 ms) around the coarse fingerprint offset, with parabolic sub-frame interpolation.
     * Kept strictly within +/- 3 frames to refine sub-bucket quantization without jumping to adjacent beats.
     */
    private fun refineOffsetByEnvelopeCorrelation(
        videoRms: FloatArray,
        songRms: FloatArray,
        videoStartFrame: Int,
        videoEndFrame: Int,
        coarseOffsetFrames: Int,
        searchRadiusFrames: Int = 3
    ): Double {
        val len = min(videoEndFrame, videoRms.size) - videoStartFrame
        if (len < 16) return coarseOffsetFrames.toDouble()

        val scores = DoubleArray(searchRadiusFrames * 2 + 1)
        var bestIdx = searchRadiusFrames
        var bestCorr = Double.NEGATIVE_INFINITY

        for (d in -searchRadiusFrames..searchRadiusFrames) {
            val candidateOffset = coarseOffsetFrames + d
            val sStart = videoStartFrame + candidateOffset
            val sEnd = sStart + len
            if (sStart < 0 || sEnd > songRms.size) {
                scores[d + searchRadiusFrames] = -1.0
                continue
            }

            var meanV = 0.0
            var meanS = 0.0
            for (i in 0 until len) {
                meanV += videoRms[videoStartFrame + i]
                meanS += songRms[sStart + i]
            }
            meanV /= len
            meanS /= len

            var num = 0.0
            var denV = 0.0
            var denS = 0.0
            for (i in 0 until len) {
                val dv = videoRms[videoStartFrame + i] - meanV
                val ds = songRms[sStart + i] - meanS
                num += dv * ds
                denV += dv * dv
                denS += ds * ds
            }
            val denom = sqrt(denV * denS)
            val corr = if (denom > 1e-9) num / denom else 0.0
            scores[d + searchRadiusFrames] = corr
            if (corr > bestCorr) {
                bestCorr = corr
                bestIdx = d + searchRadiusFrames
            }
        }

        // Parabolic sub-frame interpolation for ~5 ms accuracy
        var subShift = 0.0
        if (bestIdx > 0 && bestIdx < scores.lastIndex) {
            val y0 = scores[bestIdx - 1]
            val y1 = scores[bestIdx]
            val y2 = scores[bestIdx + 1]
            val denom = (y0 - 2.0 * y1 + y2)
            if (abs(denom) > 1e-9) {
                subShift = (0.5 * (y0 - y2) / denom).coerceIn(-0.5, 0.5)
            }
        }

        return coarseOffsetFrames + (bestIdx - searchRadiusFrames) + subShift
    }

    /** Lightweight primitive Long list to avoid boxing overhead inside hash index. */
    private class LongArrayList(initialCapacity: Int) {
        private var data = LongArray(initialCapacity)
        var size: Int = 0
            private set

        fun add(value: Long) {
            if (size == data.size) {
                data = data.copyOf(data.size * 2)
            }
            data[size++] = value
        }

        operator fun get(index: Int): Long = data[index]
    }
}
