package com.pocketnode.core.network.auth

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.pocketnode.core.network.api.ServerUrls
import com.pocketnode.core.network.models.TokenResponseDto
import java.util.UUID

class SecureSessionStore(context: Context, prefsName: String = "pocketnode_secure_prefs") {

    private val prefs: SharedPreferences = run {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            prefsName,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    fun getOrCreateDeviceIdentifier(): String {
        val existing = prefs.getString(KEY_DEVICE_IDENTIFIER, null)
        if (!existing.isNullOrBlank()) return existing
        val created = "pn-${UUID.randomUUID()}"
        prefs.edit().putString(KEY_DEVICE_IDENTIFIER, created).apply()
        return created
    }

    var serverUrl: String
        // Blank until the user pastes/scans a server URL (User app) — the Agent
        // app explicitly defaults itself to loopback. See AgentViewModel.
        get() = prefs.getString(KEY_SERVER_URL, "") ?: ""
        set(value) {
            prefs.edit().putString(KEY_SERVER_URL, ServerUrls.normalizeForStorage(value)).apply()
        }

    var accessToken: String?
        get() = prefs.getString(KEY_ACCESS_TOKEN, null)
        set(value) {
            prefs.edit().putString(KEY_ACCESS_TOKEN, value).apply()
        }

    var refreshToken: String?
        get() = prefs.getString(KEY_REFRESH_TOKEN, null)
        set(value) {
            prefs.edit().putString(KEY_REFRESH_TOKEN, value).apply()
        }

    var userId: String?
        get() = prefs.getString(KEY_USER_ID, null)
        set(value) {
            prefs.edit().putString(KEY_USER_ID, value).apply()
        }

    var username: String?
        get() = prefs.getString(KEY_USERNAME, null)
        set(value) {
            prefs.edit().putString(KEY_USERNAME, value).apply()
        }

    var userRole: String?
        get() = prefs.getString(KEY_USER_ROLE, null)
        set(value) {
            prefs.edit().putString(KEY_USER_ROLE, value).apply()
        }

    var deviceId: String?
        get() = prefs.getString(KEY_DEVICE_ID, null)
        set(value) {
            prefs.edit().putString(KEY_DEVICE_ID, value).apply()
        }

    var autoRestartEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_RESTART, true)
        set(value) {
            prefs.edit().putBoolean(KEY_AUTO_RESTART, value).apply()
        }

    var autoStartOnBoot: Boolean
        get() = prefs.getBoolean(KEY_AUTO_BOOT, false)
        set(value) {
            prefs.edit().putBoolean(KEY_AUTO_BOOT, value).apply()
        }

    var configuredPort: Int
        get() = prefs.getInt(KEY_SERVER_PORT, 8443)
        set(value) {
            prefs.edit().putInt(KEY_SERVER_PORT, value).apply()
        }

    var magicDnsName: String
        get() = prefs.getString(KEY_MAGIC_DNS, "") ?: ""
        set(value) {
            prefs.edit().putString(KEY_MAGIC_DNS, value.trim()).apply()
        }

    var serverId: String
        get() = prefs.getString(KEY_SERVER_ID, "") ?: ""
        set(value) {
            prefs.edit().putString(KEY_SERVER_ID, value.trim()).apply()
        }

    var serverStoppedManually: Boolean
        get() = prefs.getBoolean(KEY_SERVER_STOPPED_MANUALLY, false)
        set(value) {
            prefs.edit().putBoolean(KEY_SERVER_STOPPED_MANUALLY, value).apply()
        }

    fun isSignedIn(): Boolean = !accessToken.isNullOrBlank() && !refreshToken.isNullOrBlank()

    fun saveSession(tokens: TokenResponseDto) {
        prefs.edit()
            .putString(KEY_ACCESS_TOKEN, tokens.accessToken)
            .putString(KEY_REFRESH_TOKEN, tokens.refreshToken)
            .putString(KEY_USER_ID, tokens.user.id)
            .putString(KEY_USERNAME, tokens.user.username)
            .putString(KEY_USER_ROLE, tokens.user.role)
            .putString(KEY_DEVICE_ID, tokens.deviceId)
            .apply()
    }

    fun clearSession() {
        prefs.edit()
            .remove(KEY_ACCESS_TOKEN)
            .remove(KEY_REFRESH_TOKEN)
            .remove(KEY_USER_ID)
            .remove(KEY_USERNAME)
            .remove(KEY_USER_ROLE)
            .remove(KEY_DEVICE_ID)
            .apply()
    }

    companion object {
        private const val KEY_DEVICE_IDENTIFIER = "device_identifier"
        private const val KEY_SERVER_URL = "server_url"
        private const val KEY_ACCESS_TOKEN = "access_token"
        private const val KEY_REFRESH_TOKEN = "refresh_token"
        private const val KEY_USER_ID = "user_id"
        private const val KEY_USERNAME = "username"
        private const val KEY_USER_ROLE = "user_role"
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_AUTO_RESTART = "auto_restart"
        private const val KEY_AUTO_BOOT = "auto_boot"
        private const val KEY_SERVER_PORT = "server_port"
        private const val KEY_MAGIC_DNS = "magic_dns"
        private const val KEY_SERVER_ID = "server_id"
        private const val KEY_SERVER_STOPPED_MANUALLY = "server_stopped_manually"
    }
}
