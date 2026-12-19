package com.daex.android.framework.desk

/**
 * Requests from the desktop agent that wait for a person (docs/portal.md "Approvals"). The
 * Portal owns them: a request closes only when it says how it ended (`approval.decision` with
 * `by`), never on this phone's own send, because the first answer from any client wins.
 */
class DeskApprovals {

    data class Request(
        val id: String,
        val turn: Int?,
        val tool: String,
        val summary: String,
        /** A unified diff, the new file, or `$ command`. */
        val detail: String,
        /** write, execute or sensitive. */
        val risk: String,
        /** When it ends as no, as the Portal wrote it (ISO 8601). */
        val expires: String,
        /** Another agent asks, in its own session; null when it's the one this chat is with. */
        val worker: Worker? = null,
        /** What kind of request it is, in words, where one answer may cover all of them. */
        val kinds: String? = null,
        /** This phone answered and waits for the Portal to say how it ended. */
        val sent: Boolean = false,
        /** Why this phone's answer was refused, with what to do about it. */
        val problem: String? = null
    ) {
        /** Secret-looking paths, .git, deleting, sudo, pushing: no "always" for these. */
        val sensitive: Boolean get() = risk == "sensitive"

        /** The Portal itself asks: the agents used up their budget, may they go on? */
        val isBudget: Boolean get() = tool == "budget"
    }

    data class Worker(val session: String, val name: String, val title: String)

    private val waiting = LinkedHashMap<String, Request>()
    private val ended = mutableSetOf<String>()
    private val summaries = mutableMapOf<String, String>()

    /** Oldest first: the one to answer is the first. */
    val pending: List<Request> get() = waiting.values.toList()

    /**
     * Others that want the same kind of thing as the first, which one answer may cover. Only what
     * can be read in full is among them, as on the desktop: nobody allows what they couldn't see.
     */
    val alike: List<Request>
        get() {
            val first = pending.firstOrNull()?.takeIf { it.kinds != null && !it.sensitive } ?: return emptyList()
            return pending.drop(1).filter {
                it.kinds == first.kinds && it.tool == first.tool && it.risk == first.risk && "…" !in it.summary
            }.take(MOST_ALIKE)
        }

    /**
     * A request arrived. It comes again after every reconnect while it waits, so a known one
     * returns null: only a new request gets a line in the conversation.
     */
    fun requested(event: DeskEvent): Request? {
        val id = event.string("id")?.takeIf { it !in waiting && it !in ended } ?: return null
        val request = Request(
            id = id,
            turn = event.int("turn"),
            tool = event.string("tool").orEmpty(),
            summary = event.string("summary").orEmpty().ifBlank { event.string("tool").orEmpty() },
            detail = event.string("detail").orEmpty(),
            risk = event.string("risk").orEmpty(),
            expires = event.string("expires").orEmpty(),
            worker = worker(event),
            kinds = event.data.child("kinds")?.string("label")
        )
        waiting[id] = request
        summaries[id] = request.summary
        return request
    }

    private fun worker(event: DeskEvent): Worker? {
        val who = event.data.child("worker")
        val session = who?.string("session") ?: return null
        val name = who.string("name").orEmpty()
        return Worker(session, name, who.string("title") ?: name)
    }

    /**
     * Connected again. What an agent waits for is only copied here, not logged, so an answer
     * given meanwhile never arrives: forget those, the Portal sends again the ones still open.
     */
    fun reconnected() {
        waiting.values.removeAll { it.worker != null }
        waiting.replaceAll { _, request -> request.copy(sent = false) } // the answer may not have arrived
    }

    /** How a request ended, from the Portal; the line to keep in the conversation. */
    fun decided(event: DeskEvent): String? {
        val id = event.string("id")?.takeIf { it !in ended } ?: return null
        ended += id
        waiting.remove(id)
        val who = worker(event)?.let { "${it.name}: " }.orEmpty()
        val what = who + (summaries[id] ?: "a request")
        val by = event.string("by").orEmpty()
        val where = when (by) {
            "", "core" -> ""
            "local" -> " on the desktop"
            else -> " from $by"
        }
        return when (event.string("decision")) {
            "approved" -> "approved$where${alsoAllowed(event)}: $what"
            "denied" -> "denied$where: $what"
            "expired" -> "no answer in time, so no: $what"
            "cancelled" -> "dropped with the stop: $what"
            else -> null
        }
    }

    private fun alsoAllowed(event: DeskEvent): String {
        val granted = event.data.child("granted")?.string("label")
        return when {
            granted != null -> ", with all $granted"
            event.bool("always") == true -> ", always"
            else -> ""
        }
    }

    /** This phone sent an answer; the card waits for the Portal. */
    fun sent(id: String) {
        waiting[id]?.let { waiting[id] = it.copy(sent = true, problem = null) }
    }

    /** The answer never left (not connected). */
    fun notSent(id: String, why: String) {
        waiting[id]?.let { waiting[id] = it.copy(sent = false, problem = why) }
    }

    /**
     * A refusal without a turn, as the Portal sends for "<device> may not approve". True if it
     * was the answer to one of ours: the card says what to run instead of a loose note.
     */
    fun refused(message: String): Boolean {
        val mine = waiting.values.firstOrNull { it.sent }?.takeIf { message.endsWith(MAY_NOT_APPROVE) }
            ?: return false
        val device = message.removeSuffix(MAY_NOT_APPROVE).trim().ifBlank { "<this phone>" }
        waiting[mine.id] = mine.copy(
            sent = false,
            problem = "this phone may not answer approvals yet. On the desktop run " +
                "python -m portal devices add $device --may chat,read,approve, or answer it there."
        )
        return true
    }

    fun clear() {
        waiting.clear()
    }

    private companion object {
        const val MOST_ALIKE = 6
        const val MAY_NOT_APPROVE = "may not approve"
    }
}
