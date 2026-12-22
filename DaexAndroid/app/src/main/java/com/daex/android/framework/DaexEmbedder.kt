package com.daex.android.framework

import android.content.Context
import android.util.Log
import com.daex.android.BuildConfig
import com.daex.android.data.ModelManager
import com.daex.android.domain.ModelBank
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.EmbeddingEngine
import com.google.ai.edge.litertlm.EmbeddingEngineConfig
import com.google.ai.edge.litertlm.EmbeddingOptions
import com.google.ai.edge.litertlm.InputData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.sqrt

private const val TAG = "DaexEmbedder"
private const val EMBEDDING_DIM = 512
private const val NORM_EPS = 1e-9f

/**
 * On-device semantic text embedder backed by LiteRT-LM's [EmbeddingEngine] running
 * EmbeddingGemma 2 (270M, Matryoshka-truncated to 512 dims to match ObjectBox HNSW indices).
 */
class DaexEmbedder(
    private val context: Context,
    private val modelManager: ModelManager
) {
    private var embeddingEngine: EmbeddingEngine? = null

    suspend fun initEmbeddingContext() {
        withContext(Dispatchers.IO) {
            synchronized(this@DaexEmbedder) {
                if (embeddingEngine?.isInitialized() == true) return@synchronized

                Log.d(TAG, "Initializing LiteRT-LM EmbeddingEngine...")
                try {
                    val model = ModelBank.embeddingModel
                    val modelPath = modelManager.getModelPath(model)
                    val modelFile = File(modelPath)

                    if (!modelFile.exists()) {
                        Log.w(TAG, "Embedding model file not found at $modelPath")
                        return@synchronized
                    }

                    val config = EmbeddingEngineConfig(
                        modelPath = modelPath,
                        backend = Backend.CPU(),
                        cacheDir = context.cacheDir.absolutePath
                    )
                    val engine = EmbeddingEngine(config)
                    engine.initialize()
                    embeddingEngine = engine
                    Log.d(TAG, "LiteRT-LM EmbeddingEngine initialized successfully.")
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to initialize LiteRT-LM EmbeddingEngine", e)
                }
            }
        }
    }

    /**
     * Throws on any failure (model unavailable, inference error, empty result, dimension mismatch)
     * instead of returning a silent zero-vector that would corrupt ObjectBox retrieval.
     */
    suspend fun generateEmbedding(text: String, isQuery: Boolean = false): FloatArray = withContext(Dispatchers.IO) {
        initEmbeddingContext()

        synchronized(this@DaexEmbedder) {
            val engine = checkNotNull(embeddingEngine) {
                "Embedding model is not available (not downloaded or failed to init)."
            }

            val formatted = if (isQuery) {
                "task: search result | query: $text"
            } else {
                "title: none | text: $text"
            }
            val options = EmbeddingOptions(
                normalize = true,
                insertSpecialTokens = true,
                outputSize = EMBEDDING_DIM
            )
            val response = engine.computeEmbedding(listOf(InputData.Text(formatted)), options)
            val vector = response.embedding
            check(vector.size == EMBEDDING_DIM) {
                "Expected $EMBEDDING_DIM-dim embedding, got ${vector.size}"
            }

            var sumSq = 0.0f
            for (v in vector) sumSq += v * v
            val norm = sqrt(sumSq)
            if (BuildConfig.DEBUG) {
                val snippet = text.take(PREVIEW_CHARS).replace("\n", " ")
                Log.d(TAG, "Embedded '$snippet' (query=$isQuery) norm=$norm size=${vector.size}")
            }
            if (norm > NORM_EPS) {
                for (i in vector.indices) vector[i] /= norm
            }
            vector
        }
    }

    fun close() {
        synchronized(this) {
            runCatching {
                embeddingEngine?.close()
                Unit
            }.getOrElse {}
            embeddingEngine = null
        }
    }

    companion object {
        private const val PREVIEW_CHARS = 30
    }
}
