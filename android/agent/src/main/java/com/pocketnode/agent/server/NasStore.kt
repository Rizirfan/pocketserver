package com.pocketnode.agent.server

import android.content.Context
import com.pocketnode.agent.rust.NativeAgentBridge
import java.io.File

/**
 * Storage path helpers delegating physical directory management to Rust.
 */
object NasStore {
    const val DB_NAME = "pocketnode_nas.db"

    fun hasAllFilesAccess(context: Context): Boolean = NativeAgentBridge.hasAllFilesAccess()

    fun primaryRoot(context: Context): File = NativeAgentBridge.primaryRoot(context)

    fun ensureCategoryDirs(context: Context) {
        runCatching {
            NativeAgentBridge.ensureInitialized(context)
            NativeAgentBridge.nativeEnsureCategoryDirs()
        }
    }
}
