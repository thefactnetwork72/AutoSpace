package com.myspace.app.ui

import android.content.Intent
import android.app.DownloadManager
import android.content.Context
import android.os.Environment
import android.widget.Toast
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.myspace.app.BuildConfig
import com.myspace.app.domain.GenerationStep
import com.myspace.app.domain.AudioLanguage
import com.myspace.app.domain.Scene
import com.myspace.app.domain.StoryType
import com.myspace.app.domain.VideoRatio
import com.myspace.app.domain.VideoFrameRate
import com.myspace.app.domain.VideoQuality
import kotlinx.serialization.decodeFromString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import kotlinx.serialization.json.Json
import java.io.File

private enum class Tab(val label: String) { GENERATE("Generate"), RESULT("Result"), SAVED("Saved") }

private data class AppUpdate(val version: String, val apkUrl: String, val fileName: String)

private val updateHttpClient by lazy { OkHttpClient() }

private suspend fun checkForAppUpdate(): AppUpdate? = withContext(Dispatchers.IO) {
    runCatching {
        val request = Request.Builder()
            .url("https://api.github.com/repos/thefactnetwork72/AutoSpace/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "AutoSpace-Android")
            .build()
        updateHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withContext null
            val body = response.body?.string() ?: return@withContext null
            val release = JSONObject(body)
            val tag = release.optString("tag_name").removePrefix("v").trim()
            val assets = release.optJSONArray("assets") ?: return@withContext null
            val apk = (0 until assets.length())
                .map { assets.getJSONObject(it) }
                .firstOrNull { it.optString("name").endsWith(".apk", ignoreCase = true) }
                ?: return@withContext null
            val apkUrl = apk.optString("browser_download_url").trim()
            val fileName = apk.optString("name").trim().ifBlank { "AutoSpace-$tag.apk" }
            if (tag.isBlank() || apkUrl.isBlank() || !isVersionNewer(tag, BuildConfig.VERSION_NAME)) null
            else AppUpdate(tag, apkUrl, fileName)
        }
    }.getOrNull()
}

private fun downloadAppUpdate(context: Context, update: AppUpdate) {
    runCatching {
        val request = DownloadManager.Request(Uri.parse(update.apkUrl))
            .setTitle("AutoSpace update v${update.version}")
            .setDescription("Downloading the latest AutoSpace APK")
            .setMimeType("application/vnd.android.package-archive")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(false)
            .setDestinationInExternalPublicDir(
                Environment.DIRECTORY_DOWNLOADS,
                update.fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            )
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        manager.enqueue(request)
        Toast.makeText(context, "Update APK download started", Toast.LENGTH_LONG).show()
    }.onFailure {
        Toast.makeText(context, "Could not start update download", Toast.LENGTH_LONG).show()
    }
}

