package com.daex.android.framework.tools

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** Reads the times and days a small model writes, and writes them for people. */
@Suppress("MagicNumber") // hours, minutes and seconds
object ToolTimes {
    private const val NOON = 12
    private const val LAST_HOUR = 23
    private const val LAST_MINUTE = 59
    private val clock = Regex("""(\d{1,2})(?:[:.](\d{2}))?(?::\d{2})?\s*([ap])?\.?(?:m\.?)?""", RegexOption.IGNORE_CASE)
    private val spoken = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
    private val spokenDay = DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.US)

    /** "19:15", "7:15 pm", "7pm". */
    @Suppress("ReturnCount")
    fun time(text: String): LocalTime? {
        val (hourText, minuteText, half) = clock.matchEntire(text.trim())?.destructured ?: return null
        if (minuteText.isEmpty() && half.isEmpty()) return null
        var hour = hourText.toInt()
        val minute = minuteText.ifEmpty { "0" }.toInt()
        when (half.lowercase()) {
            "p" -> if (hour < NOON) hour += NOON
            "a" -> if (hour == NOON) hour = 0
        }
        return if (hour > LAST_HOUR || minute > LAST_MINUTE) null else LocalTime.of(hour, minute)
    }

    /** "2026-12-22T14:00", with a space for the T or seconds too. */
    @Suppress("ReturnCount")
    fun dateTime(text: String): LocalDateTime? {
        val parts = text.trim().removeSuffix("Z").split('T', ' ', limit = 2)
        val date = runCatching { LocalDate.parse(parts[0]) }.getOrNull() ?: return null
        val time = time(parts.getOrNull(1) ?: return null) ?: return null
        return date.atTime(time)
    }

    /** Days from `today` to "today", "tomorrow", a weekday or a date; today if empty, null if neither. */
    fun daysAhead(text: String, today: LocalDate): Int? {
        val day = text.trim().lowercase()
            .removePrefix("this ")
            .removePrefix("the ")
            .removePrefix("next ")
            .removePrefix("on ")
        return when {
            day.isEmpty() || day == "now" || day == "today" || day == "tonight" ||
                day == "week" || day == "forecast" || day.endsWith("days") -> 0
            day == "tomorrow" -> 1
            else -> {
                val weekday = DayOfWeek.entries.find { day.length >= 3 && it.name.lowercase().startsWith(day) }
                val date = weekday?.let { today.with(TemporalAdjusters.nextOrSame(it)) }
                    ?: runCatching { LocalDate.parse(day) }.getOrNull()
                date?.let { ChronoUnit.DAYS.between(today, it).toInt() }
            }
        }
    }

    fun say(time: LocalTime): String = time.format(spoken)
    fun say(time: LocalDateTime): String = "${time.format(spokenDay)} at ${time.format(spoken)}"

    /** 09:45 as 21:45; midnight and what is already after noon stay. */
    fun evening(time: LocalTime): LocalTime = if (time.hour in 1..11) time.plusHours(12) else time

    private val lengthPart = Regex("""(\d+(?:\.\d+)?)\s*(h|m|s|$)""")
    private val colonLength = Regex("""\b(\d{1,2}):(\d{2})(?::(\d{2}))?\b""")
    private val isoDuration = Regex("""\bpt(?:(\d+(?:\.\d+)?)h)?(?:(\d+(?:\.\d+)?)m)?(?:(\d+(?:\.\d+)?)s)?\b""")
    private val wordNumbers = listOf(
        "ninety" to 90, "eighty" to 80, "seventy" to 70, "sixty" to 60, "fifty" to 50,
        "forty" to 40, "thirty" to 30, "twenty" to 20, "nineteen" to 19, "eighteen" to 18,
        "seventeen" to 17, "sixteen" to 16, "fifteen" to 15, "fourteen" to 14, "thirteen" to 13,
        "twelve" to 12, "eleven" to 11, "ten" to 10, "nine" to 9, "eight" to 8, "seven" to 7,
        "six" to 6, "five" to 5, "four" to 4, "three" to 3, "two" to 2, "one" to 1
    )
    private val wordNumberMap = wordNumbers.toMap()
    private val tensAndOnes = Regex(
        """\b(twenty|thirty|forty|fifty|sixty|seventy|eighty|ninety)\s+""" +
            """(one|two|three|four|five|six|seven|eight|nine)\b"""
    )

    /**
     * Seconds in "90 seconds", "1 hour 30 minutes", "five minutes", "05:00", "PT5M", "1.5 h",
     * "two and a half minutes" or "half an hour"; a bare number is minutes.
     */
    @Suppress("ReturnCount")
    fun length(text: String): Int? {
        val raw = text.trim().lowercase()
        if (raw.isEmpty()) return null
        parseStructuredLength(raw)?.let { return it }
        val plain = normalizeLengthText(raw)
        val seconds = lengthPart.findAll(plain).sumOf { part ->
            val unit = when (part.groupValues[2]) {
                "h" -> 3600
                "s" -> 1
                else -> 60
            }
            part.groupValues[1].toDouble() * unit
        }
        return seconds.toInt().takeIf { it > 0 }
    }

    /** Handles ISO-8601 ("PT5M", "PT1H30M15S") and colon ("05:00", "1:30:00") durations. */
    private fun parseStructuredLength(raw: String): Int? =
        isoDuration.find(raw)?.let { m ->
            val h = m.groupValues[1].toDoubleOrNull() ?: 0.0
            val min = m.groupValues[2].toDoubleOrNull() ?: 0.0
            val s = m.groupValues[3].toDoubleOrNull() ?: 0.0
            (h * 3600 + min * 60 + s).toInt().takeIf { it > 0 }
        } ?: colonLength.find(raw)?.let { m ->
            val a = m.groupValues[1].toInt()
            val b = m.groupValues[2].toInt()
            val c = m.groupValues[3].toIntOrNull()
            (if (c != null) a * 3600 + b * 60 + c else a * 60 + b).takeIf { it > 0 }
        }

    private fun normalizeLengthText(raw: String): String {
        var plain = raw.replace('-', ' ')
            .replace("three quarters of an hour", "45 minutes")
            .replace("quarter of an hour", "15 minutes")
            .replace("a quarter hour", "15 minutes")
            .replace("quarter hour", "15 minutes")
            .replace("half an hour", "30 minutes")
            .replace("half a minute", "30 seconds")
            .replace(Regex("""\ba couple(?: of)?\b"""), "2")
            .replace(Regex("""\ba few\b"""), "3")
        plain = tensAndOnes.replace(plain) { m ->
            ((wordNumberMap[m.groupValues[1]] ?: 0) + (wordNumberMap[m.groupValues[2]] ?: 0)).toString()
        }
        for ((word, value) in wordNumbers) {
            plain = plain.replace(Regex("""\b$word\b"""), value.toString())
        }
        return plain
            .replace(Regex("""(\d+|an?) hours? and a half"""), "$1 hour 30 minutes")
            .replace(Regex("""(\d+|an?) minutes? and a half"""), "$1 minute 30 seconds")
            .replace(Regex("""(\d+) and a half hours?"""), "$1 hour 30 minutes")
            .replace(Regex("""(\d+) and a half minutes?"""), "$1 minute 30 seconds")
            .replace(Regex("""\ban?\b"""), "1")
    }

    /** "12 minutes", "1 hour 30 minutes", "45 seconds". */
    fun sayLength(seconds: Int): String {
        val units = listOf(seconds / 3600 to "hour", seconds % 3600 / 60 to "minute", seconds % 60 to "second")
        return units.filter { it.first > 0 }.joinToString(
            " "
        ) { (n, unit) -> if (n == 1) "$n $unit" else "$n ${unit}s" }
    }
}
