package com.daex.android.framework.desk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeskSessionsTest {

    private fun chat(id: String, title: String = id, active: Double = 0.0, busy: Int = 0) =
        DeskSession(id, title = title, root = "/p", active = active, busy = busy)

    private fun agent(id: String, parent: String, busy: Int = 0, waiting: String = "", root: String = "/p") =
        DeskSession(
            id,
            title = "task",
            root = root,
            agent = "claude",
            parent = parent,
            name = "claude-$id",
            busy = busy,
            waiting = waiting
        )

    private fun List<DeskChat>.ids() = map { it.session.id }

    @Test
    fun `reads the portal's listing and skips what isn't a session`() {
        val body = """{"sessions":[{"session":"s_1","title":"hi","project":null,"root":"","active":1797629966.7,
            "mode":"auto","agent":"","parent":"","name":"icarus","busy":0,"doing":"","waiting":""},{"title":"no id"}]}"""
        val session = DeskSessions.parse(body)!!.single()
        assertEquals("s_1", session.id)
        assertNull(session.project)
        assertEquals(1797629966.7, session.active, 0.01)
        assertNull(DeskSessions.parse("not json"))
    }

    @Test
    fun `a chat is listed by what it or its agents need`() {
        val sections = DeskSessions.sections(
            listOf(
                chat("quiet", active = 9.0),
                chat("asks"),
                agent("1", "asks", waiting = "run x"),
                chat("works"),
                agent("2", "works", busy = 1)
            ),
            current = null
        )
        assertEquals(listOf("asks"), sections.needsYou.ids())
        assertEquals(listOf("works"), sections.working.ids())
        assertEquals(listOf("quiet"), sections.recent.ids())
        assertEquals(listOf("1"), sections.needsYou.single().agents.map { it.id })
    }

    @Test
    fun `empty windows are left out unless followed, and an agent without its chat stays`() {
        val sessions = listOf(chat("empty", title = ""), agent("3", "deleted"))
        assertEquals(listOf("3"), DeskSessions.sections(sessions, null).recent.ids())
        assertEquals(setOf("3", "empty"), DeskSessions.sections(sessions, "empty").recent.ids().toSet())
    }

    @Test
    fun `search finds a chat by its agent and leaves out the others`() {
        val sessions = listOf(chat("a"), agent("7", "a"), agent("8", "a"), chat("b"))
        val found = DeskSessions.sections(sessions, null, "claude-7").recent.single()
        assertEquals("a", found.session.id)
        assertEquals(listOf("7"), found.agents.map { it.id })
    }

    @Test
    fun `the team is the agents of the project's folder, those that wait first`() {
        val sessions = listOf(
            chat("a"),
            agent("1", "a"),
            agent("2", "a", waiting = "x"),
            agent("3", "a", root = "/other")
        )
        assertEquals(listOf("2", "1"), DeskSessions.team(sessions, "/p").map { it.id })
        assertEquals(emptyList<DeskSession>(), DeskSessions.team(sessions, null))
    }

    @Test
    fun `an agent goes by its task, and by its name where that says too little`() {
        val sessions = listOf(
            chat("a"),
            agent("1", "a").copy(title = "Fix the login test"),
            agent("2", "a").copy(title = "same"),
            agent("3", "a").copy(title = "same"),
            agent("4", "a").copy(title = "")
        )
        fun called(id: String?) = sessions.called(id, "its-name")
        assertEquals("Fix the login test", called("1"))
        assertEquals(List(5) { "its-name" }, listOf("2", "3", "4", "gone", null).map(::called))
    }

    private val led = listOf(
        chat("a").copy(used = "1h", budget = "1h of 2h"),
        agent("lead", "a").copy(role = "lead", name = "backend", active = 5.0),
        agent("1", "lead", busy = 1),
        agent("2", "a").copy(active = 9.0)
    )

    @Test
    fun `a lead's agents stand under it, in the chat's group`() {
        val chat = DeskSessions.sections(led, null).working.single()
        assertEquals(listOf("2", "lead", "1"), chat.agents.map { it.id })
        assertEquals(listOf(false, false, true), chat.agents.map(chat::isUnderLead))
    }

    @Test
    fun `a lead that is quiet while its agents work waits for them`() {
        assertEquals(listOf("lead"), led.filter { DeskSessions.waitsForAgents(it, led) }.map { it.id })
    }

    @Test
    fun `what was used is the chat's, from any of its sessions`() {
        assertEquals(listOf("1h of 2h", "1h of 2h"), listOf("a", "1").map { DeskSessions.spending(led, it) })
        assertEquals("", DeskSessions.spending(led, null))
    }
}
