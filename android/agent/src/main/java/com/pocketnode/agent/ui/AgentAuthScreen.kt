package com.pocketnode.agent.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketnode.agent.service.TermuxBridge
import com.pocketnode.core.ui.components.BadgeTone
import com.pocketnode.core.ui.components.FlatPanel
import com.pocketnode.core.ui.components.StatusBadge
import com.pocketnode.core.ui.theme.PocketColors

private const val TERMUX_SETUP_CMD =
    "pkg update -y && pkg install -y git python sqlite openssl curl rust build-essential pkg-config && termux-setup-storage && git clone https://github.com/Rizirfan/pocketserver.git ~/pocketserver && cd ~/pocketserver && bash termux/install_pocketnode_termux.sh"

@Composable
fun AgentAuthScreen(
    state: AgentUiState,
    onServerUrlChange: (String) -> Unit,
    onCheckServer: () -> Unit,
    onServerAction: (TermuxBridge.AllowedAction) -> Unit,
    onRequestTermuxPermission: () -> Unit,
    onBootstrap: (String, String, String) -> Unit,
    onSignIn: (String, String) -> Unit,
) {
    val context = LocalContext.current
    var serverInput by remember(state.serverUrl) { mutableStateOf(state.serverUrl) }
    var username by remember { mutableStateOf("") }
    LaunchedEffect(state.needsBootstrap) {
        if (state.needsBootstrap && username.isBlank()) {
            username = "owner"
        }
    }
    var displayName by remember { mutableStateOf("NAS Owner") }
    var password by remember { mutableStateOf("") }
    var showSetupHelp by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(PocketColors.BackgroundGrey)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Spacer(Modifier.height(8.dp))
        Text("PocketNode Agent", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Start and manage your Oppo NAS server directly from this app.",
            style = MaterialTheme.typography.bodySmall,
            color = PocketColors.TextSecondary,
        )

        FlatPanel {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Local NAS Server", style = MaterialTheme.typography.titleMedium)
                StatusBadge(
                    label = when {
                        state.startingServer -> "Starting..."
                        state.serverReachable -> "Online"
                        else -> "Offline"
                    },
                    tone = when {
                        state.startingServer -> BadgeTone.INFO
                        state.serverReachable -> BadgeTone.SUCCESS
                        else -> BadgeTone.DANGER
                    },
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = when {
                    !state.termuxInstalled -> "Termux is not installed on this device."
                    !state.termuxPermissionGranted -> "Termux RUN_COMMAND permission is required to start the server."
                    else -> "Termux bridge ready (port ${state.configuredPort})."
                },
                style = MaterialTheme.typography.bodySmall,
                color = PocketColors.TextSecondary,
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = { onServerAction(TermuxBridge.AllowedAction.START) },
                    enabled = !state.startingServer,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(if (state.startingServer) "Starting..." else "Start Server")
                }
                OutlinedButton(
                    onClick = { onServerAction(TermuxBridge.AllowedAction.RESTART) },
                    enabled = !state.startingServer,
                ) {
                    Text("Restart")
                }
                OutlinedButton(
                    onClick = { onServerAction(TermuxBridge.AllowedAction.STOP) },
                    enabled = !state.startingServer,
                ) {
                    Text("Stop", color = PocketColors.StatusDanger)
                }
            }

            if (state.termuxInstalled && !state.termuxPermissionGranted) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onRequestTermuxPermission,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Grant Termux RUN_COMMAND Permission")
                }
            }

            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                TextButton(onClick = { showSetupHelp = !showSetupHelp }) {
                    Text(if (showSetupHelp) "Hide Termux Setup" else "First-Time Termux Setup")
                }
                if (state.termuxInstalled) {
                    TextButton(
                        onClick = {
                            context.packageManager.getLaunchIntentForPackage("com.termux")?.let {
                                runCatching { context.startActivity(it) }
                            }
                        }
                    ) {
                        Text("Open Termux")
                    }
                } else {
                    TextButton(
                        onClick = {
                            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                data = Uri.parse("package:${context.packageName}")
                            }
                            runCatching { context.startActivity(intent) }
                        }
                    ) {
                        Text("App Info")
                    }
                }
            }

            if (showSetupHelp) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(PocketColors.SurfaceMuted)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "Run this once inside Termux so the Agent can start/stop the backend:",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        TERMUX_SETUP_CMD,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                    )
                    OutlinedButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("PocketNode Termux Setup", TERMUX_SETUP_CMD))
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Copy Termux Setup Command")
                    }
                }
            }
        }

        FlatPanel {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Backend Endpoint", style = MaterialTheme.typography.titleMedium)
                StatusBadge(
                    label = when {
                        state.checkingServer -> "Checking"
                        !state.serverReachable -> "Disconnected"
                        state.needsBootstrap -> "Setup Required"
                        else -> "Ready"
                    },
                    tone = when {
                        !state.serverReachable -> BadgeTone.DANGER
                        state.needsBootstrap -> BadgeTone.WARNING
                        else -> BadgeTone.SUCCESS
                    },
                )
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = serverInput,
                onValueChange = {
                    serverInput = it
                    onServerUrlChange(it)
                },
                label = { Text("Server URL (e.g. http://127.0.0.1:8443)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = onCheckServer,
                enabled = !state.checkingServer && !state.startingServer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Check Connection")
            }
        }

        if (!state.feedbackMessage.isNullOrBlank()) {
            Text(
                text = state.feedbackMessage,
                color = PocketColors.PrimaryBlue,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (!state.errorMessage.isNullOrBlank()) {
            Text(
                text = state.errorMessage,
                color = PocketColors.StatusDanger,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        FlatPanel {
            Text(
                text = if (state.needsBootstrap) "Initialize Owner Account" else "Administrator Sign In",
                style = MaterialTheme.typography.titleMedium,
            )
            if (!state.serverReachable) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "Start the NAS server above before signing in.",
                    style = MaterialTheme.typography.bodySmall,
                    color = PocketColors.TextMuted,
                )
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = username,
                onValueChange = { username = it },
                label = { Text("Username") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            if (state.needsBootstrap) {
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text("Display Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Password (min 8 chars)") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = {
                    if (state.needsBootstrap) onBootstrap(username, password, displayName)
                    else onSignIn(username, password)
                },
                enabled = state.serverReachable && !state.busy && username.isNotBlank() && password.length >= 8,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = if (state.busy) "Working..." else if (state.needsBootstrap) "Create Owner & Start Agent" else "Sign In",
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}
