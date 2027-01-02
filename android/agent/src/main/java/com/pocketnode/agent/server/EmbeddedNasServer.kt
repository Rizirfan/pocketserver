package com.pocketnode.agent.server

import android.content.Context
import com.pocketnode.agent.rust.NativeAgentBridge
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject

data class EmbeddedServerState(
    val running: Boolean = false,
    val port: Int = 8443,
    val error: String? = null,
    val startedAtMs: Long = 0L,
)

enum class NasServerAction { START, STOP, RESTART }

/**
 * Thin Android facade over the Rust NAS HTTP server (`libpocket_agent.so`).
 */
class EmbeddedNasServer(private val appContext: Context, private val portProvider: () -> Int) {

    val isRunning: Boolean
        get() = runCatching {
            JSONObject(NativeAgentBridge.nativeGetServerState()).optBoolean("running", false)
        }.getOrDefault(false)

    @Synchronized
    fun start(): EmbeddedServerState {
        NativeAgentBridge.ensureInitialized(appContext)
        val port = portProvider()
        val state = parseState(NativeAgentBridge.nativeStartServer(port))
        _state.value = state
        return state
    }

    @Synchronized
    fun stop() {
        NativeAgentBridge.ensureInitialized(appContext)
        _state.value = parseState(NativeAgentBridge.nativeStopServer())
    }

    @Synchronized
    fun restart(): EmbeddedServerState {
        NativeAgentBridge.ensureInitialized(appContext)
        val port = portProvider()
        val state = parseState(NativeAgentBridge.nativeRestartServer(port))
        _state.value = state
        return state
    }

    private fun parseState(raw: String): EmbeddedServerState {
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return EmbeddedServerState()
        return EmbeddedServerState(
            running = obj.optBoolean("running", false),
            port = obj.optInt("port", 8443),
            error = obj.optString("error").takeIf { it.isNotBlank() && !obj.isNull("error") },
            startedAtMs = obj.optLong("started_at_ms", 0L),
        )
    }

    companion object {
        private val _state = MutableStateFlow(EmbeddedServerState())
        val state: StateFlow<EmbeddedServerState> = _state

        fun syncState() {
            val raw = runCatching { NativeAgentBridge.nativeGetServerState() }.getOrNull() ?: return
            val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return
            _state.value = EmbeddedServerState(
                running = obj.optBoolean("running", false),
                port = obj.optInt("port", 8443),
                error = obj.optString("error").takeIf { it.isNotBlank() && !obj.isNull("error") },
                startedAtMs = obj.optLong("started_at_ms", 0L),
            )
        }
    }
}
