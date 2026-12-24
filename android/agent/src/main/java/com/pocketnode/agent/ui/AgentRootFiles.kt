package com.pocketnode.agent.ui

import android.content.Intent
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.pocketnode.core.network.models.RootEntryDto
import com.pocketnode.core.ui.components.DropdownCardAction
import com.pocketnode.core.ui.components.PocketDropdownCard
import com.pocketnode.core.ui.components.formatBytes
import java.io.File

/**
 * Agent-only full phone-storage browser ("root folder" access).
 * Shows exactly what is present in the server phone's storage. The User app
 * has no access to these endpoints (server enforces owner/admin) and only
 * ever displays NAS-managed data.
 */
@Composable
fun RootFilesScreen(
    state: AgentUiState,
    onBrowse: (String) -> Unit,
    onUp: () -> Unit,
    onMkdir: (String) -> Unit,
    onRename: (RootEntryDto, String) -> Unit,
    onDelete: (RootEntryDto, Boolean) -> Unit,
    onOpenFile: (RootEntryDto) -> Unit,
    onClearDownload: () -> Unit,
) {
    var showMkdir by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<RootEntryDto?>(null) }
    var deleteTarget by remember { mutableStateOf<RootEntryDto?>(null) }

    LaunchedEffect(Unit) { onBrowse(state.rootPath) }

    Column(modifier = Modifier.fillMaxSize().background(AgentCanvasBrush).padding(horizontal = 14.dp, vertical = 12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) { Text("File Explorer", style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold, fontSize = 21.sp), color = AgentColors.Ink); Text(state.rootPath, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = AgentColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconButton(onClick = onUp, enabled = state.rootParentPath != null && !state.rootBusy) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Up one level")
                }
                IconButton(onClick = { onBrowse(state.rootPath) }, enabled = !state.rootBusy) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "Refresh")
                }
                IconButton(onClick = { showMkdir = true }, enabled = !state.rootBusy) {
                    Icon(Icons.Outlined.CreateNewFolder, contentDescription = "New folder")
                }
            }
        }

        if (state.rootParentPath != null) {
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(AgentControlShape)
                    .background(AgentColors.Card)
                    .border(1.dp, AgentColors.Border, AgentControlShape)
                    .clickable { onUp() }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Outlined.FolderOpen, contentDescription = null, tint = AgentColors.Action, modifier = Modifier.size(18.dp))
                Text(".. (Parent Directory)", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = AgentColors.Ink)
            }
        }
        // Breadcrumb path segments
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            val segments = state.rootPath.split("/").filter { it.isNotEmpty() }
            var cumulative = ""
            TextButton(onClick = { onBrowse("/storage") }) { Text("storage", fontSize = 12.sp) }
            segments.forEach { seg ->
                cumulative += "/$seg"
                val target = cumulative
                Text("/", color = AgentColors.TextMuted, fontSize = 12.sp, modifier = Modifier.align(Alignment.CenterVertically))
                TextButton(onClick = { onBrowse(target) }) {
                    Text(seg, fontSize = 12.sp, maxLines = 1)
                }
            }
        }
        Text(
            state.rootPath,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            color = AgentColors.TextMuted,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )

        if (state.rootBusy) {
            Row(
                modifier = Modifier.padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Text("Loading…", style = MaterialTheme.typography.bodySmall)
            }
        }
        state.rootError?.let { err ->
            Text(err, color = AgentColors.Danger, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 8.dp))
        }
        if (!state.allFilesAccess) {
            AgentPanel {
                Text(
                    "Tip: if folders appear empty or unreadable, grant All-files access in the Server tab, then Restart the server.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AgentColors.TextSecondary,
                )
            }
            Spacer(Modifier.height(10.dp))
        }

        if (state.rootEntries.isEmpty() && !state.rootBusy && state.rootError == null) {
            Text("This folder is empty.", style = MaterialTheme.typography.bodySmall, color = AgentColors.TextMuted, modifier = Modifier.padding(top = 10.dp))
        }

        LazyColumn(modifier = Modifier.fillMaxSize().padding(top = 8.dp)) {
            items(state.rootEntries, key = { it.path }) { entry ->
                RootEntryRow(
                    entry = entry,
                    onOpen = {
                        if (entry.isDir) onBrowse(entry.path) else onOpenFile(entry)
                    },
                    onRename = { renameTarget = entry },
                    onDelete = { deleteTarget = entry },
                )
            }
        }
    }

    if (showMkdir) {
        NamePromptDialog(
            title = "New folder in ${state.rootPath.substringAfterLast('/')}",
            initial = "",
            confirmLabel = "Create",
            onDismiss = { showMkdir = false },
            onConfirm = { name -> showMkdir = false; onMkdir(name) },
        )
    }
    renameTarget?.let { entry ->
        NamePromptDialog(
            title = "Rename",
            initial = entry.name,
            confirmLabel = "Rename",
            onDismiss = { renameTarget = null },
            onConfirm = { name -> renameTarget = null; onRename(entry, name) },
        )
    }
    deleteTarget?.let { entry ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            shape = RoundedCornerShape(8.dp),
            containerColor = AgentColors.Card,
            titleContentColor = AgentColors.Ink,
            textContentColor = AgentColors.Ink,
            title = { Text("Delete ${entry.name}?") },
            text = {
                Text(
                    if (entry.isDir) "This folder and everything inside it will be permanently deleted from the phone."
                    else "This file will be permanently deleted from the phone."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    deleteTarget = null
                    onDelete(entry, entry.isDir)
                }) { Text("Delete", color = AgentColors.Danger) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } },
        )
    }

    state.rootDownloadedFile?.let { file ->
        AgentMediaViewerDialog(file = file, onDismiss = onClearDownload)
    }
}

