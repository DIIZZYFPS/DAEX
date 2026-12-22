package com.daex.android.framework

import android.content.Context
import android.util.Log
import com.daex.android.data.DaexMemory
import com.daex.android.framework.cards.ActionCard
import com.daex.android.framework.tools.PhoneToolRunner
import com.daex.android.framework.tools.PhoneToolbox
import com.daex.android.framework.tools.PhoneWhereabouts
import com.daex.android.framework.tools.RuntimePermissions
import com.daex.android.framework.tools.ToolRegistry
import com.daex.android.framework.tools.ToolResult
import com.daex.android.framework.tools.Whereabouts
import com.daex.android.framework.turn.ReplyStream
import com.daex.android.framework.turn.StrayCall
import com.daex.android.framework.turn.TurnBudget
import com.daex.android.framework.turn.TurnLoop
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Channel
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ModelInfo
import com.google.ai.edge.litertlm.OpenApiTool
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.SpeculativeDecodingConfig
import com.google.ai.edge.litertlm.SpeculativeDecodingMode
import com.google.ai.edge.litertlm.ThinkingConfig
import com.google.ai.edge.litertlm.ToolCall
import com.google.ai.edge.litertlm.tool
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.random.Random
import com.google.ai.edge.litertlm.Contents as LiteRtContents
import com.google.ai.edge.litertlm.Message as LiteRtMessage

enum class BackendType {
    CPU,
    GPU,
    NPU,

    /** The desktop's model, reached over the network; nothing runs on the phone. */
    REMOTE
}

data class Message(
    val id: String,
    val role: String, // "user" or "model"
    val content: String,
    val tokensPerSecond: Double = 0.0,
    val thoughtContent: String? = null,
    val toolStatus: String? = null,
    val isPinned: Boolean = false,
    val isCompacted: Boolean = false,
    val audioPath: String? = null,
    val imagePath: String? = null,
    val timestamp: Long = System.currentTimeMillis(),
    /** What this reply offers to do, for the user to confirm. */
    val cards: List<ActionCard> = emptyList()
) {
    /** The message as the model reads it later: with what became of its cards. */
    val text: String
        get() = (listOf(content).filter { it.isNotBlank() || cards.isEmpty() } + cards.map { it.summary })
            .joinToString("\n")
}

@Suppress("LongParameterList")
interface DaexService {
    suspend fun initContext(modelPath: String, backendType: BackendType, isSpeculativeDecodingEnabled: Boolean = true): BackendType
    suspend fun releaseContext()
    suspend fun generateResponse(
        messages: List<Message>,
        systemContext: String = "",
        isReasoningEnabled: Boolean = true,
        temperature: Float = 0.7f,
        topK: Int = 40,
        topP: Float = 0.9f,
        customSystemPrompt: String = "",
        isToolCallingEnabled: Boolean = false,
        disabledToolIds: Set<String> = emptySet(),
        onStatusUpdate: ((String?) -> Unit)? = null,
        maxTokens: Int = 1024,
        isLiveVoiceActive: Boolean = false,
        conversationId: String? = null,
        /** Searches the documents attached to the chat, for a model to call when it needs them. */
        searchDocuments: (suspend (String) -> List<String>)? = null,
        onToken: (String) -> Unit
    ): GenerationResult
    suspend fun generateSilent(prompt: String, maxTokens: Int = 512): String
    fun isLoaded(): Boolean

    /** Stops the generation in progress, if the engine can. */
    fun cancelGeneration() {}

    /** The tokens a request may take, with room left for the reply; null if nothing is loaded. */
    val contextBudget: Int? get() = null

    /** True if the currently loaded model ships a built-in multi-token drafter. */
    val supportsSpeculativeDecoding: Boolean get() = false
}

data class GenerationResult(
    val text: String,
    val tokensPerSecond: Double,
    val cards: List<ActionCard> = emptyList()
)

