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
        /** This phone answered and waits for the Portal to say how it ended. */
        val sent: Boolean = false,
        /** Why this phone's answer was refused, with what to do about it. */
        val problem: String? = null
    ) {
        /** Secret-looking paths, .git, deleting, sudo, pushing: no "always" for these. */
        val sensitive: Boolean get() = risk == "sensitive"
    }

    private val waiting = LinkedHashMap<String, Request>()
    private val ended = mutableSetOf<String>()
    private val summaries = mutableMapOf<String, String>()

    /** Oldest first: the one to answer is the first. */
    val pending: List<Request> get() = waiting.values.toList()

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
            expires = event.string("expires").orEmpty()
        )
        waiting[id] = request
        summaries[id] = request.summary
        return request
    }

    /** How a request ended, from the Portal; the line to keep in the conversation. */
    fun decided(event: DeskEvent): String? {
        val id = event.string("id")?.takeIf { it !in ended } ?: return null
        ended += id
        waiting.remove(id)
        val what = summaries[id] ?: "a request"
        val by = event.string("by").orEmpty()
        val where = when (by) {
            "", "core" -> ""
            "local" -> " on the desktop"
            else -> " from $by"
        }
        return when (event.string("decision")) {
            "approved" -> "approved$where${if (event.bool("always") == true) ", always" else ""}: $what"
            "denied" -> "denied$where: $what"
            "expired" -> "no answer in time, so no: $what"
            "cancelled" -> "dropped with the stop: $what"
            else -> null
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
        const val MAY_NOT_APPROVE = "may not approve"
    }
}
