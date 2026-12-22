package com.daex.android.ui.viewmodels

import androidx.lifecycle.ViewModel
import com.daex.android.framework.SpeechManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class VoiceState {
    IDLE, LISTENING, PROCESSING, SPEAKING
}

/**
 * Owns push-to-talk speech dictation via [SpeechManager] (the continuous Live Voice recorder
 * stack was removed in favor of the Digital Assistant overlay and per-turn dictation).
 */
class AudioSessionViewModel(
    private val context: android.content.Context? = null,
    private val ttsViewModel: TtsViewModel
) : ViewModel() {

    private val _voiceState = MutableStateFlow(VoiceState.IDLE)
    val voiceState: StateFlow<VoiceState> = _voiceState.asStateFlow()

    private val _voiceAmplitude = MutableStateFlow(0f)
    val voiceAmplitude: StateFlow<Float> = _voiceAmplitude.asStateFlow()

    private var speechManager: SpeechManager? = null

    fun setVoiceState(state: VoiceState) {
        _voiceState.value = state
    }

    fun setVoiceAmplitude(amplitude: Float) {
        _voiceAmplitude.value = amplitude
    }

    fun toggleVoiceInput(
        onTextResult: (String) -> Unit,
        onPartialResult: (String) -> Unit = {}
    ) {
        val ctx = context ?: return
        if (_voiceState.value == VoiceState.LISTENING || _voiceState.value == VoiceState.PROCESSING) {
            speechManager?.stopListening()
            return
        }
        ttsViewModel.stopPlayback()
        speechManager?.destroy()
        speechManager = SpeechManager(
            context = ctx,
            onAmplitudeChanged = { setVoiceAmplitude(it) },
            onResult = { result -> onTextResult(result) },
            onStateChanged = { state -> setVoiceState(state) },
            onPartialResult = { partial -> onPartialResult(partial) }
        )
        speechManager?.startListening()
    }

    fun cancelVoiceInput() {
        speechManager?.destroy()
        speechManager = null
        setVoiceAmplitude(0f)
        setVoiceState(VoiceState.IDLE)
    }

    override fun onCleared() {
        super.onCleared()
        speechManager?.destroy()
    }
}
