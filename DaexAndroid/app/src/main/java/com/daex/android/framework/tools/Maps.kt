package com.daex.android.framework.tools

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.util.Log
import com.daex.android.framework.cards.Place
import com.daex.android.framework.cards.Route
import com.daex.android.framework.cards.RouteShape
import com.daex.android.framework.cards.Spot
import com.daex.android.framework.cards.Trip
import com.google.gson.JsonObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.LocalTime
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos

/**
 * Finds places and the way to them, for cards that answer in the chat.
 *
 * Names and addresses go to the phone's own geocoder (Google's, on most phones); what is nearby to
 * Photon, and routes to the OSRM server of FOSSGIS, both on OpenStreetMap data and free for modest
 * use: one request a second, no guarantees. They know no traffic and no public transport.
 */
class Maps(private val context: Context, private val web: WebJson = WebJson()) {

    /** `name` as the user said it, near `around` first: "Union Station" is the one in this city. */
    suspend fun find(name: String, around: Spot?): Place? {
        val wanted = Nearby.plain(name)
        // "the airport", "the nearest hospital"
        if (around != null && Nearby.tag(wanted) != null) return near(wanted, around).firstOrNull()
        val address = geocode(wanted, around)
        return when {
            address != null -> {
                val spot = Spot(title(address, wanted), address.latitude, address.longitude)
                Place(spot, shortened(address.getAddressLine(0).orEmpty(), spot.name), around?.distanceTo(spot) ?: 0.0)
            }
            // "Trader Joe's" has no address, but there may be one around. It has to have that name:
            // the moon is not Moon Canyon Park.
            around != null -> near(wanted, around).find { Nearby.isNamed(it.spot.name, wanted) }
            else -> null
        }
    }

    /** The closest first. */
    suspend fun near(what: String, around: Spot): List<Place> {
        val plain = Nearby.plain(what)
        val tag = Nearby.tag(plain)
        // The closest of a kind, or else a search by name that prefers what is around.
        val (path, wanted) = if (tag != null && tag != Nearby.AIRPORT) {
            "reverse" to ("radius" to "$RADIUS_KM")
        } else {
            "api/" to ("q" to plain)
        }
        val answer = web.get(
            "$PHOTON/$path",
            "lat" to rounded(around.latitude),
            "lon" to rounded(around.longitude),
            "limit" to "$ASKED",
            "osm_tag" to (tag ?: "!highway"),
            wanted
        )
        return Nearby.read(answer, around, plain)
    }

    /** Null when there is no such way, as across an ocean. */
    suspend fun trip(from: Spot, to: Spot, mode: String): Trip? {
        val server = SERVERS[mode] ?: return null
        return try {
            val answer = web.get(
                "$ROUTES/$server/route/v1/driving/" +
                    "${from.longitude},${from.latitude};${to.longitude},${to.latitude}",
                "overview" to "simplified",
                "geometries" to "geojson"
            )
            read(answer, LocalTime.now())
        } catch (e: IOException) {
            // OSRM answers "no route" with an error code as well.
            Log.w("Maps", "no route by $mode", e)
            null
        }
    }

    /** Looks up the way to travel that was picked, if that hasn't been done yet. */
    suspend fun withTrip(route: Route, mode: String): Route =
        if (mode in route.trips) {
            route
        } else {
            val trip = trip(route.from, route.to, mode)
            route.mergedWith(
                if (trip == null) route.copy(without = setOf(mode)) else route.copy(trips = mapOf(mode to trip))
            )
        }

    @Suppress("DEPRECATION") // the replacement needs Android 13
    private suspend fun geocode(name: String, around: Spot?): Address? = withContext(Dispatchers.IO) {
        if (!Geocoder.isPresent()) return@withContext null
        val geocoder = Geocoder(context, Locale.getDefault())
        try {
            val close = around?.let {
                val wide = BOX_DEGREES / cos(Math.toRadians(it.latitude)).coerceAtLeast(MIN_COS)
                geocoder.getFromLocationName(
                    name,
                    ASKED,
                    (it.latitude - BOX_DEGREES).coerceAtLeast(-POLE),
                    (it.longitude - wide).coerceAtLeast(-DATE_LINE),
                    (it.latitude + BOX_DEGREES).coerceAtMost(POLE),
                    (it.longitude + wide).coerceAtMost(DATE_LINE)
                )
            }.orEmpty()
            // A result named as asked beats a bare address of the same thing.
            close.find { it.featureName.equals(name, ignoreCase = true) } ?: close.firstOrNull()
                ?: geocoder.getFromLocationName(name, 1)?.firstOrNull()
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            Log.w("Maps", "geocoder unavailable", e)
            null
        }
    }

