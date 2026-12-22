package com.daex.android.framework.desk

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * The Portal's wire format, phone side (DAEX-Desk `docs/portal.md`, `schema/v1/events.json`).
 * The protocol is owned by DAEX-Desk: this only reads and writes it, and ignores anything it
 * doesn't know, because v1 grows.
 */
object DeskProtocol {
    const val V = 1
    const val PORT = 8795

    // Event types this client reads or sends.
    const val HELLO = "hello"
    const val MESSAGE_USER = "message.user"
    const val STATUS = "status"
    const val MESSAGE_FINAL = "message.final"
    const val ERROR = "error"
    const val SESSION_RESET = "session.reset"
    const val TURN_CONTROL = "turn.control"
    const val APPROVAL_REQUEST = "approval.request"
    const val SESSION_PROJECT = "session.project"
    const val SESSION_MODE = "session.mode"
    const val PROJECT_OPEN = "project.open"
    const val TEAM_REPORT = "team.report"
    const val TEAM_OPEN = "team.open"
    const val TEAM_SAY = "team.say"
    const val TEAM_CHANNEL = "team.channel"
    const val TEAM_MESSAGE = "team.message"
    const val WORKER_STATUS = "worker.status"

    /** Sent by the phone as an answer, and by the Portal to everyone with how a request ended. */
    const val APPROVAL_DECISION = "approval.decision"

    /** Not on the wire: the client tells the conversation to start over (the session changed). */
    const val LOCAL_RESET = "desk.reset"

    /** The phone follows the TUI's conversation ("the desktop as my model"). */
    const val SURFACE = "text"

    /**
     * @param session the one to follow; null for the desktop's latest chat
     * @param new start a session of its own instead
     */
    fun hello(since: Long, session: String? = null, new: Boolean = false): String = envelope(HELLO) {
        addProperty("surface", SURFACE)
        val caps = JsonObject().apply {
            // A session's reply style is set by whoever starts it. The phone shows Markdown, the
            // TUI doesn't, so only a session of the phone's own asks for it.
            addProperty("markdown", new)
            addProperty("streaming", "none")
            // Approval requests are shown with approve / deny / always (docs/portal.md "Approvals").
            addProperty("approvals", true)
        }
        add("caps", caps)
        if (new) {
            addProperty("new", true)
        } else {
            session?.let { addProperty("session", it) }
            addProperty("since", since)
        }
    }

    fun ask(text: String, ref: String): String = envelope(MESSAGE_USER) {
        addProperty("text", text)
        addProperty("ref", ref)
    }

    fun stop(turn: Int): String = envelope(TURN_CONTROL) {
        addProperty("action", "stop")
        addProperty("turn", turn)
    }

    /** Open one of the hello's projects by name, or put the open one away (null). */
    fun openProject(name: String?): String = envelope(PROJECT_OPEN) { addProperty("project", name) }

    /**
     * An answer to an approval request. `always` only with approve, never for sensitive ones.
     * `scope` (`agent` or `team`) also allows every request of the same kinds until the mode changes.
     */
    fun decide(id: String, approve: Boolean, always: Boolean = false, scope: String? = null): String =
        envelope(APPROVAL_DECISION) {
            addProperty("id", id)
            addProperty("decision", if (approve) "approve" else "deny")
            if (approve && always) addProperty("always", true)
            if (approve && scope != null) addProperty("scope", scope)
        }

    /** Follow the open project's team chat too, from the last message seen, or stop following it. */
    fun team(open: Boolean, since: Long): String = envelope(TEAM_OPEN) {
        addProperty("open", open)
        if (open && since > 0) addProperty("since", since)
    }

    /** Say something in the team chat, to `icarus` or to an agent by name. */
    fun say(to: String, text: String): String = envelope(TEAM_SAY) {
        addProperty("to", to)
        addProperty("text", text)
    }

    private fun envelope(type: String, data: JsonObject.() -> Unit): String = JsonObject().apply {
        addProperty("v", V)
        addProperty("type", type)
        add("data", JsonObject().apply(data))
    }.toString()

    /** One text frame, or null if it isn't an event this version can read. */
    fun parse(frame: String): DeskEvent? = runCatching {
        val root = JsonParser.parseString(frame).asJsonObject
        root.string("type")?.let { type ->
            DeskEvent(
                id = root.get("id")?.takeIf { it.isJsonPrimitive }?.asLong ?: 0L,
                type = type,
                stream = root.string("stream").orEmpty(),
                ts = root.string("ts").orEmpty(),
                data = root.get("data")?.takeIf { it.isJsonObject }?.asJsonObject ?: JsonObject()
            )
        }
    }.getOrNull()

