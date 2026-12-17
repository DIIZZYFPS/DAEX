package com.daex.android.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.daex.android.data.DaexPreferences
import com.daex.android.framework.Message
import com.daex.android.framework.desk.DeskAddress
import com.daex.android.framework.desk.DeskApprovals
import com.daex.android.framework.desk.DeskClient
import com.daex.android.framework.desk.DeskConversation
import com.daex.android.framework.desk.DeskLink
import com.daex.android.framework.desk.DeskProjects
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
    clientFactory: (ViewModel) -> DeskClient = { vm -> DeskClient(defaultHttp(), vm.viewModelScope) }
) : ViewModel() {

    private val client = clientFactory(this)
    private val conversation = DeskConversation()

    val link: StateFlow<DeskLink> = client.link

    private val _messages = MutableStateFlow<List<Message>>(emptyList())
    val messages: StateFlow<List<Message>> = _messages.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _approvals = MutableStateFlow<List<DeskApprovals.Request>>(emptyList())

    /** Requests waiting for a person, oldest first. */
    val approvals: StateFlow<List<DeskApprovals.Request>> = _approvals.asStateFlow()

    private val _project = MutableStateFlow(DeskProjects.State())

    /** The project open in the desktop's conversation, and the ones that may be opened. */
    val project: StateFlow<DeskProjects.State> = _project.asStateFlow()

    private val _address = MutableStateFlow("")
    val address: StateFlow<String> = _address.asStateFlow()

    init {
        viewModelScope.launch {
            client.events.collect { event ->
                conversation.apply(event)
                publish()
            }
        }
    }

    private val loaded = viewModelScope.launch {
        _address.value = preferences?.deskAddressFlow?.first().orEmpty()
    }

    /** Opens the link (the Desk screen is showing) to the saved address, if there is one. */
    fun start() {
        viewModelScope.launch {
            loaded.join()
            DeskAddress.parse(_address.value)?.let { client.connect(it) }
        }
    }

    /** Leaves the link (the Desk screen closed). The desktop keeps working; nothing is lost. */
    fun pause() = client.disconnect()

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
        _address.value = input.trim()
        viewModelScope.launch { preferences?.setDeskAddress(input) }
        client.disconnect()
        client.connect(parsed)
        return null
    }

    fun send(text: String) {
        val question = text.trim()
        if (question.isEmpty()) return
        val ref = client.ask(question)
        if (ref == null) {
            val local = "local-${System.nanoTime()}"
            conversation.asked(local, question)
            conversation.notSent(local, "not sent: the desktop isn't connected")
        } else {
            conversation.asked(ref, question)
        }
        publish()
    }

    /** Stops the turn the desktop is working on (it's forgotten, as if never asked). */
    fun stop() {
        conversation.currentTurn?.let { client.stop(it) }
    }

    /**
     * Answers a waiting request. The card stays until the Portal says how it ended: someone at
     * the desktop may have answered first.
     */
    fun decide(id: String, approve: Boolean, always: Boolean = false) {
        if (client.decide(id, approve, always)) {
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

    /** Starts a new conversation for everyone following, the TUI included. */
    fun newConversation() {
        client.newConversation()
    }

    private fun publish() {
        _messages.value = conversation.toMessages()
        _isBusy.value = conversation.isBusy
        _approvals.value = conversation.approvals.pending
        _project.value = conversation.projects.state
    }

    override fun onCleared() {
        client.disconnect()
    }

    companion object {
        private const val PING_SECONDS = 20L

        // No read timeout: a turn can take minutes between events. Pings keep NAT paths alive
        // and notice a dead link.
        fun defaultHttp(): OkHttpClient = OkHttpClient.Builder()
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(PING_SECONDS, TimeUnit.SECONDS)
            .build()
    }
}
