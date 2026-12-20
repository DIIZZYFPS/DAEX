package com.daex.android.framework.turn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StrayCallTest {
    @Test
    fun `the note in a call is the answer, not the call`() {
        val stray = StrayCall()
        assertEquals("Here: ", stray.feed("Here: <|tool_call>call:send_email{body:<|\"|>Dear Teacher,\n"))
        assertEquals("", stray.feed("Thank you for all your guidance this year.<|\"|>,"))
        assertEquals("", stray.feed("subject:<|\"|>Thank You<|\"|>,to: \"[Teacher's Email]\""))
        assertEquals("Dear Teacher,\nThank you for all your guidance this year.", stray.answer())
    }

    @Test
    fun `plain replies pass, and a call without a text in it has no answer`() {
        val stray = StrayCall()
        assertEquals("a < b", stray.feed("a < b"))
        assertTrue(stray.isEmpty)
        assertEquals("", stray.feed("<|tool_call>call:navigate{destination:<|\"|>Union Station<|\"|>}"))
        assertFalse(stray.isEmpty)
        assertNull(stray.answer())
    }
}
