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
import com.daex.android.framework.aboutBlock
import com.daex.android.framework.cards.ActionCard
import com.daex.android.framework.cards.CardPerformer
import com.daex.android.framework.cards.Route
import com.daex.android.framework.documentsBlock
import com.daex.android.framework.earlierBlock
import com.daex.android.framework.memoryBlock
import com.daex.android.ui.components.SYSTEM_LOG_PREFIX
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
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

/** How much of a conversation the background prompts (memory, suggestions) read. */
private const val CURATION_TOKENS = 1_500

/**
 * Owns messages, conversations, generation, RAG/document context, and memory curation. Depends
 * on [SettingsViewModel] for inference parameters + model lifecycle and on [TtsViewModel] for
 * live-voice sentence speaking - both are constructed before this class, so those are plain
 * constructor references. It does NOT own live-voice session state (that's
 * AudioSessionViewModel, constructed after this class) - [isLiveVoiceActive], [currentVoiceState],
 * [setVoiceState] and [abortLiveVoiceSession] are hooks AudioSessionViewModel wires post-
 * construction so this class can participate in the live-voice loop without a reference back to it.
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

    var isLiveVoiceActive: () -> Boolean = { false }
    var currentVoiceState: () -> VoiceState = { VoiceState.IDLE }
    var setVoiceState: ((VoiceState) -> Unit)? = null
    var abortLiveVoiceSession: (() -> Unit)? = null

    private val _messages = MutableStateFlow<List<Message>>(emptyList())
    val messages: StateFlow<List<Message>> = _messages.asStateFlow()

    private val _isGenerating = MutableStateFlow(false)
    val isGenerating: StateFlow<Boolean> = _isGenerating.asStateFlow()

    private val _isReflecting = MutableStateFlow(false)
    val isReflecting: StateFlow<Boolean> = _isReflecting.asStateFlow()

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

    private val _suggestedPrompts = MutableStateFlow<List<String>>(
        listOf(
            "Explain quantum entanglement simply",
            "Write a haiku about midnight code",
            "Plan a 3-day trip to Lisbon"
        )
    )
    val suggestedPrompts: StateFlow<List<String>> = _suggestedPrompts.asStateFlow()

    private var searchJob: Job? = null
    private var pendingSubmitJob: Job? = null
    private var generationJob: Job? = null
    private var curationJob: Job? = null

    // A chunk that finished while the model was still generating; submitted as the
    // next turn when the current generation completes, instead of being dropped.
    @Volatile private var pendingAudioPath: String? = null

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
        // Lets SettingsViewModel keep blocking model/backend changes while a generation,
        // memory curation, or file vectorization is in flight, without it needing a reference
        // back to this class.
        settingsViewModel.isChatBusy = { _isGenerating.value || _isReflecting.value || _isVectorizing.value }

        // No-op: suggested prompts were removed from the Phone empty state so the model doesn't
        // burn an extra turn generating prompts on cold start.
        settingsViewModel.onModelReadyForFirstTime = {}

        viewModelScope.launch {
            preferences?.suggestedPromptsFlow?.collectLatest { list ->
                _suggestedPrompts.value = list
            }
        }

        // Silent Background Initialization of the Embedding Model. Runs on its own independent
        // download lane (ModelDownloadState.embedding / ModelManager.downloadEmbeddingModel),
        // separate from the chat-model generative lane, so it downloads concurrently with a
        // mandatory first-run chat model download instead of waiting for that slot to free up -
        // that wait would otherwise defer it past the exact moment cold-start grounding (see
        // ingestAboutDocIfNeeded) needs it: the user's very first interaction.
        viewModelScope.launch {
            if (modelManager != null && daexRag != null && context != null) {
                val embedModel = ModelBank.embeddingModel
                val isDownloaded = modelManager.isModelDownloaded(embedModel)

                if (isDownloaded) {
                    try {
                        daexRag.initRag()
                        ingestAboutDocIfNeeded(daexRag)
                        seedColdStartPromptsIfNeeded()
                    } catch (e: Exception) {
                        // Handle potential load failures
                    }
                } else if (ModelDownloadState.embedding.value?.phase != DownloadPhase.DOWNLOADING) {
                    val requestId = ModelDownloadService.startEmbeddingDownload(context)
                    val status = awaitEmbeddingDownload(requestId) { percent ->
                        _embeddingDownloadProgress.value = percent
                    }
                    _embeddingDownloadProgress.value = null
                    if (status.phase == DownloadPhase.COMPLETED) {
                        settingsViewModel.refreshDownloadedModels()
                        try {
                            daexRag.initRag()
                            ingestAboutDocIfNeeded(daexRag)
                            // Ingestion just completed - if the user is still looking at a
                            // brand-new, empty conversation, refresh the seeded suggestions so
                            // grounding is available by the time they act on one.
                            seedColdStartPromptsIfNeeded()
                        } catch (e: Exception) {
                            // Handle potential load failures
                        }
                    }
                }

                // One-time backfill: embed/index messages saved before cross-conversation search
                // shipped, so old conversations become searchable too, not just new ones.
                if (daexMemory != null && preferences?.messageBackfillDoneFlow?.first() == false) {
                    try {
                        daexMemory.backfillMissingEmbeddings()
                        preferences.setMessageBackfillDone()
                    } catch (e: Exception) {
                        android.util.Log.e("ChatViewModel", "Message embedding backfill failed", e)
                    }
                }

                // Re-embed stored vectors when upgrading the embedding model (e.g. BERT -> EmbeddingGemma 2).
                val currentEmbedId = preferences?.embeddingModelIdFlow?.first()
                if (modelManager.isModelDownloaded(embedModel) && currentEmbedId != embedModel.id) {
                    try {
                        daexRag.reembedAll()
                        daexMemory?.reembedAll()
                        preferences?.setEmbeddingModelId(embedModel.id)
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            java.io.File(context.filesDir, "models/bert-embedder-litert.tflite").delete()
                        }
                    } catch (e: Exception) {
                        android.util.Log.e("ChatViewModel", "Embedding model migration failed", e)
                    }
                }
            }
        }

        refreshConversations()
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
            if (result.kind == ActionCard.Kind.CALL && result.state == ActionCard.State.DONE && isLiveVoiceActive()) {
                // The call needs the microphone.
                abortLiveVoiceSession?.invoke()
            }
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
        daexMemory?.saveMessageWithEmbedding(convId, reply)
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
                // Wait for any in-flight background memory curation to fully stop before starting a
            // new generation - both drive the same DaexServiceImpl engine/conversation, and a
            // bare cancel() (without join) only requests cancellation, it doesn't guarantee
            // curation has actually stopped touching the engine by the time generation starts.
            curationJob?.cancelAndJoin()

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

                daexMemory?.saveMessageWithEmbedding(convId, userMsg)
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

                daexMemory?.saveMessageWithEmbedding(convId, userMsg)
                daexMemory?.saveMessage(convId, modelMsg)
            }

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

                    // --- DEBUNCED GLOBAL MEMORY CURATION TRIGGER ---
                    curationJob?.cancel()
                    curationJob = viewModelScope.launch {
                        delay(90000) // 90 seconds inactivity
                        if (daexCoreMemory != null) {
                            _isReflecting.value = true
                            val logMsgId = "log_" + System.currentTimeMillis()
                            var logMsg = Message(
                                id = logMsgId,
                                role = "system",
                                content = "[SYSTEM_LOG]: updating memory..."
                            )
                            _messages.value = _messages.value + logMsg
                            daexMemory?.saveMessage(convId, logMsg)

                            try {
                                val recentMsgs = ContextWindow.newest(
                                    daexMemory?.getRecentHistory(convId, limit = 20).orEmpty().filter(::isSaid),
                                    CURATION_TOKENS
                                )
                                val curationResult = daexCoreMemory.compactMemory(recentMsgs, daexService)
                                logMsg = logMsg.copy(content = if (curationResult.learnedBullets.isNotEmpty()) {
                                    "[SYSTEM_LOG]: learned: " + curationResult.learnedBullets.joinToString("; ")
                                } else {
                                    "[SYSTEM_LOG]: memory checked, nothing new"
                                })
                            } catch (e: Exception) {
                                android.util.Log.e("ChatViewModel", "Memory curation failed", e)
                                logMsg = logMsg.copy(content = "[SYSTEM_LOG]: could not update memory")
                            } finally {
                                val updatedMsgs = _messages.value.toMutableList()
                                val logIdx = updatedMsgs.indexOfFirst { it.id == logMsgId }
                                if (logIdx != -1) {
                                    updatedMsgs[logIdx] = logMsg
                                    _messages.value = updatedMsgs
                                }
                                daexMemory?.saveMessage(convId, logMsg)
                                _isReflecting.value = false
                            }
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

    fun submitAudioPrompt(audioPath: String) {
        if (_isGenerating.value) {
            android.util.Log.i("ChatViewModel", "submitAudioPrompt: generation in progress — queueing chunk for next turn")
            pendingAudioPath = audioPath
            if (isLiveVoiceActive() && currentVoiceState() == VoiceState.PROCESSING) {
                setVoiceState?.invoke(VoiceState.LISTENING)
            }
            return
        }
        if (settingsViewModel.modelStatus.value != ModelStatus.READY || !daexService.isLoaded()) {
            _errorMessage.value = "Model is not loaded yet."
            // Reset voice states on failure
            abortLiveVoiceSession?.invoke()
            return
        }

        viewModelScope.launch {
            // See submitPrompt() for why this needs to be a joined cancellation, not fire-and-forget.
            curationJob?.cancelAndJoin()

            var convId = _currentConversationId.value
            if (convId == null) {
                val modelId = settingsViewModel.currentModel.value?.id ?: ModelBank.generativeModels.first().id
                convId = daexMemory?.createConversation(modelId, "Audio Session")
                _currentConversationId.value = convId
                if (convId != null && _attachedFiles.value.isNotEmpty()) {
                    daexMemory?.updateAttachedFiles(convId, _attachedFiles.value)
                }
                refreshConversations()
            }

            if (convId == null) {
                abortLiveVoiceSession?.invoke()
                return@launch
            }

            val userMsgId = System.currentTimeMillis().toString()
            val modelMsgId = (System.currentTimeMillis() + 1).toString()

            val userMsg = Message(id = userMsgId, role = "user", content = "[Live Audio]", audioPath = audioPath)
            val modelMsg = Message(id = modelMsgId, role = "model", content = "")

            _messages.value = _messages.value + listOf(userMsg, modelMsg)

            daexMemory?.saveMessageWithEmbedding(convId, userMsg)
            daexMemory?.saveMessage(convId, modelMsg)

            _isGenerating.value = true
            _tokenSpeed.value = 0.0
            settingsViewModel.triggerHapticFeedback(type = HapticType.START_RESPONSE)

            generationJob = viewModelScope.launch {
                var lastSpokenIndex = 0
                try {
                    val prepared = prepareTurn(convId, modelMsgId, question = null)
                    val streamingUpdater = StreamingUpdater(modelMsgId)
                    val rag = daexRag?.takeIf { _attachedFiles.value.isNotEmpty() && it.hasDocuments() }

                    val result = daexService.generateResponse(
                        messages = prepared.messages,
                        systemContext = prepared.systemContext,
                        isReasoningEnabled = if (isLiveVoiceActive()) false else settingsViewModel.isReasoningEnabled.value,
                        temperature = settingsViewModel.inferenceTemperature.value,
                        topK = settingsViewModel.inferenceTopK.value,
                        topP = settingsViewModel.inferenceTopP.value,
                        customSystemPrompt = settingsViewModel.customSystemPrompt.value,
                        isToolCallingEnabled = settingsViewModel.isToolCallingEnabled.value,
                        disabledToolIds = settingsViewModel.disabledToolIds.value,
                        onStatusUpdate = { status -> showStatus(convId, modelMsgId, status, keeps = false) },
                        maxTokens = settingsViewModel.maxTokens.value,
                        isLiveVoiceActive = isLiveVoiceActive(),
                        conversationId = convId,
                        searchDocuments = rag?.let(::documentSearch)
                    ) { token ->
                        if (!isActive) return@generateResponse
                        val didUpdate = streamingUpdater.onToken(token)
                        if (didUpdate && isLiveVoiceActive() && ttsViewModel.isTtsEnabled.value) {
                            val currentText = streamingUpdater.lastActual
                            if (currentText.length > lastSpokenIndex) {
                                val searchSubstring = currentText.substring(lastSpokenIndex)
                                // Split only on punctuation followed by whitespace so
                                // decimals ("3.14") and abbreviations ("Dr. Smith")
                                // don't become TTS fragments. The end-of-stream
                                // remainder is flushed after generation completes.
                                var splitIndex = -1
                                for (i in searchSubstring.indices) {
                                    val c = searchSubstring[i]
                                    if (c == '\n') {
                                        splitIndex = i
                                        break
                                    }
                                    if ((c == '.' || c == '?' || c == '!') &&
                                        searchSubstring.getOrNull(i + 1)?.isWhitespace() == true
                                    ) {
                                        splitIndex = i
                                        break
                                    }
                                }
                                if (splitIndex != -1) {
                                    val sentence = searchSubstring.substring(0, splitIndex + 1).trim()
                                    if (sentence.isNotEmpty()) {
                                        ttsViewModel.speakLive(sentence)
                                    }
                                    lastSpokenIndex += splitIndex + 1
                                }
                            }
                        }
                    }

                    streamingUpdater.finalFlush()

                    if (isLiveVoiceActive() && ttsViewModel.isTtsEnabled.value) {
                        val currentText = streamingUpdater.lastActual
                        if (currentText.length > lastSpokenIndex) {
                            val remaining = currentText.substring(lastSpokenIndex).trim()
                            if (remaining.isNotEmpty()) {
                                ttsViewModel.speakLive(remaining)
                            }
                        }
                        result.cards.filter { it.canAct }.forEach { ttsViewModel.speakLive(it.question) }
                    }

                    _tokenSpeed.value = result.tokensPerSecond
                    settingsViewModel.triggerHapticFeedback(type = HapticType.SUCCESS_COMPLETION)

                    finishReply(convId, modelMsgId, result)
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
                    if (!isLiveVoiceActive()) {
                        setVoiceState?.invoke(VoiceState.IDLE)
                    } else {
                        setVoiceState?.invoke(VoiceState.LISTENING)
                    }
                    refreshConversations()

                    // A chunk finished while this generation was running — submit it
                    // now as the next turn so the user's speech isn't dropped.
                    val queued = pendingAudioPath
                    pendingAudioPath = null
                    if (queued != null && isLiveVoiceActive()) {
                        val queuedFile = java.io.File(queued)
                        if (queuedFile.exists() && queuedFile.length() > 44) {
                            android.util.Log.i("ChatViewModel", "Submitting queued audio chunk from during-generation speech")
                            submitAudioPrompt(queued)
                        }
                    }
                }
            }
        }
    }

    /** Drops any chunk queued during an in-flight generation - used when a live-voice session
     * is torn down before that generation finishes. */
    fun clearPendingAudio() {
        pendingAudioPath = null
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
        // submitPrompt/submitAudioPrompt gate new generations on _isGenerating, so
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

    /**
     * Ingests the bundled about-DAEX reference doc (assets/about_daex.md) through the real RAG
     * pipeline, tagged as a system document, exactly once. This grounds cold-start suggested
     * prompts (see [seedColdStartPromptsIfNeeded]) in real retrieval instead of a blind guess.
     */
    private suspend fun ingestAboutDocIfNeeded(rag: DaexRag) {
        val ctx = context ?: return
        val currentVersion = preferences?.aboutDocVersionFlow?.first() ?: 0
        if (currentVersion >= DaexPreferences.ABOUT_DAEX_CONTENT_VERSION) return
        try {
            // Unconditional and safe even if nothing exists yet - clears any chunks ingested
            // under an older content version (or, on devices that ingested before this
            // versioning existed, under the flag it replaced) so stale and fresh content don't
            // both show up in retrieval side by side.
            rag.deleteFileByName(DaexPreferences.ABOUT_DAEX_FILENAME)
            val content = ctx.assets.open(DaexPreferences.ABOUT_DAEX_FILENAME).bufferedReader().use { it.readText() }
            rag.ingestFile(DaexPreferences.ABOUT_DAEX_FILENAME, content, isSystem = true)
            preferences?.setAboutDocVersion(DaexPreferences.ABOUT_DAEX_CONTENT_VERSION)
        } catch (e: Exception) {
            android.util.Log.e("ChatViewModel", "Failed to ingest bundled about-DAEX document", e)
        }
    }

    /**
     * On a true cold start (no conversations exist anywhere yet), seeds the suggested-prompts
     * pool from a fixed set of questions about DAEX's own capabilities rather than the generic
     * fallback strings or a blind, context-less generateSuggestedPrompts() call.
     */
    private fun seedColdStartPromptsIfNeeded() {
        if (_conversations.value.isNotEmpty()) return
        val picks = DaexPreferences.COLD_START_QUESTIONS.shuffled().take(3)
        viewModelScope.launch {
            preferences?.setSuggestedPrompts(picks)
        }
    }

    /** What the engine is given for one turn. */
    private class TurnContext(val messages: List<Message>, val systemContext: String)

    /**
     * Gathers a turn: the conversation so far, shortened if it no longer fits the engine's window,
     * and the memory, documents and summary that go with it. `question` is the text to look
     * documents up with; a voice message has none, so the model searches them itself.
     */
    private suspend fun prepareTurn(convId: String, modelMsgId: String, question: String?): TurnContext {
        val blocks = mutableListOf(memoryBlock(daexCoreMemory?.getMemoryContent().orEmpty()))
        val stored = daexMemory?.getRecentHistory(convId).orEmpty()
            .filter { it.id != modelMsgId && it.role != "system" && !it.isCompacted }
        if (question != null) {
            blocks += documentsBlock(excerpts(question, _attachedFiles.value))
            // The about document is hidden from the user's list, so the starter questions about
            // DAEX itself have to ask for it.
            if (stored.size <= 1 && question.trim() in DaexPreferences.COLD_START_QUESTIONS) {
                blocks += aboutBlock(excerpts(question, listOf(DaexPreferences.ABOUT_DAEX_FILENAME)))
            }
        }
        val window = daexService.contextBudget?.takeIf { it > 0 } ?: DEFAULT_BUDGET
        val fixed = blocks.sumOf { ContextWindow.tokens(it) } +
            if (settingsViewModel.isToolCallingEnabled.value) TOOLS_TOKENS else PROMPT_TOKENS
        val (messages, summary) = fitHistory(convId, stored, (window - fixed).coerceAtLeast(MIN_HISTORY_TOKENS))
        blocks += earlierBlock(summary)
        return TurnContext(messages, blocks.filter { it.isNotEmpty() }.joinToString("\n\n"))
    }

    private fun documentSearch(rag: DaexRag): suspend (String) -> List<String> = { query ->
        rag.queryDocuments(query = query, activeFileNames = _attachedFiles.value)
    }

    private suspend fun excerpts(question: String, files: List<String>): List<String> {
        val rag = daexRag?.takeIf { files.isNotEmpty() && it.hasDocuments() } ?: return emptyList()
        return try {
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

    /** Something the user or the assistant said, not a work line or a summary. */
    private fun isSaid(message: Message) =
        (message.role == "user" || message.role == "model") && !ContextWindow.isSummary(message)

    fun generateSuggestedPrompts() {
        if (daexMemory == null || preferences == null) return
        viewModelScope.launch {
            if (!daexService.isLoaded() || _isGenerating.value) return@launch

            try {
                android.util.Log.d("ChatSuggestions", "thinking of suggestions")

                val convId = _currentConversationId.value ?: _conversations.value.firstOrNull()?.id
                val recentHistory = if (convId != null) {
                    val recent = daexMemory.getRecentHistory(convId, limit = 15)
                    ContextWindow.newest(recent.filter(::isSaid), CURATION_TOKENS)
                } else {
                    emptyList()
                }

                val historyBlock = if (recentHistory.isNotEmpty()) {
                    recentHistory.joinToString("\n") { "${it.role}: ${it.text}" }
                } else {
                    "(No recent conversation history)"
                }

                val systemPrompt = """
                    You are a helpful assistant. Based on the following recent conversation history, suggest 3 short, personalized starter prompts (under 10 words each) the user is likely to ask next to continue or start a related topic.
                    The suggestions must be actual chat messages, questions, or commands that a user would type, NOT task categories (e.g., say "Write a Python script for..." instead of "Python coding").

                    RECENT CONVERSATION HISTORY:
                    $historyBlock

                    Output exactly three suggestions in the following format and nothing else. Do not add any preamble, conversational text, or explanation.

                    PROMPT 1: <suggested prompt 1>
                    PROMPT 2: <suggested prompt 2>
                    PROMPT 3: <suggested prompt 3>
                """.trimIndent()

                val result = daexService.generateSilent(systemPrompt, maxTokens = 256).trim()
                android.util.Log.d("ChatSuggestions", "Generated suggestions output: $result")

                val parsed = result.lines()
                    .filter { it.contains("PROMPT ") && it.contains(":") }
                    .map { it.substringAfter(":").trim().removeSurrounding("\"").removeSurrounding("'") }
                    .filter { it.isNotBlank() }
                    .take(3)

                if (parsed.size == 3) {
                    preferences.setSuggestedPrompts(parsed)
                    android.util.Log.d("ChatSuggestions", "Successfully saved 3 dynamic suggestions: $parsed")
                } else {
                    android.util.Log.w("ChatSuggestions", "Failed to parse 3 suggestions. Parsed: $parsed")
                }
            } catch (e: Exception) {
                android.util.Log.e("ChatSuggestions", "Failed to generate suggestions", e)
            }
        }
    }
}
