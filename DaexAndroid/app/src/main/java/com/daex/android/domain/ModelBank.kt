package com.daex.android.domain

import com.daex.android.framework.BackendType

data class Model(
    val id: String,
    val name: String,
    val size: Long,
    val description: String,
    val requiredRAM: Long,
    val downloadUrl: String,
    val extension: String,
    val isEmbedding: Boolean = false,
    val supportedBackends: List<BackendType> = listOf(BackendType.CPU, BackendType.GPU),
    val provider: String,
    val familyId: String,
    val familyName: String,
    val sizeName: String,
    val variantName: String,
    val targetHardware: String? = null,
    val maxContextTokens: Int = 8192
) {
    /** Runs on the desktop: nothing to download, and it loads by reaching the endpoint. */
    val isRemote: Boolean get() = BackendType.REMOTE in supportedBackends

    /** What to call it on screen: "Gemma 4 E2B", without the build it is. */
    val shortName: String get() = if (isRemote) name else "$familyName $sizeName".trim()
}

object ModelBank {
    /**
     * The Snapdragon phone builds were pulled from the repo's `main` on 2026-10-19 (SM8850 was up
     * for only a few hours) and haven't come back, so they're pinned to the last revision that has
     * both. They're AOT-compiled for an October Qualcomm runtime: experimental, not guaranteed to
     * load on newer LiteRT-LM.
     */
    private const val QUALCOMM_NPU_BASE_URL =
        "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/" +
            "c9190371a5b7a1129af8da87e10b60e1ff9c8967"

    val embeddingModel = Model(
        id = "embeddinggemma-2-text-270m-litert-lm",
        name = "EmbeddingGemma 2 (270M)",
        size = 164_626_432L,
        description = "On-device EmbeddingGemma 2 model via LiteRT-LM for vector search and hybrid RAG.",
        requiredRAM = 384_000_000L,
        downloadUrl = "https://huggingface.co/litert-community/embeddinggemma-2-text-270m-litert-lm/" +
            "resolve/main/embeddinggemma-2-text-270m.litertlm",
        extension = "litertlm",
        isEmbedding = true,
        supportedBackends = listOf(BackendType.CPU),
        provider = "Google",
        familyId = "embeddinggemma-2",
        familyName = "EmbeddingGemma 2",
        sizeName = "270M",
        variantName = "LiteRT CPU",
        targetHardware = null,
        maxContextTokens = 2048
    )

    val generativeModels: List<Model>
        get() = models.filter { !it.isEmbedding }

    /**
     * The desktop's model (whatever llama-server serves, Qwen today) with this phone's tools,
     * memory and documents. Not in [models]: there's nothing to download or list in the gallery.
     * Its context budget is replaced by the one measured when it loads.
     */
    val deskModel = Model(
        id = "desk-remote",
        name = "Desktop model",
        size = 0L,
        description = "The desktop's model over Tailscale, with this phone's tools, memory and documents.",
        requiredRAM = 0L,
        downloadUrl = "",
        extension = "remote",
        supportedBackends = listOf(BackendType.REMOTE),
        provider = "DAEX Desk",
        familyId = "desk",
        familyName = "Desktop",
        sizeName = "",
        variantName = "Desktop",
        maxContextTokens = 16_000
    )

    /** A model by id, the desktop's included. */
    fun find(id: String): Model? = generativeModels.find { it.id == id } ?: deskModel.takeIf { it.id == id }

