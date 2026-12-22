package com.daex.android.assistant

import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionService
import android.speech.SpeechRecognizer

/**
 * Minimal [RecognitionService] paired with [DaexVoiceInteractionService]. Android's RoleManager
 * requires a resolvable `android:recognitionService` in `voice_interaction_service.xml` before
 * listing an app in the system's Default Digital Assistant picker. Actual dictation in the
 * overlay uses DAEX's own [com.daex.android.framework.SpeechManager].
 */
class DaexRecognitionService : RecognitionService() {
    override fun onStartListening(recognizerIntent: Intent?, listener: Callback?) {
        listener?.readyForSpeech(Bundle.EMPTY)
        listener?.error(SpeechRecognizer.ERROR_NO_MATCH)
    }

    override fun onCancel(listener: Callback?) = Unit

    override fun onStopListening(listener: Callback?) {
        listener?.endOfSpeech()
    }
}
