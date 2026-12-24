package com.pocketnode.agent.ui

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketnode.agent.server.LiveTransferTracker
import com.pocketnode.agent.widget.PocketNodeMediumWidgetProvider
import com.pocketnode.agent.widget.PocketNodeSmallWidgetProvider
import com.pocketnode.agent.widget.PocketNodeWidgetUpdater
import com.pocketnode.core.network.models.UserDto
import com.pocketnode.core.ui.components.*
import com.pocketnode.core.ui.theme.PocketThemeMode
import com.pocketnode.core.ui.theme.PocketThemeState
import com.pocketnode.core.ui.theme.savePocketThemeMode

private enum class MoreSection { MENU, USERS, DEVICES_AUDIT, SETTINGS, WIDGETS }

@Composable
fun MoreScreen(
    state: AgentUiState,
    onCreateUser: (String, String, String, String, Long) -> Unit,
    onToggleUserActive: (UserDto) -> Unit,
    onUpdateUserAccount: (String, String?, String?, String?, Long?) -> Unit,
    onDeleteUser: (String) -> Unit,
    onRevokeDevice: (String) -> Unit,
    onAuthorizeDevice: (String) -> Unit,
    onSaveSetting: (String, String) -> Unit,
    onSignOut: () -> Unit,
    onLocalFactoryReset: (String, String, String) -> Unit = { _, _, _ -> },
) {
    var section by remember { mutableStateOf(MoreSection.MENU) }

    when (section) {
        MoreSection.MENU -> MoreMenu(
            state = state,
            onNavigate = { section = it },
            onSignOut = onSignOut,
        )
        MoreSection.USERS -> UsersManagementScreen(
            state = state,
            onBack = { section = MoreSection.MENU },
            onCreateUser = onCreateUser,
            onToggleUserActive = onToggleUserActive,
            onUpdateUserAccount = onUpdateUserAccount,
            onDeleteUser = onDeleteUser,
        )
        MoreSection.DEVICES_AUDIT -> DevicesAndAuditScreen(
            state = state,
            onBack = { section = MoreSection.MENU },
            onRevokeDevice = onRevokeDevice,
            onAuthorizeDevice = onAuthorizeDevice,
        )
        MoreSection.SETTINGS -> SettingsScreen(
            state = state,
            onBack = { section = MoreSection.MENU },
            onSaveSetting = onSaveSetting,
            onLocalFactoryReset = onLocalFactoryReset,
        )
        MoreSection.WIDGETS -> WidgetsGalleryScreen(
            state = state,
            onBack = { section = MoreSection.MENU },
        )
    }
}

