package com.pocketnode.agent.service

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

/**
 * Restricted Agent-to-Termux integration.
 * Only fixed, allowlisted PocketNode scripts can be invoked via Termux's RUN_COMMAND API.
 * Arbitrary shell execution is intentionally impossible.
 */
object TermuxBridge {
    private const val TERMUX_PACKAGE = "com.termux"
    private const val RUN_COMMAND_SERVICE = "com.termux.app.RunCommandService"
    private const val ACTION_RUN_COMMAND = "com.termux.RUN_COMMAND"
    private const val TERMUX_BIN_DIR = "/data/data/com.termux/files/home/.pocketnode/bin"

    enum class AllowedAction(val scriptName: String, val label: String) {
        START("start_backend.sh", "Start Backend"),
        STOP("stop_backend.sh", "Stop Backend"),
        RESTART("restart_backend.sh", "Restart Backend"),
        STATUS("status_backend.sh", "Check Backend Status"),
    }

    data class BridgeResult(
        val dispatched: Boolean,
        val message: String,
    )

    fun isTermuxInstalled(context: Context): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(TERMUX_PACKAGE, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(TERMUX_PACKAGE, 0)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun hasRunCommandPermission(context: Context): Boolean {
        return context.checkSelfPermission("com.termux.permission.RUN_COMMAND") == PackageManager.PERMISSION_GRANTED
    }

    fun executeAllowedAction(
        context: Context,
        action: AllowedAction,
        port: Int,
    ): BridgeResult {
        if (!isTermuxInstalled(context)) {
            AgentLogBuffer.log("WARN", "Termux package not installed; cannot dispatch ${action.scriptName}")
            return BridgeResult(false, "Termux is not installed on this device.")
        }

        val scriptPath = "$TERMUX_BIN_DIR/${action.scriptName}"
        val intent = Intent(ACTION_RUN_COMMAND).apply {
            component = ComponentName(TERMUX_PACKAGE, RUN_COMMAND_SERVICE)
            putExtra("com.termux.RUN_COMMAND_PATH", scriptPath)
            putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf(port.toString()))
            putExtra("com.termux.RUN_COMMAND_WORKDIR", "/data/data/com.termux/files/home/.pocketnode")
            putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
            putExtra("com.termux.RUN_COMMAND_SESSION_ACTION", "0")
        }

        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
            AgentLogBuffer.log("INFO", "Dispatched Termux script: ${action.scriptName} (port=$port)")
            BridgeResult(true, "Dispatched '${action.label}' to Termux.")
        } catch (sec: SecurityException) {
            AgentLogBuffer.log("ERROR", "Termux RUN_COMMAND permission denied: ${sec.message}")
            BridgeResult(
                false,
                "Termux RUN_COMMAND permission denied. Enable 'allow-external-apps=true' in ~/.termux/termux.properties and grant permission.",
            )
        } catch (ex: Exception) {
            AgentLogBuffer.log("ERROR", "Failed to invoke Termux bridge: ${ex.message}")
            BridgeResult(false, "Termux bridge error: ${ex.message ?: "unknown"}")
        }
    }
}
