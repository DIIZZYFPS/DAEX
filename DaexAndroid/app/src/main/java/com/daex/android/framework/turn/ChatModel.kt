package com.daex.android.framework.turn

import com.google.gson.JsonArray
import com.google.gson.JsonObject

/** A model that answers in the OpenAI chat format. Streams to the sink as it goes. */
interface ChatModel {
    suspend fun complete(request: ChatRequest, sink: TurnSink): ChatReply
}

data class ChatRequest(
    val messages: List<JsonObject>,
    /** OpenAI tool schemas; empty for none. */
    val tools: JsonArray,
    val maxTokens: Int
)

data class ToolCall(val id: String, val name: String, val arguments: String)

data class ChatReply(
    val content: String,
    val reasoning: String = "",
    val toolCalls: List<ToolCall> = emptyList(),
    val finishReason: String? = null,
    val promptTokens: Int? = null,
    /** Decode speed, when the server measured it. */
    val tokensPerSecond: Double? = null
)

/** The tools a turn may call: their schemas, and running one by name with JSON arguments. */
interface ToolRunner {
    fun schemas(): JsonArray
    suspend fun run(name: String, arguments: String): String
}
