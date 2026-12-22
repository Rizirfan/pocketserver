package com.pocketnode.agent.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketnode.agent.server.LiveTransferEntry
import com.pocketnode.agent.server.LiveTransferSnapshot
import com.pocketnode.agent.server.LiveTransferStatus
import com.pocketnode.agent.server.LiveTransferTracker
import com.pocketnode.agent.server.NasServerAction
import com.pocketnode.agent.server.TransferDirection
import com.pocketnode.agent.service.SupervisorState
import com.pocketnode.agent.service.TermuxBridge
import com.pocketnode.core.ui.components.*

@Composable
fun DashboardScreen(
    state: AgentUiState,
    supervisor: SupervisorState,
    onRefresh: () -> Unit,
) {
    val liveTransfers by LiveTransferTracker.snapshot.collectAsState()
    var transferFilter by remember { mutableStateOf(0) } // 0=All, 1=Uploads, 2=Downloads
    val up = state.health?.status == "healthy" || supervisor.backendReachable

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        AgentPageHeader("Overview") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AgentBadge(
                    label = if (up) "Online" else "Offline",
                    tone = if (up) BadgeTone.SUCCESS else BadgeTone.DANGER,
                )
                IconButton(onClick = onRefresh, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "Refresh", tint = AgentColors.TextSecondary, modifier = Modifier.size(18.dp))
                }
            }
        }

        // Enterprise KPI summary row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AgentKpiTile(
                label = "Active Users",
                value = "${state.monitor?.activeUsersCount ?: 0}",
                sub = "of ${state.monitor?.totalUsersCount ?: 0} total",
                modifier = Modifier.weight(1f),
            )
            AgentKpiTile(
                label = "Devices",
                value = "${state.monitor?.authorizedDevicesCount ?: 0}",
                sub = "authorized",
                modifier = Modifier.weight(1f),
            )
            AgentKpiTile(
                label = "Transfers",
                value = "${liveTransfers.activeUploads + liveTransfers.activeDownloads}",
                sub = "live now",
                accentColor = if (liveTransfers.activeUploads + liveTransfers.activeDownloads > 0) AgentColors.Action else AgentColors.Ink,
                modifier = Modifier.weight(1f),
            )
        }

        // Live Upload & Download Status — right on the same Home screen
        LiveTransfersDashboardSection(
            snapshot = liveTransfers,
            selectedFilter = transferFilter,
            onFilterChange = { transferFilter = it },
            onClearHistory = LiveTransferTracker::clearRecent,
        )

        AgentPanel {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("NAS Backend", style = MaterialTheme.typography.titleMedium)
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
            val stats = state.storageStats
            val volumes = stats?.volumes
            if (!volumes.isNullOrEmpty()) {
                // PocketNode's own footprint first — the device-wide "used"
                // number (all phone apps/OS) is shown separately below and
                // must not be mistaken for PocketNode usage.
                val deviceTotal = volumes.firstOrNull { it.mounted }?.totalBytes ?: 0L
                AgentStorageBar("PocketNode files", stats?.activeBytes ?: 0L, deviceTotal)
                if ((stats?.trashBytes ?: 0L) > 0L) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "${formatBytes(stats!!.trashBytes)} in trash (also on disk, not counted above)",
                        style = MaterialTheme.typography.bodySmall,
                        color = AgentColors.TextMuted,
                    )
                }
                Spacer(Modifier.height(10.dp))
                volumes.forEachIndexed { idx, vol ->
                    if (idx > 0) Spacer(Modifier.height(10.dp))
                    if (vol.mounted) {
                        MetricRow(
                            "${vol.label} (device)",
                            "${formatBytes(vol.usedBytes)} / ${formatBytes(vol.totalBytes)} used • ${formatBytes(vol.freeBytes)} free",
                        )
                        MetricRow("↳ PocketNode files on volume", formatBytes(vol.pocketnodeBytes))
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
private fun AgentKpiTile(
    label: String,
    value: String,
    sub: String,
    modifier: Modifier = Modifier,
    accentColor: Color = AgentColors.Ink,
) {
    Column(
        modifier = modifier
            .clip(AgentCardShape)
            .background(AgentColors.Card)
            .border(1.dp, AgentColors.Border, AgentCardShape)
            .padding(horizontal = 10.dp, vertical = 10.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = AgentColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            value,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
            color = accentColor,
            maxLines = 1,
        )
        Text(
            sub,
            style = MaterialTheme.typography.labelSmall,
            color = AgentColors.TextMuted,
            maxLines = 1,
        )
    }
}

@Composable
private fun LiveTransfersDashboardSection(
    snapshot: LiveTransferSnapshot,
    selectedFilter: Int,
    onFilterChange: (Int) -> Unit,
    onClearHistory: () -> Unit,
) {
    val entries = remember(snapshot, selectedFilter) {
        val list = snapshot.allEntries
        when (selectedFilter) {
            1 -> list.filter { it.direction == TransferDirection.UPLOAD }
            2 -> list.filter { it.direction == TransferDirection.DOWNLOAD }
            else -> list
        }
    }

    AgentPanel {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Live Transfers", style = MaterialTheme.typography.titleMedium, color = AgentColors.Ink)
                val liveCount = snapshot.activeUploads + snapshot.activeDownloads
                if (liveCount > 0) {
                    AgentBadge(label = "$liveCount active", tone = BadgeTone.INFO)
                }
            }
            if (snapshot.recent.isNotEmpty()) {
                Text(
                    "Clear",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = AgentColors.Action,
                    modifier = Modifier
                        .clip(AgentChipShape)
                        .clickable { onClearHistory() }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // Side-by-side Upload / Download live throughput strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TransferMetricBox(
                title = "Uploads",
                icon = Icons.Outlined.ArrowUpward,
                tint = AgentColors.Action,
                softBg = AgentColors.ActionSoft,
                speedBps = snapshot.uploadSpeedBps,
                activeCount = snapshot.activeUploads,
                totalBytes = snapshot.totalUploadedBytes,
                completedCount = snapshot.completedUploads,
                modifier = Modifier.weight(1f),
            )
            TransferMetricBox(
                title = "Downloads",
                icon = Icons.Outlined.ArrowDownward,
                tint = AgentColors.Accent,
                softBg = AgentColors.AccentSoft,
                speedBps = snapshot.downloadSpeedBps,
                activeCount = snapshot.activeDownloads,
                totalBytes = snapshot.totalDownloadedBytes,
                completedCount = snapshot.completedDownloads,
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(Modifier.height(10.dp))

        // Fluent segmented filter tabs
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(AgentControlShape)
                .background(AgentColors.SurfaceMuted)
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val labels = listOf(
                "All (${snapshot.allEntries.size})",
                "Up (${snapshot.allEntries.count { it.direction == TransferDirection.UPLOAD }})",
                "Down (${snapshot.allEntries.count { it.direction == TransferDirection.DOWNLOAD }})",
            )
            labels.forEachIndexed { idx, label ->
                val active = selectedFilter == idx
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(AgentChipShape)
                        .background(if (active) AgentColors.Card else Color.Transparent)
                        .border(
                            width = if (active) 1.dp else 0.dp,
                            color = if (active) AgentColors.Border else Color.Transparent,
                            shape = AgentChipShape,
                        )
                        .clickable { onFilterChange(idx) }
                        .padding(vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        color = if (active) AgentColors.Ink else AgentColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        if (entries.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    Icons.Outlined.SwapVert,
                    contentDescription = null,
                    tint = AgentColors.TextMuted,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "No upload or download activity yet",
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = AgentColors.TextSecondary,
                )
                Text(
                    "Live progress from connected phones & web appears here automatically.",
                    style = MaterialTheme.typography.labelSmall,
                    color = AgentColors.TextMuted,
                )
            }
        } else {
            entries.take(8).forEachIndexed { idx, entry ->
                if (idx > 0) HairlineDivider()
                LiveTransferRow(entry)
            }
        }
    }
}

@Composable
private fun TransferMetricBox(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    softBg: Color,
    speedBps: Long,
    activeCount: Int,
    totalBytes: Long,
    completedCount: Int,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(AgentControlShape)
            .background(AgentColors.Background)
            .border(1.dp, AgentColors.Border, AgentControlShape)
            .padding(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .clip(AgentChipShape)
                        .background(softBg),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(13.dp))
                }
                Text(title, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = AgentColors.Ink)
            }
            if (activeCount > 0) {
                Text(
                    "$activeCount",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = tint,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            if (speedBps > 0L) "${formatBytes(speedBps)}/s" else "Idle",
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = if (speedBps > 0L) tint else AgentColors.TextSecondary,
        )
        Text(
            "${formatBytes(totalBytes)} · $completedCount done",
            style = MaterialTheme.typography.labelSmall,
            color = AgentColors.TextMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun LiveTransferRow(entry: LiveTransferEntry) {
    val isUpload = entry.direction == TransferDirection.UPLOAD
    val accent = if (isUpload) AgentColors.Action else AgentColors.Accent
    val softBg = if (isUpload) AgentColors.ActionSoft else AgentColors.AccentSoft
    val icon = if (isUpload) Icons.Outlined.ArrowUpward else Icons.Outlined.ArrowDownward
    val statusTone = when (entry.status) {
        LiveTransferStatus.ACTIVE -> if (isUpload) BadgeTone.INFO else BadgeTone.NEUTRAL
        LiveTransferStatus.COMPLETED -> BadgeTone.SUCCESS
        LiveTransferStatus.FAILED -> BadgeTone.DANGER
        LiveTransferStatus.CANCELLED -> BadgeTone.WARNING
    }
    val statusLabel = when (entry.status) {
        LiveTransferStatus.ACTIVE -> "${(entry.progress * 100f).toInt()}%"
        LiveTransferStatus.COMPLETED -> "Done"
        LiveTransferStatus.FAILED -> "Failed"
        LiveTransferStatus.CANCELLED -> "Cancelled"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(AgentControlShape)
                    .background(softBg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(15.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    entry.fileName,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = AgentColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = buildString {
                    append(if (isUpload) "Upload" else "Download")
                    append(" · ")
                    append(entry.username)
                    if (entry.clientIp.isNotBlank()) {
                        append(" · ")
                        append(entry.clientIp)
                    }
                }
                Text(
                    meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = AgentColors.TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            AgentBadge(label = statusLabel, tone = statusTone)
        }
        Spacer(Modifier.height(6.dp))
        AgentSlimBar(
            progress = if (entry.status == LiveTransferStatus.COMPLETED) 1f else entry.progress,
            color = when (entry.status) {
                LiveTransferStatus.FAILED -> AgentColors.Danger
                LiveTransferStatus.COMPLETED -> AgentColors.Success
                else -> accent
            },
        )
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                if (entry.totalBytes > 0L) "${formatBytes(entry.bytesTransferred)} / ${formatBytes(entry.totalBytes)}"
                else formatBytes(entry.bytesTransferred),
                style = MaterialTheme.typography.labelSmall,
                color = AgentColors.TextSecondary,
            )
            Text(
                when {
                    entry.status == LiveTransferStatus.FAILED && !entry.errorMessage.isNullOrBlank() -> entry.errorMessage
                    entry.speedBytesPerSec > 0L -> "${formatBytes(entry.speedBytesPerSec)}/s"
                    else -> ""
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (entry.status == LiveTransferStatus.FAILED) AgentColors.Danger else AgentColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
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
                        // Whole-device volume usage (all apps + OS)...
                        AgentStorageBar("Device volume", vol.usedBytes, vol.totalBytes)
                        Spacer(Modifier.height(6.dp))
                        MetricRow("Free Space", formatBytes(vol.freeBytes))
                        HairlineDivider()
                        // ...vs PocketNode's own tracked footprint on it.
                        MetricRow("PocketNode files", formatBytes(vol.pocketnodeBytes))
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

        state.storageStats?.let { stats ->
            AgentPanel {
                Text("PocketNode Usage", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                MetricRow("Active files", formatBytes(stats.activeBytes))
                HairlineDivider()
                MetricRow("In trash", formatBytes(stats.trashBytes))
                HairlineDivider()
                MetricRow("Total tracked on disk", formatBytes(stats.totalTrackedBytes))
                Text(
                    "Trash is excluded from quotas but still uses disk until permanently deleted.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AgentColors.TextMuted,
                )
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
                    if (u.trashBytes > 0) {
                        Text(
                            "${formatBytes(u.trashBytes)} in trash (${u.trashFileCount} files)",
                            style = MaterialTheme.typography.bodySmall,
                            color = AgentColors.TextMuted,
                        )
                    }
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
