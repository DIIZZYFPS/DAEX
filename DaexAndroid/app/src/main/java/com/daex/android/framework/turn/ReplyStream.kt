package com.daex.android.framework.turn

import com.daex.android.framework.GenerationResult
import kotlin.math.round

/**
 * What one on-device turn sends to the screen: thinking in one <|think|> block, then the reply,
 * whichever pass of the turn they come from.
 */
class ReplyStream(
    private val maxChunks: Int,
    private val onToken: (String) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val reply = StringBuilder()
    private var chunks = 0
    private var firstAt = 0L
    private var lastAt = 0L
    private var isThinking = false

    /** Whether anything has been shown: from then on the turn can't quietly start over. */
    val hasStarted: Boolean get() = firstAt != 0L

    /** The reply reached the length the user allows. */
    val isFull: Boolean get() = chunks >= maxChunks

    fun thinking(text: String) {
        // Thinking once the reply has begun has nowhere to go.
        if (text.isEmpty() || reply.isNotEmpty()) return
        if (!isThinking) onToken(THINK_OPEN)
        isThinking = true
        tick()
        onToken(text)
    }

    fun reply(text: String) {
        if (text.isEmpty()) return
        endThinking()
        tick()
        chunks++
        reply.append(text)
        onToken(text)
    }

    /** Words the app writes itself, on a line of their own. */
    fun say(text: String) = reply(if (reply.isBlank()) text else "\n\n$text")

    fun finish(): GenerationResult {
        endThinking()
        val seconds = (lastAt - firstAt) / MS_PER_SECOND
        val speed = if (seconds > 0 && ticks > 1) (ticks - 1) / seconds else 0.0
        return GenerationResult(reply.toString(), round(speed * TENTHS) / TENTHS)
    }

    private var ticks = 0

    private fun tick() {
        lastAt = clock()
        if (firstAt == 0L) firstAt = lastAt
        ticks++
    }

    private fun endThinking() {
        if (isThinking) onToken(THINK_CLOSE)
        isThinking = false
    }

    private companion object {
        const val THINK_OPEN = "<|think|>"
        const val THINK_CLOSE = "</think|>"
        const val MS_PER_SECOND = 1000.0
        const val TENTHS = 10.0
    }
}
