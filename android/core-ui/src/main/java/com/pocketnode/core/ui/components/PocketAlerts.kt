package com.pocketnode.core.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material.icons.outlined.SyncProblem
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object PocketAlertColors {
    val PrimaryBlue = Color(0xFF2563EB)
    val CriticalRed = Color(0xFFDC2626)
    val WarningAmber = Color(0xFFD97706)
    val SuccessGreen = Color(0xFF16A34A)
    val SurfaceWhite = Color(0xFFFFFFFF)
    val SurfaceSubtle = Color(0xFFF8FAFC)
    val SurfaceMuted = Color(0xFFF1F5F9)
    val Border = Color(0xFFE2E8F0)
    val TextPrimary = Color(0xFF1E293B)
    val TextSecondary = Color(0xFF475569)
    val CriticalSurface = Color(0xFFFEF2F2)
    val CriticalBorder = Color(0xFFFECACA)
    val WarningSurface = Color(0xFFFFFBEB)
    val WarningBorder = Color(0xFFFDE68A)
    val SuccessSurface = Color(0xFFF0FDF4)
    val SuccessBorder = Color(0xFFBBF7D0)
    val InfoSurface = Color(0xFFEFF6FF)
    val InfoBorder = Color(0xFFBFDBFE)
}

enum class PocketAlertVariant { CRITICAL, WARNING, SUCCESS, INFO }
data class PocketAlertAction(val label: String, val onClick: () -> Unit)

private data class AlertStyle(val surface: Color, val border: Color, val accent: Color, val icon: ImageVector)

private fun alertStyle(variant: PocketAlertVariant, iconOverride: ImageVector?): AlertStyle {
    val base = when (variant) {
        PocketAlertVariant.CRITICAL -> AlertStyle(PocketAlertColors.CriticalSurface, PocketAlertColors.CriticalBorder, PocketAlertColors.CriticalRed, Icons.Outlined.Dns)
        PocketAlertVariant.WARNING -> AlertStyle(PocketAlertColors.WarningSurface, PocketAlertColors.WarningBorder, PocketAlertColors.WarningAmber, Icons.Outlined.WarningAmber)
        PocketAlertVariant.SUCCESS -> AlertStyle(PocketAlertColors.SuccessSurface, PocketAlertColors.SuccessBorder, PocketAlertColors.SuccessGreen, Icons.Outlined.CheckCircle)
        PocketAlertVariant.INFO -> AlertStyle(PocketAlertColors.InfoSurface, PocketAlertColors.InfoBorder, PocketAlertColors.PrimaryBlue, Icons.Outlined.Info)
    }
    return if (iconOverride != null) base.copy(icon = iconOverride) else base
}

