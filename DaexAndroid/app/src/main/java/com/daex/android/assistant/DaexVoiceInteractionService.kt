package com.daex.android.assistant

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService

/**
 * Registers DAEX as a system Digital Assistant so it can be invoked from the power/side key
 * or corner swipe with full [AssistScreenContext] support.
 */
class DaexVoiceInteractionService : VoiceInteractionService() {

    companion object {
        fun isDefaultAssistant(context: Context): Boolean {
            val flat = Settings.Secure.getString(context.contentResolver, "assistant")
            val component = flat?.let(ComponentName::unflattenFromString)
            return component?.packageName == context.packageName
        }

        fun isScreenAnalysisEnabled(context: Context): Boolean = runCatching {
            val cr = context.contentResolver
            Settings.Secure.getInt(cr, "assist_screenshot_enabled", 1) != 0 &&
                Settings.Secure.getInt(cr, "assist_structure_enabled", 1) != 0
        }.getOrDefault(true)

        fun openAssistantSettings(context: Context) {
            val intent = Intent(Settings.ACTION_VOICE_INPUT_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }
}

class DaexAssistantSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: android.os.Bundle?): VoiceInteractionSession = DaexAssistantSession(this)
}
