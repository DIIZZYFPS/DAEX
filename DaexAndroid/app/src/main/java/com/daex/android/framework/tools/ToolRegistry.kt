package com.daex.android.framework.tools

/** Every tool the phone has, for the model, the settings page and the saved choices alike. */
object ToolRegistry {
    val ALL: List<PhoneTool> = listOf(
        PhoneTool(
            "navigate",
            "Directions",
            "Open directions in your maps app",
            true,
            "Start directions to a place in Maps",
            listOf(Param("destination", "Place or address"), Param("mode", "driving, walking or transit", false)),
            { "finding the way to ${it.text("destination")}" }
        ),
        PhoneTool(
            "find_places",
            "Places nearby",
            "Show places near you in your maps app",
            true,
            "Show restaurants, shops or gas stations near the user on a map",
            listOf(Param("query", "What to look for")),
            { "looking for ${it.text("query")}" }
        ),
        PhoneTool(
            "get_weather",
            "Weather",
            "Uses the internet: sends the place, or roughly where you are, to open-meteo.com",
            false,
            "Get the weather forecast",
            listOf(
                Param("place", "City; leave out for here", false),
                Param("day", "today, tomorrow or a weekday", false)
            ),
            { "checking the weather" }
        ),
        PhoneTool(
            "phone_call",
            "Calls",
            "Open the dialler for a contact or number; you press call",
            true,
            "Phone a person or number",
            listOf(Param("who", "Contact name or number")),
            { "looking up ${it.text("who")}" }
        ),
        PhoneTool(
            "send_message",
            "Texts",
            "Write a text to a contact or number; you press send",
            true,
            "Text a person",
            listOf(Param("who", "Contact name or number"), Param("text", "The message")),
            { "writing to ${it.text("who")}" }
        ),
        PhoneTool(
            "send_email",
            "Email",
            "Write an email; you press send",
            true,
            "Draft an email",
            listOf(Param("to", "Recipient"), Param("subject", "Subject"), Param("body", "Body")),
            { "writing to ${it.text("to")}" }
        ),
        PhoneTool(
            "set_alarm",
            "Alarms",
            "Set an alarm in your clock app",
            true,
            "Set an alarm for a clock time",
            listOf(Param("time", "24-hour HH:MM"), Param("label", "Label", false)),
            { "setting an alarm" }
        ),
        PhoneTool(
            "set_timer",
            "Timers",
            "Start a timer in your clock app",
            true,
            "Start a countdown timer",
            listOf(Param("length", "With its unit, such as 12 minutes or 90 seconds")),
            { "setting a timer" }
        ),
        PhoneTool(
            "create_event",
            "Calendar",
            "Fill in a calendar event; you press save",
            true,
            "Add a calendar event",
            listOf(Param("title", "Title"), Param("start", "YYYY-MM-DDTHH:MM")),
            { "filling in the event" }
        ),
        PhoneTool(
            "request_ride",
            "Rides",
            "Open Waymo or Uber for a ride; you book it",
            true,
            "Order a ride: Waymo or Uber",
            listOf(Param("destination", "Where to"), Param("service", "waymo or uber", false)),
            { "getting a ride to ${it.text("destination")}" }
        ),
        PhoneTool(
            "open_app",
            "Apps",
            "Open an installed app",
            true,
            "Open an installed app",
            listOf(Param("name", "App name")),
            { "opening ${it.text("name")}" }
        ),
        PhoneTool(
            "play_media",
            "Music and video",
            "Ask your music app to play something",
            true,
            "Play music, a podcast or a video",
            listOf(Param("query", "What to play")),
            { "finding ${it.text("query")}" }
        ),
        PhoneTool(
            "device_status",
            "This phone",
            "Battery, storage and model",
            true,
            "Battery, storage and phone model",
            emptyList(),
            { "checking the phone" }
        ),
        PhoneTool(
            "search_past_chats",
            "Past chats",
            "Search your earlier conversations with ICARUS",
            true,
            "Recall what the user said in an earlier conversation",
            listOf(Param("query", "Topic")),
            { "searching past chats" }
        )
    )

    /** Offered only while documents are attached, so it has no switch of its own. */
    val SEARCH_DOCUMENTS = PhoneTool(
        "search_documents",
        "Documents",
        "Search the documents attached to a chat",
        true,
        "Search the documents the user attached to this chat",
        listOf(Param("query", "What to find")),
        { "searching your documents" }
    )

    private val pastCue = Regex(
        "\\b(remember|recall|remind me what|forgot|told|tell you|said|say|mention(ed)?|talk(ed)?|discuss(ed)?|" +
            "chats?|conversations?|earlier|previous(ly)?|again|other day|did (i|we|you)|(was|were) (my|the|that))\\b",
        RegexOption.IGNORE_CASE
    )

    /**
     * Whether `question` could be about an earlier conversation. Gemma 4 E2B searches them for any
     * question it finds hard ("any tips for sleeping?"), so on the phone it is only offered then.
     */
    fun mayBeAboutThePast(question: String): Boolean = pastCue.containsMatchIn(question)

    private val clockCue = Regex("\\b(timers?|alarms?|wake|remind|count ?down)", RegexOption.IGNORE_CASE)

    /** Whether `question` asks for an alarm or timer, rather than how long something takes. */
    fun asksForTheClock(question: String): Boolean = clockCue.containsMatchIn(question)

    private val eveningCue = Regex("\\b(tonight|this evening)\\b", RegexOption.IGNORE_CASE)
    private val morningCue = Regex("\\b(tomorrow|morning|a\\.?m)\\b", RegexOption.IGNORE_CASE)

    /** Whether a time in `question` is this evening's: the model sometimes answers "9:45 tonight" with 09:45. */
    fun isForTonight(question: String): Boolean =
        eveningCue.containsMatchIn(question) && !morningCue.containsMatchIn(question)

    val DEFAULT_DISABLED: Set<String> = ALL.filter { !it.defaultEnabled }.map { it.name }.toSet()

    /**
     * The tools turned off, from a choice saved before these replaced the old ones. Tools that
     * carried over keep their setting; the new ones start at their defaults, not all on.
     */
    fun migrateDisabled(old: Set<String>): Set<String> {
        val carried = mapOf(
            "launchApp" to "open_app",
            "sendEmail" to "send_email",
            "recallMemory" to "search_past_chats",
            "batteryStatus" to "device_status"
        )
        val off = carried.filterKeys { it in old }.values
        return DEFAULT_DISABLED - carried.values.toSet() + off
    }
}
