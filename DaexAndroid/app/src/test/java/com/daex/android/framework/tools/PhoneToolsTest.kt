package com.daex.android.framework.tools

import com.daex.android.framework.cards.ActionCard
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class PhoneToolsTest {

    private val ran = mutableListOf<String>()
    private val statuses = mutableListOf<String?>()
    private fun runner(result: () -> ToolResult = { ToolResult("ok") }) =
        PhoneToolRunner(ToolRegistry.ALL, { statuses += it }) { name, _ ->
            ran += name
            result()
        }

    private fun json(text: String): JsonObject = JsonParser.parseString(text).asJsonObject

    // --- the list of tools

    @Test
    fun `the tools are ones the model can handle`() {
        val names = ToolRegistry.ALL.map { it.name }
        assertEquals(names.size, names.toSet().size)
        // Collides with Gemma's own syntax: every use failed to parse.
        assertFalse("call" in names)
        // 30 tools set off actions in plain conversation; 14 didn't. Measure before raising this.
        assertTrue(names.size <= 14)
    }

    @Test
    fun `a choice saved for the old tools carries over without turning new ones on`() {
        val everythingOn = ToolRegistry.migrateDisabled(emptySet())
        assertEquals(setOf("get_weather"), everythingOn)
        val someOff = ToolRegistry.migrateDisabled(setOf("launchApp", "recallMemory", "runIntent"))
        assertEquals(setOf("open_app", "search_past_chats", "get_weather"), someOff)
    }

    // --- running them

    @Test
    fun `the same call twice in a turn runs once`() = runBlocking {
        val runner = runner { ToolResult.done("Timer set.") }
        assertFalse(runner.hasRun)
        repeat(2) { assertEquals("Timer set.", runner.run("set_timer", json("""{"length":"5 minutes"}""")).reply) }
        runner.run("set_timer", json("""{"length":"6 minutes"}"""))
        assertEquals(2, ran.size)
        assertTrue(runner.hasRun)
        assertEquals(listOf("setting a timer...", null), statuses.take(2))
    }

    @Test
    fun `what goes wrong is told to the model, not thrown`() = runBlocking {
        val runner = runner { error("no signal") }
        assertTrue(runner.run("set_timer", json("""{"length":"5 minutes"}""")).text.contains("no signal"))
        assertNull(statuses.last())
        assertTrue(runner.has("set_timer") && !runner.has("calculate"))
        assertTrue(runner.run("calculate", json("{}")).text.contains("no tool called calculate"))
        assertTrue(runner.run("send_message", json("""{"who":"Sam"}""")).text.contains("needs text"))
        assertTrue(runner.run("set_timer", "not json").contains("not a JSON object"))
        assertEquals(1, ran.size)
    }

    @Test
    fun `arguments are read leniently`() {
        val args = ToolArgs(json("""{"a":12,"b":"12.5 minutes","c":null,"d":" x "}"""))
        assertEquals(12.0, args.number("a")!!, 0.0)
        assertEquals(12.5, args.number("b")!!, 0.0)
        assertNull(args.number("c"))
        assertEquals("x", args.text("d"))
        assertEquals("", args.text("missing"))
    }

    // --- times

    @Test
    fun `times are read the ways a model writes them`() {
        assertEquals(LocalTime.of(19, 15), ToolTimes.time("19:15"))
        assertEquals(LocalTime.of(19, 15), ToolTimes.time("7:15 PM"))
        assertEquals(LocalTime.of(7, 0), ToolTimes.time("7am"))
        assertEquals(LocalTime.of(0, 5), ToolTimes.time("12:05 a.m."))
        listOf("7", "25:00", "noonish", "10:75").forEach { assertNull(it, ToolTimes.time(it)) }
        assertEquals(LocalDateTime.of(2026, 12, 22, 14, 0), ToolTimes.dateTime("2026-12-22T14:00"))
        assertEquals(LocalDateTime.of(2026, 12, 22, 14, 0), ToolTimes.dateTime("2026-12-22 14:00:00"))
        assertNull(ToolTimes.dateTime("December 22"))
    }

    @Test
    fun `days are counted from today`() {
        val saturday = LocalDate.of(2026, 12, 19)
        assertEquals(0, ToolTimes.daysAhead("", saturday))
        assertEquals(0, ToolTimes.daysAhead("this week", saturday))
        assertEquals(0, ToolTimes.daysAhead("week", saturday))
        assertEquals(1, ToolTimes.daysAhead("Tomorrow", saturday))
        assertEquals(6, ToolTimes.daysAhead("this Friday", saturday))
        assertEquals(0, ToolTimes.daysAhead("saturday", saturday))
        assertEquals(3, ToolTimes.daysAhead("2026-12-22", saturday))
        assertNull(ToolTimes.daysAhead("someday", saturday))
        assertEquals("1 hour 30 minutes", ToolTimes.sayLength(5_400))
        assertEquals("45 seconds", ToolTimes.sayLength(45))
    }

    @Test
    fun `timer lengths keep their unit`() {
        val lengths = mapOf(
            "90 seconds" to 90, "12 minutes" to 720, "12" to 720, "1 hour 30 minutes" to 5_400, "1h30m" to 5_400,
            "1.5 hours" to 5_400, "half an hour" to 1_800, "an hour and a half" to 5_400, "10-minute" to 600,
            "five minutes" to 300, "twenty-five minutes" to 1_500, "two and a half minutes" to 150,
            "quarter of an hour" to 900, "a couple minutes" to 120, "05:00" to 300, "1:30" to 90,
            "01:30:00" to 5_400, "PT5M" to 300, "PT1H30M15S" to 5_415
        )
        lengths.forEach { (text, seconds) -> assertEquals(text, seconds, ToolTimes.length(text)) }
        assertNull(ToolTimes.length("a while"))
    }

    @Test
    fun `timer argument aliases are normalized before running`() = runBlocking {
        val seen = mutableListOf<String>()
        val runner = PhoneToolRunner(ToolRegistry.ALL) { _, args ->
            seen += args.text("length")
            ToolResult.done("ok")
        }
        runner.run("set_timer", json("""{"duration":"5 minutes"}"""))
        runner.run("set_timer", json("""{"minutes":10}"""))
        runner.run("set_timer", json("""{"hours":1,"minutes":30}"""))
        runner.run("set_timer", json("""{"duration_seconds":90}"""))
        assertEquals(listOf("5 minutes", "10 minutes", "1 hours 30 minutes", "90 seconds"), seen)
    }

    @Test
    fun `past chats are for questions about the past`() {
        listOf(
            "What was that book I told you about last week?",
            "what did I say my wifi password was?",
            "Do you remember my dentist?"
        ).forEach { assertTrue(it, ToolRegistry.mayBeAboutThePast(it)) }
        listOf("I can't sleep. Any tips?", "How long do I boil an egg?", "My sister called me yesterday")
            .forEach { assertFalse(it, ToolRegistry.mayBeAboutThePast(it)) }
    }

    @Test
    fun `an unasked timer and a message to nobody are caught`() {
        assertTrue(ToolRegistry.asksForTheClock("remind me in half an hour"))
        assertTrue(ToolRegistry.asksForTheClock("Wake me at five"))
        assertFalse(ToolRegistry.asksForTheClock("How long do I boil an egg?"))
        listOf("user", "the user", "[Teacher's Email Address]").forEach { assertTrue(it, Contacts.isNobody(it)) }
        listOf("Mom", "Usher", "310-555-0142", "").forEach { assertFalse(it, Contacts.isNobody(it)) }
    }

    @Test
    fun `open_app is only offered when the user asks to open an app`() {
        listOf(
            "open Chrome",
            "launch Spotify",
            "Switch to Maps",
            "pull up Slack"
        ).forEach { assertTrue(it, ToolRegistry.asksToOpenApp(it)) }
        listOf(
            "what am I looking at",
            "what breed is this dog?",
            "describe this image",
            "what app is on my screen?"
        ).forEach { assertFalse(it, ToolRegistry.asksToOpenApp(it)) }
    }

    @Test
    fun `tonight is in the evening`() {
        assertEquals(LocalTime.of(21, 45), ToolTimes.evening(LocalTime.of(9, 45)))
        assertEquals(LocalTime.of(19, 15), ToolTimes.evening(LocalTime.of(19, 15)))
        assertTrue(ToolRegistry.isForTonight("alarm at 9:45 tonight please"))
        assertFalse(ToolRegistry.isForTonight("I'm tired tonight, wake me at 7 tomorrow"))
    }

    // --- contacts

    private fun people(found: Contacts.Found) = (found as Contacts.Found.People).entries.map { it.address }

    @Test
    fun `an exact contact wins, and several people are offered`() {
        val mom =
            listOf(Contacts.Entry("Mom", "310-1"), Contacts.Entry("Mom", "(310) 1"), Contacts.Entry("Mom", "3102"))
        val one = Contacts.pick("mom", listOf(Contacts.Entry("Mom's work", "9")) + mom, "phone number")
        assertEquals(listOf("310-1", "3102"), people(one))
        assertTrue((one as Contacts.Found.People).isOnePerson)

        val sams = listOf("Sam Lee" to "2", "Sam Lee" to "3", "Sam Ortiz" to "4")
            .map { Contacts.Entry(it.first, it.second) }
        val several = Contacts.pick("Sam", sams, "phone number")
        assertEquals(listOf("2", "4"), people(several))
        assertFalse((several as Contacts.Found.People).isOnePerson)

        assertTrue(Contacts.pick("Zed", emptyList(), "phone number") is Contacts.Found.Problem)
        assertTrue(Contacts.isPhoneNumber("310-555-0142"))
        assertFalse(Contacts.isPhoneNumber("Sam 2"))
    }

    @Test
    fun `a card ends the turn and is kept for the reply`() = runBlocking {
        val card = ActionCard("1", ActionCard.Kind.CALL, "Mom")
        val runner = runner { ToolResult.confirm(card) }
        val result = runner.run("phone_call", json("""{"who":"Mom"}"""))
        assertTrue(result.endsTurn)
        assertTrue(result.text.contains("NOT done"))
        // Asked twice, shown once.
        runner.run("phone_call", json("""{"who":"Mom"}"""))
        assertEquals(listOf(card), runner.cards)
    }

    // --- weather

    @Test
    fun `a forecast becomes a sentence`() {
        val answer = json(
            """{"current":{"temperature_2m":30.6,"weather_code":3},"daily":{"time":["2026-12-19","2026-12-20"],
            "weather_code":[71,0],"temperature_2m_max":[33.2,40.1],"temperature_2m_min":[20.4,25.0],
            "precipitation_probability_max":[60,null]}}"""
        )
        assertEquals(
            "Chicago, Illinois, Saturday, Dec 19: now 31°F and cloudy; snow, 20 to 33°F, 60% chance of rain or snow.",
            Weather.describe("Chicago, Illinois", Weather.read(answer, 0), "°F")
        )
        assertEquals(
            "Here, Sunday, Dec 20: clear, 25 to 40°C, 0% chance of rain or snow.",
            Weather.describe("Here", Weather.read(answer, 1), "°C")
        )
    }
}
