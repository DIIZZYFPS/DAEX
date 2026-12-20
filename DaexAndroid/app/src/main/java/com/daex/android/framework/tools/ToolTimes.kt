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
        val day = text.trim().lowercase().removePrefix("this ").removePrefix("next ").removePrefix("on ")
        return when {
            day.isEmpty() || day == "now" || day == "today" || day == "tonight" -> 0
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

    /** Seconds in "90 seconds", "1 hour 30 minutes", "1.5 h" or "half an hour"; a bare number is minutes. */
    fun length(text: String): Int? {
        val plain = text.lowercase().replace('-', ' ')
            .replace("half an hour", "30 minutes").replace("half a minute", "30 seconds")
            .replace(Regex("""(\d+|an?) hours? and a half"""), "$1 hour 30 minutes")
            .replace(Regex("""\ban?\b"""), "1")
        val parts = lengthPart.findAll(plain).toList()
        val seconds = parts.sumOf { part ->
            val unit = when (part.groupValues[2]) {
                "h" -> 3600
                "s" -> 1
                else -> 60
            }
            part.groupValues[1].toDouble() * unit
        }
        return seconds.toInt().takeIf { it > 0 }
    }

    /** "12 minutes", "1 hour 30 minutes", "45 seconds". */
    fun sayLength(seconds: Int): String {
        val units = listOf(seconds / 3600 to "hour", seconds % 3600 / 60 to "minute", seconds % 60 to "second")
        return units.filter { it.first > 0 }.joinToString(
            " "
        ) { (n, unit) -> if (n == 1) "$n $unit" else "$n ${unit}s" }
    }
}
