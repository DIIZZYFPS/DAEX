package com.daex.android.framework

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.daex.android.ui.viewmodels.VoiceState

class SpeechManager(
    private val context: Context,
    private val onAmplitudeChanged: (Float) -> Unit,
    private val onResult: (String) -> Unit,
    private val onStateChanged: (VoiceState) -> Unit,
    private val onPartialResult: (String) -> Unit = {}
) {
    private var speechRecognizer: SpeechRecognizer? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    fun startListening() {
        mainHandler.post {
            try {
                // Pre-emptively clean up any stuck instances
                cleanupRecognizer()

                speechRecognizer = createRecognizer(context).apply {
                    setRecognitionListener(object : RecognitionListener {
                        override fun onReadyForSpeech(params: Bundle?) {
                            onStateChanged(VoiceState.LISTENING)
                        }

                        override fun onBeginningOfSpeech() {}

                        override fun onRmsChanged(rmsdB: Float) {
                            // rmsdB usually ranges from -2f to 10f+ depending on volume
                            val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                            onAmplitudeChanged(normalized)
                        }

                        override fun onBufferReceived(buffer: ByteArray?) {}

                        override fun onEndOfSpeech() {
                            onStateChanged(VoiceState.PROCESSING)
                        }

                        override fun onError(error: Int) {
                            android.util.Log.e("SpeechManager", "Speech recognition error code: $error")
                            onAmplitudeChanged(0f)
                            onStateChanged(VoiceState.IDLE)
                            cleanupRecognizer()
                        }

                        override fun onResults(results: Bundle?) {
                            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            if (!matches.isNullOrEmpty()) {
                                onResult(matches[0])
                            }
                            onAmplitudeChanged(0f)
                            onStateChanged(VoiceState.IDLE)
                            cleanupRecognizer()
                        }

                        override fun onPartialResults(partialResults: Bundle?) {
                            val partial = partialResults
                                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                                ?.firstOrNull()
                            if (!partial.isNullOrBlank()) {
                                onPartialResult(partial)
                            }
                        }

                        override fun onEvent(eventType: Int, params: Bundle?) {}
                    })
                }

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                }
                speechRecognizer?.startListening(intent)
                onStateChanged(VoiceState.LISTENING)
            } catch (e: Exception) {
                android.util.Log.e("SpeechManager", "Failed to start speech recognition", e)
                onStateChanged(VoiceState.IDLE)
                cleanupRecognizer()
            }
        }
    }

    /**
     * Picks an external system speech recognizer so setting DAEX as the default Digital Assistant
     * never loops dictation back into DAEX's own placeholder [DaexRecognitionService].
     */
    private fun createRecognizer(ctx: Context): SpeechRecognizer {
        val external = findExternalRecognizer(ctx)
        return when {
            external != null -> SpeechRecognizer.createSpeechRecognizer(ctx, external)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx) ->
                SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx)
            else -> SpeechRecognizer.createSpeechRecognizer(ctx)
        }
    }

    private fun findExternalRecognizer(ctx: Context): ComponentName? {
        val services = runCatching {
            ctx.packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0)
        }.getOrDefault(emptyList())
        val candidates = services
            .mapNotNull { it.serviceInfo }
            .filter { it.packageName != ctx.packageName }
        if (candidates.isEmpty()) return null
        val preferred = PREFERRED_RECOGNIZERS.firstNotNullOfOrNull { pkg ->
            candidates.firstOrNull { it.packageName == pkg }
        } ?: candidates.first()
        return ComponentName(preferred.packageName, preferred.name)
    }

    private fun cleanupRecognizer() {
        try {
            speechRecognizer?.destroy()
        } catch (e: Exception) {
            android.util.Log.e("SpeechManager", "Failed to destroy speech recognizer", e)
        }
        speechRecognizer = null
    }

    fun stopListening() {
        mainHandler.post {
            try {
                speechRecognizer?.stopListening()
            } catch (e: Exception) {
                android.util.Log.e("SpeechManager", "Failed to stop speech recognition", e)
            }
        }
    }

    fun destroy() {
        mainHandler.post {
            cleanupRecognizer()
        }
    }

    companion object {
        private val PREFERRED_RECOGNIZERS = listOf(
            "com.google.android.tts",
            "com.google.android.as",
            "com.google.android.googlequicksearchbox",
            "com.samsung.android.bixby.agent"
        )
    }
}