@Composable
private fun MoreMenu(
    state: AgentUiState,
    onNavigate: (MoreSection) -> Unit,
    onSignOut: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AgentCanvasBrush)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AgentPageHeader("Agent Settings")

        // Server/Admin identity card matching mockup
        AgentPanel(padding = 14.dp) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AgentIconTile(
                    icon = Icons.Outlined.AdminPanelSettings,
                    tint = androidx.compose.ui.graphics.Color.White,
                    backgroundColor = AgentColors.Action,
                    size = 42.dp,
                    iconSize = 22.dp,
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        state.currentUsername.ifBlank { "Owner" }.replaceFirstChar { it.uppercase() },
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = AgentColors.Ink,
                    )
                    Text(
                        "${state.currentRole.replaceFirstChar { it.uppercase() }} · ${state.serverUrl}",
                        style = MaterialTheme.typography.bodySmall,
                        color = AgentColors.TextSecondary,
                    )
                }
                AgentStatusDotBadge(label = if (state.serverReachable) "Online" else "Offline", online = state.serverReachable)
            }
        }

        // Grouped settings menu matching mockup
        AgentPanel(padding = 0.dp) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onNavigate(MoreSection.USERS) }
                    .padding(horizontal = 14.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Group, contentDescription = null, tint = AgentColors.TextSecondary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Users & Quotas", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = AgentColors.Ink)
                    Text("Accounts, roles, quotas and access (${state.users.size})", style = MaterialTheme.typography.labelSmall, color = AgentColors.TextMuted)
                }
                Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = AgentColors.TextMuted, modifier = Modifier.size(18.dp))
            }
            HorizontalDivider(thickness = 1.dp, color = AgentColors.Divider)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onNavigate(MoreSection.DEVICES_AUDIT) }
                    .padding(horizontal = 14.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Security, contentDescription = null, tint = AgentColors.TextSecondary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Devices & Audit Logs", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = AgentColors.Ink)
                    Text("Authorized devices and security events (${state.devices.size})", style = MaterialTheme.typography.labelSmall, color = AgentColors.TextMuted)
                }
                Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = AgentColors.TextMuted, modifier = Modifier.size(18.dp))
            }
            HorizontalDivider(thickness = 1.dp, color = AgentColors.Divider)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onNavigate(MoreSection.WIDGETS) }
                    .padding(horizontal = 14.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Widgets, contentDescription = null, tint = AgentColors.Action, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Home Screen Widgets", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = AgentColors.Ink)
                    Text("Add dark 2×2 & 4×2 live telemetry widgets", style = MaterialTheme.typography.labelSmall, color = AgentColors.TextMuted)
                }
                Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = AgentColors.TextMuted, modifier = Modifier.size(18.dp))
            }
            HorizontalDivider(thickness = 1.dp, color = AgentColors.Divider)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onNavigate(MoreSection.SETTINGS) }
                    .padding(horizontal = 14.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Tune, contentDescription = null, tint = AgentColors.TextSecondary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("NAS Settings", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = AgentColors.Ink)
                    Text("Storage paths, security and battery optimization", style = MaterialTheme.typography.labelSmall, color = AgentColors.TextMuted)
                }
                Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = AgentColors.TextMuted, modifier = Modifier.size(18.dp))
            }
        }

        AgentPanel(padding = 12.dp) {
            val ctxTheme = LocalContext.current
            val currentTheme by com.pocketnode.core.ui.theme.ThemeManager.mode.collectAsState()
            com.pocketnode.core.ui.theme.ThemeSelectorRow(
                selected = currentTheme,
                onSelect = { com.pocketnode.core.ui.theme.ThemeManager.setMode(ctxTheme, it) },
            )
        }

        // Red Sign Out row matching mockup
        AgentPanel(padding = 0.dp) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSignOut() }
                    .padding(horizontal = 14.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Outlined.PowerSettingsNew, contentDescription = null, tint = AgentColors.Danger, modifier = Modifier.size(20.dp))
                Text("Sign Out of Agent", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = AgentColors.Danger)
            }
        }
    }
}

