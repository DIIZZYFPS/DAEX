package com.daex.android.framework.desk

import com.daex.android.framework.Message
import com.daex.android.ui.components.SYSTEM_LOG_PREFIX
import com.daex.android.ui.theme.DesignTokens

/**
 * The Desk conversation as the phone shows it, rebuilt from the Portal's events. The desktop owns
 * the conversation and numbers the turns; nothing here is stored in the phone's history or sent
 * to the on-device model.
 */
class DeskConversation {

    enum class Kind { QUESTION, WORK, ANSWER, NOTE }

    /** One line of the conversation. `turn` is the desktop's number; null for local notes. */
    data class Item(
        val key: String,
        val kind: Kind,
        val text: String,
        val turn: Int? = null,
        /** Asked from this phone (an echo with our connection and ref), or still waiting for one. */
        val mine: Boolean = false,
        /** Who says it, when that's neither you (a question) nor Icarus (an answer). */
        val speaker: String? = null
    )

    private val items = mutableListOf<Item>()
    private val running = sortedSetOf<Int>()
    private val waitingRefs = mutableSetOf<String>()
    private var connection: String? = null
    private var counter = 0

    // Until the replay reaches `replayedTo`, questions without an end may just have lost it (the
    // Portal stopped under them). Then `helloTurns` says which ones still run.
    private var helloTurns: Set<Int>? = null
    private var replayedTo = 0L

    /** Another agent's session: who answers in it, and the chat it was started from. */
    var agent: String? = null
        private set
    var parent: String? = null
        private set

    /** The permission mode: read, ask or auto. Null while unknown. */
    var mode: String? = null
        private set

    /** Requests waiting for a person; shown as a card, answered through the client. */
    val approvals = DeskApprovals()

    /** The project open in the conversation, and what may be opened. */
    val projects = DeskProjects()

    /** Turns the desktop has taken but not finished: their newest work line is live. */
    val busyTurns: Set<Int> get() = running.toSet()

    /** Something is on its way: a question not yet echoed, or a turn still running. */
    val isBusy: Boolean get() = running.isNotEmpty() || waitingRefs.isNotEmpty()

    /** The turn a stop applies to: the one running now (the next waits for it). */
    val currentTurn: Int? get() = running.firstOrNull()

    val lines: List<Item> get() = items.toList()

    /** Shown at once, before the desktop echoes it, so sending feels immediate. */
    fun asked(ref: String, text: String) {
        waitingRefs += ref
        items += Item("ref:$ref", Kind.QUESTION, text, mine = true)
    }

    fun apply(event: DeskEvent) {
        handle(event)
        if (event.id >= replayedTo) settleReplay()
    }

    private fun settleReplay() {
        helloTurns?.let { running.retainAll(it) }
        helloTurns = null
    }

    private fun onHello(event: DeskEvent) {
        val hello = DeskHello.from(event) ?: return
        connection = hello.connection
        agent = hello.agent
        parent = hello.parent
        mode = hello.mode
        helloTurns = hello.turns
        replayedTo = hello.last
        projects.hello(event)
        approvals.reconnected()
    }

    private fun handle(event: DeskEvent) {
        // What happens after the replay isn't the replay's to settle.
        if (event.id > replayedTo) settleReplay()
        when (event.type) {
            DeskProtocol.HELLO -> onHello(event)
            DeskProtocol.SESSION_PROJECT -> projects.changed(event)?.let { note(it, event.int("turn")) }
            DeskProtocol.SESSION_MODE -> onMode(event)
            DeskProtocol.TEAM_REPORT -> onReport(event)
            DeskProtocol.WORKER_STATUS -> event.string("text")?.takeIf { it.isNotBlank() }?.let { note(it.trim()) }
            DeskProtocol.MESSAGE_USER -> onQuestion(event)
            DeskProtocol.STATUS -> onStatus(event)
            DeskProtocol.MESSAGE_FINAL -> onFinal(event)
            DeskProtocol.ERROR -> onError(event)
            DeskProtocol.APPROVAL_REQUEST -> approvals.requested(event)?.let {
                items += Item("w:${++counter}", Kind.WORK, "waiting for approval: ${it.asked()}", it.turn)
            }
            DeskProtocol.APPROVAL_DECISION -> approvals.decided(event)?.let { note(it, event.int("turn")) }
            // Forgotten on the desktop (keep questions on their way), or a new session (all of it).
            DeskProtocol.SESSION_RESET, DeskProtocol.LOCAL_RESET ->
                clear(keepWaiting = event.type == DeskProtocol.SESSION_RESET)
        }
    }

    private fun onQuestion(event: DeskEvent) {
        val turn = event.int("turn") ?: return
        val text = event.string("text").orEmpty()
        val ref = event.string("ref")
        val mine = ref != null && event.string("connection") == connection && ref in waitingRefs
        running += turn
        val local = if (mine) items.indexOfFirst { it.key == "ref:$ref" } else -1
        if (mine) waitingRefs -= ref!!
        val item = Item("q:$turn", Kind.QUESTION, text, turn, mine, speaker = askedBy(event, ref))
        if (local >= 0) items[local] = item else items += item
    }

