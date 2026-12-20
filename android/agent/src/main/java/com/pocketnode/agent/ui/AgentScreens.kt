package com.pocketnode.agent.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketnode.agent.server.NasServerAction
import com.pocketnode.agent.service.SupervisorState
import com.pocketnode.agent.service.TermuxBridge
import com.pocketnode.core.ui.components.*

@Composable
fun DashboardScreen(
    state: AgentUiState,
    supervisor: SupervisorState,
    onRefresh: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        AgentPageHeader("System Status") {
            IconButton(onClick = onRefresh) {
                Icon(Icons.Outlined.Refresh, contentDescription = "Refresh")
            }
        }

        AgentPanel {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("NAS Backend", style = MaterialTheme.typography.titleMedium)
                val up = state.health?.status == "healthy" || supervisor.backendReachable
                AgentBadge(
                    label = if (up) "Running" else "Offline",
                    tone = if (up) BadgeTone.SUCCESS else BadgeTone.DANGER,
                )
            }
            Spacer(Modifier.height(6.dp))
            MetricRow(
                "Agent Supervisor",
                if (supervisor.agentRunning) "Active (Independent)" else "Stopped",
                valueColor = if (supervisor.agentRunning) AgentColors.Success else AgentColors.Danger,
            )
            HairlineDivider()
            MetricRow(
                "Backend Uptime",
                state.monitor?.metrics?.uptimeSeconds?.let { formatDuration(it) } ?: "Unavailable",
            )
            HairlineDivider()
            MetricRow(
                "CPU Load",
                state.monitor?.metrics?.cpuLoadPercent?.let { "$it%" }
                    ?: state.localTelemetry?.let { "${it.cpuCores} cores" } ?: "Unavailable",
            )
            HairlineDivider()
            val ramText = state.monitor?.metrics?.ramUsedBytes?.let { used ->
                val total = state.monitor.metrics.ramTotalBytes ?: 0L
                val pct = state.monitor.metrics.ramUsedPercent ?: 0.0
                "${formatBytes(used)} / ${formatBytes(total)} ($pct%)"
            } ?: state.localTelemetry?.let {
                "${formatBytes(it.ramUsedBytes)} / ${formatBytes(it.ramTotalBytes)}"
            } ?: "Unavailable"
            MetricRow("Memory (RAM)", ramText)
        }

        AgentPanel {
            Text("Storage Overview", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(10.dp))
            val volumes = state.storageStats?.volumes
            if (!volumes.isNullOrEmpty()) {
                volumes.forEachIndexed { idx, vol ->
                    if (idx > 0) Spacer(Modifier.height(10.dp))
                    if (vol.mounted) {
                        AgentStorageBar(vol.label, vol.usedBytes, vol.totalBytes)
                    } else {
                        MetricRow(vol.label, vol.error ?: "Not mounted", valueColor = AgentColors.TextMuted)
                    }
                }
            } else {
                state.localTelemetry?.volumes?.forEachIndexed { idx, vol ->
                    if (idx > 0) Spacer(Modifier.height(10.dp))
                    if (vol.mounted) {
                        AgentStorageBar(vol.label, vol.usedBytes, vol.totalBytes)
                    } else {
                        MetricRow(vol.label, "Not mounted", valueColor = AgentColors.TextMuted)
                    }
                }
            }
        }

        AgentPanel {
            Text("Activity & Connections", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            MetricRow("Active Users", "${state.monitor?.activeUsersCount ?: 0} / ${state.monitor?.totalUsersCount ?: 0}")
            HairlineDivider()
            MetricRow("Authorized Devices", "${state.monitor?.authorizedDevicesCount ?: 0}")
            HairlineDivider()
            MetricRow("Active Transfers", "${state.monitor?.activeTransfersCount ?: 0}")
            HairlineDivider()
            MetricRow(
                "Wi-Fi / LAN IP",
                state.networkSnapshot?.lanIp ?: "Not on Wi-Fi",
                valueColor = if (!state.networkSnapshot?.lanIp.isNullOrBlank()) AgentColors.Success else AgentColors.Warning,
            )
            HairlineDivider()
            MetricRow(
                "Connect URL (User app)",
                state.connectUrl ?: "Start server to get URL",
            )
            HairlineDivider()
            MetricRow(
                "Tailscale IP (optional)",
                state.networkSnapshot?.tailscaleIp ?: "Not needed on Wi-Fi",
                valueColor = if (state.networkSnapshot?.tailscaleActive == true) AgentColors.Success else AgentColors.TextMuted,
            )
        }

        val warnings = state.monitor?.recentWarnings.orEmpty()
        if (warnings.isNotEmpty()) {
            AgentPanel {
                Text("Warnings", style = MaterialTheme.typography.titleMedium, color = AgentColors.Warning)
                Spacer(Modifier.height(6.dp))
                warnings.forEach { warn ->
                    Text("• $warn", style = MaterialTheme.typography.bodySmall, color = AgentColors.Danger)
                }
            }
        }

        AgentPanel {
            Text("Recent Activity", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            val logs = state.monitor?.recentActivity.orEmpty().take(8)
            if (logs.isEmpty()) {
                Text("No recorded activity yet.", style = MaterialTheme.typography.bodySmall, color = AgentColors.TextMuted)
            } else {
                logs.forEachIndexed { idx, item ->
                    if (idx > 0) HairlineDivider()
                    Column(modifier = Modifier.padding(vertical = 6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(item.action, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(item.status, style = MaterialTheme.typography.bodySmall)
                        }
                        if (!item.detail.isNullOrBlank()) {
                            Text(item.detail!!, style = MaterialTheme.typography.bodySmall, color = AgentColors.TextSecondary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ServerScreen(
    state: AgentUiState,
    supervisor: SupervisorState,
    onServerAction: (NasServerAction) -> Unit,
    onHealthCheck: () -> Unit,
    onToggleAutoRestart: (Boolean) -> Unit,
    onToggleBootStart: (Boolean) -> Unit,
    onSavePort: (Int) -> Unit,
) {
    var portInput by remember(state.configuredPort) { mutableStateOf(state.configuredPort.toString()) }
    var showBackendLogs by remember { mutableStateOf(true) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        AgentPageHeader("Backend Process Control") {
            AgentBadge(
                label = if (supervisor.backendReachable) "Online" else "Offline",
                tone = if (supervisor.backendReachable) BadgeTone.SUCCESS else BadgeTone.DANGER,
            )
        }

        AgentPanel {
            Text(
                text = "Built-in NAS server inside PocketNode Agent — no Termux, no Tailscale needed. " +
                    "Connect this phone to Wi-Fi, press Start, then scan the QR in the Network tab from the User app.",
                style = MaterialTheme.typography.bodySmall,
                color = AgentColors.TextSecondary,
            )
            Spacer(Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { onServerAction(NasServerAction.START) },
                    shape = AgentControlShape,
                    colors = agentPrimaryButtonColors(),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Text("Start", color = androidx.compose.ui.graphics.Color.White, fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(
                    onClick = { onServerAction(NasServerAction.RESTART) },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Restart")
                }
                OutlinedButton(
                    onClick = { onServerAction(NasServerAction.STOP) },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Stop", color = AgentColors.Danger)
                }
            }
            state.connectUrl?.let { url ->
                Spacer(Modifier.height(8.dp))
                MetricRow("User app connect URL", url)
                Text(
                    "Paste this URL into the User app (or scan the pairing QR). Both phones must be on the same Wi-Fi.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AgentColors.TextMuted,
                )
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = onHealthCheck,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text("Run API Health Check")
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Supervisor: ${supervisor.lastStatusMessage} (restarts: ${supervisor.restartAttempts})",
                style = MaterialTheme.typography.bodySmall,
                color = AgentColors.TextMuted,
            )
        }

        AgentPanel {
            Text("File Storage Location", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Uploaded files are stored by type in:\n" +
                    "PocketNode/Images · PocketNode/Videos · PocketNode/Audio · PocketNode/Documents · PocketNode/Others\n\n" +
                    "Current folder: ${state.storageRootPath ?: "—"}\n" +
                    if (state.allFilesAccess) {
                        "All files access is ON — files are visible in your phone's Files app under PocketNode."
                    } else {
                        "All files access is OFF — files are kept inside the app's Android/data folder (never in cache). Grant access to use the visible PocketNode folder in phone storage, then Restart the server."
                    },
                style = MaterialTheme.typography.bodySmall,
                color = AgentColors.TextSecondary,
            )
            if (!state.allFilesAccess) {
                val context = androidx.compose.ui.platform.LocalContext.current
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = {
                        val intent = android.content.Intent(
                            android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            android.net.Uri.parse("package:${context.packageName}"),
                        )
                        runCatching { context.startActivity(intent) }.onFailure {
                            runCatching {
                                context.startActivity(
                                    android.content.Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                                )
                            }
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text("Allow PocketNode Files Access")
                }
            }
        }

        AgentPanel {
            Text("Recovery & Startup", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Auto-recover crashed server", style = MaterialTheme.typography.bodyMedium)
                    Text("Restart the embedded server in-process if unreachable", style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = state.autoRestartEnabled, onCheckedChange = onToggleAutoRestart)
            }
            HairlineDivider()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Start Agent on device boot", style = MaterialTheme.typography.bodyMedium)
                    Text("Requires Android battery exemption", style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = state.autoStartOnBoot, onCheckedChange = onToggleBootStart)
            }
            HairlineDivider()
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = portInput,
                    onValueChange = { portInput = it.filter(Char::isDigit) },
                    label = { Text("Server Port") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = {
                        portInput.toIntOrNull()?.takeIf { it in 1024..65535 }?.let(onSavePort)
                    },
                    shape = AgentControlShape,
                    colors = agentPrimaryButtonColors(),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Apply", color = androidx.compose.ui.graphics.Color.White, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        AgentPanel {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Logs", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = showBackendLogs,
                        onClick = { showBackendLogs = true },
                        label = { Text("Backend") },
                    )
                    FilterChip(
                        selected = !showBackendLogs,
                        onClick = { showBackendLogs = false },
                        label = { Text("Agent") },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            val lines = if (showBackendLogs) state.backendLogs else state.agentLogs
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                    .background(AgentColors.SurfaceMuted)
                    .padding(12.dp),
            ) {
                if (lines.isEmpty()) {
                    Text("No log lines available.", style = MaterialTheme.typography.bodySmall)
                } else {
                    lines.takeLast(40).forEach { line ->
                        Text(
                            text = line,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            color = AgentColors.Ink,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun NetworkScreen(
    state: AgentUiState,
    onRefreshNetwork: () -> Unit,
    onRunDiagnostics: () -> Unit,
    onGenerateQr: (String?) -> Unit,
    onSaveMagicDns: (String) -> Unit,
    onRevokeDevice: (String) -> Unit,
) {
    var magicDnsInput by remember(state.magicDns) { mutableStateOf(state.magicDns) }
    var selectedUserId by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        AgentPageHeader("Wi-Fi & Pairing") {
            IconButton(onClick = onRefreshNetwork) {
                Icon(Icons.Outlined.Refresh, contentDescription = "Refresh Network")
            }
        }

        val net = state.networkSnapshot
        val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
        AgentPanel {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Same-Wi-Fi Access (recommended)", style = MaterialTheme.typography.titleMedium)
                AgentBadge(
                    label = when {
                        !net?.lanIp.isNullOrBlank() -> "Wi-Fi Connected"
                        net?.tailscaleActive == true -> "Tailscale Only"
                        else -> "No Wi-Fi"
                    },
                    tone = when {
                        !net?.lanIp.isNullOrBlank() -> BadgeTone.SUCCESS
                        net?.tailscaleActive == true -> BadgeTone.INFO
                        else -> BadgeTone.WARNING
                    },
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Connect this server phone and the user phone to the same Wi-Fi. No Tailscale account is needed.",
                style = MaterialTheme.typography.bodySmall,
                color = AgentColors.TextSecondary,
            )
            Spacer(Modifier.height(6.dp))
            MetricRow("Wi-Fi / LAN IP", net?.lanIp ?: "Not connected")
            HairlineDivider()
            MetricRow("Tailscale IP (optional)", net?.tailscaleIp ?: "Not assigned — not needed on Wi-Fi")
            HairlineDivider()
            MetricRow("Backend URL (this phone)", state.serverUrl)
            HairlineDivider()
            MetricRow("Port", state.configuredPort.toString())
            Spacer(Modifier.height(8.dp))
            Text("Connect URL (User app or Web browser) — open in browser for Web UI, or paste/scan in the User app:",
                style = MaterialTheme.typography.bodySmall, color = AgentColors.TextSecondary)
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    state.connectUrl ?: "Start the server to get your URL",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                )
                FilledTonalButton(
                    onClick = { state.connectUrl?.let { clipboard.setText(androidx.compose.ui.text.AnnotatedString(it)) } },
                    enabled = !state.connectUrl.isNullOrBlank(),
                ) { Text("Copy") }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = magicDnsInput,
                    onValueChange = { magicDnsInput = it },
                    label = { Text("MagicDNS Hostname (optional)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(onClick = { onSaveMagicDns(magicDnsInput) }) {
                    Text("Save")
                }
            }
        }

        AgentPanel {
            Text("QR Device Pairing", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                "Generates a 120-second single-use pairing code for your Wi-Fi network. The user scans it with the User app (or pastes the connect URL above). No passwords are stored in the QR code, and no Tailscale is needed on the same Wi-Fi.",
                style = MaterialTheme.typography.bodySmall,
                color = AgentColors.TextSecondary,
            )
            Spacer(Modifier.height(10.dp))
            if (state.users.isNotEmpty()) {
                var expanded by remember { mutableStateOf(false) }
                val targetLabel = state.users.firstOrNull { it.id == selectedUserId }?.username ?: "Current (${state.currentUsername})"
                Box {
                    OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("Pair account: $targetLabel")
                    }
                    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        state.users.filter { it.isActive }.forEach { u ->
                            DropdownMenuItem(
                                text = { Text("${u.username} (${u.role})") },
                                onClick = {
                                    selectedUserId = u.id
                                    expanded = false
                                },
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            Button(
                onClick = { onGenerateQr(selectedUserId) },
                enabled = !state.busy,
                shape = AgentControlShape,
                colors = agentPrimaryButtonColors(),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text("Generate Pairing QR Code")
            }

            state.qrBitmap?.let { bmp ->
                Spacer(Modifier.height(12.dp))
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "PocketNode Pairing QR",
                    modifier = Modifier
                        .size(220.dp)
                        .align(Alignment.CenterHorizontally),
                )
                state.qrResponse?.let { qr ->
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "User: ${qr.targetUsername} • URL: ${qr.serverUrl}",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    )
                }
            }
        }

        AgentPanel {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Connection Diagnostics", style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = onRunDiagnostics) { Text("Run Test") }
            }
            state.diagnostics?.let { diag ->
                MetricRow(
                    "TCP Reachability",
                    if (diag.tcpOk) "OK (${diag.tcpLatencyMs} ms)" else "Failed",
                    valueColor = if (diag.tcpOk) AgentColors.Success else AgentColors.Danger,
                )
                HairlineDivider()
                MetricRow(
                    "API Health Probe",
                    if (diag.healthOk) "Healthy" else "Failed",
                    valueColor = if (diag.healthOk) AgentColors.Success else AgentColors.Danger,
                )
                Text(diag.healthDetail, style = MaterialTheme.typography.bodySmall, color = AgentColors.TextSecondary)
            } ?: Text("Tap 'Run Test' to probe socket and API health.", style = MaterialTheme.typography.bodySmall)
        }

        AgentPanel {
            Text("Connected Devices (${state.devices.size})", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            if (state.devices.isEmpty()) {
                Text("No registered devices.", style = MaterialTheme.typography.bodySmall)
            } else {
                state.devices.forEachIndexed { idx, dev ->
                    if (idx > 0) HairlineDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(dev.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(
                                "${dev.deviceType} • ${dev.tailscaleIp ?: "No Tailscale IP"}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        if (dev.isAuthorized) {
                            TextButton(onClick = { onRevokeDevice(dev.id) }) {
                                Text("Revoke", color = AgentColors.Danger)
                            }
                        } else {
                            AgentBadge("Revoked", BadgeTone.DANGER)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun StorageScreen(
    state: AgentUiState,
    onRefresh: () -> Unit,
    onCreateBackup: (Boolean) -> Unit,
    onSaveSetting: (String, String) -> Unit,
) {
    val existingSd = state.settingsList.firstOrNull { it.key == "sd_card_path" }?.value.orEmpty()
    var sdPathInput by remember(existingSd) { mutableStateOf(existingSd) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        AgentPageHeader("Physical Storage Volumes") {
            IconButton(onClick = onRefresh) {
                Icon(Icons.Outlined.Refresh, contentDescription = "Refresh Storage")
            }
        }

        val volumes = state.storageStats?.volumes.orEmpty()
        if (volumes.isNotEmpty()) {
            volumes.forEach { vol ->
                AgentPanel {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(vol.label, style = MaterialTheme.typography.titleMedium)
                        AgentBadge(
                            label = if (!vol.configured) "Unconfigured" else if (vol.mounted) "Mounted" else "Offline",
                            tone = if (vol.mounted && !vol.lowStorage) BadgeTone.SUCCESS
                            else if (vol.lowStorage) BadgeTone.DANGER else BadgeTone.WARNING,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    if (vol.mounted) {
                        AgentStorageBar("Usage", vol.usedBytes, vol.totalBytes)
                        Spacer(Modifier.height(6.dp))
                        MetricRow("Free Space", formatBytes(vol.freeBytes))
                    } else {
                        Text(vol.error ?: "Volume unavailable", style = MaterialTheme.typography.bodySmall, color = AgentColors.TextMuted)
                    }
                    if (!vol.path.isNullOrBlank()) {
                        Text("Path: ${vol.path}", style = MaterialTheme.typography.bodySmall, color = AgentColors.TextMuted)
                    }
                }
            }
        }

        AgentPanel {
            Text("Directory Configuration", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = sdPathInput,
                onValueChange = { sdPathInput = it },
                label = { Text("SD Card Root Path (e.g. /storage/XXXX-XXXX/PocketNode)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { onSaveSetting("sd_card_path", sdPathInput.trim()) },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text("Save SD Card Path")
            }
        }

        AgentPanel {
            Text("Per-User Storage Usage", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            val userRows = state.storageStats?.users.orEmpty()
            if (userRows.isEmpty()) {
                Text("No user storage data.", style = MaterialTheme.typography.bodySmall)
            } else {
                userRows.forEachIndexed { idx, u ->
                    if (idx > 0) Spacer(Modifier.height(10.dp))
                    AgentStorageBar("${u.username} (${u.fileCount} files)", u.usedBytes, u.quotaBytes)
                }
            }
        }

        AgentPanel {
            Text("Backups & Recovery", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { onCreateBackup(false) },
                    enabled = !state.busy,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("DB Backup")
                }
                OutlinedButton(
                    onClick = { onCreateBackup(true) },
                    enabled = !state.busy,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Full Snapshot")
                }
            }
            Spacer(Modifier.height(10.dp))
            if (state.backups.isEmpty()) {
                Text("No backups created yet.", style = MaterialTheme.typography.bodySmall, color = AgentColors.TextMuted)
            } else {
                state.backups.take(6).forEachIndexed { idx, b ->
                    if (idx > 0) HairlineDivider()
                    MetricRow(b.filename, formatBytes(b.sizeBytes))
                }
            }
        }
    }
}
