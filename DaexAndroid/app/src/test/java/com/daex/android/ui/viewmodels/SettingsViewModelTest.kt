package com.daex.android.ui.viewmodels

import com.daex.android.MainDispatcherRule
import com.daex.android.data.DaexPreferences
import com.daex.android.data.ModelManager
import com.daex.android.domain.Model
import com.daex.android.framework.BackendType
import com.daex.android.framework.DaexService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class SettingsViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private fun testModel(
        id: String = "test-model",
        supportedBackends: List<BackendType> = listOf(BackendType.CPU, BackendType.GPU)
    ) = Model(
        id = id,
        name = "Test Model",
        size = 1024L,
        description = "A model for tests",
        requiredRAM = 512L,
        downloadUrl = "https://example.com/model.bin",
        extension = "bin",
        supportedBackends = supportedBackends,
        provider = "test",
        familyId = "test-family",
        familyName = "Test Family",
        sizeName = "S",
        variantName = "base"
    )

    private fun viewModel(preferences: DaexPreferences? = mockk(relaxed = true)): Pair<SettingsViewModel, DaexService> {
        val daexService = mockk<DaexService>(relaxed = true)
        val viewModel = SettingsViewModel(daexService = daexService, preferences = preferences)
        return viewModel to daexService
    }

    @Test
    fun `setBackend is blocked while chat is busy`() {
        val (viewModel, _) = viewModel()
        viewModel.isChatBusy = { true }

        viewModel.setBackend(BackendType.GPU)

        assertEquals(BackendType.CPU, viewModel.selectedBackend.value)
        assertEquals("Cannot change backend while the engine is busy.", viewModel.errorMessage.value)
    }

    @Test
    fun `toggleGPU is blocked while chat is busy`() {
        val (viewModel, _) = viewModel()
        viewModel.isChatBusy = { true }

        viewModel.toggleGPU()

        assertEquals(BackendType.CPU, viewModel.selectedBackend.value)
        assertEquals("Cannot change backend while the engine is busy.", viewModel.errorMessage.value)
    }

    @Test
    fun `loadModel is blocked while chat is busy`() {
        val (viewModel, _) = viewModel()
        viewModel.isChatBusy = { true }

        viewModel.loadModel(testModel())

        assertNull(viewModel.currentModel.value)
        assertEquals("Cannot change models while the engine is busy.", viewModel.errorMessage.value)
    }

    @Test
    fun `deleteModel is blocked while chat is busy`() {
        val (viewModel, _) = viewModel()
        viewModel.isChatBusy = { true }

        viewModel.deleteModel(testModel())

        assertEquals("Cannot delete models while the engine is busy.", viewModel.errorMessage.value)
    }

    @Test
    fun `setSpeculativeDecodingEnabled is blocked while chat is busy`() {
        val (viewModel, _) = viewModel()
        viewModel.isChatBusy = { true }

        viewModel.setSpeculativeDecodingEnabled(true)

        assertEquals(false, viewModel.isSpeculativeDecodingEnabled.value)
        assertEquals("Cannot change settings while the engine is busy.", viewModel.errorMessage.value)
    }

    @Test
    fun `setBackend rejects a backend the target model does not support`() {
        val (viewModel, _) = viewModel()
        val cpuOnlyModel = testModel(supportedBackends = listOf(BackendType.CPU))

        viewModel.setBackend(BackendType.GPU, cpuOnlyModel)

        assertEquals(BackendType.CPU, viewModel.selectedBackend.value)
        assertEquals("Test Model does not support GPU execution.", viewModel.errorMessage.value)
    }

    @Test
    fun `setColorScheme updates state and persists`() {
        val prefs = mockk<DaexPreferences>(relaxed = true)
        val (viewModel, _) = viewModel(prefs)

        viewModel.setColorScheme("rose")

        assertEquals("rose", viewModel.colorScheme.value)
        coVerify(exactly = 1) { prefs.setColorScheme("rose") }
    }

    @Test
    fun `legacy accent colours map to the nearest scheme`() {
        assertEquals("oni", DaexPreferences.legacySchemeFor(0xFF00FFFF.toInt()))
        assertEquals("blackwall", DaexPreferences.legacySchemeFor(0xFFFF003C.toInt()))
        assertEquals("gold", DaexPreferences.legacySchemeFor(0xFFF59E0B.toInt()))
        assertEquals("rose", DaexPreferences.legacySchemeFor(0xFFEDAEC0.toInt()))
        assertEquals("ash", DaexPreferences.legacySchemeFor(0xFFA855F7.toInt()))
        assertEquals("ash", DaexPreferences.legacySchemeFor(null))
    }

    @Test
    fun `setDarkMode updates state and persists`() {
        val prefs = mockk<DaexPreferences>(relaxed = true)
        val (viewModel, _) = viewModel(prefs)

        viewModel.setDarkMode(false)

        assertEquals(false, viewModel.isDarkMode.value)
        coVerify(exactly = 1) { prefs.setDarkMode(false) }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `back-to-back loadModel and ensureLoaded only call initContext once`() = runTest {
        val gate = CompletableDeferred<BackendType>()
        val daexService = mockk<DaexService>(relaxed = true)
        val modelManager = mockk<ModelManager>(relaxed = true)
        val prefs = mockk<DaexPreferences>(relaxed = true)
        val model = testModel()

        coEvery { modelManager.isModelDownloaded(model) } returns true
        every { modelManager.getModelPath(model) } returns "/tmp/model.bin"
        coEvery { daexService.initContext(any(), any(), any()) } coAnswers { gate.await() }

        val vm = SettingsViewModel(
            daexService = daexService,
            modelManager = modelManager,
            preferences = prefs
        )

        vm.loadModel(model)
        assertEquals(ModelStatus.LOADING, vm.modelStatus.value)
        vm.ensureLoaded()
        vm.loadModel(model)
        vm.ensureLoaded()

        gate.complete(BackendType.CPU)
        val deadline = System.currentTimeMillis() + 5_000L
        while (vm.modelStatus.value != ModelStatus.READY && System.currentTimeMillis() < deadline) {
            advanceUntilIdle()
            Thread.sleep(5)
        }

        assertEquals(ModelStatus.READY, vm.modelStatus.value)
        coVerify(exactly = 1) { daexService.initContext("/tmp/model.bin", BackendType.CPU, any()) }
    }
}
