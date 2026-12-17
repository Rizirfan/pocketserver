package com.pocketnode.agent.service

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

object AgentLogBuffer {
    private val entries = CopyOnWriteArrayList<String>()
    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    fun log(level: String, message: String) {
        val line = "${fmt.format(Date())} | $level | $message"
        entries.add(line)
        while (entries.size > 200) {
            entries.removeAt(0)
        }
    }

    fun snapshot(): List<String> = entries.toList().reversed()
}
