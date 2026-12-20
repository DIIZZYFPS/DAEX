package com.daex.android.framework.tools

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.Inet6Address
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/** Forecasts from open-meteo.com, which needs no key. It gets a place or a rounded position, nothing else. */
class Weather(
    private val context: Context,
    private val permissions: RuntimePermissions,
    private val http: OkHttpClient = OkHttpClient.Builder()
        // The service's IPv6 addresses don't answer on every network, and OkHttp 4 tries one
        // address at a time: IPv4 first, and no single address may use up the whole call.
        .dns(object : Dns {
            override fun lookup(hostname: String) = Dns.SYSTEM.lookup(hostname).sortedBy { it is Inet6Address }
        })
        .connectTimeout(CONNECT_SECONDS, TimeUnit.SECONDS)
        .callTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()
) {
    private data class Spot(val name: String, val latitude: Double, val longitude: Double)

    suspend fun forecast(place: String, day: String): ToolResult = withContext(Dispatchers.IO) {
        val ahead = ToolTimes.daysAhead(day, LocalDate.now())
        val here = place.lowercase() in HERE
        when {
            ahead == null -> ToolResult("error: day must be today, tomorrow or a weekday.")
            ahead !in 0 until DAYS -> ToolResult("The forecast only covers the next $DAYS days.")
            else -> {
                val spot = if (here) position() else search(place)
                if (spot != null) {
                    ToolResult(describe(spot.name, load(spot), ahead, fahrenheit()))
                } else if (here) {
                    ToolResult.ask("I can't tell where you are. Which city?")
                } else {
                    ToolResult.ask("I didn't find a place called $place. Which city is it near?")
                }
            }
        }
    }

    private fun load(spot: Spot): JsonObject = get(
        "https://api.open-meteo.com/v1/forecast",
        "latitude" to spot.latitude.toString(),
        "longitude" to spot.longitude.toString(),
        "current" to "temperature_2m,weather_code",
        "daily" to "weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max",
        "temperature_unit" to if (fahrenheit()) "fahrenheit" else "celsius",
        "timezone" to "auto",
        "forecast_days" to DAYS.toString()
    )

    /** "Paris, Texas" is searched as "Paris", and the rest picks among the results. */
    private fun search(place: String): Spot? {
        val rest = place.substringAfter(',', "").trim()
        val found = get(
            "https://geocoding-api.open-meteo.com/v1/search",
            "name" to place.substringBefore(',').trim(),
            "count" to "10"
        )
            .getAsJsonArray("results")?.map { it.asJsonObject }.orEmpty()
        val best = found.find { result ->
            rest.isNotEmpty() &&
                listOf("admin1", "country", "country_code").any { result.text(it).equals(rest, ignoreCase = true) }
        } ?: found.firstOrNull() ?: return null
        val name = listOf(
            best.text("name"),
            best.text("admin1")
        ).filter { it.isNotEmpty() }.distinct().joinToString(", ")
        return Spot(name, best.get("latitude").asDouble, best.get("longitude").asDouble)
    }

    @SuppressLint("MissingPermission") // RuntimePermissions checks it
    @Suppress("ReturnCount")
    private suspend fun position(): Spot? {
        if (!permissions.has(Manifest.permission.ACCESS_COARSE_LOCATION)) return null
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val known = manager.getProviders(true).mapNotNull { manager.getLastKnownLocation(it) }.maxByOrNull { it.time }
        val location = known ?: withTimeoutOrNull(LOCATE_MS) { locate(manager) } ?: return null
        return Spot("Here", rounded(location.latitude), rounded(location.longitude))
    }

    @SuppressLint("MissingPermission")
    @Suppress("ReturnCount")
    private suspend fun locate(manager: LocationManager): Location? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        if (!manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) return null
        return suspendCancellableCoroutine { waiting ->
            val signal = CancellationSignal()
            waiting.invokeOnCancellation { signal.cancel() }
            manager.getCurrentLocation(
                LocationManager.NETWORK_PROVIDER,
                signal,
                context.mainExecutor
            ) { waiting.resume(it) }
        }
    }

    private fun get(url: String, vararg query: Pair<String, String>): JsonObject {
        val full = url.toHttpUrl().newBuilder().apply { query.forEach { (k, v) -> addQueryParameter(k, v) } }.build()
        http.newCall(Request.Builder().url(full).build()).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IOException("the weather service answered ${response.code}")
            return JsonParser.parseString(body).asJsonObject
        }
    }

    companion object {
        private const val CONNECT_SECONDS = 4L
        private const val TIMEOUT_SECONDS = 10L
        private const val LOCATE_MS = 5_000L
        private const val DAYS = 7
        private const val HUNDREDTHS = 100.0
        private val HERE = setOf("", "here", "current location", "my location", "current_location")
        private val dayName = DateTimeFormatter.ofPattern("EEEE, MMM d", Locale.US)

        /** About a kilometre: enough for a forecast. */
        private fun rounded(degrees: Double) = (degrees * HUNDREDTHS).roundToInt() / HUNDREDTHS

        private fun fahrenheit() = Locale.getDefault().country in setOf("US", "LR", "BS", "BZ", "KY", "PW")

        private fun JsonObject.text(key: String) = get(key)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()

        /** One or two plain sentences from an answer of open-meteo. */
        fun describe(place: String, answer: JsonObject, ahead: Int, fahrenheit: Boolean): String {
            val unit = if (fahrenheit) "°F" else "°C"
            val daily = answer.getAsJsonObject("daily")
            fun at(
                key: String
            ) = daily.getAsJsonArray(key)?.get(ahead)?.takeIf { !it.isJsonNull }?.asDouble?.roundToInt()
            val date = LocalDate.parse(daily.getAsJsonArray("time").get(ahead).asString)
            val now = if (ahead == 0) {
                answer.getAsJsonObject("current")?.let { current ->
                    "now ${current.get(
                        "temperature_2m"
                    ).asDouble.roundToInt()}$unit and ${sky(current.get("weather_code").asInt)}; "
                }.orEmpty()
            } else {
                ""
            }
            return "$place, ${date.format(dayName)}: $now${sky(at("weather_code") ?: -1)}, " +
                "${at("temperature_2m_min")} to ${at("temperature_2m_max")}$unit, " +
                "${at("precipitation_probability_max") ?: 0}% chance of rain or snow."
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
