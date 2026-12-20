package com.daex.android.framework.turn

import com.daex.android.framework.tools.PhoneToolRunner
import com.daex.android.framework.tools.ToolRegistry
import com.daex.android.framework.tools.ToolResult
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TurnLoopTest {

    /** Answers from a script, and keeps what each call was sent. */
    private class Scripted(vararg replies: ChatReply) : ChatModel {
        private val queue = ArrayDeque(replies.toList())
        val sent = mutableListOf<ChatRequest>()

        override suspend fun complete(request: ChatRequest, sink: TurnSink): ChatReply {
            sent += request.copy(messages = request.messages.map { it.deepCopy() })
            val reply = queue.removeFirst()
            if (reply.reasoning.isNotEmpty()) sink.onThinking(reply.reasoning)
            if (reply.content.isNotEmpty()) sink.onText(reply.content)
            return reply
        }
    }

    private class Tools(private val output: (String) -> String = { "ok" }) : ToolRunner {
        val ran = mutableListOf<Pair<String, String>>()
        override fun schemas() = JsonArray().apply { add(JsonObject().apply { addProperty("type", "function") }) }
        override suspend fun run(name: String, arguments: String): String {
            ran += name to arguments
            return output(name)
        }
    }

    private class Collect : TurnSink {
        val text = StringBuilder()
        val thinking = StringBuilder()
        val tools = mutableListOf<String>()
        override fun onText(text: String) {
            this.text.append(text)
        }
        override fun onThinking(text: String) {
            thinking.append(text)
        }
        override fun onTool(name: String) {
            tools += name
        }
    }

    private val budget = TurnBudget(tokens = 16_000, replyTokens = 4_096)

    private fun call(name: String, id: String = "c1") = ToolCall(id, name, """{"x":1}""")

    @Test
    fun `a tool call runs, its result goes back, and the answer ends the turn`() = runBlocking {
        val model = Scripted(
            ChatReply("", reasoning = "need the time", toolCalls = listOf(call("get_device_time"))),
            ChatReply("It is noon.", finishReason = "stop")
        )
        val tools = Tools { "2026-12-16 12:00:00" }
        val sink = Collect()
        val result = TurnLoop(model, tools, budget).run("be brief", emptyList(), "what time is it?", sink)

        assertEquals(TurnResult("It is noon.", 2, done = true, reason = "answered"), result)
        assertEquals(listOf("get_device_time" to """{"x":1}"""), tools.ran)
        assertEquals(listOf("get_device_time"), sink.tools)
        assertEquals("need the time", sink.thinking.toString())
        val second = model.sent[1].messages
        assertEquals(listOf("system", "user", "assistant", "tool"), second.map { it.get("role").asString })
        assertEquals("c1", second[3].get("tool_call_id").asString)
        assertEquals("2026-12-16 12:00:00", second[3].get("content").asString)
        // The tool call is sent back as the model made it, with its reasoning.
        assertEquals("need the time", second[2].get("reasoning_content").asString)
        val sentCall = second[2].getAsJsonArray("tool_calls")[0].asJsonObject
        assertEquals("get_device_time", sentCall.getAsJsonObject("function").get("name").asString)
    }

    @Test
    fun `long tool output keeps its start and end`() {
        val output = "a".repeat(2_000) + "END"
        val cut = TurnLoop.truncate(output, 1_500)
        assertTrue(cut.startsWith("a".repeat(1_000)))
        assertTrue(cut.endsWith("END"))
        assertTrue(cut.contains("chars omitted"))
        assertEquals("short", TurnLoop.truncate("short", 1_500))
    }

    @Test
    fun `results two assistant turns old shrink to a stub`() = runBlocking {
        val big = "r".repeat(1_000)
        val model = Scripted(
            ChatReply("", toolCalls = listOf(call("one", "c1"))),
            ChatReply("", toolCalls = listOf(call("two", "c2"))),
            ChatReply("", toolCalls = listOf(call("three", "c3"))),
            ChatReply("done", finishReason = "stop")
        )
        TurnLoop(model, Tools { big }, budget).run("s", emptyList(), "q", Collect())
        val last = model.sent.last().messages.filter { it.get("role").asString == "tool" }
        assertTrue(last[0].get("content").asString.contains(TurnLoop.STUB_MARK))
        assertFalse(last[2].get("content").asString.contains(TurnLoop.STUB_MARK))
    }

    @Test
    fun `out of turns it asks for an answer without tools`() = runBlocking {
        val model = Scripted(
            ChatReply("", toolCalls = listOf(call("a"))),
            ChatReply("", toolCalls = listOf(call("b"))),
            ChatReply("From what I read: nothing certain.", finishReason = "stop")
        )
        val result = TurnLoop(model, Tools(), budget, maxTurns = 2).run("s", emptyList(), "q", Collect())
        assertEquals("max_turns", result.reason)
        assertEquals("From what I read: nothing certain.", result.text)
        assertEquals(0, model.sent.last().tools.size())
        assertEquals(TurnLoop.FINAL_ANSWER, model.sent.last().messages.last().get("content").asString)
    }

    @Test
    fun `a reply cut off by length runs none of its tool calls`() = runBlocking {
        val model = Scripted(ChatReply("half", toolCalls = listOf(call("a")), finishReason = "length"))
        val tools = Tools()
        val result = TurnLoop(model, tools, budget).run("s", emptyList(), "q", Collect())
        assertEquals("length", result.reason)
        assertTrue(tools.ran.isEmpty())
    }

    @Test
    fun `the budget follows the model's context, never past what fits beside the reply`() {
        assertEquals(TurnBudget(16_000, 4_096), TurnBudget.forContext(131_072))
        assertEquals(TurnBudget(5_888, 2_048), TurnBudget.forContext(8_192))
        assertEquals(TurnBudget(16_000, 4_096), TurnBudget.forContext(null))
        assertEquals(1_000, TurnBudget(4_000, 1_000).toolOutputChars)
        assertEquals(1_500, TurnBudget(16_000, 4_096).toolOutputChars)
    }

    @Test
    fun `the phone's own tools are offered in the OpenAI format and run by name`() = runBlocking {
        val runner = PhoneToolRunner(ToolRegistry.ALL) { name, args -> ToolResult("$name ${args.text("time")}") }
        val schema = runner.schemas().map { it.asJsonObject }
            .first { it.getAsJsonObject("function").get("name").asString == "set_alarm" }
        assertEquals("function", schema.get("type").asString)
        val parameters = schema.getAsJsonObject("function").getAsJsonObject("parameters")
        assertEquals("object", parameters.get("type").asString)
        assertEquals(listOf("time"), parameters.getAsJsonArray("required").map { it.asString })
        assertEquals("set_alarm 06:30", runner.run("set_alarm", """{"time":"06:30"}"""))
        assertTrue(runner.run("no_such_tool", "{}").contains("there is no tool called no_such_tool"))
    }
}