@Composable
private fun UsersManagementScreen(
    state: AgentUiState,
    onBack: () -> Unit,
    onCreateUser: (String, String, String, String, Long) -> Unit,
    onToggleUserActive: (UserDto) -> Unit,
    onUpdateUserAccount: (String, String?, String?, String?, Long?) -> Unit,
    onDeleteUser: (String) -> Unit,
) {
    var showCreate by remember { mutableStateOf(false) }
    var editingUser by remember { mutableStateOf<UserDto?>(null) }
    var deletingUser by remember { mutableStateOf<UserDto?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.Outlined.ArrowBack, contentDescription = "Back")
            }
            Text("Users & Quotas", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Button(onClick = { showCreate = true }) { Text("New User") }
        }

        state.users.forEach { user ->
            AgentPanel {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(user.username, style = MaterialTheme.typography.titleMedium)
                        Text(
                            "${user.role.uppercase()} • ${formatBytes(user.usedBytes)} / ${if (user.quotaBytes > 0) formatBytes(user.quotaBytes) else "Unlimited"}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    AgentBadge(
                        label = if (user.isActive) "Active" else "Disabled",
                        tone = if (user.isActive) BadgeTone.SUCCESS else BadgeTone.DANGER,
                    )
                }
                if (user.role != "owner") {
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { editingUser = user }) { Text("Edit") }
                        OutlinedButton(onClick = { onToggleUserActive(user) }) {
                            Text(if (user.isActive) "Disable" else "Enable")
                        }
                        if (state.currentRole == "owner") {
                            TextButton(onClick = { deletingUser = user }) {
                                Text("Delete", color = AgentColors.Danger)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreate) {
        var uName by remember { mutableStateOf("") }
        var dName by remember { mutableStateOf("") }
        var pwd by remember { mutableStateOf("") }
        var showPwd by remember { mutableStateOf(false) }
        var role by remember { mutableStateOf("user") }
        var quotaGb by remember { mutableStateOf("10") }

        AlertDialog(
            onDismissRequest = { showCreate = false },
            shape = RoundedCornerShape(8.dp),
            containerColor = AgentColors.Card,
            titleContentColor = AgentColors.Ink,
            textContentColor = AgentColors.Ink,
            title = { Text("Create User Account") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = uName, onValueChange = { uName = it }, label = { Text("Username") }, singleLine = true)
                    OutlinedTextField(value = dName, onValueChange = { dName = it }, label = { Text("Display Name") }, singleLine = true)
                    OutlinedTextField(
                        value = pwd,
                        onValueChange = { pwd = it },
                        label = { Text("Password (min 8 chars)") },
                        visualTransformation = if (showPwd) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = { com.pocketnode.core.ui.components.PasswordEyeToggle(visible = showPwd, onToggle = { showPwd = !showPwd }) },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = quotaGb,
                        onValueChange = { quotaGb = it.filter(Char::isDigit) },
                        label = { Text("Quota (GB, 0=unlimited)") },
                        singleLine = true,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = role == "user", onClick = { role = "user" }, label = { Text("User") })
                        FilterChip(selected = role == "admin", onClick = { role = "admin" }, label = { Text("Admin") })
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onCreateUser(uName, pwd, dName, role, quotaGb.toLongOrNull() ?: 10L)
                        showCreate = false
                    },
                    enabled = uName.length >= 3 && pwd.length >= 8,
                ) { Text("Create", fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = { showCreate = false }) { Text("Cancel") }
            },
        )
    }

    editingUser?.let { target ->
        var username by remember(target.id) { mutableStateOf(target.username) }
        var password by remember(target.id) { mutableStateOf("") }
        var showPassword by remember(target.id) { mutableStateOf(false) }
        var role by remember(target.id) { mutableStateOf(target.role) }
        var quotaGb by remember(target.id) {
            mutableStateOf((target.quotaBytes / (1024L * 1024L * 1024L)).toString())
        }
        AlertDialog(
            onDismissRequest = { editingUser = null },
            shape = RoundedCornerShape(12.dp),
            containerColor = AgentColors.Card,
            title = { Text("Edit user") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = { Text("Username") },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("New password (leave blank to keep)") },
                        singleLine = true,
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = { com.pocketnode.core.ui.components.PasswordEyeToggle(visible = showPassword, onToggle = { showPassword = !showPassword }) },
                    )
                    OutlinedTextField(
                        value = quotaGb,
                        onValueChange = { quotaGb = it.filter(Char::isDigit) },
                        label = { Text("Quota (GB, 0=unlimited)") },
                        singleLine = true,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = role == "user", onClick = { role = "user" }, label = { Text("User") })
                        FilterChip(selected = role == "admin", onClick = { role = "admin" }, label = { Text("Admin") })
                    }
                    Text("Leave password blank to keep the current password.", style = MaterialTheme.typography.bodySmall, color = AgentColors.TextMuted)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onUpdateUserAccount(
                            target.id,
                            username.trim().takeIf { it != target.username },
                            password.takeIf { it.isNotBlank() },
                            role.takeIf { it != target.role },
                            quotaGb.toLongOrNull(),
                        )
                        editingUser = null
                    }
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editingUser = null }) { Text("Cancel") } },
        )
    }

    deletingUser?.let { target ->
        ConfirmActionDialog(
            title = "Delete User",
            message = "Permanently delete '${target.username}' and all their database records?",
            confirmLabel = "Delete",
            isDestructive = true,
            onConfirm = {
                onDeleteUser(target.id)
                deletingUser = null
            },
            onDismiss = { deletingUser = null },
        )
    }
}

@Composable
private fun DevicesAndAuditScreen(
    state: AgentUiState,
    onBack: () -> Unit,
    onRevokeDevice: (String) -> Unit,
    onAuthorizeDevice: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Outlined.ArrowBack, contentDescription = "Back") }
            Text("Devices & Security Audit", style = MaterialTheme.typography.titleMedium)
        }

        AgentPanel {
            Text("Registered Devices", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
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
                        Text("${dev.deviceType} • ${dev.tailscaleIp ?: "Local"}", style = MaterialTheme.typography.bodySmall)
                    }
                    if (dev.isAuthorized) {
                        TextButton(onClick = { onRevokeDevice(dev.id) }) {
                            Text("Revoke", color = AgentColors.Danger)
                        }
                    } else {
                        TextButton(onClick = { onAuthorizeDevice(dev.id) }) {
                            Text("Authorize", color = AgentColors.Action)
                        }
                    }
                }
            }
        }

        AgentPanel {
            Text("Audit & Security Log", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            state.auditLogs.take(40).forEachIndexed { idx, log ->
                if (idx > 0) HairlineDivider()
                Column(modifier = Modifier.padding(vertical = 6.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(log.action, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        AgentBadge(
                            label = log.status,
                            tone = when (log.status) {
                                "success" -> BadgeTone.SUCCESS
                                "blocked" -> BadgeTone.DANGER
                                else -> BadgeTone.WARNING
                            },
                        )
                    }
                    if (!log.detail.isNullOrBlank()) {
                        Text(log.detail!!, style = MaterialTheme.typography.bodySmall)
                    }
                    Text("${log.ipAddress ?: "local"} • ${log.createdAt}", style = MaterialTheme.typography.bodySmall, color = AgentColors.TextMuted)
                }
            }
        }
    }
}

