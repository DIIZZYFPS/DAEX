package com.daex.android.framework.tools

import com.daex.android.framework.cards.ActionCard
import com.google.gson.JsonArray
import com.google.gson.JsonObject

/** One argument of a tool, as the model is told about it. */
data class Param(
    val name: String,
    val description: String,
    val required: Boolean = true,
    val type: String = "string"
)

/**
 * What a tool did. `text` is for the model. `reply` is set by tools that act: it is what the user
 * is told, written by the code that did it, and it ends the turn. The model doesn't get to
 * describe an action it can't see, and the user doesn't wait for it to. The same goes for an action
 * that couldn't start: told "no contact found", the model said "I have drafted a message" anyway.
 *
 * A `card` to confirm ends the turn the same way: the user answers it in their own time. One that
 * only informs doesn't.
 */
data class ToolResult(val text: String, val reply: String? = null, val card: ActionCard? = null) {
    /** Nothing is left for the model to say. */
    val endsTurn: Boolean get() = reply != null || card?.canAct == true

    companion object {
        /** A card that informs; the model still answers the question, from `text`. */
        fun show(card: ActionCard, text: String) =
            ToolResult("$text\nThe user sees this on a card. Answer their question in one short sentence.", card = card)

        fun confirm(card: ActionCard) = ToolResult(
            "The user now sees a card to confirm this. It is NOT done yet: say it is ready to confirm, nothing more.",
            card = card
        )

        fun done(reply: String) = ToolResult(reply, reply)

        /** It couldn't act: `reply` says why, or asks the user for what is missing. */
        fun ask(reply: String) = ToolResult(reply, reply)
    }
}

/** The arguments the model gave. Small models mix up types, so each is read leniently. */
class ToolArgs(private val json: JsonObject) {
    fun text(name: String): String {
        val value = json.get(name) ?: return ""
        return when {
            value.isJsonNull -> ""
            value.isJsonPrimitive -> value.asString.trim()
            else -> value.toString()
        }
    }

    /** "12", 12, 12.0 or "12 minutes". */
    fun number(name: String): Double? = Regex("""-?\d+(\.\d+)?""").find(text(name))?.value?.toDoubleOrNull()
}

/**
 * A tool the model can call; [PhoneToolbox] runs it. Measured on the phone's Gemma 4 E2B (docs/mobile_harness.md):
 * - Few, specific tools. 14 were picked right every time; 30 were too, but then plain questions
 *   set off actions. Merge or drop one before adding one.
 * - Short descriptions, and arguments a person would say ("who", not a number to look up).
 * - Never name one `call`: it collides with Gemma's own syntax and fails to parse every time.
 */
@Suppress("LongParameterList")
class PhoneTool(
    val name: String,
    /** For the settings page. */
    val label: String,
    val about: String,
    val defaultEnabled: Boolean,
    /** For the model. */
    val description: String,
    val params: List<Param> = emptyList(),
    /** The work line shown while it runs. */
    val status: (ToolArgs) -> String
) {
    /** Name, description and parameters as JSON schema: what LiteRT takes, and the inside of OpenAI's. */
    fun schema(): JsonObject = JsonObject().apply {
        addProperty("name", name)
        addProperty("description", description)
        add(
            "parameters",
            JsonObject().apply {
                addProperty("type", "object")
                add(
                    "properties",
                    JsonObject().apply {
                        params.forEach { param ->
                            add(
                                param.name,
                                JsonObject().apply {
                                    addProperty("type", param.type)
                                    addProperty("description", param.description)
                                }
                            )
                        }
                    }
                )
                add("required", JsonArray().apply { params.filter { it.required }.forEach { add(it.name) } })
            }
        )
    }
}
