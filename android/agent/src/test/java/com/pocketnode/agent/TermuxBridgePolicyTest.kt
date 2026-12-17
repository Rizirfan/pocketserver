package com.pocketnode.agent

import com.pocketnode.agent.service.TermuxBridge
import org.junit.Assert.*
import org.junit.Test

class TermuxBridgePolicyTest {

    @Test
    fun onlyAllowlistedScriptsExist() {
        val scripts = TermuxBridge.AllowedAction.entries.map { it.scriptName }.toSet()
        assertEquals(
            setOf("start_backend.sh", "stop_backend.sh", "restart_backend.sh", "status_backend.sh"),
            scripts,
        )
    }
}