@Composable
private fun RootEntryRow(
    entry: RootEntryDto,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuOpen by remember(entry.path) { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onOpen() }.padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AgentIconTile(
            icon = rootEntryIcon(entry),
            tint = if (entry.isDir) AgentColors.Accent else AgentColors.TextSecondary,
            backgroundColor = if (entry.isDir) AgentColors.AccentSoft else AgentColors.SurfaceMuted,
            size = 36.dp,
            iconSize = 18.dp,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(entry.name, style = MaterialTheme.typography.bodyMedium, fontWeight = if (entry.isDir) FontWeight.Medium else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = if (entry.isDir) (entry.modifiedAt?.take(10) ?: "") else {
                val date = entry.modifiedAt?.take(10) ?: ""
                "${formatBytes(entry.sizeBytes)}" + if (date.isNotBlank()) " · $date" else ""
            }
            if (sub.isNotBlank()) {
                Text(sub, style = MaterialTheme.typography.bodySmall, color = AgentColors.TextMuted)
            }
        }
        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Outlined.MoreVert, contentDescription = "More actions for ${entry.name}")
            }
            PocketDropdownCard(
                expanded = menuOpen,
                onDismiss = { menuOpen = false },
                headerTitle = entry.name,
                headerSubtitle = if (entry.isDir) "Folder" else "File",
                actions = listOf(
                    DropdownCardAction(
                        label = "Rename",
                        icon = Icons.Outlined.Edit,
                        subtitle = "Change item name",
                        iconTint = androidx.compose.ui.graphics.Color(0xFF475569),
                        iconBg = androidx.compose.ui.graphics.Color(0xFFF1F4F9),
                        onClick = onRename,
                    ),
                    DropdownCardAction(
                        label = "Delete",
                        icon = Icons.Outlined.DeleteOutline,
                        subtitle = if (entry.isDir) "Delete folder" else "Remove permanently",
                        isDestructive = true,
                        dividerBefore = true,
                        onClick = onDelete,
                    ),
                ),
            )
        }
    }
    HorizontalDivider(color = AgentColors.Border)
}

