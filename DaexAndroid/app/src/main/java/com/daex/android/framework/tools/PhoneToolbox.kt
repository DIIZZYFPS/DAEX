package com.daex.android.framework.tools

import android.content.Context
import com.daex.android.data.DaexMemory

/** Runs what [ToolRegistry] lists. */
class PhoneToolbox(
    private val context: Context,
    private val memory: DaexMemory?,
    private val permissions: RuntimePermissions,
    private val whereabouts: Whereabouts = PhoneWhereabouts(context, permissions)
) {
    private val web = WebJson()

    /**
     * The tools for one turn, or null for none: the ones left on, if tools are on at all, and the
     * search of attached documents when there is one (a voice message has no text to look them up
     * with beforehand). `question` is what a small model is asked, if it is known: past chats are
     * left out when it isn't about them, and alarms and timers are refused.
     */
    @Suppress("LongParameterList")
    fun forTurn(
        isToolCallingEnabled: Boolean,
        disabledToolIds: Set<String>,
        onStatusUpdate: ((String?) -> Unit)?,
        searchDocuments: (suspend (String) -> List<String>)?,
        question: String? = null
    ): PhoneToolRunner? {
        val tools = selectTools(isToolCallingEnabled, disabledToolIds, hasDocSearch = searchDocuments != null, question)
        if (tools.isEmpty()) return null
        val actions = PhoneActions(context, Contacts(context, permissions), whereabouts, Maps(context, web))
        val weather = Weather(whereabouts, web)
        // Alarms and timers run without a card, so the question has to be about one.
        val unasked = if (question == null || ToolRegistry.asksForTheClock(question)) emptySet() else CLOCK_TOOLS
        return PhoneToolRunner(tools, onStatusUpdate) { name, args ->
            if (name == ToolRegistry.SEARCH_DOCUMENTS.name) {
                documents(searchDocuments?.invoke(args.text("query")).orEmpty())
            } else if (Contacts.isNobody(args.text("who").ifEmpty { args.text("to") })) {
                // The model wrote its answer as a message to the user, or to "[name]".
                // If a text is what the user wants, there it is.
                val written = args.text("body").ifEmpty { args.text("text") }
                if (written.length >= A_TEXT && ToolRegistry.asksForAText(question.orEmpty())) {
                    return@PhoneToolRunner ToolResult("Shown to the user.", reply = written)
                }
                ToolResult("error: nothing was written. Give the user the answer, or the full text, here in the chat.")
            } else if (name in unasked) {
                ToolResult("error: the user didn't ask for that. Answer their question instead, without a tool.")
            } else {
                execute(name, args, actions, weather, question.orEmpty())
            }
        }
    }

    @Suppress("CyclomaticComplexMethod") // one line per tool
    private suspend fun execute(
        name: String,
        args: ToolArgs,
        actions: PhoneActions,
        weather: Weather,
        question: String
    ) = when (name) {
        "navigate" -> actions.navigate(args.text("destination"), args.text("from"), args.text("mode"))
        "find_places" -> actions.findPlaces(args.text("query"))
        "get_weather" -> weather.forecast(args.text("place"), args.text("day"))
        "phone_call" -> actions.phoneCall(args.text("who"))
        "send_message" -> actions.sendMessage(args.text("who"), args.text("text"))
        "send_email" -> actions.sendEmail(args.text("to"), args.text("subject"), args.text("body"))
        "set_alarm" -> actions.setAlarm(args.text("time"), args.text("label"), ToolRegistry.isForTonight(question))
        "set_timer" -> actions.setTimer(args.text("length"), args.text("label"), question)
        "create_event" -> actions.createEvent(args.text("title"), args.text("start"))
        "request_ride" -> actions.requestRide(args.text("destination"), args.text("service"))
        "open_app" -> actions.openApp(args.text("name"))
        "play_media" -> actions.playMedia(args.text("query"))
        "device_status" -> actions.deviceStatus()
        "search_past_chats" -> ToolResult(searchChats(args.text("query")))
        else -> ToolResult("error: $name does nothing yet.")
    }

    private fun selectTools(
        isToolCallingEnabled: Boolean,
        disabledToolIds: Set<String>,
        hasDocSearch: Boolean,
        question: String?
    ): List<PhoneTool> = buildList {
        if (isToolCallingEnabled) addAll(ToolRegistry.ALL.filter { it.name !in disabledToolIds })
        if (question != null && !ToolRegistry.mayBeAboutThePast(question)) {
            removeAll { it.name == "search_past_chats" }
        }
        if (question != null && !ToolRegistry.asksToOpenApp(question)) {
            removeAll { it.name == "open_app" }
        }
        if (hasDocSearch) add(ToolRegistry.SEARCH_DOCUMENTS)
    }

    private suspend fun searchChats(query: String): String {
        val found = memory?.searchMessages(query, maxResults = CHAT_RESULTS).orEmpty()
        if (found.isEmpty()) return "Nothing about that in earlier conversations."
        return found.joinToString("\n") { "${it.message.role}: ${it.message.content.take(CHAT_CHARS)}" }
    }

    private fun documents(found: List<String>) =
        ToolResult(
            found.take(DOCUMENT_RESULTS).joinToString("\n---\n").ifEmpty { "Nothing about that in the documents." }
        )

    private companion object {
        const val A_TEXT = 40
        val CLOCK_TOOLS = setOf("set_alarm", "set_timer")
        const val CHAT_RESULTS = 5
        const val CHAT_CHARS = 300
        const val DOCUMENT_RESULTS = 3
    }
}
