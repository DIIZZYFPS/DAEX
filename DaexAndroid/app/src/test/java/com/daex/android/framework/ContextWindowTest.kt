package com.daex.android.framework

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextWindowTest {

    private var clock = 0L
    private fun said(role: String, content: String) = Message("m${++clock}", role, content, timestamp = clock)
    private fun turns(n: Int, chars: Int = 350) =
        (1..n).flatMap { listOf(said("user", "q$it " + "a".repeat(chars)), said("model", "r$it " + "b".repeat(chars))) }

    @Test
    fun `tokens are never underestimated for English or for other scripts`() {
        // 3,474 characters of the old instructions and tools were 786 tokens on the phone.
        assertTrue(ContextWindow.tokens("x".repeat(3_474)) >= 786)
        assertEquals(4, ContextWindow.tokens("你好世界"))
        assertEquals(0, ContextWindow.tokens(""))
    }

    @Test
    fun `thinking isn't counted, since it is never sent back`() {
        val plain = said("model", "hello")
        assertEquals(ContextWindow.tokens(plain), ContextWindow.tokens(plain.copy(thoughtContent = "t".repeat(9_000))))
    }

    @Test
    fun `the newest messages that fit start at something the user said`() {
        val messages = turns(5)
        val fitting = ContextWindow.newest(messages, ContextWindow.tokens(messages.takeLast(3)))
        assertEquals(messages.takeLast(2), fitting)
        assertTrue(ContextWindow.newest(messages, 0).isEmpty())
    }

    @Test
    fun `a conversation that fits is left alone`() {
        val messages = turns(3)
        assertNull(ContextWindow.compact(messages, ContextWindow.tokens(messages)))
    }

    @Test
    fun `compacting keeps the question, and splits without losing a message`() {
        val messages = turns(10) + said("user", "and the last one?")
        val compaction = ContextWindow.compact(messages, 1_000)!!
        assertEquals(messages, compaction.dropped + compaction.kept)
        assertEquals("and the last one?", compaction.kept.last().content)
        assertTrue(ContextWindow.tokens(compaction.kept) <= 500)
    }

    @Test
    fun `a question too long for the window is still kept`() {
        val huge = said("user", "x".repeat(50_000))
        assertEquals(listOf(huge), ContextWindow.compact(turns(2) + huge, 1_000)!!.kept)
        assertNull(ContextWindow.compact(listOf(huge), 1_000))
    }

    @Test
    fun `summaries carry over earlier ones and stay short`() {
        val first = ContextWindow.summarise(turns(2))
        assertTrue(first.contains("- asked: q1") && first.contains("  answered: r2"))
        val second = ContextWindow.summarise(listOf(said("model", first)) + turns(1))
        assertTrue(second.contains("q2"))
        assertEquals(1, Regex("CONTEXT COMPACTION").findAll(second).count())
        val long = ContextWindow.summarise(turns(60))
        assertTrue(long.length < 1_400)
        assertTrue(long.contains("q60"))
        assertFalse(long.contains("q1 "))
    }
}
