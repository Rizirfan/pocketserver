package com.pocketnode.core.network.api

import com.google.gson.JsonParser
import retrofit2.HttpException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException

/**
 * Normalizes user-entered server addresses so the most common "ill-connected"
 * pastes just work:
 *  - `192.168.1.50`            → `http://192.168.1.50:8443`
 *  - `192.168.1.50:8443`       → `http://192.168.1.50:8443`
 *  - `http://192.168.1.50:8443/` / `.../api/v1` → `http://192.168.1.50:8443`
 *  - `http://192.168.1.50`     → `http://192.168.1.50:8443` (Agent default port)
 */
object ServerUrls {
    const val DEFAULT_AGENT_PORT = 8443

    /** Storage/display form: no trailing slash, "" when blank. */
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

    /** Retrofit base-url form: normalized, exactly one trailing slash. Blank stays blank (callers guard). */
    fun normalize(raw: String): String {
        val stored = normalizeForStorage(raw)
        return if (stored.isBlank()) "" else "$stored/"
    }

    /** True for loopback addresses that only work on the server phone itself. */
    fun isLoopback(url: String): Boolean =
        url.contains("127.0.0.1") || url.contains("localhost", ignoreCase = true)

    /** Extracts the explicit port from a normalized URL, or [DEFAULT_AGENT_PORT] if absent. */
    fun extractPort(raw: String): Int = try {
        val uri = URI(normalizeForStorage(raw))
        if (uri.port in 1..65535) uri.port else DEFAULT_AGENT_PORT
    } catch (_: Exception) {
        DEFAULT_AGENT_PORT
    }

    /** Extracts the host from a normalized URL, or null if invalid. */
    fun extractHost(raw: String): String? = try {
        URI(normalizeForStorage(raw)).host?.takeIf { it.isNotBlank() }
    } catch (_: Exception) {
        null
    }
}

/** Turns raw network/HTTP failures into actionable connection messages. */
object ApiErrors {
    fun userMessage(ex: Throwable, serverUrl: String): String {
        val target = serverUrl.ifBlank { "the server" }
        return when (ex) {
            is HttpException -> {
                val detail = serverDetail(ex)
                val base = when (ex.code()) {
                    401 -> "Sign-in rejected — wrong username/password, or the pairing code expired. (HTTP 401)"
                    403 -> "Access denied by the server — this account may be disabled, or pairing was revoked. (HTTP 403)"
                    404 -> "Server at $target responded, but the requested API was not found — check the address/port and that PocketNode Agent (same version) is running. (HTTP 404)"
                    in 500..599 -> "The server responded with an error. (HTTP ${ex.code()})"
                    else -> "Server error. (HTTP ${ex.code()})"
                }
                if (detail.isNotBlank()) "$base $detail" else base
            }
            is IllegalArgumentException ->
                "Server URL is blank — paste the connect URL from PocketNode Agent (Network tab), e.g. http://192.168.1.50:8443."
            is SocketTimeoutException, is ConnectException, is UnknownHostException, is IOException ->
                "Cannot connect to $target. Check: both phones are on the same Wi-Fi, " +
                    "PocketNode Agent is open with the server Started, and the address matches Agent → Network → connect URL."
            else -> "Connection failed at $target: ${ex.message ?: ex.javaClass.simpleName}"
        }
    }

    private fun serverDetail(ex: HttpException): String {
        val raw = runCatching { ex.response()?.errorBody()?.string() }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: return ""
        return runCatching {
            val obj = JsonParser.parseString(raw).asJsonObject
            val detail = obj.get("detail") ?: obj.get("message")
            when {
                detail == null -> ""
                detail.isJsonObject -> detail.asJsonObject.get("message")?.asString.orEmpty()
                else -> detail.asString
            }
        }.getOrNull().orEmpty()
    }
}
