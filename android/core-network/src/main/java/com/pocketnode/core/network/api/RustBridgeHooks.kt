package com.pocketnode.core.network.api

/**
 * Callback hooks wired at app startup by [com.pocketnode.agent.rust.NativeAgentBridge]
 * so `core-network` calls directly into the Rust engine via JNI without Retrofit/OkHttp/ZXing.
 */
object RustBridgeHooks {
    @Volatile
    var apiDispatcher: ((method: String, path: String, query: String, token: String?, bodyJson: String?) -> Pair<Int, String>)? = null

    @Volatile
    var qrPixelGenerator: ((content: String, sizePx: Int) -> IntArray)? = null
}
