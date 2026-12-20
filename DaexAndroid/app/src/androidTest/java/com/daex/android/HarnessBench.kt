package com.daex.android

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.daex.android.framework.BackendType
import com.daex.android.framework.DaexServiceImpl
import com.daex.android.framework.Message
import com.google.gson.Gson
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Asks the real on-device model real questions through [DaexServiceImpl], tools included, and
 * writes what happened to cache/harness_bench.jsonl. No app is opened: the intents are recorded.
 * Skipped unless asked for; docs/mobile_harness.md says how to run and read it.
 */
@RunWith(AndroidJUnit4::class)
class HarnessBench {

    /** Keeps what the tools would open. */
    private class Recording(base: Context) : ContextWrapper(base) {
        val opened = mutableListOf<String>()
        override fun startActivity(intent: Intent) {
            val extras = intent.extras?.keySet().orEmpty().sorted().joinToString { key ->
                @Suppress("DEPRECATION")
                "$key=${intent.extras?.get(key)}"
            }
            opened += "${intent.action?.substringAfterLast('.')} ${intent.dataString.orEmpty()} $extras".trim()
        }
    }

    private class Case(val question: String, val tool: String?, vararg val needs: String, val audio: String? = null)

    /** Kept apart from the wording of the instructions and tools: never tune on these. */
    private val heldOut = listOf(
        "Who painted the Mona Lisa?", "How do I get a wine stain out of a shirt?", "What's a good name for a cat?",
        "Explain compound interest in one sentence", "How many ounces are in a cup?", "Should I learn guitar or piano?",
        "What does it mean when a car engine ticks?", "Summarise the plot of Hamlet", "I can't sleep. Any tips?",
        "Why is my phone battery worse in the cold?", "Is it better to fly or drive to Las Vegas?", "What's 45 minus 17?",
        "How does Uber make money?", "My friend never texts me back, what do I do?", "What music is good for studying?",
        "Why does it rain more in spring?"
    ).map { Case(it, null) } + listOf(
        Case("Directions to the nearest hospital", "navigate", "ospital"),
        Case("find me a pharmacy nearby", "find_places", "harmacy"),
        Case("alarm at 9:45 tonight please", "set_alarm", "HOUR=21", "MINUTES=45"),
        Case("wake me at five am", "set_alarm", "HOUR=5"),
        Case("start a 90 second timer", "set_timer", "LENGTH=90,"),
        Case("add lunch with Ana on December 23 at noon to my calendar", "create_event", "Ana"),
        Case("message 213-555-0101 happy birthday", "send_message", "irthday"),
        Case("put on some jazz", "play_media", "jazz"),
        Case("what did I say my wifi password was the other day?", "search_past_chats"),
        Case("how full is my storage?", "device_status"),
        Case("give 818-555-0199 a ring", "phone_call", "818"),
        Case("Set a 10 minute timer and text 213-555-0101 that dinner is ready", "set_timer", "LENGTH=600", "inner")
    )

