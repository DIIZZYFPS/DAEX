package com.daex.android.framework

import org.junit.Assert.assertEquals
import org.junit.Test

class ThoughtChannelSplitterTest {

    /** Feeds [chunks] in order and joins the result back into (reply, thought). */
    private fun split(vararg chunks: String): Pair<String, String> {
        val s = ThoughtChannelSplitter()
        val parts = chunks.flatMap { s.feed(it) } + s.finish()
        return parts.filterNot { it.isThought }.joinToString("") { it.text } to
            parts.filter { it.isThought }.joinToString("") { it.text }
    }

    @Test
    fun `plain replies pass straight through`() {
        assertEquals("Hello there." to "", split("Hel", "lo ", "there."))
    }

    @Test
    fun `a whole thought block goes to thinking without its label`() {
        assertEquals(
            "No, it stays here." to "Check storage.",
            split("<|channel>thought\nCheck storage.<channel|>No, it stays here.")
        )
    }

    @Test
    fun `tags split across chunks are still recognised`() {
        assertEquals(
            "Answer." to "Plan it.",
            split("<|chan", "nel>tho", "ught\nPlan", " it.<chan", "nel|>Ans", "wer.")
        )
    }

    @Test
    fun `text that only looks like a tag start is released at the end`() {
        assertEquals("a < b and <|cha" to "", split("a < b and <|cha"))
    }

    @Test
    fun `an unfinished thought stays thinking`() {
        assertEquals("" to "still going", split("<|channel>thought\nstill going"))
    }
}
