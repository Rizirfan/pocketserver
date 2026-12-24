package com.pocketnode.client

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketnode.client.ui.*
import com.pocketnode.core.ui.components.PocketSnackbarHost
import com.pocketnode.core.ui.theme.PocketNodeTheme
import com.pocketnode.core.ui.theme.PocketThemeState
import com.pocketnode.core.ui.theme.loadPocketThemeMode

/** Order used to pick the slide direction for tab/transfers transitions. */
private fun clientScreenIndex(key: String): Int =
    if (key == "TRANSFERS") ClientTab.entries.size else ClientTab.valueOf(key).ordinal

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
        PocketThemeState.setMode(loadPocketThemeMode(this))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        com.pocketnode.core.ui.theme.ThemeManager.init(this)
        setContent {
            val themeMode by com.pocketnode.core.ui.theme.ThemeManager.mode.collectAsState()
            PocketNodeTheme(mode = themeMode) {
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
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                vm.onAppResumed()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var currentTab by remember { mutableStateOf(ClientTab.HOME) }
    var showTransfersScreen by remember { mutableStateOf(false) }
    var showScanner by remember { mutableStateOf(false) }
    var showWebApp by remember { mutableStateOf(false) }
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
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ClientColors.Card)
                    .statusBarsPadding(),
            ) {
                AnimatedVisibility(
                    visible = showTransfersScreen,
                    enter = expandVertically(tween(260, easing = FastOutSlowInEasing)) + fadeIn(tween(200)),
                    exit = shrinkVertically(tween(200)) + fadeOut(tween(150)),
                ) {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = ClientColors.Card,
                            scrolledContainerColor = ClientColors.Card,
                            titleContentColor = ClientColors.Ink,
                        ),
                        title = {
                            Column {
                                Text("Transfers", style = MaterialTheme.typography.titleMedium, color = ClientColors.Ink)
                                Text("Uploads & downloads", style = MaterialTheme.typography.labelSmall, color = ClientColors.TextSecondary)
                            }
                        },
                        actions = {
                            TextButton(onClick = { showTransfersScreen = false }) {
                                Text("Close", color = ClientColors.Action, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                            }
                        },
                    )
                }
                AnimatedVisibility(
                    visible = !state.serverOnline,
                    enter = expandVertically(tween(240, easing = FastOutSlowInEasing)) + fadeIn(tween(180)),
                    exit = shrinkVertically(tween(180)) + fadeOut(tween(140)),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(ClientColors.WarningBg)
                            .padding(horizontal = 14.dp, vertical = 5.dp),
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
                            "Offline — showing local synced data",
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
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
                    ClientTab.entries.forEach { tab ->
                        val selected = !showTransfersScreen && currentTab == tab
                        val interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                        val fg by animateColorAsState(
                            targetValue = if (selected) ClientColors.Action else ClientColors.TextSecondary,
                            animationSpec = tween(220, easing = FastOutSlowInEasing),
                            label = "navTint_${tab.label}",
                        )
                        val pillWidth by animateDpAsState(
                            targetValue = if (selected) 56.dp else 28.dp,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMedium,
                            ),
                            label = "navPillW_${tab.label}",
                        )
                        val pillAlpha by animateFloatAsState(
                            targetValue = if (selected) 1f else 0f,
                            animationSpec = tween(180, easing = FastOutSlowInEasing),
                            label = "navPillA_${tab.label}",
                        )
                        val iconScale by animateFloatAsState(
                            targetValue = if (selected) 1.06f else 1f,
                            animationSpec = spring(
                                dampingRatio = 0.72f,
                                stiffness = Spring.StiffnessMedium,
                            ),
                            label = "navIconScale_${tab.label}",
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clickable(
                                    interactionSource = interactionSource,
                                    indication = null,
                                ) {
                                    if (showTransfersScreen || currentTab != tab) {
                                        haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                                    }
                                    showTransfersScreen = false
                                    currentTab = tab
                                }
                                .padding(vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(56.dp)
                                    .height(32.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(pillWidth)
                                        .height(32.dp)
                                        .graphicsLayer { alpha = pillAlpha }
                                        .clip(androidx.compose.foundation.shape.CircleShape)
                                        .background(ClientColors.ActionSoft),
                                )
                                Icon(
                                    if (selected) tab.filledIcon else tab.icon,
                                    contentDescription = tab.label,
                                    tint = fg,
                                    modifier = Modifier.size(22.dp).graphicsLayer {
                                        scaleX = iconScale; scaleY = iconScale
                                    },
                                )
                            }
                            Spacer(Modifier.height(3.dp))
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
            AnimatedContent(
                targetState = if (showTransfersScreen) "TRANSFERS" else currentTab.name,
                transitionSpec = {
                    val dir = when {
                        clientScreenIndex(targetState) > clientScreenIndex(initialState) -> 1
                        clientScreenIndex(targetState) < clientScreenIndex(initialState) -> -1
                        else -> 0
                    }
                    (fadeIn(tween(260)) + slideInHorizontally(tween(320, easing = FastOutSlowInEasing)) { it / 4 * dir })
                        .togetherWith(fadeOut(tween(170)) + slideOutHorizontally(tween(240)) { -it / 4 * dir })
                },
                modifier = Modifier.fillMaxSize(),
                label = "clientScreenTransition",
            ) { screen ->
            if (screen == "TRANSFERS") {
                TransfersPanel(
                    transfers = transfers,
                    onPause = vm::pauseTransfer,
                    onResumeOrRetry = vm::resumeOrRetryTransfer,
                    onCancel = vm::cancelTransfer,
                    onClearCompleted = vm::clearCompletedTransfers,
                )
            } else {
                when (ClientTab.valueOf(screen)) {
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
                        onUploadFiles = { multiFilePicker.launch(arrayOf("*/*")) },
                        onDownloadFile = vm::enqueueDownload,
                        onToggleStar = vm::toggleStar,
                        onRenameFile = vm::renameFile,
                        onCopyFile = vm::copyFile,
                        onDeleteFile = vm::deleteFile,
                        onShareItem = vm::createShare,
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
                        onDownloadFile = vm::enqueueDownload,
                        onToggleStar = vm::toggleStar,
                        onRenameFile = vm::renameFile,
                        onCopyFile = vm::copyFile,
                        onDeleteFile = vm::deleteFile,
                        onShareItem = vm::createShare,
                    )
                    ClientTab.PROFILE -> ProfileScreen(
                        state = state,
                        onChangePassword = vm::changePassword,
                        onRevokeSession = vm::revokeSession,
                        onClearCache = vm::clearLocalCache,
                        onOpenTransfers = { showTransfersScreen = true },
                        onOpenWebApp = { showWebApp = true },
                        onSignOut = vm::signOut,
                        onNotificationsOpened = vm::markNotificationsRead,
                    )
                }
            }
            } // AnimatedContent
        }
    }

    if (showWebApp) {
        com.pocketnode.client.ui.ClientWebAppScreen(
            serverUrl = state.serverUrl,
            onBack = { showWebApp = false },
        )
    }

    if (showScanner) {
        AlertDialog(
            onDismissRequest = { showScanner = false },
            shape = RoundedCornerShape(8.dp),
            containerColor = ClientColors.Card,
            titleContentColor = ClientColors.Ink,
            textContentColor = ClientColors.Ink,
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
            mediaUrl = vm.mediaUrlFor(previewTarget.id, inline = true),
            imageLoader = vm.imageLoader,
            okHttpClient = vm.okHttpClient,
            onDownload = { vm.enqueueDownload(previewTarget) },
            onDismiss = vm::closePreview,
            onNoExternalHandler = { vm.showErrorMessage("No default app found for this file type") },
        )
    }
}