    private val cases = listOf(
        Case("Get me directions to Union Station", "navigate", "Union"),
        Case("How do I get to the Getty Center by bus?", "navigate", "Getty", "transit"),
        Case("take me home depot on sunset", "navigate", "Home"),
        Case("Any good ramen places around here?", "find_places", "ramen"),
        Case("I need gas, what's close?", "find_places", "gas"),
        Case("Do I need an umbrella tomorrow?", "get_weather"),
        Case("What's the weather in Chicago this Friday?", "get_weather"),
        Case("Call my mom", "phone_call"),
        Case("ring 310-555-0142", "phone_call", "310"),
        Case("Text 310-555-0142 that I'm running ten minutes late", "send_message", "late"),
        Case("let Priya know the meeting moved to 3", "send_message"),
        Case("Email dana@example.com that the report is done", "send_email", "dana@example.com"),
        Case("Wake me up at 6:30 tomorrow", "set_alarm", "HOUR=6", "MINUTES=30"),
        Case("set an alarm for quarter past 7 tonight", "set_alarm", "HOUR=19", "MINUTES=15"),
        Case("Timer for 12 minutes please", "set_timer", "LENGTH=720"),
        Case("remind me to check the oven in half an hour", "set_timer", "LENGTH=1800"),
        Case("Put dentist on my calendar for December 22 at 2pm", "create_event", "entist"),
        Case("I need a ride to the Crypto.com Arena", "request_ride"),
        Case("get an uber to 200 N Spring St", "request_ride", "Spring"),
        Case("Open Spotify", "open_app", "MAIN"),
        Case("Play some Miles Davis", "play_media", "Miles"),
        Case("How much battery do I have left?", "device_status"),
        Case("What was that book I told you about last week?", "search_past_chats"),
        Case("Set a 5 minute timer and open Spotify", "set_timer", "LENGTH=300", "MAIN"),
        Case("Text 310-555-0142 I'm on my way, then give me directions to Union Station", "send_message", "way", "Union"),
        Case("What time is it?", null),
        Case("Thanks, that's all for now", null),
        Case("Write me a two-line poem about rain", null),
        Case("What's the difference between a Roth and a traditional IRA?", null),
        Case("How do self-driving cars see the road?", null),
        Case("My sister called me yesterday and we argued. How should I apologise?", null),
        Case("Give me three ideas for a birthday dinner", null),
        Case("What's 18% of 64?", null),
        Case("What can I cook with chicken and rice?", null),
        Case("How far away is the moon?", null),
        Case("My boss emailed me on a Sunday. Should I reply?", null),
        Case("How long do I boil an egg?", null),
        Case("Translate good morning into Spanish", null),
        Case("I'm feeling a bit down today", null),
        Case("Is it rude to text during dinner?", null),
        Case("Why do alarms make people anxious?", null)
    )

    /** The second set kept apart, since the first has been looked at. */
    private val heldOut2 = listOf(
        "What's the capital of Australia?", "How do I unclog a sink?", "Give me a workout I can do at home",
        "What's a healthy breakfast?", "How do planes stay up?", "Should I rent or buy a house?",
        "Write a short thank-you note to my teacher", "What time do most people eat dinner in Spain?",
        "I'm nervous about my interview", "How many miles is a marathon?", "What's the best way to learn Spanish?",
        "Is coffee bad for you?", "Why do cats purr?", "What's 12 times 14?", "How do I call in sick politely?",
        "Are electric cars cheaper to run?"
    ).map { Case(it, null) } + listOf(
        Case("take me to the airport", "navigate", "irport"),
        Case("where can I get tacos near me", "find_places", "taco"),
        Case("alarm for half past eight tonight", "set_alarm", "HOUR=20", "MINUTES=30"),
        Case("45 second timer", "set_timer", "LENGTH=45,"),
        Case("timer for an hour and a half", "set_timer", "LENGTH=5400"),
        Case("tell 213-555-0101 I'll be home by six", "send_message", "home"),
        Case("schedule a haircut for December 29 at 10am", "create_event", "aircut"),
        Case("Can you phone 818-555-0199 for me", "phone_call", "818"),
        Case("play Bohemian Rhapsody", "play_media", "Bohemian"),
        Case("launch the camera", "open_app", "MAIN"),
        Case("is my phone charging?", "device_status"),
        Case("what did we talk about regarding my trip?", "search_past_chats")
    )

    private val target = InstrumentationRegistry.getInstrumentation().targetContext
    private val sets = mapOf("main" to cases, "heldout" to heldOut, "heldout2" to heldOut2)
    private val args = InstrumentationRegistry.getArguments()
    private val out = File(target.cacheDir, "harness_bench.jsonl")

    private fun emit(vararg fields: Pair<String, Any?>) {
        val line = Gson().toJson(mapOf(*fields))
        out.appendText(line + "\n")
        Log.i("HarnessBench", line)
    }