private fun rootEntryIcon(entry: RootEntryDto): ImageVector {
    if (entry.isDir) return Icons.Outlined.Folder
    val mime = entry.mimeType.orEmpty()
    val ext = entry.name.substringAfterLast('.', "").lowercase()
    return when {
        mime.startsWith("image/") || ext in setOf("jpg", "jpeg", "png", "gif", "webp", "heic") -> Icons.Outlined.Image
        mime.startsWith("video/") || ext in setOf("mp4", "mkv", "webm", "mov", "3gp") -> Icons.Outlined.Movie
        mime.startsWith("audio/") || ext in setOf("mp3", "wav", "flac", "m4a", "aac", "ogg") -> Icons.Outlined.MusicNote
        mime.startsWith("text/") || ext in setOf("txt", "md", "json", "csv", "log") -> Icons.Outlined.Description
        mime.contains("pdf") || ext in setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx") -> Icons.Outlined.Description
        else -> Icons.Outlined.InsertDriveFile
    }
}

@Composable
private fun NamePromptDialog(
    title: String,
    initial: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember(title, initial) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(8.dp),
        containerColor = AgentColors.Card,
            titleContentColor = AgentColors.Ink,
            textContentColor = AgentColors.Ink,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { if (text.isNotBlank()) onConfirm(text.trim()) }, enabled = text.isNotBlank()) {
                Text(confirmLabel)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun RootPreviewDialog(file: File, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val ext = file.name.substringAfterLast('.', "").lowercase()
    val isImage = ext in setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic")
    val isVideo = ext in setOf("mp4", "mkv", "webm", "mov", "3gp", "m4v", "avi")
    val isAudio = ext in setOf("mp3", "wav", "flac", "m4a", "aac", "ogg")
    val isMedia = isImage || isVideo || isAudio
    val uri = remember(file.absolutePath) {
        runCatching { FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file) }.getOrNull()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(8.dp),
        containerColor = AgentColors.Card,
            titleContentColor = AgentColors.Ink,
            textContentColor = AgentColors.Ink,
        title = { Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    "${formatBytes(file.length())} · ${if (isMedia) "In-app player/viewer" else "Document/other file"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = AgentColors.TextMuted,
                )
                Spacer(Modifier.height(10.dp))
                when {
                    isImage -> {
                        val bitmap = remember(file.absolutePath) {
                            runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
                        }
                        if (bitmap != null) {
                            Image(bitmap = bitmap.asImageBitmap(), contentDescription = file.name, modifier = Modifier.fillMaxWidth().height(320.dp))
                        } else {
                            Text("Preview unavailable for this image.", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    isVideo && uri != null -> {
                        androidx.compose.ui.viewinterop.AndroidView(
                            factory = { ctx ->
                                val frame = android.widget.FrameLayout(ctx)
                                val videoView = android.widget.VideoView(ctx)
                                val controller = android.widget.MediaController(ctx)
                                controller.setAnchorView(frame)
                                videoView.setMediaController(controller)
                                videoView.setVideoURI(uri)
                                videoView.setOnPreparedListener { mp ->
                                    mp.isLooping = false
                                    videoView.start()
                                    controller.show(0)
                                }
                                frame.addView(
                                    videoView,
                                    android.widget.FrameLayout.LayoutParams(
                                        android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                                        android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                                    ).apply { gravity = android.view.Gravity.CENTER },
                                )
                                frame
                            },
                            modifier = Modifier.fillMaxWidth().height(320.dp).background(androidx.compose.ui.graphics.Color.Black),
                        )
                    }
                    isAudio && uri != null -> {
                        androidx.compose.ui.viewinterop.AndroidView(
                            factory = { ctx ->
                                val frame = android.widget.FrameLayout(ctx)
                                val videoView = android.widget.VideoView(ctx)
                                val controller = android.widget.MediaController(ctx)
                                controller.setAnchorView(frame)
                                videoView.setMediaController(controller)
                                videoView.setVideoURI(uri)
                                videoView.setOnPreparedListener { controller.show(0) }
                                frame.addView(
                                    videoView,
                                    android.widget.FrameLayout.LayoutParams(
                                        android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                                        android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                                    ),
                                )
                                frame
                            },
                            modifier = Modifier.fillMaxWidth().height(120.dp),
                        )
                    }
                    else -> Text(
                        "This file type is opened with an external app.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            if (!isMedia) {
                TextButton(
                    onClick = {
                        runCatching {
                            val openUri = uri ?: FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                            val intent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(openUri, context.contentResolver.getType(openUri) ?: "*/*")
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(intent, "Open file"))
                        }
                    }
                ) { Text("Open with external app") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
