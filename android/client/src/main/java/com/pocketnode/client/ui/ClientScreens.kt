package com.pocketnode.client.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.tween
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketnode.client.transfers.TransferSpeedTracker
import kotlinx.coroutines.delay
import com.pocketnode.core.network.cache.LocalTransferEntity
import com.pocketnode.core.network.models.FileDto
import com.pocketnode.core.network.models.FolderDto
import com.pocketnode.core.ui.components.*
import com.pocketnode.core.ui.theme.PocketThemeMode
import com.pocketnode.core.ui.theme.PocketThemeState
import com.pocketnode.core.ui.theme.savePocketThemeMode
import java.time.LocalDate
import java.time.LocalTime

// ============================== 1. HOME ==============================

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
    onUploadFiles: () -> Unit = {},
    onDownloadFile: (FileDto) -> Unit = {},
    onToggleStar: (FileDto) -> Unit = {},
    onRenameFile: (FileDto, String) -> Unit = { _, _ -> },
    onCopyFile: (FileDto) -> Unit = {},
    onDeleteFile: (FileDto, Boolean) -> Unit = { _, _ -> },
    onShareItem: (String, String, String, String) -> Unit = { _, _, _, _ -> },
) {
    var renameTarget by remember { mutableStateOf<FileDto?>(null) }
    var shareTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    val activeTransfers = transfers.filter { it.status in listOf("queued", "in_progress", "paused", "failed") }
    val rawName = state.user?.displayName?.ifBlank { state.user?.username ?: "User" } ?: "User"
    val displayName = rawName.replaceFirstChar { it.uppercase() }
    val greeting = remember {
        when (LocalTime.now().hour) {
            in 5..11 -> "Good morning"
            in 12..16 -> "Good afternoon"
            else -> "Good evening"
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(ClientCanvasBrush),
    ) {
        val isWide = maxWidth >= 640.dp

        @Composable
        fun HeaderAndSearch() {
            // Minimal status: a small online dot + label, plus a small refresh
            // button that reconnects to the Agent server (the old chip's
            // down-arrow did nothing, so it was removed).
            var refreshing by remember { mutableStateOf(false) }
            LaunchedEffect(refreshing) {
                if (refreshing) {
                    delay(1000)
                    refreshing = false
                }
            }
            val spinTransition = rememberInfiniteTransition(label = "homeRefreshSpin")
            val spinAngle by spinTransition.animateFloat(
                initialValue = 0f,
                targetValue = 360f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 900, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart,
                ),
                label = "homeRefreshAngle",
            )
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (state.serverOnline) ClientColors.Success else ClientColors.Danger),
                        )
                        Text(
                            if (state.serverOnline) "Online" else "Offline",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (state.serverOnline) ClientColors.Ink else ClientColors.Danger,
                            maxLines = 1,
                        )
                        Spacer(Modifier.width(2.dp))
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(ClientColors.ActionSoft)
                                .clickable(enabled = !refreshing) {
                                    refreshing = true
                                    onRefresh()
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Outlined.Refresh,
                                contentDescription = "Refresh connection to Agent server",
                                tint = ClientColors.Action,
                                modifier = Modifier.size(15.dp).graphicsLayer {
                                    rotationZ = if (refreshing) spinAngle else 0f
                                },
                            )
                        }
                    }
                    Box {
                        IconButton(onClick = onOpenTransfers, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Outlined.Notifications, contentDescription = "Transfers", tint = ClientColors.Ink, modifier = Modifier.size(21.dp))
                        }
                        if (activeTransfers.isNotEmpty() || state.unreadNotifications > 0) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 6.dp, end = 6.dp)
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(ClientColors.Action),
                            )
                        }
                    }
                }

                Column {
                    Text(
                        "$greeting, $displayName",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold, fontSize = 20.sp),
                        color = ClientColors.Ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        (state.user?.role?.replaceFirstChar { it.uppercase() } ?: "Member") + " · Private Cloud",
                        style = MaterialTheme.typography.bodySmall,
                        color = ClientColors.TextSecondary,
                    )
                }

                ClientSearchBar(
                    value = "",
                    onValueChange = {},
                    placeholder = "Search folders, files, shared drives…",
                    readOnly = true,
                    onClick = onOpenFiles,
                    trailingIcon = Icons.Outlined.Tune,
                    onTrailingClick = onOpenFiles,
                )
            }
        }

        @Composable
        fun StoragePoolCard(modifier: Modifier = Modifier) {
            ClientPanel(modifier = modifier, padding = 14.dp) {
                Text(
                    "Storage Pool",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                    color = ClientColors.TextSecondary,
                )
                Spacer(Modifier.height(6.dp))
                ClientSegmentedStorageBar(
                    usedBytes = state.user?.usedBytes ?: 0L,
                    totalBytes = state.user?.quotaBytes ?: 0L,
                )
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = onUploadFiles,
                        shape = ClientControlShape,
                        colors = clientPrimaryButtonColors(),
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        modifier = Modifier.weight(1f).height(38.dp),
                    ) {
                        Icon(Icons.Outlined.Upload, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Upload File", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onAddDevice,
                        shape = ClientControlShape,
                        colors = clientOutlinedButtonColors(),
                        border = androidx.compose.foundation.BorderStroke(1.dp, ClientColors.Border),
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        modifier = Modifier.weight(1f).height(38.dp),
                    ) {
                        Icon(Icons.Outlined.QrCodeScanner, contentDescription = null, tint = ClientColors.Ink, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Pair Device", color = ClientColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
            }
        }

        @Composable
        fun PinnedFoldersSection(modifier: Modifier = Modifier) {
            Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Pinned Folders",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = ClientColors.Ink,
                    )
                    Text(
                        "See all",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = ClientColors.Action,
                        modifier = Modifier.clickable { onOpenFiles() },
                    )
                }
                val pinned = state.folders.take(4)
                if (pinned.isEmpty()) {
                    ClientPanel(padding = 12.dp) {
                        Text("No folders yet. Create one in Files.", style = MaterialTheme.typography.bodySmall, color = ClientColors.TextMuted)
                    }
                } else {
                    pinned.chunked(2).forEach { pair ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { folder ->
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .shadow(1.dp, ClientCardShape, ambientColor = Color(0x0D0F172A), spotColor = Color(0x0D0F172A))
                                        .clip(ClientCardShape)
                                        .background(ClientColors.Card)
                                        .border(1.dp, ClientColors.Border, ClientCardShape)
                                        .clickable { onOpenFolder(folder.id) }
                                        .padding(horizontal = 10.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    ClientBlueFolderIcon(size = 26.dp)
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            folder.name,
                                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                                            color = ClientColors.Ink,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            "Shared Drive",
                                            fontSize = 10.sp,
                                            color = ClientColors.TextMuted,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        @Composable
        fun PriorityActivitySection(modifier: Modifier = Modifier) {
            Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Priority Activity",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = ClientColors.Ink,
                    )
                    if (activeTransfers.isNotEmpty()) {
                        ClientBadge("${activeTransfers.size} transferring", BadgeTone.INFO)
                    }
                }

                if (activeTransfers.isNotEmpty()) {
                    ClientPanel(padding = 12.dp) {
                        activeTransfers.take(2).forEachIndexed { idx, t ->
                            if (idx > 0) {
                                Spacer(Modifier.height(8.dp))
                                HairlineDivider()
                                Spacer(Modifier.height(8.dp))
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable { onOpenTransfers() },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                ClientDirectionIcon(
                                    upload = t.direction.equals("upload", true),
                                    active = t.status in listOf("queued", "in_progress"),
                                    tint = if (t.direction.equals("upload", true)) ClientColors.Action else ClientColors.Accent,
                                    size = 18.dp,
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(t.filename, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = ClientColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val pct = if (t.totalBytes > 0) (t.transferredBytes.toFloat() / t.totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
                                    Spacer(Modifier.height(4.dp))
                                    ClientSlimBar(pct, color = if (t.direction.equals("upload", true)) ClientColors.Action else ClientColors.Accent)
                                }
                                Text(t.status, fontSize = 10.sp, color = ClientColors.TextSecondary)
                            }
                        }
                    }
                }

                ClientPanel(padding = 0.dp) {
                    if (state.recentFiles.isEmpty()) {
                        Text(
                            "No recent activity yet. Upload a file to get started.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ClientColors.TextMuted,
                            modifier = Modifier.padding(14.dp),
                        )
                    } else {
                        state.recentFiles.take(5).forEachIndexed { idx, file ->
                            if (idx > 0) HorizontalDivider(thickness = 1.dp, color = ClientColors.Divider)
                            key(file.id) {
                                var menuOpen by remember { mutableStateOf(false) }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onOpenFile(file) }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    ClientFileTypeBadge(file.mimeType, file.name, size = 34.dp)
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            file.name,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 13.sp),
                                            color = ClientColors.Ink,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            "${file.mimeType.substringAfterLast('/').uppercase()} · ${formatBytes(file.sizeBytes)} · ${file.updatedAt.take(10)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ClientColors.TextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Box {
                                        ClientOverflowButton(expanded = menuOpen, onClick = { menuOpen = true }, horizontal = true)
                                        FileActionDropdown(
                                            expanded = menuOpen,
                                            file = file,
                                            onDismiss = { menuOpen = false },
                                            onOpen = { onOpenFile(file) },
                                            onDownload = { onDownloadFile(file) },
                                            onToggleStar = { onToggleStar(file) },
                                            onRename = { renameTarget = file },
                                            onDuplicate = { onCopyFile(file) },
                                            onShare = { shareTarget = "file" to file.id },
                                            onDelete = { onDeleteFile(file, false) },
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
                .padding(horizontal = if (isWide) 24.dp else 16.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().widthIn(max = 1000.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                HeaderAndSearch()
                if (isWide) {
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Top) {
                        StoragePoolCard(Modifier.weight(1f))
                        PinnedFoldersSection(Modifier.weight(1f))
                    }
                    PriorityActivitySection()
                } else {
                    StoragePoolCard()
                    PinnedFoldersSection()
                    PriorityActivitySection()
                }
                Spacer(Modifier.height(6.dp))
            }
        }
    }

    FileEditDialogs(
        renameTarget = renameTarget,
        shareTarget = shareTarget,
        onDismissRename = { renameTarget = null },
        onConfirmRename = { file, name -> onRenameFile(file, name); renameTarget = null },
        onDismissShare = { shareTarget = null },
        onConfirmShare = { type, id, user, perm -> onShareItem(type, id, user, perm); shareTarget = null },
    )
}

// ============================== 2. FILES ==============================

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
    var showFabMenu by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ClientCanvasBrush),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header + Underline tabs + Search
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ClientColors.Card)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ClientPageTitle("Files")
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        val gridTint by animateColorAsState(
                            if (state.isGridView) ClientColors.Action else ClientColors.TextMuted,
                            tween(200), label = "gridViewTint",
                        )
                        val listTint by animateColorAsState(
                            if (!state.isGridView) ClientColors.Action else ClientColors.TextMuted,
                            tween(200), label = "listViewTint",
                        )
                        val gridScale by animateFloatAsState(
                            if (state.isGridView) 1.18f else 1f,
                            spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
                            label = "gridViewScale",
                        )
                        val listScale by animateFloatAsState(
                            if (!state.isGridView) 1.18f else 1f,
                            spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
                            label = "listViewScale",
                        )
                        IconButton(onClick = { if (!state.isGridView) onToggleGrid() }, modifier = Modifier.size(34.dp)) {
                            Icon(
                                Icons.Outlined.GridView,
                                contentDescription = "Grid View",
                                tint = gridTint,
                                modifier = Modifier.size(20.dp).graphicsLayer {
                                    scaleX = gridScale; scaleY = gridScale
                                },
                            )
                        }
                        IconButton(onClick = { if (state.isGridView) onToggleGrid() }, modifier = Modifier.size(34.dp)) {
                            Icon(
                                Icons.Outlined.FormatListBulleted,
                                contentDescription = "List View",
                                tint = listTint,
                                modifier = Modifier.size(20.dp).graphicsLayer {
                                    scaleX = listScale; scaleY = listScale
                                },
                            )
                        }
                    }
                }

                // Underline tabs matching mockup
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    val tabs = listOf(
                        Triple("My Files", !state.starredOnly && !state.trashMode) { onOpenFolder(null) },
                        Triple("Starred", state.starredOnly, onLoadStarred),
                        Triple("Trash", state.trashMode, onLoadTrash),
                    )
                    tabs.forEach { (label, active, onClick) ->
                        val tabColor by animateColorAsState(
                            if (active) ClientColors.Action else ClientColors.TextSecondary,
                            tween(200), label = "filesTabColor_$label",
                        )
                        val underlineWidth by animateDpAsState(
                            targetValue = if (active) 48.dp else 0.dp,
                            animationSpec = tween(280, easing = FastOutSlowInEasing),
                            label = "filesTabUnderline_$label",
                        )
                        Column(
                            modifier = Modifier.clickable { onClick() },
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                label,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontSize = 13.sp,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                ),
                                color = tabColor,
                            )
                            Spacer(Modifier.height(6.dp))
                            Box(
                                modifier = Modifier
                                    .width(underlineWidth)
                                    .height(2.5.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(ClientColors.Action),
                            )
                        }
                    }
                }

                Box {
                    ClientSearchBar(
                        value = state.searchQuery,
                        onValueChange = onSearch,
                        placeholder = "Search folders, files, drives…",
                        trailingIcon = Icons.Outlined.Tune,
                        onTrailingClick = { showSortMenu = true },
                        trailingIconExpanded = showSortMenu,
                    )
                    ClientDropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                        ClientMenuItem(index = 0, text = { Text("Sort by name") }, onClick = { showSortMenu = false; onToggleSort("name") })
                        ClientMenuItem(index = 1, text = { Text("Sort by date") }, onClick = { showSortMenu = false; onToggleSort("updated_at") })
                        ClientMenuItem(index = 2, text = { Text("Sort by size") }, onClick = { showSortMenu = false; onToggleSort("size") })
                    }
                }

                if (!state.starredOnly && !state.trashMode && state.breadcrumbs.size > 1) {
                    Row(
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .animateContentSize(tween(280, easing = FastOutSlowInEasing)),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        state.breadcrumbs.forEachIndexed { idx, crumb ->
                            if (idx > 0) AnimatedBreadcrumbChevron()
                            Text(
                                crumb.name,
                                fontSize = 12.sp,
                                color = if (idx == state.breadcrumbs.lastIndex) ClientColors.Ink else ClientColors.Action,
                                fontWeight = if (idx == state.breadcrumbs.lastIndex) FontWeight.SemiBold else FontWeight.Medium,
                                modifier = Modifier
                                    .clickable { onOpenFolder(crumb.id) }
                                    .padding(horizontal = 3.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = ClientColors.Border)

            // Multi-select contextual bar
            AnimatedVisibility(
                visible = state.selectedFileIds.isNotEmpty(),
                enter = expandVertically(tween(240, easing = FastOutSlowInEasing)) + fadeIn(tween(200)),
                exit = shrinkVertically(tween(180)) + fadeOut(tween(140)),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(ClientColors.ActionSoft)
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("${state.selectedFileIds.size} selected", style = MaterialTheme.typography.labelLarge, color = ClientColors.Action)
                    Row {
                        TextButton(onClick = onDeleteSelected) { Text("Trash", color = ClientColors.Danger, fontWeight = FontWeight.SemiBold) }
                        TextButton(onClick = onClearSelection) { Text("Done", color = ClientColors.Action, fontWeight = FontWeight.SemiBold) }
                    }
                }
            }

            if (state.folders.isEmpty() && state.files.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    ClientEmptyState(
                        icon = if (state.trashMode) Icons.Outlined.DeleteOutline else Icons.Outlined.FolderCopy,
                        title = if (state.trashMode) "Trash is empty" else if (state.starredOnly) "No starred files" else "No files here yet",
                        subtitle = if (state.trashMode) "Deleted items appear here for recovery." else "Tap + to upload files or create a folder.",
                        actionLabel = if (!state.trashMode && !state.starredOnly) "Upload File" else null,
                        onAction = if (!state.trashMode && !state.starredOnly) onUploadFiles else null,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 88.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // 2x2 Folder Grid Cards (matches mockup!)
                    if (state.folders.isNotEmpty()) {
                        items(
                            items = state.folders.chunked(2),
                            key = { pair -> "folders:" + pair.joinToString(",") { it.id } },
                        ) { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth().animateItem(
                                    fadeInSpec = tween(240),
                                    fadeOutSpec = tween(160),
                                    placementSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow),
                                ),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                pair.forEach { folder ->
                                    var menuOpen by remember { mutableStateOf(false) }
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .shadow(1.dp, ClientCardShape, ambientColor = Color(0x0D0F172A), spotColor = Color(0x0D0F172A))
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
                                            ClientBlueFolderIcon(size = 38.dp)
                                            Box {
                                                ClientOverflowButton(expanded = menuOpen, onClick = { menuOpen = true }, buttonSize = 26.dp, iconSize = 16.dp)
                                                ClientDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                                    ClientMenuItem(index = 0, text = { Text("Share") }, onClick = { menuOpen = false; shareTarget = "folder" to folder.id })
                                                    ClientMenuItem(index = 1, text = { Text("Move to Trash", color = ClientColors.Danger) }, onClick = { menuOpen = false; onDeleteFolder(folder) })
                                                }
                                            }
                                        }
                                        Spacer(Modifier.height(10.dp))
                                        Text(
                                            folder.name,
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 13.sp),
                                            color = ClientColors.Ink,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Text("Folder", fontSize = 11.sp, color = ClientColors.TextMuted)
                                            ClientBadge("Drive", BadgeTone.INFO)
                                        }
                                    }
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }

                    // Files List / Grid
                    if (state.isGridView && state.files.isNotEmpty()) {
                        items(
                            items = state.files.chunked(2),
                            key = { pair -> "grid:" + pair.joinToString(",") { it.id } },
                        ) { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth().animateItem(
                                    fadeInSpec = tween(240),
                                    fadeOutSpec = tween(160),
                                    placementSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow),
                                ),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                pair.forEach { file ->
                                    val selected = file.id in state.selectedFileIds
                                    var menuOpen by remember { mutableStateOf(false) }
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .shadow(1.dp, ClientCardShape, ambientColor = Color(0x0D0F172A), spotColor = Color(0x0D0F172A))
                                            .clip(ClientCardShape)
                                            .background(if (selected) ClientColors.ActionSoft else ClientColors.Card)
                                            .border(1.dp, if (selected) ClientColors.Action else ClientColors.Border, ClientCardShape)
                                            .clickable {
                                                if (state.selectedFileIds.isNotEmpty()) onToggleSelect(file.id) else onOpenFile(file)
                                            }
                                            .padding(12.dp),
                                    ) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            ClientFileTypeBadge(file.mimeType, file.name, size = 34.dp)
                                            Box {
                                                ClientOverflowButton(expanded = menuOpen, onClick = { menuOpen = true }, buttonSize = 26.dp, iconSize = 16.dp)
                                                ClientDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                                    if (state.trashMode) {
                                                        ClientMenuItem(index = 0, text = { Text("Restore") }, onClick = { menuOpen = false; onRestoreFile(file) })
                                                        ClientMenuItem(index = 1, text = { Text("Delete Forever", color = ClientColors.Danger) }, onClick = { menuOpen = false; onDeleteFile(file, true) })
                                                    } else {
                                                        ClientMenuItem(index = 2, text = { Text("Select") }, onClick = { menuOpen = false; onToggleSelect(file.id) })
                                                        ClientMenuItem(index = 3, text = { Text(if (file.isStarred) "Unstar" else "Star") }, onClick = { menuOpen = false; onToggleStar(file) })
                                                        ClientMenuItem(index = 4, text = { Text("Download") }, onClick = { menuOpen = false; onDownloadFile(file) })
                                                        ClientMenuItem(index = 5, text = { Text("Rename") }, onClick = { menuOpen = false; renameTarget = file })
                                                        ClientMenuItem(index = 6, text = { Text("Duplicate") }, onClick = { menuOpen = false; onCopyFile(file) })
                                                        ClientMenuItem(index = 7, text = { Text("Share") }, onClick = { menuOpen = false; shareTarget = "file" to file.id })
                                                        ClientMenuItem(index = 8, text = { Text("Move to Trash", color = ClientColors.Danger) }, onClick = { menuOpen = false; onDeleteFile(file, false) })
                                                    }
                                                }
                                            }
                                        }
                                        Spacer(Modifier.height(8.dp))
                                        Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = ClientColors.Ink)
                                        Text(formatBytes(file.sizeBytes), fontSize = 11.sp, color = ClientColors.TextMuted)
                                    }
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    } else {
                        items(state.files, key = { "fl_${it.id}" }) { file ->
                            val selected = file.id in state.selectedFileIds
                            var menuOpen by remember { mutableStateOf(false) }
                            // Pop the star whenever it is toggled.
                            val starScale = remember(file.id) { Animatable(1f) }
                            LaunchedEffect(file.isStarred) {
                                starScale.snapTo(0.55f)
                                starScale.animateTo(
                                    1f,
                                    spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMedium),
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .animateItem(
                                        fadeInSpec = tween(240),
                                        fadeOutSpec = tween(160),
                                        placementSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow),
                                    )
                                    .fillMaxWidth()
                                    .clip(ClientCardShape)
                                    .background(if (selected) ClientColors.ActionSoft else ClientColors.Card)
                                    .border(1.dp, if (selected) ClientColors.Action else ClientColors.Border, ClientCardShape)
                                    .clickable {
                                        if (state.selectedFileIds.isNotEmpty()) onToggleSelect(file.id) else onOpenFile(file)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                if (state.selectedFileIds.isNotEmpty()) {
                                    Checkbox(checked = selected, onCheckedChange = { onToggleSelect(file.id) }, modifier = Modifier.size(26.dp))
                                }
                                ClientFileTypeBadge(file.mimeType, file.name, size = 36.dp)
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        file.name,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 13.sp),
                                        color = ClientColors.Ink,
                                    )
                                    Text(
                                        "${file.mimeType.substringAfterLast('/').uppercase()} · ${formatBytes(file.sizeBytes)}" + if (file.isStarred) " · Starred" else "",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ClientColors.TextSecondary,
                                        maxLines = 1,
                                    )
                                }
                                if (!state.trashMode) {
                                    IconButton(onClick = { onToggleStar(file) }, modifier = Modifier.size(30.dp)) {
                                        Icon(
                                            if (file.isStarred) Icons.Outlined.Star else Icons.Outlined.StarBorder,
                                            contentDescription = "Star",
                                            tint = if (file.isStarred) ClientColors.Action else ClientColors.TextMuted,
                                            modifier = Modifier.size(18.dp).graphicsLayer {
                                                scaleX = starScale.value; scaleY = starScale.value
                                            },
                                        )
                                    }
                                }
                                Box {
                                    ClientOverflowButton(expanded = menuOpen, onClick = { menuOpen = true })
                                    ClientDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                        if (state.trashMode) {
                                            ClientMenuItem(index = 0, text = { Text("Restore") }, onClick = { menuOpen = false; onRestoreFile(file) })
                                            ClientMenuItem(index = 1, text = { Text("Delete Forever", color = ClientColors.Danger) }, onClick = { menuOpen = false; onDeleteFile(file, true) })
                                        } else {
                                            ClientMenuItem(index = 2, text = { Text("Select") }, onClick = { menuOpen = false; onToggleSelect(file.id) })
                                            ClientMenuItem(index = 3, text = { Text("Download") }, onClick = { menuOpen = false; onDownloadFile(file) })
                                            ClientMenuItem(index = 4, text = { Text("Rename") }, onClick = { menuOpen = false; renameTarget = file })
                                            ClientMenuItem(index = 5, text = { Text("Duplicate") }, onClick = { menuOpen = false; onCopyFile(file) })
                                            ClientMenuItem(index = 6, text = { Text("Share") }, onClick = { menuOpen = false; shareTarget = "file" to file.id })
                                            ClientMenuItem(index = 7, text = { Text("Move to Trash", color = ClientColors.Danger) }, onClick = { menuOpen = false; onDeleteFile(file, false) })
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Circular Blue Floating Action Button (+ matching mockup)
        if (!state.trashMode) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 18.dp, bottom = 18.dp),
            ) {
                FloatingActionButton(
                    onClick = { showFabMenu = true },
                    shape = CircleShape,
                    containerColor = ClientColors.Action,
                    contentColor = Color.White,
                    modifier = Modifier.size(54.dp),
                ) {
                    ClientExpandCollapseIcon(
                        expanded = showFabMenu,
                        collapsedIcon = Icons.Filled.Add,
                        closeIcon = Icons.Filled.Close,
                        tint = Color.White,
                        modifier = Modifier.size(26.dp),
                    )
                }
                ClientDropdownMenu(expanded = showFabMenu, onDismissRequest = { showFabMenu = false }) {
                    ClientMenuItem(index = 0, 
                        leadingIcon = { Icon(Icons.Outlined.UploadFile, null, tint = ClientColors.Action) },
                        text = { Text("Upload Files") },
                        onClick = { showFabMenu = false; onUploadFiles() },
                    )
                    ClientMenuItem(index = 1, 
                        leadingIcon = { Icon(Icons.Outlined.DriveFolderUpload, null, tint = ClientColors.Action) },
                        text = { Text("Upload Folder") },
                        onClick = { showFabMenu = false; onUploadFolder() },
                    )
                    ClientMenuItem(index = 2, 
                        leadingIcon = { Icon(Icons.Outlined.CreateNewFolder, null, tint = ClientColors.Action) },
                        text = { Text("New Folder") },
                        onClick = { showFabMenu = false; showCreateFolder = true },
                    )
                }
            }
        }
    }

    if (showCreateFolder) {
        var folderName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateFolder = false },
            shape = RoundedCornerShape(8.dp),
            containerColor = ClientColors.Card,
            titleContentColor = ClientColors.Ink,
            textContentColor = ClientColors.Ink,
            title = { Text("New Folder") },
            text = {
                OutlinedTextField(
                    value = folderName,
                    onValueChange = { folderName = it },
                    label = { Text("Folder name") },
                    singleLine = true,
                    shape = ClientControlShape,
                    colors = clientTextFieldColors(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (folderName.isNotBlank()) onCreateFolder(folderName.trim())
                    showCreateFolder = false
                }) { Text("Create", color = ClientColors.Action, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = { showCreateFolder = false }) { Text("Cancel", color = ClientColors.TextSecondary) }
            },
        )
    }

    renameTarget?.let { target ->
        var newName by remember { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            shape = RoundedCornerShape(8.dp),
            containerColor = ClientColors.Card,
            titleContentColor = ClientColors.Ink,
            textContentColor = ClientColors.Ink,
            title = { Text("Rename File") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    singleLine = true,
                    shape = ClientControlShape,
                    colors = clientTextFieldColors(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (newName.isNotBlank()) onRenameFile(target, newName.trim())
                    renameTarget = null
                }) { Text("Rename", color = ClientColors.Action, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancel", color = ClientColors.TextSecondary) }
            },
        )
    }

    shareTarget?.let { (itemType, itemId) ->
        var recipient by remember { mutableStateOf("") }
        var permission by remember { mutableStateOf("read") }
        AlertDialog(
            onDismissRequest = { shareTarget = null },
            shape = RoundedCornerShape(8.dp),
            containerColor = ClientColors.Card,
            titleContentColor = ClientColors.Ink,
            textContentColor = ClientColors.Ink,
            title = { Text("Share ${itemType.replaceFirstChar { it.uppercase() }}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = recipient,
                        onValueChange = { recipient = it },
                        label = { Text("Recipient username") },
                        singleLine = true,
                        shape = ClientControlShape,
                        colors = clientTextFieldColors(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("read" to "Read Only", "write" to "Editor").forEach { (id, label) ->
                            FilterChip(
                                selected = permission == id,
                                onClick = { permission = id },
                                label = { Text(label) },
                                shape = ClientChipShape,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (recipient.isNotBlank()) onShareItem(itemType, itemId, recipient.trim(), permission)
                    shareTarget = null
                }) { Text("Share", color = ClientColors.Action, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = { shareTarget = null }) { Text("Cancel", color = ClientColors.TextSecondary) }
            },
        )
    }
}

// ============================== 3. SHARED ==============================

@Composable
fun SharedScreen(
    state: ClientUiState,
    onOpenSharedFolder: (String) -> Unit,
    onOpenSharedFile: (String) -> Unit,
    onRevokeShare: (String) -> Unit,
    onGoToFiles: () -> Unit = {},
) {
    var tabIndex by remember { mutableStateOf(0) } // 0=All Shared, 1=With Me, 2=By Me
    var query by remember { mutableStateOf("") }

    val baseList = when (tabIndex) {
        1 -> state.sharedWithMe
        2 -> state.sharedByMe
        else -> state.sharedWithMe + state.sharedByMe
    }
    val items = remember(baseList, query) {
        if (query.isBlank()) baseList
        else baseList.filter { it.itemName.contains(query, ignoreCase = true) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ClientCanvasBrush)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ClientPageTitle("Shared")

        ClientSearchBar(
            value = query,
            onValueChange = { query = it },
            placeholder = "Search files, photos, folders…",
        )

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(
                "All Shared" to (state.sharedWithMe.size + state.sharedByMe.size),
                "Shared with Me" to state.sharedWithMe.size,
                "Shared by Me" to state.sharedByMe.size,
            ).forEachIndexed { idx, (label, count) ->
                val active = tabIndex == idx
                val chipBg by animateColorAsState(
                    if (active) ClientColors.ActionSoft else ClientColors.Card,
                    tween(220), label = "sharedChipBg_$label",
                )
                val chipBorder by animateColorAsState(
                    if (active) ClientColors.ActionBorder else ClientColors.Border,
                    tween(220), label = "sharedChipBorder_$label",
                )
                val chipFg by animateColorAsState(
                    if (active) ClientColors.Action else ClientColors.TextSecondary,
                    tween(220), label = "sharedChipFg_$label",
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(chipBg)
                        .border(1.dp, chipBorder, RoundedCornerShape(999.dp))
                        .clickable { tabIndex = idx }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        if (count > 0) "$label ($count)" else label,
                        fontSize = 12.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                        color = chipFg,
                        maxLines = 1,
                    )
                }
            }
        }

        if (items.isEmpty()) {
            ClientPanel {
                ClientEmptyState(
                    icon = Icons.Outlined.FolderShared,
                    title = "No shared items",
                    subtitle = "Folders and files shared with or by you will appear here.",
                    actionLabel = "Go to Files",
                    onAction = onGoToFiles,
                    primaryAction = false,
                )
            }
        } else {
            items.forEach { share ->
                val isFolder = share.itemType.equals("folder", ignoreCase = true)
                var menuOpen by remember { mutableStateOf(false) }
                ClientPanel(padding = 12.dp) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (isFolder) onOpenSharedFolder(share.itemId) else onOpenSharedFile(share.itemId)
                            },
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (isFolder) ClientBlueFolderIcon(size = 38.dp)
                        else ClientFileTypeBadge("application/octet-stream", share.itemName, size = 38.dp)
                        Column(Modifier.weight(1f)) {
                            Text(
                                share.itemName,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
                                color = ClientColors.Ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                "${share.itemType.replaceFirstChar { it.uppercase() }} · " +
                                    if (state.sharedWithMe.any { it.id == share.id }) "Shared by ${share.ownerUsername}"
                                    else "Shared with ${share.sharedWithUsername}",
                                style = MaterialTheme.typography.bodySmall,
                                color = ClientColors.TextSecondary,
                                maxLines = 1,
                            )
                            Spacer(Modifier.height(6.dp))
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ClientBadge(
                                    label = if (share.permission.equals("write", true)) "Editor" else "View Only",
                                    tone = if (share.permission.equals("write", true)) BadgeTone.INFO else BadgeTone.NEUTRAL,
                                )
                            }
                        }
                        Box {
                            ClientOverflowButton(expanded = menuOpen, onClick = { menuOpen = true })
                            ClientDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                ClientMenuItem(index = 0, 
                                    text = { Text(if (isFolder) "Open Folder" else "Open File") },
                                    onClick = {
                                        menuOpen = false
                                        if (isFolder) onOpenSharedFolder(share.itemId) else onOpenSharedFile(share.itemId)
                                    },
                                )
                                ClientMenuItem(index = 1, 
                                    text = { Text("Revoke Access", color = ClientColors.Danger) },
                                    onClick = { menuOpen = false; onRevokeShare(share.id) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ============================== 4. RECENT ==============================

@Composable
fun RecentScreen(
    state: ClientUiState,
    onSelectMode: (String) -> Unit,
    onOpenFile: (FileDto) -> Unit,
    onGoToFiles: () -> Unit = {},
    onDownloadFile: (FileDto) -> Unit = {},
    onToggleStar: (FileDto) -> Unit = {},
    onRenameFile: (FileDto, String) -> Unit = { _, _ -> },
    onCopyFile: (FileDto) -> Unit = {},
    onDeleteFile: (FileDto, Boolean) -> Unit = { _, _ -> },
    onShareItem: (String, String, String, String) -> Unit = { _, _, _, _ -> },
) {
    var query by remember { mutableStateOf("") }
    var showModeMenu by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<FileDto?>(null) }
    var shareTarget by remember { mutableStateOf<Pair<String, String>?>(null) }

    val filtered = remember(state.recentFiles, query) {
        if (query.isBlank()) state.recentFiles
        else state.recentFiles.filter { it.name.contains(query, ignoreCase = true) }
    }

    val todayStr = remember { LocalDate.now().toString() }
    val yesterdayStr = remember { LocalDate.now().minusDays(1).toString() }
    val grouped = remember(filtered, todayStr, yesterdayStr) {
        filtered.groupBy { f ->
            val d = f.updatedAt.take(10)
            when (d) {
                todayStr -> "TODAY"
                yesterdayStr -> "YESTERDAY"
                else -> "THIS WEEK"
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ClientCanvasBrush)
            .verticalScroll(rememberScrollState())
            .padding(vertical = 12.dp),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ClientPageTitle("Recent")
                Box {
                    IconButton(onClick = { showModeMenu = true }, modifier = Modifier.size(34.dp)) {
                        ClientExpandCollapseIcon(
                            expanded = showModeMenu,
                            collapsedIcon = Icons.Outlined.SwapVert,
                            tint = ClientColors.Ink,
                            modifier = Modifier.size(21.dp),
                        )
                    }
                    ClientDropdownMenu(expanded = showModeMenu, onDismissRequest = { showModeMenu = false }) {
                        listOf("all" to "All Activity", "opened" to "Opened", "uploaded" to "Uploaded", "modified" to "Modified")
                            .forEachIndexed { idx, (id, label) ->
                                ClientMenuItem(index = idx, text = { Text(label) }, onClick = { showModeMenu = false; onSelectMode(id) })
                            }
                    }
                }
            }

            ClientSearchBar(
                value = query,
                onValueChange = { query = it },
                placeholder = "Search files, photos, folders…",
            )
        }

        Spacer(Modifier.height(10.dp))

        if (filtered.isEmpty()) {
            Box(Modifier.padding(16.dp)) {
                ClientPanel {
                    ClientEmptyState(
                        icon = Icons.Outlined.History,
                        title = "No recent activity",
                        subtitle = "Recently opened, uploaded, or modified files appear here.",
                        actionLabel = "Go to Files",
                        onAction = onGoToFiles,
                        primaryAction = false,
                    )
                }
            }
        } else {
            listOf("TODAY", "YESTERDAY", "THIS WEEK").forEach { section ->
                val list = grouped[section].orEmpty()
                if (list.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(ClientColors.SurfaceMuted)
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                    ) {
                        Text(
                            section,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.6.sp,
                            color = ClientColors.TextSecondary,
                        )
                    }
                    list.forEachIndexed { idx, f ->
                        if (idx > 0) HorizontalDivider(thickness = 1.dp, color = ClientColors.Divider, modifier = Modifier.padding(start = 64.dp))
                        key(f.id) {
                            var menuOpen by remember { mutableStateOf(false) }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(ClientColors.Card)
                                    .clickable { onOpenFile(f) }
                                    .padding(horizontal = 16.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                ClientFileTypeBadge(f.mimeType, f.name, size = 36.dp)
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        f.name,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 13.sp),
                                        color = ClientColors.Ink,
                                    )
                                    Text(
                                        "${f.mimeType.substringAfterLast('/').uppercase()} · ${formatBytes(f.sizeBytes)} · ${f.updatedAt.take(10)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ClientColors.TextSecondary,
                                    )
                                }
                                Box {
                                    ClientOverflowButton(expanded = menuOpen, onClick = { menuOpen = true }, horizontal = true)
                                    FileActionDropdown(
                                        expanded = menuOpen,
                                        file = f,
                                        onDismiss = { menuOpen = false },
                                        onOpen = { onOpenFile(f) },
                                        onDownload = { onDownloadFile(f) },
                                        onToggleStar = { onToggleStar(f) },
                                        onRename = { renameTarget = f },
                                        onDuplicate = { onCopyFile(f) },
                                        onShare = { shareTarget = "file" to f.id },
                                        onDelete = { onDeleteFile(f, false) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    FileEditDialogs(
        renameTarget = renameTarget,
        shareTarget = shareTarget,
        onDismissRename = { renameTarget = null },
        onConfirmRename = { file, name -> onRenameFile(file, name); renameTarget = null },
        onDismissShare = { shareTarget = null },
        onConfirmShare = { type, id, user, perm -> onShareItem(type, id, user, perm); shareTarget = null },
    )
}

/** Breadcrumb separator that fades/slides in when its crumb appears. */
@Composable
private fun AnimatedBreadcrumbChevron() {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(1f, tween(220, easing = FastOutSlowInEasing))
    }
    Icon(
        Icons.Outlined.ChevronRight,
        null,
        tint = ClientColors.TextMuted,
        modifier = Modifier.size(14.dp).graphicsLayer {
            alpha = progress.value
            translationX = (1f - progress.value) * 10f
        },
    )
}

@Composable
private fun FileActionDropdown(
    expanded: Boolean,
    file: FileDto,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onDownload: () -> Unit,
    onToggleStar: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    PocketDropdownCard(
        expanded = expanded,
        onDismiss = onDismiss,
        headerTitle = file.name,
        headerSubtitle = "${file.mimeType.substringAfterLast('/').uppercase()} · ${formatBytes(file.sizeBytes)}",
        actions = listOf(
            DropdownCardAction("Open", Icons.Outlined.Visibility, "Preview file", onClick = onOpen),
            DropdownCardAction("Download", Icons.Outlined.Download, "Save offline", Color(0xFF0E8A7E), Color(0xFFE6F6F4), onClick = onDownload),
            DropdownCardAction(
                if (file.isStarred) "Unstar" else "Star",
                if (file.isStarred) Icons.Outlined.Star else Icons.Outlined.StarBorder,
                if (file.isStarred) "Remove favorite" else "Pin to Starred",
                Color(0xFFD97706),
                Color(0xFFFEF3C7),
                onClick = onToggleStar,
            ),
            DropdownCardAction("Rename", Icons.Outlined.Edit, "Change file name", Color(0xFF475569), Color(0xFFF1F4F9), dividerBefore = true, onClick = onRename),
            DropdownCardAction("Duplicate", Icons.Outlined.ContentCopy, "Create a copy", Color(0xFF475569), Color(0xFFF1F4F9), onClick = onDuplicate),
            DropdownCardAction("Share", Icons.Outlined.Share, "Grant user access", Color(0xFF2557D6), Color(0xFFEEF3FD), onClick = onShare),
            DropdownCardAction("Move to Trash", Icons.Outlined.DeleteOutline, "Recoverable in Trash", isDestructive = true, dividerBefore = true, onClick = onDelete),
        ),
    )
}

@Composable
private fun FileEditDialogs(
    renameTarget: FileDto?,
    shareTarget: Pair<String, String>?,
    onDismissRename: () -> Unit,
    onConfirmRename: (FileDto, String) -> Unit,
    onDismissShare: () -> Unit,
    onConfirmShare: (String, String, String, String) -> Unit,
) {
    renameTarget?.let { target ->
        var newName by remember(target.id) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = onDismissRename,
            shape = RoundedCornerShape(8.dp),
            containerColor = ClientColors.Card,
            titleContentColor = ClientColors.Ink,
            textContentColor = ClientColors.Ink,
            title = { Text("Rename File") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    singleLine = true,
                    shape = ClientControlShape,
                    colors = clientTextFieldColors(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (newName.isNotBlank()) onConfirmRename(target, newName.trim())
                }) { Text("Rename", color = ClientColors.Action, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = onDismissRename) { Text("Cancel", color = ClientColors.TextSecondary) }
            },
        )
    }

    shareTarget?.let { (itemType, itemId) ->
        var recipient by remember(itemId) { mutableStateOf("") }
        var permission by remember(itemId) { mutableStateOf("read") }
        AlertDialog(
            onDismissRequest = onDismissShare,
            shape = RoundedCornerShape(8.dp),
            containerColor = ClientColors.Card,
            titleContentColor = ClientColors.Ink,
            textContentColor = ClientColors.Ink,
            title = { Text("Share ${itemType.replaceFirstChar { it.uppercase() }}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = recipient,
                        onValueChange = { recipient = it },
                        label = { Text("Recipient username") },
                        singleLine = true,
                        shape = ClientControlShape,
                        colors = clientTextFieldColors(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("read" to "Read Only", "write" to "Editor").forEach { (id, label) ->
                            FilterChip(
                                selected = permission == id,
                                onClick = { permission = id },
                                label = { Text(label) },
                                shape = ClientChipShape,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (recipient.isNotBlank()) onConfirmShare(itemType, itemId, recipient.trim(), permission)
                }) { Text("Share", color = ClientColors.Action, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = onDismissShare) { Text("Cancel", color = ClientColors.TextSecondary) }
            },
        )
    }
}

// ============================== TRANSFERS ==============================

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
            .background(ClientCanvasBrush)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ClientPageTitle("Transfers (${transfers.size})")
            if (transfers.any { it.status in listOf("completed", "cancelled") }) {
                TextButton(onClick = onClearCompleted) {
                    Text("Clear done", color = ClientColors.Action, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        if (transfers.isEmpty()) {
            ClientPanel {
                ClientEmptyState(
                    icon = Icons.Outlined.SwapVert,
                    title = "No transfers",
                    subtitle = "Uploads and downloads will show live progress here.",
                )
            }
        } else {
            transfers.forEach { t ->
                val isUpload = t.direction.equals("upload", true)
                val pct = if (t.totalBytes > 0) (t.transferredBytes.toFloat() / t.totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
                val speed = TransferSpeedTracker.speedsBytesPerSec[t.localId] ?: 0L
                ClientPanel(padding = 12.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isUpload) ClientColors.ActionSoft else ClientColors.AccentSoft),
                            contentAlignment = Alignment.Center,
                        ) {
                            ClientDirectionIcon(
                                upload = isUpload,
                                active = t.status in listOf("queued", "in_progress"),
                                tint = if (isUpload) ClientColors.Action else ClientColors.Accent,
                                size = 18.dp,
                            )
                        }
                        Column(Modifier.weight(1f)) {
                            Text(t.filename, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = ClientColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${t.direction.replaceFirstChar { it.uppercase() }} · ${formatBytes(t.transferredBytes)} / ${formatBytes(t.totalBytes)}" +
                                    if (speed > 0L) " · ${formatBytes(speed)}/s" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = ClientColors.TextSecondary,
                            )
                        }
                        ClientBadge(
                            label = t.status.replaceFirstChar { it.uppercase() },
                            tone = when (t.status) {
                                "completed" -> BadgeTone.SUCCESS
                                "failed" -> BadgeTone.DANGER
                                "paused" -> BadgeTone.WARNING
                                else -> BadgeTone.INFO
                            },
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    ClientSlimBar(pct, color = if (isUpload) ClientColors.Action else ClientColors.Accent)
                    if (t.status in listOf("queued", "in_progress", "paused", "failed")) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            if (t.status in listOf("queued", "in_progress")) {
                                TextButton(onClick = { onPause(t.localId) }) { Text("Pause", color = ClientColors.TextSecondary) }
                            } else {
                                TextButton(onClick = { onResumeOrRetry(t.localId) }) { Text("Resume", color = ClientColors.Action) }
                            }
                            TextButton(onClick = { onCancel(t.localId) }) { Text("Cancel", color = ClientColors.Danger) }
                        }
                    }
                }
            }
        }
    }
}

// ============================== 5. PROFILE ==============================

@Composable
fun ProfileScreen(
    state: ClientUiState,
    onChangePassword: (String, String) -> Unit,
    onRevokeSession: (String) -> Unit,
    onClearCache: () -> Unit,
    onOpenTransfers: () -> Unit,
    onOpenWebApp: () -> Unit = {},
    onSignOut: () -> Unit,
    onNotificationsOpened: () -> Unit = {},
) {
    var currentPwd by remember { mutableStateOf("") }
    var newPwd by remember { mutableStateOf("") }
    var showCurrentPwd by remember { mutableStateOf(false) }
    var showNewPwd by remember { mutableStateOf(false) }
    var showPasswordSection by remember { mutableStateOf(false) }
    var showWebAccessSection by remember { mutableStateOf(false) }
    var showDevicesSection by remember { mutableStateOf(false) }
    var showNotificationsSection by remember { mutableStateOf(false) }
    var showAppearanceSection by remember { mutableStateOf(false) }
    val themeContext = androidx.compose.ui.platform.LocalContext.current
    val themeMode = PocketThemeState.mode

    val u = state.user
    val displayName = (u?.displayName?.ifBlank { u.username } ?: "PocketNode User").replaceFirstChar { it.uppercase() }
    val initials = displayName.take(2).uppercase()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ClientCanvasBrush)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ClientPageTitle("Profile")
            IconButton(onClick = { showPasswordSection = !showPasswordSection }, modifier = Modifier.size(48.dp)) {
                ClientExpandCollapseIcon(
                    expanded = showPasswordSection,
                    collapsedIcon = Icons.Outlined.KeyboardArrowDown,
                    tint = ClientColors.Ink,
                    modifier = Modifier.size(24.dp),
                )
            }
        }

        // User identity row matching mockup
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(ClientColors.Action),
                contentAlignment = Alignment.Center,
            ) {
                Text(initials, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 19.sp)
            }
            Column(Modifier.weight(1f)) {
                Text(displayName, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = ClientColors.Ink)
                Text(u?.email?.ifBlank { "@${u.username}" } ?: "@user", style = MaterialTheme.typography.bodySmall, color = ClientColors.TextSecondary)
                Text(
                    "${u?.role?.replaceFirstChar { it.uppercase() } ?: "Member"} · PocketNode Private Cloud",
                    fontSize = 11.sp,
                    color = ClientColors.Action,
                    fontWeight = FontWeight.Medium,
                )
            }
        }

        // Quota Allocation card matching mockup
        ClientPanel(padding = 14.dp) {
            Text("Quota Allocation", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = ClientColors.Ink)
            Spacer(Modifier.height(10.dp))
            ClientSegmentedStorageBar(
                usedBytes = u?.usedBytes ?: 0L,
                totalBytes = u?.quotaBytes ?: 0L,
            )
            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = onOpenTransfers,
                shape = ClientControlShape,
                colors = clientOutlinedButtonColors(),
                border = androidx.compose.foundation.BorderStroke(1.dp, ClientColors.Border),
                modifier = Modifier.fillMaxWidth().height(38.dp),
            ) {
                Text("Open Transfer Queue", color = ClientColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        // Grouped settings menu matching mockup
        ClientPanel(padding = 0.dp) {
            ProfileMenuRow(Icons.Outlined.CloudDone, "Server & Connection", if (state.serverOnline) "Connected" else "Offline") { }
            HorizontalDivider(thickness = 1.dp, color = ClientColors.Divider)
            val baseUrl = state.serverUrl.trimEnd('/')
            if (baseUrl.isNotBlank()) {
                val ctx = androidx.compose.ui.platform.LocalContext.current
                val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
                val openUrl: (String) -> Unit = { target ->
                    runCatching {
                        ctx.startActivity(
                            android.content.Intent(
                                android.content.Intent.ACTION_VIEW,
                                android.net.Uri.parse(target),
                            )
                        )
                    }
                }
                ProfileMenuRow(
                    Icons.Outlined.Language,
                    "Web Access",
                    "Web App · Movies · Quick Msg",
                    expanded = showWebAccessSection,
                ) { showWebAccessSection = !showWebAccessSection }
                AnimatedVisibility(
                    visible = showWebAccessSection,
                    enter = expandVertically(tween(260, easing = FastOutSlowInEasing)) + fadeIn(tween(200)),
                    exit = shrinkVertically(tween(180)) + fadeOut(tween(140)),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(ClientColors.Background)
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ClientUrlBox(
                            label = "Web App",
                            url = baseUrl,
                            onOpen = openUrl,
                            onCopy = { clipboard.setText(androidx.compose.ui.text.AnnotatedString(it)) },
                        )
                        ClientUrlBox(
                            label = "Movies",
                            url = "$baseUrl/movies",
                            onOpen = openUrl,
                            onCopy = { clipboard.setText(androidx.compose.ui.text.AnnotatedString(it)) },
                        )
                        ClientUrlBox(
                            label = "Quick Msg",
                            url = "$baseUrl/msg",
                            onOpen = openUrl,
                            onCopy = { clipboard.setText(androidx.compose.ui.text.AnnotatedString(it)) },
                        )
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = ClientColors.Divider)
            }
            ProfileMenuRow(Icons.Outlined.Lock, "Change Password", "Update account credentials", expanded = showPasswordSection) {
                showPasswordSection = !showPasswordSection
            }
            AnimatedVisibility(
                visible = showPasswordSection,
                enter = expandVertically(tween(280, easing = FastOutSlowInEasing)) + fadeIn(tween(220)),
                exit = shrinkVertically(tween(200)) + fadeOut(tween(160)),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(ClientColors.Background)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = currentPwd,
                        onValueChange = { currentPwd = it },
                        label = { Text("Current Password") },
                        visualTransformation = if (showCurrentPwd) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showCurrentPwd = !showCurrentPwd }, modifier = Modifier.size(38.dp)) {
                                Icon(
                                    imageVector = if (showCurrentPwd) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                    contentDescription = if (showCurrentPwd) "Hide password" else "Show password",
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                        },
                        singleLine = true,
                        shape = ClientControlShape,
                        colors = clientTextFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = newPwd,
                        onValueChange = { newPwd = it },
                        label = { Text("New Password (min. 8 chars)") },
                        visualTransformation = if (showNewPwd) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showNewPwd = !showNewPwd }, modifier = Modifier.size(38.dp)) {
                                Icon(
                                    imageVector = if (showNewPwd) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                    contentDescription = if (showNewPwd) "Hide password" else "Show password",
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                        },
                        singleLine = true,
                        shape = ClientControlShape,
                        colors = clientTextFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = {
                            onChangePassword(currentPwd, newPwd)
                            currentPwd = ""
                            newPwd = ""
                        },
                        enabled = currentPwd.isNotBlank() && newPwd.length >= 8,
                        shape = ClientControlShape,
                        colors = clientPrimaryButtonColors(),
                        modifier = Modifier.fillMaxWidth().height(40.dp),
                    ) {
                        Text("Update Password", color = Color.White, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = ClientColors.Divider)
            ProfileMenuRow(Icons.Outlined.Devices, "Active Sessions", "${state.sessions.size} enrolled", expanded = showDevicesSection) {
                showDevicesSection = !showDevicesSection
            }
            AnimatedVisibility(
                visible = showDevicesSection,
                enter = expandVertically(tween(280, easing = FastOutSlowInEasing)) + fadeIn(tween(220)),
                exit = shrinkVertically(tween(200)) + fadeOut(tween(160)),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(ClientColors.Background)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    state.sessions.forEach { s ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(s.ipAddress ?: "Unknown IP", fontWeight = FontWeight.Medium, fontSize = 13.sp, color = ClientColors.Ink)
                                Text(s.createdAt.take(10) + if (s.revokedAt != null) " · Revoked" else "", fontSize = 11.sp, color = ClientColors.TextMuted)
                            }
                            if (s.revokedAt == null) {
                                TextButton(onClick = { onRevokeSession(s.id) }) {
                                    Text("Revoke", color = ClientColors.Danger, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = ClientColors.Divider)
            ProfileMenuRow(
                Icons.Outlined.Palette,
                "Appearance",
                when (themeMode) {
                    PocketThemeMode.DARK -> "Dark theme"
                    PocketThemeMode.LIGHT -> "Light theme"
                    PocketThemeMode.DEFAULT -> "Default (standard light)"
                },
                expanded = showAppearanceSection,
            ) {
                showAppearanceSection = !showAppearanceSection
            }
            AnimatedVisibility(
                visible = showAppearanceSection,
                enter = expandVertically(tween(280, easing = FastOutSlowInEasing)) + fadeIn(tween(220)),
                exit = shrinkVertically(tween(200)) + fadeOut(tween(160)),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(ClientColors.Background)
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    listOf(
                        Triple(PocketThemeMode.DEFAULT, "Default", "Standard appearance (unchanged)"),
                        Triple(PocketThemeMode.LIGHT, "Light", "Always light"),
                        Triple(PocketThemeMode.DARK, "Dark", "Dark surfaces, bright readable text"),
                    ).forEach { (mode, label, desc) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { savePocketThemeMode(themeContext, mode) }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = themeMode == mode,
                                onClick = { savePocketThemeMode(themeContext, mode) },
                            )
                            Column(Modifier.weight(1f)) {
                                Text(label, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = ClientColors.Ink)
                                Text(desc, style = MaterialTheme.typography.bodySmall, color = ClientColors.TextSecondary)
                            }
                        }
                    }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = ClientColors.Divider)
            ProfileMenuRow(
                Icons.Outlined.Notifications,
                "Notifications",
                if (state.unreadNotifications > 0) "${state.unreadNotifications} new update(s)"
                else "${state.notifications.size} server update(s)",
                expanded = showNotificationsSection,
            ) {
                showNotificationsSection = !showNotificationsSection
                if (showNotificationsSection) onNotificationsOpened()
            }
            AnimatedVisibility(
                visible = showNotificationsSection,
                enter = expandVertically(tween(280, easing = FastOutSlowInEasing)) + fadeIn(tween(220)),
                exit = shrinkVertically(tween(200)) + fadeOut(tween(160)),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(ClientColors.Background)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (state.notifications.isEmpty()) {
                        Text(
                            "No notifications yet. Uploads, shares and server updates will appear here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ClientColors.TextMuted,
                        )
                    } else {
                        state.notifications.take(20).forEachIndexed { idx, note ->
                            if (idx > 0) HorizontalDivider(thickness = 1.dp, color = ClientColors.Divider)
                            Column {
                                Text(
                                    note.title,
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = ClientColors.Ink,
                                )
                                Text(
                                    note.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ClientColors.TextSecondary,
                                )
                                Text(
                                    note.createdAt.replace("T", " ").take(16),
                                    fontSize = 11.sp,
                                    color = ClientColors.TextMuted,
                                )
                            }
                        }
                    }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = ClientColors.Divider)
            ProfileMenuRow(Icons.Outlined.Cached, "Sync & Offline Storage", "Cached: ${formatBytes(state.cacheSizeBytes)} · Tap to clear") {
                onClearCache()
            }
            HorizontalDivider(thickness = 1.dp, color = ClientColors.Divider)
            ProfileMenuRow(Icons.Outlined.SwapVert, "Transfer Queue", "Active, paused & completed") {
                onOpenTransfers()
            }
        }

        ClientPanel(padding = 12.dp) {
            val ctxTheme = androidx.compose.ui.platform.LocalContext.current
            val currentTheme by com.pocketnode.core.ui.theme.ThemeManager.mode.collectAsState()
            com.pocketnode.core.ui.theme.ThemeSelectorRow(
                selected = currentTheme,
                onSelect = { com.pocketnode.core.ui.theme.ThemeManager.setMode(ctxTheme, it) },
            )
        }

        // Sign Out button matching mockup
        ClientPanel(padding = 0.dp) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSignOut() }
                    .padding(horizontal = 14.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Outlined.Logout, contentDescription = null, tint = ClientColors.Danger, modifier = Modifier.size(20.dp))
                Text("Sign Out", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = ClientColors.Danger)
            }
        }
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun ClientUrlBox(
    label: String,
    url: String,
    onOpen: (String) -> Unit,
    onCopy: (String) -> Unit,
) {
    var copied by remember(url) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            kotlinx.coroutines.delay(1500L)
            copied = false
        }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ClientControlShape)
            .background(ClientColors.ActionSoft)
            .border(1.dp, ClientColors.Border, ClientControlShape)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(label.uppercase(), fontSize = 9.sp, fontWeight = FontWeight.Bold, color = ClientColors.Action)
        Text(
            url,
            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = ClientColors.Ink,
            softWrap = true,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(ClientColors.Card)
                    .clickable { onOpen(url) }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(Icons.Outlined.OpenInNew, contentDescription = "Open $label", tint = ClientColors.Ink, modifier = Modifier.size(14.dp))
                Text("Open", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = ClientColors.Ink)
            }
            Spacer(Modifier.width(6.dp))
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (copied) ClientColors.SuccessBg else ClientColors.Card)
                    .clickable {
                        onCopy(url)
                        copied = true
                    }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                    contentDescription = if (copied) "Copied" else "Copy $label",
                    tint = if (copied) ClientColors.Success else ClientColors.Action,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    if (copied) "Copied" else "Copy",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (copied) ClientColors.Success else ClientColors.Action,
                )
            }
        }
    }
}

@Composable
private fun ProfileMenuRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    expanded: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, contentDescription = null, tint = ClientColors.TextSecondary, modifier = Modifier.size(20.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium, fontSize = 13.sp), color = ClientColors.Ink)
            Text(subtitle, fontSize = 11.sp, color = ClientColors.TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        ClientChevron(expanded = expanded)
    }
}