    /** The `{"error": "..."}` body of a refused HTTP upgrade (403 for an unpaired device). */
    fun refusalBody(body: String?): String? = body?.let {
        runCatching { JsonParser.parseString(it).asJsonObject.string("error") }.getOrNull()
    }
}

/** One event from the Portal. `id` 0 is for this connection only: never stored or de-duplicated. */
data class DeskEvent(
    val id: Long,
    val type: String,
    val data: JsonObject = JsonObject(),
    /** `session:<id>`, or `project:<folder>` for the team chat. Each stream numbers its own events. */
    val stream: String = "",
    val ts: String = ""
) {
    val isTeam: Boolean get() = stream.startsWith("project:")

    fun string(key: String): String? = data.string(key)
    fun int(key: String): Int? = data.get(key)?.takeIf { it.isNumber() }?.asInt
    fun bool(key: String): Boolean? =
        data.get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean
}

/** What the Portal's own `hello` says about the session this connection follows. */
data class DeskHello(
    val session: String,
    val conversation: String?,
    val connection: String?,
    val root: String?,
    val hands: List<String>,
    val last: Long,
    /** The permission mode: read, ask or auto; null from an older Portal. */
    val mode: String? = null,
    /** Questions being answered or queued now; null from an older Portal. */
    val turns: Set<Int>? = null,
    /** Who answers in another agent's session ("Claude Code"); null when it's Icarus. */
    val agent: String? = null,
    /** The chat that agent was started from. */
    val parent: String? = null
) {
    /** The agent can only read: no `write` or `run` in its hands (those wait for an approval). */
    val readsOnly: Boolean get() = hands.none { it == "write" || it == "run" }

    companion object {
        fun from(event: DeskEvent): DeskHello? {
            val session = event.string("session") ?: return null
            val hands = event.data.getAsJsonArray("hands")
                ?.mapNotNull { it.takeIf { e -> e.isJsonPrimitive }?.asString }
                ?: listOf("read")
            return DeskHello(
                session = session,
                conversation = event.string("conversation"),
                connection = event.string("connection"),
                root = event.string("root"),
                hands = hands,
                last = event.data.number("last")?.toLong() ?: 0L,
                mode = event.string("mode"),
                turns = event.data.get("turns")?.takeIf { it.isJsonArray }?.asJsonArray
                    ?.mapNotNull { e -> e.takeIf { it.isNumber() }?.asInt }?.toSet(),
                agent = event.data.child("agent")?.let { it.string("title") ?: it.string("name") },
                parent = event.string("parent")?.takeIf { it.isNotEmpty() }
            )
        }
    }
}

/**
 * Where the desktop is, from what the user typed: a MagicDNS name (`daex.tail1234.ts.net`) or a
 * Tailscale address, with or without a port or scheme.
 */
data class DeskAddress(val host: String, val port: Int) {
    /** A MagicDNS name: the only hosts the network config lets the unencrypted link reach. */
    val isTailnetName: Boolean get() = host.endsWith(".ts.net", ignoreCase = true)

    val streamUrl: String get() = "ws://${hostForUrl()}:$port/v1/stream"
    val sessionsUrl: String get() = "http://${hostForUrl()}:$port/v1/sessions"

    private fun hostForUrl() = if (host.contains(':')) "[$host]" else host

    companion object {
        private const val MAX_PORT = 65_535

        fun parse(input: String): DeskAddress? {
            val text = input.trim().substringAfter("://").substringBefore('/').trim()
            // "[v6]:port", "name:port" or "1.2.3.4:port"; a bare IPv6 address has several colons.
            val split = if (text.startsWith("[")) text.indexOf("]:") + 1 else text.lastIndexOf(':')
            val hasPort = split > 0 && (text.startsWith("[") || text.count { it == ':' } == 1)
            val port = if (hasPort) text.substring(split + 1).toIntOrNull() else DeskProtocol.PORT
            val validPort = port ?: return null
            val host = (if (hasPort) text.substring(0, split) else text).removePrefix("[").removeSuffix("]")
            val valid = validPort in 1..MAX_PORT && host.isNotEmpty() && host.none { it.isWhitespace() }
            return if (valid) DeskAddress(host, validPort) else null
        }
    }
}

internal fun JsonObject.string(key: String): String? =
    get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString

internal fun JsonObject.number(key: String): Number? = get(key)?.takeIf { it.isNumber() }?.asNumber

internal fun JsonObject.child(key: String): JsonObject? = get(key)?.takeIf { it.isJsonObject }?.asJsonObject

private fun JsonElement.isNumber(): Boolean = isJsonPrimitive && asJsonPrimitive.isNumber
