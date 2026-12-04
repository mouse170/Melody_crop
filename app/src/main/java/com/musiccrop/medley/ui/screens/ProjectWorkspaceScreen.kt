package com.musiccrop.medley.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddLink
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Share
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
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) viewModel.importLocalVideo(projectId, uri)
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
}

@Composable
private fun SetupTab(
    project: VideoProjectEntity?,
    tracks: List<ReferenceTrackEntity>,
    onPickVideo: () -> Unit,
    onAddUrl: () -> Unit,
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

        // Step 2: Reference songs header & action
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "步驟二：已知歌曲清單（支援多首串燒）",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onAddUrl) {
                    Icon(Icons.Default.AddLink, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("貼連結", maxLines = 1, softWrap = false)
                }
            }
        }

        if (tracks.isEmpty()) {
            item {
                Text(
                    text = "請貼上 YouTube／Instagram 歌曲連結，或直接從 YouTube／IG App 點擊「分享 → MedleyCrop」。",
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
    val validSegments = remember(segments) { segments.filter { it.confidence >= 0.50f } }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Embedded ExoPlayer Video Preview
        item {
            VideoPreviewPlayer(exoPlayer = viewModel.exoPlayer)
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        project?.videoFilePath?.let { viewModel.loadVideoIntoPlayer(it, autoPlay = true) }
                    },
                    enabled = !project?.videoFilePath.isNullOrBlank(),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("播原影片")
                }
                Button(
                    onClick = { project?.let { viewModel.renderPreviewVideo(it.id) } },
                    enabled = project != null && validSegments.any { it.enabled } && !isRendering,
                    modifier = Modifier.weight(1f)
                ) {
                    if (isRendering) {
                        CircularProgressIndicator(
                            modifier = Modifier.height(16.dp).width(16.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("合成預覽")
                    }
                }
                Button(
                    onClick = { project?.let { viewModel.exportVideoToGallery(it.id) } },
                    enabled = project != null && validSegments.any { it.enabled } && !isRendering,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.SaveAlt, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("存至相簿")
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

        // Audio replacement mode card (default: 100% replace original recorded sound)
        if (project != null) {
            item {
                val isFullReplace = project.ambientRetentionRatio <= 0.001f && !project.keepOriginalOnUnmatched
                Card(
                    modifier = Modifier.fillMaxWidth(),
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
                                    text = "完全取代原錄製聲音（100% 靜音現場音）",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = "僅輸出對齊後的 YouTube／IG 乾淨多首音源",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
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

        // Matched segments list (>= 50% confidence only)
        if (validSegments.isEmpty()) {
            item {
                Text(
                    text = "尚無信心度達 50% 以上的辨識結果，請於「影片與歌曲」分頁匯入所有出現的歌曲後點擊「開始聲紋辨識並自動對齊」。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(validSegments, key = { it.id }) { seg ->
                val track = trackMap[seg.referenceTrackId]
                MatchedSegmentCard(
                    segment = seg,
                    songTitle = track?.title ?: "未知歌曲",
                    videoDurationMs = project?.videoDurationMs ?: seg.videoEndMs,
                    onToggleEnabled = { viewModel.toggleSegmentEnabled(seg, it) },
                    onNudgeOffset = { delta -> viewModel.nudgeSegmentOffset(seg, delta) },
                    onResetOffset = { viewModel.resetSegmentOffset(seg) },
                    onRangeChanged = { s, e -> viewModel.updateSegmentVideoRange(seg, s, e) }
                )
            }
        }
    }
}

@Composable
private fun MatchedSegmentCard(
    segment: MatchedSegmentEntity,
    songTitle: String,
    videoDurationMs: Long,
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

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(songTitle, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                    val confPct = (segment.confidence * 100).toInt()
                    Text(
                        text = "影片 ${formatMs(segment.videoStartMs)}–${formatMs(segment.videoEndMs)}  →  原曲 ${formatMs(segment.effectiveSongStartMs)}  |  信心度 $confPct%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Switch(checked = segment.enabled, onCheckedChange = onToggleEnabled)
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
            Text(
                text = "替換區間微調（拖曳自動鎖定對拍）：",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            RangeSlider(
                value = range,
                onValueChange = { updated ->
                    val minSpan = 1000f
                    val s = updated.start
                    val e = updated.endInclusive.coerceAtLeast(s + minSpan).coerceAtMost(safeDur)
                    range = s.coerceAtMost((e - minSpan).coerceAtLeast(0f))..e
                },
                onValueChangeFinished = {
                    onRangeChanged(range.start.toLong(), range.endInclusive.toLong())
                },
                valueRange = 0f..safeDur
            )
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
