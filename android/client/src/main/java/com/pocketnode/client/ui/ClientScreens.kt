package com.pocketnode.client.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pocketnode.client.transfers.TransferSpeedTracker
import com.pocketnode.core.network.cache.LocalTransferEntity
import com.pocketnode.core.network.models.FileDto
import com.pocketnode.core.network.models.FolderDto
import com.pocketnode.core.ui.components.*
import com.pocketnode.core.ui.theme.PocketColors

@Composable
fun HomeScreen(
    state: ClientUiState,
    transfers: List<LocalTransferEntity>,
    onOpenFiles: () -> Unit,
    onOpenFolder: (String) -> Unit,
    onOpenFile: (FileDto) -> Unit,
    onOpenTransfers: () -> Unit,
    onRefresh: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        SectionHeader("Overview") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusBadge(
                    label = if (state.serverOnline) "Connected" else "Offline",
                    tone = if (state.serverOnline) BadgeTone.SUCCESS else BadgeTone.DANGER,
                )
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "Refresh")
                }
            }
        }

        state.user?.let { u ->
            FlatPanel {
                Text("Storage Quota", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                StorageBar(u.displayName.ifBlank { u.username }, u.usedBytes, u.quotaBytes)
            }
        }

        val activeTransfers = transfers.filter { it.status in listOf("queued", "in_progress", "paused", "failed") }
        FlatPanel {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Transfer Activity (${activeTransfers.size})", style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = onOpenTransfers) { Text("View Queue") }
            }
            if (activeTransfers.isEmpty()) {
                Text("No active or failed transfers.", style = MaterialTheme.typography.bodySmall, color = PocketColors.TextMuted)
            } else {
                activeTransfers.take(3).forEach { t ->
                    Spacer(Modifier.height(6.dp))
                    MetricRow(t.filename, "${t.status} • ${formatBytes(t.transferredBytes)} / ${formatBytes(t.totalBytes)}")
                }
            }
        }

        if (state.folders.isNotEmpty()) {
            FlatPanel {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Quick Folders", style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = onOpenFiles) { Text("Browse All") }
                }
                state.folders.take(4).forEachIndexed { idx, folder ->
                    if (idx > 0) HairlineDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenFolder(folder.id) }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.Folder, contentDescription = null, tint = PocketColors.PrimaryBlue)
                        Spacer(Modifier.width(10.dp))
                        Text(folder.name, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        FlatPanel {
            Text("Recent Files", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            if (state.recentFiles.isEmpty()) {
                Text("No recent files yet.", style = MaterialTheme.typography.bodySmall, color = PocketColors.TextMuted)
            } else {
                state.recentFiles.take(6).forEachIndexed { idx, file ->
                    if (idx > 0) HairlineDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenFile(file) }
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                            Text(formatBytes(file.sizeBytes), style = MaterialTheme.typography.bodySmall, color = PocketColors.TextMuted)
                        }
                        Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = PocketColors.TextMuted)
                    }
                }
            }
        }
    }
}

