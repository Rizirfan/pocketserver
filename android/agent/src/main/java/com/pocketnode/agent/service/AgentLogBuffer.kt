package com.pocketnode.agent.service

import com.pocketnode.agent.rust.NativeAgentBridge
import org.json.JSONArray

object AgentLogBuffer {
    fun log(level: String, message: String) {
        runCatching { NativeAgentBridge.nativeLog(level, message) }
    }

    fun snapshot(): List<String> = runCatching {
        val arr = JSONArray(NativeAgentBridge.nativeGetLogs())
        (0 until arr.length()).map { arr.getString(it) }
    }.getOrDefault(emptyList())
}