    companion object {
        // Run by volunteers; a published app with many users needs its own, or a paid one.
        private const val PHOTON = "https://photon.komoot.io"
        private const val ROUTES = "https://routing.openstreetmap.de"
        private val SERVERS = mapOf("driving" to "routed-car", "bicycling" to "routed-bike", "walking" to "routed-foot")
        private const val ASKED = 10
        private const val RADIUS_KM = 25
        private const val BOX_DEGREES = 0.7
        private const val MIN_COS = 0.1
        private const val POLE = 90.0
        private const val DATE_LINE = 180.0

        /** About 100 metres: enough to list what is close. */
        private fun rounded(degrees: Double) = String.format(Locale.US, "%.3f", degrees)

        fun read(answer: JsonObject, leaving: LocalTime): Trip? {
            val best = answer.getAsJsonArray("routes")?.firstOrNull()?.asJsonObject ?: return null
            val seconds = best.get("duration").asDouble.toInt()
            val way = best.getAsJsonObject("geometry")?.getAsJsonArray("coordinates")
                ?.map { it.asJsonArray }?.map { it[0].asDouble to it[1].asDouble }.orEmpty()
            return Trip(
                best.get("distance").asDouble,
                seconds,
                ToolTimes.say(leaving.plusSeconds(seconds.toLong())),
                RouteShape.of(way)
            )
        }

        /** The name the user gave, unless the geocoder knows it by a fuller one. */
        private fun title(address: Address, asked: String): String {
            val feature = address.featureName.orEmpty()
            return if (feature.length > asked.length && feature.any { it.isLetter() }) {
                feature
            } else {
                asked.split(' ').joinToString(" ") { word -> word.replaceFirstChar { it.uppercase() } }
            }
        }

        /** "Union Station, Los Angeles, CA 90012, USA" without what the title already says. */
        private fun shortened(address: String, title: String) =
            address.split(", ").filterNot { it.equals(title, ignoreCase = true) }.let { parts ->
                if (parts.size > 2) parts.dropLast(1) else parts
            }.joinToString(", ")
    }
}

/** What people ask for nearby, in OpenStreetMap's terms. */
object Nearby {
    const val AIRPORT = "aeroway:aerodrome"
    private const val SHOWN = 4
    private const val FAR_M = 80_000.0
    private const val SAME_M = 0.0005

    private val tags = mapOf(
        "amenity:fuel" to setOf("gas", "gas station", "petrol", "petrol station", "fuel"),
        "amenity:charging_station" to setOf("charging station", "ev charger", "charger"),
        "amenity:pharmacy" to setOf("pharmacy", "drugstore", "drug store", "chemist"),
        "amenity:hospital" to setOf("hospital", "emergency room", "er"),
        "amenity:cafe" to setOf("coffee", "coffee shop", "cafe", "café"),
        "amenity:restaurant" to setOf("restaurant", "food", "somewhere to eat", "place to eat"),
        "amenity:bar" to setOf("bar"),
        "amenity:bank" to setOf("bank"),
        "amenity:atm" to setOf("atm", "cash machine"),
        "amenity:parking" to setOf("parking", "parking lot"),
        "amenity:library" to setOf("library"),
        "amenity:post_office" to setOf("post office"),
        "shop:supermarket" to setOf("supermarket", "grocery store", "grocery", "groceries"),
        "shop:bakery" to setOf("bakery"),
        "leisure:park" to setOf("park"),
        "leisure:fitness_centre" to setOf("gym"),
        "tourism:hotel" to setOf("hotel"),
        AIRPORT to setOf("airport")
    )

    private val filler = Regex(
        "^(the |a |an |any |some |good |best |nearest |closest |nearby )+|( nearby| near me| around here| close by)+$"
    )

    /** "the nearest hospital" is about hospitals. */
    fun plain(what: String): String {
        val trimmed = what.trim()
        val kept = trimmed.lowercase().replace(filler, "")
        return if (kept.isEmpty() || kept.length == trimmed.length) trimmed else kept
    }

    fun tag(what: String): String? {
        val word = what.lowercase()
        val forms = setOf(word, word.removeSuffix("s"), word.removeSuffix(" places"), word.replace(Regex("ies$"), "y"))
        return tags.entries.find { (_, words) -> forms.any { it in words } }?.key
    }

    /** "Trader Joe's" is "Trader Joes", and "The Home Depot" is "home depot". */
    fun isNamed(name: String, wanted: String): Boolean {
        fun bare(text: String) = text.lowercase().removePrefix("the ").filter { it.isLetterOrDigit() }
        return bare(name) == bare(wanted)
    }

    /** Photon's answer, the closest first; `plain` names what has no name of its own. */
    fun read(answer: JsonObject, around: Spot, plain: String): List<Place> {
        val found = answer.getAsJsonArray("features").orEmpty().map { it.asJsonObject }.map { feature ->
            val about = feature.getAsJsonObject("properties")
            val at = feature.getAsJsonObject("geometry").getAsJsonArray("coordinates")
            val name = about.text("name").ifEmpty { plain.replaceFirstChar { it.uppercase() } }
            val spot = Spot(name, at[1].asDouble, at[0].asDouble)
            val street = joined(" ", about.text("housenumber"), about.text("street"))
            Place(spot, joined(", ", street, about.text("city")), around.distanceTo(spot))
        }.filter { it.meters < FAR_M }.sortedBy { it.meters }
        // One shop is often on the map twice, as its building and as a point.
        val distinct = found.filterIndexed { i, place ->
            found.take(i).none { earlier ->
                abs(earlier.spot.latitude - place.spot.latitude) < SAME_M &&
                    abs(earlier.spot.longitude - place.spot.longitude) < SAME_M
            }
        }
        // "The airport" is the big one, not the closest airfield.
        val ordered = if (plain == "airport") distinct.sortedBy { "International" !in it.spot.name } else distinct
        return ordered.take(SHOWN)
    }

    private fun joined(with: String, vararg parts: String) = parts.filter { it.isNotEmpty() }.joinToString(with)

    private fun com.google.gson.JsonArray?.orEmpty() = this ?: com.google.gson.JsonArray()
}
