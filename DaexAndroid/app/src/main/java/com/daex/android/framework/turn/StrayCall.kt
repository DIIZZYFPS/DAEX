package com.daex.android.framework.turn

/**
 * Catches a tool call that the model wrote into its reply. It happens when no tool is offered (any
 * more), and what the user wanted is then often inside: the email it meant to send is the note
 * they asked for.
 */
class StrayCall {
    private var call: StringBuilder? = null

    /** The part of `text` that is the reply. */
    fun feed(text: String): String {
        val start = if (call != null) 0 else text.indexOf(OPEN)
        if (start < 0) return text
        call = (call ?: StringBuilder()).append(text, start, text.length)
        return text.substring(0, start)
    }

    /** The longest text in the call, if it has one long enough to be an answer. */
    fun answer(): String? = call?.split(QUOTE)
        ?.filterIndexed { i, _ -> i % 2 == 1 }
        ?.maxByOrNull { it.length }
        ?.trim()
        ?.takeIf { it.length >= MIN_CHARS }

    val isEmpty: Boolean get() = call == null

    private companion object {
        const val OPEN = "<|tool_call>"
        const val QUOTE = "<|\"|>"
        const val MIN_CHARS = 40
    }
}