@Composable
private fun SettingsScreen(
    state: AgentUiState,
    onBack: () -> Unit,
    onSaveSetting: (String, String) -> Unit,
    onLocalFactoryReset: (String, String, String) -> Unit = { _, _, _ -> },
) {
    val context = LocalContext.current
    val pm = remember { context.getSystemService(PowerManager::class.java) }
    val ignoringBattery = remember { pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false }
    var lowStorageThresh by remember {
        mutableStateOf(state.settingsList.firstOrNull { it.key == "low_storage_threshold_percent" }?.value ?: "90")
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Outlined.ArrowBack, contentDescription = "Back") }
            Text("NAS Settings", style = MaterialTheme.typography.titleMedium)
        }

        AgentPanel {
            Text("Appearance", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            val themeMode = PocketThemeState.mode
            listOf(
                Triple(PocketThemeMode.DEFAULT, "Default", "Standard appearance (unchanged)"),
                Triple(PocketThemeMode.LIGHT, "Light", "Always light"),
                Triple(PocketThemeMode.DARK, "Dark", "Dark surfaces, bright readable text"),
            ).forEach { (mode, label, desc) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { savePocketThemeMode(context, mode) }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = themeMode == mode,
                        onClick = { savePocketThemeMode(context, mode) },
                    )
                    Column(Modifier.weight(1f)) {
                        Text(label, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = AgentColors.Ink)
                        Text(desc, style = MaterialTheme.typography.bodySmall, color = AgentColors.TextSecondary)
                    }
                }
            }
        }

        AgentPanel {
            Text("Oppo Android 11 Power & Background", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            MetricRow(
                "Battery Optimization",
                if (ignoringBattery) "Exempt (Recommended)" else "Restricted",
                valueColor = if (ignoringBattery) AgentColors.Success else AgentColors.Warning,
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = {
                    val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                        data = Uri.parse("package:${context.packageName}")
                    }
                    runCatching { context.startActivity(intent) }
                },
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.fillMaxWidth().height(40.dp),
            ) {
                Text("Request Battery Exemption")
            }
        }

        AgentPanel {
            Text("Alerts & Quotas", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = lowStorageThresh,
                onValueChange = { lowStorageThresh = it.filter(Char::isDigit) },
                label = { Text("Low Storage Alert Threshold (%)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { onSaveSetting("low_storage_threshold_percent", lowStorageThresh) },
                shape = AgentControlShape,
                colors = agentPrimaryButtonColors(),
                modifier = Modifier.fillMaxWidth().height(40.dp),
            ) {
                Text("Save Threshold")
            }
        }

        // Owner-only: wipe this server back to fresh and create a new admin.
        // (Also available pre-login if the owner is locked out entirely.)
        if (state.currentRole == "owner") {
            FactoryResetPanel(
                busy = state.recoveryBusy,
                onFactoryReset = onLocalFactoryReset,
            )
        }
    }
}

