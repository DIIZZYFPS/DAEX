package com.daex.android.framework.desk

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * One of the desktop's sessions, as `GET /v1/sessions` lists it: a chat with Icarus, or another
 * agent's own session, started from the chat [parent].
 */
data class DeskSession(
    val id: String,
    val title: String = "",
    val project: String? = null,
    val root: String = "",
    /** When something last happened in it, in seconds since 1970. */
    val active: Double = 0.0,
    val mode: String = "",
    /** The agent's kind ("claude"); empty when it is Icarus who answers. */
    val agent: String = "",
    val parent: String = "",
    /** worker, or lead: it splits up a feature among agents of its own, which are under it. */
    val role: String = "",
    /** What the others call it ("claude-301c1dfe"). */
    val name: String = "",
    /** Questions being answered in it now. */
    val busy: Int = 0,
    /** Its latest step, while it works. */
    val doing: String = "",
    /** The approval it waits for, if any. */
    val waiting: String = "",
    /** A chat's: what its agents used, in words, and that against the limits set, if any. */
    val used: String = "",
    val budget: String = ""
) {
    val isAgent: Boolean get() = agent.isNotEmpty()
    val isLead: Boolean get() = role == "lead"
    val needsYou: Boolean get() = waiting.isNotEmpty()
    val isWorking: Boolean get() = busy > 0 && !needsYou
}

/**
 * A chat with the agents started from it, each lead followed by its own. They stay together,
 * wherever the chat is listed.
 */
data class DeskChat(val session: DeskSession, val agents: List<DeskSession> = emptyList()) {
    private val all get() = agents + session

    /** It works for a lead, not for the chat itself. */
    fun isUnderLead(agent: DeskSession): Boolean = agents.any { it.isLead && it.id == agent.parent }

    val needsYou: Boolean get() = all.any { it.needsYou }
    val isWorking: Boolean get() = !needsYou && all.any { it.isWorking }
    val active: Double get() = all.maxOf { it.active }
}

/** The sessions by what they ask of the user: those that wait for an answer come first. */
data class DeskSessionSections(
    val needsYou: List<DeskChat> = emptyList(),
    val working: List<DeskChat> = emptyList(),
    val recent: List<DeskChat> = emptyList()
) {
    val isEmpty: Boolean get() = needsYou.isEmpty() && working.isEmpty() && recent.isEmpty()
}

/**
 * An agent by its task, which says more than `claude-301c1dfe`; by its [name] where the task isn't
 * known, or is another's on the project too.
 */
fun List<DeskSession>.called(id: String?, name: String): String {
    val agent = firstOrNull { it.id == id && it.isAgent && it.title.isNotBlank() } ?: return name
    val shared = any { it.id != id && it.isAgent && it.root == agent.root && it.title == agent.title }
    return if (shared) name else agent.title
}

object DeskSessions {
    private const val HTTP_OK = 200
    private const val MOST_DEEP = 4

    /** The desktop's sessions, or null when they couldn't be read (the link says why). */
    suspend fun fetch(address: DeskAddress, http: OkHttpClient): List<DeskSession>? = withContext(Dispatchers.IO) {
        try {
            http.newCall(Request.Builder().url(address.sessionsUrl).build()).execute().use { response ->
                if (response.code == HTTP_OK) parse(response.body?.string()) else null
            }
        } catch (_: IOException) {
            null
        }
    }

    fun parse(body: String?): List<DeskSession>? = runCatching {
        JsonParser.parseString(body.orEmpty()).asJsonObject.getAsJsonArray("sessions").mapNotNull { item ->
            item.takeIf { it.isJsonObject }?.asJsonObject?.let(::session)
        }
    }.getOrNull()

    private fun session(row: JsonObject): DeskSession? {
        val id = row.string("session") ?: return null
        return DeskSession(
            id = id,
            title = row.string("title").orEmpty(),
            project = row.string("project"),
            root = row.string("root").orEmpty(),
            active = row.number("active")?.toDouble() ?: 0.0,
            mode = row.string("mode").orEmpty(),
            agent = row.string("agent").orEmpty(),
            parent = row.string("parent").orEmpty(),
            name = row.string("name").orEmpty(),
            busy = row.number("busy")?.toInt() ?: 0,
            doing = row.string("doing").orEmpty(),
            waiting = row.string("waiting").orEmpty(),
            role = row.string("role").orEmpty(),
            used = row.string("used").orEmpty(),
            budget = row.string("budget").orEmpty()
        )
    }

    /**
     * The list for the sidebar. An agent whose chat was deleted stands by itself. A chat where
     * nothing was asked is a window opened on the desktop: only shown if it's the one followed.
     */
    fun sections(sessions: List<DeskSession>, current: String?, query: String = ""): DeskSessionSections {
        val ids = sessions.map { it.id }.toSet()
        val (under, top) = sessions.partition { it.isAgent && it.parent in ids }
        val byParent = under.groupBy { it.parent }
        val words = query.trim()
        val chats = top
            .map { DeskChat(it, below(it.id, byParent)) }
            .filter { it.session.title.isNotBlank() || it.agents.isNotEmpty() || it.session.id == current }
            .mapNotNull { if (words.isEmpty()) it else it.matching(words) }
            .sortedByDescending { it.active }
        val (needs, others) = chats.partition { it.needsYou }
        val (working, recent) = others.partition { it.isWorking }
        return DeskSessionSections(needs, working, recent)
    }

    /** Everyone under a session, in the order of a tree: a lead, its agents, the next one. */
    private fun below(id: String, byParent: Map<String, List<DeskSession>>, depth: Int = 0): List<DeskSession> =
        if (depth >= MOST_DEEP) {
            emptyList()
        } else {
            byParent[id].orEmpty().sortedByDescending(DeskSession::active)
                .flatMap { listOf(it) + below(it.id, byParent, depth + 1) }
        }

    /** A lead that is done thinking for now, while agents of its own are still at it. */
    fun waitsForAgents(session: DeskSession, among: List<DeskSession>): Boolean =
        session.isLead && session.busy == 0 && among.any { it.parent == session.id && (it.isWorking || it.needsYou) }

    /** What the agents of the chat that [current] belongs to used, against its limits if it has any. */
    fun spending(sessions: List<DeskSession>, current: String?): String {
        val byId = sessions.associateBy { it.id }
        var chat = byId[current]
        repeat(MOST_DEEP) { chat = byId[chat?.parent] ?: chat }
        return chat?.run { budget.ifBlank { used } }.orEmpty()
    }

    /** The chat if it matches, with all its agents; else with only the agents that do. */
    private fun DeskChat.matching(words: String): DeskChat? {
        if (session.matches(words)) return this
        return agents.filter { it.matches(words) }.takeIf { it.isNotEmpty() }?.let { copy(agents = it) }
    }

    private fun DeskSession.matches(words: String): Boolean =
        listOf(title, project.orEmpty(), name).any { it.contains(words, ignoreCase = true) }

    /** Who is on the project: the agents of its folder, those that need something first. */
    fun team(sessions: List<DeskSession>, root: String?): List<DeskSession> =
        sessions.filter { it.isAgent && !root.isNullOrEmpty() && it.root == root }
            .sortedWith(
                compareByDescending<DeskSession> { it.needsYou }
                    .thenByDescending { it.isWorking }
                    .thenByDescending { it.active }
            )
}
