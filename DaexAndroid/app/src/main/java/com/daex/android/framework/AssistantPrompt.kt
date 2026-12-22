package com.daex.android.framework

import com.daex.android.ui.components.COMPACTION_PREFIX
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val VERY_SHORT_REPLY = 256
private const val SHORT_REPLY = 512

/**
 * The assistant's system instructions, shared by every engine. `where` finishes "You are Icarus,
 * the ...". `systemContext` is made of the blocks below; it is added as it is.
 *
 * Kept short for the window's sake, not for speed: a phone's NPU reads this in about 20 ms.
 */
@Suppress("LongParameterList")
fun assistantInstructions(
    where: String,
    isLiveVoiceActive: Boolean,
    hasTools: Boolean,
    customSystemPrompt: String,
    systemContext: String,
    maxTokens: Int,
    hasHistory: Boolean = true,
    now: Date = Date()
): String = buildList {
    // The weekday and the date the way tools take them: "tomorrow at 3" has to become one.
    val time = SimpleDateFormat("EEEE yyyy-MM-dd HH:mm", Locale.US).format(now)
    add("You are Icarus, the $where. Be brief and direct; no commentary about yourself unless asked. It is $time.")
    if (hasTools) {
        add(
            // Without the second sentence, half of all plain questions set off a tool (docs/mobile_harness.md).
            "When the user asks for something a tool does, call a tool; never say it is done unless you called one. " +
                "Questions, advice, ideas, recipes, writing and maths are yours to answer without tools. " +
                "Describe or identify attached images directly without calling tools."
        )
    }
    if (isLiveVoiceActive) {
        add(
            "This is a live voice conversation: answer in 1 to 3 friendly spoken sentences, under 60 words, " +
                "with no lists or formatting."
        )
    } else if (hasHistory) {
        add("Earlier messages start with how long ago they were, like '[5m ago]'. Don't start yours that way.")
    }
    if (customSystemPrompt.isNotBlank()) {
        add("The user's own instructions, on top of the above:\n${customSystemPrompt.trim()}")
    }
    if (systemContext.isNotBlank()) add(systemContext.trim())
    if (maxTokens <= VERY_SHORT_REPLY) {
        add("The user wants very short replies: keep thinking and answer under 50 words.")
    } else if (maxTokens <= SHORT_REPLY) {
        add("The user wants short replies: keep thinking and answer brief.")
    }
}.joinToString("\n\n")

/** What is remembered about the user; empty while the memory holds only its placeholders. */
fun memoryBlock(memory: String): String {
    val facts = memory.lines().map {
        it.trim()
    }.filter { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith("- (No ") }
    if (facts.isEmpty()) return ""
    return "<about_the_user>\n${facts.joinToString("\n")}\n</about_the_user>\n" +
        "Use this to fit your answers to the user, without mentioning that you remember it."
}

/** Excerpts found for the question, as many as fit in `maxChars`; the first are the best matches. */
fun documentsBlock(excerpts: List<String>, maxChars: Int = DOCUMENT_CHARS): String {
    var left = maxChars
    val fitting = excerpts.takeWhile { excerpt ->
        left -= excerpt.length
        left >= 0
    }.ifEmpty { excerpts.take(1).map { it.take(maxChars) } }
    if (fitting.isEmpty()) return ""
    return "<documents>\n${fitting.joinToString("\n---\n")}\n</documents>\n" +
        "Excerpts from the user's documents. Answer from them if they are relevant."
}

/** Excerpts about this app, for questions about what it can do. */
fun aboutBlock(excerpts: List<String>): String =
    if (excerpts.isEmpty()) {
        ""
    } else {
        "<about_daex>\n${excerpts.joinToString(
            "\n---\n"
        )}\n</about_daex>\nAnswer questions about yourself from this."
    }

/** The summary [ContextWindow] made of earlier turns that no longer fit. */
fun earlierBlock(summary: String?): String {
    val lines = summary?.removePrefix(COMPACTION_PREFIX)?.trim().orEmpty()
    return if (lines.isEmpty()) "" else "<earlier_in_this_chat>\n$lines\n</earlier_in_this_chat>"
}

private const val DOCUMENT_CHARS = 3_500
