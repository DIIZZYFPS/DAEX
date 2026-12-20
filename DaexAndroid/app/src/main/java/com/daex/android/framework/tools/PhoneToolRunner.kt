package com.daex.android.framework.tools

import android.util.Log
import com.daex.android.framework.cards.ActionCard
import com.daex.android.framework.turn.ToolRunner
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Runs the phone's tools by name, for either engine's loop. Nothing a tool does wrong reaches the
 * loop as an exception: the model is told, in words it can act on. One runner serves one turn.
 */
class PhoneToolRunner(
    val tools: List<PhoneTool>,
    private val onStatusUpdate: ((String?) -> Unit)? = null,
    private val execute: suspend (name: String, args: ToolArgs) -> ToolResult
) : ToolRunner {

    private val done = mutableMapOf<String, ToolResult>()

    /** Whether any tool has started: from then on, the turn can't be tried again from the top. */
    val hasRun: Boolean get() = done.isNotEmpty()

    /** The cards this turn's tools made, to be shown with the reply. */
    val cards: List<ActionCard> get() = done.values.mapNotNull { it.card }

    fun has(name: String): Boolean = tools.any { it.name == name }

    override fun schemas(): JsonArray = JsonArray().apply {
        tools.forEach { tool ->
            add(
                JsonObject().apply {
                    addProperty("type", "function")
                    add("function", tool.schema())
                }
            )
        }
    }

    override suspend fun run(name: String, arguments: String): String {
        val json = runCatching { JsonParser.parseString(arguments.ifBlank { "{}" }).asJsonObject }.getOrNull()
            ?: return "error: the arguments of $name were not a JSON object. Call it again."
        return run(name, json).text
    }

    @Suppress("ReturnCount")
    suspend fun run(name: String, arguments: JsonObject): ToolResult {
        val tool = tools.find { it.name == name }
            ?: return ToolResult(
                "error: there is no tool called $name. Answer without it, or use: ${tools.joinToString { it.name }}."
            )
        val args = ToolArgs(arguments)
        val missing = tool.params.filter { it.required && args.text(it.name).isEmpty() }
        if (missing.isNotEmpty()) {
            return ToolResult("error: $name needs ${missing.joinToString { it.name }}. Ask the user if you don't know.")
        }
        // A model that repeats itself doesn't start the same timer twice.
        val key = "$name $arguments"
        done[key]?.let { return it }
        done[key] = ToolResult("error: $name did not finish.")
        onStatusUpdate?.invoke(tool.status(args) + "...")
        val result = try {
            withContext(Dispatchers.IO) { execute(name, args) }
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            Log.w("PhoneToolRunner", "$name failed", e)
            ToolResult("error: $name failed: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            onStatusUpdate?.invoke(null)
        }
        done[key] = result
        return result
    }
}
