package com.daex.android.framework.remote

import com.daex.android.framework.turn.ToolRunner
import com.google.ai.edge.litertlm.ToolManager
import com.google.ai.edge.litertlm.ToolProvider
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The phone's own tools (the same ToolSets the on-device models use) for the turn loop. LiteRT's
 * ToolManager reads their annotations into schemas and runs them by name, so a remote model sees
 * exactly the tools, descriptions and permission prompts an on-device one does.
 */
class LiteRtToolRunner(providers: List<ToolProvider>) : ToolRunner {

    private val manager = ToolManager(providers)

    override fun schemas(): JsonArray = JsonArray().apply {
        manager.getToolsDescription().forEach { description ->
            val fn = description.asJsonObject.deepCopy()
            // A tool without arguments comes with no parameters; servers expect an object schema.
            val inner = fn.getAsJsonObject("function") ?: fn
            if (!inner.has("parameters")) {
                inner.add(
                    "parameters",
                    JsonObject().apply {
                        addProperty("type", "object")
                        add("properties", JsonObject())
                    }
                )
            }
            // OpenAI wraps each function; take LiteRT's either way.
            add(
                if (fn.has("function")) {
                    fn
                } else {
                    JsonObject().apply {
                        addProperty("type", "function")
                        add("function", fn)
                    }
                }
            )
        }
    }

    override suspend fun run(name: String, arguments: String): String = withContext(Dispatchers.IO) {
        runCatching {
            val args = JsonParser.parseString(arguments.ifBlank { "{}" }).asJsonObject
            val result = manager.execute(name, args)
            if (result.isJsonPrimitive) result.asString else result.toString()
        }.getOrElse { "error: ${it.message ?: it.javaClass.simpleName}" }
    }
}
