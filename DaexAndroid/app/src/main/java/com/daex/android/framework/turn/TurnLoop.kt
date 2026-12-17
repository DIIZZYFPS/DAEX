package com.daex.android.framework.turn

import com.google.gson.JsonArray
import com.google.gson.JsonObject

/**
 * The phone's own agent loop for models that answer in the OpenAI chat format (llama-server
 * today): call the model, run the tool calls it asks for, give it the results, and repeat until
 * it answers or runs out of turns.
 *
 * A Kotlin cut of DAEX-Desk's `harness.py` `Agent`, keeping what was measured there (THESIS.md):
 * tool output keeps its start and end, results older than two assistant turns shrink to a stub,
 * and a model out of turns is asked for an answer from what it has. The phone's own memory,
 * RAG and compaction stay where they are (ChatViewModel); this only runs one turn.
 *
 * On-device LiteRT models don't use it: LiteRT-LM runs their tools itself.
 */
class TurnLoop(
    private val model: ChatModel,
    private val tools: ToolRunner,
    private val budget: TurnBudget,
    private val maxTurns: Int = DEFAULT_MAX_TURNS
) {

    /**
     * Runs one question. `history` is the earlier conversation in the chat format, `question`
     * the new user message. Text and thinking stream to [sink] as they arrive.
     */
    suspend fun run(system: String, history: List<JsonObject>, question: String, sink: TurnSink): TurnResult {
        val messages = (history + message("user", question)).toMutableList()
        val turn = Turn(message("system", system), messages, tools.schemas())
        for (number in 1..maxTurns) {
            step(turn, number, sink)?.let { return it }
        }
        // Out of tool calls: one more call, without tools, for an answer from what it has.
        turn.messages += message("user", FINAL_ANSWER)
        val last = model.complete(ChatRequest(turn.request(), JsonArray(), budget.replyTokens), sink)
        return TurnResult(last.content.trim().ifEmpty { turn.text }, maxTurns, done = false, reason = "max_turns")
    }

    /** One call to the model and the tools it asked for; the result if the turn ended. */
    private suspend fun step(turn: Turn, number: Int, sink: TurnSink): TurnResult? {
        stubUsed(turn.messages)
        val request = turn.request()
        val requestChars = chars(request) + turn.schemas.toString().length
        if (requestChars / turn.charsPerToken > budget.tokens) {
            return TurnResult(turn.text, number - 1, done = false, reason = REASON_OVER_BUDGET)
        }
        val reply = model.complete(ChatRequest(request, turn.schemas, budget.replyTokens), sink)
        reply.promptTokens?.takeIf { it > 0 }?.let { turn.charsPerToken = requestChars.toDouble() / it }
        turn.text = reply.content.trim()
        return when {
            // A cut-off reply may hold a half-written tool call: none of it is kept or run.
            reply.finishReason == FINISH_LENGTH -> TurnResult(turn.text, number, done = false, reason = FINISH_LENGTH)
            reply.toolCalls.isEmpty() -> {
                turn.messages += assistant(reply)
                val answered = turn.text.isNotEmpty()
                TurnResult(turn.text, number, done = answered, reason = if (answered) "answered" else "empty")
            }
            else -> {
                turn.messages += assistant(reply)
                for (call in reply.toolCalls) {
                    sink.onTool(call.name)
                    val output = tools.run(call.name, call.arguments)
                    turn.messages += toolResult(call.id, truncate(output, budget.toolOutputChars))
                }
                null
            }
        }
    }

    /** What one question has built up so far. */
    private class Turn(val system: JsonObject, val messages: MutableList<JsonObject>, val schemas: JsonArray) {
        var text = ""
        var charsPerToken = DEFAULT_CHARS_PER_TOKEN

        fun request() = listOf(system) + messages
    }

    private fun toolResult(id: String, output: String) = JsonObject().apply {
        addProperty("role", "tool")
        addProperty("tool_call_id", id)
        addProperty("content", output)
    }

    private fun assistant(reply: ChatReply) = message("assistant", reply.content).apply {
        // Thinking models expect their own reasoning back within the turn.
        if (reply.reasoning.isNotEmpty()) addProperty("reasoning_content", reply.reasoning)
        if (reply.toolCalls.isNotEmpty()) {
            add(
                "tool_calls",
                JsonArray().apply {
                    reply.toolCalls.forEach { call ->
                        add(
                            JsonObject().apply {
                                addProperty("id", call.id)
                                addProperty("type", "function")
                                add(
                                    "function",
                                    JsonObject().apply {
                                        addProperty("name", call.name)
                                        addProperty("arguments", call.arguments)
                                    }
                                )
                            }
                        )
                    }
                }
            )
        }
    }

    companion object {
        const val DEFAULT_MAX_TURNS = 8
        const val FINISH_LENGTH = "length"
        const val REASON_OVER_BUDGET = "over_budget"

        /** Results this many assistant turns old are shortened to a stub (harness.py). */
        const val STUB_AFTER_TURNS = 2
        const val STUB_CHARS = 200
        const val STUB_MARK = "[rest removed:"
        private const val HEAD_SHARE = 2.0 / 3
        private const val DEFAULT_CHARS_PER_TOKEN = 3.5

        const val FINAL_ANSWER = "You are out of tool calls. Answer now from what you have read. " +
            "Say which parts you could not check instead of guessing them."

        fun message(role: String, content: String) = JsonObject().apply {
            addProperty("role", role)
            addProperty("content", content)
        }

        /** Keep the start and the end of a tool's output, saying what was left out. */
        fun truncate(output: String, cap: Int): String {
            if (output.length <= cap) return output
            val head = output.take((cap * HEAD_SHARE).toInt())
            val tail = output.takeLast(cap - head.length)
            val omitted = output.length - head.length - tail.length
            return "$head\n[... $omitted chars omitted: you have NOT seen them; ask for less to see them. " +
                "Do not guess. ...]\n$tail"
        }

        /** Shorten tool results that [STUB_AFTER_TURNS] assistant turns have followed. */
        fun stubUsed(messages: MutableList<JsonObject>) {
            var seen = 0
            for (i in messages.indices.reversed()) {
                val role = messages[i].get("role")?.asString
                if (role == "assistant") seen++
                if (role != "tool" || seen < STUB_AFTER_TURNS) continue
                val content = messages[i].get("content")?.asString.orEmpty()
                if (content.length > STUB_CHARS * 2 && STUB_MARK !in content) {
                    messages[i].addProperty(
                        "content",
                        "${content.take(STUB_CHARS)}\n$STUB_MARK ${content.length} chars originally. " +
                            "Do not guess it; run the tool again.]"
                    )
                }
            }
        }

        private fun chars(messages: List<JsonObject>) = messages.sumOf { it.toString().length }
    }
}

