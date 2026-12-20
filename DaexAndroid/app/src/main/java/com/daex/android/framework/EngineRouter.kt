package com.daex.android.framework

import com.daex.android.framework.remote.RemoteDaexService

/**
 * The engine the chat talks to: the on-device LiteRT model, or the desktop's model run through
 * the phone's own turn loop. Loading one releases the other; a `modelPath` that is a URL means
 * the desktop. Everything else goes to whichever is loaded.
 */
class EngineRouter(
    private val local: DaexService,
    val remote: RemoteDaexService
) : DaexService {

    @Volatile private var active: DaexService = local

    override val contextBudget: Int? get() = active.contextBudget

    override suspend fun initContext(
        modelPath: String,
        backendType: BackendType,
        isSpeculativeDecodingEnabled: Boolean
    ): BackendType {
        val next = if (isRemote(modelPath)) remote else local
        val other = if (next === remote) local else remote
        // Reach the desktop before giving up the on-device model, so a failure leaves it loaded.
        if (next === remote) {
            val backend = remote.initContext(modelPath, backendType, isSpeculativeDecodingEnabled)
            if (other.isLoaded()) other.releaseContext()
            active = remote
            return backend
        }
        if (other.isLoaded()) other.releaseContext()
        active = local
        return local.initContext(modelPath, backendType, isSpeculativeDecodingEnabled)
    }

    override suspend fun releaseContext() = active.releaseContext()

    override fun isLoaded(): Boolean = active.isLoaded()

    override fun cancelGeneration() = active.cancelGeneration()

    override suspend fun generateSilent(prompt: String, maxTokens: Int): String =
        active.generateSilent(prompt, maxTokens)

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
        searchDocuments: (suspend (String) -> List<String>)?,
        onToken: (String) -> Unit
    ): GenerationResult = active.generateResponse(
        messages, systemContext, isReasoningEnabled, temperature, topK, topP, customSystemPrompt,
        isToolCallingEnabled, disabledToolIds, onRequestPermission, onStatusUpdate, maxTokens,
        isLiveVoiceActive, conversationId, searchDocuments, onToken
    )

    companion object {
        fun isRemote(modelPath: String) = modelPath.startsWith("http://") || modelPath.startsWith("https://")
    }
}