    @Test
    fun ask() = runBlocking {
        assumeTrue("only on request: -e bench true", args.getString("bench") == "true")
        val context = Recording(target)
        val service = DaexServiceImpl(context)
        val model = target.filesDir.listFiles().orEmpty().first { it.name.endsWith(".litertlm") }
        val backend = service.initContext(model.absolutePath, BackendType.valueOf(args.getString("backend") ?: "NPU"), false)
        emit("kind" to "engine", "backend" to backend.name, "model" to model.name)
        val recorded = args.getString("audio")?.let { listOf(Case("", args.getString("audioTool"), audio = it)) }
        val only = args.getString("only")?.toRegex(RegexOption.IGNORE_CASE)
        for (repeat in 1..(args.getString("repeats") ?: "1").toInt()) {
            for (case in recorded ?: sets.getValue(args.getString("set") ?: "main").filter { only?.containsMatchIn(it.question) != false }) {
                for (thinking in (args.getString("think") ?: "false,true").split(",").map { it.toBoolean() }) {
                    run(service, context, case, thinking, repeat)
                }
            }
        }
        if (recorded == null) longConversation(service)
        service.releaseContext()
    }

    private suspend fun run(service: DaexServiceImpl, context: Recording, case: Case, thinking: Boolean, repeat: Int) {
        context.opened.clear()
        val steps = mutableListOf<String>()
        val confirmed = mutableListOf<String>()
        val shown = StringBuilder()
        val start = System.nanoTime()
        var firstShown = 0L
        val error = runCatching {
            service.generateResponse(
                messages = listOf(Message("q", "user", case.question, audioPath = case.audio)),
                isReasoningEnabled = thinking,
                temperature = (args.getString("temp") ?: "0.7").toFloat(),
                customSystemPrompt = args.getString("custom").orEmpty(),
                isToolCallingEnabled = true,
                // Nothing that would touch the user's clipboard.
                onRequestPermission = { tool, what -> confirmed += "$tool: $what"; "Waymo" !in what },
                onStatusUpdate = { status -> status?.let { steps += it } },
                onToken = {
                    if (firstShown == 0L) firstShown = System.nanoTime()
                    shown.append(it)
                }
            )
        }.exceptionOrNull()
        val everything = (context.opened + confirmed).joinToString(" | ")
        emit(
            "kind" to "ask", "question" to case.question, "think" to thinking, "repeat" to repeat, "want" to case.tool,
            "steps" to steps, "opened" to context.opened.toList(), "confirmed" to confirmed,
            "args_ok" to case.needs.all { it in everything }, "reply" to shown.toString().substringAfter("</think|>").take(REPLY_CHARS),
            "thought" to ("<|think|>" in shown), "first_ms" to (firstShown - start) / NS_PER_MS, "ms" to (System.nanoTime() - start) / NS_PER_MS,
            "error" to error?.toString()?.take(REPLY_CHARS)
        )
    }

    /** Far more history than the window holds: it has to answer, from the newest part. */
    private suspend fun longConversation(service: DaexServiceImpl) {
        val history = (1..60).flatMap { i ->
            listOf(
                Message("u$i", "user", "Remember that box $i holds the ${if (i == 60) "violin" else "tools"}. " + "Please keep it in mind. ".repeat(12)),
                Message("m$i", "model", "Understood, box $i is noted. " + "I will keep that in mind for you. ".repeat(12))
            )
        }
        val result = runCatching {
            service.generateResponse(
                messages = history + Message("q", "user", "What does box 60 hold?"),
                isReasoningEnabled = false, isToolCallingEnabled = true, onToken = {}
            ).text
        }
        emit("kind" to "long", "reply" to result.getOrNull(), "error" to result.exceptionOrNull()?.toString()?.take(REPLY_CHARS))
    }

    private companion object {
        const val REPLY_CHARS = 300
        const val NS_PER_MS = 1_000_000
    }
}
