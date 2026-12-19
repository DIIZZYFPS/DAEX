package com.daex.android.ui

import com.daex.android.ui.components.Place.DESK
import com.daex.android.ui.components.Place.PHONE
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatPlacesTest {

    @Test
    fun `a swipe goes to the other chat when it is far enough`() {
        assertEquals(DESK, swipeEnds(PHONE, position = 0.4f, velocity = 0f, fling = 500f))
        assertEquals(PHONE, swipeEnds(PHONE, position = 0.2f, velocity = 0f, fling = 500f))
        assertEquals(PHONE, swipeEnds(DESK, position = 0.6f, velocity = 0f, fling = 500f))
    }

    @Test
    fun `a fling goes the way the finger went and never round the end`() {
        assertEquals(DESK, swipeEnds(PHONE, position = 0.1f, velocity = -900f, fling = 500f))
        assertEquals(PHONE, swipeEnds(PHONE, position = 0.6f, velocity = 900f, fling = 500f))
        assertEquals(PHONE, swipeEnds(PHONE, position = 0f, velocity = 900f, fling = 500f))
        assertEquals(DESK, swipeEnds(DESK, position = 1f, velocity = -900f, fling = 500f))
    }
}
