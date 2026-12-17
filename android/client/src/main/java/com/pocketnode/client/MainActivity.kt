package com.pocketnode.client

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketnode.client.ui.*
import com.pocketnode.core.ui.theme.PocketColors
import com.pocketnode.core.ui.theme.PocketNodeTheme

private enum class ClientTab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Outlined.Home),
    FILES("Files", Icons.Outlined.Folder),
    SHARED("Shared", Icons.Outlined.FolderShared),
    RECENT("Recent", Icons.Outlined.Schedule),
    PROFILE("Profile", Icons.Outlined.Person),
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
        containerColor = PocketColors.BackgroundGrey,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = PocketColors.SurfaceWhite),
                title = {
                    Text(
                        if (showTransfersScreen) "Transfers" else "PocketNode",
                        style = MaterialTheme.typography.titleMedium,
                    )
                },
                actions = {
                    if (showTransfersScreen) {
                        TextButton(onClick = { showTransfersScreen = false }) { Text("Close") }
                    } else {
                        IconButton(onClick = { showTransfersScreen = true }) {
                            Icon(Icons.Outlined.SwapVert, contentDescription = "Transfers")
                        }
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar(containerColor = PocketColors.SurfaceWhite) {
                ClientTab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = !showTransfersScreen && currentTab == tab,
                        onClick = {
                            showTransfersScreen = false
                            currentTab = tab
                        },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = PocketColors.PrimaryBlue,
                            selectedTextColor = PocketColors.PrimaryBlue,
                            indicatorColor = PocketColors.PrimaryBlueSoft,
                        ),
                    )
                }
            }
        },
    ) { padding ->
        Box(modifier = Modifier.padding(padding)) {
            if (showTransfersScreen) {
                TransfersPanel(
                    transfers = transfers,
                    onPause = vm::pauseTransfer,
                    onResumeOrRetry = vm::resumeOrRetryTransfer,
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
                    )
                    ClientTab.RECENT -> RecentScreen(
                        state = state,
                        onSelectMode = vm::loadRecent,
                        onOpenFile = vm::openPreview,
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
