package com.daex.android.framework.desk

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/** Where the link to the desktop stands, for the screen to show. */
sealed interface DeskLink {
    data object Off : DeskLink
    data class Connecting(val address: DeskAddress) : DeskLink
    data class Following(val address: DeskAddress, val hello: DeskHello) : DeskLink

    /** The connection dropped or never opened; trying again shortly. */
    data class Retrying(val address: DeskAddress, val reason: String) : DeskLink

    /**
     * The desktop said no, and only someone there can change that: the phone isn't paired (403,
     * with the command to run), or there's no session yet to follow. Still retried, slowly.
     */
    data class Refused(val address: DeskAddress, val message: String) : DeskLink
}

/**
 * The phone's connection to the DAEX Desk Portal: one WebSocket that follows one of the desktop's
 * sessions (DAEX-Desk `docs/portal.md`), its latest chat until [follow] names another, and the
 * project's team chat beside it while [openTeam] is on. It sends `hello` with `since`, delivers
 * each event once in order, and reconnects with backoff, resuming from the last event it handled.
 *
 * Events arrive on [events] (a single consumer). The client never stores the conversation: after
 * a restart it replays the session's log from the start, so the desktop stays the source of truth.
 */
class DeskClient(
    private val http: OkHttpClient,
    private val scope: CoroutineScope,
    private val retryDelayMs: (attempt: Int) -> Long = ::backoff,
    private val refusedRetryMs: Long = REFUSED_RETRY_MS
) {
    private val _link = MutableStateFlow<DeskLink>(DeskLink.Off)
    val link: StateFlow<DeskLink> = _link.asStateFlow()

    private val channel = Channel<DeskEvent>(Channel.UNLIMITED)
    val events: Flow<DeskEvent> = channel.receiveAsFlow()

    private val lock = Any()
    private var address: DeskAddress? = null
    private var socket: WebSocket? = null
    private var generation = 0
    private var attempt = 0
    private var retryJob: Job? = null

    /** Which session the next hello asks for. */
    private sealed interface Wanted {
        data object Latest : Wanted
        data object New : Wanted
        data class One(val session: String) : Wanted
    }

    private var wanted: Wanted = Wanted.Latest

    // Resume point within the followed session; ids are numbered per stream, so the team chat
    // has its own.
    private var session: String? = null
    private var lastId = 0L
    private var teamOpen = false
    private var teamLastId = 0L
    private val refs = AtomicInteger()

    fun connect(target: DeskAddress) {
        synchronized(lock) {
            if (address == target && socket != null) return
            address = target
            attempt = 0
            open()
        }
    }

    /** Follows another session, from its beginning. */
    fun follow(id: String): Unit = synchronized(lock) {
        if (id != session) switchTo(Wanted.One(id))
    }

    /** Starts a session of the phone's own on the desktop and follows it. The last one is kept. */
    fun startNew(): Unit = synchronized(lock) { switchTo(Wanted.New) }

    private fun switchTo(next: Wanted) {
        wanted = next
        session = null
        lastId = 0
        teamLastId = 0
        attempt = 0
        channel.trySend(DeskEvent(0, DeskProtocol.LOCAL_RESET))
        open()
    }

    /** Follows the project's team chat as well, through reconnects and project changes. */
    fun openTeam(): Unit = synchronized(lock) {
        if (teamOpen) return
        teamOpen = true
        send(DeskProtocol.team(true, teamLastId))
    }

    fun closeTeam(): Unit = synchronized(lock) {
        if (!teamOpen) return
        teamOpen = false
        send(DeskProtocol.team(false, 0))
    }

    /** Speaks in the team chat: to `icarus`, or to an agent by name. */
    fun say(to: String, text: String): Boolean = send(DeskProtocol.say(to, text))

    fun disconnect(): Unit = synchronized(lock) {
        address = null
        generation++
        retryJob?.cancel()
        socket?.close(NORMAL_CLOSE, "leaving")
        socket = null
        _link.value = DeskLink.Off
    }

    /** Sends a question; returns its ref, or null when not following a session right now. */
    fun ask(text: String): String? {
        val ref = "q-${refs.incrementAndGet()}-${UUID.randomUUID().toString().take(REF_SUFFIX)}"
        return ref.takeIf { send(DeskProtocol.ask(text, ref)) }
    }

    fun stop(turn: Int): Boolean = send(DeskProtocol.stop(turn))

    fun openProject(name: String?): Boolean = send(DeskProtocol.openProject(name))

    fun decide(id: String, approve: Boolean, always: Boolean = false, scope: String? = null): Boolean =
        send(DeskProtocol.decide(id, approve, always, scope))

    private fun send(frame: String): Boolean = synchronized(lock) {
        _link.value is DeskLink.Following && socket?.send(frame) == true
    }

    private fun open() {
        val target = address ?: return
        retryJob?.cancel()
        socket?.cancel()
        val gen = ++generation
        _link.value = DeskLink.Connecting(target)
        val request = Request.Builder().url(target.streamUrl).build()
        socket = http.newWebSocket(request, Listener(gen, target))
    }

    private inner class Listener(private val gen: Int, private val target: DeskAddress) : WebSocketListener() {
        /** Set when the Portal refused the hello; the close that follows is then not a drop. */
        private var refusal: String? = null
        private var followed = false

        /** The session's latest event when this connection began: later ones are live. */
        private var replayedTo = 0L

        override fun onOpen(webSocket: WebSocket, response: Response) {
            synchronized(lock) {
                if (gen != generation) return
                webSocket.send(
                    DeskProtocol.hello(lastId, (wanted as? Wanted.One)?.session, new = wanted == Wanted.New)
                )
            }
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val event = DeskProtocol.parse(text) ?: return
            synchronized(lock) {
                when {
                    gen != generation -> Unit
                    !followed -> handleBeforeHello(webSocket, event)
                    event.isTeam -> if (event.id > teamLastId) {
                        teamLastId = event.id
                        channel.trySend(event)
                    }
                    // Delivery is at least once: an id at or below the last one was handled. A
                    // request still waiting comes again after every hello with its old id, on
                    // purpose (a phone that slept must find it); the conversation keys it by its id.
                    event.id != 0L && event.id <= lastId && event.type != DeskProtocol.APPROVAL_REQUEST -> Unit
                    else -> {
                        if (event.id > lastId) lastId = event.id
                        channel.trySend(event)
                        // The team chat belongs to the project: another one open, another chat.
                        if (teamOpen && event.type == DeskProtocol.SESSION_PROJECT && event.id > replayedTo) {
                            teamLastId = 0
                            webSocket.send(DeskProtocol.team(true, 0))
                        }
                    }
                }
            }
        }

        private fun handleBeforeHello(webSocket: WebSocket, event: DeskEvent) {
            when (event.type) {
                DeskProtocol.HELLO -> {
                    val hello = DeskHello.from(event) ?: return
                    if (session != null && session != hello.session) {
                        // The desktop moved to another session: our `since` belonged to the old
                        // one. Start over and replay this session from its beginning.
                        session = hello.session
                        wanted = Wanted.One(hello.session)
                        lastId = 0
                        teamLastId = 0
                        channel.trySend(DeskEvent(0, DeskProtocol.LOCAL_RESET))
                        open()
                        return
                    }
                    session = hello.session
                    // Stay with it: a window opened on the desktop meanwhile is a newer session,
                    // and a reconnect shouldn't jump to it.
                    wanted = Wanted.One(hello.session)
                    followed = true
                    replayedTo = hello.last
                    attempt = 0
                    _link.value = DeskLink.Following(target, hello)
                    channel.trySend(event)
                    if (teamOpen) webSocket.send(DeskProtocol.team(true, teamLastId))
                }
                DeskProtocol.ERROR -> {
                    if (wanted is Wanted.One && event.string("message").orEmpty().startsWith(NO_SESSION)) {
                        switchTo(Wanted.Latest) // it was deleted on the desktop
                        return
                    }
                    refusal = event.string("message")?.takeIf { it.isNotBlank() } ?: "the desktop refused"
                    webSocket.close(NORMAL_CLOSE, null)
                }
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(NORMAL_CLOSE, null)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            synchronized(lock) {
                val current = gen == generation && address != null
                if (current && followed && reason == NO_SESSION) {
                    return switchTo(Wanted.Latest) // deleted on the desktop while it was followed
                }
            }
            dropped(refusal, if (code == NORMAL_CLOSE) "the desktop closed the link" else "closed ($code)")
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            val refused = response?.takeIf { it.code == HTTP_UNAUTHORIZED || it.code == HTTP_FORBIDDEN }?.let {
                val body = runCatching { it.body?.string() }.getOrNull()
                DeskProtocol.refusalBody(body) ?: "not allowed (${it.code})"
            }
            dropped(refusal ?: refused, t.message ?: "could not reach the desktop")
        }

        private fun dropped(refusedWith: String?, why: String): Unit = synchronized(lock) {
            if (gen != generation || address == null) return
            socket = null
            val wait = if (refusedWith != null) {
                _link.value = DeskLink.Refused(target, refusedWith)
                refusedRetryMs
            } else {
                _link.value = DeskLink.Retrying(target, why)
                retryDelayMs(attempt++)
            }
            retryJob = scope.launch {
                delay(wait)
                synchronized(lock) { if (gen == generation && address != null) open() }
            }
        }
    }

    companion object {
        private const val NORMAL_CLOSE = 1000
        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_FORBIDDEN = 403
        private const val NO_SESSION = "no session"
        private const val REFUSED_RETRY_MS = 15_000L
        private const val FIRST_RETRY_MS = 1_000L
        private const val MAX_RETRY_MS = 30_000L
        private const val MAX_DOUBLINGS = 5
        private const val REF_SUFFIX = 6

        /** 1 s, 2 s, 4 s ... up to 30 s between attempts after a dropped connection. */
        fun backoff(attempt: Int): Long =
            (FIRST_RETRY_MS shl attempt.coerceAtMost(MAX_DOUBLINGS)).coerceAtMost(MAX_RETRY_MS)
    }
}
