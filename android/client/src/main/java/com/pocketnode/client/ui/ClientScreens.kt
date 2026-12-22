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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketnode.client.transfers.TransferSpeedTracker
import com.pocketnode.core.network.cache.LocalTransferEntity
import com.pocketnode.core.network.models.FileDto
import com.pocketnode.core.network.models.FolderDto
import com.pocketnode.core.ui.components.*

@Composable
fun HomeScreen(
    state: ClientUiState,
    transfers: List<LocalTransferEntity>,
    onOpenFiles: () -> Unit,
    onOpenFolder: (String) -> Unit,
    onOpenFile: (FileDto) -> Unit,
    onOpenTransfers: () -> Unit,
    onRefresh: () -> Unit,
    onAddDevice: () -> Unit = {},
) {
    val activeTransfers = transfers.filter { it.status in listOf("queued", "in_progress", "paused", "failed") }
    val activeUploads = activeTransfers.count { it.direction.equals("upload", ignoreCase = true) }
    val activeDownloads = activeTransfers.count { it.direction.equals("download", ignoreCase = true) }
    val displayName = (state.user?.displayName?.ifBlank { state.user?.username ?: "Workspace" } ?: "Workspace")
        .replaceFirstChar { it.uppercase() }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(ClientCanvasBrush),
    ) {
        val isWide = maxWidth >= 600.dp

        @Composable
        fun SearchBarCard() {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .shadow(
                        elevation = 3.dp,
                        shape = ClientCardShape,
                        ambientColor = Color(0x120F172A),
                        spotColor = Color(0x120F172A),
                    )
                    .clip(ClientCardShape)
                    .background(ClientColors.Card)
                    .border(1.dp, ClientColors.Border, ClientCardShape)
                    .clickable { onOpenFiles() }
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Search, contentDescription = null, tint = ClientColors.Action, modifier = Modifier.size(19.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    "Search files, folders, and documents…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = ClientColors.TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onRefresh, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "Refresh", tint = ClientColors.TextSecondary, modifier = Modifier.size(18.dp))
                }
            }
        }

        @Composable
        fun WorkspaceHeroCard(modifier: Modifier = Modifier) {
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .shadow(
                        elevation = 5.dp,
                        shape = ClientCardShape,
                        ambientColor = Color(0x1A0078D4),
                        spotColor = Color(0x180F172A),
                    )
                    .clip(ClientCardShape)
                    .background(ClientHeroBrush)
                    .border(1.dp, ClientColors.ActionBorder, ClientCardShape)
                    .padding(16.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(ClientControlShape)
                                .background(ClientColors.Action),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Outlined.Cloud, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "POCKETNODE CLOUD",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 0.7.sp,
                                ),
                                color = ClientColors.Action,
                            )
                            Text(
                                displayName,
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = ClientColors.Ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    ClientBadge(
                        label = if (state.serverOnline) "Connected" else "Offline",
                        tone = if (state.serverOnline) BadgeTone.SUCCESS else BadgeTone.DANGER,
                    )
                }

                state.user?.let { u ->
                    Spacer(Modifier.height(14.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(ClientControlShape)
                            .background(Color.White.copy(alpha = 0.85f))
                            .border(1.dp, ClientColors.Border, ClientControlShape)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        ClientStorageBar("Storage quota", u.usedBytes, u.quotaBytes)
                    }
                }

                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = onOpenFiles,
                        shape = ClientControlShape,
                        colors = clientPrimaryButtonColors(),
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        modifier = Modifier.weight(1f).height(40.dp),
                    ) {
                        Icon(Icons.Outlined.Folder, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Files", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onOpenTransfers,
                        shape = ClientControlShape,
                        colors = clientOutlinedButtonColors(),
                        border = androidx.compose.foundation.BorderStroke(1.dp, ClientColors.Border),
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        modifier = Modifier.weight(1f).height(40.dp),
                    ) {
                        Icon(Icons.Outlined.SwapVert, contentDescription = null, tint = ClientColors.Ink, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Transfers", color = ClientColors.Ink, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onAddDevice,
                        shape = ClientControlShape,
                        colors = clientOutlinedButtonColors(),
                        border = androidx.compose.foundation.BorderStroke(1.dp, ClientColors.ActionBorder),
                        contentPadding = PaddingValues(horizontal = 11.dp),
                        modifier = Modifier.height(40.dp),
                    ) {
                        Icon(Icons.Outlined.QrCodeScanner, contentDescription = "Add Device", tint = ClientColors.Action, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }

        @Composable
        fun QuickAccessCategories() {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val categories = listOf(
                    Triple("Images", Icons.Outlined.Image, Color(0xFF0078D4) to Color(0xFFEFF6FC)),
                    Triple("Videos", Icons.Outlined.VideoLibrary, Color(0xFF6B4EFF) to Color(0xFFF3F0FF)),
                    Triple("Docs", Icons.Outlined.Description, Color(0xFF038387) to Color(0xFFE6F4F4)),
                    Triple("Audio", Icons.Outlined.AudioFile, Color(0xFFC43E1C) to Color(0xFFFDF0ED)),
                )
                categories.forEach { (label, icon, colors) ->
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .shadow(
                                elevation = 2.dp,
                                shape = ClientCardShape,
                                ambientColor = Color(0x120F172A),
                                spotColor = Color(0x120F172A),
                            )
                            .clip(ClientCardShape)
                            .background(ClientColors.Card)
                            .border(1.dp, ClientColors.Border, ClientCardShape)
                            .clickable { onOpenFiles() }
                            .padding(vertical = 10.dp, horizontal = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(ClientControlShape)
                                .background(colors.second),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(icon, contentDescription = label, tint = colors.first, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.height(5.dp))
                        Text(
                            label,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = ClientColors.Ink,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        @Composable
        fun TransfersCard(modifier: Modifier = Modifier) {
            ClientPanel(modifier = modifier) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Transfers", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = ClientColors.Ink)
                        if (activeTransfers.isNotEmpty()) {
                            ClientBadge(label = "${activeTransfers.size} active", tone = BadgeTone.INFO)
                        }
                    }
                    Text(
                        "View queue",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = ClientColors.Action,
                        modifier = Modifier.clickable { onOpenTransfers() },
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(ClientControlShape)
                            .background(ClientColors.ActionSoft)
                            .border(1.dp, ClientColors.ActionBorder, ClientControlShape)
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Outlined.ArrowUpward, contentDescription = null, tint = ClientColors.Action, modifier = Modifier.size(16.dp))
                        Column {
                            Text("Uploads", style = MaterialTheme.typography.labelSmall, color = ClientColors.TextSecondary)
                            Text(
                                if (activeUploads > 0) "$activeUploads active" else "Idle",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = ClientColors.Ink,
                            )
                        }
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(ClientControlShape)
                            .background(ClientColors.AccentSoft)
                            .border(1.dp, Color(0xFFBBE1E3), ClientControlShape)
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Outlined.ArrowDownward, contentDescription = null, tint = ClientColors.Accent, modifier = Modifier.size(16.dp))
                        Column {
                            Text("Downloads", style = MaterialTheme.typography.labelSmall, color = ClientColors.TextSecondary)
                            Text(
                                if (activeDownloads > 0) "$activeDownloads active" else "Idle",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = ClientColors.Ink,
                            )
                        }
                    }
                }
                if (activeTransfers.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    activeTransfers.take(3).forEachIndexed { idx, t ->
                        if (idx > 0) HairlineDivider()
                        Column(modifier = Modifier.padding(vertical = 6.dp)) {
                            MetricRow(t.filename, "${t.status} • ${formatBytes(t.transferredBytes)} / ${formatBytes(t.totalBytes)}")
                            val pct = if (t.totalBytes > 0) (t.transferredBytes.toFloat() / t.totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
                            ClientSlimBar(
                                progress = pct,
                                color = if (t.direction.equals("upload", ignoreCase = true)) ClientColors.Action else ClientColors.Accent,
                            )
                        }
                    }
                }
            }
        }

        @Composable
        fun FoldersCard(modifier: Modifier = Modifier) {
            ClientPanel(modifier = modifier) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Folders", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = ClientColors.Ink)
                    Text(
                        "See all",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = ClientColors.Action,
                        modifier = Modifier.clickable { onOpenFiles() },
                    )
                }
                Spacer(Modifier.height(6.dp))
                if (state.folders.isEmpty()) {
                    Text("No folders yet.", style = MaterialTheme.typography.bodySmall, color = ClientColors.TextMuted, modifier = Modifier.padding(vertical = 8.dp))
                } else {
                    state.folders.take(4).forEachIndexed { idx, folder ->
                        if (idx > 0) HairlineDivider()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(ClientControlShape)
                                .clickable { onOpenFolder(folder.id) }
                                .padding(vertical = 9.dp, horizontal = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ClientIconTile(
                                icon = Icons.Outlined.Folder,
                                tint = ClientColors.Action,
                                backgroundColor = ClientColors.ActionSoft,
                                size = 34.dp,
                                iconSize = 18.dp,
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                folder.name,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = ClientColors.Ink,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = ClientColors.TextMuted, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }

        @Composable
        fun RecentFilesCard(modifier: Modifier = Modifier) {
            ClientPanel(modifier = modifier) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Recent files", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = ClientColors.Ink)
                    Text(
                        "${state.recentFiles.size} items",
                        style = MaterialTheme.typography.labelSmall,
                        color = ClientColors.TextMuted,
                    )
                }
                Spacer(Modifier.height(6.dp))
                if (state.recentFiles.isEmpty()) {
                    Text(
                        "No recent files yet. Upload or open a file to see it here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = ClientColors.TextMuted,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                } else {
                    state.recentFiles.take(6).forEachIndexed { idx, file ->
                        if (idx > 0) HairlineDivider()
                        key(file.id) {
                            var menuOpen by remember { mutableStateOf(false) }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(ClientControlShape)
                                    .clickable { onOpenFile(file) }
                                    .padding(vertical = 8.dp, horizontal = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                ClientIconTile(
                                    icon = Icons.Outlined.InsertDriveFile,
                                    tint = ClientColors.Action,
                                    backgroundColor = ClientColors.SurfaceMuted,
                                    size = 34.dp,
                                    iconSize = 17.dp,
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        file.name,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                        color = ClientColors.Ink,
                                    )
                                    Text(
                                        "${formatBytes(file.sizeBytes)} · ${file.updatedAt.take(10)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ClientColors.TextMuted,
                                    )
                                }
                                Box {
                                    IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(32.dp)) {
                                        Icon(Icons.Outlined.MoreVert, contentDescription = "Open ${file.name}", tint = ClientColors.TextMuted, modifier = Modifier.size(18.dp))
                                    }
                                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                        DropdownMenuItem(
                                            text = { Text("Open") },
                                            onClick = { menuOpen = false; onOpenFile(file) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = if (isWide) 24.dp else 14.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 1040.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SearchBarCard()
                QuickAccessCategories()

                if (isWide) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        WorkspaceHeroCard(modifier = Modifier.weight(1.15f))
                        TransfersCard(modifier = Modifier.weight(0.85f))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        FoldersCard(modifier = Modifier.weight(0.85f))
                        RecentFilesCard(modifier = Modifier.weight(1.15f))
                    }
                } else {
                    WorkspaceHeroCard()
                    TransfersCard()
                    if (state.folders.isNotEmpty()) {
                        FoldersCard()
                    }
                    RecentFilesCard()
                }
                Spacer(Modifier.height(4.dp))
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
    var showSortMenu by remember { mutableStateOf(false) }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(ClientCanvasBrush),
    ) {
        val isWide = maxWidth >= 600.dp

        @Composable
        fun fileTypeStyle(mime: String, name: String): Triple<androidx.compose.ui.graphics.vector.ImageVector, Color, Color> {
            val m = mime.lowercase()
            val n = name.lowercase()
            return when {
                m.startsWith("image/") || n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") || n.endsWith(".webp") ->
                    Triple(Icons.Outlined.Image, Color(0xFF0078D4), Color(0xFFEFF6FC))
                m.startsWith("video/") || n.endsWith(".mp4") || n.endsWith(".mkv") || n.endsWith(".mov") ->
                    Triple(Icons.Outlined.VideoLibrary, Color(0xFF6B4EFF), Color(0xFFF3F0FF))
                m.startsWith("audio/") || n.endsWith(".mp3") || n.endsWith(".wav") || n.endsWith(".flac") ->
                    Triple(Icons.Outlined.AudioFile, Color(0xFFC43E1C), Color(0xFFFDF0ED))
                m.contains("pdf") || m.contains("document") || m.contains("text") || n.endsWith(".pdf") || n.endsWith(".doc") || n.endsWith(".docx") || n.endsWith(".txt") ->
                    Triple(Icons.Outlined.Description, Color(0xFF038387), Color(0xFFE6F4F4))
                else -> Triple(Icons.Outlined.InsertDriveFile, ClientColors.TextSecondary, ClientColors.SurfaceMuted)
            }
        }

        Column(modifier = Modifier.fillMaxSize()) {
            // Compact elevated Fluent command toolbar
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ClientColors.Card)
                    .padding(horizontal = if (isWide) 20.dp else 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .clip(ClientControlShape)
                            .background(ClientColors.SurfaceMuted)
                            .border(1.dp, ClientColors.Border, ClientControlShape)
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.Search, contentDescription = null, tint = ClientColors.TextMuted, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        androidx.compose.foundation.text.BasicTextField(
                            value = state.searchQuery,
                            onValueChange = onSearch,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = ClientColors.Ink),
                            modifier = Modifier.weight(1f),
                            decorationBox = { inner ->
                                if (state.searchQuery.isEmpty()) {
                                    Text("Search files & folders", style = MaterialTheme.typography.bodyMedium, color = ClientColors.TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                inner()
                            },
                        )
                        if (state.searchQuery.isNotEmpty()) {
                            IconButton(onClick = { onSearch("") }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Outlined.Close, contentDescription = "Clear", tint = ClientColors.TextMuted, modifier = Modifier.size(16.dp))
                            }
                        }
                        Box {
                            IconButton(onClick = { showSortMenu = true }, modifier = Modifier.size(30.dp)) {
                                Icon(Icons.Outlined.Tune, contentDescription = "Sort", tint = ClientColors.TextSecondary, modifier = Modifier.size(18.dp))
                            }
                            DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text(if (state.sortBy == "name") "Name (${if (state.sortOrder == "asc") "A-Z" else "Z-A"})" else "Sort by name") },
                                    onClick = { showSortMenu = false; onToggleSort("name") },
                                )
                                DropdownMenuItem(
                                    text = { Text(if (state.sortBy == "updated_at") "Date (${if (state.sortOrder == "asc") "Oldest" else "Newest"})" else "Sort by date") },
                                    onClick = { showSortMenu = false; onToggleSort("updated_at") },
                                )
                                DropdownMenuItem(
                                    text = { Text(if (state.sortBy == "size") "Size (${if (state.sortOrder == "asc") "Small" else "Large"})" else "Sort by size") },
                                    onClick = { showSortMenu = false; onToggleSort("size") },
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(ClientControlShape)
                            .background(ClientColors.Card)
                            .border(1.dp, ClientColors.Border, ClientControlShape)
                            .clickable { onToggleGrid() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (state.isGridView) Icons.Outlined.ViewList else Icons.Outlined.GridView,
                            contentDescription = "Toggle View",
                            tint = ClientColors.Action,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier
                            .clip(ClientControlShape)
                            .background(ClientColors.SurfaceMuted)
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        val tabs = listOf(
                            Triple("All", !state.starredOnly && !state.trashMode) { onOpenFolder(null) },
                            Triple("Starred", state.starredOnly, onLoadStarred),
                            Triple("Trash", state.trashMode, onLoadTrash),
                        )
                        tabs.forEach { (label, active, action) ->
                            Box(
                                modifier = Modifier
                                    .clip(ClientControlShape)
                                    .background(if (active) ClientColors.Card else Color.Transparent)
                                    .border(
                                        width = if (active) 1.dp else 0.dp,
                                        color = if (active) ClientColors.Border else Color.Transparent,
                                        shape = ClientControlShape,
                                    )
                                    .clickable { action() }
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    label,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                    ),
                                    color = if (active) ClientColors.Action else ClientColors.TextSecondary,
                                    maxLines = 1,
                                )
                            }
                        }
                    }

                    if (!state.trashMode && !state.starredOnly) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(
                                onClick = { showCreateFolder = true },
                                shape = ClientControlShape,
                                colors = clientOutlinedButtonColors(),
                                border = androidx.compose.foundation.BorderStroke(1.dp, ClientColors.Border),
                                contentPadding = PaddingValues(horizontal = 10.dp),
                                modifier = Modifier.height(34.dp),
                            ) {
                                Icon(Icons.Outlined.CreateNewFolder, contentDescription = "New Folder", tint = ClientColors.Action, modifier = Modifier.size(16.dp))
                                if (isWide) {
                                    Spacer(Modifier.width(5.dp))
                                    Text("New", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = ClientColors.Ink)
                                }
                            }
                            Box {
                                Button(
                                    onClick = { showUploadMenu = true },
                                    shape = ClientControlShape,
                                    colors = clientPrimaryButtonColors(),
                                    contentPadding = PaddingValues(horizontal = 12.dp),
                                    modifier = Modifier.height(34.dp),
                                ) {
                                    Icon(Icons.Outlined.UploadFile, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("Upload", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                }
                                DropdownMenu(expanded = showUploadMenu, onDismissRequest = { showUploadMenu = false }) {
                                    DropdownMenuItem(text = { Text("Upload Files") }, onClick = { showUploadMenu = false; onUploadFiles() })
                                    DropdownMenuItem(text = { Text("Upload Folder") }, onClick = { showUploadMenu = false; onUploadFolder() })
                                }
                            }
                        }
                    }
                }

                if (!state.starredOnly && !state.trashMode && state.breadcrumbs.size > 1) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        state.breadcrumbs.forEachIndexed { index, crumb ->
                            if (index > 0) {
                                Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = ClientColors.TextMuted, modifier = Modifier.size(14.dp))
                            }
                            if (index == 0) {
                                Icon(Icons.Outlined.Home, contentDescription = null, tint = ClientColors.Action, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(2.dp))
                            }
                            Text(
                                text = crumb.name,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (index == state.breadcrumbs.lastIndex) ClientColors.Ink else ClientColors.Action,
                                fontWeight = if (index == state.breadcrumbs.lastIndex) FontWeight.SemiBold else FontWeight.Medium,
                                modifier = Modifier
                                    .clip(ClientChipShape)
                                    .clickable { onOpenFolder(crumb.id) }
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = ClientColors.Border)

            if (state.selectedFileIds.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(ClientColors.ActionSoft)
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("${state.selectedFileIds.size} selected", style = MaterialTheme.typography.labelLarge, color = ClientColors.Action)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = onDeleteSelected) { Text("Trash", color = ClientColors.Danger, fontWeight = FontWeight.SemiBold) }
                        TextButton(onClick = onClearSelection) { Text("Done", color = ClientColors.Action, fontWeight = FontWeight.SemiBold) }
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = ClientColors.ActionBorder)
            }

            if (state.folders.isNotEmpty() || state.files.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = if (isWide) 20.dp else 14.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val title = when {
                        state.trashMode -> "Trash"
                        state.starredOnly -> "Starred"
                        else -> state.breadcrumbs.lastOrNull()?.name ?: "My Files"
                    }
                    Text(title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = ClientColors.Ink)
                    Text(
                        "${state.folders.size + state.files.size} items",
                        style = MaterialTheme.typography.labelSmall,
                        color = ClientColors.TextMuted,
                    )
                }
            }

            if (state.folders.isEmpty() && state.files.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                    ClientPanel(modifier = Modifier.widthIn(max = 420.dp)) {
                        ClientEmptyState(
                            icon = if (state.trashMode) Icons.Outlined.DeleteOutline else Icons.Outlined.FolderCopy,
                            title = if (state.trashMode) "Trash is empty" else if (state.starredOnly) "No starred files" else "This folder is empty",
                            subtitle = if (state.trashMode) "Deleted files appear here for recovery." else if (state.starredOnly) "Star important files to find them quickly." else "Upload files or create a folder to get started.",
                            actionLabel = if (!state.trashMode && !state.starredOnly) "Upload Files" else null,
                            onAction = if (!state.trashMode && !state.starredOnly) onUploadFiles else null,
                            primaryAction = true,
                        )
                    }
                }
            } else if (state.isGridView) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 152.dp),
                    contentPadding = PaddingValues(horizontal = if (isWide) 20.dp else 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(state.folders, key = { "fd_${it.id}" }) { folder ->
                        var menuOpen by remember { mutableStateOf(false) }
                        Column(
                            modifier = Modifier
                                .shadow(2.dp, ClientCardShape, ambientColor = Color(0x120F172A), spotColor = Color(0x120F172A))
                                .clip(ClientCardShape)
                                .background(ClientColors.Card)
                                .border(1.dp, ClientColors.Border, ClientCardShape)
                                .clickable { onOpenFolder(folder.id) }
                                .padding(12.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top,
                            ) {
                                ClientIconTile(
                                    icon = Icons.Outlined.Folder,
                                    tint = ClientColors.Action,
                                    backgroundColor = ClientColors.ActionSoft,
                                    size = 36.dp,
                                    iconSize = 19.dp,
                                )
                                Box {
                                    IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(26.dp)) {
                                        Icon(Icons.Outlined.MoreVert, contentDescription = "Actions", tint = ClientColors.TextMuted, modifier = Modifier.size(16.dp))
                                    }
                                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                        DropdownMenuItem(text = { Text("Share") }, onClick = { menuOpen = false; shareTarget = "folder" to folder.id })
                                        DropdownMenuItem(text = { Text("Move to Trash", color = ClientColors.Danger) }, onClick = { menuOpen = false; onDeleteFolder(folder) })
                                    }
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Text(folder.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = ClientColors.Ink)
                            Text("Folder", style = MaterialTheme.typography.labelSmall, color = ClientColors.TextMuted)
                        }
                    }
                    items(state.files, key = { "fl_${it.id}" }) { file ->
                        val selected = file.id in state.selectedFileIds
                        val (icon, tint, softBg) = fileTypeStyle(file.mimeType, file.name)
                        var menuOpen by remember { mutableStateOf(false) }
                        Column(
                            modifier = Modifier
                                .shadow(2.dp, ClientCardShape, ambientColor = Color(0x120F172A), spotColor = Color(0x120F172A))
                                .clip(ClientCardShape)
                                .background(if (selected) ClientColors.ActionSoft else ClientColors.Card)
                                .border(1.dp, if (selected) ClientColors.Action else ClientColors.Border, ClientCardShape)
                                .clickable {
                                    if (state.selectedFileIds.isNotEmpty()) onToggleSelect(file.id) else onOpenFile(file)
                                }
                                .padding(12.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top,
                            ) {
                                ClientIconTile(icon = icon, tint = tint, backgroundColor = softBg, size = 36.dp, iconSize = 19.dp)
                                Box {
                                    IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(26.dp)) {
                                        Icon(Icons.Outlined.MoreVert, contentDescription = "More", tint = ClientColors.TextMuted, modifier = Modifier.size(16.dp))
                                    }
                                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                        if (state.trashMode) {
                                            DropdownMenuItem(text = { Text("Restore") }, onClick = { menuOpen = false; onRestoreFile(file) })
                                            DropdownMenuItem(text = { Text("Delete Forever", color = ClientColors.Danger) }, onClick = { menuOpen = false; onDeleteFile(file, true) })
                                        } else {
                                            DropdownMenuItem(text = { Text("Select") }, onClick = { menuOpen = false; onToggleSelect(file.id) })
                                            DropdownMenuItem(text = { Text("Download") }, onClick = { menuOpen = false; onDownloadFile(file) })
                                            DropdownMenuItem(text = { Text("Rename") }, onClick = { menuOpen = false; renameTarget = file })
                                            DropdownMenuItem(text = { Text("Duplicate") }, onClick = { menuOpen = false; onCopyFile(file) })
                                            DropdownMenuItem(text = { Text("Share") }, onClick = { menuOpen = false; shareTarget = "file" to file.id })
                                            DropdownMenuItem(text = { Text("Move to Trash", color = ClientColors.Danger) }, onClick = { menuOpen = false; onDeleteFile(file, false) })
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = ClientColors.Ink)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(formatBytes(file.sizeBytes), style = MaterialTheme.typography.labelSmall, color = ClientColors.TextMuted)
                                if (file.isStarred && !state.trashMode) {
                                    Icon(Icons.Outlined.Star, contentDescription = null, tint = ClientColors.Action, modifier = Modifier.size(13.dp))
                                }
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = if (isWide) 20.dp else 12.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(state.folders, key = { "fd_${it.id}" }) { folder ->
                        var menuOpen by remember { mutableStateOf(false) }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .shadow(2.dp, ClientCardShape, ambientColor = Color(0x120F172A), spotColor = Color(0x120F172A))
                                .clip(ClientCardShape)
                                .background(ClientColors.Card)
                                .border(1.dp, ClientColors.Border, ClientCardShape)
                                .clickable { onOpenFolder(folder.id) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ClientIconTile(
                                icon = Icons.Outlined.Folder,
                                tint = ClientColors.Action,
                                backgroundColor = ClientColors.ActionSoft,
                                size = 36.dp,
                                iconSize = 19.dp,
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(folder.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = ClientColors.Ink)
                                Text("Folder", style = MaterialTheme.typography.labelSmall, color = ClientColors.TextMuted)
                            }
                            Box {
                                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(34.dp)) {
                                    Icon(Icons.Outlined.MoreVert, contentDescription = "Actions", tint = ClientColors.TextMuted, modifier = Modifier.size(18.dp))
                                }
                                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                    DropdownMenuItem(text = { Text("Share") }, onClick = { menuOpen = false; shareTarget = "folder" to folder.id })
                                    DropdownMenuItem(text = { Text("Move to Trash", color = ClientColors.Danger) }, onClick = { menuOpen = false; onDeleteFolder(folder) })
                                }
                            }
                        }
                    }

                    items(state.files, key = { "fl_${it.id}" }) { file ->
                        var menuOpen by remember { mutableStateOf(false) }
                        val selected = file.id in state.selectedFileIds
                        val (icon, tint, softBg) = fileTypeStyle(file.mimeType, file.name)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .shadow(2.dp, ClientCardShape, ambientColor = Color(0x120F172A), spotColor = Color(0x120F172A))
                                .clip(ClientCardShape)
                                .background(if (selected) ClientColors.ActionSoft else ClientColors.Card)
                                .border(1.dp, if (selected) ClientColors.Action else ClientColors.Border, ClientCardShape)
                                .clickable {
                                    if (state.selectedFileIds.isNotEmpty()) onToggleSelect(file.id) else onOpenFile(file)
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (state.selectedFileIds.isNotEmpty()) {
                                Checkbox(checked = selected, onCheckedChange = { onToggleSelect(file.id) }, modifier = Modifier.size(28.dp))
                                Spacer(Modifier.width(8.dp))
                            }
                            ClientIconTile(
                                icon = icon,
                                tint = tint,
                                backgroundColor = if (selected) ClientColors.Card else softBg,
                                size = 36.dp,
                                iconSize = 18.dp,
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = ClientColors.Ink)
                                Text(
                                    "${formatBytes(file.sizeBytes)} · ${file.mimeType.substringAfterLast('/').uppercase()}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ClientColors.TextMuted,
                                )
                            }
                            if (!state.trashMode) {
                                IconButton(onClick = { onToggleStar(file) }, modifier = Modifier.size(34.dp)) {
                                    Icon(
                                        if (file.isStarred) Icons.Outlined.Star else Icons.Outlined.StarBorder,
                                        contentDescription = "Star",
                                        tint = if (file.isStarred) ClientColors.Action else ClientColors.TextMuted,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                            Box {
                                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(34.dp)) {
                                    Icon(Icons.Outlined.MoreVert, contentDescription = "More", tint = ClientColors.TextMuted, modifier = Modifier.size(18.dp))
                                }
                                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                    if (state.trashMode) {
                                        DropdownMenuItem(text = { Text("Restore") }, onClick = { menuOpen = false; onRestoreFile(file) })
                                        DropdownMenuItem(text = { Text("Delete Forever", color = ClientColors.Danger) }, onClick = { menuOpen = false; onDeleteFile(file, true) })
                                    } else {
                                        DropdownMenuItem(text = { Text("Select") }, onClick = { menuOpen = false; onToggleSelect(file.id) })
                                        DropdownMenuItem(text = { Text("Download") }, onClick = { menuOpen = false; onDownloadFile(file) })
                                        DropdownMenuItem(text = { Text("Rename") }, onClick = { menuOpen = false; renameTarget = file })
                                        DropdownMenuItem(text = { Text("Duplicate") }, onClick = { menuOpen = false; onCopyFile(file) })
                                        DropdownMenuItem(text = { Text("Share") }, onClick = { menuOpen = false; shareTarget = "file" to file.id })
                                        DropdownMenuItem(text = { Text("Move to Trash", color = ClientColors.Danger) }, onClick = { menuOpen = false; onDeleteFile(file, false) })
                                    }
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
            shape = RoundedCornerShape(8.dp),
            containerColor = androidx.compose.ui.graphics.Color.White,
            titleContentColor = androidx.compose.ui.graphics.Color.Black,
            textContentColor = androidx.compose.ui.graphics.Color.Black,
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
            shape = RoundedCornerShape(8.dp),
            containerColor = androidx.compose.ui.graphics.Color.White,
            titleContentColor = androidx.compose.ui.graphics.Color.Black,
            textContentColor = androidx.compose.ui.graphics.Color.Black,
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
            shape = RoundedCornerShape(8.dp),
            containerColor = androidx.compose.ui.graphics.Color.White,
            titleContentColor = androidx.compose.ui.graphics.Color.Black,
            textContentColor = androidx.compose.ui.graphics.Color.Black,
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
    onGoToFiles: () -> Unit = {},
) {
    var tabIndex by remember { mutableStateOf(0) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ClientPageTitle("Shared Access")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(ClientColors.Background)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            listOf(
                "With me" to state.sharedWithMe.size,
                "By me" to state.sharedByMe.size,
            ).forEachIndexed { idx, (label, count) ->
                val selected = tabIndex == idx
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected) ClientColors.Action else Color.Transparent)
                        .clickable { tabIndex = idx }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "$label ($count)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) Color.White else ClientColors.TextSecondary,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        val items = if (tabIndex == 0) state.sharedWithMe else state.sharedByMe
        if (items.isEmpty()) {
            ClientEmptyState(
                modifier = Modifier.padding(top = 72.dp),
                icon = Icons.Outlined.Hub,
                title = "No shared items",
                subtitle = "Items shared with you appear here.",
                actionLabel = "Share a Folder / Link",
                onAction = onGoToFiles,
                primaryAction = false,
            )
        } else {
            items.forEach { share ->
                ClientPanel {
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
                            Text(share.itemName, style = MaterialTheme.typography.titleSmall, color = ClientColors.Ink)
                            Text(
                                "${share.itemType.uppercase()} • ${share.permission.uppercase()} • " + if (tabIndex == 0) "From ${share.ownerUsername}" else "To ${share.sharedWithUsername}",
                                style = MaterialTheme.typography.bodySmall,
                                color = ClientColors.TextSecondary,
                            )
                        }
                        TextButton(onClick = { onRevokeShare(share.id) }) {
                            Text("Revoke", color = ClientColors.Danger)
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
    onGoToFiles: () -> Unit = {},
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ClientPageTitle("Recent Activity")
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val chipColors = FilterChipDefaults.filterChipColors(
                containerColor = ClientColors.Card,
                labelColor = ClientColors.TextSecondary,
                selectedContainerColor = ClientColors.ActionSoft,
                selectedLabelColor = ClientColors.Action,
            )
            listOf("all" to "All", "opened" to "Opened", "uploaded" to "Uploaded", "modified" to "Modified").forEach { (id, label) ->
                FilterChip(
                    selected = state.recentMode == id,
                    onClick = { onSelectMode(id) },
                    label = { Text(label, fontWeight = FontWeight.SemiBold) },
                    shape = ClientChipShape,
                    colors = chipColors,
                    modifier = Modifier.height(32.dp),
                )
            }
        }

        if (state.recentFiles.isEmpty()) {
            ClientEmptyState(
                modifier = Modifier.padding(top = 72.dp),
                icon = Icons.Outlined.History,
                title = "No recent activity",
                subtitle = "Recently opened, uploaded, or modified files appear here.",
                actionLabel = "Go to Files",
                onAction = onGoToFiles,
                primaryAction = false,
            )
        } else {
            ClientPanel {
                state.recentFiles.forEachIndexed { idx, f ->
                    if (idx > 0) HairlineDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenFile(f) }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ClientIconTile(
                            icon = Icons.Outlined.InsertDriveFile,
                            tint = ClientColors.TextSecondary,
                            backgroundColor = Color(0xFFF1F5F9),
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium, color = ClientColors.Ink)
                            Text(
                                "${formatBytes(f.sizeBytes)} • ${f.updatedAt.take(10)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = ClientColors.TextMuted,
                            )
                        }
                        Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = ClientColors.TextMuted)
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
    onCancel: (String) -> Unit,
    onClearCompleted: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ClientPageTitle("Transfers Queue", modifier = Modifier.weight(1f))
            TextButton(onClick = onClearCompleted) {
                Text("Clear Done", color = ClientColors.Action, fontWeight = FontWeight.SemiBold)
            }
        }
        if (transfers.isEmpty()) {
            ClientEmptyState(
                icon = Icons.Outlined.SwapVert,
                title = "No transfers",
                subtitle = "Uploads and downloads appear here.",
            )
        } else {
            transfers.forEach { t ->
                val pct = if (t.totalBytes > 0) (t.transferredBytes.toFloat() / t.totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
                val speed = TransferSpeedTracker.speedsBytesPerSec[t.localId]
                ClientPanel {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(t.filename, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium, color = ClientColors.Ink)
                        ClientBadge(
                            label = t.status,
                            tone = when (t.status) {
                                "completed" -> BadgeTone.SUCCESS
                                "failed" -> BadgeTone.DANGER
                                "in_progress" -> BadgeTone.INFO
                                else -> BadgeTone.NEUTRAL
                            },
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    ClientSlimBar(pct)
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            "${t.direction.uppercase()} • ${formatBytes(t.transferredBytes)} / ${formatBytes(t.totalBytes)}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (speed != null && t.status == "in_progress") {
                            Text("${formatBytes(speed)}/s", style = MaterialTheme.typography.bodySmall, color = ClientColors.Action)
                        }
                    }
                    if (!t.errorMessage.isNullOrBlank()) {
                        Text(t.errorMessage!!, style = MaterialTheme.typography.bodySmall, color = ClientColors.Danger)
                    }
                    if (t.status in listOf("in_progress", "paused", "failed")) {
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (t.status == "in_progress") {
                                OutlinedButton(
                                    onClick = { onPause(t.localId) },
                                    shape = ClientControlShape,
                                    colors = clientOutlinedButtonColors(),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, ClientColors.Border),
                                    modifier = Modifier.height(38.dp),
                                ) { Text("Pause", color = ClientColors.Ink, fontWeight = FontWeight.SemiBold) }
                            } else {
                                OutlinedButton(
                                    onClick = { onResumeOrRetry(t.localId) },
                                    shape = ClientControlShape,
                                    colors = clientOutlinedButtonColors(),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, ClientColors.Border),
                                    modifier = Modifier.height(38.dp),
                                ) {
                                    Text(if (t.status == "failed") "Retry" else "Resume", color = ClientColors.Ink, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            if (t.status in listOf("in_progress", "paused")) {
                                OutlinedButton(
                                    onClick = { onCancel(t.localId) },
                                    shape = ClientControlShape,
                                    colors = clientOutlinedButtonColors(),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, ClientColors.Border),
                                    modifier = Modifier.height(38.dp),
                                ) { Text("Cancel", color = ClientColors.Ink, fontWeight = FontWeight.SemiBold) }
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
    var showAllSessions by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Avatar lives in the top app bar on this tab (see MainActivity actions).
        ClientPageTitle("Account & Settings")

        ClientPanel(modifier = Modifier.fillMaxWidth()) {
            Text("Account", style = MaterialTheme.typography.titleSmall, color = ClientColors.Ink)
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(ClientColors.ActionSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Outlined.SwapVert, contentDescription = null, tint = ClientColors.Action, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Transfer Queue", style = MaterialTheme.typography.titleSmall, color = ClientColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(2.dp))
                    Text("Active, paused and failed transfers", style = MaterialTheme.typography.bodySmall, color = ClientColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = onOpenTransfers, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Open", color = ClientColors.Action, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = ClientColors.Action, modifier = Modifier.size(18.dp))
                }
            }
            HorizontalDivider(thickness = 1.dp, color = ClientColors.Border)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(ClientColors.AccentSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Outlined.Cached, contentDescription = null, tint = ClientColors.Accent, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Offline Cache", style = MaterialTheme.typography.titleSmall, color = ClientColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(2.dp))
                    Text("Cached size: ${formatBytes(state.cacheSizeBytes)}", style = MaterialTheme.typography.bodySmall, color = ClientColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = onClearCache, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Clear", color = ClientColors.Action, fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.height(8.dp))
            val cacheTotal = state.user?.quotaBytes?.takeIf { it > 0 } ?: 1_000_000_000L
            val cacheRatio = (state.cacheSizeBytes.toFloat() / cacheTotal.toFloat()).coerceIn(0f, 1f)
            ClientSlimBar(cacheRatio, color = ClientColors.Accent)
        }

        ClientPanel {
            Text("Password Management", style = MaterialTheme.typography.titleSmall, color = ClientColors.Ink)
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = currentPwd,
                onValueChange = { currentPwd = it },
                label = { Text("Current Password") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                shape = ClientControlShape,
                colors = clientTextFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = newPwd,
                onValueChange = { newPwd = it },
                label = { Text("New Password (min. 8 characters)") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                shape = ClientControlShape,
                colors = clientTextFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = {
                    onChangePassword(currentPwd, newPwd)
                    currentPwd = ""
                    newPwd = ""
                },
                enabled = currentPwd.isNotBlank() && newPwd.length >= 8,
                shape = ClientControlShape,
                colors = clientPrimaryButtonColors(),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                // No explicit color: inherits white when enabled, slate when disabled.
                Text("Update Password", fontWeight = FontWeight.SemiBold)
            }
        }

        ClientPanel {
            Text("Connected Sessions (${state.sessions.size})", style = MaterialTheme.typography.titleSmall, color = ClientColors.Ink)
            Spacer(Modifier.height(8.dp))
            if (state.sessions.isEmpty()) {
                Text("No other connected sessions.", style = MaterialTheme.typography.bodySmall, color = ClientColors.TextMuted)
            }
            state.sessions.take(if (showAllSessions) 10 else 3).forEachIndexed { idx, sess ->
                if (idx > 0) HairlineDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(sess.ipAddress ?: "Private session", style = MaterialTheme.typography.bodyMedium, color = ClientColors.Ink)
                        Text(
                            "${sess.createdAt.take(16).replace("T", " ")} • ${if (sess.revokedAt == null) "Active" else "Revoked"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = ClientColors.TextMuted,
                        )
                    }
                    if (sess.revokedAt == null) {
                        Column(horizontalAlignment = Alignment.End) {
                            Row(
                                modifier = Modifier
                                    .clip(ClientChipShape)
                                    .background(ClientColors.SuccessBg)
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Outlined.Shield, contentDescription = null, tint = ClientColors.Success, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    "Secure",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = ClientColors.Success,
                                )
                            }
                            TextButton(onClick = { onRevokeSession(sess.id) }) {
                                Text("Revoke", color = ClientColors.Danger, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    } else {
                        ClientBadge("Revoked", BadgeTone.NEUTRAL)
                    }
                }
            }
            if (state.sessions.size > 3) {
                TextButton(onClick = { showAllSessions = !showAllSessions }) {
                    Text(
                        if (showAllSessions) "Show less" else "Show all ${state.sessions.size} sessions",
                        color = ClientColors.Action,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        state.user?.let { u ->
            ClientPanel {
                MetricRow("Username", u.username)
                HairlineDivider()
                MetricRow("Role", u.role)
                HairlineDivider()
                MetricRow("Server", state.serverUrl)
                Spacer(Modifier.height(8.dp))
                ClientStorageBar("Storage Used", u.usedBytes, u.quotaBytes)
                if (u.trashBytes > 0) {
                    Text(
                        "${formatBytes(u.trashBytes)} in trash (not counted against quota)",
                        style = MaterialTheme.typography.bodySmall,
                        color = ClientColors.TextMuted,
                    )
                }
            }
        }

        OutlinedButton(
            onClick = onSignOut,
            shape = ClientControlShape,
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = ClientColors.DangerBg,
                contentColor = ClientColors.Danger,
            ),
            border = androidx.compose.foundation.BorderStroke(1.dp, ClientColors.DangerBorder),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Text("Sign Out", color = ClientColors.Danger, fontWeight = FontWeight.SemiBold)
        }
    }
}
