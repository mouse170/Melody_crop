package com.musiccrop.medley.dsp

import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class WavHeader(
    val sampleRate: Int,
    val numChannels: Int,
    val bitsPerSample: Int,
    val dataOffsetBytes: Long,
    val dataSizeBytes: Long
) {
    val totalFrames: Long
        get() {
            val bytesPerFrame = (bitsPerSample / 8) * numChannels
            return if (bytesPerFrame > 0) dataSizeBytes / bytesPerFrame else 0L
        }

    val durationMs: Long
        get() = if (sampleRate > 0) (totalFrames * 1000L) / sampleRate else 0L
}

/**
 * Streaming reader for 16-bit PCM WAV files to prevent loading full tracks into heap memory.
 */
object PcmWaveReader {

    fun parseHeader(file: File): WavHeader {
        FileInputStream(file).use { fis ->
            val header = ByteArray(12)
            if (fis.read(header) < 12) error("Invalid WAV file: too short")
            val riff = String(header, 0, 4, Charsets.US_ASCII)
            val wave = String(header, 8, 4, Charsets.US_ASCII)
            require(riff == "RIFF" && wave == "WAVE") { "Unsupported WAV container: $riff/$wave" }

            var offset = 12L
            var sampleRate = 22050
            var numChannels = 1
            var bitsPerSample = 16
            var dataOffset = -1L
            var dataSize = 0L

            val chunkHeader = ByteArray(8)
            while (fis.read(chunkHeader) == 8) {
                val chunkId = String(chunkHeader, 0, 4, Charsets.US_ASCII)
                val chunkSize = ByteBuffer.wrap(chunkHeader, 4, 4)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .int.toLong() and 0xFFFFFFFFL
                offset += 8L

                when (chunkId) {
                    "fmt " -> {
                        val fmtBytes = ByteArray(chunkSize.toInt())
                        fis.read(fmtBytes)
                        val bb = ByteBuffer.wrap(fmtBytes).order(ByteOrder.LITTLE_ENDIAN)
                        val audioFormat = bb.short.toInt() and 0xFFFF
                        require(audioFormat == 1) { "Only uncompressed PCM WAV (format=1) is supported, got $audioFormat" }
                        numChannels = bb.short.toInt() and 0xFFFF
                        sampleRate = bb.int
                        bb.int // byteRate
                        bb.short // blockAlign
                        bitsPerSample = bb.short.toInt() and 0xFFFF
                        offset += chunkSize
                    }
                    "data" -> {
                        dataOffset = offset
                        dataSize = chunkSize
                        break
                    }
                    else -> {
                        val skipBytes = if (chunkSize % 2L == 1L) chunkSize + 1L else chunkSize
                        fis.skip(skipBytes)
                        offset += skipBytes
                    }
                }
            }

            require(dataOffset >= 0L) { "WAV data chunk not found" }
            require(bitsPerSample == 16) { "Only 16-bit PCM WAV is supported, got $bitsPerSample-bit" }
            return WavHeader(sampleRate, numChannels, bitsPerSample, dataOffset, dataSize)
        }
    }

    /**
     * Streams mono-downmixed float samples (-1.0..1.0) in fixed chunks.
     */
    fun streamMonoChunks(
        file: File,
        header: WavHeader,
        chunkSamples: Int = 16384,
        onChunk: (samples: FloatArray, count: Int) -> Unit
    ) {
        val bytesPerSample = 2
        val bytesPerFrame = bytesPerSample * header.numChannels
        val byteBuf = ByteArray(chunkSamples * bytesPerFrame)
        val floatBuf = FloatArray(chunkSamples)

        BufferedInputStream(FileInputStream(file), 65536).use { bis ->
            var remainingSkip = header.dataOffsetBytes
            while (remainingSkip > 0) {
                val skipped = bis.skip(remainingSkip)
                if (skipped <= 0) break
                remainingSkip -= skipped
            }

            var remainingBytes = header.dataSizeBytes
            while (remainingBytes > 0) {
                val toRead = minOf(byteBuf.size.toLong(), remainingBytes).toInt()
                val read = readFully(bis, byteBuf, toRead)
                if (read <= 0) break
                remainingBytes -= read

                val frameCount = read / bytesPerFrame
                var bi = 0
                for (f in 0 until frameCount) {
                    var sum = 0f
                    for (ch in 0 until header.numChannels) {
                        val lo = byteBuf[bi].toInt() and 0xFF
                        val hi = byteBuf[bi + 1].toInt()
                        val sample = (hi shl 8) or lo
                        sum += sample / 32768f
                        bi += 2
                    }
                    floatBuf[f] = sum / header.numChannels
                }
                onChunk(floatBuf, frameCount)
            }
        }
    }

    private fun readFully(bis: BufferedInputStream, buf: ByteArray, length: Int): Int {
        var total = 0
        while (total < length) {
            val r = bis.read(buf, total, length - total)
            if (r < 0) break
            total += r
        }
        return total
    }
}
