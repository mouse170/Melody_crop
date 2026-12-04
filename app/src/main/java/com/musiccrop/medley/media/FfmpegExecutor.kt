package com.musiccrop.medley.media

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader

/**
 * Executes the FFmpeg binary bundled by youtubedl-android (libffmpeg.so in nativeLibraryDir).
 */
class FfmpegExecutor(private val context: Context) {

    fun findFfmpegBinary(): File {
        val nativeDir = File(context.applicationInfo.nativeLibraryDir)
        val candidates = listOf(
            File(nativeDir, "libffmpeg.so"),
            File(context.noBackupFilesDir, "youtubedl-android/packages/ffmpeg/usr/bin/ffmpeg")
        )
        return candidates.firstOrNull { it.exists() && it.canExecute() }
            ?: candidates.first()
    }

    suspend fun run(
        args: List<String>,
        onLogLine: ((String) -> Unit)? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val ffmpegBin = findFfmpegBinary()
            require(ffmpegBin.exists()) {
                "FFmpeg binary not found at ${ffmpegBin.absolutePath}. Ensure FFmpeg.getInstance().init() succeeded."
            }

            val cmd = mutableListOf(ffmpegBin.absolutePath)
            cmd.addAll(args)

            val pb = ProcessBuilder(cmd).apply {
                redirectErrorStream(true)
                val packagesRoot = File(context.noBackupFilesDir, "youtubedl-android/packages")
                val packageLibDirs = packagesRoot.listFiles()
                    ?.map { File(it, "usr/lib") }
                    ?.filter { it.exists() && it.isDirectory }
                    ?.map { it.absolutePath }
                    .orEmpty()
                val ffmpegLibDir = File(packagesRoot, "ffmpeg/usr/lib").absolutePath
                val pythonLibDir = File(packagesRoot, "python/usr/lib").absolutePath
                val nativeDir = context.applicationInfo.nativeLibraryDir
                val existingLd = environment()["LD_LIBRARY_PATH"].orEmpty()
                environment()["LD_LIBRARY_PATH"] = (
                    listOf(ffmpegLibDir, pythonLibDir) +
                        packageLibDirs +
                        listOf(nativeDir, existingLd)
                    )
                    .filter { it.isNotBlank() }
                    .distinct()
                    .joinToString(":")
            }

            val process = pb.start()
            val output = StringBuilder()
            BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                var line = reader.readLine()
                while (line != null) {
                    output.appendLine(line)
                    onLogLine?.invoke(line)
                    line = reader.readLine()
                }
            }

            val exitCode = process.waitFor()
            if (exitCode != 0) {
                error("FFmpeg exited with code $exitCode:\n${output.takeLast(800)}")
            }
            output.toString()
        }
    }
}
