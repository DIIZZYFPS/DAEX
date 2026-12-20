package com.daex.android.framework.cards

import androidx.annotation.Keep
import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// What the information cards show. Saved with the message by field name, like ActionCard.

@Keep
data class Spot(val name: String, val latitude: Double, val longitude: Double, val isRough: Boolean = false) {
    /** Metres in a straight line. */
    fun distanceTo(other: Spot): Double {
        val up = Math.toRadians(other.latitude - latitude)
        val across = Math.toRadians(other.longitude - longitude)
        val h = sin(up / 2).pow(2) +
            cos(Math.toRadians(latitude)) * cos(Math.toRadians(other.latitude)) * sin(across / 2).pow(2)
        return 2 * EARTH_M * asin(sqrt(h))
    }

    companion object {
        const val HERE = "here"
        private const val EARTH_M = 6_371_000.0
    }
}

@Keep
data class Trip(
    val meters: Double,
    val seconds: Int,
    /** When one gets there, leaving as it was asked. */
    val arrival: String,
    /** The way's shape, as x and y in turn; see [RouteShape]. */
    val path: List<Float>? = null
)

/**
 * From a to b. `trips` has the ways to travel looked up so far, by [ActionCard.Choice.value], and
 * `without` those that nothing was found for.
 */
@Keep
data class Route(
    val from: Spot,
    val to: Spot,
    val trips: Map<String, Trip> = emptyMap(),
    val without: Set<String> = emptySet()
) {
    fun mergedWith(other: Route) =
        copy(trips = trips + other.trips, without = without + other.without - trips.keys - other.trips.keys)
}

@Keep
data class Forecast(
    val days: List<Day>,
    /** The one asked about. */
    val asked: Int,
    val now: Int?,
    val nowSky: String
) {
    /** The sky the card is about: as it is now, or on the day asked for. */
    val headline: String get() = if (asked == 0 && now != null) nowSky else days[asked].sky

    @Keep
    data class Day(val name: String, val sky: String, val low: Int, val high: Int, val rain: Int)
}

@Keep
data class Place(
    val spot: Spot,
    val address: String,
    /** In a straight line. */
    val meters: Double
)

object Lengths {
    private const val MILE_M = 1609.344
    private const val KM_M = 1000.0
    private const val FOOT_M = 0.3048
    private const val SHORT_MILES = 0.1
    private const val WHOLE_FROM = 10
    private const val TENS = 10
    private const val MINUTE_S = 60
    private const val HOUR_MIN = 60

    private fun usesMiles() = Locale.getDefault().country in setOf("US", "GB", "LR", "MM")

    /** "0.4 mi", "27 mi", "300 ft"; or kilometres and metres. */
    fun distance(meters: Double, miles: Boolean = usesMiles()): String {
        val long = meters / if (miles) MILE_M else KM_M
        return when {
            long < SHORT_MILES && miles -> "${(meters / FOOT_M / TENS).roundToInt() * TENS} ft"
            long < SHORT_MILES -> "${(meters / TENS).roundToInt() * TENS} m"
            long < WHOLE_FROM -> String.format(Locale.US, "%.1f %s", long, if (miles) "mi" else "km")
            else -> String.format(Locale.US, "%,d %s", long.roundToInt(), if (miles) "mi" else "km")
        }
    }

    /** "1 min", "25 min", "1 h 5 min". */
    fun time(seconds: Int): String {
        val minutes = (seconds / MINUTE_S.toDouble()).roundToInt().coerceAtLeast(1)
        val hours = minutes / HOUR_MIN
        val rest = minutes % HOUR_MIN
        return when {
            hours == 0 -> "$rest min"
            rest == 0 -> "$hours h"
            else -> "$hours h $rest min"
        }
    }
}