@Composable
fun FilesScreen(
    state: ClientUiState,
    onOpenFolder: (String?) -> Unit,
    onSearch: (String) -> Unit,
    onToggleSort: (String) -> Unit,
    onToggleGrid: () -> Unit,
    onLoadStarred: () -> Unit,
    onLoadTrash: () -> Unit,
    onCreateFolder: (String) -> Unit,
    onUploadFiles: () -> Unit,
    onUploadFolder: () -> Unit,
    onOpenFile: (FileDto) -> Unit,
    onDownloadFile: (FileDto) -> Unit,
    onToggleStar: (FileDto) -> Unit,
    onRenameFile: (FileDto, String) -> Unit,
    onCopyFile: (FileDto) -> Unit,
    onDeleteFile: (FileDto, Boolean) -> Unit,
    onRestoreFile: (FileDto) -> Unit,
    onDeleteFolder: (FolderDto) -> Unit,
    onToggleSelect: (String) -> Unit,
    onDeleteSelected: () -> Unit,
    onClearSelection: () -> Unit,
    onShareItem: (String, String, String, String) -> Unit,
) {
    var showCreateFolder by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<FileDto?>(null) }
    var shareTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var showUploadMenu by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        // Search + View Controls
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(PocketColors.SurfaceWhite)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = onSearch,
                placeholder = { Text("Search files and folders") },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = !state.starredOnly && !state.trashMode,
                    onClick = { onOpenFolder(null) },
                    label = { Text("All") },
                )
                FilterChip(
                    selected = state.starredOnly,
                    onClick = onLoadStarred,
                    label = { Text("Starred") },
                )
                FilterChip(
                    selected = state.trashMode,
                    onClick = onLoadTrash,
                    label = { Text("Trash") },
                )
                FilterChip(
                    selected = state.sortBy == "name",
                    onClick = { onToggleSort("name") },
                    label = { Text("Name") },
                )
                FilterChip(
                    selected = state.sortBy == "updated_at",
                    onClick = { onToggleSort("updated_at") },
                    label = { Text("Date") },
                )
                FilterChip(
                    selected = state.sortBy == "size",
                    onClick = { onToggleSort("size") },
                    label = { Text("Size") },
                )
                IconButton(onClick = onToggleGrid) {
                    Icon(
                        if (state.isGridView) Icons.Outlined.ViewList else Icons.Outlined.GridView,
                        contentDescription = "Toggle View",
                    )
                }
            }

            if (!state.starredOnly && !state.trashMode) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    state.breadcrumbs.forEachIndexed { index, crumb ->
                        if (index > 0) Text(" / ", color = PocketColors.TextMuted)
                        Text(
                            text = crumb.name,
                            color = if (index == state.breadcrumbs.lastIndex) PocketColors.InkBlack else PocketColors.PrimaryBlue,
                            fontWeight = if (index == state.breadcrumbs.lastIndex) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier
                                .clickable { onOpenFolder(crumb.id) }
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                        )
                    }
                }
            }
        }
        HairlineDivider()

        // Multi-select or Primary Action Bar
        if (state.selectedFileIds.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(PocketColors.PrimaryBlueSoft)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("${state.selectedFileIds.size} selected", fontWeight = FontWeight.SemiBold, color = PocketColors.PrimaryBlue)
                Row {
                    TextButton(onClick = onDeleteSelected) { Text("Trash", color = PocketColors.StatusDanger) }
                    TextButton(onClick = onClearSelection) { Text("Done") }
                }
            }
        } else if (!state.trashMode && !state.starredOnly) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(onClick = { showCreateFolder = true }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Outlined.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("New Folder")
                }
                Box(modifier = Modifier.weight(1f)) {
                    Button(onClick = { showUploadMenu = true }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Outlined.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Upload")
                    }
                    DropdownMenu(expanded = showUploadMenu, onDismissRequest = { showUploadMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("Upload Files") },
                            onClick = { showUploadMenu = false; onUploadFiles() },
                        )
                        DropdownMenuItem(
                            text = { Text("Upload Folder") },
                            onClick = { showUploadMenu = false; onUploadFolder() },
                        )
                    }
                }
            }
        }

        if (state.folders.isEmpty() && state.files.isEmpty()) {
            EmptyStateView(
                icon = Icons.Outlined.FolderOpen,
                title = if (state.trashMode) "Trash is empty" else "No files here",
                subtitle = if (state.trashMode) "Deleted files appear here for recovery." else "Upload files or create a folder to get started.",
            )
        } else if (state.isGridView) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(state.folders, key = { "fd_${it.id}" }) { folder ->
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(PocketColors.SurfaceWhite)
                            .border(1.dp, PocketColors.BorderGrey, RoundedCornerShape(8.dp))
                            .clickable { onOpenFolder(folder.id) }
                            .padding(12.dp),
                    ) {
                        Icon(Icons.Outlined.Folder, contentDescription = null, tint = PocketColors.PrimaryBlue)
                        Spacer(Modifier.height(6.dp))
                        Text(folder.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                    }
                }
                items(state.files, key = { "fl_${it.id}" }) { file ->
                    val selected = file.id in state.selectedFileIds
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) PocketColors.PrimaryBlueSoft else PocketColors.SurfaceWhite)
                            .border(1.dp, PocketColors.BorderGrey, RoundedCornerShape(8.dp))
                            .clickable { onOpenFile(file) }
                            .padding(12.dp),
                    ) {
                        Icon(Icons.Outlined.InsertDriveFile, contentDescription = null, tint = PocketColors.TextSecondary)
                        Spacer(Modifier.height(6.dp))
                        Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                        Text(formatBytes(file.sizeBytes), style = MaterialTheme.typography.bodySmall, color = PocketColors.TextMuted)
                    }
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(state.folders, key = { "fd_${it.id}" }) { folder ->
                    var menuOpen by remember { mutableStateOf(false) }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(PocketColors.SurfaceWhite)
                            .border(1.dp, PocketColors.BorderGrey, RoundedCornerShape(8.dp))
                            .clickable { onOpenFolder(folder.id) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.Folder, contentDescription = null, tint = PocketColors.PrimaryBlue)
                        Spacer(Modifier.width(10.dp))
                        Text(folder.name, modifier = Modifier.weight(1f), fontWeight = FontWeight.Medium)
                        Box {
                            IconButton(onClick = { menuOpen = true }) { Icon(Icons.Outlined.MoreVert, contentDescription = "Actions") }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text("Share") },
                                    onClick = { menuOpen = false; shareTarget = "folder" to folder.id },
                                )
                                DropdownMenuItem(
                                    text = { Text("Move to Trash", color = PocketColors.StatusDanger) },
                                    onClick = { menuOpen = false; onDeleteFolder(folder) },
                                )
                            }
                        }
                    }
                }

                items(state.files, key = { "fl_${it.id}" }) { file ->
                    var menuOpen by remember { mutableStateOf(false) }
                    val selected = file.id in state.selectedFileIds
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) PocketColors.PrimaryBlueSoft else PocketColors.SurfaceWhite)
                            .border(1.dp, PocketColors.BorderGrey, RoundedCornerShape(8.dp))
                            .clickable {
                                if (state.selectedFileIds.isNotEmpty()) onToggleSelect(file.id) else onOpenFile(file)
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = selected, onCheckedChange = { onToggleSelect(file.id) })
                        Column(Modifier.weight(1f)) {
                            Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                            Text(
                                "${formatBytes(file.sizeBytes)} • ${file.mimeType.substringAfterLast('/')}",
                                style = MaterialTheme.typography.bodySmall,
                                color = PocketColors.TextMuted,
                            )
                        }
                        if (!state.trashMode) {
                            IconButton(onClick = { onToggleStar(file) }) {
                                Icon(
                                    if (file.isStarred) Icons.Outlined.Star else Icons.Outlined.StarBorder,
                                    contentDescription = "Star",
                                    tint = if (file.isStarred) PocketColors.PrimaryBlue else PocketColors.TextMuted,
                                )
                            }
                        }
                        Box {
                            IconButton(onClick = { menuOpen = true }) { Icon(Icons.Outlined.MoreVert, contentDescription = "More") }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                if (state.trashMode) {
                                    DropdownMenuItem(text = { Text("Restore") }, onClick = { menuOpen = false; onRestoreFile(file) })
                                    DropdownMenuItem(
                                        text = { Text("Delete Forever", color = PocketColors.StatusDanger) },
                                        onClick = { menuOpen = false; onDeleteFile(file, true) },
                                    )
                                } else {
                                    DropdownMenuItem(text = { Text("Download") }, onClick = { menuOpen = false; onDownloadFile(file) })
                                    DropdownMenuItem(text = { Text("Rename") }, onClick = { menuOpen = false; renameTarget = file })
                                    DropdownMenuItem(text = { Text("Duplicate") }, onClick = { menuOpen = false; onCopyFile(file) })
                                    DropdownMenuItem(text = { Text("Share") }, onClick = { menuOpen = false; shareTarget = "file" to file.id })
                                    DropdownMenuItem(
                                        text = { Text("Move to Trash", color = PocketColors.StatusDanger) },
                                        onClick = { menuOpen = false; onDeleteFile(file, false) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateFolder) {
        var folderName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateFolder = false },
            containerColor = PocketColors.SurfaceWhite,
            title = { Text("New Folder") },
            text = {
                OutlinedTextField(
                    value = folderName,
                    onValueChange = { folderName = it },
                    label = { Text("Folder name") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = { onCreateFolder(folderName); showCreateFolder = false },
                    enabled = folderName.isNotBlank(),
                ) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showCreateFolder = false }) { Text("Cancel") } },
        )
    }

    renameTarget?.let { target ->
        var newName by remember(target.id) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = PocketColors.SurfaceWhite,
            title = { Text("Rename File") },
            text = {
                OutlinedTextField(value = newName, onValueChange = { newName = it }, singleLine = true)
            },
            confirmButton = {
                TextButton(onClick = { onRenameFile(target, newName); renameTarget = null }, enabled = newName.isNotBlank()) {
                    Text("Rename")
                }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancel") } },
        )
    }

    shareTarget?.let { (itemType, itemId) ->
        var targetUserId by remember { mutableStateOf("") }
        var permission by remember { mutableStateOf("read") }
        AlertDialog(
            onDismissRequest = { shareTarget = null },
            containerColor = PocketColors.SurfaceWhite,
            title = { Text("Share $itemType") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = targetUserId,
                        onValueChange = { targetUserId = it },
                        label = { Text("Recipient User ID") },
                        singleLine = true,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = permission == "read", onClick = { permission = "read" }, label = { Text("Read") })
                        FilterChip(selected = permission == "write", onClick = { permission = "write" }, label = { Text("Write") })
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { onShareItem(itemType, itemId, targetUserId.trim(), permission); shareTarget = null },
                    enabled = targetUserId.isNotBlank(),
                ) { Text("Share") }
            },
            dismissButton = { TextButton(onClick = { shareTarget = null }) { Text("Cancel") } },
        )
    }
}

