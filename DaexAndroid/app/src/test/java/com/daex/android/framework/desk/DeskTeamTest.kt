package com.daex.android.framework.desk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeskTeamTest {

    private fun event(type: String, json: String, id: Long = 0) = DeskProtocol.parse(
        """{"v":1,"id":$id,"ts":"2026-12-18T10:00:00Z","stream":"project:/p",""" +
            """"type":"$type","data":$json}"""
    )!!

    private fun said(id: Long, more: String = "") = event(
        "team.message",
        """{"kind":"done","from":{"name":"claude-1","session":"s_2"},""" +
            """"to":{"name":"icarus","session":"s_1"},"text":"t$id"$more}""",
        id
    )

    @Test
    fun `messages come in order and once`() {
        val team = DeskTeam()
        team.apply(event("team.channel", """{"channel":"project:/p","root":"/p","last":2}"""))
        listOf(2L, 1L, 2L).forEach { team.apply(said(it)) }
        assertEquals(listOf("t1", "t2"), team.messages.map { it.text })
        assertTrue(team.messages.first().to.isIcarus)
    }

    @Test
    fun `another project's channel starts empty, the same one again does not`() {
        val team = DeskTeam()
        team.apply(event("team.channel", """{"root":"/p"}"""))
        team.apply(said(1, ""","changes":{"branch":"b","stat":"","files":["a","b"]}"""))
        team.apply(event("team.channel", """{"root":"/p"}"""))
        assertEquals(2, team.messages.single().files)
        team.apply(event("team.channel", """{"root":"/q"}"""))
        assertTrue(team.messages.isEmpty())
    }

    @Test
    fun `a line is for who it names, or for Icarus`() {
        assertEquals("claude-1" to "stop that", DeskTeam.addressed(" @claude-1 stop that "))
        assertEquals("icarus" to "how is it going?", DeskTeam.addressed("how is it going?"))
        assertEquals("icarus" to "@claude-1", DeskTeam.addressed("@claude-1"))
    }
}
