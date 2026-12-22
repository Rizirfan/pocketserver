package com.pocketnode.agent.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.pocketnode.agent.server.NasServerAction
import com.pocketnode.core.ui.components.BadgeTone

/**
 * Pre-login Agent screen. The NAS server is embedded in this app, so
 * Start/Stop/Restart work directly here — no Termux needed.
 */
@Composable
fun AgentAuthScreen(
    state: AgentUiState,
    onServerUrlChange: (String) -> Unit,
    onCheckServer: () -> Unit,
    onServerAction: (NasServerAction) -> Unit,
    onRequestTermuxPermission: () -> Unit = {},
    onBootstrap: (String, String, String) -> Unit,
    onSignIn: (String, String) -> Unit,
) {
    var serverInput by remember(state.serverUrl) { mutableStateOf(state.serverUrl) }
    var username by remember { mutableStateOf("") }
    LaunchedEffect(state.needsBootstrap) {
        if (state.needsBootstrap && username.isBlank()) {
            username = "owner"
        }
    }
    var displayName by remember { mutableStateOf("NAS Owner") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AgentColors.Background)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Spacer(Modifier.height(8.dp))
        Text("PocketNode Agent", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Your old phone becomes the NAS server. Connect it to Wi-Fi, start the server, " +
                "then share its QR/URL — other phones open it in the PocketNode User app. No Termux, no Tailscale needed.",
            style = MaterialTheme.typography.bodySmall,
            color = AgentColors.TextSecondary,
        )

        AgentPanel {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Built-in NAS Server", style = MaterialTheme.typography.titleMedium)
                AgentBadge(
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
                text = "Runs inside PocketNode Agent on port ${state.configuredPort}. " +
                    (state.connectUrl?.let { "Users connect at $it (same Wi-Fi)." } ?: "Connect this phone to Wi-Fi first."),
                style = MaterialTheme.typography.bodySmall,
                color = AgentColors.TextSecondary,
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = { onServerAction(NasServerAction.START) },
                    enabled = !state.startingServer,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(if (state.startingServer) "Starting..." else "Start Server")
                }
                OutlinedButton(
                    onClick = { onServerAction(NasServerAction.RESTART) },
                    enabled = !state.startingServer,
                ) {
                    Text("Restart")
                }
                OutlinedButton(
                    onClick = { onServerAction(NasServerAction.STOP) },
                    enabled = !state.startingServer,
                ) {
                    Text("Stop", color = AgentColors.Danger)
                }
            }
        }

        AgentPanel {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Backend Endpoint (this phone)", style = MaterialTheme.typography.titleMedium)
                AgentBadge(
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
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Uri,
                ),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = onCheckServer,
                enabled = !state.checkingServer && !state.startingServer,
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.fillMaxWidth().height(40.dp),
            ) {
                Text("Check Connection")
            }
        }

        if (!state.feedbackMessage.isNullOrBlank()) {
            Text(
                text = state.feedbackMessage,
                color = AgentColors.Action,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (!state.errorMessage.isNullOrBlank()) {
            Text(
                text = state.errorMessage,
                color = AgentColors.Danger,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        AgentPanel {
            Text(
                text = if (state.needsBootstrap) "Initialize Owner Account" else "Administrator Sign In",
                style = MaterialTheme.typography.titleMedium,
            )
            if (!state.serverReachable) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "Start the NAS server above before signing in.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AgentColors.TextMuted,
                )
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = username,
                onValueChange = { username = it },
                label = { Text("Username") },
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                ),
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
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Password,
                ),
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = { com.pocketnode.core.ui.components.PasswordEyeToggle(visible = showPassword, onToggle = { showPassword = !showPassword }) },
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
                shape = AgentControlShape,
                colors = agentPrimaryButtonColors(),
                modifier = Modifier.fillMaxWidth().height(40.dp),
            ) {
                Text(
                    text = if (state.busy) "Working..." else if (state.needsBootstrap) "Create Owner & Start Agent" else "Sign In",
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}
