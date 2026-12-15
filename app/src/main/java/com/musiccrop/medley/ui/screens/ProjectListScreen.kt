package com.musiccrop.medley.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.musiccrop.medley.BuildConfig
import com.musiccrop.medley.data.local.VideoProjectEntity
import com.musiccrop.medley.ui.CachedAudioTrackItem
import com.musiccrop.medley.ui.MainViewModel
import com.musiccrop.medley.ui.components.CookieWebLoginDialog
import com.musiccrop.medley.ui.components.formatMs
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectListScreen(
    viewModel: MainViewModel,
    onOpenProject: (Long) -> Unit
) {
    val projects by viewModel.projects.collectAsState()
    val hasCookies by viewModel.hasCookies.collectAsState()
    val isDarkTheme by viewModel.isDarkTheme.collectAsState()
    val downloadedSongs by viewModel.downloadedSongs.collectAsState()
    val availableUpdate by viewModel.availableUpdate.collectAsState()
    val updateProgress by viewModel.updateDownloadProgress.collectAsState()
    val isCheckingUpdate by viewModel.isCheckingUpdate.collectAsState()
    var showCreateDialog by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showDownloadedSongsDialog by remember { mutableStateOf(false) }
    var showWebCookieLoginDialog by remember { mutableStateOf(false) }
    var renamingProject by remember { mutableStateOf<VideoProjectEntity?>(null) }

    val cookiePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.importCookies(uri)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("MedleyCrop 影片音軌替換") },
                actions = {
                    IconButton(onClick = { showSettingsDialog = true }) {
                        Icon(Icons.Default.Settings, contentDescription = "引擎與 Cookies 設定")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showCreateDialog = true }) {
                Icon(Icons.Default.Add, contentDescription = "新增換音專案")
            }
        }
    ) { padding ->
        if (projects.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "尚無影片換音專案",
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "建立專案並選擇手機拍攝影片，匯入已知歌曲的 YouTube／Instagram 連結，系統將自動辨識時間點並替換為高音質原曲。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(projects, key = { it.id }) { project ->
                    VideoProjectCard(
                        project = project,
                        onClick = { onOpenProject(project.id) },
                        onRename = { renamingProject = project },
                        onDelete = { viewModel.deleteProject(project) }
                    )
                }
            }
        }
    }

    if (showCreateDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text("建立影片換音專案") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("專案名稱") },
                    placeholder = { Text("例如：練舞影片換原曲") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showCreateDialog = false
                        viewModel.createProject(name) { id -> onOpenProject(id) }
                    }
                ) {
                    Text("建立")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) { Text("取消") }
            }
        )
    }

    if (showSettingsDialog) {
        val totalSizeMb = downloadedSongs.sumOf { it.fileSizeBytes } / (1024.0 * 1024.0)
        AlertDialog(
            onDismissRequest = { showSettingsDialog = false },
            title = { Text("選項與儲存空間管理") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("亮色／深色主題", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = if (isDarkTheme) "目前：深色工作室主題" else "目前：亮色日間主題",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = !isDarkTheme,
                            onCheckedChange = { lightMode -> viewModel.setDarkTheme(!lightMode) }
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            showSettingsDialog = false
                            showDownloadedSongsDialog = true
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "管理已下載的所有歌曲 (${downloadedSongs.size} 首 · ${String.format(Locale.US, "%.1f", totalSizeMb)} MB)"
                        )
                    }
                    Text(
                        text = "若 IG Reels 或部分受限影片無法下載，可直接在手機內建瀏覽器登入 IG／YouTube，App 會自動擷取登入 Cookie。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = {
                            showSettingsDialog = false
                            showWebCookieLoginDialog = true
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (hasCookies) "內建瀏覽器登入更新 Cookie（已設定）" else "手機內建瀏覽器登入並擷取 Cookie")
                    }
                    OutlinedButton(
                        onClick = { viewModel.updateYtDlp() },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("檢查並更新 yt-dlp 核心")
                    }
                    OutlinedButton(
                        onClick = {
                            showSettingsDialog = false
                            viewModel.checkForAppUpdate(silent = false)
                        },
                        enabled = !isCheckingUpdate,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("檢查 App 新版本 (目前 v${BuildConfig.VERSION_NAME})")
                    }
                    OutlinedButton(
                        onClick = { cookiePicker.launch(arrayOf("text/plain", "*/*")) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("進階：從檔案匯入 cookies.txt")
                    }
                    if (hasCookies) {
                        TextButton(
                            onClick = { viewModel.clearCookies() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("清除已儲存的 cookies.txt", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSettingsDialog = false }) { Text("關閉") }
            }
        )
    }

    if (showDownloadedSongsDialog) {
        DownloadedSongsManagerDialog(
            songs = downloadedSongs,
            onDeleteSong = { viewModel.deleteCachedSong(it.localAudioPath) },
            onClearAll = { viewModel.clearAllCachedSongs(downloadedSongs) },
            onDismiss = { showDownloadedSongsDialog = false }
        )
    }

    if (showWebCookieLoginDialog) {
        CookieWebLoginDialog(
            onCaptureCookies = {
                viewModel.captureCookiesFromWebView {
                    showWebCookieLoginDialog = false
                }
            },
            onDismiss = { showWebCookieLoginDialog = false }
        )
    }

    renamingProject?.let { target ->
        var editedName by remember(target.id) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renamingProject = null },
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
                        viewModel.renameProject(target, editedName)
                        renamingProject = null
                    },
                    enabled = editedName.isNotBlank()
                ) {
                    Text("儲存")
                }
            },
            dismissButton = {
                TextButton(onClick = { renamingProject = null }) { Text("取消") }
            }
        )
    }

    availableUpdate?.let { release ->
        val sizeMb = release.apkSizeBytes / (1024.0 * 1024.0)
        AlertDialog(
            onDismissRequest = { viewModel.dismissAvailableUpdate() },
            title = { Text("發現新版本 ${release.tagName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "目前版本：v${BuildConfig.VERSION_NAME}  →  最新版本：${release.tagName} (${String.format(Locale.US, "%.1f", sizeMb)} MB)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (release.releaseNotes.isNotBlank()) {
                        Text(
                            text = release.releaseNotes,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (updateProgress != null) {
                        val pct = ((updateProgress ?: 0f) * 100).toInt()
                        Text("正在下載更新檔：$pct%", style = MaterialTheme.typography.labelMedium)
                        LinearProgressIndicator(
                            progress = { updateProgress ?: 0f },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { viewModel.downloadAndInstallUpdate(release) },
                    enabled = updateProgress == null
                ) {
                    Text(if (updateProgress == null) "立即下載並安裝" else "下載中...")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { viewModel.dismissAvailableUpdate() },
                    enabled = updateProgress == null
                ) {
                    Text("稍後再說")
                }
            }
        )
    }
}

@Composable
private fun DownloadedSongsManagerDialog(
    songs: List<CachedAudioTrackItem>,
    onDeleteSong: (CachedAudioTrackItem) -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit
) {
    val totalMb = songs.sumOf { it.fileSizeBytes } / (1024.0 * 1024.0)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("已下載歌曲管理") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "共 ${songs.size} 首本機音檔，佔用 ${String.format(Locale.US, "%.1f", totalMb)} MB（相同連結跨專案會自動複用，無需重複下載）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (songs.isEmpty()) {
                    Text(
                        text = "目前沒有已下載的歌曲檔案。",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(songs, key = { it.localAudioPath }) { song ->
                            val sizeMb = song.fileSizeBytes / (1024.0 * 1024.0)
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(song.title, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                                        val usageText = if (song.usageCount > 1) " · ${song.usageCount} 個專案共用" else ""
                                        Text(
                                            text = "${song.platform} · ${formatMs(song.durationMs)} · ${String.format(Locale.US, "%.1f", sizeMb)} MB$usageText",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    IconButton(onClick = { onDeleteSong(song) }) {
                                        Icon(
                                            Icons.Default.Delete,
                                            contentDescription = "刪除釋出空間",
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (songs.isNotEmpty()) {
                TextButton(onClick = onClearAll) {
                    Text("全部清空", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("關閉") }
        }
    )
}

@Composable
private fun VideoProjectCard(
    project: VideoProjectEntity,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = project.name, style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(4.dp))
                val subtitle = if (!project.videoDisplayName.isNullOrBlank()) {
                    "影片：${project.videoDisplayName} (${formatMs(project.videoDurationMs)})"
                } else {
                    "尚未選擇拍攝影片"
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row {
                IconButton(onClick = onRename) {
                    Icon(
                        Icons.Default.Edit,
                        contentDescription = "重新命名專案",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = "刪除專案",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
