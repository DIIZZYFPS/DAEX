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
 * The phone's connection to the DAEX Desk Portal: one WebSocket that follows the desktop's text
 * session (DAEX-Desk `docs/portal.md`). It sends `hello` with `since`, delivers each event once
 * in order, and reconnects with backoff, resuming from the last event it handled.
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

    // Resume point within the followed session; ids are numbered per session.
    private var session: String? = null
    private var lastId = 0L
    private val refs = AtomicInteger()

    fun connect(target: DeskAddress) {
        synchronized(lock) {
            if (address == target && socket != null) return
            address = target
            attempt = 0
            open()
        }
    }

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

    fun newConversation(): Boolean = send(DeskProtocol.newConversation())

    fun openProject(name: String?): Boolean = send(DeskProtocol.openProject(name))

    fun decide(id: String, approve: Boolean, always: Boolean = false): Boolean =
        send(DeskProtocol.decide(id, approve, always))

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

        override fun onOpen(webSocket: WebSocket, response: Response) {
            synchronized(lock) {
                if (gen != generation) return
                webSocket.send(DeskProtocol.hello(lastId))
            }
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val event = DeskProtocol.parse(text) ?: return
            synchronized(lock) {
                when {
                    gen != generation -> Unit
                    !followed -> handleBeforeHello(webSocket, event)
                    // Delivery is at least once: an id at or below the last one was handled. A
                    // request still waiting comes again after every hello with its old id, on
                    // purpose (a phone that slept must find it); the conversation keys it by its id.
                    event.id != 0L && event.id <= lastId && event.type != DeskProtocol.APPROVAL_REQUEST -> Unit
                    else -> {
                        if (event.id > lastId) lastId = event.id
                        channel.trySend(event)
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
                        lastId = 0
                        channel.trySend(DeskEvent(0, DeskProtocol.LOCAL_RESET))
                        open()
                        return
                    }
                    session = hello.session
                    followed = true
                    attempt = 0
                    _link.value = DeskLink.Following(target, hello)
                    channel.trySend(event)
                }
                DeskProtocol.ERROR -> {
                    refusal = event.string("message")?.takeIf { it.isNotBlank() } ?: "the desktop refused"
                    webSocket.close(NORMAL_CLOSE, null)
                }
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(NORMAL_CLOSE, null)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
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
