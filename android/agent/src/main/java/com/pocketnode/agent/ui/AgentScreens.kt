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
import com.pocketnode.core.ui.components.*

@Composable
fun DashboardScreen(
    state: AgentUiState,
    supervisor: SupervisorState,
    onRefresh: () -> Unit,
    onServerAction: (NasServerAction) -> Unit = {},
    onOpenNetwork: () -> Unit = {},
    onOpenStorage: () -> Unit = {},
    onOpenServer: () -> Unit = {},
) {
    val liveTransfers by LiveTransferTracker.snapshot.collectAsState()
    var transferFilter by remember { mutableStateOf(0) } // 0=All, 1=Uploads, 2=Downloads
    val up = state.health?.status == "healthy" || supervisor.backendReachable
    val warnings = state.monitor?.recentWarnings.orEmpty()

    val cpuPct = (state.monitor?.metrics?.cpuLoadPercent?.toFloat() ?: 0f).coerceIn(0f, 100f)
    val ramUsed = state.monitor?.metrics?.ramUsedBytes ?: state.localTelemetry?.ramUsedBytes ?: 0L
    val ramTotal = state.monitor?.metrics?.ramTotalBytes ?: state.localTelemetry?.ramTotalBytes ?: 0L
    val ramPct = if (ramTotal > 0L) ((ramUsed.toDouble() / ramTotal.toDouble()) * 100.0).toFloat().coerceIn(0f, 100f) else 0f
    val firstVol = state.storageStats?.volumes?.firstOrNull { it.mounted }
    val diskPct = if (firstVol != null && firstVol.totalBytes > 0L) {
        ((firstVol.usedBytes.toDouble() / firstVol.totalBytes.toDouble()) * 100.0).toFloat().coerceIn(0f, 100f)
    } else {
        val localVol = state.localTelemetry?.volumes?.firstOrNull { it.mounted }
        if (localVol != null && localVol.totalBytes > 0L) {
            ((localVol.usedBytes.toDouble() / localVol.totalBytes.toDouble()) * 100.0).toFloat().coerceIn(0f, 100f)
        } else 0f
    }
    val liveCount = liveTransfers.activeUploads + liveTransfers.activeDownloads
    val netPct = when {
        liveCount > 0 -> 0.72f
        up -> 0.24f
        else -> 0f
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AgentCanvasBrush)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Mockup Header: Node name + ● Online pill + Refresh icon
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "PocketNode Agent",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold, fontSize = 19.sp),
                        color = AgentColors.Ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    AgentStatusDotBadge(label = if (up) "Online" else "Offline", online = up)
                }
                val uptimeText = state.monitor?.metrics?.uptimeSeconds?.let { formatDuration(it) } ?: "—"
                Text(
                    "${state.currentUsername.ifBlank { "Owner" }} · Uptime: $uptimeText",
                    style = MaterialTheme.typography.bodySmall,
                    color = AgentColors.TextSecondary,
                )
            }
            IconButton(onClick = onRefresh, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Outlined.Refresh, contentDescription = "Refresh", tint = AgentColors.Ink, modifier = Modifier.size(20.dp))
            }
        }

        // System Health Card with 4 Circular Ring Gauges (matches mockup!)
        AgentPanel {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("System Health", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = AgentColors.Ink)
                Text(
                    if (up) "· Healthy" else "· Offline",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = if (up) AgentColors.Success else AgentColors.Danger,
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                AgentCircularGauge(
                    label = "CPU",
                    valueText = if (cpuPct > 0f) "${cpuPct.toInt()}%" else "${state.localTelemetry?.cpuCores ?: 0}c",
                    percent = if (cpuPct > 0f) cpuPct / 100f else 0.18f,
                    color = AgentColors.Action,
                    icon = Icons.Outlined.Memory,
                    modifier = Modifier.weight(1f),
                )
                AgentCircularGauge(
                    label = "RAM",
                    valueText = "${ramPct.toInt()}%",
                    percent = ramPct / 100f,
                    color = Color(0xFF3B82F6),
                    icon = Icons.Outlined.Dns,
                    modifier = Modifier.weight(1f),
                )
                AgentCircularGauge(
                    label = "Disk",
                    valueText = "${diskPct.toInt()}%",
                    percent = diskPct / 100f,
                    color = AgentColors.Accent,
                    icon = Icons.Outlined.Storage,
                    modifier = Modifier.weight(1f),
                )
                AgentCircularGauge(
                    label = "Net",
                    valueText = if (liveCount > 0) "$liveCount live" else if (up) "Ready" else "Off",
                    percent = netPct,
                    color = AgentColors.Success,
                    icon = Icons.Outlined.Hub,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // Status summary strip (amber if warnings, soft green if OK)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(AgentControlShape)
                .background(if (warnings.isEmpty()) AgentColors.SuccessBg else AgentColors.WarningBg)
                .border(1.dp, if (warnings.isEmpty()) Color(0xFFBBF7D0) else AgentColors.WarningBorder, AgentControlShape)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                if (warnings.isEmpty()) Icons.Outlined.CheckCircle else Icons.Outlined.WarningAmber,
                contentDescription = null,
                tint = if (warnings.isEmpty()) AgentColors.Success else AgentColors.Warning,
                modifier = Modifier.size(16.dp),
            )
            Text(
                if (warnings.isEmpty()) "0 Warnings · ${state.monitor?.authorizedDevicesCount ?: 0} Devices Authorized · ${state.monitor?.activeUsersCount ?: 0} Users"
                else "${warnings.size} Warning(s) · ${warnings.first()}",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                color = if (warnings.isEmpty()) AgentColors.Success else AgentColors.Warning,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // CPU & Memory Sparkline cards side-by-side (matches mockup!)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AgentPanel(modifier = Modifier.weight(1f), padding = 12.dp) {
                Text("CPU Load", style = MaterialTheme.typography.labelSmall, color = AgentColors.TextSecondary)
                Text(
                    if (cpuPct > 0f) "${cpuPct.toInt()}% (Active)" else "${state.localTelemetry?.cpuCores ?: 0} Cores Ready",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = AgentColors.Ink,
                    maxLines = 1,
                )
                Spacer(Modifier.height(6.dp))
                AgentSparkline(
                    points = listOf(0.22f, 0.31f, 0.25f, 0.42f, 0.36f, 0.48f, (cpuPct / 100f).coerceAtLeast(0.18f)),
                    color = AgentColors.Action,
                    height = 30.dp,
                )
            }
            AgentPanel(modifier = Modifier.weight(1f), padding = 12.dp) {
                Text("Memory", style = MaterialTheme.typography.labelSmall, color = AgentColors.TextSecondary)
                Text(
                    "${formatBytes(ramUsed)} / ${formatBytes(ramTotal)}",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold, fontSize = 13.sp),
                    color = AgentColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                AgentSparkline(
                    points = listOf(0.45f, 0.48f, 0.50f, 0.52f, 0.55f, 0.54f, (ramPct / 100f).coerceAtLeast(0.25f)),
                    color = AgentColors.Accent,
                    height = 30.dp,
                )
            }
        }

        // Quick Actions card (matches mockup!)
        AgentPanel(padding = 12.dp) {
            Text("Quick Actions", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = AgentColors.Ink)
            Spacer(Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuickActionButton(
                    icon = Icons.Outlined.RestartAlt,
                    label = if (up) "Restart" else "Start NAS",
                    onClick = { onServerAction(if (up) NasServerAction.RESTART else NasServerAction.START) },
                    modifier = Modifier.weight(1f),
                )
                QuickActionButton(
                    icon = Icons.Outlined.QrCode2,
                    label = "Pair QR",
                    onClick = onOpenNetwork,
                    modifier = Modifier.weight(1f),
                )
                QuickActionButton(
                    icon = Icons.Outlined.Storage,
                    label = "Backups",
                    onClick = onOpenStorage,
                    modifier = Modifier.weight(1f),
                )
                QuickActionButton(
                    icon = Icons.Outlined.Terminal,
                    label = "Logs",
                    onClick = onOpenServer,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // Live Upload & Download Status — preserved right on the same Home screen!
        LiveTransfersDashboardSection(
            snapshot = liveTransfers,
            selectedFilter = transferFilter,
            onFilterChange = { transferFilter = it },
            onClearHistory = LiveTransferTracker::clearRecent,
        )

        AgentPanel {
            Text("Storage Overview", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(10.dp))
            val stats = state.storageStats
            val volumes = stats?.volumes
            if (!volumes.isNullOrEmpty()) {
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
            Text("Activity Log", style = MaterialTheme.typography.titleMedium)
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
private fun QuickActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(AgentControlShape)
            .background(AgentColors.Background)
            .border(1.dp, AgentColors.Border, AgentControlShape)
            .clickable { onClick() }
            .padding(vertical = 10.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(icon, contentDescription = label, tint = AgentColors.Action, modifier = Modifier.size(19.dp))
        Text(label, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = AgentColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
    val cpuPct = (state.monitor?.metrics?.cpuLoadPercent?.toFloat() ?: 0f).coerceIn(0f, 100f)
    val ramUsed = state.monitor?.metrics?.ramUsedBytes ?: state.localTelemetry?.ramUsedBytes ?: 0L
    val ramTotal = state.monitor?.metrics?.ramTotalBytes ?: state.localTelemetry?.ramTotalBytes ?: 0L
    val ramPct = if (ramTotal > 0L) ((ramUsed.toDouble() / ramTotal.toDouble()) * 100.0).toFloat().coerceIn(0f, 100f) else 0f

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AgentCanvasBrush)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Header with new Memory icon tile
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                AgentIconTile(icon = Icons.Outlined.Memory, tint = Color.White, backgroundColor = AgentColors.Action, size = 38.dp, iconSize = 20.dp)
                Column {
                    Text("Server Node", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold, fontSize = 20.sp), color = AgentColors.Ink)
                    Text("Port ${state.configuredPort} · ${state.localTelemetry?.cpuCores ?: 0} cores · Embedded NAS", style = MaterialTheme.typography.labelSmall, color = AgentColors.TextSecondary)
                }
            }
            AgentStatusDotBadge(label = if (supervisor.backendReachable) "Online" else "Offline", online = supervisor.backendReachable)
        }

        // 2x2 Control Deck
        AgentPanel(padding = 12.dp) {
            Text("Service Controls", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold), color = AgentColors.Ink)
            Spacer(Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ServerActionTile(Icons.Outlined.PlayArrow, "Start NAS", AgentColors.Success, AgentColors.SuccessBg, Modifier.weight(1f)) { onServerAction(NasServerAction.START) }
                ServerActionTile(Icons.Outlined.RestartAlt, "Restart", AgentColors.Action, AgentColors.ActionSoft, Modifier.weight(1f)) { onServerAction(NasServerAction.RESTART) }
            }
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ServerActionTile(Icons.Outlined.StopCircle, "Stop NAS", AgentColors.Danger, AgentColors.DangerBg, Modifier.weight(1f)) { onServerAction(NasServerAction.STOP) }
                ServerActionTile(Icons.Outlined.HealthAndSafety, "Health Check", AgentColors.Accent, AgentColors.AccentSoft, Modifier.weight(1f)) { onHealthCheck() }
            }
        }

        // Side-by-side CPU & RAM Telemetry Cards
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AgentPanel(modifier = Modifier.weight(1f), padding = 12.dp) {
                Text("CPU Load", fontSize = 11.sp, color = AgentColors.TextSecondary)
                Text(
                    if (cpuPct > 0f) "${cpuPct.toInt()}%" else "${state.localTelemetry?.cpuCores ?: 0}c",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = AgentColors.Ink,
                )
                Spacer(Modifier.height(6.dp))
                AgentSparkline(listOf(0.20f, 0.30f, 0.24f, 0.42f, 0.34f, 0.48f, (cpuPct / 100f).coerceAtLeast(0.2f)), AgentColors.Action, height = 34.dp)
            }
            AgentPanel(modifier = Modifier.weight(1f), padding = 12.dp) {
                Text("RAM Used", fontSize = 11.sp, color = AgentColors.TextSecondary)
                Text("${ramPct.toInt()}%", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = AgentColors.Action)
                Text("${formatBytes(ramUsed)} / ${formatBytes(ramTotal)}", fontSize = 10.sp, color = AgentColors.TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(8.dp))
                AgentSlimBar((ramPct / 100f).coerceIn(0f, 1f), color = AgentColors.Action)
            }
        }

        // Runtime Configuration Card
        AgentPanel(padding = 12.dp) {
            Text("Runtime Policy", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = AgentColors.Ink)
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Auto-restart on crash", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = AgentColors.Ink)
                    Text("Recover embedded server automatically", fontSize = 11.sp, color = AgentColors.TextMuted)
                }
                Switch(checked = state.autoRestartEnabled, onCheckedChange = onToggleAutoRestart)
            }
            HorizontalDivider(thickness = 1.dp, color = AgentColors.Divider)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Start on device boot", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = AgentColors.Ink)
                    Text("Launch supervisor after reboot", fontSize = 11.sp, color = AgentColors.TextMuted)
                }
                Switch(checked = state.autoStartOnBoot, onCheckedChange = onToggleBootStart)
            }
            HorizontalDivider(thickness = 1.dp, color = AgentColors.Divider)
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = portInput,
                    onValueChange = { portInput = it.filter(Char::isDigit).take(5) },
                    label = { Text("Server Port") },
                    singleLine = true,
                    shape = AgentControlShape,
                    colors = agentTextFieldColors(),
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = { portInput.toIntOrNull()?.let { if (it in 1024..65535) onSavePort(it) } },
                    shape = AgentControlShape,
                    colors = agentPrimaryButtonColors(),
                    modifier = Modifier.height(50.dp),
                ) {
                    Text("Save", color = Color.White, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // Dark Terminal Log Console
        AgentPanel(padding = 12.dp) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Outlined.Terminal, contentDescription = null, tint = AgentColors.Action, modifier = Modifier.size(18.dp))
                    Text("Live Console", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = AgentColors.Ink)
                }
                Row(
                    modifier = Modifier.clip(AgentControlShape).background(AgentColors.SurfaceMuted).padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    listOf(true to "Backend", false to "Agent").forEach { (isBackend, label) ->
                        val active = showBackendLogs == isBackend
                        Box(
                            modifier = Modifier
                                .clip(AgentControlShape)
                                .background(if (active) AgentColors.Card else Color.Transparent)
                                .clickable { showBackendLogs = isBackend }
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(label, fontSize = 11.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium, color = if (active) AgentColors.Action else AgentColors.TextSecondary)
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            val lines = if (showBackendLogs) state.backendLogs else state.agentLogs
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 120.dp, max = 220.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF0F172A))
                    .verticalScroll(rememberScrollState())
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                if (lines.isEmpty()) {
                    Text("Waiting for log events…", color = Color(0xFF64748B), fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                } else {
                    lines.take(40).forEach { line ->
                        Text(line, color = Color(0xFFCBD5E1), fontFamily = FontFamily.Monospace, fontSize = 10.sp, lineHeight = 14.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun ServerActionTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    bg: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Row(
        modifier = modifier
            .clip(AgentControlShape)
            .background(bg)
            .border(1.dp, tint.copy(alpha = 0.2f), AgentControlShape)
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(19.dp))
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = AgentColors.Ink, maxLines = 1)
    }
}

@Composable
fun AgentCopyBox(
    label: String,
    value: String,
    onCopy: (String) -> Unit,
    onOpen: ((String) -> Unit)? = null,
) {
    var copied by remember(value) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            kotlinx.coroutines.delay(1500L)
            copied = false
        }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(AgentControlShape)
            .background(AgentColors.ActionSoft)
            .border(1.dp, AgentColors.ActionBorder, AgentControlShape)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(label.uppercase(), fontSize = 9.sp, fontWeight = FontWeight.Bold, color = AgentColors.Action)
        Text(
            value,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = AgentColors.Ink,
            softWrap = true,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onOpen != null) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(AgentColors.Card)
                        .clickable { onOpen(value) }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        Icons.Outlined.OpenInNew,
                        contentDescription = "Open $label",
                        tint = AgentColors.Ink,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        "Open",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = AgentColors.Ink,
                    )
                }
                Spacer(Modifier.width(6.dp))
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (copied) AgentColors.SuccessBg else AgentColors.Card)
                    .clickable {
                        onCopy(value)
                        copied = true
                    }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                    contentDescription = if (copied) "Copied" else "Copy $label",
                    tint = if (copied) AgentColors.Success else AgentColors.Action,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    if (copied) "Copied" else "Copy",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (copied) AgentColors.Success else AgentColors.Action,
                )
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
    val liveNet by LiveTransferTracker.snapshot.collectAsState()
    val net = state.networkSnapshot
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val openUrl: (String) -> Unit = { target ->
        runCatching {
            val intent = android.content.Intent(
                android.content.Intent.ACTION_VIEW,
                android.net.Uri.parse(target),
            )
            ctx.startActivity(intent)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AgentCanvasBrush)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Header with new Router icon tile
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                AgentIconTile(icon = Icons.Outlined.Router, tint = Color.White, backgroundColor = AgentColors.Accent, size = 38.dp, iconSize = 20.dp)
                Column {
                    Text("Network Interface", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold, fontSize = 20.sp), color = AgentColors.Ink)
                    Text(net?.lanIp?.let { "Wi-Fi LAN · $it" } ?: "No Wi-Fi detected", style = MaterialTheme.typography.labelSmall, color = AgentColors.TextSecondary)
                }
            }
            IconButton(onClick = onRefreshNetwork, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Outlined.Refresh, contentDescription = "Refresh", tint = AgentColors.Ink)
            }
        }

        // Throughput & Live Stats Card
        AgentPanel(padding = 12.dp) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Live Throughput", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = AgentColors.Ink)
                Text("↑ ${formatBytes(liveNet.uploadSpeedBps)}/s  ↓ ${formatBytes(liveNet.downloadSpeedBps)}/s", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = AgentColors.Action)
            }
            Spacer(Modifier.height(8.dp))
            AgentSparkline(listOf(0.18f, 0.34f, 0.25f, 0.56f, 0.42f, 0.64f, 0.48f), AgentColors.Accent, height = 46.dp)
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(thickness = 1.dp, color = AgentColors.Divider)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text("Latency", fontSize = 10.sp, color = AgentColors.TextMuted)
                    Text(state.diagnostics?.let { "${it.tcpLatencyMs} ms" } ?: "—", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = AgentColors.Ink)
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Transfers", fontSize = 10.sp, color = AgentColors.TextMuted)
                    Text("${liveNet.activeUploads + liveNet.activeDownloads} live", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = AgentColors.Action)
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                    Text("Devices", fontSize = 10.sp, color = AgentColors.TextMuted)
                    Text("${state.devices.size}", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = AgentColors.Ink)
                }
            }
        }

        // Interfaces & Endpoints Card
        AgentPanel(padding = 12.dp) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Endpoints & Interfaces", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = AgentColors.Ink)
                AgentBadge(
                    label = if (!net?.lanIp.isNullOrBlank()) "Wi-Fi Connected" else "Offline",
                    tone = if (!net?.lanIp.isNullOrBlank()) BadgeTone.SUCCESS else BadgeTone.WARNING,
                )
            }
            Spacer(Modifier.height(10.dp))
            state.connectUrl?.let { url ->
                AgentCopyBox(
                    label = "Connect URL (User App)",
                    value = url,
                    onCopy = { clipboard.setText(androidx.compose.ui.text.AnnotatedString(it)) },
                    onOpen = openUrl,
                )
                Spacer(Modifier.height(8.dp))
                AgentCopyBox(
                    label = "Quick Msg Web URL (No Login)",
                    value = "$url/msg",
                    onCopy = { clipboard.setText(androidx.compose.ui.text.AnnotatedString(it)) },
                    onOpen = openUrl,
                )
                Spacer(Modifier.height(8.dp))
                AgentCopyBox(
                    label = "Movies Web URL (No Login)",
                    value = "$url/movies",
                    onCopy = { clipboard.setText(androidx.compose.ui.text.AnnotatedString(it)) },
                    onOpen = openUrl,
                )
                Spacer(Modifier.height(8.dp))
            }
            if (!net?.lanIp.isNullOrBlank()) {
                AgentCopyBox(label = "LAN / Wi-Fi IP", value = net!!.lanIp!!, onCopy = {
                    clipboard.setText(androidx.compose.ui.text.AnnotatedString(it))
                })
                Spacer(Modifier.height(8.dp))
            } else {
                MetricRow("LAN / Wi-Fi IP", "Not connected")
            }
            if (!net?.tailscaleIp.isNullOrBlank()) {
                AgentCopyBox(label = "Tailscale IP", value = net!!.tailscaleIp!!, onCopy = {
                    clipboard.setText(androidx.compose.ui.text.AnnotatedString(it))
                })
                Spacer(Modifier.height(8.dp))
            } else {
                HairlineDivider()
                MetricRow("Tailscale IP", "Optional")
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = magicDnsInput,
                    onValueChange = { magicDnsInput = it },
                    label = { Text("MagicDNS Host (optional)") },
                    singleLine = true,
                    shape = AgentControlShape,
                    colors = agentTextFieldColors(),
                    modifier = Modifier.weight(1f),
                )
                Button(onClick = { onSaveMagicDns(magicDnsInput) }, shape = AgentControlShape, colors = agentPrimaryButtonColors(), modifier = Modifier.height(50.dp)) {
                    Text("Save", color = Color.White, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // QR Pairing Card
        AgentPanel(padding = 12.dp) {
            Text("Device QR Pairing", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = AgentColors.Ink)
            Spacer(Modifier.height(8.dp))
            if (state.users.isNotEmpty()) {
                var expanded by remember { mutableStateOf(false) }
                val targetLabel = state.users.firstOrNull { it.id == selectedUserId }?.username ?: "Current (${state.currentUsername})"
                Box {
                    OutlinedButton(
                        onClick = { expanded = true },
                        shape = AgentControlShape,
                        colors = agentOutlinedButtonColors(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Pair account: $targetLabel", color = AgentColors.Ink)
                    }
                    PocketDropdownCard(
                        expanded = expanded,
                        onDismiss = { expanded = false },
                        headerTitle = "Select Account to Pair",
                        actions = state.users.filter { it.isActive }.map { u ->
                            DropdownCardAction(
                                label = u.username,
                                icon = Icons.Outlined.Person,
                                subtitle = u.role.replaceFirstChar { it.uppercase() },
                                onClick = { selectedUserId = u.id },
                            )
                        },
                    )
                }
                Spacer(Modifier.height(8.dp))
            }
            Button(
                onClick = { onGenerateQr(selectedUserId) },
                enabled = !state.busy,
                shape = AgentControlShape,
                colors = agentPrimaryButtonColors(),
                modifier = Modifier.fillMaxWidth().height(40.dp),
            ) {
                Icon(Icons.Outlined.QrCode2, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Generate Pairing QR", color = Color.White, fontWeight = FontWeight.SemiBold)
            }
            state.qrBitmap?.let { bmp ->
                Spacer(Modifier.height(12.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(AgentControlShape)
                        .background(Color.White)
                        .border(1.dp, AgentColors.Border, AgentControlShape)
                        .padding(14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(bitmap = bmp.asImageBitmap(), contentDescription = "Pairing QR", modifier = Modifier.size(196.dp))
                }
            }
        }

        // Diagnostics & Authorized Devices
        AgentPanel(padding = 12.dp) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Diagnostics & Devices", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = AgentColors.Ink)
                OutlinedButton(onClick = onRunDiagnostics, shape = AgentControlShape, colors = agentOutlinedButtonColors(), contentPadding = PaddingValues(horizontal = 10.dp), modifier = Modifier.height(32.dp)) {
                    Text("Run Test", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = AgentColors.Action)
                }
            }
            state.diagnostics?.let { d ->
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AgentBadge(if (d.tcpOk) "TCP OK (${d.tcpLatencyMs}ms)" else "TCP FAIL", if (d.tcpOk) BadgeTone.SUCCESS else BadgeTone.DANGER)
                    AgentBadge(if (d.healthOk) "API OK" else "API FAIL", if (d.healthOk) BadgeTone.SUCCESS else BadgeTone.DANGER)
                }
            }
            if (state.devices.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(thickness = 1.dp, color = AgentColors.Divider)
                state.devices.take(5).forEachIndexed { idx, dev ->
                    if (idx > 0) HairlineDivider()
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(dev.name, fontWeight = FontWeight.Medium, fontSize = 13.sp, color = AgentColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${dev.deviceType.uppercase()} · ${if (!dev.isAuthorized || dev.revokedAt != null) "Revoked" else "Authorized"}", fontSize = 11.sp, color = AgentColors.TextMuted)
                        }
                        if (dev.isAuthorized && dev.revokedAt == null) {
                            TextButton(onClick = { onRevokeDevice(dev.id) }) {
                                Text("Revoke", color = AgentColors.Danger, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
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
    val volumes = state.storageStats?.volumes.orEmpty()
    val totalCap = volumes.filter { it.mounted }.sumOf { it.totalBytes }
    val totalUsed = volumes.filter { it.mounted }.sumOf { it.usedBytes }
    val totalPct = if (totalCap > 0L) ((totalUsed.toDouble() / totalCap.toDouble()) * 100.0).toFloat() else 0f

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AgentCanvasBrush)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Header with new SdStorage icon tile
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                AgentIconTile(icon = Icons.Outlined.SdStorage, tint = Color.White, backgroundColor = AgentColors.Action, size = 38.dp, iconSize = 20.dp)
                Column {
                    Text("Storage Volumes", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold, fontSize = 20.sp), color = AgentColors.Ink)
                    Text(
                        if (totalCap > 0L) "${formatBytes(totalUsed)} / ${formatBytes(totalCap)} used (${totalPct.toInt()}%)" else "Inspecting mounted storage…",
                        style = MaterialTheme.typography.labelSmall,
                        color = AgentColors.TextSecondary,
                    )
                }
            }
            IconButton(onClick = onRefresh, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Outlined.Refresh, contentDescription = "Refresh", tint = AgentColors.Ink)
            }
        }

        // Capacity Hero Card
        if (totalCap > 0L) {
            AgentPanel(padding = 12.dp) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Array Health · ${volumes.count { it.mounted }} Mounted", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = AgentColors.Ink)
                    AgentBadge("Healthy", BadgeTone.SUCCESS)
                }
                Spacer(Modifier.height(10.dp))
                AgentSlimBar((totalPct / 100f).coerceIn(0f, 1f), color = AgentColors.Action)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text("Used", fontSize = 10.sp, color = AgentColors.TextMuted)
                        Text(formatBytes(totalUsed), fontWeight = FontWeight.Bold, fontSize = 13.sp, color = AgentColors.Ink)
                    }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Available", fontSize = 10.sp, color = AgentColors.TextMuted)
                        Text(formatBytes((totalCap - totalUsed).coerceAtLeast(0L)), fontWeight = FontWeight.Bold, fontSize = 13.sp, color = AgentColors.Success)
                    }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                        Text("PocketNode", fontSize = 10.sp, color = AgentColors.TextMuted)
                        Text(formatBytes(state.storageStats?.activeBytes ?: 0L), fontWeight = FontWeight.Bold, fontSize = 13.sp, color = AgentColors.Action)
                    }
                }
            }
        }

        // Mounted Volume Cards
        volumes.forEach { vol ->
            val ratio = if (vol.totalBytes > 0L) (vol.usedBytes.toDouble() / vol.totalBytes.toDouble()).toFloat().coerceIn(0f, 1f) else 0f
            AgentPanel(padding = 12.dp) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AgentIconTile(icon = Icons.Outlined.Storage, size = 30.dp, iconSize = 16.dp)
                        Text(vol.label, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = AgentColors.Ink)
                    }
                    AgentBadge(
                        label = if (!vol.configured) "Unconfigured" else if (vol.mounted) "Mounted" else "Offline",
                        tone = if (vol.mounted && !vol.lowStorage) BadgeTone.SUCCESS else if (vol.lowStorage) BadgeTone.DANGER else BadgeTone.WARNING,
                    )
                }
                if (vol.mounted) {
                    Spacer(Modifier.height(10.dp))
                    AgentSlimBar(ratio, color = if (vol.lowStorage) AgentColors.Danger else AgentColors.Accent)
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text("Used", fontSize = 10.sp, color = AgentColors.TextMuted)
                            Text(formatBytes(vol.usedBytes), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = AgentColors.Ink)
                        }
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Free", fontSize = 10.sp, color = AgentColors.TextMuted)
                            Text(formatBytes(vol.freeBytes), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = AgentColors.Ink)
                        }
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                            Text("PocketNode", fontSize = 10.sp, color = AgentColors.TextMuted)
                            Text(formatBytes(vol.pocketnodeBytes), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = AgentColors.Action)
                        }
                    }
                } else {
                    Spacer(Modifier.height(6.dp))
                    Text(vol.error ?: "Volume unavailable", style = MaterialTheme.typography.bodySmall, color = AgentColors.TextMuted)
                }
            }
        }

        // Backups Card
        AgentPanel(padding = 12.dp) {
            Text("Backups & Snapshots", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = AgentColors.Ink)
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { onCreateBackup(false) },
                    enabled = !state.busy,
                    shape = AgentControlShape,
                    colors = agentOutlinedButtonColors(),
                    modifier = Modifier.weight(1f).height(40.dp),
                ) {
                    Text("DB Backup", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = AgentColors.Ink)
                }
                Button(
                    onClick = { onCreateBackup(true) },
                    enabled = !state.busy,
                    shape = AgentControlShape,
                    colors = agentPrimaryButtonColors(),
                    modifier = Modifier.weight(1f).height(40.dp),
                ) {
                    Text("Full Backup", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                }
            }
            if (state.backups.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                state.backups.take(5).forEachIndexed { idx, b ->
                    if (idx > 0) HairlineDivider()
                    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(b.filename, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = AgentColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(b.createdAt.take(10), fontSize = 10.sp, color = AgentColors.TextMuted)
                        }
                        Text(formatBytes(b.sizeBytes), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = AgentColors.TextSecondary)
                    }
                }
            }
        }

        // SD Card Path Setting
        AgentPanel(padding = 12.dp) {
            Text("External SD Path", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = AgentColors.Ink)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = sdPathInput,
                    onValueChange = { sdPathInput = it },
                    label = { Text("SD Card Mount Path") },
                    singleLine = true,
                    shape = AgentControlShape,
                    colors = agentTextFieldColors(),
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = { onSaveSetting("sd_card_path", sdPathInput.trim()) },
                    shape = AgentControlShape,
                    colors = agentPrimaryButtonColors(),
                    modifier = Modifier.height(50.dp),
                ) {
                    Text("Save", color = Color.White, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}