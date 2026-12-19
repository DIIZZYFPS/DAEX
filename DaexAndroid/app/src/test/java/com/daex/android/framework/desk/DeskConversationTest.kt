package com.daex.android.framework.desk

import com.daex.android.ui.components.SYSTEM_LOG_PREFIX
import com.daex.android.ui.theme.DesignTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeskConversationTest {

    private fun event(type: String, json: String, id: Long = 1) =
        DeskProtocol.parse("""{"v":1,"id":$id,"type":"$type","data":$json}""")!!

    private fun conversation() = DeskConversation().apply {
        apply(event("hello", """{"session":"s_1","connection":"k_me","hands":["read"],"last":0}""", id = 0))
    }

    @Test
    fun `my question is replaced by its echo, then work and the answer follow`() {
        val c = conversation()
        c.asked("q-1", "what changed today?")
        assertTrue(c.isBusy)
        c.apply(event("message.user", """{"turn":7,"text":"what changed today?","ref":"q-1","connection":"k_me"}"""))
        c.apply(event("status", """{"turn":7,"kind":"tool","text":"reading harness.py"}""", id = 2))
        assertEquals(setOf(7), c.busyTurns)
        assertEquals(7, c.currentTurn)

        val live = c.toMessages()
        assertEquals(listOf("user", "system"), live.map { it.role })
        assertEquals("$SYSTEM_LOG_PREFIX reading harness.py...", live[1].content)

        val final = """{"turn":7,"text":"Two files.","done":true,"reason":"stop","turns":2}"""
        c.apply(event("message.final", final, id = 3))
        val done = c.toMessages()
        assertEquals(listOf("user", "system", "model"), done.map { it.role })
        assertEquals("$SYSTEM_LOG_PREFIX reading harness.py", done[1].content)
        assertEquals("Two files.", done[2].content)
        assertFalse(c.isBusy)
    }

    @Test
    fun `a question from the TUI shows up too`() {
        val c = conversation()
        c.apply(event("message.user", """{"turn":3,"text":"from the desk","ref":"t-1","connection":"k_tui"}"""))
        val q = c.lines.single()
        assertEquals("from the desk", q.text)
        assertFalse(q.mine)
        assertTrue(c.isBusy)
    }

    @Test
    fun `context use stays out of the conversation`() {
        val c = conversation()
        c.apply(event("status", """{"turn":1,"kind":"context","text":"12k of 32k","context":{}}"""))
        assertTrue(c.lines.isEmpty())
    }

    @Test
    fun `an unfinished answer says why in the shared words`() {
        val c = conversation()
        c.apply(event("message.final", """{"turn":2,"text":"partial","done":false,"reason":"max_turns","turns":8}"""))
        assertEquals(DesignTokens.Words.unfinished["max_turns"], c.lines.last().text)
    }

    @Test
    fun `errors end their turn and use the shared words`() {
        val c = conversation()
        c.apply(event("message.user", """{"turn":4,"text":"q","ref":"x","connection":"k_tui"}"""))
        c.apply(event("error", """{"turn":4,"code":"stopped","message":"stopped"}""", id = 2))
        assertEquals(DesignTokens.Words.STOPPED, c.lines.last().text)
        assertFalse(c.isBusy)

        c.apply(event("error", """{"turn":5,"code":"model","message":"connection refused"}""", id = 3))
        assertEquals(DesignTokens.Words.modelUnreachable("connection refused"), c.lines.last().text)
    }

    @Test
    fun `a refused line is a note and ends nothing`() {
        val c = conversation()
        c.apply(event("message.user", """{"turn":1,"text":"q","connection":"k_tui"}"""))
        c.apply(event("error", """{"turn":null,"code":"protocol","message":"phone may not chat"}""", id = 0))
        assertEquals("phone may not chat", c.lines.last().text)
        assertTrue(c.isBusy)
    }

    @Test
    fun `session reset clears the chat`() {
        val c = conversation()
        c.apply(event("message.user", """{"turn":1,"text":"q","connection":"k_tui"}"""))
        c.apply(event("session.reset", """{"conversation":"c_2"}""", id = 2))
        assertTrue(c.lines.isEmpty())
        assertNull(c.currentTurn)
    }

    @Test
    fun `unknown event types are ignored`() {
        val c = conversation()
        c.apply(event("presence.join", """{"device":"tablet"}"""))
        c.apply(event("message.delta", """{"turn":1,"text":"x"}"""))
        assertTrue(c.lines.isEmpty())
    }

    private fun request(id: String = "a_1", risk: String = "write", eventId: Long = 3) = event(
        "approval.request",
        """{"id":"$id","turn":7,"tool":"edit_file","summary":"edit portal/config.py",""" +
            """"detail":"--- a/x\\n+++ b/x","risk":"$risk","project":"/p","expires":"2026-12-17T10:30:00Z"}""",
        id = eventId
    )

    @Test
    fun `an approval waits on a card, says so in the live line, and closes when the Portal says`() {
        val c = conversation()
        c.apply(event("message.user", """{"turn":7,"text":"fix the port","ref":null,"connection":"k_tui"}"""))
        c.apply(request())
        c.apply(request()) // sent again after a reconnect
        assertEquals(1, c.approvals.pending.size)
        assertFalse(c.approvals.pending.single().sensitive)
        val live = c.toMessages().last()
        assertEquals("$SYSTEM_LOG_PREFIX waiting for approval: edit portal/config.py...", live.content)

        c.approvals.sent("a_1")
        assertTrue(c.approvals.pending.single().sent) // still open until the Portal answers
        c.apply(event("approval.decision", """{"id":"a_1","turn":7,"decision":"approved","by":"local"}""", id = 4))
        assertTrue(c.approvals.pending.isEmpty())
        assertEquals("$SYSTEM_LOG_PREFIX approved on the desktop: edit portal/config.py", c.toMessages().last().content)
    }

    @Test
    fun `a phone without the approve permission is told what to run, on the card`() {
        val c = conversation()
        c.apply(request(risk = "sensitive"))
        assertTrue(c.approvals.pending.single().sensitive)
        c.approvals.sent("a_1")
        val before = c.toMessages().size
        c.apply(event("error", """{"turn":null,"code":"protocol","message":"diizzy may not approve"}""", id = 0))

        val card = c.approvals.pending.single()
        assertFalse(card.sent)
        assertTrue(card.problem!!.contains("python -m portal devices add diizzy --may chat,read,approve"))
        assertEquals(before, c.toMessages().size) // no loose note as well
    }

    @Test
    fun `an expired request ends as no`() {
        val c = conversation()
        c.apply(request())
        c.apply(event("approval.decision", """{"id":"a_1","turn":7,"decision":"expired","by":"core"}""", id = 4))
        assertTrue(c.approvals.pending.isEmpty())
        val ended = c.toMessages().last().content
        assertEquals("$SYSTEM_LOG_PREFIX no answer in time, so no: edit portal/config.py", ended)
    }

    @Test
    fun `the open project comes from the hello and follows session project`() {
        val c = DeskConversation()
        c.apply(
            event(
                "hello",
                """{"session":"s_1","connection":"k_me","root":null,"project":null,""" +
                    """"projects":[{"name":"daex-desk","root":"/p/daex-desk"},{"name":"notes","root":"/p/notes"}]}""",
                id = 0
            )
        )
        assertTrue(c.projects.state.supported)
        assertNull(c.projects.state.label)
        assertEquals(listOf("daex-desk", "notes"), c.projects.state.listed.map { it.name })

        c.apply(event("session.project", """{"project":"daex-desk","root":"/p/daex-desk","by":"agent","turn":3}"""))
        assertEquals("daex-desk", c.projects.state.label)
        assertEquals("$SYSTEM_LOG_PREFIX icarus opened daex-desk", c.toMessages().last().content)

        c.apply(event("session.project", """{"project":"notes","root":"/p/notes","by":"diizzy","turn":null}""", id = 2))
        assertEquals("$SYSTEM_LOG_PREFIX diizzy opened notes, putting daex-desk away", c.toMessages().last().content)

        c.apply(event("session.project", """{"project":null,"root":null,"by":"local","turn":null}""", id = 3))
        assertNull(c.projects.state.open)
        assertEquals("$SYSTEM_LOG_PREFIX the desktop put notes away. no project is open", c.toMessages().last().content)
    }

    @Test
    fun `an older Portal's folder still shows`() {
        val c = DeskConversation()
        c.apply(event("hello", """{"session":"s_1","root":"/home/u/proj","hands":["read"]}""", id = 0))
        assertFalse(c.projects.state.supported)
        assertEquals("proj", c.projects.state.label)
    }

    @Test
    fun `a report from an agent starts a turn that nobody asked`() {
        val c = conversation()
        c.apply(
            event(
                "team.report",
                """{"turn":4,"messages":[{"name":"claude-1","title":"Claude Code","kind":"done","text":"Fixed\nit."}]}"""
            )
        )
        assertEquals(4, c.currentTurn)
        assertEquals("claude-1 is done: Fixed it.", c.lines.single().text)
        c.apply(event("message.final", """{"turn":4,"text":"Claude fixed it.","done":true}""", id = 2))
        assertFalse(c.isBusy)
    }

    @Test
    fun `in an agent's session the speakers are named`() {
        val c = DeskConversation()
        val hello = """{"session":"s_2","connection":"k_me","parent":"s_1","mode":"auto",""" +
            """"agent":{"name":"claude","title":"Claude Code"},"last":0}"""
        c.apply(event("hello", hello, id = 0))
        c.apply(event("message.user", """{"turn":1,"text":"fix it","ref":"icarus:1","connection":null}"""))
        c.apply(event("message.final", """{"turn":1,"text":"done","done":true}""", id = 2))
        assertEquals("s_1", c.parent)
        assertEquals(listOf("ICARUS", "Claude Code"), c.lines.map { it.speaker })
        assertEquals(setOf("q:1", "a:1"), c.speakers().keys)
    }

    @Test
    fun `a question whose end was lost doesn't stay busy after the replay`() {
        val c = DeskConversation()
        c.apply(event("hello", """{"session":"s_1","connection":"k","turns":[3],"last":12}""", id = 0))
        c.apply(event("message.user", """{"turn":1,"text":"lost"}""", id = 10))
        c.apply(event("message.user", """{"turn":3,"text":"running"}""", id = 12))
        assertEquals(setOf(3), c.busyTurns)
        c.apply(event("message.user", """{"turn":4,"text":"live"}""", id = 13))
        assertEquals(setOf(3, 4), c.busyTurns)
    }

    private val agentAsks = """{"id":"a_9","turn":2,"tool":"run_command","summary":"run x","detail":"$ x",""" +
        """"risk":"execute","expires":"","kinds":{"ids":["net"],"label":"commands that use the internet"},""" +
        """"worker":{"session":"s_2","name":"claude-1","title":"Claude Code"}}"""

    @Test
    fun `an agent's request says who asks and what else may be allowed`() {
        val c = conversation()
        c.apply(event("approval.request", agentAsks, id = 0))
        val request = c.approvals.pending.single()
        assertEquals("claude-1", request.worker?.name)
        assertEquals("commands that use the internet", request.kinds)
        val decided = """{"id":"a_9","turn":2,"decision":"approved","by":"diizzy",""" +
            """"worker":{"session":"s_2","name":"claude-1","title":"Claude Code"},""" +
            """"granted":{"scope":"team","ids":["net"],"label":"commands that use the internet"}}"""
        c.apply(event("approval.decision", decided, id = 0))
        assertTrue(c.approvals.pending.isEmpty())
        assertEquals(
            "approved from diizzy, with all commands that use the internet: claude-1: run x",
            c.lines.last().text
        )
    }

    @Test
    fun `an agent's request answered while away doesn't wait for ever`() {
        val c = conversation()
        c.apply(event("approval.request", agentAsks, id = 0))
        c.apply(event("hello", """{"session":"s_1","connection":"k_2","last":0}""", id = 0))
        assertTrue(c.approvals.pending.isEmpty())
    }

    private fun wants(id: String, summary: String, kinds: String = "commands", risk: String = "execute") = event(
        "approval.request",
        """{"id":"$id","turn":1,"tool":"run_command","summary":"$summary","detail":"","risk":"$risk",""" +
            """"expires":"","kinds":{"ids":["x"],"label":"$kinds"}}""",
        id = 0
    )

    @Test
    fun `only requests of the same kind that can be read in full are answered together`() {
        val c = conversation()
        c.apply(wants("a_1", "run x"))
        c.apply(wants("a_2", "run y"))
        c.apply(wants("a_3", "run a long…"))
        c.apply(wants("a_4", "fetch z", kinds = "commands that use the internet"))
        c.apply(wants("a_5", "run w", risk = "sensitive"))
        assertEquals(listOf("a_2"), c.approvals.alike.map { it.id })
    }

    @Test
    fun `the Portal's question about the budget is told apart`() {
        val c = conversation()
        val asks = """{"id":"a_1","turn":null,"tool":"budget","summary":"let your agents go on","detail":"",""" +
            """"risk":"execute","expires":""}"""
        c.apply(event("approval.request", asks, id = 0))
        assertTrue(c.approvals.pending.single().isBudget)
        assertTrue(c.approvals.alike.isEmpty())
    }
}
