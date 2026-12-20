package com.daex.android.framework.tools

import com.daex.android.framework.cards.ActionCard
import com.daex.android.framework.cards.Lengths
import com.daex.android.framework.cards.Route
import com.daex.android.framework.cards.Spot
import com.daex.android.framework.cards.Trip
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

class MapsTest {
    private val here = Spot("here", 34.0537, -118.2428)
    private val getty = Spot("Getty Center", 34.0770, -118.4730)

    private fun json(text: String) = JsonParser.parseString(text).asJsonObject

    @Test
    fun `a route says how far, how long and when one arrives`() {
        val answer = json("""{"code":"Ok","routes":[{"duration":1514.8,"distance":30373.3}]}""")
        val trip = Maps.read(answer, LocalTime.of(16, 55))!!
        assertEquals("19 mi", Lengths.distance(trip.meters, miles = true))
        assertEquals("30 km", Lengths.distance(trip.meters, miles = false))
        assertEquals("25 min", Lengths.time(trip.seconds))
        assertEquals("5:20 PM", trip.arrival.replace('\u202f', ' '))
        assertNull(Maps.read(json("""{"code":"NoRoute"}"""), LocalTime.NOON))
    }

    @Test
    fun `lengths are written the way people say them`() {
        assertEquals("300 ft", Lengths.distance(91.0, miles = true))
        assertEquals("0.4 mi", Lengths.distance(640.0, miles = true))
        assertEquals("60 m", Lengths.distance(61.0, miles = false))
        assertEquals("1 min", Lengths.time(5))
        assertEquals("2 h", Lengths.time(7200))
        assertEquals("5 h 12 min", Lengths.time(18_732))
    }

    @Test
    fun `what people ask for nearby is understood`() {
        assertEquals("hospital", Nearby.plain("the nearest hospital"))
        assertEquals("ramen", Nearby.plain("good ramen near me"))
        assertEquals("Getty Center", Nearby.plain("Getty Center"))
        assertEquals("amenity:fuel", Nearby.tag("gas stations"))
        assertEquals("amenity:pharmacy", Nearby.tag("Pharmacies"))
        assertNull(Nearby.tag("ramen"))
    }

    @Test
    fun `the model's words for here are not looked up`() {
        listOf("", "now", "here", "my location", "current_location", "my current location", "User's location")
            .forEach { assertTrue(it, Whereabouts.isHere(it)) }
        listOf("Pasadena", "Homer", "Location Street").forEach { assertFalse(it, Whereabouts.isHere(it)) }
    }

    @Test
    fun `a bare weather is said in full`() {
        assertEquals("What's the weather here?", ToolRegistry.inFull("weather?"))
        assertEquals("What's the forecast here tomorrow?", ToolRegistry.inFull("Forecast tomorrow"))
        assertEquals("What's the weather here?", ToolRegistry.inFull("What's the weather like?"))
        assertEquals("What's the weather here today?", ToolRegistry.inFull("how is the weather today"))
        assertEquals("What's the weather in Rome?", ToolRegistry.inFull("What's the weather in Rome?"))
        assertEquals("weather in Rome", ToolRegistry.inFull("weather in Rome"))
        assertTrue(ToolRegistry.asksForAText("Write a short thank-you note to my teacher"))
        assertFalse(ToolRegistry.asksForAText("My boss emailed me. Should I reply?"))
    }

    @Test
    fun `a place has to have the name that was asked for`() {
        assertTrue(Nearby.isNamed("Trader Joe's", "trader joes"))
        assertTrue(Nearby.isNamed("The Home Depot", "Home Depot"))
        assertFalse(Nearby.isNamed("Moon Canyon Park", "moon"))
    }

    @Test
    fun `places come closest first, once each, and not from another state`() {
        fun place(name: String, lon: Double, lat: Double) =
            """{"properties":{"name":"$name","city":"Los Angeles"},"geometry":{"coordinates":[$lon,$lat]}}"""
        val answer = json(
            """{"features":[${place("Far", -118.30, 34.10)},${place("Near", -118.2430, 34.0540)},
            ${place("Near", -118.2431, 34.0541)},${place("Fordyce", -92.41, 33.81)}]}"""
        )
        assertEquals(listOf("Near", "Far"), Nearby.read(answer, here, "ramen").map { it.spot.name })
    }

    @Test
    fun `an information card survives saving, and never expires or asks`() {
        val route = Route(here, getty, mapOf("driving" to Trip(30373.3, 1515, "5:20 PM")), setOf("walking"))
        val card = ActionCard(
            "1",
            ActionCard.Kind.DIRECTIONS,
            "Getty Center",
            state = ActionCard.State.SHOWN,
            outcome = "19 mi",
            route = route
        )
        val back = ActionCard.fromJson(ActionCard.toJson(listOf(card))).single()
        assertEquals(card, back)
        assertEquals(back, ActionCard.current(back, 0, Long.MAX_VALUE, wasReloaded = true))
        assertFalse(back.canAct)
        assertFalse(ToolResult.show(back, "19 mi").endsTurn)
        // Walking was looked up after all.
        val more = route.mergedWith(route.copy(trips = mapOf("walking" to Trip(1.0, 1, "")), without = emptySet()))
        assertEquals(setOf("driving", "walking"), more.trips.keys)
        assertTrue(more.without.isEmpty())
    }
}
