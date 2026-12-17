package com.pocketnode.agent

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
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
import com.pocketnode.agent.service.AgentSupervisorService
import com.pocketnode.agent.ui.*
import com.pocketnode.core.ui.theme.PocketColors
import com.pocketnode.core.ui.theme.PocketNodeTheme

private enum class AgentTab(val label: String, val icon: ImageVector) {
    DASHBOARD("Dashboard", Icons.Outlined.Dashboard),
    SERVER("Server", Icons.Outlined.Dns),
    NETWORK("Network", Icons.Outlined.Hub),
    STORAGE("Storage", Icons.Outlined.Storage),
    MORE("More", Icons.Outlined.Tune),
}

class MainActivity : ComponentActivity() {
    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { }

    fun requestTermuxPermission() {
        val perms = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
            add("com.termux.permission.RUN_COMMAND")
        }.toTypedArray()
        permissionLauncher.launch(perms)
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
        containerColor = PocketColors.BackgroundGrey,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = PocketColors.SurfaceWhite,
                    titleContentColor = PocketColors.InkBlack,
                ),
                title = {
                    Column {
                        Text("PocketNode Agent", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "${state.currentUsername} • ${if (supervisor.backendReachable) "NAS Online" else "NAS Offline"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = PocketColors.TextSecondary,
                        )
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar(containerColor = PocketColors.SurfaceWhite) {
                AgentTab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = currentTab == tab,
                        onClick = { currentTab = tab },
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
            when (currentTab) {
                AgentTab.DASHBOARD -> DashboardScreen(state, supervisor, onRefresh = vm::refreshAll)
                AgentTab.SERVER -> ServerScreen(
                    state = state,
                    supervisor = supervisor,
                    onTermuxAction = vm::triggerTermuxAction,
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
