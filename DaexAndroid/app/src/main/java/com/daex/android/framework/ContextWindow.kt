package com.daex.android.framework

import com.daex.android.ui.components.COMPACTION_PREFIX
import java.io.File
import kotlin.math.ceil

/**
 * What of a conversation fits in a model's window, and what is kept of the part that doesn't.
 *
 * The summary of dropped turns is extractive: the questions and the start of their answers.
 * DAEX-Desk measured it against one written by the model (THESIS.md 3.11): as good, and free,
 * where a phone would spend about 10 seconds writing one.
 */
object ContextWindow {
    private const val ASCII = 128
    private const val ASCII_CHARS_PER_TOKEN = 3.5
    private const val MESSAGE_TOKENS = 8
    private const val AUDIO_TOKENS_PER_SECOND = 25
    private const val AUDIO_BYTES_PER_SECOND = 32_000
    private const val IMAGE_TOKENS = 280
    private const val SUMMARY_CHARS = 1_200
    private const val ASKED_CHARS = 90
    private const val ANSWERED_CHARS = 140

    /** Tokens of `text`, rounded up: English runs at about 4.4 characters each, other scripts near one. */
    fun tokens(text: String): Int {
        val ascii = text.count { it.code < ASCII }
        return ceil(ascii / ASCII_CHARS_PER_TOKEN).toInt() + (text.length - ascii)
    }

    /** Thinking isn't counted: it is shown to the user but never sent back. */
    fun tokens(message: Message): Int {
        val audio = message.audioPath
            ?.let { File(it).length() / AUDIO_BYTES_PER_SECOND * AUDIO_TOKENS_PER_SECOND } ?: 0L
        val image = if (message.imagePath != null) IMAGE_TOKENS else 0
        return MESSAGE_TOKENS + tokens(message.text) + audio.toInt() + image
    }

    fun tokens(messages: List<Message>): Int = messages.sumOf { tokens(it) }

    /** The newest of `messages` that fit in `budget` tokens, starting at something the user said. */
    fun newest(messages: List<Message>, budget: Int): List<Message> {
        var left = budget
        return messages.takeLastWhile { message ->
            left -= tokens(message)
            left >= 0
        }.dropWhile { it.role != "user" }
    }

    data class Compaction(val kept: List<Message>, val dropped: List<Message>, val summary: String)

    /**
     * Splits a conversation that no longer fits: the newest turns stay, up to half of `budget` so
     * that it isn't needed again at once, and the rest becomes a summary. Null if it all fits.
     * The last message (the question being asked) always stays.
     */
    @Suppress("ReturnCount")
    fun compact(messages: List<Message>, budget: Int): Compaction? {
        if (tokens(messages) <= budget) return null
        val kept = newest(messages, budget / 2).ifEmpty { messages.takeLast(1) }
        val dropped = messages.dropLast(kept.size)
        if (dropped.isEmpty()) return null
        return Compaction(kept, dropped, summarise(dropped))
    }

    /** Questions and the start of their answers, the newest first to be kept when room is short. */
    fun summarise(dropped: List<Message>): String {
        val lines = mutableListOf<String>()
        for (message in dropped) {
            when {
                isSummary(message) -> lines += message.content.removePrefix(COMPACTION_PREFIX).trim().lines()
                message.role == "user" -> {
                    val asked = when {
                        message.audioPath != null -> "(a voice message)"
                        message.imagePath != null && message.content.isBlank() -> "(an image)"
                        else -> message.content
                    }
                    lines += "- asked: ${clip(asked, ASKED_CHARS)}"
                }
                message.role == "model" && message.text.isNotBlank() ->
                    lines += "  answered: ${clip(message.text, ANSWERED_CHARS)}"
            }
        }
        var left = SUMMARY_CHARS
        val newest = lines.takeLastWhile { line ->
            left -= line.length + 1
            left >= 0
        }
        return "$COMPACTION_PREFIX\n" + newest.joinToString("\n")
    }

    fun isSummary(message: Message): Boolean = message.content.startsWith(COMPACTION_PREFIX)

    private fun clip(text: String, max: Int): String {
        val line = text.trim().replace(Regex("\\s+"), " ")
        return if (line.length <= max) line else line.take(max).trimEnd() + "…"
    }
}

private const val MS_PER_MINUTE = 60_000L
private const val MS_PER_HOUR = 60 * MS_PER_MINUTE
private const val MS_PER_DAY = 24 * MS_PER_HOUR

/** How long ago something was said, as the model is told. */
fun ago(ms: Long): String = when {
    ms < MS_PER_MINUTE -> "just now"
    ms < MS_PER_HOUR -> "${ms / MS_PER_MINUTE}m ago"
    ms < MS_PER_DAY -> "${ms / MS_PER_HOUR}h ago"
    else -> "${ms / MS_PER_DAY}d ago"
}
