package com.daex.android.framework

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantPromptTest {

    private fun prompt(hasTools: Boolean = true, voice: Boolean = false, custom: String = "", context: String = "") =
        assistantInstructions("assistant on this phone", voice, hasTools, custom, context, 1024)

    @Test
    fun `tools are only mentioned when there are some`() {
        assertTrue(prompt().contains("call a tool"))
        assertFalse(prompt(hasTools = false).contains("tool"))
    }

    @Test
    fun `voice gets its own rules instead of the timestamps'`() {
        assertTrue(prompt(voice = true).contains("live voice"))
        assertFalse(prompt(voice = true).contains("[5m ago]"))
        assertTrue(prompt().contains("[5m ago]"))
    }

    @Test
    fun `the user's own instructions and the context are added`() {
        val text = prompt(custom = "Call me Sam.", context = memoryBlock("# Core Memory\n- Likes tea"))
        assertTrue(text.contains("Call me Sam."))
        assertTrue(text.contains("- Likes tea"))
    }

    @Test
    fun `a memory of placeholders takes no room`() {
        val empty = "# Core Memory\n\n## User Profile\n- (No profile details recorded yet)\n\n" +
            "## Key Facts & Preferences\n" +
            "- (No facts or preferences recorded yet)"
        assertEquals("", memoryBlock(empty))
        assertEquals("", documentsBlock(emptyList()))
        assertEquals("", earlierBlock(null))
    }

    @Test
    fun `documents are cut to the best that fit, and aren't called memory`() {
        val block = documentsBlock(listOf("a".repeat(2_000), "b".repeat(1_000), "c".repeat(1_000)))
        assertTrue(block.contains("b".repeat(1_000)))
        assertFalse(block.contains("ccc"))
        assertFalse(block.contains("memory"))
        assertTrue(documentsBlock(listOf("d".repeat(9_000))).length < 4_000)
    }
}
