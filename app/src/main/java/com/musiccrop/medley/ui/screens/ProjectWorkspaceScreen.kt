package com.musiccrop.medley.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddLink
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.musiccrop.medley.data.local.MatchedSegmentEntity
import com.musiccrop.medley.data.local.ReferenceTrackEntity
import com.musiccrop.medley.data.local.VideoProjectEntity
import com.musiccrop.medley.domain.model.MatchStatus
import com.musiccrop.medley.domain.model.TrackStatus
import com.musiccrop.medley.ui.MainViewModel
import com.musiccrop.medley.ui.PreviewVideoMode
import com.musiccrop.medley.ui.components.VideoPreviewPlayer
import com.musiccrop.medley.ui.components.formatMs
import java.io.File
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectWorkspaceScreen(
    projectId: Long,
    viewModel: MainViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val project by viewModel.observeProject(projectId).collectAsState(initial = null)
    val tracks by viewModel.observeTracks(projectId).collectAsState(initial = emptyList())
    val segments by viewModel.observeSegments(projectId).collectAsState(initial = emptyList())
    val isRendering by viewModel.isRendering.collectAsState()
    val previewVideoPath by viewModel.previewVideoPath.collectAsState()
    val lastExportedPath by viewModel.lastExportedPath.collectAsState()

    var selectedTab by remember { mutableIntStateOf(0) }
    var showAddUrlDialog by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) viewModel.importLocalVideo(projectId, uri)
    }

    val localReferencePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        uris.forEach { uri -> viewModel.addLocalReferenceMedia(projectId, uri) }
    }

    // Load original video into player when opening workspace if no preview exists yet
    LaunchedEffect(project?.videoFilePath) {
        val videoPath = project?.videoFilePath
        if (!videoPath.isNullOrBlank() && previewVideoPath.isNullOrBlank()) {
            viewModel.loadVideoIntoPlayer(videoPath, autoPlay = false)
        }
    }

    val currentProject = project

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(currentProject?.name ?: "載入中...") },
                navigationIcon = {
                    IconButton(onClick = {
                        viewModel.pausePlayer()
                        onBack()
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    if (currentProject != null) {
                        IconButton(onClick = { showRenameDialog = true }) {
                            Icon(Icons.Default.Edit, contentDescription = "重新命名專案")
                        }
                    }
                    IconButton(onClick = { showAddUrlDialog = true }) {
                        Icon(Icons.Default.AddLink, contentDescription = "貼上已知歌曲連結")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            TabRow(selectedTabIndex = selectedTab) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("1. 影片與歌曲 (${tracks.size})") }
                )
                val validSegmentCount = segments.count { it.confidence >= 0.50f }
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("2. 對齊預覽 ($validSegmentCount)") }
                )
            }

            if (selectedTab == 0) {
                SetupTab(
                    project = currentProject,
                    tracks = tracks,
                    onPickVideo = {
                        videoPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                        )
                    },
                    onAddUrl = { showAddUrlDialog = true },
                    onPickLocalRef = { localReferencePicker.launch(arrayOf("video/*", "audio/*")) },
                    onRetryTrack = { viewModel.retryTrackDownload(it) },
                    onDeleteTrack = { viewModel.deleteTrack(it) },
                    onRunMatch = {
                        viewModel.runAudioMatch(projectId) {
                            selectedTab = 1
                        }
                    }
                )
            } else {
                PreviewAndTuneTab(
                    project = currentProject,
                    tracks = tracks,
                    segments = segments,
                    viewModel = viewModel,
                    isRendering = isRendering,
                    previewVideoPath = previewVideoPath,
                    lastExportedPath = lastExportedPath,
                    onShareFile = { path ->
                        val file = File(path)
                        if (file.exists()) {
                            val uri = FileProvider.getUriForFile(
                                context,
                                "${context.packageName}.fileprovider",
                                file
                            )
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "video/mp4"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(intent, "分享換音影片"))
                        }
                    }
                )
            }
        }
    }

    if (showAddUrlDialog) {
        AddReferenceUrlDialog(
            onDismiss = { showAddUrlDialog = false },
            onConfirm = { urlText ->
                showAddUrlDialog = false
                urlText.lines()
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                    .forEach { line -> viewModel.addReferenceUrlAndDownload(projectId, line) }
            }
        )
    }

    if (showRenameDialog && currentProject != null) {
        var editedName by remember(currentProject.id) { mutableStateOf(currentProject.name) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("重新命名專案") },
            text = {
                OutlinedTextField(
                    value = editedName,
                    onValueChange = { editedName = it },
                    label = { Text("專案名稱") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.renameProject(currentProject, editedName)
                        showRenameDialog = false
                    },
                    enabled = editedName.isNotBlank()
                ) {
                    Text("儲存")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun SetupTab(
    project: VideoProjectEntity?,
    tracks: List<ReferenceTrackEntity>,
    onPickVideo: () -> Unit,
    onAddUrl: () -> Unit,
    onPickLocalRef: () -> Unit,
    onRetryTrack: (Long) -> Unit,
    onDeleteTrack: (ReferenceTrackEntity) -> Unit,
    onRunMatch: () -> Unit
) {
    val hasVideo = !project?.videoFilePath.isNullOrBlank()
    val readyTrackCount = tracks.count { it.status == TrackStatus.READY }
    val isMatching = project?.matchStatus == MatchStatus.MATCHING

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Step 1: Recorded video selector card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("步驟一：選擇已拍攝的影片", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(6.dp))
                    if (hasVideo) {
                        Text(
                            text = "${project?.videoDisplayName ?: "已匯入影片"} · 長度 ${formatMs(project?.videoDurationMs ?: 0L)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        Text(
                            text = "從手機相簿選擇要更換聲音的影片（MP4 / MOV）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(onClick = onPickVideo, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Movie, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (hasVideo) "更換拍攝影片" else "從相簿選擇影片")
                    }
                }
            }
        }

        // Step 2: Reference songs header & actions (URL + Local Video/Audio)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "步驟二：已知歌曲清單（支援多首串燒）",
                    style = MaterialTheme.typography.titleSmall
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onAddUrl,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.AddLink, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("貼連結", maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(
                        onClick = onPickLocalRef,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Movie, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("本地影片/音檔", maxLines = 1, softWrap = false)
                    }
                }
            }
        }

        if (tracks.isEmpty()) {
            item {
                Text(
                    text = "請貼上 YouTube／YT Music／IG 連結、從相簿選擇本地影片/音檔，或從其他 App 點擊「分享 → MedleyCrop」。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(tracks, key = { it.id }) { track ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(track.title, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                            val info = when (track.status) {
                                TrackStatus.PENDING -> "${track.platform} · 排隊中"
                                TrackStatus.DOWNLOADING -> "${track.platform} · 下載純音軌中..."
                                TrackStatus.READY -> "${track.platform} · 已就緒 (${formatMs(track.durationMs)})"
                                TrackStatus.FAILED -> "${track.platform} · 失敗：${track.errorMessage ?: ""}"
                            }
                            Text(
                                text = info,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (track.status == TrackStatus.FAILED) {
                                    MaterialTheme.colorScheme.error
                                } else if (track.status == TrackStatus.READY) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                        Row {
                            if (track.status == TrackStatus.FAILED) {
                                IconButton(onClick = { onRetryTrack(track.id) }) {
                                    Icon(Icons.Default.Refresh, contentDescription = "重試下載")
                                }
                            }
                            IconButton(onClick = { onDeleteTrack(track) }) {
                                Icon(Icons.Default.Delete, contentDescription = "移除歌曲")
                            }
                        }
                    }
                }
            }
        }

        // Step 3: Trigger acoustic fingerprint matching
        item {
            Spacer(Modifier.height(4.dp))
            Button(
                onClick = onRunMatch,
                enabled = hasVideo && readyTrackCount > 0 && !isMatching,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (isMatching) {
                    CircularProgressIndicator(
                        modifier = Modifier.height(18.dp).width(18.dp),
                        strokeWidth = 2.dp
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("聲紋辨識對齊中...")
                } else {
                    Icon(Icons.Default.GraphicEq, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("開始聲紋辨識並自動對齊")
                }
            }

            if (project?.matchStatus == MatchStatus.FAILED && !project.matchError.isNullOrBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = project.matchError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun PreviewAndTuneTab(
    project: VideoProjectEntity?,
    tracks: List<ReferenceTrackEntity>,
    segments: List<MatchedSegmentEntity>,
    viewModel: MainViewModel,
    isRendering: Boolean,
    previewVideoPath: String?,
    lastExportedPath: String?,
    onShareFile: (String) -> Unit
) {
    val trackMap = remember(tracks) { tracks.associateBy { it.id } }
    val validSegments = remember(segments) {
        segments.filter { it.confidence >= 0.50f }.sortedBy { it.videoStartMs }
    }
    val isSingleSongMode = remember(validSegments) {
        validSegments.isNotEmpty() && validSegments.map { it.referenceTrackId }.distinct().size == 1
    }
    val singleSongTitle = if (isSingleSongMode) {
        trackMap[validSegments.first().referenceTrackId]?.title ?: "單曲音軌"
    } else null
    val previewMode by viewModel.previewMode.collectAsState()
    val activeAudioTag by viewModel.activeAudioPreviewTag.collectAsState()
    val playerPositionMs by viewModel.playerPositionMs.collectAsState()
    val savedReturnPosMs by viewModel.savedPreviewReturnPosMs.collectAsState()
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    var highlightedSegmentId by remember { mutableStateOf<Long?>(null) }

    val videoDurationMs = project?.videoDurationMs ?: (validSegments.maxOfOrNull { it.videoEndMs } ?: 0L)
    val timelineItems = remember(validSegments, videoDurationMs) {
        buildTimelineDisplayItems(validSegments, videoDurationMs)
    }

    val activePlaybackSegment = remember(validSegments, playerPositionMs) {
        validSegments.firstOrNull { it.enabled && playerPositionMs in it.videoStartMs..it.videoEndMs }
    }

    // Header items count before timelineItems inside LazyColumn
    val timelineHeaderOffset = 1 +
        (if (!lastExportedPath.isNullOrBlank()) 1 else 0) +
        (if (project != null) 1 else 0)

    fun scrollToSegment(segId: Long) {
        val itemIdx = timelineItems.indexOfFirst { it is TimelineDisplayItem.Matched && it.segment.id == segId }
        if (itemIdx >= 0) {
            viewModel.saveCurrentPreviewPosition()
            highlightedSegmentId = segId
            coroutineScope.launch {
                listState.animateScrollToItem(timelineHeaderOffset + itemIdx)
            }
        }
    }

    fun jumpBackToPreview() {
        viewModel.returnToSavedPreviewPosition()
        coroutineScope.launch {
            listState.animateScrollToItem(0)
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Embedded ExoPlayer Video Preview + Live Song Timestamp + Quick Jump + Export
        item {
            VideoPreviewPlayer(exoPlayer = viewModel.exoPlayer)
            Spacer(Modifier.height(8.dp))

            // Live playback position mapped to original song timestamp
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    if (activePlaybackSegment != null) {
                        val activeSongTitle = trackMap[activePlaybackSegment.referenceTrackId]?.title ?: "未知歌曲"
                        val currentSongPosMs = activePlaybackSegment.effectiveSongStartMs +
                            (playerPositionMs - activePlaybackSegment.videoStartMs).coerceAtLeast(0L)
                        Text(
                            text = "目前對應原曲：「$activeSongTitle」 ${formatMs(currentSongPosMs)}",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "影片進度 ${formatMs(playerPositionMs)} / ${formatMs(videoDurationMs)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            text = "目前位置：影片 ${formatMs(playerPositionMs)}（未覆蓋／靜音區段）",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (validSegments.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (activePlaybackSegment != null) {
                        item(key = "jump_current") {
                            OutlinedButton(onClick = { scrollToSegment(activePlaybackSegment.id) }) {
                                Icon(Icons.Default.MyLocation, contentDescription = null)
                                Spacer(Modifier.width(4.dp))
                                Text("跳至目前片段調整", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                    if (savedReturnPosMs != null) {
                        item(key = "return_preview") {
                            OutlinedButton(onClick = { jumpBackToPreview() }) {
                                Icon(Icons.Default.Replay, contentDescription = null)
                                Spacer(Modifier.width(4.dp))
                                Text("跳回預覽 (${formatMs(savedReturnPosMs!!)})", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                    items(validSegments, key = { "pill_${it.id}" }) { seg ->
                        val idx = validSegments.indexOf(seg) + 1
                        val title = trackMap[seg.referenceTrackId]?.title ?: "歌曲"
                        OutlinedButton(onClick = { scrollToSegment(seg.id) }) {
                            Text(
                                text = "#$idx ${title.take(10)}",
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = previewMode == PreviewVideoMode.ORIGINAL,
                    onClick = {
                        project?.videoFilePath?.let { viewModel.playOriginalVideo(it) }
                    },
                    enabled = !project?.videoFilePath.isNullOrBlank() && !isRendering,
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 3),
                    icon = {}
                ) {
                    Text(
                        text = "原影片",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                SegmentedButton(
                    selected = previewMode == PreviewVideoMode.REPLACED,
                    onClick = { project?.let { viewModel.renderPreviewVideo(it.id, dualTrackSyncCheck = false) } },
                    enabled = project != null && validSegments.any { it.enabled } && !isRendering,
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 3),
                    icon = {}
                ) {
                    Text(
                        text = "純換音",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                SegmentedButton(
                    selected = previewMode == PreviewVideoMode.DUAL_TRACK_SYNC,
                    onClick = { project?.let { viewModel.renderPreviewVideo(it.id, dualTrackSyncCheck = true) } },
                    enabled = project != null && validSegments.any { it.enabled } && !isRendering,
                    shape = SegmentedButtonDefaults.itemShape(index = 2, count = 3),
                    icon = {}
                ) {
                    Text(
                        text = "雙軌對拍",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = when (previewMode) {
                    PreviewVideoMode.ORIGINAL -> "目前預覽：原始拍攝影片聲音"
                    PreviewVideoMode.REPLACED -> "目前預覽：僅播放替換後的乾淨音樂"
                    PreviewVideoMode.DUAL_TRACK_SYNC -> "目前預覽：雙軌對拍（同時播放原錄影聲 + 乾淨音樂確認對齊）"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { project?.let { viewModel.exportVideoToGallery(it.id) } },
                enabled = project != null && validSegments.any { it.enabled } && !isRendering,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (isRendering) {
                    CircularProgressIndicator(
                        modifier = Modifier.height(18.dp).width(18.dp),
                        strokeWidth = 2.dp
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("無損畫質合成中...")
                } else {
                    Icon(Icons.Default.SaveAlt, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("無損畫質匯出至相簿")
                }
            }
        }

        if (!lastExportedPath.isNullOrBlank()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "已匯出至相簿：${File(lastExportedPath).name}",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { onShareFile(lastExportedPath) }) {
                            Icon(Icons.Default.Share, contentDescription = "分享影片")
                        }
                    }
                }
            }
        }

        // Audio replacement mode card (compact when single-song mode)
        if (project != null) {
            item {
                val isFullReplace = project.ambientRetentionRatio <= 0.001f && !project.keepOriginalOnUnmatched
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        if (isSingleSongMode && singleSongTitle != null) {
                            Text(
                                text = "單曲模式：$singleSongTitle（共 ${validSegments.size} 段，請專注調整時間）",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(6.dp))
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (isSingleSongMode) "100% 靜音原影片聲音" else "完全取代原錄製聲音（100% 靜音現場音）",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                if (!isSingleSongMode) {
                                    Text(
                                        text = "僅輸出對齊後的 YouTube／IG 乾淨多首音源",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Switch(
                                checked = isFullReplace,
                                onCheckedChange = { full ->
                                    if (full) {
                                        viewModel.updateMixSettings(project, 0f, false)
                                    } else {
                                        viewModel.updateMixSettings(project, 0.15f, true)
                                    }
                                }
                            )
                        }

                        if (!isFullReplace) {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = "現場原聲保留比例：${(project.ambientRetentionRatio * 100).toInt()}%",
                                style = MaterialTheme.typography.labelLarge
                            )
                            Slider(
                                value = project.ambientRetentionRatio,
                                onValueChange = { ratio ->
                                    viewModel.updateMixSettings(project, ratio, project.keepOriginalOnUnmatched)
                                },
                                valueRange = 0f..0.5f
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "未匹配區段保留原影片聲音",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                Switch(
                                    checked = project.keepOriginalOnUnmatched,
                                    onCheckedChange = { checked ->
                                        viewModel.updateMixSettings(project, project.ambientRetentionRatio, checked)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Matched segments + explicit Silent Gap items (>= 50% confidence only)
        if (validSegments.isEmpty()) {
            item {
                Text(
                    text = "尚無信心度達 50% 以上的辨識結果，請於「影片與歌曲」分頁匯入所有出現的歌曲後點擊「開始聲紋辨識並自動對齊」。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(timelineItems, key = { it.key }) { item ->
                when (item) {
                    is TimelineDisplayItem.SilentGap -> {
                        val prevTrack = item.prevSegment?.let { trackMap[it.referenceTrackId] }
                        val nextTrack = item.nextSegment?.let { trackMap[it.referenceTrackId] }
                        SilentGapCard(
                            gap = item,
                            prevSongTitle = prevTrack?.title,
                            nextSongTitle = nextTrack?.title,
                            prevTrackDurationMs = prevTrack?.durationMs ?: 0L,
                            onExtendFromPrev = item.prevSegment?.let { prev ->
                                {
                                    val songRemain = ((prevTrack?.durationMs ?: Long.MAX_VALUE) -
                                        (prev.effectiveSongStartMs + (prev.videoEndMs - prev.videoStartMs))).coerceAtLeast(0L)
                                    val extMs = minOf(item.endMs - prev.videoEndMs, songRemain)
                                    if (extMs > 0L) {
                                        viewModel.extendSegmentIntoGap(prev, prev.videoStartMs, prev.videoEndMs + extMs)
                                    }
                                }
                            },
                            onExtendFromNext = item.nextSegment?.let { next ->
                                {
                                    val extMs = minOf(next.videoStartMs - item.startMs, next.effectiveSongStartMs)
                                    if (extMs > 0L) {
                                        viewModel.extendSegmentIntoGap(next, next.videoStartMs - extMs, next.videoEndMs)
                                    }
                                }
                            }
                        )
                    }
                    is TimelineDisplayItem.Matched -> {
                        val seg = item.segment
                        val track = trackMap[seg.referenceTrackId]
                        val segDurMs = (seg.videoEndMs - seg.videoStartMs).coerceAtLeast(500L)
                        val headTag = "${seg.id}_head"
                        val tailTag = "${seg.id}_tail"
                        val edgeDurMs = minOf(3500L, segDurMs)
                        val headStart = seg.effectiveSongStartMs
                        val tailEnd = seg.effectiveSongStartMs + segDurMs
                        val tailStart = (tailEnd - edgeDurMs).coerceAtLeast(headStart)

                        val segIndex = validSegments.indexOfFirst { it.id == seg.id }.coerceAtLeast(0) + 1
                        val otherSegments = validSegments
                            .filter { it.id != seg.id && it.enabled }
                            .map { it to (trackMap[it.referenceTrackId]?.title ?: "其他歌曲") }

                        MatchedSegmentCard(
                            segment = seg,
                            segmentIndex = segIndex,
                            songTitle = track?.title ?: "未知歌曲",
                            isSingleSongMode = isSingleSongMode,
                            isHighlighted = highlightedSegmentId == seg.id,
                            savedPreviewReturnPosMs = savedReturnPosMs,
                            videoDurationMs = project?.videoDurationMs ?: seg.videoEndMs,
                            otherEnabledSegments = otherSegments,
                            isPlayingHead = activeAudioTag == headTag,
                            isPlayingTail = activeAudioTag == tailTag,
                            onJumpToSegmentInPreview = {
                                viewModel.seekVideoTo(seg.videoStartMs, autoPlay = true)
                                coroutineScope.launch { listState.animateScrollToItem(0) }
                            },
                            onReturnToSavedPreview = { jumpBackToPreview() },
                            onPreviewHead = {
                                viewModel.toggleSegmentEdgePreview(
                                    tag = headTag,
                                    audioFilePath = track?.localAudioPath,
                                    clipStartMs = headStart,
                                    clipEndMs = headStart + edgeDurMs
                                )
                            },
                            onPreviewTail = {
                                viewModel.toggleSegmentEdgePreview(
                                    tag = tailTag,
                                    audioFilePath = track?.localAudioPath,
                                    clipStartMs = tailStart,
                                    clipEndMs = tailEnd
                                )
                            },
                            onAutoPreviewEdge = { clipStart, clipEnd, isTail ->
                                val tag = if (isTail) tailTag else headTag
                                viewModel.stopAudioPreview()
                                viewModel.toggleSegmentEdgePreview(
                                    tag = tag,
                                    audioFilePath = track?.localAudioPath,
                                    clipStartMs = clipStart,
                                    clipEndMs = clipEnd
                                )
                            },
                            onOverlapBlocked = {
                                viewModel.stopAudioPreview()
                                viewModel.showWarningBanner("偵測到片段重疊，請先調整解決重疊後再試聽")
                            },
                            onToggleEnabled = { viewModel.toggleSegmentEnabled(seg, it) },
                            onNudgeOffset = { delta -> viewModel.nudgeSegmentOffset(seg, delta) },
                            onResetOffset = { viewModel.resetSegmentOffset(seg) },
                            onRangeChanged = { s, e -> viewModel.updateSegmentVideoRange(seg, s, e) }
                        )
                    }
                }
            }
        }
    }
}

private sealed class TimelineDisplayItem(val key: String) {
    data class Matched(val segment: MatchedSegmentEntity) : TimelineDisplayItem("seg_${segment.id}")
    data class SilentGap(
        val startMs: Long,
        val endMs: Long,
        val prevSegment: MatchedSegmentEntity?,
        val nextSegment: MatchedSegmentEntity?
    ) : TimelineDisplayItem("gap_${startMs}_$endMs")
}

private fun buildTimelineDisplayItems(
    segments: List<MatchedSegmentEntity>,
    videoDurationMs: Long
): List<TimelineDisplayItem> {
    if (segments.isEmpty()) return emptyList()
    val sorted = segments.sortedBy { it.videoStartMs }
    val items = mutableListOf<TimelineDisplayItem>()
    val minGapMs = 150L
    var cursor = 0L

    for (i in sorted.indices) {
        val seg = sorted[i]
        if (seg.videoStartMs - cursor >= minGapMs) {
            items.add(
                TimelineDisplayItem.SilentGap(
                    startMs = cursor,
                    endMs = seg.videoStartMs,
                    prevSegment = if (i > 0) sorted[i - 1] else null,
                    nextSegment = seg
                )
            )
        }
        items.add(TimelineDisplayItem.Matched(seg))
        cursor = maxOf(cursor, seg.videoEndMs)
    }

    if (videoDurationMs - cursor >= minGapMs) {
        items.add(
            TimelineDisplayItem.SilentGap(
                startMs = cursor,
                endMs = videoDurationMs,
                prevSegment = sorted.last(),
                nextSegment = null
            )
        )
    }

    return items
}

@Composable
private fun SilentGapCard(
    gap: TimelineDisplayItem.SilentGap,
    prevSongTitle: String?,
    nextSongTitle: String?,
    prevTrackDurationMs: Long,
    onExtendFromPrev: (() -> Unit)?,
    onExtendFromNext: (() -> Unit)?
) {
    val gapSec = (gap.endMs - gap.startMs) / 1000.0
    val canExtendPrev = gap.prevSegment != null && onExtendFromPrev != null &&
        ((prevTrackDurationMs <= 0L) ||
            (gap.prevSegment.effectiveSongStartMs + (gap.prevSegment.videoEndMs - gap.prevSegment.videoStartMs) < prevTrackDurationMs))
    val canExtendNext = gap.nextSegment != null && onExtendFromNext != null &&
        gap.nextSegment.effectiveSongStartMs > 0L

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f)
        )
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.VolumeOff,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "目前靜音／未覆蓋片段",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                    Text(
                        text = "${formatMs(gap.startMs)} – ${formatMs(gap.endMs)}  (共 ${String.format(Locale.US, "%.1f", gapSec)} 秒)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (canExtendPrev || canExtendNext) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (canExtendPrev) {
                        OutlinedButton(
                            onClick = { onExtendFromPrev?.invoke() },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = "延伸前曲${prevSongTitle?.take(6)?.let { "($it)" } ?: ""}",
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1
                            )
                        }
                    }
                    if (canExtendNext) {
                        OutlinedButton(
                            onClick = { onExtendFromNext?.invoke() },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = "延伸後曲${nextSongTitle?.take(6)?.let { "($it)" } ?: ""}",
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MatchedSegmentCard(
    segment: MatchedSegmentEntity,
    segmentIndex: Int,
    songTitle: String,
    isSingleSongMode: Boolean,
    isHighlighted: Boolean,
    savedPreviewReturnPosMs: Long?,
    videoDurationMs: Long,
    otherEnabledSegments: List<Pair<MatchedSegmentEntity, String>>,
    isPlayingHead: Boolean,
    isPlayingTail: Boolean,
    onJumpToSegmentInPreview: () -> Unit,
    onReturnToSavedPreview: () -> Unit,
    onPreviewHead: () -> Unit,
    onPreviewTail: () -> Unit,
    onAutoPreviewEdge: (clipStartMs: Long, clipEndMs: Long, isTail: Boolean) -> Unit,
    onOverlapBlocked: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onNudgeOffset: (Long) -> Unit,
    onResetOffset: () -> Unit,
    onRangeChanged: (Long, Long) -> Unit
) {
    val safeDur = videoDurationMs.coerceAtLeast(segment.videoEndMs).coerceAtLeast(1000L).toFloat()
    var range by remember(segment.videoStartMs, segment.videoEndMs, safeDur) {
        mutableStateOf(
            segment.videoStartMs.toFloat().coerceIn(0f, safeDur)..segment.videoEndMs.toFloat().coerceIn(0f, safeDur)
        )
    }
    // Safety lock guard: disabled by default so vertical scrolling never shifts trim handles accidentally
    var isRangeUnlocked by remember(segment.id) { mutableStateOf(false) }

    val liveStartMs = range.start.toLong()
    val liveEndMs = range.endInclusive.toLong()
    val liveDurSec = (liveEndMs - liveStartMs) / 1000.0
    val deltaStartMs = liveStartMs - segment.videoStartMs
    val liveSongStartMs = (segment.effectiveSongStartMs + deltaStartMs).coerceAtLeast(0L)
    val liveSongEndMs = liveSongStartMs + (liveEndMs - liveStartMs)

    val liveOverlaps = if (segment.enabled) {
        otherEnabledSegments.mapNotNull { (other, otherTitle) ->
            val ovStart = maxOf(liveStartMs, other.videoStartMs)
            val ovEnd = minOf(liveEndMs, other.videoEndMs)
            if (ovEnd - ovStart > 50L) {
                val ovSec = (ovEnd - ovStart) / 1000.0
                "與「$otherTitle」重疊 ${String.format(Locale.US, "%.1f", ovSec)} 秒（${formatMs(ovStart)}–${formatMs(ovEnd)}）"
            } else {
                null
            }
        }
    } else {
        emptyList()
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        border = if (isHighlighted) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isSingleSongMode) "片段 #$segmentIndex" else songTitle,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1
                    )
                    val confPct = (segment.confidence * 100).toInt()
                    val summaryText = if (isSingleSongMode) {
                        "影片 ${formatMs(liveStartMs)}–${formatMs(liveEndMs)} (${String.format(Locale.US, "%.1f", liveDurSec)}s) → 原曲 ${formatMs(liveSongStartMs)}–${formatMs(liveSongEndMs)}"
                    } else {
                        "影片 ${formatMs(liveStartMs)}–${formatMs(liveEndMs)} (${String.format(Locale.US, "%.1f", liveDurSec)}s)  →  原曲 ${formatMs(liveSongStartMs)}–${formatMs(liveSongEndMs)}  |  信心度 $confPct%"
                    }
                    Text(
                        text = summaryText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (!isSingleSongMode || otherEnabledSegments.isNotEmpty()) {
                    Switch(checked = segment.enabled, onCheckedChange = onToggleEnabled)
                }
            }

            if (liveOverlaps.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error
                        )
                        Column {
                            Text(
                                text = "偵測到音樂片段時間重疊（將會雙曲混音）",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.error
                            )
                            liveOverlaps.forEach { msg ->
                                Text(
                                    text = msg,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // Head / Tail audio edge preview buttons (blocked when overlapping)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        if (liveOverlaps.isNotEmpty()) onOverlapBlocked() else onPreviewHead()
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (isPlayingHead) Icons.Default.Stop else Icons.Default.PlayArrow,
                        contentDescription = null
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (isPlayingHead) "停止預聽" else "預聽開頭 3.5s",
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        softWrap = false
                    )
                }
                OutlinedButton(
                    onClick = {
                        if (liveOverlaps.isNotEmpty()) onOverlapBlocked() else onPreviewTail()
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (isPlayingTail) Icons.Default.Stop else Icons.Default.PlayArrow,
                        contentDescription = null
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (isPlayingTail) "停止預聽" else "預聽結尾 3.5s",
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            // Millisecond offset fine-tuning controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val offsetSign = if (segment.fineOffsetMs > 0) "+" else ""
                Text(
                    text = "對拍微調：${offsetSign}${segment.fineOffsetMs} ms",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary
                )
                if (segment.fineOffsetMs != 0L) {
                    TextButton(onClick = onResetOffset) { Text("歸零") }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(-50L to "-50ms", -10L to "-10ms", 10L to "+10ms", 50L to "+50ms").forEach { (delta, label) ->
                    OutlinedButton(
                        onClick = { onNudgeOffset(delta) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(label, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (isRangeUnlocked) {
                        "已解鎖拖曳：影片 ${formatMs(liveStartMs)}–${formatMs(liveEndMs)} (${String.format(Locale.US, "%.1f", liveDurSec)}s)"
                    } else {
                        "區間已鎖定防誤滑（${formatMs(liveStartMs)}–${formatMs(liveEndMs)}）"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isRangeUnlocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { isRangeUnlocked = !isRangeUnlocked }) {
                    Icon(
                        imageVector = if (isRangeUnlocked) Icons.Default.LockOpen else Icons.Default.Lock,
                        contentDescription = null
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(if (isRangeUnlocked) "鎖定" else "解鎖調整")
                }
            }
            RangeSlider(
                value = range,
                enabled = isRangeUnlocked,
                onValueChange = { updated ->
                    val minSpan = 1000f
                    val s = updated.start
                    val e = updated.endInclusive.coerceAtLeast(s + minSpan).coerceAtMost(safeDur)
                    range = s.coerceAtMost((e - minSpan).coerceAtLeast(0f))..e
                },
                onValueChangeFinished = {
                    val newStart = range.start.toLong()
                    val newEnd = range.endInclusive.toLong()
                    val oldStart = segment.videoStartMs
                    val oldEnd = segment.videoEndMs
                    onRangeChanged(newStart, newEnd)

                    val hasOverlapAfterDrag = segment.enabled && otherEnabledSegments.any { (other, _) ->
                        minOf(newEnd, other.videoEndMs) - maxOf(newStart, other.videoStartMs) > 50L
                    }
                    if (hasOverlapAfterDrag) {
                        onOverlapBlocked()
                    } else {
                        val newDur = (newEnd - newStart).coerceAtLeast(500L)
                        val edgeDur = minOf(3500L, newDur)
                        val newSongStart = (segment.effectiveSongStartMs + (newStart - oldStart)).coerceAtLeast(0L)
                        val newSongEnd = newSongStart + newDur
                        val movedTailMore = kotlin.math.abs(newEnd - oldEnd) > kotlin.math.abs(newStart - oldStart)
                        if (movedTailMore) {
                            onAutoPreviewEdge((newSongEnd - edgeDur).coerceAtLeast(newSongStart), newSongEnd, true)
                        } else {
                            onAutoPreviewEdge(newSongStart, newSongStart + edgeDur, false)
                        }
                    }
                },
                valueRange = 0f..safeDur
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TextButton(
                    onClick = onJumpToSegmentInPreview,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("從此段播影片", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
                if (savedPreviewReturnPosMs != null) {
                    TextButton(
                        onClick = onReturnToSavedPreview,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Replay, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "跳回預覽 (${formatMs(savedPreviewReturnPosMs)})",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AddReferenceUrlDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("貼上已知歌曲連結（YT / YT Music / IG）") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("支援一次貼上多行連結") },
                placeholder = { Text("https://music.youtube.com/watch?v=...\nhttps://youtu.be/...\nhttps://www.instagram.com/reel/...") },
                minLines = 3,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text) }, enabled = text.isNotBlank()) {
                Text("加入下載")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
