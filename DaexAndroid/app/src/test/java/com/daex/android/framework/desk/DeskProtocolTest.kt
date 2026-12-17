package com.daex.android.framework.desk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeskProtocolTest {

    @Test
    fun `addresses accept a tailnet name, an IP, a port or a scheme`() {
        assertEquals(DeskAddress("daex.tail1234.ts.net", 8795), DeskAddress.parse(" daex.tail1234.ts.net "))
        assertEquals(DeskAddress("100.125.170.54", 9000), DeskAddress.parse("100.125.170.54:9000"))
        assertEquals(
            DeskAddress("daex.tail1234.ts.net", 8795),
            DeskAddress.parse("ws://daex.tail1234.ts.net:8795/v1/stream")
        )
        assertEquals(DeskAddress("fd7a::1", 8795), DeskAddress.parse("fd7a::1"))
        assertEquals(DeskAddress("fd7a::1", 9000), DeskAddress.parse("[fd7a::1]:9000"))
        assertEquals("ws://daex.ts.net:8795/v1/stream", DeskAddress("daex.ts.net", 8795).streamUrl)
        assertEquals("ws://[fd7a::1]:8795/v1/stream", DeskAddress("fd7a::1", 8795).streamUrl)
    }

    @Test
    fun `nonsense is not an address`() {
        assertNull(DeskAddress.parse(""))
        assertNull(DeskAddress.parse("my desk"))
        assertNull(DeskAddress.parse("host:notaport"))
    }

    @Test
    fun `hello follows the text surface and asks for what was missed`() {
        val hello = DeskProtocol.hello(42)
        assertTrue(hello.contains("\"type\":\"hello\""))
        assertTrue(hello.contains("\"surface\":\"text\""))
        assertTrue(hello.contains("\"since\":42"))
    }

    @Test
    fun `the Portal's hello says whether the agent only reads`() {
        val event = DeskProtocol.parse(
            """{"v":1,"id":0,"type":"hello","data":{"session":"s_1","connection":"k_9",""" +
                """"root":"/home/u/proj","hands":["read"],"last":12}}"""
        )!!
        val hello = DeskHello.from(event)!!
        assertEquals("k_9", hello.connection)
        assertEquals(12L, hello.last)
        assertTrue(hello.readsOnly)
        val writer = DeskProtocol.parse("""{"type":"hello","data":{"session":"s","hands":["read","write"]}}""")!!
        assertEquals(false, DeskHello.from(writer)!!.readsOnly)
    }

    @Test
    fun `frames that aren't events are dropped, unknown fields kept out of the way`() {
        assertNull(DeskProtocol.parse("not json"))
        assertNull(DeskProtocol.parse("""{"v":1,"id":3}"""))
        val grown = DeskProtocol.parse("""{"v":1,"id":3,"type":"status","data":{"x":1},"new":true}""")
        assertEquals("status", grown!!.type)
    }

    @Test
    fun `a 403 body becomes the message to show`() {
        assertEquals(
            "pixel is not a known device: on the desktop run `python -m portal devices add pixel`",
            DeskProtocol.refusalBody(
                """{"error": "pixel is not a known device: on the desktop run `python -m portal devices add pixel`"}"""
            )
        )
        assertNull(DeskProtocol.refusalBody("<html>"))
    }

    @Test
    fun `only MagicDNS names may use the unencrypted link`() {
        assertTrue(DeskAddress.parse("daex.tail711cb2.ts.net")!!.isTailnetName)
        assertFalse(DeskAddress.parse("100.125.170.54")!!.isTailnetName)
        assertFalse(DeskAddress.parse("daex")!!.isTailnetName)
    }

    @Test
    fun `opening a project names it, and closing sends null`() {
        val open = DeskProtocol.parse(DeskProtocol.openProject("daex-desk"))!!
        assertEquals("project.open", open.type)
        assertEquals("daex-desk", open.string("project"))
        val close = com.google.gson.JsonParser.parseString(DeskProtocol.openProject(null)).asJsonObject
        assertTrue(close.getAsJsonObject("data").get("project").isJsonNull)
    }
}