/** What a turn's caller sees while it runs. */
interface TurnSink {
    fun onText(text: String)
    fun onThinking(text: String)
    fun onTool(name: String)
}

data class TurnResult(val text: String, val turns: Int, val done: Boolean, val reason: String)

/**
 * The token budget a model gets, and what it means for tool output (harness.py `size_budget`,
 * `tool_output_chars`). Sized from the model's context; the caps were measured at 16k.
 */
data class TurnBudget(val tokens: Int, val replyTokens: Int) {
    val toolOutputChars: Int
        get() = (MAX_TOOL_OUTPUT_CHARS * tokens / FULL_SIZE_BUDGET)
            .coerceIn(MIN_TOOL_OUTPUT_CHARS, MAX_TOOL_OUTPUT_CHARS)

    companion object {
        const val DEFAULT_BUDGET = 16_000
        private const val MAX_REPLY_TOKENS = 4_096
        private const val REPLY_SHARE = 4
        private const val MARGIN = 256
        private const val FULL_SIZE_BUDGET = 16_000
        private const val MAX_TOOL_OUTPUT_CHARS = 1_500
        private const val MIN_TOOL_OUTPUT_CHARS = 1_000

        /**
         * The budget for a context of `nCtx` tokens: DEFAULT_BUDGET (a trim that recomputes half
         * of it stays cheap), never past what fits beside the reply.
         */
        fun forContext(nCtx: Int?): TurnBudget {
            if (nCtx == null || nCtx <= 0) return TurnBudget(DEFAULT_BUDGET, MAX_REPLY_TOKENS)
            val reply = minOf(MAX_REPLY_TOKENS, nCtx / REPLY_SHARE)
            val fits = nCtx - reply - MARGIN
            return TurnBudget(minOf(DEFAULT_BUDGET, fits).coerceAtLeast(1), reply)
        }
    }
}
