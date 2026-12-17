package com.daex.android.framework.remote

import com.daex.android.framework.Message
import com.daex.android.framework.turn.ChatRequest
import com.daex.android.framework.turn.TurnLoop
import com.daex.android.framework.turn.TurnSink
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OpenAiChatModelTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun base() = server.url("/v1").toString().trimEnd('/')

    private fun sse(vararg chunks: String) = MockResponse()
        .setHeader("Content-Type", "text/event-stream")
        .setBody(chunks.joinToString("") { "data: $it\n\n" } + "data: [DONE]\n\n")

    private class Collect : TurnSink {
        val text = StringBuilder()
        val thinking = StringBuilder()
        override fun onText(text: String) {
            this.text.append(text)
        }
        override fun onThinking(text: String) {
            thinking.append(text)
        }
        override fun onTool(name: String) = Unit
    }

    @Test
    fun `streamed thinking, text and a tool call in pieces come back whole`() = runBlocking {
        server.enqueue(
            sse(
                """{"choices":[{"delta":{"reasoning_content":"check "}}]}""",
                """{"choices":[{"delta":{"reasoning_content":"battery"}}]}""",
                """{"choices":[{"delta":{"content":"Let me look."}}]}""",
                """{"choices":[{"delta":{"tool_calls":[{"index":0,"id":"c_1",""" +
                    """"function":{"name":"get_battery","arguments":"{\"de"}}]}}]}""",
                """{"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"arguments":"tail\":true}"}}]}}]}""",
                """{"choices":[{"delta":{},"finish_reason":"tool_calls"}]}""",
                """{"choices":[],"usage":{"prompt_tokens":812},"timings":{"predicted_per_second":61.37}}"""
            )
        )
        val model = OpenAiChatModel(OkHttpClient(), base(), "qwen", Sampling(0.7f, 0.9f, 40, true))
        val sink = Collect()
        val tools = JsonArray().apply { add(JsonObject().apply { addProperty("type", "function") }) }
        val reply = model.complete(ChatRequest(listOf(TurnLoop.message("user", "battery?")), tools, 4_096), sink)

        assertEquals("Let me look.", reply.content)
        assertEquals("check battery", reply.reasoning)
        assertEquals("check battery", sink.thinking.toString())
        assertEquals("Let me look.", sink.text.toString())
        assertEquals(1, reply.toolCalls.size)
        assertEquals("c_1", reply.toolCalls[0].id)
        assertEquals("get_battery", reply.toolCalls[0].name)
        assertEquals("""{"detail":true}""", reply.toolCalls[0].arguments)
        assertEquals("tool_calls", reply.finishReason)
        assertEquals(812, reply.promptTokens)
        assertEquals(61.37, reply.tokensPerSecond!!, 0.001)

        val sent = server.takeRequest()
        assertEquals("/v1/chat/completions", sent.path)
        val body = JsonParser.parseString(sent.body.readUtf8()).asJsonObject
        assertEquals(true, body.get("stream").asBoolean)
        assertEquals("qwen", body.get("model").asString)
        assertEquals(4_096, body.get("max_tokens").asInt)
        assertEquals(1, body.getAsJsonArray("tools").size())
        assertEquals(true, body.getAsJsonObject("chat_template_kwargs").get("enable_thinking").asBoolean)
    }

    @Test
    fun `no tools means no tools field`() = runBlocking {
        server.enqueue(sse("""{"choices":[{"delta":{"content":"hi"},"finish_reason":"stop"}]}"""))
        val model = OpenAiChatModel(OkHttpClient(), base(), null, Sampling(0.3f, 1f, 40, false))
        val reply = model.complete(ChatRequest(listOf(TurnLoop.message("user", "x")), JsonArray(), 16), Collect())
        assertEquals("hi", reply.content)
        val body = JsonParser.parseString(server.takeRequest().body.readUtf8()).asJsonObject
        assertNull(body.get("tools"))
        assertNull(body.get("model"))
    }

    @Test
    fun `the endpoint comes from the Desk address, and history keeps its relative time`() {
        val expected = "http://daex.tail711cb2.ts.net:8080/v1"
        assertEquals(expected, RemoteDaexService.endpointFor("daex.tail711cb2.ts.net"))
        assertEquals(expected, RemoteDaexService.endpointFor("ws://daex.tail711cb2.ts.net:8795/v1/stream"))
        assertNull(RemoteDaexService.endpointFor(""))

        val now = 10_000_000L
        val earlier = Message("1", "user", "hello", timestamp = now - 5 * 60_000)
        val user = RemoteDaexService.chatMessage(earlier, false, now)!!
        assertEquals("user", user.get("role").asString)
        assertEquals("[5m ago] hello", user.get("content").asString)
        val model = RemoteDaexService.chatMessage(Message("2", "model", "hi", timestamp = now), true, now)!!
        assertEquals("assistant", model.get("role").asString)
        assertEquals("hi", model.get("content").asString)
        val log = Message("3", "system", "[SYSTEM_LOG]: x", timestamp = now)
        assertNull(RemoteDaexService.chatMessage(log, false, now))
    }

    @Test
    fun `the served model is read from either list format`() {
        val openAi = JsonParser.parseString("""{"data":[{"id":"qwen4-35b"}]}""").asJsonObject
        val llama = JsonParser.parseString("""{"models":[{"model":"/m/qwen.gguf"}]}""").asJsonObject
        assertEquals("qwen4-35b", RemoteDaexService.firstModel(openAi))
        assertEquals("/m/qwen.gguf", RemoteDaexService.firstModel(llama))
        assertTrue(RemoteDaexService.firstModel(JsonObject()) == null)
    }
}