private fun isVersionNewer(remote: String, current: String): Boolean {
    fun parts(value: String) = value.removePrefix("v").substringBefore("-")
        .split(".").map { it.toIntOrNull() ?: 0 }
    val a = parts(remote)
    val b = parts(current)
    for (i in 0 until maxOf(a.size, b.size)) {
        val left = a.getOrElse(i) { 0 }
        val right = b.getOrElse(i) { 0 }
        if (left != right) return left > right
    }
    return false
}
private enum class Page { MAIN, SETTINGS, ABOUT }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MySpaceRoot(viewModel: MainViewModel, onExit: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var tab by remember { mutableStateOf(Tab.GENERATE) }
    var page by remember { mutableStateOf(Page.MAIN) }
    var menuOpen by remember { mutableStateOf(false) }
    var updateInfo by remember { mutableStateOf<AppUpdate?>(null) }
    var checkingUpdate by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()
    var exitDialog by remember { mutableStateOf(false) }
    var showAppDiagnostics by remember { mutableStateOf(false) }
    var selectedSavedVideo by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        checkingUpdate = true
        updateInfo = checkForAppUpdate()
        checkingUpdate = false
    }

    LaunchedEffect(state.project, state.step) {
        if (state.project != null && state.step in listOf(GenerationStep.COMPLETE, GenerationStep.RENDERING)) {
            tab = Tab.RESULT
        }
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("AutoSpace", style = MaterialTheme.typography.titleLarge) },
                actions = {
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Box {
                                Icon(Icons.Default.MoreVert, "Menu")
                                if (updateInfo != null) {
                                    Box(
                                        Modifier.align(Alignment.TopEnd)
                                            .offset(x = 2.dp, y = (-1).dp)
                                            .size(9.dp)
                                            .background(Color.Red, CircleShape)
                                    )
                                }
                            }
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(if (updateInfo != null) "Update" else if (checkingUpdate) "Checking for updates…" else "Check for updates") },
                                leadingIcon = { Icon(Icons.Default.SystemUpdate, null, tint = if (updateInfo != null) Color.Red else MaterialTheme.colorScheme.onSurface) },
                                trailingIcon = { if (updateInfo != null) Box(Modifier.size(8.dp).background(Color.Red, CircleShape)) },
                                onClick = {
                                    menuOpen = false
                                    val available = updateInfo
                                    if (available != null) {
                                        downloadAppUpdate(context, available)
                                    } else if (!checkingUpdate) {
                                        coroutineScope.launch {
                                            checkingUpdate = true
                                            updateInfo = checkForAppUpdate()
                                            checkingUpdate = false
                                        }
                                    }
                                },
                                enabled = !checkingUpdate || updateInfo != null
                            )
                            DropdownMenuItem(text = { Text("Errors / Render logs") }, leadingIcon = { Icon(Icons.Default.BugReport, null) }, onClick = { showAppDiagnostics = true; menuOpen = false })
                            DropdownMenuItem(text = { Text("Settings") }, leadingIcon = { Icon(Icons.Default.Settings, null) }, onClick = { page = Page.SETTINGS; menuOpen = false })
                            DropdownMenuItem(text = { Text("About") }, leadingIcon = { Icon(Icons.Default.Info, null) }, onClick = { page = Page.ABOUT; menuOpen = false })
                            DropdownMenuItem(text = { Text("Exit") }, leadingIcon = { Icon(Icons.Default.ExitToApp, null) }, onClick = { exitDialog = true; menuOpen = false })
                        }
                    }
                }
            )
        },
        bottomBar = {
            if (page == Page.MAIN) NavigationBar {
                Tab.entries.forEach { item ->
                    NavigationBarItem(
                        selected = tab == item,
                        onClick = { tab = item },
                        icon = {
                            Icon(when(item) {
                                Tab.GENERATE -> Icons.Default.AutoAwesome
                                Tab.RESULT -> Icons.Default.Movie
                                Tab.SAVED -> Icons.Default.VideoLibrary
                            }, contentDescription = item.label)
                        },
                        label = { Text(item.label) }
                    )
                }
            }
        }
    ) { padding ->
        AnimatedContent(targetState = page, modifier = Modifier.padding(padding), label = "page") { currentPage ->
            when (currentPage) {
                Page.SETTINGS -> SettingsScreen(state, viewModel, onBack = { page = Page.MAIN })
                Page.ABOUT -> AboutScreen(onBack = { page = Page.MAIN })
                Page.MAIN -> when (tab) {
                    Tab.GENERATE -> GenerateScreen(state, viewModel, onOpenSettings = { page = Page.SETTINGS }, onResult = { tab = Tab.RESULT })
                    Tab.RESULT -> ResultScreen(state, viewModel, onShare = { path ->
                        runCatching {
                            val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.provider", File(path))
                            context.startActivity(Intent(Intent.ACTION_SEND).apply {
                                type = "video/mp4"; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            })
                        }.onFailure { viewModel.clearError() }
                    })
                    Tab.SAVED -> SavedScreen(state, viewModel, onPlay = { path -> selectedSavedVideo = path }, onShare = { path ->
                        runCatching {
                            val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.provider", File(path))
                            context.startActivity(Intent(Intent.ACTION_SEND).apply {
                                type = "video/mp4"; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            })
                        }
                    })
                }
            }
        }
    }

    selectedSavedVideo?.let { videoPath ->
        AlertDialog(
            onDismissRequest = { selectedSavedVideo = null },
            title = { Text("Saved video") },
            text = { VideoPreview(videoPath) },
            confirmButton = { TextButton(onClick = { selectedSavedVideo = null }) { Text("Close") } }
        )
    }
    if (exitDialog) {
        AlertDialog(
            onDismissRequest = { exitDialog = false },
            title = { Text("Exit AutoSpace?") },
            text = { Text("Are you sure you want to close the app?") },
            confirmButton = { TextButton(onClick = { exitDialog = false; onExit() }) { Text("Exit") } },
            dismissButton = { TextButton(onClick = { exitDialog = false }) { Text("Cancel") } }
        )
    }
    if (showAppDiagnostics) {
        AlertDialog(
            onDismissRequest = { showAppDiagnostics = false },
            title = { Text("Errors & render diagnostics") },
            text = {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (state.diagnostics.isEmpty()) Text("No diagnostics have been recorded yet.")
                    else state.diagnostics.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                    state.error?.let {
                        HorizontalDivider()
                        Text("Current error", style = MaterialTheme.typography.titleSmall)
                        Text(it, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    val report = (state.diagnostics + listOfNotNull(state.error?.let { "CURRENT ERROR: " + it })).joinToString("\n")
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("AutoSpace diagnostics", report))
                    Toast.makeText(context, "Diagnostics copied", Toast.LENGTH_SHORT).show()
                }) { Text("Copy report") }
            },
            dismissButton = { TextButton(onClick = { showAppDiagnostics = false }) { Text("Close") } }
        )
    }
    state.error?.let { message ->
        AlertDialog(
            onDismissRequest = { viewModel.clearError() },
            title = { Text("Something went wrong") },
            text = {
                Column(
                    Modifier.fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(message, style = MaterialTheme.typography.bodyMedium)
                }
            },
            confirmButton = { TextButton(onClick = { viewModel.clearError() }) { Text("OK") } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GenerateScreen(
    state: MainUiState,
    viewModel: MainViewModel,
    onOpenSettings: () -> Unit,
    onResult: () -> Unit
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Create your story video", style = MaterialTheme.typography.headlineSmall)
        Text("Choose a mood. Gemini will turn your idea into a short cinematic video.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        var expanded by remember { mutableStateOf(false) }
        ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = !expanded }) {
            OutlinedTextField(
                value = state.storyType.name.lowercase().replaceFirstChar { it.uppercase() },
                onValueChange = {},
                readOnly = true,
                label = { Text("Story type") },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                modifier = Modifier.menuAnchor().fillMaxWidth()
            )
            ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                StoryType.entries.forEach { type ->
                    DropdownMenuItem(text = { Text(type.name.lowercase().replaceFirstChar { it.uppercase() }) }, onClick = { viewModel.setType(type); expanded = false })
                }
            }
        }
        OutlinedTextField(
            value = state.topic,
            onValueChange = viewModel::setTopic,
            label = { Text("Topic or idea (optional)") },
            placeholder = { Text("e.g. Never give up on your dreams") },
            modifier = Modifier.fillMaxWidth(),
            minLines = 2
        )

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            var frameRateExpanded by remember { mutableStateOf(false) }
            var qualityExpanded by remember { mutableStateOf(false) }
            ExposedDropdownMenuBox(
                expanded = frameRateExpanded,
                onExpandedChange = { frameRateExpanded = !frameRateExpanded },
                modifier = Modifier.weight(1f)
            ) {
                OutlinedTextField(
                    value = state.frameRate.label,
                    onValueChange = {},
                    readOnly = true,
                    singleLine = true,
                    label = { Text("Frame rate") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(frameRateExpanded) },
                    modifier = Modifier.menuAnchor().fillMaxWidth()
                )
                ExposedDropdownMenu(expanded = frameRateExpanded, onDismissRequest = { frameRateExpanded = false }) {
                    VideoFrameRate.entries.forEach { rate ->
                        DropdownMenuItem(text = { Text(rate.label) }, onClick = {
                            viewModel.setFrameRate(rate)
                            frameRateExpanded = false
                        })
                    }
                }
            }
            ExposedDropdownMenuBox(
                expanded = qualityExpanded,
                onExpandedChange = { qualityExpanded = !qualityExpanded },
                modifier = Modifier.weight(1f)
            ) {
                OutlinedTextField(
                    value = state.videoQuality.label,
                    onValueChange = {},
                    readOnly = true,
                    singleLine = true,
                    label = { Text("Video quality") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(qualityExpanded) },
                    modifier = Modifier.menuAnchor().fillMaxWidth()
                )
                ExposedDropdownMenu(expanded = qualityExpanded, onDismissRequest = { qualityExpanded = false }) {
                    VideoQuality.entries.forEach { quality ->
                        DropdownMenuItem(text = { Text(quality.label) }, onClick = {
                            viewModel.setVideoQuality(quality)
                            qualityExpanded = false
                        })
                    }
                }
            }
        }
        if (!state.apiKeyConfigured) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Key, null)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Gemini API key required", style = MaterialTheme.typography.titleSmall)
                        Text("Add your key in Settings to start.", style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = onOpenSettings) { Text("Settings") }
                }
            }
        }
        Button(onClick = { viewModel.generate() }, enabled = !state.rendering && state.step != GenerationStep.WRITING && state.step != GenerationStep.SCENES && state.step != GenerationStep.IMAGES, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.AutoAwesome, null)
            Spacer(Modifier.width(8.dp))
            Text("Generate")
        }
        if (state.step != GenerationStep.IDLE) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(state.progressMessage.ifBlank { state.step.label }, style = MaterialTheme.typography.titleMedium)
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    listOf(GenerationStep.WRITING, GenerationStep.SCENES, GenerationStep.IMAGES).forEach { step ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                if (state.step.ordinal >= step.ordinal) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                                null,
                                tint = if (state.step.ordinal >= step.ordinal) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(if (step == GenerationStep.IMAGES) "Generating visuals" else step.label)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ResultScreen(state: MainUiState, viewModel: MainViewModel, onShare: (String) -> Unit) {
    val context = LocalContext.current
    var showDiagnostics by remember { mutableStateOf(false) }
    var showVideoReport by remember { mutableStateOf(false) }
    var reportSceneMenuOpen by remember { mutableStateOf(false) }
    var selectedReportScene by remember { mutableStateOf("All scenes") }
    var reportDetails by remember { mutableStateOf("") }
    val selectedReportIssues = remember { mutableStateListOf<String>() }
    val project = state.project
    if (project == null) {
        if (state.step != GenerationStep.IDLE) {
            Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Creating your story", style = MaterialTheme.typography.headlineSmall)
                Text(state.progressMessage.ifBlank { state.step.label })
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        } else {
            EmptyState("No story generated yet", "Go to Generate and create your first story.")
        }
        return
    }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        if (state.rendering) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Narration → Rendering video", style = MaterialTheme.typography.titleSmall)
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(state.progressMessage, style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { showDiagnostics = true }) {
                        Icon(Icons.Default.BugReport, null)
                        Spacer(Modifier.width(6.dp))
                        Text("Errors / Render logs")
                    }
                }
            }
        }
        androidx.compose.foundation.lazy.LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text(project.title, style = MaterialTheme.typography.headlineSmall)
                Text(project.story, style = MaterialTheme.typography.bodyLarge)
                Text("Backgrounds are illustrated offline on your device.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                Text("Video details", style = MaterialTheme.typography.titleMedium)
                Text("Frame rate: ${state.frameRate.label} · Quality: ${state.videoQuality.label} · Ratio: ${state.ratio.label}")
                val displayedDurationSeconds = remember(project.videoPath, project.scenes) {
                    val videoPath = project.videoPath
                    if (!videoPath.isNullOrBlank()) {
                        runCatching {
                            val retriever = android.media.MediaMetadataRetriever()
                            try {
                                retriever.setDataSource(videoPath)
                                (retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L)
                                    .takeIf { it > 0L }?.let { (it + 500L) / 1000L }
                            } finally {
                                retriever.release()
                            }
                        }.getOrNull()
                    } else null
                }
                val plannedDurationSeconds = project.scenes.sumOf { it.durationSec }
                Text("Duration: ${displayedDurationSeconds?.let { "$it seconds (actual)" } ?: "About $plannedDurationSeconds seconds (estimated)"} · Scenes: ${project.scenes.size}")
                Text("Narration: ${state.audioLanguage.label}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Scenes", style = MaterialTheme.typography.titleLarge)
                Text("Random cinematic transitions: Fade · Zoom · Horizontal/Vertical Slide · Wipe · Circle Reveal · Diagonal Wipe · Flash", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(project.scenes.size) { index ->
                val scene = project.scenes[index]
                Card {
                    Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier.size(width = 104.dp, height = 140.dp)
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Movie, contentDescription = "Animated scene", modifier = Modifier.size(42.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Scene ${scene.id} · ${scene.durationSec}s", style = MaterialTheme.typography.titleSmall)
                            Text("2D animation · generated from narration", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                            Text(scene.narration, style = MaterialTheme.typography.bodyMedium)
                            Text(scene.visualPrompt, style = MaterialTheme.typography.bodySmall, maxLines = 3)
                        }
                    }
                }
            }
            item {
                project.videoPath?.let { VideoPreview(it) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            TextButton(onClick = { showDiagnostics = true }) {
                Icon(Icons.Default.BugReport, null)
                Text(" Errors")
            }
            TextButton(onClick = viewModel::generate, enabled = !state.rendering) { Text("Regenerate") }
            Button(onClick = viewModel::renderVideo, enabled = !state.rendering && project.videoPath == null, modifier = Modifier.weight(1f)) {
                Text(if (state.rendering) "Rendering…" else "Render video")
            }
        }
        project.videoPath?.let { path ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onShare(path) }, modifier = Modifier.weight(1f)) { Icon(Icons.Default.Share, null); Text(" Share") }
                val isSaved = state.saved.any { it.videoPath == path }
                Button(onClick = viewModel::saveVideo, enabled = !isSaved && !state.saving, modifier = Modifier.weight(1f)) {
                    Text(if (isSaved) "Saved" else if (state.saving) "Saving…" else "Save")
                }
            }
        }
        project.videoPath?.let {
            OutlinedButton(
                onClick = {
                    selectedReportIssues.clear()
                    selectedReportScene = "All scenes"
                    reportDetails = ""
                    showVideoReport = true
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Flag, null)
                Spacer(Modifier.width(8.dp))
                Text("Report video issues")
            }
        }
    }
    if (showVideoReport && project.videoPath != null) {
        val reportIssueOptions = listOf(
            "Missing character, object or action",
            "Incorrect character, object or action",
            "Unnecessary object or visual element",
            "Wrong movement, joints or interaction",
            "Scene composition or continuity problem",
            "Other video/rendering issue"
        )
        val selectedScene = project.scenes.firstOrNull { "Scene ${it.id}" == selectedReportScene }
        val reportText = buildString {
            appendLine("AUTOSPACE VIDEO QUALITY REPORT")
            appendLine("Video: ${project.title}")
            appendLine("Video file: ${project.videoPath}")
            appendLine("Selected scene: ${selectedReportScene}")
            appendLine("Issue categories:")
            selectedReportIssues.forEach { appendLine("- $it") }
            if (selectedScene != null) {
                appendLine()
                appendLine("Scene narration: ${selectedScene.narration}")
                appendLine("Scene visual instruction: ${selectedScene.visualPrompt}")
            }
            appendLine()
            appendLine("User observations:")
            appendLine(reportDetails.trim().ifBlank { "No additional description provided." })
        }
        AlertDialog(
            onDismissRequest = { showVideoReport = false },
            title = { Text("Report video issues") },
            text = {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Select everything that is missing, incorrect or rendered without being needed.")
                    reportIssueOptions.forEach { issue ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = issue in selectedReportIssues,
                                onCheckedChange = { checked ->
                                    if (checked && issue !in selectedReportIssues) selectedReportIssues.add(issue)
                                    else selectedReportIssues.remove(issue)
                                }
                            )
                            Text(issue, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    ExposedDropdownMenuBox(
                        expanded = reportSceneMenuOpen,
                        onExpandedChange = { reportSceneMenuOpen = !reportSceneMenuOpen }
                    ) {
                        OutlinedTextField(
                            value = selectedReportScene,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Affected scene") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(reportSceneMenuOpen) },
                            modifier = Modifier.menuAnchor().fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = reportSceneMenuOpen,
                            onDismissRequest = { reportSceneMenuOpen = false }
                        ) {
                            (listOf("All scenes") + project.scenes.map { "Scene ${it.id}" }).forEach { sceneLabel ->
                                DropdownMenuItem(
                                    text = { Text(sceneLabel) },
                                    onClick = {
                                        selectedReportScene = sceneLabel
                                        reportSceneMenuOpen = false
                                    }
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = reportDetails,
                        onValueChange = { reportDetails = it },
                        label = { Text("What is wrong or missing?") },
                        placeholder = { Text("Example: Scene 3 narration says the boy picks up a box, but no box or pickup action appears. A tree is shown even though it is not part of the scene.") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3,
                        maxLines = 6
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = selectedReportIssues.isNotEmpty() || reportDetails.isNotBlank(),
                    onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("AutoSpace video quality report", reportText))
                        Toast.makeText(context, "Video report copied", Toast.LENGTH_SHORT).show()
                        showVideoReport = false
                    }
                ) { Text("Copy report") }
            },
            dismissButton = {
                Row {
                    TextButton(
                        enabled = selectedReportIssues.isNotEmpty() || reportDetails.isNotBlank(),
                        onClick = {
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "AutoSpace video quality report - ${project.title}")
                                putExtra(Intent.EXTRA_TEXT, reportText)
                            }
                            context.startActivity(Intent.createChooser(sendIntent, "Share video report"))
                            showVideoReport = false
                        }
                    ) { Text("Share") }
                    TextButton(onClick = { showVideoReport = false }) { Text("Close") }
                }
            }
        )
    }
    if (showDiagnostics) {
        AlertDialog(
            onDismissRequest = { showDiagnostics = false },
            title = { Text("Errors & render diagnostics") },
            text = {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (state.diagnostics.isEmpty()) {
                        Text("No diagnostic entries yet. Start rendering to collect progress and error details.")
                    } else {
                        state.diagnostics.forEach { entry ->
                            Text(entry, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    state.error?.let {
                        HorizontalDivider()
                        Text("Current error", style = MaterialTheme.typography.titleSmall)
                        Text(it, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    val report = (state.diagnostics + listOfNotNull(state.error?.let { "CURRENT ERROR: " + it })).joinToString("\n")
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("AutoSpace diagnostics", report))
                    Toast.makeText(context, "Diagnostics copied", Toast.LENGTH_SHORT).show()
                }) { Text("Copy report") }
            },
            dismissButton = {
                TextButton(onClick = { showDiagnostics = false }) { Text("Close") }
            }
        )
    }

}

@Composable
private fun VideoPreview(path: String) {
    val context = LocalContext.current
    val player = remember(path) { androidx.media3.exoplayer.ExoPlayer.Builder(context).build().apply { setMediaItem(androidx.media3.common.MediaItem.fromUri(path)); prepare() } }
    DisposableEffect(player) { onDispose { player.release() } }
    androidx.compose.ui.viewinterop.AndroidView(
        factory = { ctx -> androidx.media3.ui.PlayerView(ctx).apply { this.player = player; useController = true } },
        modifier = Modifier.fillMaxWidth().height(300.dp)
    )
}

@Composable
private fun SavedScreen(state: MainUiState, viewModel: MainViewModel, onPlay: (String) -> Unit, onShare: (String) -> Unit) {
    if (state.saved.isEmpty()) {
        EmptyState("No saved stories yet", "Your saved stories and rendered videos will appear here.")
    } else {
        androidx.compose.foundation.lazy.LazyColumn(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(state.saved.size) { index ->
                val item = state.saved[index]
                val scenes = runCatching { Json.decodeFromString<List<Scene>>(item.scenesJson) }.getOrDefault(emptyList())
                Card {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier.size(84.dp)
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Movie, contentDescription = "Animated video", modifier = Modifier.size(34.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(item.title, style = MaterialTheme.typography.titleMedium)
                            Text(item.story, maxLines = 2, style = MaterialTheme.typography.bodySmall)
                            item.videoPath?.let { path ->
                                Row {
                                    TextButton(onClick = { onPlay(path) }) { Text("Play") }
                                    TextButton(onClick = { onShare(path) }) { Text("Share") }
                                    TextButton(onClick = { viewModel.deleteStory(item.id) }) { Text("Delete") }
                                }
                            } ?: TextButton(onClick = { viewModel.deleteStory(item.id) }) { Text("Delete") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsScreen(state: MainUiState, viewModel: MainViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    var showKey by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Back") }
            Text("Settings", style = MaterialTheme.typography.headlineSmall)
        }
        Text("Gemini API Key", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            value = state.apiKeyDraft,
            onValueChange = viewModel::setApiKey,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            label = { Text("Enter Gemini API key") },
            visualTransformation = if (showKey) androidx.compose.ui.text.input.VisualTransformation.None else androidx.compose.ui.text.input.PasswordVisualTransformation(),
            isError = state.apiKeyMessage == "Incorrect API key",
            trailingIcon = {
                IconButton(onClick = {
                    val key = state.apiKeyDraft
                    if (key.isNotBlank()) {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Gemini API key", key))
                        showKey = true
                        Toast.makeText(context, "API key copied", Toast.LENGTH_SHORT).show()
                    }
                }) {
                    Icon(if (showKey) Icons.Default.VisibilityOff else Icons.Default.Visibility, "Copy and show API key")
                }
            }
        )
        Text(
            state.apiKeyMessage ?: if (state.apiKeyConfigured) "A valid API key is saved securely on this device." else "Enter your key. It will be checked automatically and saved only after validation.",
            style = MaterialTheme.typography.bodySmall,
            color = when {
                state.apiKeyMessage == "Incorrect API key" -> MaterialTheme.colorScheme.error
                state.apiKeyValidated -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
        )
        if (state.validatingKey) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Text("Checking API key…", style = MaterialTheme.typography.bodySmall)
            }
        }
        HorizontalDivider()
        Text("Narration language", style = MaterialTheme.typography.titleMedium)
        AudioLanguage.entries.forEach { language ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = state.audioLanguage == language, onClick = { viewModel.setAudioLanguage(language) })
                Text(language.label)
            }
        }
        Text("Narration uses your phone’s installed Text-to-Speech voice. If the selected language is unavailable, install its voice data in Android Text-to-Speech settings.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HorizontalDivider()
        Text("Custom Logo", style = MaterialTheme.typography.titleMedium)
        Text("Choose a PNG or JPG logo. It will appear on the left side of every scene in your rendered video.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val logoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) viewModel.saveCustomLogo(uri)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!state.customLogoPath.isNullOrBlank() && File(state.customLogoPath).exists()) {
                coil3.compose.AsyncImage(model = File(state.customLogoPath), contentDescription = "Custom logo preview", modifier = Modifier.size(72.dp))
            } else {
                Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(Modifier.weight(1f)) {
                Text(if (state.customLogoPath.isNullOrBlank()) "No custom logo selected" else "Custom logo saved")
                Text("Transparent PNG recommended", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { logoPicker.launch("image/*") }, modifier = Modifier.weight(1f)) { Text("Choose logo") }
            OutlinedButton(onClick = viewModel::removeCustomLogo, enabled = !state.customLogoPath.isNullOrBlank()) { Text("Remove") }
        }
        HorizontalDivider()
        Text("Video ratio", style = MaterialTheme.typography.titleMedium)
        VideoRatio.entries.forEach { ratio ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = state.ratio == ratio, onClick = { viewModel.setRatio(ratio) })
                Text(ratio.label)
            }
        }
    }
}

@Composable
private fun AboutScreen(onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Back") }
        Text("AutoSpace", style = MaterialTheme.typography.headlineLarge)
        Text("Version 1.0.0")
        Text("Turn your ideas into short cinematic stories. Choose a story type, generate a storyboard with Gemini, create scene images, and render a narrated video.")
    }
}

@Composable
private fun EmptyState(title: String, description: String) {
    Box(Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.VideoLibrary, null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
            Text(title, style = MaterialTheme.typography.titleLarge)
            Text(description, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
