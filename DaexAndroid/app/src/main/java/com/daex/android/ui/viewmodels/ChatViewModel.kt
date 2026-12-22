package com.daex.android.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.daex.android.data.Conversation
import com.daex.android.data.DaexMemory
import com.daex.android.data.DaexPreferences
import com.daex.android.data.DaexRag
import com.daex.android.data.DownloadPhase
import com.daex.android.data.GenerativeDownloadStatus
import com.daex.android.data.ModelDownloadState
import com.daex.android.data.ModelManager
import com.daex.android.domain.ModelBank
import com.daex.android.framework.ContextWindow
import com.daex.android.framework.DaexCoreMemory
import com.daex.android.framework.DaexService
import com.daex.android.framework.GenerationResult
import com.daex.android.framework.Message
import com.daex.android.framework.ModelDownloadService
import com.daex.android.framework.cards.ActionCard
import com.daex.android.framework.cards.CardPerformer
import com.daex.android.framework.cards.Route
import com.daex.android.framework.documentsBlock
import com.daex.android.framework.earlierBlock
import com.daex.android.framework.memoryBlock
import com.daex.android.ui.components.SYSTEM_LOG_PREFIX
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

// ~30fps: fast enough that throttled streaming text looks continuous, far less often than per-token.
private const val STREAM_UI_THROTTLE_MS = 33L

// What a turn's fixed parts take (docs/mobile_harness.md): instructions with all the tools, and alone.
private const val TOOLS_TOKENS = 1_200
private const val PROMPT_TOKENS = 200

/** Always left for the conversation, whatever else a turn carries; the engine trims the rest. */
private const val MIN_HISTORY_TOKENS = 500

/** For an engine that doesn't say: what fits in a 4,096-token window beside the reply. */
private const val DEFAULT_BUDGET = 2_816

/**
 * Owns messages, conversations, generation, RAG/document context, and manual memory notes.
 * Depends on [SettingsViewModel] for inference parameters + model lifecycle and on [TtsViewModel]
 * for spoken assistant replies. EmbeddingGemma 2 initializes lazily on first search/upload and
 * message embeddings run asynchronously after generation starts so quick-launch stays instant.
 */
