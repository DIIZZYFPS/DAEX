package com.daex.android.framework

/**
 * The assistant's system instructions, shared by every engine: the on-device LiteRT models and
 * the desktop model run through the phone's own turn loop. `where` finishes "You are DAEX's ...".
 */
@Suppress("LongParameterList")
fun assistantInstructions(
    where: String,
    isLiveVoiceActive: Boolean,
    isToolCallingEnabled: Boolean,
    disabledToolIds: Set<String>,
    customSystemPrompt: String,
    systemContext: String,
    maxTokens: Int
): String = buildString {
    // Base persona is always present - a custom system prompt used to fully replace
    // it, silently dropping disclaimer-avoidance and timestamp-handling. It's now an
    // always-on layer with custom instructions appended additively below, kept to
    // short, non-redundant sentences since this is rebuilt every text-chat turn and
    // shares a single 4096-token budget with RAG context, history, and the response.
    append("Your name is Icarus. You are DAEX's $where. Respond with precision and directness; avoid all meta-commentary unless asked.\n")
    if (!isLiveVoiceActive) {
        append("Chat history turns are prefixed with relative timestamps like '[5m ago]'. Do not add timestamp prefixes to your own response.\n\n")
    } else {
        append("\n")
    }

    if (isToolCallingEnabled) {
        val summary = ToolRegistry.capabilitySummary(disabledToolIds)
        if (summary.isNotBlank()) {
            append("You can use tools for: $summary.\n\n")
        }
    }

    if (customSystemPrompt.isNotBlank()) {
        append("Additional instructions from the user (apply on top of the above; they do not override your core identity or the timestamp rule):\n")
        append(customSystemPrompt)
        append("\n\n")
    }

    try {
        val formatter = java.text.SimpleDateFormat("EEEE, MMMM d, yyyy, h:mm a", java.util.Locale.getDefault())
        val currentDateTimeStr = formatter.format(java.util.Date())
        append("Current Reference Time: $currentDateTimeStr\n\n")
    } catch (e: Exception) {
        android.util.Log.w("AssistantPrompt", "Failed to format current date time for system prompt", e)
    }

    if (systemContext.isNotBlank()) {
        append("<global_memory>\n")
        append(systemContext)
        append("\n</global_memory>\n\n")
        append("The above is your persistent memory. Use it to personalize your responses. Do NOT mention your memory or refer to it, and do NOT attempt to update it yourself.\n")
    }

    if (maxTokens <= 256) {
        append("\nIMPORTANT CONSTRAINT: The user has requested an extremely brief response. Keep both your internal thinking/reasoning and final response very short, concise, and direct (under 50 words).\n")
    } else if (maxTokens <= 512) {
        append("\nIMPORTANT CONSTRAINT: The user has requested a concise response. Keep your reasoning and final response relatively brief.\n")
    }
}
