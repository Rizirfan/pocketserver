package com.pocketnode.core.network.api

import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException

class ApiHttpException(val code: Int, val rawBody: String = "") :
    IOException("HTTP $code")

object ServerUrls {
    const val DEFAULT_AGENT_PORT = 8443

    fun normalizeForStorage(raw: String): String {
        var u = raw.trim().replace(Regex("\\s+"), "")
        if (u.isBlank()) return ""
        u = u.trimEnd('/')
        for (suffix in listOf("/api/v1", "/api")) {
            if (u.endsWith(suffix, ignoreCase = true)) {
                u = u.dropLast(suffix.length).trimEnd('/')
                break
            }
        }
        if (!u.startsWith("http://", ignoreCase = true) && !u.startsWith("https://", ignoreCase = true)) {
            u = "http://$u"
        }
        return try {
            val uri = URI(u)
            val host = uri.host ?: return u
            if (uri.port != -1) {
                u
            } else {
                val path = uri.path?.takeIf { it.isNotBlank() && it != "/" } ?: ""
                "${uri.scheme}://$host:$DEFAULT_AGENT_PORT$path"
            }
        } catch (_: Exception) {
            u
        }
    }

    fun normalize(raw: String): String {
        val stored = normalizeForStorage(raw)
        return if (stored.isBlank()) "" else "$stored/"
    }

    fun isLoopback(url: String): Boolean =
        url.contains("127.0.0.1") || url.contains("localhost", ignoreCase = true)

    fun extractPort(raw: String): Int = try {
        val uri = URI(normalizeForStorage(raw))
        if (uri.port in 1..65535) uri.port else DEFAULT_AGENT_PORT
    } catch (_: Exception) {
        DEFAULT_AGENT_PORT
    }

    fun extractHost(raw: String): String? = try {
        URI(normalizeForStorage(raw)).host?.takeIf { it.isNotBlank() }
    } catch (_: Exception) {
        null
    }
}

object ApiErrors {
    fun userMessage(ex: Throwable, serverUrl: String): String {
        val target = serverUrl.ifBlank { "the server" }
        return when (ex) {
            is ApiHttpException -> {
                val detail = serverDetail(ex.rawBody)
                val base = when (ex.code) {
                    401 -> "Sign-in rejected — wrong username/password, or the pairing code expired. (HTTP 401)"
                    403 -> "Access denied by the server — this account may be disabled, or pairing was revoked. (HTTP 403)"
                    404 -> "Server at $target responded, but the requested API was not found — check the address/port and that Pock Agent (same version) is running. (HTTP 404)"
                    in 500..599 -> "The server responded with an error. (HTTP ${ex.code})"
                    else -> "Server error. (HTTP ${ex.code})"
                }
                if (detail.isNotBlank()) "$base $detail" else base
            }
            is IllegalArgumentException ->
                "Server URL is blank — paste the connect URL from Pock Agent (Network tab), e.g. http://192.168.1.50:8443."
            is SocketTimeoutException, is ConnectException, is UnknownHostException, is IOException ->
                "Cannot connect to $target. Check: both phones are on the same Wi-Fi, " +
                    "Pock Agent is open with the server Started, and the address matches Agent → Network → connect URL."
            else -> "Connection failed at $target: ${ex.message ?: ex.javaClass.simpleName}"
        }
    }

    private fun serverDetail(raw: String): String {
        if (raw.isBlank()) return ""
        return runCatching {
            val obj = JSONObject(raw)
            val detail = obj.opt("detail") ?: obj.opt("message")
            when (detail) {
                is JSONObject -> detail.optString("message", "")
                is String -> detail
                else -> ""
            }
        }.getOrDefault("")
    }
}
