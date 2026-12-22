package com.daex.android.framework

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

interface DaexCoreMemory {
    suspend fun getMemoryContent(): String
    suspend fun overwriteMemory(content: String)
}

/**
 * Manual, user-edited markdown notes injected across chats on this phone.
 * Auto-curation was removed because the 2B model repeatedly stored irrelevant notes
 * and woke the engine in the background between quick-launch turns.
 */
class DaexCoreMemoryImpl(private val context: Context) : DaexCoreMemory {

    private val memoryFile: File
        get() = File(context.filesDir, "core_memory.md")

    override suspend fun getMemoryContent(): String = withContext(Dispatchers.IO) {
        if (!memoryFile.exists()) {
            val defaultTemplate = """
                # Core Memory

                ## User Profile
                - (No profile details recorded yet)

                ## Key Facts & Preferences
                - (No facts or preferences recorded yet)
            """.trimIndent()
            memoryFile.writeText(defaultTemplate)
            return@withContext defaultTemplate
        }
        return@withContext memoryFile.readText()
    }

    override suspend fun overwriteMemory(content: String) = withContext(Dispatchers.IO) {
        try {
            memoryFile.writeText(content)
            Log.d("DaexCoreMemory", "Core memory explicitly overwritten")
        } catch (e: Exception) {
            Log.e("DaexCoreMemory", "Failed to overwrite core memory", e)
        }
        Unit
    }
}
