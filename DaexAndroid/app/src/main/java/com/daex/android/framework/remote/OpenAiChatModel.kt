package com.daex.android.framework.remote

import com.daex.android.framework.turn.ChatModel
import com.daex.android.framework.turn.ChatReply
import com.daex.android.framework.turn.ChatRequest
import com.daex.android.framework.turn.ToolCall
import com.daex.android.framework.turn.TurnSink
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import kotlin.coroutines.coroutineContext

/** How to sample; set per question from the user's settings. */
data class Sampling(
    val temperature: Float,
    val topP: Float,
    val topK: Int,
    /** Qwen-style templates take `enable_thinking`; others ignore it. */
    val thinking: Boolean
)

/**
 * `/v1/chat/completions` on an OpenAI-compatible server (llama-server on the desktop today),
 * streamed. Thinking arrives as `reasoning_content` and goes to the sink's thinking line; tool
 * calls arrive in pieces and are put back together here.
 */
class OpenAiChatModel(
    private val http: OkHttpClient,
    /** The `/v1` base, e.g. http://daex.tailnet.ts.net:8080/v1. */
    private val endpoint: String,
    private val modelName: String?,
    private val sampling: Sampling,
    private val onCall: (Call?) -> Unit = {}
) : ChatModel {

    override suspend fun complete(request: ChatRequest, sink: TurnSink): ChatReply = coroutineScope {
        val call = http.newCall(
            Request.Builder()
                .url("$endpoint/chat/completions")
                .post(body(request).toString().toRequestBody(JSON))
                .build()
        )
        onCall(call)
        // The read below blocks: a stop (the job cancelled) has to cancel the call to end it.
        val watcher = launch {
            try {
                awaitCancellation()
            } finally {
                call.cancel()
            }
        }
        try {
            withContext(Dispatchers.IO) { read(call, sink) }
        } finally {
            watcher.cancel()
            onCall(null)
        }
    }

    private suspend fun read(call: Call, sink: TurnSink): ChatReply = call.execute().use { response ->
        if (!response.isSuccessful) {
            // The Portal refuses like the Desk link: {"error": "..."} with what to do.
            val body = response.body?.string().orEmpty()
            val said = runCatching { JsonParser.parseString(body).asJsonObject.str("error") }.getOrNull()
            throw IOException(said ?: "the desktop model said ${response.code}: ${body.take(ERROR_CHARS)}")
        }
        val source = response.body?.source() ?: throw IOException("empty reply from the desktop model")
        Stream(sink).also { readEvents(source, it) }.reply()
    }

    /** Server-sent events: `data: {chunk}` lines until `data: [DONE]` or the end. */
    private suspend fun readEvents(source: okio.BufferedSource, stream: Stream) {
        var done = false
        while (!done) {
            coroutineContext.ensureActive()
            val data = source.readUtf8Line()?.let { line ->
                if (line.startsWith("data:")) line.removePrefix("data:").trim() else ""
            }
            done = data == null || data == "[DONE]"
            data?.takeIf { !done && it.isNotEmpty() }
                ?.let { runCatching { JsonParser.parseString(it).asJsonObject }.getOrNull() }
                ?.let(stream::chunk)
        }
    }

    private fun body(request: ChatRequest) = JsonObject().apply {
        modelName?.let { addProperty("model", it) }
        add("messages", JsonArray().apply { request.messages.forEach(::add) })
        if (request.tools.size() > 0) add("tools", request.tools)
        addProperty("stream", true)
        add("stream_options", JsonObject().apply { addProperty("include_usage", true) })
        addProperty("max_tokens", request.maxTokens)
        addProperty("temperature", sampling.temperature)
        addProperty("top_p", sampling.topP)
        addProperty("top_k", sampling.topK)
        add("chat_template_kwargs", JsonObject().apply { addProperty("enable_thinking", sampling.thinking) })
    }

    /** One streamed reply being put together. */
    private class Stream(private val sink: TurnSink) {
        private val content = StringBuilder()
        private val reasoning = StringBuilder()
        private val calls = sortedMapOf<Int, Array<StringBuilder>>()
        private var finish: String? = null
        private var promptTokens: Int? = null
        private var speed: Double? = null

        fun chunk(chunk: JsonObject) {
            chunk.obj("usage")?.int("prompt_tokens")?.let { promptTokens = it }
            chunk.obj("timings")?.double("predicted_per_second")?.let { speed = it }
            val choice = chunk.getAsJsonArray("choices")?.firstOrNull()
                ?.takeIf { it.isJsonObject }?.asJsonObject ?: return
            choice.str("finish_reason")?.let { finish = it }
            val delta = choice.obj("delta") ?: return
            delta.str("reasoning_content")?.takeIf { it.isNotEmpty() }?.let {
                reasoning.append(it)
                sink.onThinking(it)
            }
            delta.str("content")?.takeIf { it.isNotEmpty() }?.let {
                content.append(it)
                sink.onText(it)
            }
            delta.getAsJsonArray("tool_calls")?.forEach { part -> addCallPart(part.asJsonObject) }
        }

        private fun addCallPart(part: JsonObject) {
            // id, name, arguments
            val parts = calls.getOrPut(part.int("index") ?: calls.size) { Array(CALL_PARTS) { StringBuilder() } }
            part.str("id")?.let { parts[0].append(it) }
            part.obj("function")?.let { fn ->
                fn.str("name")?.let { parts[1].append(it) }
                fn.str("arguments")?.let { parts[2].append(it) }
            }
        }

        fun reply() = ChatReply(
            content = content.toString(),
            reasoning = reasoning.toString(),
            toolCalls = calls.map { (i, p) ->
                ToolCall(p[0].toString().ifEmpty { "call_$i" }, p[1].toString(), p[2].toString().ifBlank { "{}" })
            },
            finishReason = finish,
            promptTokens = promptTokens,
            tokensPerSecond = speed
        )
    }

    companion object {
        private val JSON = "application/json".toMediaType()
        private const val ERROR_CHARS = 300
        private const val CALL_PARTS = 3

        private fun JsonObject.member(key: String): JsonElement? = get(key)?.takeUnless { it.isJsonNull }
        fun JsonObject.str(key: String): String? = member(key)?.takeIf { it.isJsonPrimitive }?.asString
        fun JsonObject.int(key: String): Int? = member(key)?.takeIf { it.isJsonPrimitive }?.asInt
        fun JsonObject.double(key: String): Double? = member(key)?.takeIf { it.isJsonPrimitive }?.asDouble
        fun JsonObject.obj(key: String): JsonObject? = member(key)?.takeIf { it.isJsonObject }?.asJsonObject
    }
}
