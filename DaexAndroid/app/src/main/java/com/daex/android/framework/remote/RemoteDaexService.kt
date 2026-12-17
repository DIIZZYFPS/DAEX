package com.daex.android.framework.remote

import android.content.Context
import com.daex.android.data.DaexMemory
import com.daex.android.framework.BackendType
import com.daex.android.framework.DaexService
import com.daex.android.framework.GenerationResult
import com.daex.android.framework.Message
import com.daex.android.framework.assistantInstructions
import com.daex.android.framework.desk.DeskAddress
import com.daex.android.framework.deviceTools
import com.daex.android.framework.turn.ChatModel
import com.daex.android.framework.turn.ChatReply
import com.daex.android.framework.turn.ChatRequest
import com.daex.android.framework.turn.ToolRunner
import com.daex.android.framework.turn.TurnBudget
import com.daex.android.framework.turn.TurnLoop
import com.daex.android.framework.turn.TurnSink
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * The desktop's model as a phone engine: the conversation, memory, RAG and tools are the phone's,
 * and only the completions come from the desktop: through the Portal, which lends its model to
 * paired devices (found by [DeskModelDiscovery]). Stateless, unlike the Desk link: each question
 * sends the history.
 */
class RemoteDaexService(
    private val context: Context,
    private val daexMemory: DaexMemory?,
    private val http: OkHttpClient = defaultHttp()
) : DaexService {

    @Volatile private var endpoint: String? = null
    private var modelName: String? = null
    private var budget = TurnBudget.forContext(null)

    @Volatile private var call: Call? = null

    /** The model the desktop serves, as it names it (a file name for llama-server). */
    val servedModel: String? get() = modelName

    override val contextBudget: Int? get() = budget.tokens.takeIf { endpoint != null }

    /** `modelPath` is the `/v1` endpoint. Fails if the desktop model can't be reached. */
    override suspend fun initContext(
        modelPath: String,
        backendType: BackendType,
        isSpeculativeDecodingEnabled: Boolean
    ): BackendType = withContext(Dispatchers.IO) {
        val base = modelPath.trimEnd('/')
        val models = getJson("$base/models")
            ?: throw IOException("can't reach the desktop model at ${base.substringAfter("//").substringBefore('/')}")
        modelName = firstModel(models)
        // llama-server tells its context size at /props; others don't, and get the default budget.
        val nCtx = getJson("${base.removeSuffix("/v1")}/props")
            ?.getAsJsonObject("default_generation_settings")?.get("n_ctx")?.asInt
        budget = TurnBudget.forContext(nCtx)
        endpoint = base
        BackendType.REMOTE
    }

    override suspend fun releaseContext() {
        cancelGeneration()
        endpoint = null
    }

    override fun isLoaded(): Boolean = endpoint != null

    override fun cancelGeneration() {
        call?.cancel()
    }

    @Suppress("LongParameterList")
    override suspend fun generateResponse(
        messages: List<Message>,
        systemContext: String,
        isReasoningEnabled: Boolean,
        temperature: Float,
        topK: Int,
        topP: Float,
        customSystemPrompt: String,
        isToolCallingEnabled: Boolean,
        disabledToolIds: Set<String>,
        onRequestPermission: (suspend (String, String) -> Boolean)?,
        onStatusUpdate: ((String?) -> Unit)?,
        maxTokens: Int,
        isLiveVoiceActive: Boolean,
        conversationId: String?,
        onToken: (String) -> Unit
    ): GenerationResult {
        val base = checkNotNull(endpoint) { NOT_CONNECTED }
        val system = assistantInstructions(
            where = "assistant, running on the user's desktop computer and used from their phone " +
                "(the tools, memory and documents are the phone's)",
            isLiveVoiceActive = isLiveVoiceActive,
            isToolCallingEnabled = isToolCallingEnabled,
            disabledToolIds = disabledToolIds,
            customSystemPrompt = customSystemPrompt,
            systemContext = systemContext,
            maxTokens = maxTokens
        )
        val tools: ToolRunner = if (isToolCallingEnabled) {
            LiteRtToolRunner(deviceTools(context, daexMemory, disabledToolIds, onRequestPermission, onStatusUpdate))
        } else {
            NoTools
        }
        val sink = ThinkingMarkers(onToken)
        val model = Measured(
            OpenAiChatModel(http, base, modelName, Sampling(temperature, topP, topK, isReasoningEnabled)) { call = it }
        )
        val history = messages.dropLast(1).mapNotNull { chatMessage(it, isLiveVoiceActive) }
        val question = messages.lastOrNull()?.content.orEmpty().ifBlank { "[voice message]" }
        val result = TurnLoop(model, tools, budget).run(system, history, question, sink)
        sink.close()
        val text = result.text.ifEmpty {
            val why = UNANSWERED[result.reason] ?: "the desktop model gave no answer"
            onToken(why)
            why
        }
        return GenerationResult(text, model.tokensPerSecond)
    }

    /** One completion with no tools and no thinking: titles, memory curation, suggestions. */
    override suspend fun generateSilent(prompt: String, maxTokens: Int): String {
        val base = checkNotNull(endpoint) { NOT_CONNECTED }
        val sampling = Sampling(SILENT_TEMPERATURE, topP = 1f, topK = SILENT_TOP_K, thinking = false)
        val model = OpenAiChatModel(http, base, modelName, sampling)
        val request = ChatRequest(listOf(TurnLoop.message("user", prompt)), JsonArray(), maxTokens)
        return model.complete(request, Silent).content.trim()
    }

    private fun getJson(url: String): JsonObject? = runCatching {
        http.newCall(Request.Builder().url(url).build()).execute().use { response ->
            response.body?.string()?.takeIf { response.isSuccessful }?.let { JsonParser.parseString(it).asJsonObject }
        }
    }.getOrNull()

    /** Streams thinking the way the on-device engine does: one <|think|> block, then the reply. */
    private class ThinkingMarkers(private val onToken: (String) -> Unit) : TurnSink {
        private var thinking = false
        private var replied = false

        override fun onThinking(text: String) {
            // Thinking between tool calls once the reply has begun has nowhere to go.
            if (replied) return
            if (!thinking) onToken(THINK_OPEN)
            thinking = true
            onToken(text)
        }

        override fun onText(text: String) {
            close()
            replied = true
            onToken(text)
        }

        override fun onTool(name: String) = Unit

        fun close() {
            if (thinking) onToken(THINK_CLOSE)
            thinking = false
        }
    }

    /** Keeps the server's decode speed from the last call of a turn. */
    private class Measured(private val model: ChatModel) : ChatModel {
        var tokensPerSecond = 0.0

        override suspend fun complete(request: ChatRequest, sink: TurnSink): ChatReply =
            model.complete(request, sink).also { reply ->
                reply.tokensPerSecond?.let { tokensPerSecond = Math.round(it * TENTHS) / TENTHS }
            }
    }

    private object NoTools : ToolRunner {
        override fun schemas() = JsonArray()
        override suspend fun run(name: String, arguments: String) = "error: no tools are enabled"
    }

    private object Silent : TurnSink {
        override fun onText(text: String) = Unit
        override fun onThinking(text: String) = Unit
        override fun onTool(name: String) = Unit
    }

    companion object {
        /** llama-server's own port: only for a Portal from before it lent the model. */
        const val LLAMA_PORT = 8080
        private const val NOT_CONNECTED = "The desktop model isn't connected."
        private const val MS_PER_SECOND = 1000
        private const val THINK_OPEN = "<|think|>"
        private const val THINK_CLOSE = "</think|>"
        private const val SILENT_TEMPERATURE = 0.3f
        private const val SILENT_TOP_K = 40
        private const val TENTHS = 10.0
        private const val SECONDS_PER_MINUTE = 60L
        private const val MINUTES_PER_HOUR = 60L
        private const val HOURS_PER_DAY = 24L
        private const val CONNECT_SECONDS = 10L

        private val UNANSWERED = mapOf(
            TurnLoop.FINISH_LENGTH to "the desktop model ran out of room for its reply",
            TurnLoop.REASON_OVER_BUDGET to "this conversation is too long for the desktop model's budget"
        )

        /** llama-server directly at a saved Desk address, or null without one: the fallback
         *  for a Portal that doesn't lend the model ([DeskModelDiscovery] asks it first). */
        fun endpointFor(deskAddress: String): String? =
            DeskAddress.parse(deskAddress)?.let { address ->
                val host = if (':' in address.host) "[${address.host}]" else address.host
                "http://$host:$LLAMA_PORT/v1"
            }

        // No read timeout: a long answer streams for minutes; a stop cancels the call.
        fun defaultHttp(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(CONNECT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build()

        /** OpenAI `/v1/models` (`data[0].id`) or llama-server's own list (`models[0].model`). */
        fun firstModel(models: JsonObject): String? =
            models.getAsJsonArray("data")?.firstOrNull()?.asJsonObject?.get("id")?.asString
                ?: models.getAsJsonArray("models")?.firstOrNull()?.asJsonObject?.get("model")?.asString

        /** An earlier message in the chat format, with the same relative time the on-device engine adds. */
        fun chatMessage(
            message: Message,
            isLiveVoiceActive: Boolean,
            now: Long = System.currentTimeMillis()
        ): JsonObject? {
            val role = mapOf("user" to "user", "model" to "assistant")[message.role]
            val text = message.content.ifBlank { if (message.audioPath != null) "[voice message]" else "" }
            if (role == null || text.isEmpty()) return null
            return TurnLoop.message(role, if (isLiveVoiceActive) text else "[${ago(now - message.timestamp)}] $text")
        }

        private fun ago(ms: Long): String {
            val seconds = ms / MS_PER_SECOND
            return when {
                seconds < SECONDS_PER_MINUTE -> "just now"
                seconds < SECONDS_PER_MINUTE * MINUTES_PER_HOUR -> "${seconds / SECONDS_PER_MINUTE}m ago"
                seconds < SECONDS_PER_MINUTE * MINUTES_PER_HOUR * HOURS_PER_DAY ->
                    "${seconds / (SECONDS_PER_MINUTE * MINUTES_PER_HOUR)}h ago"
                else -> "${seconds / (SECONDS_PER_MINUTE * MINUTES_PER_HOUR * HOURS_PER_DAY)}d ago"
            }
        }
    }
}
