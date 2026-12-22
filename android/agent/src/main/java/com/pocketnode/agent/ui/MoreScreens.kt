package com.pocketnode.agent.ui

import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.pocketnode.core.network.models.UserDto
import com.pocketnode.core.ui.components.*

private enum class MoreSection { MENU, USERS, DEVICES_AUDIT, SETTINGS }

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
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AgentPageHeader("Administration")

        AgentPanel {
            MetricRow("Signed In", "${state.currentUsername} (${state.currentRole})")
            HairlineDivider()
            MetricRow("Endpoint", state.serverUrl)
        }

        AgentPanel {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onNavigate(MoreSection.USERS) }
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AgentIconTile(icon = Icons.Outlined.Group)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Users & Quotas", style = MaterialTheme.typography.titleMedium)
                    Text("Create accounts, roles, quotas and access", style = MaterialTheme.typography.bodySmall)
                }
                Icon(Icons.Outlined.ChevronRight, contentDescription = null)
            }
            HairlineDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onNavigate(MoreSection.DEVICES_AUDIT) }
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AgentIconTile(icon = Icons.Outlined.Security)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Devices & Audit Logs", style = MaterialTheme.typography.titleMedium)
                    Text("Authorized devices, logins and security events", style = MaterialTheme.typography.bodySmall)
                }
                Icon(Icons.Outlined.ChevronRight, contentDescription = null)
            }
            HairlineDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onNavigate(MoreSection.SETTINGS) }
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AgentIconTile(icon = Icons.Outlined.Settings)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("NAS Settings", style = MaterialTheme.typography.titleMedium)
                    Text("Storage paths, security and battery optimization", style = MaterialTheme.typography.bodySmall)
                }
                Icon(Icons.Outlined.ChevronRight, contentDescription = null)
            }
        }

        OutlinedButton(
            onClick = onSignOut,
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier.fillMaxWidth().height(40.dp),
        ) {
            Text("Sign Out of Agent", color = AgentColors.Danger)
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
        var role by remember { mutableStateOf("user") }
        var quotaGb by remember { mutableStateOf("10") }

        AlertDialog(
            onDismissRequest = { showCreate = false },
            shape = RoundedCornerShape(8.dp),
            containerColor = androidx.compose.ui.graphics.Color.White,
            titleContentColor = androidx.compose.ui.graphics.Color.Black,
            textContentColor = androidx.compose.ui.graphics.Color.Black,
            title = { Text("Create User Account") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = uName, onValueChange = { uName = it }, label = { Text("Username") }, singleLine = true)
                    OutlinedTextField(value = dName, onValueChange = { dName = it }, label = { Text("Display Name") }, singleLine = true)
                    OutlinedTextField(
                        value = pwd,
                        onValueChange = { pwd = it },
                        label = { Text("Password (min 8 chars)") },
                        visualTransformation = PasswordVisualTransformation(),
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
                        visualTransformation = PasswordVisualTransformation(),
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
    }
}
