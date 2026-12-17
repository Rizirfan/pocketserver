package com.pocketnode.agent.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.pocketnode.core.ui.components.BadgeTone
import com.pocketnode.core.ui.components.FlatPanel
import com.pocketnode.core.ui.components.StatusBadge
import com.pocketnode.core.ui.theme.PocketColors

@Composable
fun AgentAuthScreen(
    state: AgentUiState,
    onServerUrlChange: (String) -> Unit,
    onCheckServer: () -> Unit,
    onBootstrap: (String, String, String) -> Unit,
    onSignIn: (String, String) -> Unit,
) {
    var serverInput by remember(state.serverUrl) { mutableStateOf(state.serverUrl) }
    var username by remember { mutableStateOf(if (state.needsBootstrap) "owner" else "") }
    var displayName by remember { mutableStateOf("NAS Owner") }
    var password by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(PocketColors.BackgroundGrey)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Spacer(Modifier.height(12.dp))
        Text("PocketNode Agent", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Owner & Administrator NAS Management",
            style = MaterialTheme.typography.bodySmall,
            color = PocketColors.TextSecondary,
        )

        FlatPanel {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("NAS Backend Endpoint", style = MaterialTheme.typography.titleMedium)
                StatusBadge(
                    label = if (state.checkingServer) "Checking" else if (state.needsBootstrap) "Setup Required" else "Connected",
                    tone = if (state.needsBootstrap) BadgeTone.WARNING else BadgeTone.INFO,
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
                enabled = !state.checkingServer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Verify Backend Connection")
            }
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
                enabled = !state.busy && username.isNotBlank() && password.length >= 8,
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
