package com.daex.android.framework

import android.content.Context
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DaexCoreMemoryImplTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun coreMemory(): DaexCoreMemoryImpl {
        val context = mockk<Context>()
        every { context.filesDir } returns tempFolder.root
        return DaexCoreMemoryImpl(context)
    }

    @Test
    fun `getMemoryContent creates the default template when no file exists yet`() = runBlocking {
        val memory = coreMemory()

        val content = memory.getMemoryContent()

        assertTrue(content.contains("# Core Memory"))
        assertTrue(content.contains("## User Profile"))
        assertTrue(content.contains("## Key Facts & Preferences"))
    }

    @Test
    fun `overwriteMemory persists content that a later read sees`() = runBlocking {
        val memory = coreMemory()

        memory.overwriteMemory("# Core Memory\n\n## User Profile\n- Loves hiking\n")

        assertEquals("# Core Memory\n\n## User Profile\n- Loves hiking\n", memory.getMemoryContent())
    }
}
