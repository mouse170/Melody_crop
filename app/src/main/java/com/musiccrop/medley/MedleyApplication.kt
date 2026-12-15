package com.musiccrop.medley

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.util.Log
import com.musiccrop.medley.data.local.MedleyDatabase
import com.musiccrop.medley.data.repository.MedleyRepository
import com.musiccrop.medley.dsp.AudioFingerprintMatcher
import com.musiccrop.medley.media.AudioDownloadManager
import com.musiccrop.medley.media.FfmpegExecutor
import com.musiccrop.medley.update.AppUpdateManager
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class MedleyApplication : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var database: MedleyDatabase
        private set
    lateinit var repository: MedleyRepository
        private set
    lateinit var downloadManager: AudioDownloadManager
        private set
    lateinit var ffmpegExecutor: FfmpegExecutor
        private set
    lateinit var fingerprintMatcher: AudioFingerprintMatcher
        private set
    lateinit var appUpdateManager: AppUpdateManager
        private set

    @Volatile
    var isYoutubeDlReady: Boolean = false
        private set

    override fun onCreate() {
        super.onCreate()
        database = MedleyDatabase.getInstance(this)
        repository = MedleyRepository(database)
        downloadManager = AudioDownloadManager(this)
        ffmpegExecutor = FfmpegExecutor(this)
        fingerprintMatcher = AudioFingerprintMatcher()
        appUpdateManager = AppUpdateManager(this)

        createNotificationChannels()

        appScope.launch {
            runCatching {
                YoutubeDL.getInstance().init(this@MedleyApplication)
                FFmpeg.getInstance().init(this@MedleyApplication)
                isYoutubeDlReady = true
            }.onFailure { err ->
                Log.e(TAG, "Failed to initialize youtubedl-android / FFmpeg", err)
            }
        }
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_PROCESSING,
                "音源下載與影片換音處理",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "顯示 YouTube / IG 音源下載、聲紋對齊與 MP4 匯出進度"
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(channel)
        }
    }

    companion object {
        const val TAG = "MedleyApplication"
        const val CHANNEL_PROCESSING = "medley_processing_channel"
    }
}