@Composable
fun SharedScreen(
    state: ClientUiState,
    onOpenSharedFolder: (String) -> Unit,
    onOpenSharedFile: (String) -> Unit,
    onRevokeShare: (String) -> Unit,
) {
    var tabIndex by remember { mutableStateOf(0) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SectionHeader("Shared Access")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = tabIndex == 0, onClick = { tabIndex = 0 }, label = { Text("Shared With Me (${state.sharedWithMe.size})") })
            FilterChip(selected = tabIndex == 1, onClick = { tabIndex = 1 }, label = { Text("Shared By Me (${state.sharedByMe.size})") })
        }

        val items = if (tabIndex == 0) state.sharedWithMe else state.sharedByMe
        if (items.isEmpty()) {
            EmptyStateView(
                icon = Icons.Outlined.FolderShared,
                title = "No shared items",
                subtitle = "Files and folders shared across your PocketNode users appear here.",
            )
        } else {
            items.forEach { share ->
                FlatPanel {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (share.itemType == "folder") onOpenSharedFolder(share.itemId)
                                else onOpenSharedFile(share.itemId)
                            },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(share.itemName, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${share.itemType.uppercase()} • ${share.permission.uppercase()} • ${if (tabIndex == 0) "From ${share.ownerUsername}" else "To ${share.sharedWithUsername}"}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        TextButton(onClick = { onRevokeShare(share.id) }) {
                            Text("Revoke", color = PocketColors.StatusDanger)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun RecentScreen(
    state: ClientUiState,
    onSelectMode: (String) -> Unit,
    onOpenFile: (FileDto) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SectionHeader("Recent Activity")
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf("all" to "All", "opened" to "Opened", "uploaded" to "Uploaded", "modified" to "Modified").forEach { (id, label) ->
                FilterChip(selected = state.recentMode == id, onClick = { onSelectMode(id) }, label = { Text(label) })
            }
        }

        if (state.recentFiles.isEmpty()) {
            EmptyStateView(
                icon = Icons.Outlined.History,
                title = "No recent files",
                subtitle = "Recently opened, uploaded, or modified files appear here.",
            )
        } else {
            FlatPanel {
                state.recentFiles.forEachIndexed { idx, f ->
                    if (idx > 0) HairlineDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenFile(f) }
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                            Text("${formatBytes(f.sizeBytes)} • ${f.updatedAt}", style = MaterialTheme.typography.bodySmall)
                        }
                        Icon(Icons.Outlined.ChevronRight, contentDescription = null)
                    }
                }
            }
        }
    }
}

