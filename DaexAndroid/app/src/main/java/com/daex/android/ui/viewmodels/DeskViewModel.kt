package com.daex.android.ui.viewmodels

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.daex.android.data.DaexPreferences
import com.daex.android.framework.Message
import com.daex.android.framework.desk.DeskAddress
import com.daex.android.framework.desk.DeskApprovals
import com.daex.android.framework.desk.DeskClient
import com.daex.android.framework.desk.DeskConversation
import com.daex.android.framework.desk.DeskDiscovery
import com.daex.android.framework.desk.DeskEvent
import com.daex.android.framework.desk.DeskLink
import com.daex.android.framework.desk.DeskProjects
import com.daex.android.framework.desk.DeskProtocol
import com.daex.android.framework.desk.DeskSession
import com.daex.android.framework.desk.DeskSessions
import com.daex.android.framework.desk.DeskTeam
import com.daex.android.framework.desk.DeskTeamMessage
import com.daex.android.framework.desk.DiscoveredDesk
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * The Desk conversation: the desktop agent followed over the Portal. Separate from ChatViewModel
 * on purpose. The desktop owns this conversation, so nothing here touches ObjectBox, RAG, core
 * memory or the on-device model.
 */
class DeskViewModel(
    private val preferences: DaexPreferences?,
    private val http: OkHttpClient = defaultHttp(),
    clientFactory: (ViewModel) -> DeskClient = { vm -> DeskClient(http, vm.viewModelScope) },
    appContext: Context? = null
) : ViewModel() {

    /** What the Desk screen shows of the session followed, besides the conversation itself. */
    data class Standing(
        /** Who answers, in another agent's session; null when it's Icarus. */
        val agent: String? = null,
        val parent: String? = null,
        val mode: String? = null,
        /** Speaker labels by message id, where it isn't you or Icarus. */
        val speakers: Map<String, String> = emptyMap()
    )

    private val client = clientFactory(this)
    private val conversation = DeskConversation()
    private val team = DeskTeam()
    private val listHttp = http.newBuilder().callTimeout(LIST_SECONDS, TimeUnit.SECONDS).build()

    val link: StateFlow<DeskLink> = client.link

    private val _messages = MutableStateFlow<List<Message>>(emptyList())
    val messages: StateFlow<List<Message>> = _messages.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _approvals = MutableStateFlow<List<DeskApprovals.Request>>(emptyList())

    /** Requests waiting for a person, oldest first. */
    val approvals: StateFlow<List<DeskApprovals.Request>> = _approvals.asStateFlow()

    /** Those that the answer to the first may cover as well. */
    private val _alike = MutableStateFlow<List<DeskApprovals.Request>>(emptyList())
    val alike: StateFlow<List<DeskApprovals.Request>> = _alike

    private val _project = MutableStateFlow(DeskProjects.State())

    /** The project open in the desktop's conversation, and the ones that may be opened. */
    val project: StateFlow<DeskProjects.State> = _project.asStateFlow()

    private val _standing = MutableStateFlow(Standing())
    val standing: StateFlow<Standing> = _standing.asStateFlow()

    private val _sessions = MutableStateFlow<List<DeskSession>?>(null)

    /** Every session on the desktop, as last listed; null until then. */
    val sessions: StateFlow<List<DeskSession>?> = _sessions.asStateFlow()

    private val _sessionId = MutableStateFlow<String?>(null)

    /** The session followed, or being opened. */
    val sessionId: StateFlow<String?> = _sessionId.asStateFlow()

    private val _teamMessages = MutableStateFlow<List<DeskTeamMessage>>(emptyList())
    val teamMessages: StateFlow<List<DeskTeamMessage>> = _teamMessages.asStateFlow()

    private val _teamNotice = MutableStateFlow<String?>(null)

    /** Why something said in the team chat went nowhere, until something else is said. */
    val teamNotice: StateFlow<String?> = _teamNotice.asStateFlow()

    private val _teamShown = MutableStateFlow(false)

    /** The team chat is shown instead of the conversation. */
    val teamShown: StateFlow<Boolean> = _teamShown.asStateFlow()

    private val _editingAddress = MutableStateFlow(false)

    /** The address panel is open over the conversation. */
    val editingAddress: StateFlow<Boolean> = _editingAddress.asStateFlow()

    private val _address = MutableStateFlow("")
    val address: StateFlow<String> = _address.asStateFlow()

    private val _savedAddresses = MutableStateFlow<List<String>>(emptyList())
    val savedAddresses: StateFlow<List<String>> = _savedAddresses.asStateFlow()

    private val _backgroundWatchEnabled = MutableStateFlow(false)
    val backgroundWatchEnabled: StateFlow<Boolean> = _backgroundWatchEnabled.asStateFlow()

    private val linkHoldersLock = Any()
    private var activeLinkHolders = 0

    private val discovery = appContext?.let(::DeskDiscovery)
    val discoveredDesks: StateFlow<List<DiscoveredDesk>> =
        discovery?.desks ?: MutableStateFlow(emptyList())

    init {
        viewModelScope.launch {
            client.events.collect { event ->
                take(event)
                publish()
            }
        }
        viewModelScope.launch {
            preferences?.deskAddressesFlow?.collect { _savedAddresses.value = it }
        }
        viewModelScope.launch {
            preferences?.backgroundDeskWatchFlow?.collect { _backgroundWatchEnabled.value = it }
        }
    }

    private fun take(event: DeskEvent) {
        when (event.type) {
            DeskProtocol.TEAM_CHANNEL, DeskProtocol.TEAM_MESSAGE -> return team.apply(event)
            DeskProtocol.HELLO -> _sessionId.value = event.string("session")
            DeskProtocol.LOCAL_RESET -> team.clear()
            DeskProtocol.WORKER_STATUS, DeskProtocol.ERROR -> if (_teamShown.value && isRefusal(event)) {
                _teamNotice.value = event.string("text") ?: event.string("message")
            }
        }
        conversation.apply(event)
    }

    /** For this phone only, and not about a turn: something it sent was turned down. */
    private fun isRefusal(event: DeskEvent) = event.id == 0L && event.int("turn") == null

    private val loaded = viewModelScope.launch {
        _address.value = preferences?.deskAddressFlow?.first().orEmpty()
    }

    /** Opens the link (Desk screen or background service) to the saved address, if there is one. */
    fun start() = acquireLink()

    /** Leaves the link if no other surface (e.g. DeskCompanionService) still holds it open. */
    fun pause() = releaseLink()

    fun acquireLink() {
        val shouldConnect = synchronized(linkHoldersLock) {
            activeLinkHolders++
            activeLinkHolders == 1
        }
        if (shouldConnect) {
            viewModelScope.launch {
                loaded.join()
                DeskAddress.parse(_address.value)?.let { client.connect(it) }
            }
        }
    }

    fun releaseLink() {
        val shouldDisconnect = synchronized(linkHoldersLock) {
            activeLinkHolders = (activeLinkHolders - 1).coerceAtLeast(0)
            activeLinkHolders == 0
        }
        if (shouldDisconnect) client.disconnect()
    }

    fun setBackgroundWatchEnabled(enabled: Boolean) {
        _backgroundWatchEnabled.value = enabled
        viewModelScope.launch { preferences?.setBackgroundDeskWatch(enabled) }
    }

    /** Keeps [sessions] current for as long as it's collected: while the Desk screen is visible. */
    suspend fun watchSessions() {
        while (true) {
            val listed = DeskAddress.parse(_address.value)?.let { DeskSessions.fetch(it, listHttp) }
            // Kept when a listing fails: the link says what's wrong, and the list is still true.
            if (listed != null) _sessions.value = listed
            delay(LIST_EVERY_MS)
        }
    }

    /** Opens one of the desktop's sessions here. What others are looking at doesn't change. */
    fun open(session: String) {
        _teamShown.value = false
        client.closeTeam()
        if (session == _sessionId.value) return
        _sessionId.value = session
        client.follow(session)
    }

    /** Starts a session of its own on the desktop; the last one is kept. */
    fun startNew() {
        _teamShown.value = false
        client.closeTeam()
        _sessionId.value = null
        client.startNew()
    }

    fun showTeam(shown: Boolean) {
        _teamShown.value = shown
        _teamNotice.value = null
        if (shown) client.openTeam() else client.closeTeam()
    }

    /** Says something in the team chat: `@name words` to that agent, anything else to Icarus. */
    fun say(text: String): Boolean {
        val (to, words) = DeskTeam.addressed(text)
        _teamNotice.value = null
        return words.isNotEmpty() && client.say(to, words)
    }

    fun editAddress(editing: Boolean) {
        _editingAddress.value = editing
    }

    fun startDiscovery() {
        discovery?.start()
    }

    fun stopDiscovery() {
        discovery?.stop()
    }

    fun removeAddress(target: String) {
        val clean = target.trim()
        val remaining = _savedAddresses.value.filterNot { it.equals(clean, ignoreCase = true) }
        _savedAddresses.value = remaining
        viewModelScope.launch { preferences?.removeDeskAddress(clean) }
        if (_address.value.equals(clean, ignoreCase = true)) {
            val next = remaining.firstOrNull().orEmpty()
            _address.value = next
            _sessions.value = null
            client.disconnect()
            DeskAddress.parse(next)?.let { client.connect(it) }
        }
    }

    /** Saves a new desktop address and connects to it. Returns what's wrong with it, or null. */
    fun setAddress(input: String): String? {
        val parsed = DeskAddress.parse(input)
        // network_security_config allows the unencrypted link only to *.ts.net names.
        val problem = when {
            parsed == null -> "that doesn't look like an address"
            !parsed.isTailnetName -> "use the desktop's MagicDNS name (name.tailnet.ts.net), not an IP or short name"
            else -> null
        }
        if (parsed == null || problem != null) return problem
        val clean = input.trim()
        _address.value = clean
        _savedAddresses.value = listOf(clean) +
            _savedAddresses.value.filterNot { it.equals(clean, ignoreCase = true) }
        _editingAddress.value = false
        _sessions.value = null
        viewModelScope.launch { preferences?.setDeskAddress(clean) }
        client.disconnect()
        client.connect(parsed)
        return null
    }

    /** Asks in the session followed. False when it didn't leave: there's no connection. */
    fun send(text: String): Boolean {
        val question = text.trim()
        val ref = question.takeIf { it.isNotEmpty() }?.let(client::ask) ?: return false
        conversation.asked(ref, question)
        publish()
        return true
    }

    /** Stops the turn the desktop is working on (it's forgotten, as if never asked). */
    fun stop() {
        conversation.currentTurn?.let { client.stop(it) }
    }

    /**
     * Answers a waiting request. The card stays until the Portal says how it ended: someone at
     * the desktop may have answered first.
     */
    fun decide(id: String, approve: Boolean, always: Boolean = false, scope: String? = null) {
        if (client.decide(id, approve, always, scope)) {
            conversation.approvals.sent(id)
        } else {
            conversation.approvals.notSent(id, "not sent: the desktop isn't connected")
        }
        publish()
    }

    /** Opens one of the desktop's projects in the conversation (for everyone), or none. */
    fun openProject(name: String?) {
        client.openProject(name)
    }

    private fun publish() {
        _messages.value = conversation.toMessages()
        _isBusy.value = conversation.isBusy
        _approvals.value = conversation.approvals.pending
        _alike.value = conversation.approvals.alike
        _project.value = conversation.projects.state
        _standing.value = with(conversation) { Standing(agent, parent, mode, speakers()) }
        _teamMessages.value = team.messages
    }

    override fun onCleared() {
        discovery?.stop()
        client.disconnect()
    }

    companion object {
        private const val LIST_EVERY_MS = 3_000L
        private const val LIST_SECONDS = 8L
        private const val PING_SECONDS = 20L

        // No read timeout: a turn can take minutes between events. Pings keep NAT paths alive
        // and notice a dead link.
        fun defaultHttp(): OkHttpClient = OkHttpClient.Builder()
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(PING_SECONDS, TimeUnit.SECONDS)
            .build()
    }
}