    /** In an agent's session, who gave it the work: only the Portal asks without a connection. */
    private fun askedBy(event: DeskEvent, ref: String?): String? = when {
        ref == null || event.string("connection") != null -> null
        ref.startsWith("icarus:") -> DesignTokens.Words.ICARUS
        ref.startsWith("peer:") -> "agent"
        else -> null
    }

    private fun DeskApprovals.Request.asked() = (worker?.let { "${it.name}: " }.orEmpty()) + summary

    private fun onMode(event: DeskEvent) {
        val now = event.string("mode") ?: return
        if (now != mode) note("mode: ${modeWords(now)}")
        mode = now
    }

    /** Agents reported and Icarus answers that as a turn of its own, with nobody having asked. */
    private fun onReport(event: DeskEvent) {
        val turn = event.int("turn") ?: return
        running += turn
        event.data.get("messages")?.takeIf { it.isJsonArray }?.asJsonArray?.forEach { element ->
            val message = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
            val did = when (message.string("kind")) {
                "done" -> "is done"
                "blocked" -> "could not finish"
                "ask" -> "asks"
                else -> "says"
            }
            val said = message.string("text").orEmpty().trim().replace(Regex("\\s+"), " ")
            val short = if (said.length > REPORT_CHARS) said.take(REPORT_CHARS).trimEnd() + "…" else said
            items += Item("w:${++counter}", Kind.WORK, "${message.string("name") ?: "an agent"} $did: $short", turn)
        }
    }

    private fun onStatus(event: DeskEvent) {
        val turn = event.int("turn")
        // Token use is for a meter, not the conversation.
        if (event.string("kind") == "context") return
        val text = event.string("text")?.takeIf { it.isNotBlank() } ?: return
        items += Item("w:${++counter}", Kind.WORK, text, turn)
    }

    private fun onFinal(event: DeskEvent) {
        val turn = event.int("turn")
        turn?.let { running -= it }
        items += Item("a:${turn ?: ++counter}", Kind.ANSWER, event.string("text").orEmpty(), turn, speaker = agent)
        if (event.bool("done") == false) {
            val reason = event.string("reason").orEmpty()
            val why = DesignTokens.Words.unfinished[reason] ?: reason.ifBlank { "it stopped before finishing" }
            note(why, turn)
        }
    }

    private fun onError(event: DeskEvent) {
        val turn = event.int("turn")
        val message = event.string("message").orEmpty()
        if (turn == null) {
            // A line this phone sent was refused (protocol, unsupported): nothing ends. A refused
            // approval answer is told on its card instead.
            if (!approvals.refused(message)) note(message.ifBlank { "the desktop refused that" })
            return
        }
        running -= turn
        note(
            when (event.string("code")) {
                "stopped" -> DesignTokens.Words.STOPPED
                "model" -> DesignTokens.Words.modelUnreachable(message)
                else -> message.ifBlank { "something went wrong on the desktop" }
            },
            turn
        )
    }

    private fun note(text: String, turn: Int? = null) {
        items += Item("n:${++counter}", Kind.NOTE, text, turn)
    }

    private fun clear(keepWaiting: Boolean) {
        items.clear()
        running.clear()
        approvals.clear()
        if (!keepWaiting) {
            waitingRefs.clear()
            agent = null
            parent = null
            mode = null
            helloTurns = null
            replayedTo = 0
        }
    }

    /**
     * The lines as the app's own conversation components expect them: questions as "user",
     * answers as "model", work lines and notes as system lines (grouped and collapsed by
     * WorkLines). A running turn's newest work line ends in "..." so it shows as live.
     */
    fun toMessages(): List<Message> {
        val liveKeys = running.mapNotNull { turn ->
            items.lastOrNull { it.turn == turn && it.kind == Kind.WORK }?.key
        }.toSet()
        return items.map { item ->
            when (item.kind) {
                Kind.QUESTION -> Message(item.key, "user", item.text, timestamp = 0L)
                Kind.ANSWER -> Message(item.key, "model", item.text, timestamp = 0L)
                Kind.WORK, Kind.NOTE -> {
                    val live = if (item.key in liveKeys) "..." else ""
                    Message(item.key, "system", "$SYSTEM_LOG_PREFIX ${item.text}$live", timestamp = 0L)
                }
            }
        }
    }

    /** Who says each line, by its key, where it isn't you or Icarus. */
    fun speakers(): Map<String, String> =
        items.mapNotNull { item -> item.speaker?.let { item.key to it } }.toMap()

    companion object {
        private const val REPORT_CHARS = 160

        /** The TUI's words for the permission modes. */
        fun modeWords(mode: String): String = when (mode) {
            "read" -> "read only"
            "ask" -> "asks first"
            else -> mode
        }
    }
}
