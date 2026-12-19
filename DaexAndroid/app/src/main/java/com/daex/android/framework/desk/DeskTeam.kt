package com.daex.android.framework.desk

/** Someone on the project's channel: `user`, `icarus`, or an agent by its name. */
data class DeskParty(
    val name: String,
    val session: String?,
    /** What to show for it. */
    val title: String = name
) {
    val isUser: Boolean get() = name == "user"
    val isIcarus: Boolean get() = name == "icarus"
}

/** One message of the team chat, at most 800 characters: the sessions hold the rest. */
data class DeskTeamMessage(
    val id: Long,
    val at: String,
    /** handoff, ask, reply, note, done or blocked. */
    val kind: String,
    val from: DeskParty,
    val to: DeskParty,
    val text: String,
    /** Files changed in its copy that the project doesn't have yet. */
    val files: Int = 0,
    /** About an approval: the agent waits for the user, or was answered. */
    val approval: Boolean = false
) {
    val waitsForUser: Boolean get() = approval && kind == "ask"
}

/** With its agents called by their tasks. */
fun DeskTeamMessage.titled(sessions: List<DeskSession>): DeskTeamMessage {
    fun DeskParty.titled() = copy(title = sessions.called(session, name))
    return copy(from = from.titled(), to = to.titled())
}

/**
 * The team chat of the open project (DAEX-Desk `docs/agents.md`): what Icarus, the agents and the
 * user said to each other. One per project folder, on a stream of its own with its own ids.
 */
class DeskTeam {
    private val byId = sortedMapOf<Long, DeskTeamMessage>()

    /** The folder of the channel followed; null until the Portal says. */
    var root: String? = null
        private set

    val messages: List<DeskTeamMessage> get() = byId.values.toList()

    fun apply(event: DeskEvent) {
        when (event.type) {
            DeskProtocol.TEAM_CHANNEL -> {
                val now = event.string("root")
                if (now != root) byId.clear()
                root = now
            }
            DeskProtocol.TEAM_MESSAGE -> message(event)?.let {
                byId[it.id] = it
                if (byId.size > MOST) byId.remove(byId.firstKey())
            }
        }
    }

    fun clear() {
        byId.clear()
        root = null
    }

    private fun message(event: DeskEvent): DeskTeamMessage? {
        val from = party(event, "from")
        val to = party(event, "to")
        if (from == null || to == null) return null
        return DeskTeamMessage(
            id = event.id,
            at = event.ts,
            kind = event.string("kind").orEmpty(),
            from = from,
            to = to,
            text = event.string("text").orEmpty(),
            files = event.data.child("changes")?.get("files")?.takeIf { it.isJsonArray }?.asJsonArray?.size() ?: 0,
            approval = event.string("approval") != null
        )
    }

    private fun party(event: DeskEvent, key: String): DeskParty? {
        val who = event.data.child(key) ?: return null
        return who.string("name")?.let { DeskParty(it, who.string("session")) }
    }

    companion object {
        private const val MOST = 1_000
        private val ADDRESSED = Regex("""^@(\S+)\s+(.+)$""", RegexOption.DOT_MATCHES_ALL)

        /** Who a line typed in the team chat is for: `@name words`, or else Icarus. */
        fun addressed(text: String): Pair<String, String> =
            ADDRESSED.find(text.trim())?.destructured?.let { (name, words) -> name to words }
                ?: ("icarus" to text.trim())
    }
}
