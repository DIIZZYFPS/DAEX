package com.daex.android.framework

/**
 * Pulls Gemma 4's thought channel (`<|channel>thought ... <channel|>`) out of the streamed
 * reply text when the runtime leaves it inline instead of reporting it in `Message.channels`.
 *
 * Streaming hands over arbitrary chunks, so a tag can arrive split ("<|chan" then "nel>").
 * Text that could still be the start of a tag is held back until the next chunk settles it;
 * [finish] releases whatever is left at the end of the reply.
 */
class ThoughtChannelSplitter(
    private val open: String = "<|channel>",
    private val close: String = "<channel|>",
    /** The channel's name, written straight after [open]; not part of the thought itself. */
    private val label: String = "thought"
) {
    /** One run of text from a chunk, either the reply or the model's thinking. */
    data class Part(val text: String, val isThought: Boolean)

    private val pending = StringBuilder()
    private var inThought = false
    private var atThoughtStart = false

    fun feed(chunk: String): List<Part> {
        pending.append(chunk)
        return drain(final = false)
    }

    fun finish(): List<Part> = drain(final = true)

    private fun drain(final: Boolean): List<Part> {
        val parts = mutableListOf<Part>()
        var settled = false
        while (pending.isNotEmpty() && !settled) {
            settled = step(parts, final)
        }
        return parts
    }

    /** Moves one run of text out of [pending]; true once nothing more can be decided yet. */
    private fun step(parts: MutableList<Part>, final: Boolean): Boolean {
        if (inThought && atThoughtStart && !stripLabel(final)) return true
        val tag = if (inThought) close else open
        val at = pending.indexOf(tag)
        // Without a whole tag, everything goes except a tail that might be the start of one.
        val end = if (at >= 0) at else pending.length - (if (final) 0 else partialTagSuffix(tag))
        emit(parts, pending.substring(0, end))
        pending.delete(0, if (at >= 0) at + tag.length else end)
        if (at >= 0) {
            inThought = !inThought
            atThoughtStart = inThought
        }
        return at < 0
    }

    /**
     * Drops the channel name (and the newline after it) at the start of a thought. Returns false
     * when there isn't enough text yet to tell, so the caller waits for more.
     */
    private fun stripLabel(final: Boolean): Boolean {
        val needed = label.length + 1
        if (pending.length < needed && !final && label.startsWith(pending.toString())) return false
        if (pending.startsWith(label)) {
            pending.delete(0, label.length)
            if (pending.startsWith("\n")) pending.delete(0, 1)
        }
        atThoughtStart = false
        return true
    }

    private fun partialTagSuffix(tag: String): Int {
        for (len in minOf(tag.length - 1, pending.length) downTo 1) {
            if (tag.startsWith(pending.substring(pending.length - len))) return len
        }
        return 0
    }

    private fun emit(parts: MutableList<Part>, text: String) {
        if (text.isEmpty()) return
        val last = parts.lastOrNull()
        if (last != null && last.isThought == inThought) {
            parts[parts.lastIndex] = last.copy(text = last.text + text)
        } else {
            parts += Part(text, inThought)
        }
    }
}
