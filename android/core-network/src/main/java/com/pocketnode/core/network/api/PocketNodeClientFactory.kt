package com.pocketnode.core.network.api

import com.google.gson.GsonBuilder
import com.pocketnode.core.network.auth.SecureSessionStore
import com.pocketnode.core.network.models.RefreshRequestDto
import com.pocketnode.core.network.models.TokenResponseDto
import okhttp3.Authenticator
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.Route
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class PocketNodeClientFactory(
    private val sessionStore: SecureSessionStore,
    private val onSessionInvalidated: (() -> Unit)? = null,
) {
    private val gson = GsonBuilder().create()
    private val refreshLock = Any()
    private val apiCache = ConcurrentHashMap<String, PocketNodeApi>()
    // Keep idle sockets strictly below EmbeddedNasServer's 30s Keep-Alive timeout
    // so OkHttp retires idle connections before the server closes them.
    private val connectionPool = ConnectionPool(8, 20, TimeUnit.SECONDS)

    private val sharedAuthClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionPool(connectionPool)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .addInterceptor { chain ->
                val token = sessionStore.accessToken
                val req = if (!token.isNullOrBlank()) {
                    chain.request().newBuilder()
                        .header("Authorization", "Bearer $token")
                        .build()
                } else {
                    chain.request()
                }
                chain.proceed(req)
            }
            .authenticator(TokenRefreshAuthenticator())
            .build()
    }

    private val sharedProbeClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .build()
    }

    /** Shared authenticated OkHttpClient for Coil image loading and Media3 video streaming. */
    val okHttpClient: OkHttpClient get() = sharedAuthClient

    /** Drops idle/stale sockets immediately after switching Wi-Fi/cellular networks. */
    fun evictConnections() {
        connectionPool.evictAll()
    }

    fun mediaUrlFor(fileId: String, inline: Boolean = true): String {
        val baseUrl = normalizeBaseUrl(sessionStore.serverUrl)
        return "${baseUrl}api/v1/files/$fileId/download?inline=$inline"
    }

    fun thumbnailUrlFor(fileId: String): String {
        val baseUrl = normalizeBaseUrl(sessionStore.serverUrl)
        return "${baseUrl}api/v1/files/$fileId/thumbnail"
    }

    private fun normalizeBaseUrl(raw: String): String {
        val normalized = ServerUrls.normalize(raw)
        require(normalized.isNotBlank()) {
            "Server URL is blank — paste the connect URL from PocketNode Agent (Network tab)."
        }
        return normalized
    }

    fun buildOkHttpClient(includeAuth: Boolean = true): OkHttpClient {
        if (includeAuth) return sharedAuthClient
        return OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    fun createApi(baseUrlOverride: String? = null): PocketNodeApi {
        val baseUrl = normalizeBaseUrl(baseUrlOverride ?: sessionStore.serverUrl)
        return apiCache.getOrPut(baseUrl) {
            Retrofit.Builder()
                .baseUrl(baseUrl)
                .client(sharedAuthClient)
                .addConverterFactory(GsonConverterFactory.create(gson))
                .build()
                .create(PocketNodeApi::class.java)
        }
    }

    /** Short-timeout unauthenticated health probe used during LAN auto-discovery. */
    fun createProbeApi(baseUrl: String): PocketNodeApi {
        val normalized = normalizeBaseUrl(baseUrl)
        return Retrofit.Builder()
            .baseUrl(normalized)
            .client(sharedProbeClient)
            .addConverterFactory(GsonConverterFactory.create(gson))
            .build()
            .create(PocketNodeApi::class.java)
    }

    private inner class TokenRefreshAuthenticator : Authenticator {
        override fun authenticate(route: Route?, response: Response): Request? {
            if (responseCount(response) >= 2) {
                return null
            }
            val path = response.request.url.encodedPath
            if (path.endsWith("/auth/login") || path.endsWith("/auth/refresh") || path.endsWith("/auth/bootstrap")) {
                return null
            }

            synchronized(refreshLock) {
                val requestToken = response.request.header("Authorization")?.removePrefix("Bearer ")?.trim()
                val currentToken = sessionStore.accessToken
                if (!currentToken.isNullOrBlank() && currentToken != requestToken) {
                    return response.request.newBuilder()
                        .header("Authorization", "Bearer $currentToken")
                        .build()
                }

                val refreshToken = sessionStore.refreshToken ?: run {
                    sessionStore.clearSession()
                    onSessionInvalidated?.invoke()
                    return null
                }

                val baseUrl = normalizeBaseUrl(sessionStore.serverUrl)
                val refreshBody = gson.toJson(RefreshRequestDto(refreshToken))
                    .toRequestBody("application/json".toMediaType())

                val refreshClient = OkHttpClient.Builder()
                    .connectTimeout(10, TimeUnit.SECONDS)
                    .readTimeout(15, TimeUnit.SECONDS)
                    .build()

                val refreshReq = Request.Builder()
                    .url("${baseUrl}api/v1/auth/refresh")
                    .post(refreshBody)
                    .build()

                return try {
                    refreshClient.newCall(refreshReq).execute().use { res ->
                        if (res.code == 401 || res.code == 403) {
                            sessionStore.clearSession()
                            onSessionInvalidated?.invoke()
                            null
                        } else if (!res.isSuccessful) {
                            null
                        } else {
                            val bodyStr = res.body?.string() ?: return null
                            val newTokens = gson.fromJson(bodyStr, TokenResponseDto::class.java)
                            sessionStore.saveSession(newTokens)
                            response.request.newBuilder()
                                .header("Authorization", "Bearer ${newTokens.accessToken}")
                                .build()
                        }
                    }
                } catch (_: Exception) {
                    null
                }
            }
        }

        private fun responseCount(response: Response): Int {
            var count = 1
            var prior = response.priorResponse
            while (prior != null) {
                count++
                prior = prior.priorResponse
            }
            return count
        }
    }
}
