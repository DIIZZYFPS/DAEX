package com.daex.android.framework.tools

/** Every tool the phone has, for the model, the settings page and the saved choices alike. */
object ToolRegistry {
    val ALL: List<PhoneTool> = listOf(
        PhoneTool(
            "navigate",
            "Directions",
            "Distance and travel time. Uses the internet: your location and the destination go to map services",
            true,
            "Directions, distance or travel time to a place",
            listOf(
                Param("destination", "Place or address"),
                Param("from", "Start, only if the user named one", false),
                Param("mode", "driving, walking, cycling or transit", false)
            ),
            { "finding the way to ${it.text("destination")}" }
        ),
        PhoneTool(
            "find_places",
            "Places nearby",
            "What is close to you. Uses the internet: your location and what you look for go to a map service",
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
            "Get the weather and multi-day forecast; without a place, it is for where the user is",
            listOf(
                Param("place", "City, only if the user named one", false),
                Param("day", "today, tomorrow, a weekday, or week", false)
            ),
            { "checking the weather" }
        ),
        PhoneTool(
            "phone_call",
            "Calls",
            "A card that calls a contact or number when you confirm",
            true,
            "Phone a person or number",
            listOf(Param("who", "Contact name or number")),
            { "looking up ${it.text("who")}" }
        ),
        PhoneTool(
            "send_message",
            "Texts",
            "A card with the text, to edit and send",
            true,
            "Text a person",
            listOf(Param("who", "Contact name or number"), Param("text", "The message")),
            { "writing to ${it.text("who")}" }
        ),
        PhoneTool(
            "send_email",
            "Email",
            "A card that opens the email in your mail app",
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
            "A card that starts a timer in your clock app",
            true,
            "Start a countdown timer",
            listOf(
                Param("length", "With its unit, such as 12 minutes or 90 seconds"),
                Param("label", "Label", false)
            ),
            { "setting a timer" }
        ),
        PhoneTool(
            "create_event",
            "Calendar",
            "A card that opens the event in your calendar; you save it there",
            true,
            "Add a calendar event",
            listOf(Param("title", "Title"), Param("start", "YYYY-MM-DDTHH:MM")),
            { "filling in the event" }
        ),
        PhoneTool(
            "request_ride",
            "Rides",
            "A card that opens Waymo or Uber; you book it there",
            true,
            "Order a ride: Waymo or Uber",
            listOf(Param("destination", "Where to"), Param("service", "waymo or uber", false)),
            { "getting a ride to ${it.text("destination")}" }
        ),
        PhoneTool(
            "open_app",
            "Apps",
            "A card that opens an installed app",
            true,
            "Open an installed app",
            listOf(Param("name", "App name")),
            { "opening ${it.text("name")}" }
        ),
        PhoneTool(
            "play_media",
            "Music and video",
            "A card that asks your music app to play something",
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

    private val openAppCue = Regex(
        "\\b(open|launch|start|switch to|go to|take me to|pull up|bring up|fire up)\\b",
        RegexOption.IGNORE_CASE
    )

    /** Whether `question` asks to open an app, rather than asking about what is already on screen. */
    fun asksToOpenApp(question: String): Boolean = openAppCue.containsMatchIn(question)

    private val clockCue = Regex(
        "\\b(timers?|alarms?|wake|remind|count ?down|stopwatch|(?:ping|notify|alert|buzz) me)\\b",
        RegexOption.IGNORE_CASE
    )

    /** Whether `question` asks for an alarm or timer, rather than how long something takes. */
    fun asksForTheClock(question: String): Boolean = clockCue.containsMatchIn(question)

    private val eveningCue = Regex("\\b(tonight|this evening)\\b", RegexOption.IGNORE_CASE)
    private val morningCue = Regex("\\b(tomorrow|morning|a\\.?m)\\b", RegexOption.IGNORE_CASE)

    /** Whether a time in `question` is this evening's: the model sometimes answers "9:45 tonight" with 09:45. */
    fun isForTonight(question: String): Boolean =
        eveningCue.containsMatchIn(question) && !morningCue.containsMatchIn(question)

    private val writing = Regex("\\b(write|draft|compose|reword|rewrite|note|letter)\\b", RegexOption.IGNORE_CASE)

    /** Whether the answer is a text for the user to have: "write a thank-you note". */
    fun asksForAText(question: String) = writing.containsMatchIn(question)

    private val bareWeather = Regex(
        "(?:(?:what|how)(?:'s| is|s)? )?(?:the )?(weather|forecast)(?: like| looking)?" +
            "( today| tomorrow| tonight| now| right now)?[?.! ]*",
        RegexOption.IGNORE_CASE
    )

    /** "How's the weather?" makes a small model ask where; with "here" in it, it looks it up. */
    fun inFull(question: String) = bareWeather.matchEntire(question.trim())
        ?.destructured?.let { (what, day) -> "What's the ${what.lowercase()} here${day.lowercase()}?" } ?: question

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
