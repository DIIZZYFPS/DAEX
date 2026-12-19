package com.daex.android.ui

import com.daex.android.data.Conversation
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class SidebarTest {

    @Test
    fun `chats are grouped by the day they were started`() {
        val today = LocalDate.of(2026, 12, 18)
        fun chat(daysAgo: Long) = Conversation(
            id = "$daysAgo",
            title = "t",
            modelId = "m",
            createdAt = today.minusDays(daysAgo).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        )
        val groups = byDay(listOf(0L, 1L, 3L, 6L, 7L).map(::chat), today, ZoneOffset.UTC)
        assertEquals(
            listOf(
                "today" to listOf("0"),
                "yesterday" to listOf("1"),
                "this week" to listOf("3", "6"),
                "older" to listOf("7")
            ),
            groups.map { (label, chats) -> label to chats.map { it.id } }
        )
    }

    @Test
    fun `how long ago is one short word`() {
        val now = 1_000_000_000L
        val shown = listOf(10, 300, 10_800, 172_800).map { ago(1_000_000.0 - it, now) }
        assertEquals(listOf("now", "5m", "3h", "2d"), shown)
    }
}