@Suppress("TooManyFunctions")
class DaexServiceImpl(
    private val context: Context,
    daexMemory: DaexMemory? = null,
    permissions: RuntimePermissions = RuntimePermissions(context),
    whereabouts: Whereabouts = PhoneWhereabouts(context, permissions)
) : DaexService {
    private val toolbox = PhoneToolbox(context, daexMemory, permissions, whereabouts)
    private var engine: Engine? = null
    private var conversation: Conversation? = null
    private var isLoaded = false
    private var modelSupportsSpecDecode = false
    private val engineMutex = Mutex()

    /**
     * Everything about [conversation] that's baked into it when it is made (instructions, sampler,
     * channels, tools) and can't be changed on a live one: if any of it differs from the next
     * turn's, the conversation is made anew.
     */
    private data class ConversationSignature(
        val conversationId: String,
        val thinking: Boolean,
        val tools: List<String>,
        val temperature: Float,
        val topK: Int,
        val topP: Float
    )

    private var conversationSignature: ConversationSignature? = null
    private var conversationMadeAt = 0L

    override val contextBudget: Int? get() = BUDGET.tokens.takeIf { isLoaded }
    override val supportsSpeculativeDecoding: Boolean get() = modelSupportsSpecDecode

    companion object {
        private const val TAG = "DaexService"

        /** The engine's window: instructions, tools, history and reply together. */
        const val CONTEXT_TOKENS = 4096
        private const val MAX_IMAGES = 4
        private val BUDGET = TurnBudget.forContext(CONTEXT_TOKENS)

        /** Calls to the model in one turn. Phone tasks take one or two. */
        private const val MAX_STEPS = 5
        private const val MAX_TRIES = 4

        /** A live-voice conversation is made anew after this long, since it holds the time. */
        private const val REUSE_MS = 5 * 60 * 1000L
        private const val WAV_HEADER_BYTES = 44L

        fun querySpeculativeDecodingSupport(modelPath: String): Boolean = runCatching {
            ModelInfo.from(modelPath).use { info ->
                (info as? ModelInfo.Llm)?.hasSpeculativeDecodingSupport() == true
            }
        }.getOrDefault(false)
    }

    override suspend fun initContext(modelPath: String, backendType: BackendType, isSpeculativeDecodingEnabled: Boolean): BackendType {
        return withContext(Dispatchers.IO) {
            engineMutex.withLock {
                initContextLocked(modelPath, backendType, isSpeculativeDecodingEnabled)
            }
        }
    }

    private suspend fun initContextLocked(
        modelPath: String,
        backendType: BackendType,
        isSpeculativeDecodingEnabled: Boolean
    ): BackendType {
        try {
            releaseContextLocked()
            val specSupported = querySpeculativeDecodingSupport(modelPath)
            val useSpecDecode = isSpeculativeDecodingEnabled && specSupported
            Log.d(
                TAG,
                "Initializing LiteRT-LM Engine (model=$modelPath, backend=$backendType, " +
                    "specSupported=$specSupported, specEnabled=$useSpecDecode)"
            )

            val backend = createBackend(backendType)

            val specConfig = if (useSpecDecode) {
                SpeculativeDecodingConfig(mode = SpeculativeDecodingMode.ON)
            } else {
                null
            }
            val config = EngineConfig(
                modelPath = modelPath,
                backend = backend,
                visionBackend = backend,
                audioBackend = Backend.CPU(), // Audio preprocessor constraint requires CPU
                maxNumTokens = CONTEXT_TOKENS,
                maxNumImages = MAX_IMAGES,
                cacheDir = context.cacheDir.absolutePath,
                speculativeDecodingConfig = specConfig
            )

            val newEngine = initializeEngineWithFallback(config, useSpecDecode)

            engine = newEngine
            modelSupportsSpecDecode = specSupported
            isLoaded = true
            Log.d(TAG, "LiteRT-LM Engine initialized successfully with $backendType")
            return backendType
        } catch (e: Exception) {
            // Cascading Fallback: NPU -> GPU -> CPU
            return when (backendType) {
                BackendType.NPU -> {
                    Log.w("DaexService", "NPU initialization failed (missing TF_LITE_AUX), attempting fallback to GPU", e)
                    initContextLocked(modelPath, BackendType.GPU, isSpeculativeDecodingEnabled)
                }
                BackendType.GPU -> {
                    Log.w("DaexService", "GPU initialization failed, attempting fallback to CPU", e)
                    initContextLocked(modelPath, BackendType.CPU, isSpeculativeDecodingEnabled)
                }
                BackendType.CPU, BackendType.REMOTE -> {
                    isLoaded = false
                    Log.e("DaexService", "Failed to initialize LiteRT-LM Engine on $backendType", e)
                    throw e
                }
            }
        }
    }

    private fun createBackend(backendType: BackendType): Backend = when (backendType) {
        BackendType.NPU -> {
            // The Hexagon half of QNN (libQnnHtpV*Skel.so) is loaded by the NPU's own
            // loader, which only searches ADSP_LIBRARY_PATH - point it at our libs.
            val nativeDir = context.applicationInfo.nativeLibraryDir
            android.system.Os.setenv(
                "ADSP_LIBRARY_PATH",
                "$nativeDir;/vendor/lib/rfsa/adsp;/vendor/dsp/cdsp;/system/lib/rfsa/adsp;/dsp",
                true
            )
            val targetLibDir = prepareDispatchLibrary()
            Log.i(TAG, "Using dispatch library dir for NPU backend: $targetLibDir")
            Backend.NPU(targetLibDir)
        }
        BackendType.GPU -> Backend.GPU()
        BackendType.CPU -> Backend.CPU() // Let LiteRT manage thread count optimally
        BackendType.REMOTE -> throw IllegalArgumentException("a desktop model doesn't load on the phone")
    }

    override suspend fun releaseContext() {
        withContext(Dispatchers.IO) {
            engineMutex.withLock {
                releaseContextLocked()
            }
        }
    }

    private fun releaseContextLocked() {
        try {
            conversation?.close()
        } catch (e: Exception) {
            Log.e("DaexService", "Error closing conversation", e)
        } finally {
            conversation = null
            conversationSignature = null
        }

        try {
            engine?.close()
        } catch (e: Exception) {
            Log.e("DaexService", "Error closing engine", e)
        } finally {
            engine = null
        }

        isLoaded = false
        modelSupportsSpecDecode = false
        Log.d("DaexService", "Engine and conversation released")
    }

    @Suppress("TooGenericExceptionCaught")
    private fun initializeEngineWithFallback(config: EngineConfig, useSpecDecode: Boolean): Engine {
        var attempt: Engine? = null
        return try {
            attempt = Engine(config)
            attempt.initialize()
            attempt
        } catch (ex: Exception) {
            runCatching { attempt?.close() }
            when {
                useSpecDecode -> {
                    Log.w(TAG, "Failed with speculative decoding, retrying without it", ex)
                    initializeEngineWithFallback(config.copy(speculativeDecodingConfig = null), useSpecDecode = false)
                }
                config.maxNumImages != null -> {
                    Log.w(TAG, "Failed with maxNumImages=${config.maxNumImages}, retrying without vision limit", ex)
                    val fallback = Engine(config.copy(maxNumImages = null))
                    fallback.initialize()
                    fallback
                }
                else -> throw ex
            }
        }
    }

    /** One question and everything needed to answer it, for however many tries it takes. */
    @Suppress("LongParameterList")
    private class Turn(
        val question: Message,
        val history: List<Message>,
        val system: (hasTools: Boolean) -> String,
        val temperature: Float,
        val topK: Int,
        val topP: Float,
        val isLiveVoiceActive: Boolean,
        val conversationId: String?,
        val tools: PhoneToolRunner?
    )

    /**
     * Answers one question, running the tools the model asks for.
     *
     * With both thinking and tools on, a first pass without thinking sees whether the model wants
     * a tool, and only if it starts to answer instead does it think. Measured on Gemma 4 E2B:
     * thinking made it pick tools worse (21 of 24 against 24 of 24) and take 7.5 s instead of 0.6,
     * while the first pass costs about 0.2 s.
     */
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
        onStatusUpdate: ((String?) -> Unit)?,
        maxTokens: Int,
        isLiveVoiceActive: Boolean,
        conversationId: String?,
        searchDocuments: (suspend (String) -> List<String>)?,
        onToken: (String) -> Unit
    ): GenerationResult {
        checkNotNull(engine) { "Model not loaded." }
        val turn = Turn(
            question = messages.last(),
            history = messages.dropLast(1),
            system = { hasTools ->
                assistantInstructions(
                    where = "assistant on this phone",
                    isLiveVoiceActive = isLiveVoiceActive,
                    hasTools = hasTools,
                    customSystemPrompt = customSystemPrompt,
                    systemContext = systemContext,
                    maxTokens = maxTokens,
                    hasHistory = messages.size > 1
                )
            },
            temperature = temperature,
            topK = topK,
            topP = topP,
            isLiveVoiceActive = isLiveVoiceActive,
            conversationId = conversationId,
            tools = toolbox.forTurn(
                isToolCallingEnabled,
                disabledToolIds,
                onStatusUpdate,
                searchDocuments,
                // A voice message has no text to go by.
                question = messages.last().takeIf { it.audioPath == null }?.content
            )
        )
        val out = ReplyStream(maxTokens, onToken)
        withContext(Dispatchers.IO) {
            val actsFirst = turn.tools != null && isReasoningEnabled && turn.question.imagePath == null
            val acted = actsFirst && answer(turn, out, thinking = false, onlyAct = true)
            if (!acted) answer(turn, out, isReasoningEnabled, onlyAct = false)
        }
        return out.finish().copy(cards = turn.tools?.cards.orEmpty())
    }

    /**
     * Runs the turn, starting over when a try fails before anything was shown or done. False if
     * `onlyAct` and the model would rather answer than act.
     */
    @Suppress("CyclomaticComplexMethod") // one branch per way a try can fail
    private suspend fun answer(turn: Turn, out: ReplyStream, thinking: Boolean, onlyAct: Boolean): Boolean {
        var history = turn.history
        var useTools = true
        // New dice every turn and after a bad call. (The NPU seems to ignore the seed; other backends may not.)
        var seed = Random.nextInt(Int.MAX_VALUE)
        var rerolled = false
        for (attempt in 1..MAX_TRIES) {
            val tools = turn.tools?.takeIf { useTools }
            val reused = reusable(turn, tools, thinking)
            try {
                val active = reused ?: open(turn, history, tools, thinking, seed)
                return converse(active, turn, tools, out, thinking, onlyAct)
            } catch (e: Exception) {
                val canStartOver = !out.hasStarted && turn.tools?.hasRun != true && attempt < MAX_TRIES
                if (isCancellation(e) || !canStartOver) throw e
                Log.w(TAG, "Try $attempt failed (reused=${reused != null}), starting over", e)
                closeConversation()
                when {
                    // E.g. left unusable by an earlier cancelProcess(): a fresh one will do.
                    reused != null -> Unit
                    isTooLong(e) && history.isNotEmpty() -> history = history.drop(history.size / 2 + 1)
                    // The model wrote a tool call LiteRT can't read: try other dice, then no tools.
                    isUnreadableCall(e) && !rerolled -> {
                        seed = Random.nextInt(Int.MAX_VALUE)
                        rerolled = true
                    }
                    isUnreadableCall(e) && tools != null -> useTools = false
                    else -> throw e
                }
            }
        }
        error("unreachable")
    }

    /** The loop: the model, the tools it asks for, the model again with what they said. */
    @Suppress("ReturnCount", "LongParameterList", "CyclomaticComplexMethod")
    private suspend fun converse(
        active: Conversation,
        turn: Turn,
        tools: PhoneToolRunner?,
        out: ReplyStream,
        thinking: Boolean,
        onlyAct: Boolean
    ): Boolean {
        var outgoing = userMessage(turn.question, ToolRegistry.inFull(turn.question.content))
        var results = emptyList<ToolResult>()
        for (step in 1..MAX_STEPS) {
            val calls = try {
                stream(active, outgoing, out, thinking, onlyAct = onlyAct && step == 1) ?: return false
            } catch (e: Exception) {
                if (step == 1 || !isUnreadableCall(e)) throw e
                break
            }
            if (calls.isEmpty() || tools == null) return true
            // Reaching for a tool there isn't (a calculator, say) is a question, not an action.
            if (onlyAct && step == 1 && calls.none { tools.has(it.name) }) return false
            results = calls.map { tools.run(it.name, Gson().toJsonTree(it.arguments).asJsonObject) }
            if (results.all { it.endsTurn }) {
                // Acted: the tools say what they did, and the model isn't asked to.
                val replies = results.mapNotNull { it.reply }.distinct()
                if (replies.isNotEmpty()) out.say(replies.joinToString("\n"))
                // The model never heard back, so this conversation can't go on from here.
                conversationSignature = null
                return true
            }
            outgoing = LiteRtMessage.tool(
                LiteRtContents.of(
                    calls.zip(results) { call, result ->
                        Content.ToolResponse(call.name, TurnLoop.truncate(result.text, BUDGET.toolOutputChars))
                    }
                )
            )
        }
        // Out of steps, or a later call couldn't be read: what the tools found is still worth having.
        conversationSignature = null
        val found = results.filter { it.card == null }.joinToString("\n") { it.reply ?: it.text }
        if (found.isNotEmpty()) out.say(found)
        return true
    }

    /**
     * Sends one message and streams what comes back. Returns the tool calls in it, or null if
     * `onlyAct` and it was the start of an answer, which is then thrown away.
     */
    @Suppress("CyclomaticComplexMethod")
    private suspend fun stream(
        active: Conversation,
        message: LiteRtMessage,
        out: ReplyStream,
        thinking: Boolean,
        onlyAct: Boolean
    ): List<ToolCall>? = withContext(Dispatchers.IO) {
        val calls = mutableListOf<ToolCall>()
        // Whatever the runtime reports as a channel is thinking (the name is the model's own);
        // anything that still slips through inline in the content is caught by the splitter.
        val splitter = ThoughtChannelSplitter()
        val stray = StrayCall()
        var stopped = false
        fun stop() {
            if (!stopped) active.cancelProcess()
            stopped = true
        }
        fun show(parts: List<ThoughtChannelSplitter.Part>) {
            for (part in parts) {
                when {
                    stopped -> return
                    onlyAct -> if (!part.isThought && part.text.isNotBlank()) stop()
                    part.isThought -> out.thinking(part.text)
                    else -> {
                        out.reply(stray.feed(part.text))
                        if (out.isFull) stop()
                    }
                }
            }
        }
        try {
            active.sendMessageAsync(message, mapOf("enable_thinking" to thinking)).collect { reply ->
                calls += reply.toolCalls
                if (!onlyAct) reply.channels.values.forEach { out.thinking(it) }
                show(splitter.feed(reply.contents.toString()))
            }
            show(splitter.finish())
            if (!stray.isEmpty && calls.isEmpty()) {
                stray.answer()?.let(out::say)
                    ?: check(out.hasStarted) { "Failed to parse tool calls: one was in the reply" }
            }
        } catch (e: Exception) {
            // Stopping it ourselves ends the flow with an error too; a stop by the user doesn't count.
            currentCoroutineContext().ensureActive()
            if (!stopped) throw e
        }
        if (onlyAct && stopped) null else calls
    }

    /** The live-voice conversation from the last turn, if it can simply go on. */
    private fun reusable(turn: Turn, tools: PhoneToolRunner?, thinking: Boolean): Conversation? {
        // Only live voice: text chat's instructions change from turn to turn (documents, times).
        val signature = signature(turn, tools, thinking)
        return conversation?.takeIf {
            turn.isLiveVoiceActive && signature != null && signature == conversationSignature && it.isAlive &&
                System.currentTimeMillis() - conversationMadeAt < REUSE_MS &&
                it.getTokenCount() + ContextWindow.tokens(turn.question) < BUDGET.tokens
        }
    }

    private fun signature(turn: Turn, tools: PhoneToolRunner?, thinking: Boolean) = turn.conversationId?.let {
        val names = tools?.tools.orEmpty().map { tool -> tool.name }
        ConversationSignature(it, thinking, names, turn.temperature, turn.topK, turn.topP)
    }

    private fun open(
        turn: Turn,
        history: List<Message>,
        tools: PhoneToolRunner?,
        thinking: Boolean,
        seed: Int
    ): Conversation {
        val system = turn.system(tools != null)
        val schemas = tools?.tools.orEmpty().map { it.schema().toString() }
        val room = BUDGET.tokens - ContextWindow.tokens(system) - schemas.sumOf { ContextWindow.tokens(it) } -
            ContextWindow.tokens(turn.question)
        val fitting = ContextWindow.newest(history, room)
        if (fitting.size < history.size) {
            Log.i(TAG, "Sending ${fitting.size} of ${history.size} earlier messages: the rest don't fit")
        }
        val historyImageLimit = (MAX_IMAGES - if (turn.question.imagePath != null) 1 else 0).coerceAtLeast(0)
        val keptImageIds = fitting.filter { it.role != "model" && !it.imagePath.isNullOrBlank() }
            .takeLast(historyImageLimit)
            .map { it.id }
            .toSet()
        val now = System.currentTimeMillis()
        val config = ConversationConfig(
            systemInstruction = LiteRtContents.of(system),
            initialMessages = fitting.map { message ->
                val said = message.text
                val text = if (turn.isLiveVoiceActive) said else "[${ago(now - message.timestamp)}] $said"
                if (message.role == "model") {
                    LiteRtMessage.model(LiteRtContents.of(text))
                } else {
                    val trimmed = if (message.id in keptImageIds) message else message.copy(imagePath = null)
                    userMessage(trimmed, text)
                }
            },
            // null = the model's own channel delimiters from its metadata (Gemma 4 uses
            // "<|channel>thought ... <channel|>"); a custom list here replaces them, which is how the
            // thought text used to leak into the reply. Empty disables channels altogether.
            channels = if (thinking) null else emptyList(),
            thinkingConfig = ThinkingConfig(enableThinking = thinking),
            samplerConfig = SamplerConfig(turn.topK, turn.topP.toDouble(), turn.temperature.toDouble(), seed),
            // DAEX runs the tools: it can recover from a bad call, and end the turn at an action.
            automaticToolCalling = false,
            tools = schemas.map { tool(Declared(it)) }
        )
        closeConversation()
        val created = checkNotNull(engine) { "Model not loaded." }.createConversation(config)
        conversation = created
        conversationSignature = signature(turn, tools, thinking)
        conversationMadeAt = now
        return created
    }

    /** A tool LiteRT only tells the model about. */
    private class Declared(private val schema: String) : OpenApiTool {
        override fun getToolDescriptionJsonString() = schema
        override fun execute(paramsJsonString: String) = error("DAEX runs its tools itself")
    }

    @Suppress("ReturnCount", "CyclomaticComplexMethod")
    private fun userMessage(message: Message, text: String): LiteRtMessage {
        val parts = mutableListOf<Content>()
        message.audioPath?.let { path ->
            val file = java.io.File(path)
            if (file.exists() && file.length() > WAV_HEADER_BYTES) {
                parts += Content.AudioFile(path)
            } else if (text.isBlank() && message.imagePath.isNullOrBlank()) {
                return LiteRtMessage.user("[Voice Audio Unavailable]")
            }
        }
        message.imagePath?.let { path ->
            val file = java.io.File(path)
            if (file.exists() && file.length() > 0L) {
                Log.d(TAG, "Attaching image to user message: $path (${file.length()} bytes)")
                parts += Content.ImageFile(path)
            }
        }
        if (parts.isEmpty()) return LiteRtMessage.user(text)
        val caption = when {
            message.audioPath != null && message.content.isBlank() && message.imagePath == null -> ""
            text.isNotBlank() -> text
            message.imagePath != null -> "Describe this image."
            else -> ""
        }
        if (caption.isNotBlank()) parts += Content.Text(caption)
        return LiteRtMessage.user(LiteRtContents.of(parts))
    }

    private fun closeConversation() {
        try {
            conversation?.close()
        } catch (e: Exception) {
            Log.w(TAG, "Error closing conversation", e)
        }
        conversation = null
        conversationSignature = null
    }

    private fun isCancellation(e: Throwable) =
        e is java.util.concurrent.CancellationException || e.message?.contains("cancel", ignoreCase = true) == true

    private fun isTooLong(e: Throwable) = e.message?.contains("too long", ignoreCase = true) == true

    private fun isUnreadableCall(e: Throwable) = e.message?.contains("parse tool calls", ignoreCase = true) == true

    override fun isLoaded(): Boolean = isLoaded
    
    override fun cancelGeneration() {
        try {
            conversation?.cancelProcess()
        } catch (e: Exception) {
            Log.e("DaexService", "Failed to cancel process", e)
        }
    }

    override suspend fun generateSilent(prompt: String, maxTokens: Int): String = withContext(Dispatchers.IO) {
        val activeEngine = engine ?: throw Exception("Model not loaded.")

        // Release the active conversation first to avoid "A session already exists" error
        closeConversation()

        val convConfig = ConversationConfig(
            systemInstruction = LiteRtContents.of(""),
            initialMessages = emptyList(),
            thinkingConfig = ThinkingConfig(enableThinking = false)
        )
        val tempConv = activeEngine.createConversation(convConfig)
        val responseText = StringBuilder()
        // Background prompts (memory, titles, suggestions) only want the answer, never a thought.
        val splitter = ThoughtChannelSplitter()
        fun keepReply(parts: List<ThoughtChannelSplitter.Part>) {
            parts.filterNot { it.isThought }.forEach { responseText.append(it.text) }
        }

        try {
            tempConv.sendMessageAsync(prompt).collect { reply ->
                keepReply(splitter.feed(reply.contents.toString()))
            }
            keepReply(splitter.finish())
        } finally {
            try {
                tempConv.close()
            } catch (e: Exception) {}
        }
        responseText.toString()
    }

    private fun getBestDispatchLibraryName(): String {
        val socModel = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            android.os.Build.SOC_MODEL.lowercase()
        } else {
            ""
        }
        val hardware = android.os.Build.HARDWARE.lowercase()
        val board = android.os.Build.BOARD.lowercase()

        Log.d(TAG, "Detecting SoC - SOC_MODEL: $socModel, HARDWARE: $hardware, BOARD: $board")

        return when {
            socModel.contains("tensor") || socModel.contains("google") ||
            hardware.contains("gs") || hardware.contains("g5") || hardware.contains("tensor") ||
            board.contains("gs") || board.contains("rango") || board.contains("comet") || board.contains("caiman") || board.contains("tokay") || board.contains("komodo") -> {
                "libLiteRtDispatch_GoogleTensor.so"
            }
            socModel.contains("mediatek") || socModel.contains("dimensity") || socModel.startsWith("mt") ||
            hardware.contains("mt") || hardware.contains("mediatek") ||
            board.contains("mt") -> {
                "libLiteRtDispatch_MediaTek.so"
            }
            else -> {
                "libLiteRtDispatch_Qualcomm.so"
            }
        }
    }

    private fun prepareDispatchLibrary(): String {
        val libName = getBestDispatchLibraryName()
        Log.i(TAG, "Selected dispatch library for this device: $libName")
        
        val dispatchDir = java.io.File(context.filesDir, "dispatch")
        if (!dispatchDir.exists()) {
            dispatchDir.mkdirs()
        }
        
        // Clean up all files in the dispatch directory to ensure only one library is present
        dispatchDir.listFiles()?.forEach { file ->
            try {
                file.delete()
            } catch (e: Exception) {
                Log.w(TAG, "Failed to delete old dispatch file: ${file.name}", e)
            }
        }
        
        val sourcePath = "${context.applicationInfo.nativeLibraryDir}/$libName"
        val targetFile = java.io.File(dispatchDir, libName)
        
        try {
            Log.i(TAG, "Creating symlink from ${targetFile.absolutePath} pointing to $sourcePath")
            android.system.Os.symlink(sourcePath, targetFile.absolutePath)
            Log.i(TAG, "Successfully created symlink for NPU dispatch library.")
        } catch (symEx: Exception) {
            Log.w(TAG, "Failed to create symlink, falling back to copying file", symEx)
            try {
                java.io.File(sourcePath).inputStream().use { input ->
                    java.io.FileOutputStream(targetFile).use { output ->
                        input.copyTo(output)
                    }
                }
                Log.i(TAG, "Successfully copied NPU dispatch library as fallback.")
            } catch (copyEx: Exception) {
                Log.e(TAG, "Failed to copy NPU dispatch library", copyEx)
                // Return nativeLibraryDir directly as a last resort
                return context.applicationInfo.nativeLibraryDir
            }
        }
        
        // LiteRT points ADSP_LIBRARY_PATH and its QNN lookups at this directory, so Qualcomm's
        // runtime (libQnn*.so, including the Hexagon-side Skel) has to be reachable from here too.
        val qnnLibs = if (libName.contains("Qualcomm")) {
            java.io.File(context.applicationInfo.nativeLibraryDir)
                .listFiles { f -> f.name.startsWith("libQnn") && f.name.endsWith(".so") }
                .orEmpty()
        } else {
            emptyArray()
        }
        qnnLibs.forEach { lib ->
            try {
                android.system.Os.symlink(lib.absolutePath, java.io.File(dispatchDir, lib.name).absolutePath)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to link ${lib.name} into the dispatch dir", e)
            }
        }

        return dispatchDir.absolutePath
    }
}
