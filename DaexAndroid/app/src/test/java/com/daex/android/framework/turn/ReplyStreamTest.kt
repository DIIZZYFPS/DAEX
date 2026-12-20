package com.daex.android.framework.turn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplyStreamTest {

    private val shown = StringBuilder()
    private var now = 1_000L
    private fun stream(max: Int = 100) = ReplyStream(max, { shown.append(it) }) { now.also { now += 100 } }

    @Test
    fun `thinking is one block, closed when the reply starts`() {
        val out = stream()
        assertFalse(out.hasStarted)
        out.thinking("hm ")
        out.thinking("yes")
        out.reply("Hello")
        out.thinking("late")
        assertEquals("Hello", out.finish().text)
        assertEquals("<|think|>hm yes</think|>Hello", shown.toString())
        assertTrue(out.hasStarted)
    }

    @Test
    fun `thinking with no reply is still closed`() {
        stream().apply { thinking("hm") }.finish()
        assertEquals("<|think|>hm</think|>", shown.toString())
    }

    @Test
    fun `what the app says goes on a line of its own`() {
        val out = stream()
        out.say("Timer set.")
        out.say("Opened Maps.")
        assertEquals("Timer set.\n\nOpened Maps.", out.finish().text)
    }

    @Test
    fun `it is full at the length allowed, and measures its speed`() {
        val out = stream(max = 3)
        repeat(3) { out.reply("x") }
        assertTrue(out.isFull)
        assertEquals(10.0, out.finish().tokensPerSecond, 0.01)
    }
}