@Suppress("LongParameterList")
class ChatViewModel(
    private val daexService: DaexService,
    private val modelManager: ModelManager? = null,
    private val daexMemory: DaexMemory? = null,
    private val daexCoreMemory: DaexCoreMemory? = null,
    private val preferences: DaexPreferences? = null,
    private val daexRag: DaexRag? = null,
    private val context: android.content.Context? = null,
    private val settingsViewModel: SettingsViewModel,
    private val ttsViewModel: TtsViewModel,
    private val cardActions: CardPerformer? = null
) : ViewModel() {

    private val _messages = MutableStateFlow<List<Message>>(emptyList())
    val messages: StateFlow<List<Message>> = _messages.asStateFlow()

    private val _isGenerating = MutableStateFlow(false)
    val isGenerating: StateFlow<Boolean> = _isGenerating.asStateFlow()

    private val _isVectorizing = MutableStateFlow(false)
    val isVectorizing: StateFlow<Boolean> = _isVectorizing.asStateFlow()

    private val _indexingProgress = MutableStateFlow<Pair<Int, Int>?>(null)
    val indexingProgress: StateFlow<Pair<Int, Int>?> = _indexingProgress.asStateFlow()

    private val _pendingImagePath = MutableStateFlow<String?>(null)
    val pendingImagePath: StateFlow<String?> = _pendingImagePath.asStateFlow()

    private val _uploadedFiles = MutableStateFlow<List<String>>(emptyList())
    val uploadedFiles: StateFlow<List<String>> = _uploadedFiles.asStateFlow()

    private val _embeddingDownloadProgress = MutableStateFlow<Int?>(null)
    val embeddingDownloadProgress: StateFlow<Int?> = _embeddingDownloadProgress.asStateFlow()

    private val _pinnedMessages = MutableStateFlow<List<Message>>(emptyList())
    val pinnedMessages: StateFlow<List<Message>> = _pinnedMessages.asStateFlow()

    private val _attachedFiles = MutableStateFlow<List<String>>(emptyList())
    val attachedFiles: StateFlow<List<String>> = _attachedFiles.asStateFlow()

    private val _tokenSpeed = MutableStateFlow(0.0)
    val tokenSpeed: StateFlow<Double> = _tokenSpeed.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _currentConversationId = MutableStateFlow<String?>(null)
    val currentConversationId: StateFlow<String?> = _currentConversationId.asStateFlow()

    private val _coreMemoryText = MutableStateFlow("")
    val coreMemoryText: StateFlow<String> = _coreMemoryText.asStateFlow()

    private val _conversations = MutableStateFlow<List<Conversation>>(emptyList())
    val conversations: StateFlow<List<Conversation>> = _conversations.asStateFlow()

    // Sidebar cross-conversation search - null means "no search active, show the full list";
    // an empty list means "searched, nothing matched". Purely user-initiated (see searchConversations).
    private val _conversationSearchResults = MutableStateFlow<List<Conversation>?>(null)
    val conversationSearchResults: StateFlow<List<Conversation>?> = _conversationSearchResults.asStateFlow()

    private var searchJob: Job? = null
    private var pendingSubmitJob: Job? = null
    private var generationJob: Job? = null

    @Volatile private var embedderMigrationChecked = false

    /**
     * Extracts <think>/<|think|>/<|channel> blocks from streamed text, returning
     * (visibleText, thoughtText). Re-scans from the start of [rawText] every call by design -
     * this is what lets a tag split across two token deliveries (e.g. "<th" then "ink>") still
     * be recognized correctly. Kept as a single full-rescan (not an incremental parser) since
     * StreamingUpdater below throttles how often it's called instead of rewriting the algorithm.
     */
    private fun parseThinkTags(rawText: String): Pair<String, String?> {
        val thinkTags = listOf(
            Pair("<|think|>", "</think|>"),
            Pair("<think>", "</think>"),
            Pair("<|channel>", "<channel|>")
        )

        val extractedThoughts = mutableListOf<String>()
        val modifiedText = StringBuilder()

        var i = 0
        while (i < rawText.length) {
            var foundTag = false
            for (tagPair in thinkTags) {
                if (rawText.startsWith(tagPair.first, i)) {
                    val startIdx = i + tagPair.first.length
                    val endIdx = rawText.indexOf(tagPair.second, startIdx)
                    if (endIdx != -1) {
                        val content = rawText.substring(startIdx, endIdx).trim()
                        if (content.isNotEmpty()) {
                            extractedThoughts.add(content)
                        }
                        i = endIdx + tagPair.second.length
                        foundTag = true
                        break
                    } else {
                        val content = rawText.substring(startIdx).trim()
                        if (content.isNotEmpty()) {
                            extractedThoughts.add(content)
                        }
                        i = rawText.length
                        foundTag = true
                        break
                    }
                }
            }
            if (!foundTag) {
                modifiedText.append(rawText[i])
                i++
            }
        }

        val thought = if (extractedThoughts.isNotEmpty()) extractedThoughts.joinToString("\n\n") else null
        return Pair(modifiedText.toString(), thought)
    }

    /**
     * Accumulates streamed tokens and re-publishes the parsed message content to [_messages] at
     * most every [STREAM_UI_THROTTLE_MS] - the tag-rescan + full message-list copy this triggers
     * is O(n) / O(m) respectively, so doing it on every token is O(n^2) / O(tokens * messages)
     * over a full generation. One instance per generation call; [finalFlush] guarantees the
     * saved message reflects the complete text regardless of when the last throttled tick fell.
     */
    private inner class StreamingUpdater(private val modelMsgId: String) {
        private val rawText = StringBuilder()
        private var lastUpdateMs = 0L
        var lastActual: String = ""
            private set

        /** Returns true if this call actually re-parsed and published (i.e. wasn't throttled). */
        fun onToken(token: String): Boolean {
            rawText.append(token)
            val now = System.currentTimeMillis()
            if (now - lastUpdateMs < STREAM_UI_THROTTLE_MS) return false
            lastUpdateMs = now
            publish()
            return true
        }

        fun finalFlush() {
            publish()
        }

        private fun publish() {
            val (actual, thought) = parseThinkTags(rawText.toString())
            lastActual = actual.trimStart()
            val updated = _messages.value.toMutableList()
            val idx = updated.indexOfFirst { it.id == modelMsgId }
            if (idx != -1) {
                updated[idx] = updated[idx].copy(content = lastActual, thoughtContent = thought)
                _messages.value = updated
            }
        }
    }

    init {
        // Lets SettingsViewModel keep blocking model/backend changes while a generation or
        // file vectorization is in flight, without it needing a reference back to this class.
        settingsViewModel.isChatBusy = { _isGenerating.value || _isVectorizing.value }
        refreshConversations()
    }

    /** Lazily runs EmbeddingGemma 2 init + one-time backfill/migration off the cold-start path. */
    private suspend fun ensureEmbedderReadyAndMigrated(): Boolean {
        val manager = modelManager
        val rag = daexRag
        val ctx = context
        val embedModel = ModelBank.embeddingModel
        val readyInputs = manager != null && rag != null && ctx != null
        val downloaded = readyInputs && withContext(Dispatchers.IO) { manager!!.isModelDownloaded(embedModel) }
        return downloaded && (embedderMigrationChecked || runEmbedderMigration(rag!!, ctx!!, embedModel.id))
    }

    private suspend fun runEmbedderMigration(rag: DaexRag, ctx: android.content.Context, embedModelId: String): Boolean {
        embedderMigrationChecked = true
        return try {
            rag.initRag()
            if (daexMemory != null && preferences?.messageBackfillDoneFlow?.first() == false) {
                daexMemory.backfillMissingEmbeddings()
                preferences.setMessageBackfillDone()
            }
            val currentEmbedId = preferences?.embeddingModelIdFlow?.first()
            if (currentEmbedId != embedModelId) {
                rag.reembedAll()
                daexMemory?.reembedAll()
                preferences?.setEmbeddingModelId(embedModelId)
                withContext(Dispatchers.IO) {
                    java.io.File(ctx.filesDir, "models/bert-embedder-litert.tflite").delete()
                }
            }
            true
        } catch (e: Exception) {
            embedderMigrationChecked = false
            android.util.Log.e("ChatViewModel", "Lazy embedder init/migration failed", e)
            false
        }
    }

    private fun embedInBackground(conversationId: String, message: Message) {
        if (daexMemory == null || modelManager == null) return
        viewModelScope.launch(Dispatchers.IO) {
            if (ensureEmbedderReadyAndMigrated()) {
                daexMemory.embedMessageIfReady(conversationId, message)
            }
        }
    }

    /** Mirrors [SettingsViewModel.awaitGenerativeDownload] for the embedding-model download lane. */
    private suspend fun awaitEmbeddingDownload(requestId: String, onProgress: (Int) -> Unit): GenerativeDownloadStatus = coroutineScope {
        val mirrorJob = launch {
            ModelDownloadState.embedding.collect { status ->
                if (status?.requestId == requestId && status.phase == DownloadPhase.DOWNLOADING) {
                    onProgress(status.percent)
                }
            }
        }
        val terminal = ModelDownloadState.embedding
            .first { it?.requestId == requestId && it.phase != DownloadPhase.DOWNLOADING }!!
        mirrorJob.cancel()
        terminal
    }

    fun refreshConversations() {
        viewModelScope.launch {
            _conversations.value = daexMemory?.getAllConversationsList() ?: emptyList()
        }
    }

    /**
     * Debounced Sidebar search across every conversation's messages (hybrid vector+BM25 -
     * see DaexMemory.searchMessages). Blank query clears back to the normal full list.
     */
    fun searchConversations(query: String) {
        searchJob?.cancel()
        if (query.isBlank()) {
            _conversationSearchResults.value = null
            return
        }
        searchJob = viewModelScope.launch {
            delay(250)
            ensureEmbedderReadyAndMigrated()
            val hits = daexMemory?.searchMessages(query) ?: emptyList()
            val byId = _conversations.value.associateBy { it.id }
            _conversationSearchResults.value = hits
                .mapNotNull { byId[it.conversationId] }
                .distinct()
        }
    }

    fun selectConversation(id: String) {
        _currentConversationId.value = id
        // Optionally load the model associated with the conversation
        viewModelScope.launch {
            val conv = _conversations.value.find { it.id == id }
            if (conv != null) {
                _attachedFiles.value = conv.attachedFileNames
                val model = ModelBank.generativeModels.find { it.id == conv.modelId }
                if (model != null && settingsViewModel.currentModel.value?.id != model.id) {
                    settingsViewModel.loadModel(model)
                }
            } else {
                _attachedFiles.value = emptyList()
            }
            val now = System.currentTimeMillis()
            _messages.value = daexMemory?.getMessagesForConversationList(id).orEmpty().map { message ->
                message.copy(
                    cards = message.cards.map { ActionCard.current(it, message.timestamp, now, wasReloaded = true) }
                )
            }
        }
    }

    /**
     * The user's answer to a card under `message`, with what they picked and wrote on it. A card
     * works once: it is marked as working before anything starts, so a second tap does nothing.
     */
    @Suppress("ReturnCount")
    fun answerCard(message: Message, answered: ActionCard, accept: Boolean): Job? {
        val convId = _currentConversationId.value ?: return null
        val shown = _messages.value.find { it.id == message.id } ?: return null
        val saved = shown.cards.find { it.id == answered.id && it.canAct } ?: return null
        val performer = cardActions ?: return null
        val current = ActionCard.current(saved, shown.timestamp, System.currentTimeMillis(), wasReloaded = false)
        val next = when {
            !current.canAct -> current
            !accept -> saved.copy(state = ActionCard.State.DISMISSED)
            !answered.isComplete -> return null
            else -> answered.copy(state = ActionCard.State.WORKING, outcome = "")
        }
        showCard(shown.id, next)
        settingsViewModel.triggerHapticFeedback(type = HapticType.START_RESPONSE)
        return viewModelScope.launch {
            saveCard(convId, shown, next)
            if (next.state != ActionCard.State.WORKING) return@launch
            val result = performer.perform(next)
            showCard(shown.id, result)
            saveCard(convId, shown, result)
        }
    }

    /**
     * What a tool is doing. It shows in the reply while it runs, and only there; once it is done
     * (`status` is null) it becomes a work line, if the conversation `keeps` those.
     */
    private fun showStatus(convId: String, replyId: String, status: String?, keeps: Boolean = true) {
        var step: Message? = null
        _messages.update { messages ->
            fun line(of: String) = "$SYSTEM_LOG_PREFIX ${of.removeSuffix("...")}"
            val idx = messages.indexOfFirst { it.id == replyId }
            val finished = messages.getOrNull(idx)?.toolStatus
            step = finished?.takeIf { status == null && keeps }
                ?.let { Message(id = "log_" + UUID.randomUUID(), role = "system", content = line(it)) }
            // The same step twice in a row, with other details, is the line that is already there.
            val prevLog = if (idx > 0) messages[idx - 1].content else messages.lastOrNull()?.content
            val live = status?.takeIf { prevLog != line(it) }
            val mapped = messages.map { if (it.id == replyId) it.copy(toolStatus = live) else it }
            val completed = step
            if (completed != null && idx in 0..mapped.size) {
                mapped.toMutableList().apply { add(idx, completed) }
            } else {
                mapped + listOfNotNull(completed)
            }
        }
        step?.let { viewModelScope.launch { daexMemory?.saveMessage(convId, it) } }
    }

    /** Another choice on an information card, such as walking instead of driving. */
    fun chooseOnCard(message: Message, chosen: ActionCard) {
        val convId = _currentConversationId.value ?: return
        val performer = cardActions ?: return
        showCard(message.id, chosen)
        viewModelScope.launch {
            val result = performer.choose(chosen)
            // A slow answer mustn't undo a later tap.
            val current = _messages.value.find { it.id == message.id }?.cards?.find { it.id == chosen.id }
            val merged = result.copy(
                choice = current?.choice ?: result.choice,
                route = merge(current?.route, result.route)
            )
            showCard(message.id, merged)
            saveCard(convId, message, merged)
        }
    }

    private fun merge(shown: Route?, loaded: Route?): Route? =
        if (shown == null || loaded == null) loaded else shown.mergedWith(loaded)

    /** Opens what an information card shows in its own app; the card stays as it is. */
    fun openShown(card: ActionCard): Job? {
        val performer = cardActions ?: return null
        return viewModelScope.launch {
            val result = performer.perform(card)
            if (result.state == ActionCard.State.FAILED) _errorMessage.value = result.outcome
        }
    }

    private fun Message.with(card: ActionCard) = copy(cards = cards.map { if (it.id == card.id) card else it })

    private fun showCard(messageId: String, card: ActionCard) {
        _messages.value = _messages.value.map { if (it.id == messageId) it.with(card) else it }
    }

    /** `shown` stands in when the user has opened another conversation in the meantime. */
    private suspend fun saveCard(convId: String, shown: Message, card: ActionCard) {
        daexMemory?.saveMessage(convId, (_messages.value.find { it.id == shown.id } ?: shown).with(card))
    }

    /** A typed "yes" or "no" answers the one card that waits, without asking the model. */
    @Suppress("ReturnCount")
    private fun answerTyped(typed: String): Boolean {
        val accept = ActionCard.answerIn(typed) ?: return false
        val convId = _currentConversationId.value ?: return false
        val message = _messages.value.lastOrNull { it.role == "model" } ?: return false
        val card = message.cards.singleOrNull { it.state == ActionCard.State.WAITING } ?: return false
        if (accept && !card.isComplete) return false
        val job = answerCard(message, card, accept) ?: return false
        val now = System.currentTimeMillis()
        val said = Message(id = now.toString(), role = "user", content = typed, timestamp = now)
        _messages.value = _messages.value + said
        viewModelScope.launch {
            daexMemory?.saveMessage(convId, said)
            job.join()
            val ended = _messages.value.find { it.id == message.id }?.cards?.find { it.id == card.id } ?: return@launch
            val reply = Message(
                id = (now + 1).toString(),
                role = "model",
                content = ended.outcome.ifEmpty { "Okay, I won't." },
                timestamp = now + 1
            )
            _messages.value = _messages.value + reply
            daexMemory?.saveMessage(convId, reply)
        }
        return true
    }

    /** Saves a finished reply with its cards. A new card replaces an unanswered one of its kind. */
    private suspend fun finishReply(convId: String, modelMsgId: String, result: GenerationResult) {
        val reply = _messages.value.find { it.id == modelMsgId }
            ?.copy(tokensPerSecond = result.tokensPerSecond, cards = result.cards) ?: return
        val kinds = result.cards.map { it.kind }.toSet()
        val replaced = _messages.value.filter { message ->
            message.id != modelMsgId && message.cards.any { it.canAct && it.kind in kinds }
        }.map { message ->
            message.copy(
                cards = message.cards.map {
                    if (it.canAct && it.kind in kinds) it.copy(state = ActionCard.State.EXPIRED) else it
                }
            )
        }
        val changed = (replaced + reply).associateBy { it.id }
        _messages.value = _messages.value.map { changed[it.id] ?: it }
        replaced.forEach { daexMemory?.saveMessage(convId, it) }
        daexMemory?.saveMessageAndIndexFts(convId, reply)
        embedInBackground(convId, reply)
    }

    fun attachImageFromUri(uri: android.net.Uri) {
        val ctx = context ?: return
        viewModelScope.launch {
            val saved = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.daex.android.framework.VisionImageHelper.saveUriToCache(ctx, uri)
            }
            if (saved != null) {
                _pendingImagePath.value = saved
            } else {
                _errorMessage.value = "Could not load that image."
            }
        }
    }

    fun clearPendingImage() {
        _pendingImagePath.value = null
    }

    private fun popLastTurn(): Pair<String, String?>? {
        val msgs = _messages.value
        val lastUserIdx = msgs.indexOfLast { it.role == "user" }
        if (_isGenerating.value || lastUserIdx == -1) return null
        val removed = msgs.subList(lastUserIdx, msgs.size)
        val userMsg = removed.first()
        _messages.value = msgs.subList(0, lastUserIdx)
        val removedIds = removed.map { it.id }
        viewModelScope.launch {
            daexMemory?.deleteMessages(removedIds)
        }
        return userMsg.content to userMsg.imagePath
    }

    /** Removes the last user/model turn so the user can edit and resend the prompt. */
    @Suppress("ReturnCount")
    fun popLastTurnForEdit(): String? {
        val (userText, imagePath) = popLastTurn() ?: return null
        if (imagePath != null) _pendingImagePath.value = imagePath
        return userText
    }

    /** Re-runs the last user turn against the model, replacing its previous reply. */
    fun retryLastResponse() {
        if (_isGenerating.value) return
        val (userText, imagePath) = popLastTurn() ?: return
        submitPrompt(userText, imagePath = imagePath)
    }

    @Suppress("ReturnCount", "LongMethod", "CyclomaticComplexMethod")
    fun submitPrompt(
        prompt: String,
        speakReply: Boolean = false,
        screenContext: String? = null,
        imagePath: String? = null
    ) {
        val resolvedImagePath = imagePath ?: _pendingImagePath.value
        if (prompt.isBlank() && resolvedImagePath == null) return
        if (_isGenerating.value) return
        if (settingsViewModel.modelStatus.value != ModelStatus.READY || !daexService.isLoaded()) {
            _errorMessage.value = "Model is not loaded yet."
            return
        }
        val effectivePrompt = prompt.ifBlank { "What's in this image?" }
        if (resolvedImagePath == null && answerTyped(effectivePrompt)) return
        if (imagePath == null) _pendingImagePath.value = null

        pendingSubmitJob = viewModelScope.launch {
            try {
                var convId = _currentConversationId.value
            if (convId == null) {
                val modelId = settingsViewModel.currentModel.value?.id ?: ModelBank.generativeModels.first().id
                convId = daexMemory?.createConversation(modelId, prompt.take(20) + "...")
                _currentConversationId.value = convId
                if (convId != null && _attachedFiles.value.isNotEmpty()) {
                    daexMemory?.updateAttachedFiles(convId, _attachedFiles.value)
                }
                refreshConversations()
            }

            if (convId == null) return@launch

            val userMsgId: String
            val modelMsgId: String
            val userMsg: Message
            val modelMsg: Message

            val currentMsgs = _messages.value
            val lastUserIdx = currentMsgs.indexOfLast { it.role == "user" }
            val lastModelIdx = currentMsgs.indexOfLast { it.role == "model" }
            val lastMsgIsStopped = lastModelIdx != -1 &&
                    currentMsgs[lastModelIdx].content.contains("[Generation stopped by user]")

            if (lastMsgIsStopped && lastUserIdx != -1 && lastModelIdx > lastUserIdx) {
                // Edit last turn in-place in DB and memory
                val oldUserMsg = currentMsgs[lastUserIdx]
                val oldModelMsg = currentMsgs[lastModelIdx]

                userMsgId = oldUserMsg.id
                modelMsgId = oldModelMsg.id

                userMsg = oldUserMsg.copy(
                    content = effectivePrompt,
                    imagePath = resolvedImagePath,
                    timestamp = System.currentTimeMillis()
                )
                modelMsg = oldModelMsg.copy(content = "", thoughtContent = null, tokensPerSecond = 0.0, timestamp = System.currentTimeMillis() + 1)

                val updated = currentMsgs.toMutableList()
                updated[lastUserIdx] = userMsg
                updated[lastModelIdx] = modelMsg
                _messages.value = updated

                daexMemory?.saveMessageAndIndexFts(convId, userMsg)
                daexMemory?.saveMessage(convId, modelMsg)
            } else {
                // Create new message turn
                userMsgId = System.currentTimeMillis().toString()
                modelMsgId = (System.currentTimeMillis() + 1).toString()

                userMsg = Message(
                    id = userMsgId,
                    role = "user",
                    content = effectivePrompt,
                    imagePath = resolvedImagePath
                )
                modelMsg = Message(id = modelMsgId, role = "model", content = "")

                _messages.value = _messages.value + listOf(userMsg, modelMsg)

                daexMemory?.saveMessageAndIndexFts(convId, userMsg)
                daexMemory?.saveMessage(convId, modelMsg)
            }

            embedInBackground(convId, userMsg)

            _isGenerating.value = true
            _tokenSpeed.value = 0.0
            settingsViewModel.triggerHapticFeedback(type = HapticType.START_RESPONSE)

            generationJob = viewModelScope.launch {
                try {
                    val prepared = prepareTurn(convId, modelMsgId, effectivePrompt)
                    val combinedContext = listOfNotNull(
                        screenContext?.ifBlank { null },
                        prepared.systemContext.ifBlank { null }
                    ).joinToString("\n\n")
                    val streamingUpdater = StreamingUpdater(modelMsgId)
                    val result = daexService.generateResponse(
                        messages = prepared.messages,
                        systemContext = combinedContext,
                        isReasoningEnabled = settingsViewModel.isReasoningEnabled.value,
                        temperature = settingsViewModel.inferenceTemperature.value,
                        topK = settingsViewModel.inferenceTopK.value,
                        topP = settingsViewModel.inferenceTopP.value,
                        customSystemPrompt = settingsViewModel.customSystemPrompt.value,
                        isToolCallingEnabled = settingsViewModel.isToolCallingEnabled.value,
                        disabledToolIds = settingsViewModel.disabledToolIds.value,
                        onStatusUpdate = { status -> showStatus(convId, modelMsgId, status) },
                        maxTokens = settingsViewModel.maxTokens.value
                    ) { token ->
                        if (!isActive) return@generateResponse
                        streamingUpdater.onToken(token)
                    }
                    streamingUpdater.finalFlush()
                    _tokenSpeed.value = result.tokensPerSecond
                    settingsViewModel.triggerHapticFeedback(type = HapticType.SUCCESS_COMPLETION)

                    finishReply(convId, modelMsgId, result)

                    val canSpeak = ttsViewModel.isTtsEnabled.value && ttsViewModel.isTtsDownloaded.value
                    if (isActive && speakReply && canSpeak) {
                        val spoken = streamingUpdater.lastActual.ifBlank {
                            result.cards.filter { it.canAct }.joinToString(" ") { it.question }
                        }
                        if (spoken.isNotBlank()) {
                            ttsViewModel.speakLive(spoken)
                        }
                    }
                } catch (e: Exception) {
                    val isCancellation = e is kotlinx.coroutines.CancellationException ||
                                         e is java.util.concurrent.CancellationException ||
                                         e.message?.contains("cancel", ignoreCase = true) == true

                    val updated = _messages.value.toMutableList()
                    val idx = updated.indexOfFirst { it.id == modelMsgId }
                    if (idx != -1) {
                        val messageToAppend = if (isCancellation) {
                            "\n\n[Generation stopped by user]"
                        } else {
                            "\n[Error: ${e.message ?: "Generation failed"}]"
                        }
                        val errorContent = updated[idx].content + messageToAppend
                        updated[idx] = updated[idx].copy(content = errorContent)
                        _messages.value = updated
                        daexMemory?.saveMessage(convId, updated[idx])
                    }
                } finally {
                    _isGenerating.value = false
                }
            }
            } finally {
                pendingSubmitJob = null
            }
        }
    }

    fun cancelGeneration() {
        val pending = pendingSubmitJob
        pendingSubmitJob = null
        pending?.cancel()
        val job = generationJob
        job?.cancel()
        daexService.cancelGeneration()
        ttsViewModel.stopPlayback()
        // Do NOT set _isGenerating.value = false here when a job exists: cancel()
        // only requests cancellation, it doesn't wait for the coroutine to unwind.
        // submitPrompt gates new generations on _isGenerating, so
        // clearing it early lets a new generation start into the same underlying
        // conversation before the cancelled job's own finally block (which also
        // resubmits any queued audio chunk) has actually finished. Only that job's
        // finally clears the flag now — it always runs exactly once, cancelled or not.
        if (job == null) {
            _isGenerating.value = false
        }
    }

    fun clearMessages() {
        _currentConversationId.value = null
        _messages.value = emptyList()
        _tokenSpeed.value = 0.0
        _attachedFiles.value = emptyList()
    }

    fun clearError() {
        _errorMessage.value = null
    }

    fun deleteAllConversations() {
        viewModelScope.launch {
            daexMemory?.deleteAllConversations()
            clearMessages()
            refreshConversations()
        }
    }

    fun deleteConversation(id: String) {
        viewModelScope.launch {
            daexMemory?.deleteConversation(id)
            if (_currentConversationId.value == id) {
                clearMessages()
            }
            refreshConversations()
        }
    }

    fun loadCoreMemory() {
        viewModelScope.launch {
            val content = daexCoreMemory?.getMemoryContent() ?: ""
            _coreMemoryText.value = content
        }
    }

    fun saveCoreMemory(content: String) {
        viewModelScope.launch {
            daexCoreMemory?.overwriteMemory(content)
            _coreMemoryText.value = content
        }
    }

    private suspend fun ensureEmbeddingModelForUpload() {
        val ctx = context
        val manager = modelManager
        if (ctx == null || manager == null || daexRag == null) return
        val hasEmbed = withContext(Dispatchers.IO) { manager.isModelDownloaded(ModelBank.embeddingModel) }
        if (!hasEmbed && ModelDownloadState.embedding.value?.phase != DownloadPhase.DOWNLOADING) {
            val requestId = ModelDownloadService.startEmbeddingDownload(ctx)
            val status = awaitEmbeddingDownload(requestId) { percent ->
                _embeddingDownloadProgress.value = percent
            }
            _embeddingDownloadProgress.value = null
            if (status.phase == DownloadPhase.COMPLETED) {
                settingsViewModel.refreshDownloadedModels()
            }
        }
        ensureEmbedderReadyAndMigrated()
    }

    fun uploadFile(uri: android.net.Uri, fileName: String) {
        viewModelScope.launch {
            _isVectorizing.value = true
            try {
                val textContent = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val ctx = context ?: return@withContext ""
                    val mimeType = ctx.contentResolver.getType(uri) ?: ""
                    if (mimeType == "application/pdf") {
                        val inputStream = ctx.contentResolver.openInputStream(uri)
                        inputStream?.use { stream ->
                            val reader = com.itextpdf.kernel.pdf.PdfReader(stream)
                            val pdfDoc = com.itextpdf.kernel.pdf.PdfDocument(reader)
                            try {
                                val sb = java.lang.StringBuilder()
                                for (i in 1..pdfDoc.numberOfPages) {
                                    val page = pdfDoc.getPage(i)
                                    val text = com.itextpdf.kernel.pdf.canvas.parser.PdfTextExtractor.getTextFromPage(page)
                                    sb.appendLine(text)
                                }
                                sb.toString()
                            } finally {
                                pdfDoc.close()
                            }
                        } ?: ""
                    } else {
                        ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                    }
                }

                ensureEmbeddingModelForUpload()
                if (textContent.isNotBlank()) {
                    daexRag?.ingestFile(fileName, textContent) { current, total ->
                        _indexingProgress.value = current to total
                    }
                    refreshUploadedFiles()

                    // Auto-attach to the current session
                    val currentAttached = _attachedFiles.value.toMutableList()
                    if (!currentAttached.contains(fileName)) {
                        currentAttached.add(fileName)
                        _attachedFiles.value = currentAttached
                        val convId = _currentConversationId.value
                        if (convId != null) {
                            daexMemory?.updateAttachedFiles(convId, currentAttached)
                        }
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e("ChatViewModel", "File upload failed", e)
                _errorMessage.value = "Failed to process file: ${e.message}"
            } finally {
                _indexingProgress.value = null
                _isVectorizing.value = false
            }
        }
    }

    fun deleteUploadedFile(fileName: String) {
        viewModelScope.launch {
            try {
                daexRag?.deleteFileByName(fileName)
                refreshUploadedFiles()

                // Remove from active session attachments
                val currentAttached = _attachedFiles.value.toMutableList()
                if (currentAttached.remove(fileName)) {
                    _attachedFiles.value = currentAttached
                    val convId = _currentConversationId.value
                    if (convId != null) {
                        daexMemory?.updateAttachedFiles(convId, currentAttached)
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e("ChatViewModel", "File deletion failed", e)
                _errorMessage.value = "Delete may be incomplete for \"$fileName\" - please try again."
            }
        }
    }

    fun toggleAttachedFile(fileName: String) {
        viewModelScope.launch {
            val currentAttached = _attachedFiles.value.toMutableList()
            if (currentAttached.contains(fileName)) {
                currentAttached.remove(fileName)
            } else {
                currentAttached.add(fileName)
            }
            _attachedFiles.value = currentAttached
            val convId = _currentConversationId.value
            if (convId != null) {
                daexMemory?.updateAttachedFiles(convId, currentAttached)
            }
        }
    }

    fun refreshUploadedFiles() {
        viewModelScope.launch {
            _uploadedFiles.value = daexRag?.getUploadedFiles() ?: emptyList()
        }
    }

    fun refreshPinnedMessages() {
        viewModelScope.launch {
            _pinnedMessages.value = daexMemory?.getPinnedMessages() ?: emptyList()
        }
    }

    /** Pins or unpins a message into the saved-prompt library (see SavedPromptLibraryModal). */
    fun togglePin(message: Message) {
        val newPinned = !message.isPinned
        viewModelScope.launch {
            daexMemory?.setPinned(message.id, newPinned)
            val updated = _messages.value.toMutableList()
            val idx = updated.indexOfFirst { it.id == message.id }
            if (idx != -1) {
                updated[idx] = updated[idx].copy(isPinned = newPinned)
                _messages.value = updated
            }
            refreshPinnedMessages()
        }
    }

    /** What the engine is given for one turn. */
    private class TurnContext(val messages: List<Message>, val systemContext: String)

    /**
     * Gathers a turn: the conversation so far, shortened if it no longer fits the engine's window,
     * and the memory, documents and summary that go with it.
     */
    private suspend fun prepareTurn(convId: String, modelMsgId: String, question: String): TurnContext {
        val blocks = mutableListOf(memoryBlock(daexCoreMemory?.getMemoryContent().orEmpty()))
        val stored = daexMemory?.getRecentHistory(convId).orEmpty()
            .filter { it.id != modelMsgId && it.role != "system" && !it.isCompacted }
        blocks += documentsBlock(excerpts(question, _attachedFiles.value))
        val window = daexService.contextBudget?.takeIf { it > 0 } ?: DEFAULT_BUDGET
        val fixed = blocks.sumOf { ContextWindow.tokens(it) } +
            if (settingsViewModel.isToolCallingEnabled.value) TOOLS_TOKENS else PROMPT_TOKENS
        val (messages, summary) = fitHistory(convId, stored, (window - fixed).coerceAtLeast(MIN_HISTORY_TOKENS))
        blocks += earlierBlock(summary)
        return TurnContext(messages, blocks.filter { it.isNotEmpty() }.joinToString("\n\n"))
    }

    private suspend fun excerpts(question: String, files: List<String>): List<String> {
        val rag = daexRag?.takeIf { files.isNotEmpty() && it.hasDocuments() } ?: return emptyList()
        return try {
            ensureEmbedderReadyAndMigrated()
            rag.queryDocuments(query = question, activeFileNames = files)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.e("ChatViewModel", "Document search failed, continuing without it", e)
            emptyList()
        }
    }

    /**
     * The messages to send and the summary of those before them. When the conversation passes
     * `budget`, its older turns are marked compacted (they stay on screen and searchable) and a
     * summary is stored in their place, dated just before the first turn that was kept.
     */
    suspend fun fitHistory(convId: String, stored: List<Message>, budget: Int): Pair<List<Message>, String?> {
        val said = stored.filterNot(ContextWindow::isSummary)
        val summaries = stored.filter(ContextWindow::isSummary)
        val compaction = ContextWindow.compact(said, budget) ?: return said to summaries.lastOrNull()?.content
        val replaced = summaries + compaction.dropped
        val summary = ContextWindow.summarise(replaced)
        val saved = ContextWindow.tokens(compaction.dropped) - ContextWindow.tokens(summary)
        val keptFrom = compaction.kept.first().timestamp
        val now = System.currentTimeMillis()
        val note = "[SYSTEM_LOG]: summarised earlier turns, saved ${saved.coerceAtLeast(0)} tokens"
        val log = Message("log_$now", "system", note)
        _messages.value = _messages.value + log
        daexMemory?.saveMessage(convId, log)
        val summaryMessage = Message("summary_$now", "model", summary, timestamp = keptFrom - 1)
        daexMemory?.saveMessage(convId, summaryMessage)
        replaced.forEach { daexMemory?.saveMessage(convId, it.copy(isCompacted = true)) }
        return compaction.kept to summary
    }
}