@Composable
fun PocketAlertCard(
    variant: PocketAlertVariant,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    progress: Float? = null,
    progressLabel: String? = null,
    primaryAction: PocketAlertAction? = null,
    secondaryAction: PocketAlertAction? = null,
    onDismiss: (() -> Unit)? = null,
    primaryActionOutlined: Boolean = false,
    actionsStackedEnd: Boolean = true,
) {
    val style = alertStyle(variant, icon)
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier.fillMaxWidth().clip(shape).background(style.surface).border(BorderStroke(1.dp, style.border), shape).padding(16.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(style.icon, contentDescription = null, tint = style.accent, modifier = Modifier.padding(top = 2.dp).size(24.dp))
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, color = PocketAlertColors.TextPrimary, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text(message, color = PocketAlertColors.TextSecondary, fontSize = 13.sp, lineHeight = 18.sp)
                }
                if (onDismiss != null) {
                    IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.Close, contentDescription = "Dismiss", tint = PocketAlertColors.TextSecondary, modifier = Modifier.size(20.dp))
                    }
                }
            }
            if (progress != null) {
                Spacer(Modifier.height(12.dp))
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(999.dp)), color = style.accent, trackColor = Color(0xFFFDE68A).copy(alpha = 0.7f))
                    if (!progressLabel.isNullOrBlank()) { Spacer(Modifier.width(12.dp)); Text(progressLabel, color = style.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                }
            }
            if (primaryAction != null || secondaryAction != null) {
                Spacer(Modifier.height(16.dp))
                if (actionsStackedEnd) {
                    Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
                        if (primaryAction != null) {
                            if (primaryActionOutlined) {
                                OutlinedButton(onClick = primaryAction.onClick, modifier = Modifier.heightIn(min = 48.dp), shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, style.accent), colors = ButtonDefaults.outlinedButtonColors(contentColor = style.accent)) { Text(primaryAction.label, fontWeight = FontWeight.SemiBold) }
                            } else {
                                Button(onClick = primaryAction.onClick, modifier = Modifier.heightIn(min = 48.dp), shape = RoundedCornerShape(10.dp), colors = ButtonDefaults.buttonColors(containerColor = style.accent, contentColor = Color.White)) { Text(primaryAction.label, fontWeight = FontWeight.SemiBold) }
                            }
                        }
                        if (secondaryAction != null) {
                            TextButton(onClick = secondaryAction.onClick, modifier = Modifier.heightIn(min = 48.dp)) { Text(secondaryAction.label, color = PocketAlertColors.TextSecondary, fontWeight = FontWeight.Medium) }
                        }
                    }
                } else {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                        if (primaryAction != null) {
                            TextButton(onClick = primaryAction.onClick, modifier = Modifier.heightIn(min = 48.dp)) { Text(primaryAction.label, color = style.accent, fontWeight = FontWeight.SemiBold) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PocketActionCard(
    title: String,
    message: String,
    primaryAction: PocketAlertAction,
    modifier: Modifier = Modifier,
    icon: ImageVector = Icons.Outlined.CloudUpload,
    iconTint: Color = PocketAlertColors.PrimaryBlue,
    secondaryAction: PocketAlertAction? = null,
    primaryOutlined: Boolean = false,
    primaryColor: Color = PocketAlertColors.PrimaryBlue,
) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = modifier.fillMaxWidth().clip(shape).background(PocketAlertColors.SurfaceWhite).border(BorderStroke(1.dp, PocketAlertColors.Border), shape).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(modifier = Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)).background(PocketAlertColors.SurfaceMuted), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text(title, color = PocketAlertColors.TextPrimary, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(message, color = PocketAlertColors.TextSecondary, fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(16.dp))
        if (primaryOutlined) {
            OutlinedButton(onClick = primaryAction.onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, PocketAlertColors.Border), colors = ButtonDefaults.outlinedButtonColors(contentColor = PocketAlertColors.TextPrimary)) { Text(primaryAction.label, fontWeight = FontWeight.SemiBold) }
        } else {
            Button(onClick = primaryAction.onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = RoundedCornerShape(10.dp), colors = ButtonDefaults.buttonColors(containerColor = primaryColor, contentColor = Color.White)) { Text(primaryAction.label, fontWeight = FontWeight.SemiBold) }
        }
        if (secondaryAction != null) {
            Spacer(Modifier.height(4.dp))
            TextButton(onClick = secondaryAction.onClick, modifier = Modifier.heightIn(min = 48.dp).fillMaxWidth()) { Text(secondaryAction.label, color = PocketAlertColors.TextSecondary, fontWeight = FontWeight.Medium) }
        }
    }
}

