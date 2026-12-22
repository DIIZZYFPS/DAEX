package com.daex.android.framework.cards

import androidx.annotation.Keep
import com.google.gson.Gson
import com.google.gson.JsonParseException
import com.google.gson.reflect.TypeToken

/**
 * Something DAEX is ready to do, shown in the chat for the user to confirm. The model only picks
 * the tool; what the card says and does is written here and in [CardActions]. It is saved with the
 * message it belongs to, and works once.
 */
@Keep // saved by field name
data class ActionCard(
    val id: String,
    val kind: Kind,
    /** Who or what it is about: "Mom", "Union Station". */
    val title: String,
    val detail: String = "",
    /** Which number, app or way to travel. A single one is not a choice, and is only shown. */
    val choices: List<Choice> = emptyList(),
    /** The one picked; [NO_CHOICE] until the user does, when DAEX can't tell. */
    val choice: Int = 0,
    /** A message the user can still edit. */
    val text: String? = null,
    /** What [CardActions] needs and nobody has to see. */
    val value: String = "",
    val state: State = State.WAITING,
    /** What happened, in words, once something did. */
    val outcome: String = "",
    /** What an information card shows. Only the one for its kind is set. */
    val route: Route? = null,
    val forecast: Forecast? = null,
    val places: List<Place>? = null
) {
    @Keep
    enum class Kind(val label: String, val verb: String) {
        CALL("call", "call"),
        TEXT("text message", "send"),
        EMAIL("email", "open mail"),
        DIRECTIONS("directions", "open maps"),
        PLACES("places nearby", "open maps"),
        RIDE("ride", "open app"),
        EVENT("calendar event", "open calendar"),
        TIMER("timer", "start timer"),
        APP("app", "open"),
        MEDIA("music and video", "play"),
        WEATHER("weather", "")
    }

    @Keep
    enum class State {
        WAITING,

        /** It only informs: nothing to confirm, and nothing runs out. */
        SHOWN,
        WORKING,
        DONE,

        /** It certainly didn't happen, so it may be tried again. */
        FAILED,

        DISMISSED,
        EXPIRED
    }

    @Keep
    data class Choice(
        val label: String,
        val value: String,
        /** Who it is, when the choices are people. */
        val name: String = ""
    )

    val picked: Choice? get() = choices.getOrNull(choice)

    /** The person, once it is clear which; otherwise what the card is about. */
    val about: String get() = picked?.name?.ifEmpty { null } ?: title

    val canAct: Boolean get() = state == State.WAITING || state == State.FAILED

    /** Nothing is left for the user to fill in. */
    val isComplete: Boolean get() = (choices.isEmpty() || picked != null) && text?.isBlank() != true

    private val action: String
        get() = when (kind) {
            Kind.CALL -> "call $about"
            Kind.TEXT -> "text $about \"$text\""
            Kind.EMAIL -> "email $about about \"$detail\""
            Kind.DIRECTIONS -> "open directions to $title"
            Kind.PLACES -> "show $title on a map"
            Kind.RIDE -> "open a ride to $title"
            Kind.EVENT -> "add \"$title\" on $detail"
            Kind.TIMER -> if (detail.isNotEmpty()) "start a $title timer for $detail" else "start a $title timer"
            Kind.APP -> "open $title"
            Kind.MEDIA -> "play $title"
            Kind.WEATHER -> "show the weather for $title"
        }

    /** Asked aloud in live voice, where the card is confirmed by a tap. */
    val question: String
        get() = action.replaceFirstChar { it.uppercase() } + "? " + if (choices.isNotEmpty() && picked == null) {
            "Pick one on the card."
        } else {
            "Tap the card to confirm."
        }

    /** What the model reads of it in later turns. */
    val summary: String
        get() = when (state) {
            State.WAITING, State.WORKING -> "(Waiting for the user to confirm: $action. Not done yet.)"
            State.SHOWN -> "(Shown on a card: $outcome)"
            State.DONE, State.FAILED -> "($outcome" + (text?.let { " It says: \"$it\"" }.orEmpty()) + ")"
            State.DISMISSED -> "(The user decided not to $action.)"
            State.EXPIRED -> "(Not done: $action. The user never confirmed it.)"
        }

    companion object {
        const val NO_CHOICE = -1
        private const val VALID_MS = 60 * 60 * 1000L
        private val gson = Gson()
        private val listType = object : TypeToken<List<ActionCard?>>() {}.type

        fun toJson(cards: List<ActionCard>): String? = if (cards.isEmpty()) null else gson.toJson(cards, listType)

        /** Cards as saved; one from a version that had other kinds is left out. */
        @Suppress("SENSELESS_COMPARISON") // Gson fills in fields without regard for nullability
        fun fromJson(json: String?): List<ActionCard> {
            if (json.isNullOrBlank()) return emptyList()
            return try {
                gson.fromJson<List<ActionCard?>?>(json, listType).orEmpty().filterNotNull()
                    .filter { it.id != null && it.kind != null && it.state != null && it.title != null }
            } catch (_: JsonParseException) {
                emptyList()
            }
        }

        /**
         * A card as it stands at `now`: an hour-old "call Mom?" shouldn't call at a stray tap, and
         * one that was cut off half-way can't be vouched for.
         */
        fun current(card: ActionCard, shownAt: Long, now: Long, wasReloaded: Boolean): ActionCard = when {
            card.state == State.WORKING && wasReloaded ->
                card.copy(state = State.DONE, outcome = "DAEX closed before this finished. Check if it went through.")
            card.canAct && now - shownAt > VALID_MS -> card.copy(state = State.EXPIRED)
            else -> card
        }

        private val yes = Regex(
            "(yes|yep|yeah|yup|confirm|do it|go ahead|send( it)?|" +
                "call( (him|her|them|it))?|open it|play it|start( it)?)",
            RegexOption.IGNORE_CASE
        )
        private val no = Regex("(no|nope|nah|cancel( it)?|never ?mind|don'?t|stop|not now)", RegexOption.IGNORE_CASE)
        private val politeness = Regex("[\\s,]+(please|thanks|thank you)$|[.!]+$", RegexOption.IGNORE_CASE)

        /** Whether `typed` is just a yes or no to a card; null when it is anything more than that. */
        fun answerIn(typed: String): Boolean? {
            val plain = typed.trim().replace(politeness, "").replace(politeness, "").trim()
            return when {
                yes.matches(plain) -> true
                no.matches(plain) -> false
                else -> null
            }
        }
    }
}
