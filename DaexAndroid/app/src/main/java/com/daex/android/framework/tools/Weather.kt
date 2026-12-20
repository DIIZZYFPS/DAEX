package com.daex.android.framework.tools

import com.daex.android.framework.cards.ActionCard
import com.daex.android.framework.cards.Forecast
import com.daex.android.framework.cards.Spot
import com.google.gson.JsonObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

/** Forecasts from open-meteo.com, which needs no key. It gets a place or a rounded position, nothing else. */
class Weather(private val whereabouts: Whereabouts, private val web: WebJson = WebJson()) {

    suspend fun forecast(place: String, day: String): ToolResult {
        val ahead = ToolTimes.daysAhead(day, LocalDate.now())
        val here = Whereabouts.isHere(place)
        return when {
            ahead == null -> ToolResult("error: day must be today, tomorrow or a weekday.")
            ahead !in 0 until DAYS -> ToolResult("The forecast only covers the next $DAYS days.")
            else -> {
                val spot = if (here) whereabouts.here(precise = false) else search(place)
                if (spot != null) {
                    val forecast = read(load(spot), ahead)
                    val name = if (here) "Your area" else spot.name
                    ToolResult.show(card(name, forecast), describe(name, forecast, unit()))
                } else if (here) {
                    ToolResult.ask("I can't tell where you are. Which city?")
                } else {
                    ToolResult.ask("I didn't find a place called $place. Which city is it near?")
                }
            }
        }
    }

    private fun card(name: String, forecast: Forecast) = ActionCard(
        UUID.randomUUID().toString(),
        ActionCard.Kind.WEATHER,
        name,
        state = ActionCard.State.SHOWN,
        outcome = describe(name, forecast, unit()),
        forecast = forecast
    )

    private suspend fun load(spot: Spot): JsonObject = web.get(
        "https://api.open-meteo.com/v1/forecast",
        "latitude" to rounded(spot.latitude).toString(),
        "longitude" to rounded(spot.longitude).toString(),
        "current" to "temperature_2m,weather_code",
        "daily" to "weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max",
        "temperature_unit" to if (fahrenheit()) "fahrenheit" else "celsius",
        "timezone" to "auto",
        "forecast_days" to DAYS.toString()
    )

    /** "Paris, Texas" is searched as "Paris", and the rest picks among the results. */
    private suspend fun search(place: String): Spot? {
        val rest = place.substringAfter(',', "").trim()
        val found = web.get(
            "https://geocoding-api.open-meteo.com/v1/search",
            "name" to place.substringBefore(',').trim(),
            "count" to "10"
        ).getAsJsonArray("results")?.map { it.asJsonObject }.orEmpty()
        val best = found.find { result ->
            rest.isNotEmpty() &&
                listOf("admin1", "country", "country_code").any { result.text(it).equals(rest, ignoreCase = true) }
        } ?: found.firstOrNull() ?: return null
        val name = listOf(best.text("name"), best.text("admin1"))
            .filter { it.isNotEmpty() }.distinct().joinToString(", ")
        return Spot(name, best.get("latitude").asDouble, best.get("longitude").asDouble)
    }

    companion object {
        private const val DAYS = 7
        private const val HUNDREDTHS = 100.0
        private val dayName = DateTimeFormatter.ofPattern("EEEE, MMM d", Locale.US)

        /** About a kilometre: enough for a forecast. */
        private fun rounded(degrees: Double) = (degrees * HUNDREDTHS).roundToInt() / HUNDREDTHS

        private fun fahrenheit() = Locale.getDefault().country in setOf("US", "LR", "BS", "BZ", "KY", "PW")

        private fun unit() = if (fahrenheit()) "°F" else "°C"

        /** An answer of open-meteo. */
        fun read(answer: JsonObject, asked: Int): Forecast {
            val daily = answer.getAsJsonObject("daily")
            fun at(key: String, day: Int) =
                daily.getAsJsonArray(key)?.get(day)?.takeIf { !it.isJsonNull }?.asDouble?.roundToInt()
            val current = answer.getAsJsonObject("current")
            val days = daily.getAsJsonArray("time").mapIndexed { i, date ->
                Forecast.Day(
                    name = LocalDate.parse(date.asString).format(dayName),
                    sky = sky(at("weather_code", i) ?: -1),
                    low = at("temperature_2m_min", i) ?: 0,
                    high = at("temperature_2m_max", i) ?: 0,
                    rain = at("precipitation_probability_max", i) ?: 0
                )
            }
            return Forecast(
                days = days,
                asked = asked,
                now = current?.get("temperature_2m")?.asDouble?.roundToInt(),
                nowSky = current?.get("weather_code")?.asInt?.let(::sky).orEmpty()
            )
        }

        /** One or two plain sentences, for the model. */
        fun describe(place: String, forecast: Forecast, unit: String): String {
            val day = forecast.days[forecast.asked]
            val now = forecast.now?.takeIf { forecast.asked == 0 }
                ?.let { "now $it$unit and ${forecast.nowSky}; " }.orEmpty()
            return "$place, ${day.name}: $now${day.sky}, ${day.low} to ${day.high}$unit, " +
                "${day.rain}% chance of rain or snow."
        }

        /** WMO weather codes. */
        @Suppress("MagicNumber", "CyclomaticComplexMethod")
        private fun sky(code: Int) = when (code) {
            0 -> "clear"
            1, 2 -> "partly cloudy"
            3 -> "cloudy"
            45, 48 -> "fog"
            in 51..57 -> "drizzle"
            in 61..67, in 80..82 -> "rain"
            in 71..77, 85, 86 -> "snow"
            in 95..99 -> "thunderstorms"
            else -> "unclear skies"
        }
    }
}
