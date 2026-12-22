package com.daex.android.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.daex.android.framework.tools.ToolRegistry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class DaexPreferences(private val context: Context) {

    companion object {
        val IS_DARK_MODE = booleanPreferencesKey("is_dark_mode")

        // Legacy: the accent colour before design-token schemes. Read once to migrate.
        val PRIMARY_COLOR = intPreferencesKey("primary_color")
        val COLOR_SCHEME = stringPreferencesKey("color_scheme")

        /**
         * Maps an accent saved by older versions (6 fixed colours plus a picker) to the nearest
         * tokens.json scheme, so existing users stay close to their look. Others get the default.
         */
        fun legacySchemeFor(argb: Int?): String = when (argb?.let { it or 0xFF000000.toInt() }) {
            0xFF00FFFF.toInt() -> "oni"
            0xFFFF003C.toInt() -> "blackwall"
            0xFFF59E0B.toInt() -> "gold"
            0xFFEDAEC0.toInt() -> "rose"
            else -> "ash"
        }
        val HAS_COMPLETED_LANDING = booleanPreferencesKey("has_completed_landing")
        val IS_REASONING_ENABLED = booleanPreferencesKey("is_reasoning_enabled")
        val LAST_USED_MODEL_ID = stringPreferencesKey("last_used_model_id")
        val LAST_USED_BACKEND = stringPreferencesKey("last_used_backend")

        // Developer Settings Keys
        val IS_SPECULATIVE_DECODING_ENABLED = booleanPreferencesKey("is_speculative_decoding_enabled")
        val INFERENCE_TEMPERATURE = floatPreferencesKey("inference_temperature")
        val INFERENCE_TOP_K = intPreferencesKey("inference_top_k")
        val INFERENCE_TOP_P = floatPreferencesKey("inference_top_p")
        val CUSTOM_SYSTEM_PROMPT = stringPreferencesKey("custom_system_prompt")
        val IS_TOOL_CALLING_ENABLED = booleanPreferencesKey("is_tool_calling_enabled")
        val DISABLED_TOOLS = stringPreferencesKey("disabled_tools")

        /** The same choice for the tools before [ToolRegistry]'s; only read, to carry it over. */
        private val OLD_DISABLED_TOOL_IDS = stringPreferencesKey("disabled_tool_ids")
        val MAX_TOKENS = intPreferencesKey("max_tokens")
        val IS_HAPTIC_ENABLED = booleanPreferencesKey("is_haptic_enabled")
        val IS_AURA_ENABLED = booleanPreferencesKey("is_aura_enabled")
        val SUGGESTED_PROMPTS = stringPreferencesKey("suggested_prompts")
        val IS_TTS_ENABLED = booleanPreferencesKey("is_tts_enabled")
        val TTS_VOICE_ID = intPreferencesKey("tts_voice_id")
        val ABOUT_DOC_VERSION = intPreferencesKey("about_doc_version")
        val MESSAGE_BACKFILL_DONE = booleanPreferencesKey("message_backfill_done")
        val EMBEDDING_MODEL_ID = stringPreferencesKey("embedding_model_id")
        val LAST_SEEN_VERSION = stringPreferencesKey("last_seen_version")

        // DAEX Desk: where the desktop's Portal is (a MagicDNS name or Tailscale address).
        val DESK_ADDRESS = stringPreferencesKey("desk_address")
        val DESK_ADDRESSES = stringPreferencesKey("desk_addresses")
        val BACKGROUND_DESK_WATCH = booleanPreferencesKey("background_desk_watch")
        val IDLE_UNLOAD_MINUTES = intPreferencesKey("idle_unload_minutes")
        const val DEFAULT_IDLE_UNLOAD_MINUTES = 10

        // Bundled system document (assets/about_daex.md) used to ground cold-start suggested
        // prompts in real RAG retrieval instead of a blind, context-less model guess. Bump
        // ABOUT_DAEX_CONTENT_VERSION whenever the file's content changes, so devices that
        // already ingested an older version re-ingest instead of silently keeping stale content.
        const val ABOUT_DAEX_FILENAME = "about_daex.md"
        const val ABOUT_DAEX_CONTENT_VERSION = 4
        val COLD_START_QUESTIONS = listOf(
            "What can you help me with?",
            "Can you search documents I upload?",
            "Do you work without an internet connection?",
            "What tools can you use on my device?",
            "Can you read your replies aloud?",
            "Do you remember things between conversations?",
            "Can I talk to you with my voice instead of typing?",
            "Is my data private?"
        )
    }

    val lastUsedModelIdFlow: Flow<String?> = context.dataStore.data.map { preferences ->
        preferences[LAST_USED_MODEL_ID]
    }

    val lastUsedBackendFlow: Flow<String?> = context.dataStore.data.map { preferences ->
        preferences[LAST_USED_BACKEND]
    }

    val isReasoningEnabledFlow: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[IS_REASONING_ENABLED] ?: true
    }

    val isDarkModeFlow: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[IS_DARK_MODE] ?: true
    }

    val backgroundDeskWatchFlow: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[BACKGROUND_DESK_WATCH] ?: false
    }

    val idleUnloadMinutesFlow: Flow<Int> = context.dataStore.data.map { preferences ->
        preferences[IDLE_UNLOAD_MINUTES] ?: DEFAULT_IDLE_UNLOAD_MINUTES
    }

    /** The tokens.json scheme name; falls back to the nearest scheme for a pre-scheme accent. */
    val colorSchemeFlow: Flow<String> = context.dataStore.data.map { preferences ->
        preferences[COLOR_SCHEME] ?: legacySchemeFor(preferences[PRIMARY_COLOR])
    }

    val hasCompletedLandingFlow: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[HAS_COMPLETED_LANDING] ?: false
    }

    // Developer Settings Flows
    val isSpeculativeDecodingFlow: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[IS_SPECULATIVE_DECODING_ENABLED] ?: false
    }

    val inferenceTemperatureFlow: Flow<Float> = context.dataStore.data.map { preferences ->
        preferences[INFERENCE_TEMPERATURE] ?: 0.7f
    }

    val inferenceTopKFlow: Flow<Int> = context.dataStore.data.map { preferences ->
        preferences[INFERENCE_TOP_K] ?: 40
    }

    val inferenceTopPFlow: Flow<Float> = context.dataStore.data.map { preferences ->
        preferences[INFERENCE_TOP_P] ?: 0.9f
    }

    val customSystemPromptFlow: Flow<String> = context.dataStore.data.map { preferences ->
        preferences[CUSTOM_SYSTEM_PROMPT] ?: ""
    }

    val isToolCallingEnabledFlow: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[IS_TOOL_CALLING_ENABLED] ?: false
    }

    // Absent key (never configured) falls back to each tool's own default; a present key -
    // even an empty string, meaning "user enabled everything" - always wins over the defaults.
    val disabledToolIdsFlow: Flow<Set<String>> = context.dataStore.data.map { preferences ->
        val old = preferences[OLD_DISABLED_TOOL_IDS]
        preferences[DISABLED_TOOLS]?.toIds()
            ?: old?.let { ToolRegistry.migrateDisabled(it.toIds()) }
            ?: ToolRegistry.DEFAULT_DISABLED
    }

    private fun String.toIds(): Set<String> = split(",").filter { it.isNotBlank() }.toSet()

    suspend fun setDisabledToolIds(ids: Set<String>) {
        context.dataStore.edit { preferences ->
            preferences[DISABLED_TOOLS] = ids.joinToString(",")
        }
    }

    val maxTokensFlow: Flow<Int> = context.dataStore.data.map { preferences ->
        preferences[MAX_TOKENS] ?: 1024
    }

    val isHapticEnabledFlow: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[IS_HAPTIC_ENABLED] ?: true
    }

    val isAuraEnabledFlow: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[IS_AURA_ENABLED] ?: true
    }

    val isTtsEnabledFlow: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[IS_TTS_ENABLED] ?: true
    }

    val ttsVoiceIdFlow: Flow<Int> = context.dataStore.data.map { preferences ->
        preferences[TTS_VOICE_ID] ?: 1 // Default to af_bella (1)
    }

    val suggestedPromptsFlow: Flow<List<String>> = context.dataStore.data.map { preferences ->
        val saved = preferences[SUGGESTED_PROMPTS]
        if (!saved.isNullOrBlank()) {
            saved.split("\n").filter { it.isNotBlank() }
        } else {
            listOf(
                "Explain quantum entanglement simply",
                "Write a haiku about midnight code",
                "Plan a 3-day trip to Lisbon"
            )
        }
    }

    val aboutDocVersionFlow: Flow<Int> = context.dataStore.data.map { preferences ->
        preferences[ABOUT_DOC_VERSION] ?: 0
    }

    suspend fun setAboutDocVersion(version: Int) {
        context.dataStore.edit { preferences ->
            preferences[ABOUT_DOC_VERSION] = version
        }
    }

    val messageBackfillDoneFlow: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[MESSAGE_BACKFILL_DONE] ?: false
    }

    suspend fun setMessageBackfillDone() {
        context.dataStore.edit { preferences ->
            preferences[MESSAGE_BACKFILL_DONE] = true
        }
    }

    val embeddingModelIdFlow: Flow<String?> = context.dataStore.data.map { preferences ->
        preferences[EMBEDDING_MODEL_ID]
    }

    suspend fun setEmbeddingModelId(modelId: String) {
        context.dataStore.edit { preferences ->
            preferences[EMBEDDING_MODEL_ID] = modelId
        }
    }

    val lastSeenVersionFlow: Flow<String?> = context.dataStore.data.map { preferences ->
        preferences[LAST_SEEN_VERSION]
    }

    val deskAddressFlow: Flow<String> = context.dataStore.data.map { preferences ->
        preferences[DESK_ADDRESS].orEmpty()
    }

    val deskAddressesFlow: Flow<List<String>> = context.dataStore.data.map { preferences ->
        val saved = preferences[DESK_ADDRESSES].orEmpty()
            .split("\n")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val current = preferences[DESK_ADDRESS].orEmpty().trim()
        if (current.isNotEmpty() && saved.none { it.equals(current, ignoreCase = true) }) {
            listOf(current) + saved
        } else {
            saved
        }
    }

    suspend fun setDeskAddress(address: String) {
        val clean = address.trim()
        context.dataStore.edit { preferences ->
            preferences[DESK_ADDRESS] = clean
            if (clean.isNotEmpty()) {
                val existing = preferences[DESK_ADDRESSES].orEmpty()
                    .split("\n")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() && !it.equals(clean, ignoreCase = true) }
                preferences[DESK_ADDRESSES] = (listOf(clean) + existing).joinToString("\n")
            }
        }
    }

    suspend fun removeDeskAddress(address: String) {
        val clean = address.trim()
        context.dataStore.edit { preferences ->
            val remaining = preferences[DESK_ADDRESSES].orEmpty()
                .split("\n")
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.equals(clean, ignoreCase = true) }
            preferences[DESK_ADDRESSES] = remaining.joinToString("\n")
            if (preferences[DESK_ADDRESS].orEmpty().trim().equals(clean, ignoreCase = true)) {
                preferences[DESK_ADDRESS] = remaining.firstOrNull().orEmpty()
            }
        }
    }

    suspend fun setLastSeenVersion(version: String) {
        context.dataStore.edit { preferences ->
            preferences[LAST_SEEN_VERSION] = version
        }
    }

    suspend fun setDarkMode(isDark: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[IS_DARK_MODE] = isDark
        }
    }

    suspend fun setColorScheme(name: String) {
        context.dataStore.edit { preferences ->
            preferences[COLOR_SCHEME] = name
        }
    }

    suspend fun completeLandingPage() {
        context.dataStore.edit { preferences ->
            preferences[HAS_COMPLETED_LANDING] = true
        }
    }

    suspend fun setReasoningEnabled(isEnabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[IS_REASONING_ENABLED] = isEnabled
        }
    }

    suspend fun setLastUsedModel(modelId: String, backend: String) {
        context.dataStore.edit { preferences ->
            preferences[LAST_USED_MODEL_ID] = modelId
            preferences[LAST_USED_BACKEND] = backend
        }
    }

    // Developer Settings Setters
    suspend fun setSpeculativeDecodingEnabled(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[IS_SPECULATIVE_DECODING_ENABLED] = enabled
        }
    }

    suspend fun setInferenceTemperature(temp: Float) {
        context.dataStore.edit { preferences ->
            preferences[INFERENCE_TEMPERATURE] = temp
        }
    }

    suspend fun setInferenceTopK(topK: Int) {
        context.dataStore.edit { preferences ->
            preferences[INFERENCE_TOP_K] = topK
        }
    }

    suspend fun setInferenceTopP(topP: Float) {
        context.dataStore.edit { preferences ->
            preferences[INFERENCE_TOP_P] = topP
        }
    }

    suspend fun setCustomSystemPrompt(prompt: String) {
        context.dataStore.edit { preferences ->
            preferences[CUSTOM_SYSTEM_PROMPT] = prompt
        }
    }

    suspend fun setToolCallingEnabled(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[IS_TOOL_CALLING_ENABLED] = enabled
        }
    }

    suspend fun setMaxTokens(maxTokens: Int) {
        context.dataStore.edit { preferences ->
            preferences[MAX_TOKENS] = maxTokens
        }
    }

    suspend fun setHapticEnabled(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[IS_HAPTIC_ENABLED] = enabled
        }
    }

    suspend fun setAuraEnabled(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[IS_AURA_ENABLED] = enabled
        }
    }

    suspend fun setTtsEnabled(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[IS_TTS_ENABLED] = enabled
        }
    }

    suspend fun setTtsVoiceId(voiceId: Int) {
        context.dataStore.edit { preferences ->
            preferences[TTS_VOICE_ID] = voiceId
        }
    }

    suspend fun setSuggestedPrompts(prompts: List<String>) {
        context.dataStore.edit { preferences ->
            preferences[SUGGESTED_PROMPTS] = prompts.joinToString("\n")
        }
    }

    suspend fun setBackgroundDeskWatch(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[BACKGROUND_DESK_WATCH] = enabled
        }
    }

    suspend fun setIdleUnloadMinutes(minutes: Int) {
        context.dataStore.edit { preferences ->
            preferences[IDLE_UNLOAD_MINUTES] = minutes.coerceAtLeast(0)
        }
    }
}