@Composable
fun PocketStatusBanner(
    variant: PocketAlertVariant,
    message: String,
    actionLabel: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
) {
    val style = alertStyle(variant, icon)
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier.fillMaxWidth().clip(shape).background(style.surface).border(BorderStroke(1.dp, style.border), shape).padding(horizontal = 16.dp, vertical = 8.dp).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(style.icon, contentDescription = null, tint = style.accent, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(message, color = PocketAlertColors.TextPrimary, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        TextButton(onClick = onAction, modifier = Modifier.heightIn(min = 48.dp)) { Text(actionLabel, color = style.accent, fontWeight = FontWeight.SemiBold, fontSize = 13.sp) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PocketConfirmBottomSheet(
    title: String,
    message: String,
    confirmLabel: String,
    dismissLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    destructive: Boolean = true,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = PocketAlertColors.SurfaceWhite,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        dragHandle = { Box(Modifier.padding(top = 12.dp, bottom = 8.dp).width(40.dp).height(4.dp).clip(RoundedCornerShape(999.dp)).background(PocketAlertColors.Border)) },
    ) {
        Column(modifier = modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(top = 8.dp, bottom = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, color = PocketAlertColors.TextPrimary, fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(message, color = PocketAlertColors.TextSecondary, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(24.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Button(onClick = onDismiss, modifier = Modifier.weight(1f).heightIn(min = 48.dp), shape = RoundedCornerShape(10.dp), colors = ButtonDefaults.buttonColors(containerColor = PocketAlertColors.PrimaryBlue, contentColor = Color.White)) { Text(dismissLabel, fontWeight = FontWeight.SemiBold, maxLines = 1) }
                OutlinedButton(onClick = onConfirm, modifier = Modifier.weight(1f).heightIn(min = 48.dp), shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, if (destructive) PocketAlertColors.CriticalRed else PocketAlertColors.Border), colors = ButtonDefaults.outlinedButtonColors(contentColor = if (destructive) PocketAlertColors.CriticalRed else PocketAlertColors.TextPrimary)) { Text(confirmLabel, fontWeight = FontWeight.SemiBold, maxLines = 1) }
            }
        }
    }
}

/* Preset examples matching the spec */

@Composable
fun ServerConnectionLostAlert(onRetry: () -> Unit, onNetworkDiagnostics: () -> Unit, modifier: Modifier = Modifier) {
    PocketAlertCard(
        variant = PocketAlertVariant.CRITICAL,
        title = "Server Connection Lost",
        message = "PocketNode went offline at 17:42. Check your local network or power supply.",
        icon = Icons.Outlined.Dns,
        primaryAction = PocketAlertAction("Retry Connection", onRetry),
        secondaryAction = PocketAlertAction("Network Diagnostics", onNetworkDiagnostics),
        actionsStackedEnd = true,
        modifier = modifier,
    )
}

@Composable
fun StorageNearlyFullAlert(usedPercent: Int = 94, freeLabel: String = "4.2 GB left", onManageStorage: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    PocketAlertCard(
        variant = PocketAlertVariant.WARNING,
        title = "Storage Nearly Full ($freeLabel)",
        message = "PocketNode server disk is reaching maximum capacity. Auto-backups may pause.",
        icon = Icons.Outlined.WarningAmber,
        progress = usedPercent / 100f,
        progressLabel = "$usedPercent%",
        primaryAction = PocketAlertAction("Manage Storage", onManageStorage),
        onDismiss = onDismiss,
        primaryActionOutlined = true,
        actionsStackedEnd = false,
        modifier = modifier,
    )
}

@Composable
fun SyncInterruptedAlert(failedCount: Int, onRetryAll: () -> Unit, modifier: Modifier = Modifier) {
    PocketAlertCard(
        variant = PocketAlertVariant.WARNING,
        title = "Sync Interrupted",
        message = "$failedCount files failed to transfer. Tap to view failed queue.",
        icon = Icons.Outlined.SyncProblem,
        primaryAction = PocketAlertAction("Retry All", onRetryAll),
        primaryActionOutlined = false,
        actionsStackedEnd = false,
        modifier = modifier,
    )
}

@Composable
fun AutoBackupActionCard(onTurnOn: () -> Unit, onNotNow: () -> Unit, modifier: Modifier = Modifier) {
    PocketActionCard(title = "Auto-Backup Photos & Videos", message = "Instantly sync new camera media to your private cloud node over Wi-Fi.", icon = Icons.Outlined.CloudUpload, iconTint = PocketAlertColors.PrimaryBlue, primaryAction = PocketAlertAction("Turn On Auto-Backup", onTurnOn), secondaryAction = PocketAlertAction("Not Now", onNotNow), modifier = modifier)
}

@Composable
fun NewNodeFoundActionCard(ip: String = "192.168.1.142", onConnect: () -> Unit, onIgnore: () -> Unit, modifier: Modifier = Modifier) {
    PocketActionCard(title = "New PocketNode Found on Wi-Fi", message = "IP: $ip · Strong Signal", icon = Icons.Outlined.Router, iconTint = Color(0xFF0F766E), primaryAction = PocketAlertAction("Connect to Node", onConnect), secondaryAction = PocketAlertAction("Ignore", onIgnore), modifier = modifier)
}

@Composable
fun FreeUpSpaceActionCard(spaceLabel: String = "4.8 GB", onFreeUp: () -> Unit, modifier: Modifier = Modifier) {
    PocketActionCard(title = "$spaceLabel can be freed up", message = "These files are already safely backed up to your PocketNode.", icon = Icons.Outlined.PhoneAndroid, iconTint = PocketAlertColors.TextSecondary, primaryAction = PocketAlertAction("Free Up Space", onFreeUp), primaryOutlined = true, modifier = modifier)
}

@Composable
fun UploadSuccessBanner(count: Int, onViewFiles: () -> Unit, modifier: Modifier = Modifier) {
    PocketStatusBanner(PocketAlertVariant.SUCCESS, "$count items uploaded successfully", "View Files", onViewFiles, modifier = modifier)
}

@Composable
fun FirmwareUpdateBanner(version: String = "2.4", onUpdate: () -> Unit, modifier: Modifier = Modifier) {
    PocketStatusBanner(PocketAlertVariant.INFO, "Firmware Update $version Available", "Update Now", onUpdate, modifier = modifier)
}

@Composable
fun UploadPausedBanner(onResume: () -> Unit, modifier: Modifier = Modifier) {
    PocketStatusBanner(PocketAlertVariant.WARNING, "Upload paused: Waiting for Wi-Fi", "Resume", onResume, modifier = modifier)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DisconnectNodeBottomSheet(onKeepConnected: () -> Unit, onDisconnect: () -> Unit, onDismiss: () -> Unit = onKeepConnected) {
    PocketConfirmBottomSheet(
        title = "Disconnect PocketNode Server?",
        message = "You will lose remote access to your private cloud storage. Local files will remain accessible offline.",
        confirmLabel = "Disconnect Server",
        dismissLabel = "Keep Connected",
        onConfirm = onDisconnect,
        onDismiss = onDismiss,
        destructive = true,
    )
}
