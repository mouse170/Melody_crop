package com.musiccrop.medley

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.musiccrop.medley.ui.MainViewModel
import com.musiccrop.medley.ui.screens.ProjectListScreen
import com.musiccrop.medley.ui.screens.ProjectWorkspaceScreen
import com.musiccrop.medley.ui.theme.MedleyCropTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleShareIntent(intent)

        setContent {
            val isDarkTheme by viewModel.isDarkTheme.collectAsState()
            MedleyCropTheme(darkTheme = isDarkTheme) {
                val navController = rememberNavController()
                val snackbarHostState = remember { SnackbarHostState() }
                val banner by viewModel.banner.collectAsState()
                val pendingSharedUrl by viewModel.pendingSharedUrl.collectAsState()
                val pendingSharedVideoUri by viewModel.pendingSharedVideoUri.collectAsState()
                val projects by viewModel.projects.collectAsState()

                LaunchedEffect(banner.message) {
                    val msg = banner.message
                    if (!msg.isNullOrBlank()) {
                        snackbarHostState.showSnackbar(msg)
                        viewModel.clearBanner()
                    }
                }

                Scaffold(
                    snackbarHost = { SnackbarHost(snackbarHostState) }
                ) { innerPadding ->
                    NavHost(
                        navController = navController,
                        startDestination = "projects",
                        modifier = Modifier.padding(innerPadding)
                    ) {
                        composable("projects") {
                            ProjectListScreen(
                                viewModel = viewModel,
                                onOpenProject = { projectId ->
                                    navController.navigate("workspace/$projectId")
                                }
                            )
                        }
                        composable(
                            route = "workspace/{projectId}",
                            arguments = listOf(navArgument("projectId") { type = NavType.LongType })
                        ) { backStackEntry ->
                            val projectId = backStackEntry.arguments?.getLong("projectId") ?: return@composable
                            ProjectWorkspaceScreen(
                                projectId = projectId,
                                viewModel = viewModel,
                                onBack = { navController.popBackStack() }
                            )
                        }
                    }
                }

                // Dialog triggered when a YouTube or Instagram link is shared into MedleyCrop
                if (!pendingSharedUrl.isNullOrBlank()) {
                    val sharedText = pendingSharedUrl.orEmpty()
                    var newProjectName by remember(sharedText) { mutableStateOf("") }
                    AlertDialog(
                        onDismissRequest = { viewModel.dismissPendingSharedUrl() },
                        title = { Text("收到已知歌曲連結") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = sharedText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2
                                )
                                if (projects.isNotEmpty()) {
                                    Text("加入現有專案：", style = MaterialTheme.typography.labelMedium)
                                    projects.take(4).forEach { project ->
                                        OutlinedButton(
                                            onClick = {
                                                viewModel.dismissPendingSharedUrl()
                                                viewModel.addReferenceUrlAndDownload(project.id, sharedText)
                                                navController.navigate("workspace/${project.id}") {
                                                    launchSingleTop = true
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(project.name)
                                        }
                                    }
                                }
                                OutlinedTextField(
                                    value = newProjectName,
                                    onValueChange = { newProjectName = it },
                                    label = { Text("或輸入新專案名稱") },
                                    placeholder = { Text("新影片換音專案") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    val finalName = newProjectName.trim().ifBlank { "新影片換音專案" }
                                    viewModel.dismissPendingSharedUrl()
                                    viewModel.createProject(finalName) { newId ->
                                        viewModel.addReferenceUrlAndDownload(newId, sharedText)
                                        navController.navigate("workspace/$newId")
                                    }
                                }
                            ) {
                                Text("建立新專案並加入")
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { viewModel.dismissPendingSharedUrl() }) {
                                Text("取消")
                            }
                        }
                    )
                }

                // Dialog triggered when a recorded video is shared from Gallery / Files into MedleyCrop
                if (pendingSharedVideoUri != null) {
                    val sharedUri = pendingSharedVideoUri!!
                    var newProjectName by remember(sharedUri) { mutableStateOf("") }
                    AlertDialog(
                        onDismissRequest = { viewModel.dismissPendingSharedVideo() },
                        title = { Text("收到分享影片") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (projects.isNotEmpty()) {
                                    Text("匯入現有專案：", style = MaterialTheme.typography.labelMedium)
                                    projects.take(4).forEach { project ->
                                        OutlinedButton(
                                            onClick = {
                                                viewModel.dismissPendingSharedVideo()
                                                viewModel.importLocalVideo(project.id, sharedUri)
                                                navController.navigate("workspace/${project.id}") {
                                                    launchSingleTop = true
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(project.name)
                                        }
                                    }
                                }
                                OutlinedTextField(
                                    value = newProjectName,
                                    onValueChange = { newProjectName = it },
                                    label = { Text("或輸入新專案名稱") },
                                    placeholder = { Text("新影片換音專案") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    val finalName = newProjectName.trim().ifBlank { "新影片換音專案" }
                                    viewModel.dismissPendingSharedVideo()
                                    viewModel.createProject(finalName) { newId ->
                                        viewModel.importLocalVideo(newId, sharedUri)
                                        navController.navigate("workspace/$newId")
                                    }
                                }
                            ) {
                                Text("建立新專案並匯入")
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { viewModel.dismissPendingSharedVideo() }) {
                                Text("取消")
                            }
                        }
                    )
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        viewModel.pauseAllPlayback()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShareIntent(intent)
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val mime = intent.type.orEmpty()
        when {
            mime.startsWith("text/") -> {
                val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
                viewModel.onIncomingSharedText(sharedText)
            }
            mime.startsWith("video/") -> {
                val videoUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                viewModel.onIncomingSharedVideo(videoUri)
            }
        }
    }
}
