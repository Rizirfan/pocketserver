package com.pocketnode.client.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.pocketnode.core.ui.components.FlatPanel
import com.pocketnode.core.ui.theme.PocketColors
import com.pocketnode.core.ui.theme.PocketGradients

@Composable
fun ClientAuthScreen(
    state: ClientUiState,
    onServerUrlChange: (String) -> Unit,
    onSignIn: (String, String) -> Unit,
    onQrPair: (String) -> Unit,
) {
    var serverInput by remember(state.serverUrl) { mutableStateOf(state.serverUrl) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var qrPayload by remember { mutableStateOf("") }
    var useQrMode by remember { mutableStateOf(state.serverUrl.isBlank()) }
    var showScanner by remember { mutableStateOf(false) }

    // After scanning/pasting a plain server URL, switch to the credentials form.
    LaunchedEffect(state.plainUrlConnected) {
        if (state.plainUrlConnected) useQrMode = false
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) showScanner = true
    }

    if (showScanner) {
        AlertDialog(
            onDismissRequest = { showScanner = false },
            shape = RoundedCornerShape(8.dp),
            containerColor = PocketColors.SurfaceWhite,
            title = { Text("Scan PocketNode QR") },
            text = {
                Box(modifier = Modifier.fillMaxWidth().height(320.dp)) {
                    QrScannerView(onResult = { text ->
                        showScanner = false
                        qrPayload = text
                        onQrPair(text)
                    })
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Point the camera at the QR in the PocketNode Agent app (Network tab).",
                    style = MaterialTheme.typography.bodySmall,
                    color = PocketColors.TextSecondary,
                )
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showScanner = false }) { Text("Cancel") }
            },
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(PocketGradients.UserAppBackground)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Spacer(Modifier.height(16.dp))
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(PocketColors.IconBlue),
            contentAlignment = androidx.compose.ui.Alignment.Center,
        ) {
            Icon(Icons.Outlined.Cloud, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
        }
        Text("PocketNode", style = MaterialTheme.typography.headlineSmall, color = PocketColors.InkBlack)
        Text(
            "Your private cloud. Connect to your server phone over Wi-Fi to access photos, videos, documents, and more.",
            style = MaterialTheme.typography.bodyMedium,
            color = PocketColors.TextSecondary,
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !useQrMode, onClick = { useQrMode = false }, label = { Text("Credentials") })
            FilterChip(selected = useQrMode, onClick = { useQrMode = true }, label = { Text("QR / URL") })
        }

        AnimatedVisibility(
            visible = !state.errorMessage.isNullOrBlank(),
            enter = expandVertically(tween(220, easing = FastOutSlowInEasing)) + fadeIn(tween(180)),
            exit = shrinkVertically(tween(160)) + fadeOut(tween(120)),
        ) {
            Text(state.errorMessage.orEmpty(), color = PocketColors.StatusDanger, style = MaterialTheme.typography.bodySmall)
        }
        AnimatedVisibility(
            visible = !state.feedbackMessage.isNullOrBlank(),
            enter = expandVertically(tween(220, easing = FastOutSlowInEasing)) + fadeIn(tween(180)),
            exit = shrinkVertically(tween(160)) + fadeOut(tween(120)),
        ) {
            Text(state.feedbackMessage.orEmpty(), color = PocketColors.StatusSuccess, style = MaterialTheme.typography.bodySmall)
        }

        AnimatedContent(
            targetState = useQrMode,
            transitionSpec = {
                val dir = if (targetState) 1 else -1
                (fadeIn(tween(240)) + slideInHorizontally(tween(300, easing = FastOutSlowInEasing)) { it / 5 * dir })
                    .togetherWith(fadeOut(tween(160)) + slideOutHorizontally(tween(220)) { -it / 5 * dir })
            },
            label = "authModeTransition",
        ) { qrMode ->
        if (!qrMode) {
            FlatPanel {
                Text("Sign In", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = serverInput,
                    onValueChange = {
                        serverInput = it
                        onServerUrlChange(it)
                    },
                    label = { Text("Server URL (e.g. http://192.168.1.50:8443)") },
                    placeholder = { Text("Paste the URL shown in PocketNode Agent") },
                    supportingText = { Text("Shown in the Agent app under Network → connect URL. Use the same Wi-Fi as the server phone.") },
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Uri,
                    ),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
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
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Password") },
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = { com.pocketnode.core.ui.components.PasswordEyeToggle(visible = showPassword, onToggle = { showPassword = !showPassword }) },
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Password,
                    ),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(14.dp))
                Button(
                    onClick = { onSignIn(username, password) },
                    enabled = !state.busy && serverInput.isNotBlank() && username.isNotBlank() && password.isNotBlank(),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.fillMaxWidth().height(38.dp),
                ) {
                    Text(if (state.busy) "Signing in..." else "Sign In", fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(6.dp))
                TextButton(
                    onClick = { useQrMode = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("No URL? Scan the QR from the Agent app instead")
                }
            }
        } else {
            FlatPanel {
                Text("Connect to PocketNode Server", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(
                    "In the Agent app on the server phone: connect to Wi-Fi, start the server, then open Network tab and generate a QR. " +
                        "Scan it here, or paste the connect URL (e.g. http://192.168.1.50:8443). No Tailscale needed on the same Wi-Fi.",
                    style = MaterialTheme.typography.bodySmall,
                    color = PocketColors.TextSecondary,
                )
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = { cameraLauncher.launch(Manifest.permission.CAMERA) },
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.fillMaxWidth().height(38.dp),
                ) {
                    Text("Scan QR Code", fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = qrPayload,
                    onValueChange = { qrPayload = it },
                    label = { Text("…or paste QR payload / server URL") },
                    placeholder = { Text("http://192.168.1.50:8443") },
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                    ),
                    minLines = 2,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = { onQrPair(qrPayload) },
                    enabled = !state.busy && qrPayload.isNotBlank(),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.fillMaxWidth().height(38.dp),
                ) {
                    Text(if (state.busy) "Connecting..." else "Connect", fontWeight = FontWeight.SemiBold)
                }
            }
        }
        } // AnimatedContent
    }
}