@Composable
fun TransfersPanel(
    transfers: List<LocalTransferEntity>,
    onPause: (String) -> Unit,
    onResumeOrRetry: (String) -> Unit,
    onClearCompleted: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SectionHeader("Transfers Queue") {
            TextButton(onClick = onClearCompleted) { Text("Clear Done") }
        }
        if (transfers.isEmpty()) {
            EmptyStateView(
                icon = Icons.Outlined.SwapVert,
                title = "No transfers",
                subtitle = "Uploads and downloads run in the background with resumable chunks.",
            )
        } else {
            transfers.forEach { t ->
                val pct = if (t.totalBytes > 0) (t.transferredBytes.toFloat() / t.totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
                val speed = TransferSpeedTracker.speedsBytesPerSec[t.localId]
                FlatPanel {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(t.filename, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                        StatusBadge(
                            label = t.status,
                            tone = when (t.status) {
                                "completed" -> BadgeTone.SUCCESS
                                "failed" -> BadgeTone.DANGER
                                "in_progress" -> BadgeTone.INFO
                                else -> BadgeTone.NEUTRAL
                            },
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(progress = { pct }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(4.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            "${t.direction.uppercase()} • ${formatBytes(t.transferredBytes)} / ${formatBytes(t.totalBytes)}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (speed != null && t.status == "in_progress") {
                            Text("${formatBytes(speed)}/s", style = MaterialTheme.typography.bodySmall, color = PocketColors.PrimaryBlue)
                        }
                    }
                    if (!t.errorMessage.isNullOrBlank()) {
                        Text(t.errorMessage!!, style = MaterialTheme.typography.bodySmall, color = PocketColors.StatusDanger)
                    }
                    if (t.status in listOf("in_progress", "paused", "failed")) {
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (t.status == "in_progress") {
                                OutlinedButton(onClick = { onPause(t.localId) }) { Text("Pause") }
                            } else {
                                OutlinedButton(onClick = { onResumeOrRetry(t.localId) }) {
                                    Text(if (t.status == "failed") "Retry" else "Resume")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ProfileScreen(
    state: ClientUiState,
    onChangePassword: (String, String) -> Unit,
    onRevokeSession: (String) -> Unit,
    onClearCache: () -> Unit,
    onOpenTransfers: () -> Unit,
    onSignOut: () -> Unit,
) {
    var currentPwd by remember { mutableStateOf("") }
    var newPwd by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SectionHeader("Account & Settings")

        state.user?.let { u ->
            FlatPanel {
                MetricRow("Username", u.username)
                HairlineDivider()
                MetricRow("Role", u.role)
                HairlineDivider()
                MetricRow("Server", state.serverUrl)
                Spacer(Modifier.height(8.dp))
                StorageBar("Storage Used", u.usedBytes, u.quotaBytes)
            }
        }

        FlatPanel {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text("Transfer Queue", style = MaterialTheme.typography.titleMedium)
                    Text("Inspect active, paused and failed transfers", style = MaterialTheme.typography.bodySmall)
                }
                OutlinedButton(onClick = onOpenTransfers) { Text("Open") }
            }
            HairlineDivider()
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text("Preview & Offline Cache", style = MaterialTheme.typography.titleMedium)
                    Text("Cached size: ${formatBytes(state.cacheSizeBytes)}", style = MaterialTheme.typography.bodySmall)
                }
                OutlinedButton(onClick = onClearCache) { Text("Clear") }
            }
        }

        FlatPanel {
            Text("Password Management", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = currentPwd,
                onValueChange = { currentPwd = it },
                label = { Text("Current Password") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = newPwd,
                onValueChange = { newPwd = it },
                label = { Text("New Password (min 8 chars)") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = {
                    onChangePassword(currentPwd, newPwd)
                    currentPwd = ""
                    newPwd = ""
                },
                enabled = currentPwd.isNotBlank() && newPwd.length >= 8,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Update Password")
            }
        }

        FlatPanel {
            Text("Connected Sessions (${state.sessions.size})", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            state.sessions.take(10).forEachIndexed { idx, sess ->
                if (idx > 0) HairlineDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(sess.ipAddress ?: "Private session", style = MaterialTheme.typography.bodyMedium)
                        Text(sess.createdAt, style = MaterialTheme.typography.bodySmall, color = PocketColors.TextMuted)
                    }
                    if (sess.revokedAt == null) {
                        TextButton(onClick = { onRevokeSession(sess.id) }) {
                            Text("Revoke", color = PocketColors.StatusDanger)
                        }
                    } else {
                        StatusBadge("Revoked", BadgeTone.NEUTRAL)
                    }
                }
            }
        }

        OutlinedButton(onClick = onSignOut, modifier = Modifier.fillMaxWidth()) {
            Text("Sign Out", color = PocketColors.StatusDanger)
        }
    }
}
