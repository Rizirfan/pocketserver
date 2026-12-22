package com.pocketnode.agent

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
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
import com.pocketnode.agent.service.AgentSupervisorService
import com.pocketnode.agent.ui.*
import com.pocketnode.core.ui.components.PocketSnackbarHost
import com.pocketnode.core.ui.theme.PocketNodeTheme

private enum class AgentTab(
    val label: String,
    val icon: ImageVector,
    val filledIcon: ImageVector,
) {
    DASHBOARD("Home", Icons.Outlined.Dashboard, Icons.Filled.Dashboard),
    SERVER("Server", Icons.Outlined.Dns, Icons.Filled.Dns),
    NETWORK("Network", Icons.Outlined.Hub, Icons.Filled.Hub),
    STORAGE("Storage", Icons.Outlined.Storage, Icons.Filled.Storage),
    FILES("Files", Icons.Outlined.Folder, Icons.Filled.Folder),
    MORE("More", Icons.Outlined.Tune, Icons.Filled.Tune),
}

class MainActivity : ComponentActivity() {
    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { }

    fun requestTermuxPermission() {
        // The embedded NAS server needs no Termux permission anymore; we only
        // ask for notifications (foreground-service status). Kept name for
        // call-site compatibility.
        val perms = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
        if (perms.isNotEmpty()) permissionLauncher.launch(perms)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestTermuxPermission()

        setContent {
            PocketNodeTheme {
                PocketNodeAgentApp(onRequestPermissions = ::requestTermuxPermission)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PocketNodeAgentApp(
    onRequestPermissions: () -> Unit = {},
    vm: AgentViewModel = viewModel(),
) {
    val state by vm.ui.collectAsState()
    val supervisor by AgentSupervisorService.state.collectAsState()
    var currentTab by remember { mutableStateOf(AgentTab.DASHBOARD) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.feedbackMessage, state.errorMessage) {
        val msg = state.errorMessage ?: state.feedbackMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            vm.clearMessages()
        }
    }

    if (!state.isSignedIn) {
        AgentAuthScreen(
            state = state,
            onServerUrlChange = vm::updateServerUrl,
            onCheckServer = vm::checkServerSetup,
            onServerAction = vm::controlServerBeforeLogin,
            onRequestTermuxPermission = {
                onRequestPermissions()
                vm.refreshLocalState()
            },
            onBootstrap = vm::bootstrapOwner,
            onSignIn = vm::signIn,
        )
        return
    }

    Scaffold(
        containerColor = AgentColors.Background,
        snackbarHost = { PocketSnackbarHost(snackbarHostState) },
        topBar = {
            Column(modifier = Modifier.fillMaxWidth()) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = AgentColors.Background,
                        scrolledContainerColor = AgentColors.Background,
                        titleContentColor = AgentColors.Ink,
                    ),
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_nas_agent),
                                contentDescription = "PocketNode Agent",
                                tint = Color.Unspecified,
                                modifier = Modifier.size(28.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(
                                    "PocketNode Agent",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = AgentColors.Ink,
                                )
                                Text(
                                    "${state.currentUsername} • " + if (supervisor.backendReachable) "NAS Online" else "NAS Offline",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = AgentColors.TextSecondary,
                                )
                            }
                        }
                    },
                )
                if (!supervisor.backendReachable) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(AgentColors.WarningBg)
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(androidx.compose.foundation.shape.CircleShape)
                                .background(AgentColors.Warning),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "NAS server offline",
                            style = MaterialTheme.typography.labelMedium,
                            color = AgentColors.Warning,
                        )
                    }
                }
            }
        },
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AgentColors.Card),
            ) {
                HorizontalDivider(thickness = 1.dp, color = AgentColors.Border)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AgentTab.entries.forEach { tab ->
                        val selected = currentTab == tab
                        // Active tab: solid primary-blue filled icon + label, no pill.
                        val fg = if (selected) AgentColors.Action else AgentColors.TextSecondary
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { currentTab = tab }
                                .padding(vertical = 6.dp, horizontal = 2.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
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
                .background(AgentColors.Background)
                .padding(padding),
        ) {
            when (currentTab) {
                AgentTab.DASHBOARD -> DashboardScreen(state, supervisor, onRefresh = vm::refreshAll)
                AgentTab.SERVER -> ServerScreen(
                    state = state,
                    supervisor = supervisor,
                    onServerAction = vm::controlServer,
                    onHealthCheck = vm::refreshAll,
                    onToggleAutoRestart = vm::setAutoRestart,
                    onToggleBootStart = vm::setAutoStartOnBoot,
                    onSavePort = vm::setPort,
                )
                AgentTab.NETWORK -> NetworkScreen(
                    state = state,
                    onRefreshNetwork = vm::refreshAll,
                    onRunDiagnostics = vm::runDiagnostics,
                    onGenerateQr = vm::generateQrPairing,
                    onSaveMagicDns = vm::setMagicDns,
                    onRevokeDevice = vm::revokeDevice,
                )
                AgentTab.STORAGE -> StorageScreen(
                    state = state,
                    onRefresh = vm::refreshAll,
                    onCreateBackup = vm::createBackup,
                    onSaveSetting = vm::saveSetting,
                )
                AgentTab.FILES -> RootFilesScreen(
                    state = state,
                    onBrowse = vm::browseRoot,
                    onUp = vm::rootGoUp,
                    onMkdir = vm::rootMkdir,
                    onRename = vm::rootRename,
                    onDelete = vm::rootDelete,
                    onOpenFile = vm::rootOpenFile,
                    onClearDownload = vm::clearRootDownload,
                )
                AgentTab.MORE -> MoreScreen(
                    state = state,
                    onCreateUser = vm::createUser,
                    onToggleUserActive = vm::toggleUserActive,
                    onUpdateUserQuotaRole = vm::updateUserQuotaAndRole,
                    onDeleteUser = vm::deleteUser,
                    onRevokeDevice = vm::revokeDevice,
                    onAuthorizeDevice = vm::authorizeDevice,
                    onSaveSetting = vm::saveSetting,
                    onSignOut = vm::signOut,
                )
            }
        }
    }
}
