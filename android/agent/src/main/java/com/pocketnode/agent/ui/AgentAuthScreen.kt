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
import androidx.compose.ui.Alignment
import com.pocketnode.core.ui.components.BadgeTone
import com.pocketnode.core.ui.theme.PockAppVariant
import com.pocketnode.core.ui.theme.PockLogo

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
    onLoadRecoveryAccounts: () -> Unit = {},
    onLocalResetCredentials: (String, String?, String) -> Unit = { _, _, _ -> },
    onLocalFactoryReset: (String, String, String) -> Unit = { _, _, _ -> },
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
        Row(verticalAlignment = Alignment.CenterVertically) {
            PockLogo(variant = PockAppVariant.AGENT, size = 48.dp)
            Spacer(Modifier.width(12.dp))
            Text("Pock Agent", style = MaterialTheme.typography.headlineSmall)
        }
        Text(
            "Your old phone becomes the NAS server. Connect it to Wi-Fi, start the server, " +
                "then share its QR/URL — other phones open it in the Pock Client app. No Termux, no Tailscale needed.",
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
                text = "Runs inside Pock Agent on port ${state.configuredPort}. " +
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
            if (!state.needsBootstrap) {
                Spacer(Modifier.height(8.dp))
                TextButton(
                    onClick = { onLoadRecoveryAccounts() },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Forgot username or password? Recover on this phone")
                }
            }
        }

        if (!state.needsBootstrap) {
            RecoveryPanel(
                state = state,
                onLoadAccounts = onLoadRecoveryAccounts,
                onResetCredentials = onLocalResetCredentials,
            )
            Spacer(Modifier.height(4.dp))
            FactoryResetPanel(
                busy = state.recoveryBusy,
                onFactoryReset = onLocalFactoryReset,
            )
        }
    }
}

/**
 * Forgotten-credential recovery, run entirely on the server phone:
 * list the usernames stored here, then set a new password (and optionally
 * a new username) for the owner, an admin, or any client user. Passwords
 * are hashed, so they can never be shown — only reset. This panel is
 * never reachable from another phone/LAN client.
 */
@Composable
fun RecoveryPanel(
    state: AgentUiState,
    onLoadAccounts: () -> Unit,
    onResetCredentials: (String, String?, String) -> Unit,
) {
    var currentUsername by remember { mutableStateOf("") }
    var newUsername by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }

    AgentPanel {
        Text("Recover username / password", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(
            "Only works in the Agent app on the server phone itself. " +
                "Passwords are stored hashed and can't be shown — choose a new one. " +
                "All sessions for that account are signed out.",
            style = MaterialTheme.typography.bodySmall,
            color = AgentColors.TextSecondary,
        )
        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            onClick = onLoadAccounts,
            enabled = !state.recoveryBusy,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (state.recoveryBusy) "Working..." else "Show accounts on this phone")
        }
        state.recoveryAccounts.forEach { account ->
            Spacer(Modifier.height(6.dp))
            OutlinedButton(
                onClick = { currentUsername = account.username },
                modifier = Modifier.fillMaxWidth(),
                colors = if (currentUsername == account.username) {
                    agentPrimaryButtonColors()
                } else {
                    agentOutlinedButtonColors()
                },
            ) {
                Text(
                    "${account.username} · ${account.role}" +
                        if (account.isLocked) " · locked" else if (!account.isActive) " · disabled" else "",
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = currentUsername,
            onValueChange = { currentUsername = it },
            label = { Text("Current username") },
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false,
            ),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = newUsername,
            onValueChange = { newUsername = it },
            label = { Text("New username (optional)") },
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false,
            ),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = newPassword,
            onValueChange = { newPassword = it },
            label = { Text("New password (min 8 chars)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                com.pocketnode.core.ui.components.PasswordEyeToggle(
                    visible = showPassword, onToggle = { showPassword = !showPassword },
                )
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = confirmPassword,
            onValueChange = { confirmPassword = it },
            label = { Text("Confirm new password") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        if (confirmPassword.isNotEmpty() && confirmPassword != newPassword) {
            Spacer(Modifier.height(4.dp))
            Text("Passwords do not match", style = MaterialTheme.typography.bodySmall, color = AgentColors.Danger)
        }
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = {
                onResetCredentials(
                    currentUsername.trim(),
                    newUsername.trim().takeIf { it.isNotBlank() },
                    newPassword,
                )
            },
            enabled = !state.recoveryBusy && currentUsername.isNotBlank() &&
                newPassword.length >= 8 && newPassword == confirmPassword,
            modifier = Modifier.fillMaxWidth().height(40.dp),
        ) {
            Text(if (state.recoveryBusy) "Working..." else "Reset password")
        }
    }
}

/**
 * Factory reset: erase ALL data on this server phone (every account,
 * file, share and backup) and create a fresh owner/admin account.
 * Reused on the pre-login screen (owner locked out) and in
 * More -> NAS Settings (owner signed in). Requires typing RESET.
 */
@Composable
fun FactoryResetPanel(
    busy: Boolean,
    onFactoryReset: (String, String, String) -> Unit,
) {
    var newUsername by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("NAS Owner") }
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var showConfirmDialog by remember { mutableStateOf(false) }

    AgentPanel {
        Text("Factory reset — erase everything", style = MaterialTheme.typography.titleMedium, color = AgentColors.Danger)
        Spacer(Modifier.height(4.dp))
        Text(
            "Deletes ALL users (owner, admins and clients), every stored file, " +
                "shares, trash and backups on this phone, then creates the new " +
                "admin account below. This cannot be undone.",
            style = MaterialTheme.typography.bodySmall,
            color = AgentColors.TextSecondary,
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = newUsername,
            onValueChange = { newUsername = it },
            label = { Text("New admin username") },
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false,
            ),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = displayName,
            onValueChange = { displayName = it },
            label = { Text("Display name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = newPassword,
            onValueChange = { newPassword = it },
            label = { Text("New admin password (min 8 chars)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                com.pocketnode.core.ui.components.PasswordEyeToggle(
                    visible = showPassword, onToggle = { showPassword = !showPassword },
                )
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = confirmPassword,
            onValueChange = { confirmPassword = it },
            label = { Text("Confirm new password") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = confirmation,
            onValueChange = { confirmation = it },
            label = { Text("Type RESET to confirm") },
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false,
            ),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = { showConfirmDialog = true },
            enabled = !busy && newUsername.trim().length >= 3 && newPassword.length >= 8 &&
                newPassword == confirmPassword && confirmation.trim() == "RESET",
            colors = ButtonDefaults.buttonColors(
                containerColor = AgentColors.Danger,
                contentColor = androidx.compose.ui.graphics.Color.White,
            ),
            modifier = Modifier.fillMaxWidth().height(40.dp),
        ) {
            Text(if (busy) "Erasing..." else "Erase all data & create new admin")
        }
    }

    if (showConfirmDialog) {
        com.pocketnode.core.ui.components.ConfirmActionDialog(
            title = "Factory reset this server?",
            message = "Every account, file and backup on this phone will be permanently deleted " +
                "and a fresh admin account '${newUsername.trim()}' will be created.",
            confirmLabel = "Erase everything",
            isDestructive = true,
            onConfirm = {
                showConfirmDialog = false
                onFactoryReset(newUsername.trim(), displayName.trim(), newPassword)
            },
            onDismiss = { showConfirmDialog = false },
        )
    }
}
