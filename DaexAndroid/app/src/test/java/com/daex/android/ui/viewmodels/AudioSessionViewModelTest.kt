package com.daex.android.ui.viewmodels

import com.daex.android.MainDispatcherRule
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class AudioSessionViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private fun viewModel(): AudioSessionViewModel =
        AudioSessionViewModel(context = null, ttsViewModel = mockk(relaxed = true))

    @Test
    fun `default voice state is IDLE with zero amplitude`() {
        val vm = viewModel()

        assertEquals(VoiceState.IDLE, vm.voiceState.value)
        assertEquals(0f, vm.voiceAmplitude.value, 0f)
    }

    @Test
    fun `setVoiceState and setVoiceAmplitude update exposed flows`() {
        val vm = viewModel()

        vm.setVoiceState(VoiceState.LISTENING)
        vm.setVoiceAmplitude(0.7f)

        assertEquals(VoiceState.LISTENING, vm.voiceState.value)
        assertEquals(0.7f, vm.voiceAmplitude.value, 0f)
    }

    @Test
    fun `cancelVoiceInput resets state to IDLE and clears amplitude`() {
        val vm = viewModel()
        vm.setVoiceState(VoiceState.PROCESSING)
        vm.setVoiceAmplitude(0.9f)

        vm.cancelVoiceInput()

        assertEquals(VoiceState.IDLE, vm.voiceState.value)
        assertEquals(0f, vm.voiceAmplitude.value, 0f)
    }
}
