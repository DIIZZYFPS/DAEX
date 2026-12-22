@file:Suppress("ArgumentListWrapping", "MaximumLineLength", "MaxLineLength") // the sample cards read better in rows

package com.daex.android.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.daex.android.framework.Message
import com.daex.android.framework.cards.ActionCard
import com.daex.android.framework.cards.ActionCard.Choice
import com.daex.android.framework.cards.ActionCard.Kind
import com.daex.android.framework.cards.ActionCard.State
import com.daex.android.framework.cards.Forecast
import com.daex.android.framework.cards.Place
import com.daex.android.framework.cards.Route
import com.daex.android.framework.cards.Spot
import com.daex.android.framework.cards.Trip
import com.daex.android.ui.theme.DaexAppTheme
import com.daex.android.ui.theme.DaexTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Draws the cards as they move, and saves the pictures to app/build/cards/<page>_<ms>.png. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CardGalleryTest(private val page: Int) {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val mom = listOf(Choice("mobile · 310-555-0142", "1", "Mom"), Choice("work · 310-555-0177", "2", "Mom"))
    private val sams = listOf(
        Choice("Sam Lee · 310-555-0101", "1", "Sam Lee"),
        Choice("Sam Ortiz · 213-555-0102", "2", "Sam Ortiz")
    )
    private val ways = listOf("drive" to "driving", "transit" to "transit", "walk" to "walking", "bike" to "bicycling")
        .map { (label, value) -> Choice(label, value) }
    private val rides = listOf(Choice("Waymo", "w"), Choice("Uber", "u"))

    private val bends = listOf(
        0f, 0f, .03f, .05f, .02f, .12f, .12f, .16f, .2f, .11f, .31f, .13f, .42f, .2f, .5f, .22f,
        .6f, .19f, .68f, .22f, .77f, .2f, .84f, .24f, .86f, .14f, .93f, .06f, .98f, .05f, 1f, 0f
    )
    private val getty = Route(
        Spot("here", 34.0537, -118.2428),
        Spot("Getty Center", 34.0770, -118.4730),
        mapOf("driving" to Trip(30373.3, 1515, "5:20 PM", bends))
    )
    private val forecast = Forecast(
        listOf("Saturday" to "cloudy", "Sunday" to "rain", "Monday" to "partly cloudy", "Tuesday" to "clear")
            .mapIndexed { i, (day, sky) -> Forecast.Day(day, sky, 48 + i, 63 + i, if (i == 1) 80 else 5) },
        asked = 0, now = 58, nowSky = "cloudy"
    )

    private val pages = listOf(
        listOf(
            ActionCard("1", Kind.CALL, "Mom", choices = mom),
            ActionCard("2", Kind.TEXT, "Which Sam?", choices = sams, choice = -1, text = "Running ten minutes late"),
        ),
        listOf(
            ActionCard("4", Kind.RIDE, "Crypto.com Arena", choices = rides, choice = -1),
            ActionCard("5", Kind.EVENT, "Dentist", "Tuesday, December 22 at 2:00 PM"),
            ActionCard("13", Kind.TIMER, "12 minutes", "check the oven", value = "720"),
        ),
        listOf(
            ActionCard("6", Kind.CALL, "Mom", choices = mom.take(1), state = State.DONE, outcome = "Started a call to Mom."),
            ActionCard(
                "7", Kind.TEXT, "Mom", choices = mom.take(1), text = "On my way", state = State.FAILED,
                outcome = "The text to Mom wasn't sent. Check your signal and try again."
            ),
            ActionCard("8", Kind.APP, "Spotify", state = State.EXPIRED),
        ),
        listOf(
            ActionCard(
                "9", Kind.DIRECTIONS, "Getty Center", "1200 Getty Center Dr, Los Angeles, CA 90049", ways,
                state = State.SHOWN, route = getty
            ),
            ActionCard(
                "10", Kind.PLACES, "Pharmacy", state = State.SHOWN,
                places = listOf(
                    Place(getty.to.copy(name = "Thanh's Pharmacy"), "West Cesar E Chavez Avenue, Los Angeles", 640.0),
                    Place(getty.to.copy(name = "Chinatown Pharmacy"), "709 North Hill Street, Los Angeles", 850.0)
                )
            )
        ),
        listOf(
            ActionCard("11", Kind.WEATHER, "Your area", state = State.SHOWN, forecast = forecast),
            ActionCard(
                "12", Kind.DIRECTIONS, "Getty Center", choices = ways, choice = 1, state = State.SHOWN,
                route = getty.copy(from = getty.from.copy(isRough = true), without = setOf("transit"))
            )
        )
    )

    private fun picture(name: String): Bitmap {
        // Not captureToImage: it waits for a frame, which a stopped clock never gives.
        val image = composeRule.runOnUiThread {
            val view = composeRule.activity.window.decorView
            Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
        }
        File("build/cards").apply { mkdirs() }.resolve("$name.png").outputStream().use {
            image.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        return image
    }

    private fun show(shownAt: Long) {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            DaexAppTheme {
                Column(Modifier.fillMaxSize().background(DaexTheme.colors.background)) {
                    MessageLine(Message("m", "model", "", timestamp = shownAt, cards = pages[page]))
                }
            }
        }
    }

    private fun at(until: Long, name: String = "${page}_$until"): Bitmap {
        composeRule.mainClock.advanceTimeBy(until - composeRule.mainClock.currentTime)
        return picture(name)
    }

    @Test
    fun `cards move while they are open, and rest when they are answered`() {
        show(shownAt = System.currentTimeMillis())
        val moments = MOMENTS.map { at(it) }
        assertFalse(moments[0].sameAs(moments[1]))
        val late = moments.takeLast(LATE)
        assertEquals(page == ANSWERED, late.all { it.sameAs(late[0]) })
    }

    @Test
    fun `cards of an old conversation are there at once`() {
        show(shownAt = 0)
        val first = at(100, "${page}_old")
        // Those that were answered long ago don't act it out again.
        if (page == ANSWERED) assertTrue(first.sameAs(at(400, "${page}_old")))
    }

    companion object {
        private val MOMENTS = listOf(250L, 700L, 1_200L, 1_800L, 9_000L, 9_400L, 9_900L)
        private const val LATE = 3

        /** The page of cards that are done, failed and expired. */
        private const val ANSWERED = 2

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "page {0}")
        fun pages() = (0..4).map { arrayOf(it) }
    }
}
