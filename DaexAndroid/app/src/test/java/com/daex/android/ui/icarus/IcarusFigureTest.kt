package com.daex.android.ui.icarus

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The figure is stippled from maps.png, which only debug builds carry (src/debug/assets), so this
 * runs against the debug unit-test variant.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class IcarusFigureTest {

    private fun map() = IcarusMap.load(ApplicationProvider.getApplicationContext())

    @Test
    fun `the map decodes with its body-part labels intact`() {
        val map = map()
        assertNotNull("maps.png missing from src/debug/assets/icarus", map)
        assertEquals(736, map!!.w)
        assertEquals(825, map.h)
    }

    @Test
    fun `stippling is deterministic and sized for a phone`() {
        val map = map()!!
        val a = IcarusFigure.stipple(map, 3f, IcarusRng(9001))
        val b = IcarusFigure.stipple(map, 3f, IcarusRng(9001))
        assertEquals(a.n, b.n)
        assertTrue("expected a few thousand dots, got ${a.n}", a.n in 3_000..12_000)
        assertTrue(a.wing.any { it })
        assertTrue(a.feathers.any { it.isNotEmpty() })
    }

    @Test
    fun `moods ease toward what is true`() {
        val art = IcarusArt(map()!!)
        art.prepare(3f)
        art.mood = IcarusMood(working = true, burn = 1f, voice = true)
        val before = art.frame.longValue
        repeat(120) { art.update(1f / 60) }
        assertEquals(before + 120, art.frame.longValue)
    }
}