    val models: List<Model> = listOf(
        Model(
            id = "gemma-4-E2B-it-litert-lm",
            name = "Gemma 4-E2B-it (LiteRT)",
            size = 2_590_000_000L,
            description = "Gemma 4-E2B-it compiled and quantized for LiteRT-LM. Runs extremely fast on mobile CPU/GPU.",
            requiredRAM = 1_500_000_000L,
            downloadUrl = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm",
            extension = "litertlm",
            supportedBackends = listOf(BackendType.CPU, BackendType.GPU),
            provider = "Google",
            familyId = "gemma-4",
            familyName = "Gemma 4",
            sizeName = "E2B",
            variantName = "LiteRT CPU/GPU",
            targetHardware = null,
            maxContextTokens = 32000
        ),
        Model(
            id = "gemma-4-E2B-it-qualcomm-sm8750",
            name = "Gemma 4-E2B-it (Qualcomm SM8750)",
            size = 2_724_793_461L,
            description = "Gemma 4-E2B-it AOT compiled for Snapdragon 8 Elite (SM8750). Testing NPU compatibility.",
            requiredRAM = 1_500_000_000L,
            downloadUrl = "$QUALCOMM_NPU_BASE_URL/gemma-4-E2B-it_qualcomm_sm8750.litertlm",
            extension = "litertlm",
            supportedBackends = listOf(BackendType.NPU),
            provider = "Google",
            familyId = "gemma-4",
            familyName = "Gemma 4",
            sizeName = "E2B",
            variantName = "Qualcomm NPU (S25)",
            targetHardware = "SM8750",
            maxContextTokens = 32000
        ),
        Model(
            id = "gemma-4-E2B-it-qualcomm-sm8850",
            name = "Gemma 4-E2B-it (Qualcomm SM8850)",
            size = 2_732_199_029L,
            description = "Gemma 4-E2B-it AOT compiled for Snapdragon 8 Elite Gen 5 (SM8850). " +
                "Testing NPU compatibility.",
            requiredRAM = 1_500_000_000L,
            downloadUrl = "$QUALCOMM_NPU_BASE_URL/gemma-4-E2B-it_qualcomm_sm8850.litertlm",
            extension = "litertlm",
            supportedBackends = listOf(BackendType.NPU),
            provider = "Google",
            familyId = "gemma-4",
            familyName = "Gemma 4",
            sizeName = "E2B",
            variantName = "Qualcomm NPU (S26)",
            targetHardware = "SM8850",
            maxContextTokens = 32000
        ),
        Model(
            id = "gemma-4-E2B-it-google-tensor-g5",
            name = "Gemma 4-E2B-it (Google Tensor G5)",
            size = 2_590_000_000L,
            description = "Gemma 4-E2B-it AOT compiled for Google Tensor G5. Testing NPU compatibility.",
            requiredRAM = 1_500_000_000L,
            downloadUrl = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it_Google_Tensor_G5.litertlm",
            extension = "litertlm",
            supportedBackends = listOf(BackendType.NPU),
            provider = "Google",
            familyId = "gemma-4",
            familyName = "Gemma 4",
            sizeName = "E2B",
            variantName = "Tensor G5 NPU",
            targetHardware = "Tensor G5",
            maxContextTokens = 32000
        ),
        Model(
            id = "gemma-4-E4B-it-litert-lm",
            name = "Gemma 4-E4B-it (LiteRT)",
            size = 3_660_000_000L,
            description = "Gemma 4-E4B-it compiled and quantized for LiteRT-LM. Runs extremely fast on mobile CPU/GPU.",
            requiredRAM = 6_000_000_000L,
            downloadUrl = "https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm/resolve/main/gemma-4-E4B-it.litertlm",
            extension = "litertlm",
            supportedBackends = listOf(BackendType.CPU, BackendType.GPU),
            provider = "Google",
            familyId = "gemma-4",
            familyName = "Gemma 4",
            sizeName = "E4B",
            variantName = "LiteRT CPU/GPU",
            targetHardware = null,
            maxContextTokens = 32000
        ),
        embeddingModel
    )

    /**
     * Pinned to the last revision that still has the files: on 2026-09-08 the repo's `main` was
     * emptied (only .gitattributes is left), so `resolve/main/...` returns 404. A revision id
     * can't change under us, so the sizes below stay right.
     */
    private const val KOKORO_BASE_URL =
        "https://huggingface.co/csukuangfj/kokoro-en-v0_19/resolve/92805c485745946a0d945562d3aba19e7cbb2104"

    val kokoroModel = Model(
        id = "kokoro-model",
        name = "Kokoro TTS Model",
        size = 345_555_491L,
        description = "Kokoro TTS ONNX model",
        requiredRAM = 128_000_000L,
        downloadUrl = "$KOKORO_BASE_URL/model.onnx",
        extension = "onnx",
        provider = "Hexgrad",
        familyId = "kokoro",
        familyName = "Kokoro",
        sizeName = "0.19",
        variantName = "ONNX",
        maxContextTokens = 0
    )

    val kokoroVoices = Model(
        id = "kokoro-voices",
        name = "Kokoro TTS Voices",
        size = 5_755_904L,
        description = "Kokoro TTS Voice profiles bin",
        requiredRAM = 0L,
        downloadUrl = "$KOKORO_BASE_URL/voices.bin",
        extension = "bin",
        provider = "Hexgrad",
        familyId = "kokoro",
        familyName = "Kokoro",
        sizeName = "0.19",
        variantName = "Voices Bin",
        maxContextTokens = 0
    )

    val kokoroTokens = Model(
        id = "kokoro-tokens",
        name = "Kokoro TTS Tokens",
        size = 1_078L,
        description = "Kokoro TTS Token mapping",
        requiredRAM = 0L,
        downloadUrl = "$KOKORO_BASE_URL/tokens.txt",
        extension = "txt",
        provider = "Hexgrad",
        familyId = "kokoro",
        familyName = "Kokoro",
        sizeName = "0.19",
        variantName = "Tokens Txt",
        maxContextTokens = 0
    )
}