@Composable
private fun WidgetsGalleryScreen(
    state: AgentUiState,
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val live by LiveTransferTracker.snapshot.collectAsState()
    var statusMsg by remember { mutableStateOf<String?>(null) }

    val ramPct = (state.localTelemetry?.ramUsedPercent ?: 0f).toInt().coerceIn(0, 100)
    val disk = state.localTelemetry?.volumes?.firstOrNull { it.mounted }
    val diskPct = if (disk != null && disk.totalBytes > 0L) {
        ((disk.usedBytes.toDouble() / disk.totalBytes.toDouble()) * 100.0).toInt().coerceIn(0, 100)
    } else 0
    val running = state.embeddedRunning || state.serverReachable

    fun pinWidget(cls: Class<*>, label: String) {
        PocketNodeWidgetUpdater.updateAll(ctx)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val provider = ComponentName(ctx, cls)
            if (mgr.isRequestPinAppWidgetSupported) {
                mgr.requestPinAppWidget(provider, null, null)
                statusMsg = "Pin prompt opened for $label."
            } else {
                statusMsg = "Long-press your home screen → Widgets → PocketNode Agent to add $label."
            }
        } else {
            statusMsg = "Long-press your home screen → Widgets → PocketNode Agent to add $label."
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AgentCanvasBrush)
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.Outlined.ArrowBack, contentDescription = "Back", tint = AgentColors.Ink)
            }
            AgentPageHeader("Home Screen Widgets")
        }

        statusMsg?.let { msg ->
            AgentPanel(padding = 10.dp) {
                Text(msg, style = MaterialTheme.typography.bodySmall, color = AgentColors.Action)
            }
        }

        // 2x2 Small Widget Preview
        Text("SMALL WIDGET (2×2) · QUICK HEALTH", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = AgentColors.TextSecondary)
        Column(
            modifier = Modifier
                .width(196.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF0F172A))
                .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(16.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(if (running) Color(0xFF10B981) else Color(0xFFEF4444)))
                    Text("PocketNode", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Text(if (running) "ONLINE" else "OFFLINE", color = Color(0xFF94A3B8), fontSize = 9.sp)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text("$ramPct%", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Text("RAM Used", color = Color(0xFF94A3B8), fontSize = 10.sp)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("Disk $diskPct%", color = Color(0xFFE2E8F0), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    Text("${live.activeUploads + live.activeDownloads} live", color = Color(0xFF60A5FA), fontSize = 10.sp)
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (running) Color(0xFF052E16) else Color(0xFF450A0A))
                    .padding(vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (running) "HEALTHY · 0 Alerts" else "SERVER OFFLINE",
                    color = if (running) Color(0xFF34D399) else Color(0xFFF87171),
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Button(
            onClick = { pinWidget(PocketNodeSmallWidgetProvider::class.java, "Status (2×2)") },
            shape = AgentControlShape,
            colors = agentPrimaryButtonColors(),
            modifier = Modifier.fillMaxWidth().height(40.dp),
        ) {
            Icon(Icons.Outlined.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Add 2×2 Widget to Home Screen", color = Color.White, fontWeight = FontWeight.SemiBold)
        }

        Spacer(Modifier.height(4.dp))

        // 4x2 Medium Widget Preview
        Text("MEDIUM WIDGET (4×2) · TELEMETRY & CONTROLS", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = AgentColors.TextSecondary)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF0F172A))
                .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(16.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(if (running) Color(0xFF10B981) else Color(0xFFEF4444)))
                    Column {
                        Text("PocketNode NAS", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text(
                            if (running) "ONLINE · Monitoring active" else "OFFLINE · Tap Restart NAS",
                            color = if (running) Color(0xFF34D399) else Color(0xFFF87171),
                            fontSize = 9.sp,
                        )
                    }
                }
                Text("↑ ${live.activeUploads}  ↓ ${live.activeDownloads}", color = Color(0xFF60A5FA), fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("RAM", color = Color(0xFF94A3B8), fontSize = 10.sp)
                    Text("$ramPct%", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
                AgentSlimBar(ramPct / 100f, color = Color(0xFF2563EB))
            }
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Storage", color = Color(0xFF94A3B8), fontSize = 10.sp)
                    Text("$diskPct%", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
                AgentSlimBar(diskPct / 100f, color = Color(0xFF10B981))
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Open Console" to Color(0xFFE2E8F0), "Restart NAS" to Color(0xFFE2E8F0), "Refresh" to Color(0xFF60A5FA)).forEach { (label, fg) ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(26.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xFF1E293B))
                            .border(1.dp, Color(0xFF334155), RoundedCornerShape(6.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(label, color = fg, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        Button(
            onClick = { pinWidget(PocketNodeMediumWidgetProvider::class.java, "Telemetry (4×2)") },
            shape = AgentControlShape,
            colors = agentPrimaryButtonColors(),
            modifier = Modifier.fillMaxWidth().height(40.dp),
        ) {
            Icon(Icons.Outlined.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Add 4×2 Widget to Home Screen", color = Color.White, fontWeight = FontWeight.SemiBold)
        }

        OutlinedButton(
            onClick = {
                PocketNodeWidgetUpdater.updateAll(ctx)
                statusMsg = "All placed widgets refreshed with live telemetry."
            },
            shape = AgentControlShape,
            colors = agentOutlinedButtonColors(),
            modifier = Modifier.fillMaxWidth().height(40.dp),
        ) {
            Icon(Icons.Outlined.Refresh, contentDescription = null, tint = AgentColors.Ink, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Refresh All Placed Widgets", color = AgentColors.Ink, fontWeight = FontWeight.SemiBold)
        }
    }
}
