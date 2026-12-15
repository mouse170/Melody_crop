package com.musiccrop.medley.ui

import android.app.Application
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.musiccrop.medley.MedleyApplication
import com.musiccrop.medley.data.local.MatchedSegmentEntity
import com.musiccrop.medley.data.local.ReferenceTrackEntity
import com.musiccrop.medley.data.local.VideoProjectEntity
import com.musiccrop.medley.domain.model.MatchStatus
import com.musiccrop.medley.update.AppReleaseInfo
import com.musiccrop.medley.worker.ReferenceTrackDownloadWorker
import com.musiccrop.medley.worker.VideoAudioMatchWorker
import com.musiccrop.medley.worker.VideoExportWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class PreviewVideoMode {
    ORIGINAL,
    REPLACED,
    DUAL_TRACK_SYNC
}

data class CachedAudioTrackItem(
    val localAudioPath: String,
    val title: String,
    val platform: String,
    val sourceUrl: String,
    val durationMs: Long,
    val fileSizeBytes: Long,
    val usageCount: Int
)

data class UiBannerState(
    val message: String? = null,
    val isError: Boolean = false
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as MedleyApplication
    private val repo = app.repository
    private val workManager = WorkManager.getInstance(application)
    val exoPlayer: ExoPlayer = ExoPlayer.Builder(application).build()
    private val audioPreviewPlayer: ExoPlayer = ExoPlayer.Builder(application).build().apply {
        addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED || playbackState == Player.STATE_IDLE) {
                    _activeAudioPreviewTag.value = null
                }
            }
        })
    }

    val projects: StateFlow<List<VideoProjectEntity>> = repo.observeAllProjects()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val downloadedSongs: StateFlow<List<CachedAudioTrackItem>> = repo.observeAllReadyTracks()
        .map { tracks ->
            tracks.groupBy { it.localAudioPath.orEmpty() }
                .mapNotNull { (path, group) ->
                    if (path.isBlank()) return@mapNotNull null
                    val file = File(path)
                    if (!file.exists()) return@mapNotNull null
                    val rep = group.first()
                    CachedAudioTrackItem(
                        localAudioPath = path,
                        title = rep.title,
                        platform = rep.platform,
                        sourceUrl = rep.sourceUrl,
                        durationMs = rep.durationMs,
                        fileSizeBytes = file.length(),
                        usageCount = group.size
                    )
                }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _pendingSharedUrl = MutableStateFlow<String?>(null)
    val pendingSharedUrl: StateFlow<String?> = _pendingSharedUrl.asStateFlow()

    private val _pendingSharedVideoUri = MutableStateFlow<Uri?>(null)
    val pendingSharedVideoUri: StateFlow<Uri?> = _pendingSharedVideoUri.asStateFlow()

    private val _banner = MutableStateFlow(UiBannerState())
    val banner: StateFlow<UiBannerState> = _banner.asStateFlow()

    private val _isRendering = MutableStateFlow(false)
    val isRendering: StateFlow<Boolean> = _isRendering.asStateFlow()

    private val _previewVideoPath = MutableStateFlow<String?>(null)
    val previewVideoPath: StateFlow<String?> = _previewVideoPath.asStateFlow()

    private val _previewMode = MutableStateFlow(PreviewVideoMode.ORIGINAL)
    val previewMode: StateFlow<PreviewVideoMode> = _previewMode.asStateFlow()

    private val _activeAudioPreviewTag = MutableStateFlow<String?>(null)
    val activeAudioPreviewTag: StateFlow<String?> = _activeAudioPreviewTag.asStateFlow()

    private val _playerPositionMs = MutableStateFlow(0L)
    val playerPositionMs: StateFlow<Long> = _playerPositionMs.asStateFlow()

    private val _savedPreviewReturnPosMs = MutableStateFlow<Long?>(null)
    val savedPreviewReturnPosMs: StateFlow<Long?> = _savedPreviewReturnPosMs.asStateFlow()

    init {
        viewModelScope.launch {
            while (true) {
                if (exoPlayer.playbackState != Player.STATE_IDLE) {
                    _playerPositionMs.value = exoPlayer.currentPosition.coerceAtLeast(0L)
                }
                delay(120L)
            }
        }
    }

    private val _lastExportedPath = MutableStateFlow<String?>(null)
    val lastExportedPath: StateFlow<String?> = _lastExportedPath.asStateFlow()

    private val prefs = application.getSharedPreferences("medley_prefs", Context.MODE_PRIVATE)

    private val _isDarkTheme = MutableStateFlow(prefs.getBoolean("is_dark_theme", true))
    val isDarkTheme: StateFlow<Boolean> = _isDarkTheme.asStateFlow()

    private val _hasCookies = MutableStateFlow(app.downloadManager.hasCookies())
    val hasCookies: StateFlow<Boolean> = _hasCookies.asStateFlow()

    private val _availableUpdate = MutableStateFlow<AppReleaseInfo?>(null)
    val availableUpdate: StateFlow<AppReleaseInfo?> = _availableUpdate.asStateFlow()

    private val _updateDownloadProgress = MutableStateFlow<Float?>(null)
    val updateDownloadProgress: StateFlow<Float?> = _updateDownloadProgress.asStateFlow()

    private val _isCheckingUpdate = MutableStateFlow(false)
    val isCheckingUpdate: StateFlow<Boolean> = _isCheckingUpdate.asStateFlow()

    init {
        checkForAppUpdate(silent = true)
    }

    fun observeProject(projectId: Long): Flow<VideoProjectEntity?> = repo.observeProject(projectId)
    fun observeTracks(projectId: Long): Flow<List<ReferenceTrackEntity>> = repo.observeTracks(projectId)
    fun observeSegments(projectId: Long): Flow<List<MatchedSegmentEntity>> = repo.observeSegments(projectId)

    fun onIncomingSharedText(rawText: String?) {
        if (!rawText.isNullOrBlank()) _pendingSharedUrl.value = rawText
    }

    fun dismissPendingSharedUrl() {
        _pendingSharedUrl.value = null
    }

    fun onIncomingSharedVideo(uri: Uri?) {
        if (uri != null) _pendingSharedVideoUri.value = uri
    }

    fun dismissPendingSharedVideo() {
        _pendingSharedVideoUri.value = null
    }

    fun setDarkTheme(isDark: Boolean) {
        _isDarkTheme.value = isDark
        prefs.edit().putBoolean("is_dark_theme", isDark).apply()
    }

    fun showWarningBanner(message: String) {
        _banner.value = UiBannerState(message = message, isError = true)
    }

    fun clearBanner() {
        _banner.value = UiBannerState()
    }

    fun createProject(name: String, onCreated: (Long) -> Unit = {}) {
        viewModelScope.launch {
            val id = repo.createProject(name)
            onCreated(id)
        }
    }

    fun renameProject(project: VideoProjectEntity, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isBlank()) return
        viewModelScope.launch {
            repo.updateProject(project.copy(name = trimmed))
            _banner.value = UiBannerState("已重新命名專案為：$trimmed")
        }
    }

    fun deleteProject(project: VideoProjectEntity) {
        viewModelScope.launch {
            project.videoFilePath?.let { path -> runCatching { File(path).delete() } }
            repo.deleteProject(project)
        }
    }

    fun importLocalVideo(projectId: Long, sourceUri: Uri) {
        viewModelScope.launch {
            _banner.value = UiBannerState("正在匯入拍攝影片...")
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val videosDir = File(app.filesDir, "videos").apply { mkdirs() }
                    val targetFile = File(videosDir, "project_${projectId}.mp4")
                    val displayName = resolveDisplayName(sourceUri) ?: "recorded_video.mp4"

                    app.contentResolver.openInputStream(sourceUri)?.use { input ->
                        targetFile.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    } ?: error("無法讀取所選影片檔案")

                    val durationMs = readDurationMs(targetFile.absolutePath)
                    Triple(targetFile.absolutePath, displayName, durationMs)
                }
            }

            if (result.isSuccess) {
                val (path, displayName, durationMs) = result.getOrThrow()
                val project = repo.getProject(projectId) ?: return@launch
                repo.updateProject(
                    project.copy(
                        videoFilePath = path,
                        videoDisplayName = displayName,
                        videoDurationMs = durationMs,
                        matchStatus = MatchStatus.IDLE,
                        matchError = null
                    )
                )
                loadVideoIntoPlayer(path, autoPlay = false)
                _banner.value = UiBannerState("已匯入影片：$displayName")
            } else {
                _banner.value = UiBannerState(
                    "影片匯入失敗：${result.exceptionOrNull()?.message}",
                    isError = true
                )
            }
        }
    }

    fun addReferenceUrlAndDownload(projectId: Long, rawUrl: String) {
        viewModelScope.launch {
            val (trackId, reused) = repo.addOrReuseReferenceUrl(projectId, rawUrl)
            if (reused) {
                _banner.value = UiBannerState("偵測到相同歌曲連結，已直接複用本機快取（免重複下載）")
            } else {
                enqueueDownloadWorker(trackId)
                _banner.value = UiBannerState("已加入歌曲下載佇列")
            }
        }
    }

    /**
     * Imports a local video or audio file from device storage as a clean reference song.
     */
    fun addLocalReferenceMedia(projectId: Long, sourceUri: Uri) {
        viewModelScope.launch {
            _banner.value = UiBannerState("正在匯入本機影片／音樂作為比對音源...")
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val displayName = resolveDisplayName(sourceUri) ?: "local_media.mp4"
                    val ext = displayName.substringAfterLast('.', "mp4").lowercase()
                    val title = displayName.substringBeforeLast('.').ifBlank { displayName }
                    val refDir = File(app.downloadManager.downloadsDir, "local_${System.currentTimeMillis()}").apply {
                        mkdirs()
                    }
                    val targetFile = File(refDir, "audio.$ext")
                    app.contentResolver.openInputStream(sourceUri)?.use { input ->
                        targetFile.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    } ?: error("無法讀取所選本機檔案")

                    val durationMs = readDurationMs(targetFile.absolutePath)
                    Triple(title, targetFile.absolutePath, durationMs)
                }
            }
            if (result.isSuccess) {
                val (title, path, durationMs) = result.getOrThrow()
                repo.addLocalReferenceTrack(projectId, title, path, durationMs)
                _banner.value = UiBannerState("已匯入本機比對音源：$title")
            } else {
                _banner.value = UiBannerState(
                    "匯入本機音源失敗：${result.exceptionOrNull()?.message}",
                    isError = true
                )
            }
        }
    }

    fun retryTrackDownload(trackId: Long) {
        enqueueDownloadWorker(trackId)
        _banner.value = UiBannerState("已重新開始下載音源")
    }

    fun deleteTrack(track: ReferenceTrackEntity) {
        viewModelScope.launch {
            val path = track.localAudioPath
            repo.deleteTrack(track)
            if (!path.isNullOrBlank()) {
                val remaining = repo.countTracksUsingFile(path)
                if (remaining == 0) {
                    withContext(Dispatchers.IO) {
                        runCatching { File(path).parentFile?.deleteRecursively() }
                    }
                }
            }
        }
    }

    fun deleteCachedSong(localAudioPath: String) {
        viewModelScope.launch {
            val freedBytes = withContext(Dispatchers.IO) {
                val file = File(localAudioPath)
                val size = if (file.exists()) file.length() else 0L
                runCatching { file.parentFile?.deleteRecursively() }
                size
            }
            repo.clearAudioPathReferences(localAudioPath)
            val freedMb = String.format(java.util.Locale.US, "%.1f", freedBytes / (1024.0 * 1024.0))
            _banner.value = UiBannerState("已刪除歌曲檔案，釋出 $freedMb MB 空間")
        }
    }

    fun clearAllCachedSongs(items: List<CachedAudioTrackItem>) {
        viewModelScope.launch {
            var totalFreed = 0L
            for (item in items) {
                totalFreed += withContext(Dispatchers.IO) {
                    val file = File(item.localAudioPath)
                    val size = if (file.exists()) file.length() else 0L
                    runCatching { file.parentFile?.deleteRecursively() }
                    size
                }
                repo.clearAudioPathReferences(item.localAudioPath)
            }
            val freedMb = String.format(java.util.Locale.US, "%.1f", totalFreed / (1024.0 * 1024.0))
            _banner.value = UiBannerState("已清空全部已下載歌曲，共釋出 $freedMb MB 空間")
        }
    }

    fun runAudioMatch(projectId: Long, onMatched: () -> Unit = {}) {
        val req = OneTimeWorkRequestBuilder<VideoAudioMatchWorker>()
            .setInputData(workDataOf(VideoAudioMatchWorker.KEY_PROJECT_ID to projectId))
            .build()
        workManager.enqueue(req)
        _banner.value = UiBannerState("開始聲紋辨識與對齊...")

        viewModelScope.launch {
            workManager.getWorkInfoByIdFlow(req.id).collect { info ->
                if (info == null) return@collect
                when (info.state) {
                    WorkInfo.State.SUCCEEDED -> {
                        val count = info.outputData.getInt(VideoAudioMatchWorker.KEY_MATCH_COUNT, 0)
                        _banner.value = UiBannerState("辨識完成，共對齊 $count 個歌曲區段")
                        onMatched()
                    }
                    WorkInfo.State.FAILED -> {
                        val err = info.outputData.getString(VideoAudioMatchWorker.KEY_ERROR) ?: "聲紋辨識失敗"
                        _banner.value = UiBannerState(err, isError = true)
                    }
                    else -> Unit
                }
            }
        }
    }

    fun updateMixSettings(
        project: VideoProjectEntity,
        ambientRatio: Float,
        keepOriginalOnUnmatched: Boolean
    ) {
        viewModelScope.launch {
            repo.updateProject(
                project.copy(
                    ambientRetentionRatio = ambientRatio.coerceIn(0f, 0.5f),
                    keepOriginalOnUnmatched = keepOriginalOnUnmatched
                )
            )
        }
    }

    fun nudgeSegmentOffset(segment: MatchedSegmentEntity, deltaMs: Long) {
        viewModelScope.launch {
            repo.updateSegment(segment.copy(fineOffsetMs = segment.fineOffsetMs + deltaMs))
        }
    }

    fun resetSegmentOffset(segment: MatchedSegmentEntity) {
        viewModelScope.launch {
            repo.updateSegment(segment.copy(fineOffsetMs = 0L))
        }
    }

    fun toggleSegmentEnabled(segment: MatchedSegmentEntity, enabled: Boolean) {
        viewModelScope.launch {
            repo.updateSegment(segment.copy(enabled = enabled))
        }
    }

    /**
     * Adjusts segment boundaries on the video timeline while shifting songStartMs by the exact
     * same start delta so musical synchronization stays locked.
     */
    fun updateSegmentVideoRange(
        segment: MatchedSegmentEntity,
        newVideoStartMs: Long,
        newVideoEndMs: Long
    ) {
        viewModelScope.launch {
            val deltaStart = newVideoStartMs - segment.videoStartMs
            val shiftedSongStart = (segment.songStartMs + deltaStart).coerceAtLeast(0L)
            repo.updateSegment(
                segment.copy(
                    videoStartMs = newVideoStartMs,
                    videoEndMs = newVideoEndMs,
                    songStartMs = shiftedSongStart
                )
            )
        }
    }

    fun renderPreviewVideo(projectId: Long, dualTrackSyncCheck: Boolean = false) {
        exoPlayer.pause()
        stopAudioPreview()
        enqueueExportWorker(projectId, isPreview = true, dualTrackSyncCheck = dualTrackSyncCheck) { path, _ ->
            _previewVideoPath.value = path
            _previewMode.value = if (dualTrackSyncCheck) PreviewVideoMode.DUAL_TRACK_SYNC else PreviewVideoMode.REPLACED
            loadVideoIntoPlayer(path, autoPlay = true)
            _banner.value = UiBannerState(
                if (dualTrackSyncCheck) "雙軌對拍預覽完成（同時聽原錄音與乾淨音樂）" else "純換音預覽合成完成"
            )
        }
    }

    fun playOriginalVideo(filePath: String) {
        stopAudioPreview()
        _previewMode.value = PreviewVideoMode.ORIGINAL
        loadVideoIntoPlayer(filePath, autoPlay = true)
    }

    /**
     * Plays a clipped 3.5-second preview of a matched segment's head or tail directly from
     * its clean reference audio file so users can verify cut points immediately after nudging offsets.
     */
    fun toggleSegmentEdgePreview(
        tag: String,
        audioFilePath: String?,
        clipStartMs: Long,
        clipEndMs: Long
    ) {
        if (_activeAudioPreviewTag.value == tag) {
            stopAudioPreview()
            return
        }
        if (audioFilePath.isNullOrBlank() || !File(audioFilePath).exists()) {
            _banner.value = UiBannerState("找不到歌曲本機音檔", isError = true)
            return
        }
        val safeStart = clipStartMs.coerceAtLeast(0L)
        val safeEnd = clipEndMs.coerceAtLeast(safeStart + 500L)

        exoPlayer.pause()
        audioPreviewPlayer.stop()
        val mediaItem = MediaItem.Builder()
            .setUri(Uri.fromFile(File(audioFilePath)))
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(safeStart)
                    .setEndPositionMs(safeEnd)
                    .build()
            )
            .build()
        audioPreviewPlayer.setMediaItem(mediaItem)
        audioPreviewPlayer.prepare()
        audioPreviewPlayer.play()
        _activeAudioPreviewTag.value = tag
    }

    fun stopAudioPreview() {
        audioPreviewPlayer.stop()
        _activeAudioPreviewTag.value = null
    }

    /**
     * Extends a segment manually to fill an adjacent silent gap when the user chooses to do so.
     */
    fun extendSegmentIntoGap(
        segment: MatchedSegmentEntity,
        newVideoStartMs: Long,
        newVideoEndMs: Long
    ) {
        updateSegmentVideoRange(segment, newVideoStartMs, newVideoEndMs)
    }

    fun exportVideoToGallery(projectId: Long) {
        enqueueExportWorker(projectId, isPreview = false) { path, galleryUri ->
            _lastExportedPath.value = path
            val msg = if (galleryUri.isNotBlank()) {
                "無損畫質換音影片已匯出至系統相簿（Movies/MedleyCrop）"
            } else {
                "影片已匯出：${File(path).name}"
            }
            _banner.value = UiBannerState(msg)
        }
    }

    fun loadVideoIntoPlayer(filePath: String, autoPlay: Boolean = false) {
        val file = File(filePath)
        if (!file.exists()) return
        exoPlayer.stop()
        exoPlayer.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
        exoPlayer.prepare()
        exoPlayer.playWhenReady = autoPlay
    }

    fun pausePlayer() {
        exoPlayer.pause()
    }

    fun saveCurrentPreviewPosition() {
        val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
        _savedPreviewReturnPosMs.value = pos
    }

    fun seekVideoTo(positionMs: Long, autoPlay: Boolean = true) {
        stopAudioPreview()
        exoPlayer.seekTo(positionMs.coerceAtLeast(0L))
        exoPlayer.playWhenReady = autoPlay
        _playerPositionMs.value = positionMs.coerceAtLeast(0L)
    }

    fun returnToSavedPreviewPosition() {
        val saved = _savedPreviewReturnPosMs.value ?: return
        seekVideoTo(saved, autoPlay = true)
    }

    fun pauseAllPlayback() {
        exoPlayer.pause()
        stopAudioPreview()
    }

    fun updateYtDlp() {
        viewModelScope.launch {
            _banner.value = UiBannerState("正在檢查並更新 yt-dlp...")
            val res = app.downloadManager.updateYtDlp()
            _banner.value = if (res.isSuccess) {
                UiBannerState(res.getOrThrow())
            } else {
                UiBannerState("更新失敗：${res.exceptionOrNull()?.message}", isError = true)
            }
        }
    }

    fun importCookies(uri: Uri) {
        viewModelScope.launch {
            val res = app.downloadManager.importCookies(uri)
            _hasCookies.value = app.downloadManager.hasCookies()
            _banner.value = if (res.isSuccess) {
                UiBannerState("已匯入 cookies.txt")
            } else {
                UiBannerState("匯入失敗：${res.exceptionOrNull()?.message}", isError = true)
            }
        }
    }

    fun captureCookiesFromWebView(onCaptured: () -> Unit = {}) {
        viewModelScope.launch {
            val res = app.downloadManager.captureCookiesFromWebView()
            _hasCookies.value = app.downloadManager.hasCookies()
            if (res.isSuccess) {
                _banner.value = UiBannerState("已成功從手機內建瀏覽器匯入 ${res.getOrThrow()} 筆登入 Cookie")
                onCaptured()
            } else {
                _banner.value = UiBannerState(
                    res.exceptionOrNull()?.message ?: "擷取 Cookie 失敗",
                    isError = true
                )
            }
        }
    }

    fun clearCookies() {
        viewModelScope.launch {
            app.downloadManager.clearCookies()
            _hasCookies.value = false
            _banner.value = UiBannerState("已清除 cookies.txt")
        }
    }

    fun checkForAppUpdate(silent: Boolean = false) {
        if (_isCheckingUpdate.value) return
        viewModelScope.launch {
            _isCheckingUpdate.value = true
            if (!silent) _banner.value = UiBannerState("正在檢查 GitHub Releases 最新版本...")
            val res = app.appUpdateManager.checkLatestRelease()
            _isCheckingUpdate.value = false
            if (res.isSuccess) {
                val release = res.getOrNull()
                _availableUpdate.value = release
                if (!silent && release == null) {
                    _banner.value = UiBannerState("目前已是最新版本 (v${com.musiccrop.medley.BuildConfig.VERSION_NAME})")
                }
            } else if (!silent) {
                _banner.value = UiBannerState(
                    res.exceptionOrNull()?.message ?: "檢查更新失敗",
                    isError = true
                )
            }
        }
    }

    fun dismissAvailableUpdate() {
        if (_updateDownloadProgress.value == null) {
            _availableUpdate.value = null
        }
    }

    fun downloadAndInstallUpdate(release: AppReleaseInfo) {
        if (_updateDownloadProgress.value != null) return
        val um = app.appUpdateManager
        if (!um.canRequestPackageInstalls()) {
            _banner.value = UiBannerState("請先允許「安裝未知應用程式」權限，授權後再點一次安裝")
            app.startActivity(um.buildInstallPermissionSettingsIntent())
            return
        }

        viewModelScope.launch {
            _updateDownloadProgress.value = 0f
            val res = um.downloadUpdateApk(release.apkDownloadUrl) { pct ->
                _updateDownloadProgress.value = pct
            }
            _updateDownloadProgress.value = null
            if (res.isSuccess) {
                val apkFile = res.getOrThrow()
                _availableUpdate.value = null
                app.startActivity(um.buildInstallApkIntent(apkFile))
            } else {
                _banner.value = UiBannerState(
                    "下載更新失敗：${res.exceptionOrNull()?.message}",
                    isError = true
                )
            }
        }
    }

    private fun enqueueDownloadWorker(trackId: Long) {
        val req = OneTimeWorkRequestBuilder<ReferenceTrackDownloadWorker>()
            .setInputData(workDataOf(ReferenceTrackDownloadWorker.KEY_TRACK_ID to trackId))
            .build()
        workManager.enqueue(req)
    }

    private fun enqueueExportWorker(
        projectId: Long,
        isPreview: Boolean,
        dualTrackSyncCheck: Boolean = false,
        onSuccess: (outputPath: String, galleryUri: String) -> Unit
    ) {
        _isRendering.value = true
        val req = OneTimeWorkRequestBuilder<VideoExportWorker>()
            .setInputData(
                workDataOf(
                    VideoExportWorker.KEY_PROJECT_ID to projectId,
                    VideoExportWorker.KEY_IS_PREVIEW to isPreview,
                    VideoExportWorker.KEY_DUAL_TRACK_SYNC_CHECK to dualTrackSyncCheck
                )
            )
            .build()
        workManager.enqueue(req)

        viewModelScope.launch {
            workManager.getWorkInfoByIdFlow(req.id).collect { info ->
                if (info == null) return@collect
                when (info.state) {
                    WorkInfo.State.SUCCEEDED -> {
                        _isRendering.value = false
                        val outPath = info.outputData.getString(VideoExportWorker.KEY_OUTPUT_PATH).orEmpty()
                        val galleryUri = info.outputData.getString(VideoExportWorker.KEY_GALLERY_URI).orEmpty()
                        if (outPath.isNotBlank()) onSuccess(outPath, galleryUri)
                    }
                    WorkInfo.State.FAILED, WorkInfo.State.CANCELLED -> {
                        _isRendering.value = false
                        val err = info.outputData.getString(VideoExportWorker.KEY_ERROR) ?: "影片合成失敗"
                        _banner.value = UiBannerState(err, isError = true)
                    }
                    else -> Unit
                }
            }
        }
    }

    private fun resolveDisplayName(uri: Uri): String? {
        app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return cursor.getString(idx)
            }
        }
        return null
    }

    private fun readDurationMs(path: String): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(path)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Throwable) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    override fun onCleared() {
        super.onCleared()
        exoPlayer.release()
        audioPreviewPlayer.release()
    }
}
