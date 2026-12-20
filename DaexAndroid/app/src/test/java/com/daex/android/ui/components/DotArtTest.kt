package com.daex.android.ui.components

import com.daex.android.framework.cards.ActionCard
import com.daex.android.framework.cards.RouteShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DotArtTest {
    private fun levels(dots: Dots) =
        (0 until dots.height).map { y -> (0 until dots.width).map { x -> dots[x, y] } }

    @Test
    fun `every picture moves, and comes to rest where it stays`() {
        Figure.entries.forEach { figure ->
            val end = DotArt.seconds(figure, Mood.ARRIVES)
            val frames = (0..24).map { levels(DotArt.draw(figure, Mood.WORKS, it / 12f)) }
            assertTrue(figure.name, frames.distinct().size > 1)
            val rest = levels(DotArt.draw(figure, Mood.ARRIVES, end))
            assertEquals(figure.name, rest, levels(DotArt.draw(figure, Mood.ARRIVES, end + 60)))
            assertTrue(figure.name, end in 4f..7f)
        }
    }

    @Test
    fun `a picture says how its card stands`() {
        ActionCard.Kind.entries.filter { it != ActionCard.Kind.WEATHER }.forEach { kind ->
            val figure = Figure.of(ActionCard("1", kind, "x"))
            val whole = DotArt.draw(figure, Mood.ARRIVES, 60f).lit
            assertEquals(whole, DotArt.draw(figure, Mood.ENDS, 60f).lit)
            assertTrue(DotArt.draw(figure, Mood.FAILS, 60f).lit < whole)
            assertTrue(DotArt.draw(figure, Mood.FADES, 60f).lit < DotArt.draw(figure, Mood.FAILS, 60f).lit)
            assertTrue(DotArt.draw(figure, Mood.ARRIVES, 0f).lit < whole / 4)
        }
    }

    @Test
    fun `all the words for the sky have a picture`() {
        mapOf(
            "clear" to Figure.SUN,
            "partly cloudy" to Figure.PARTLY,
            "cloudy" to Figure.CLOUD,
            "fog" to Figure.FOG,
            "drizzle" to Figure.RAIN,
            "rain" to Figure.RAIN,
            "snow" to Figure.SNOW,
            "thunderstorms" to Figure.STORM
        ).forEach { (words, figure) -> assertEquals(figure, Figure.sky(words)) }
        assertEquals(Figure.CLOUD, Figure.sky("unclear skies"))
    }

    @Test
    fun `a route goes from left to right with its own bends`() {
        // From downtown west, then north: turning right, so up in the picture.
        val shape = RouteShape.of(listOf(-118.24 to 34.05, -118.40 to 34.05, -118.47 to 34.08))!!
        assertEquals(listOf(0f, 0f), shape.take(2))
        assertEquals(listOf(1f, 0f), shape.takeLast(2))
        assertNotEquals(0f, shape[3])
        assertNull(RouteShape.of(listOf(-118.24 to 34.05, -118.24 to 34.05)))
        assertNull(RouteShape.of(emptyList()))
        assertEquals(128, RouteShape.of((0..5000).map { it / 1e4 to it % 7 / 1e4 })!!.size)
    }

    @Test
    fun `the pip travels from one end to the other`() {
        val art = RouteArt(90, 20, listOf(0f, 0f, 0.5f, 0.1f, 1f, 0f), RouteArt.Gait.DRIVE)
        fun brightest(at: Float): Int {
            val dots = art.draw(at)
            // Leaving out the ring around the end.
            return (0 until 82).filter { x -> (0 until 20).any { dots[x, it] == 3 } }.maxOrNull() ?: 90
        }
        val places = listOf(0f, 0.4f, 0.7f, 1f, art.seconds).map(::brightest)
        assertEquals(places.sorted(), places)
        assertTrue(places.first() < 10 && places.last() == 90)
        // A straight line stands in for a shape nobody knows, also on older cards.
        assertTrue(RouteArt(90, 20, null, RouteArt.Gait.UNKNOWN).draw(1f, isSearching = true).lit > 0)
    }
}
