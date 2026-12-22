package com.pocketnode.client

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketnode.client.ui.*
import com.pocketnode.core.ui.components.PocketSnackbarHost
import com.pocketnode.core.ui.theme.PocketNodeTheme

private enum class ClientTab(
    val label: String,
    val icon: ImageVector,
    val filledIcon: ImageVector,
) {
    HOME("Home", Icons.Outlined.Home, Icons.Filled.Home),
    FILES("Files", Icons.Outlined.Folder, Icons.Filled.Folder),
    SHARED("Shared", Icons.Outlined.FolderShared, Icons.Filled.FolderShared),
    RECENT("Recent", Icons.Outlined.Schedule, Icons.Filled.History),
    PROFILE("Profile", Icons.Outlined.Person, Icons.Filled.Person),
}

class MainActivity : ComponentActivity() {
    private val notifPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        setContent {
            PocketNodeTheme {
                PocketNodeClientApp()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PocketNodeClientApp(vm: ClientViewModel = viewModel()) {
    val state by vm.ui.collectAsState()
    val transfers by vm.transfers.collectAsState()
    var currentTab by remember { mutableStateOf(ClientTab.HOME) }
    var showTransfersScreen by remember { mutableStateOf(false) }
    var showScanner by remember { mutableStateOf(false) }
    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) showScanner = true }
    val snackbarHostState = remember { SnackbarHostState() }

    val multiFilePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris -> vm.uploadUris(uris) }

    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri -> if (uri != null) vm.uploadFolderTree(uri) }

    LaunchedEffect(state.feedbackMessage, state.errorMessage) {
        val msg = state.errorMessage ?: state.feedbackMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            vm.clearMessages()
        }
    }

    if (!state.isSignedIn) {
        ClientAuthScreen(
            state = state,
            onServerUrlChange = vm::updateServerUrl,
            onSignIn = vm::signIn,
            onQrPair = vm::signInWithQrPayload,
        )
        return
    }

    Scaffold(
        containerColor = ClientColors.Background,
        snackbarHost = { PocketSnackbarHost(snackbarHostState) },
        topBar = {
            Column(modifier = Modifier.fillMaxWidth()) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = ClientColors.Background,
                        scrolledContainerColor = ClientColors.Background,
                        titleContentColor = ClientColors.Ink,
                    ),
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_nas_user),
                                contentDescription = "PocketNode",
                                tint = Color.Unspecified,
                                modifier = Modifier.size(24.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(
                                    if (showTransfersScreen) "Transfers" else "PocketNode",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = ClientColors.Ink,
                                )
                                Text(
                                    if (showTransfersScreen) "Uploads & downloads"
                                    else if (state.serverOnline) "Private cloud · Connected" else "Private cloud · Offline",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ClientColors.TextSecondary,
                                )
                            }
                        }
                    },
                    actions = {
                        if (showTransfersScreen) {
                            TextButton(onClick = { showTransfersScreen = false }) {
                                Text("Close", color = ClientColors.Action, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                            }
                        } else {
                            if (currentTab == ClientTab.PROFILE) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(androidx.compose.foundation.shape.CircleShape)
                                        .background(ClientColors.Border),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        (state.user?.username?.firstOrNull()?.uppercase() ?: "P"),
                                        color = ClientColors.Ink,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                    )
                                }
                                Spacer(Modifier.width(4.dp))
                            }
                            IconButton(onClick = { showTransfersScreen = true }) {
                                Icon(Icons.Outlined.SwapVert, contentDescription = "Transfers", tint = ClientColors.Ink)
                            }
                        }
                    },
                )
                if (!state.serverOnline) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(ClientColors.WarningBg)
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(androidx.compose.foundation.shape.CircleShape)
                                .background(ClientColors.Warning),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Offline (Local Sync Only)",
                            style = MaterialTheme.typography.labelMedium,
                            color = ClientColors.Warning,
                        )
                    }
                }
            }
        },
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ClientColors.Card),
            ) {
                HorizontalDivider(thickness = 1.dp, color = ClientColors.Border)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ClientTab.entries.forEach { tab ->
                        val selected = !showTransfersScreen && currentTab == tab
                        val fg = if (selected) ClientColors.Action else ClientColors.TextSecondary
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(ClientControlShape)
                                .background(if (selected) ClientColors.ActionSoft else Color.Transparent)
                                .clickable { showTransfersScreen = false; currentTab = tab }
                                .padding(vertical = 6.dp, horizontal = 2.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(if (selected) 20.dp else 0.dp)
                                    .height(2.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(if (selected) ClientColors.Action else Color.Transparent),
                            )
                            Spacer(Modifier.height(3.dp))
                            Icon(
                                if (selected) tab.filledIcon else tab.icon,
                                contentDescription = tab.label,
                                tint = fg,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                tab.label,
                                fontSize = 10.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                color = fg,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.SemiBold
                                    else androidx.compose.ui.text.font.FontWeight.Medium,
                                ),
                            )
                        }
                    }
                }
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(ClientColors.Background)
                .padding(padding),
        ) {
            if (showTransfersScreen) {
                TransfersPanel(
                    transfers = transfers,
                    onPause = vm::pauseTransfer,
                    onResumeOrRetry = vm::resumeOrRetryTransfer,
                    onCancel = vm::cancelTransfer,
                    onClearCompleted = vm::clearCompletedTransfers,
                )
            } else {
                when (currentTab) {
                    ClientTab.HOME -> HomeScreen(
                        state = state,
                        transfers = transfers,
                        onOpenFiles = { currentTab = ClientTab.FILES },
                        onOpenFolder = { id ->
                            vm.loadDirectory(id)
                            currentTab = ClientTab.FILES
                        },
                        onOpenFile = vm::openPreview,
                        onOpenTransfers = { showTransfersScreen = true },
                        onRefresh = vm::refreshAll,
                        onAddDevice = { cameraLauncher.launch(Manifest.permission.CAMERA) },
                    )
                    ClientTab.FILES -> FilesScreen(
                        state = state,
                        onOpenFolder = vm::loadDirectory,
                        onSearch = vm::searchFiles,
                        onToggleSort = vm::toggleSort,
                        onToggleGrid = vm::toggleGridView,
                        onLoadStarred = vm::loadStarred,
                        onLoadTrash = vm::loadTrash,
                        onCreateFolder = vm::createFolder,
                        onUploadFiles = { multiFilePicker.launch(arrayOf("*/*")) },
                        onUploadFolder = { folderPicker.launch(null) },
                        onOpenFile = vm::openPreview,
                        onDownloadFile = vm::enqueueDownload,
                        onToggleStar = vm::toggleStar,
                        onRenameFile = vm::renameFile,
                        onCopyFile = vm::copyFile,
                        onDeleteFile = vm::deleteFile,
                        onRestoreFile = vm::restoreFile,
                        onDeleteFolder = vm::deleteFolder,
                        onToggleSelect = vm::toggleSelection,
                        onDeleteSelected = vm::deleteSelectedFiles,
                        onClearSelection = vm::clearSelection,
                        onShareItem = vm::createShare,
                    )
                    ClientTab.SHARED -> SharedScreen(
                        state = state,
                        onOpenSharedFolder = { id ->
                            vm.loadDirectory(id)
                            currentTab = ClientTab.FILES
                        },
                        onOpenSharedFile = { fileId ->
                            val found = state.files.firstOrNull { it.id == fileId }
                            if (found != null) vm.openPreview(found)
                        },
                        onRevokeShare = vm::revokeShare,
                        onGoToFiles = { currentTab = ClientTab.FILES },
                    )
                    ClientTab.RECENT -> RecentScreen(
                        state = state,
                        onSelectMode = vm::loadRecent,
                        onOpenFile = vm::openPreview,
                        onGoToFiles = { currentTab = ClientTab.FILES },
                    )
                    ClientTab.PROFILE -> ProfileScreen(
                        state = state,
                        onChangePassword = vm::changePassword,
                        onRevokeSession = vm::revokeSession,
                        onClearCache = vm::clearLocalCache,
                        onOpenTransfers = { showTransfersScreen = true },
                        onSignOut = vm::signOut,
                    )
                }
            }
        }
    }

    if (showScanner) {
        AlertDialog(
            onDismissRequest = { showScanner = false },
            shape = RoundedCornerShape(8.dp),
            containerColor = androidx.compose.ui.graphics.Color.White,
            titleContentColor = androidx.compose.ui.graphics.Color.Black,
            textContentColor = androidx.compose.ui.graphics.Color.Black,
            title = { Text("Scan PocketNode QR") },
            text = {
                Column {
                    Box(modifier = Modifier.fillMaxWidth().height(320.dp)) {
                        QrScannerView(onResult = { text ->
                            showScanner = false
                            vm.signInWithQrPayload(text)
                        })
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Point the camera at the QR in the PocketNode Agent app (Network tab) to pair this device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = ClientColors.TextSecondary,
                    )
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showScanner = false }) {
                    Text("Cancel", color = ClientColors.Action)
                }
            },
        )
    }

    state.previewFile?.let { previewTarget ->
        FilePreviewDialog(
            file = previewTarget,
            localFile = state.previewLocalFile,
            loading = state.previewLoading,
            onDownload = { vm.enqueueDownload(previewTarget) },
            onDismiss = vm::closePreview,
        )
    }
}
