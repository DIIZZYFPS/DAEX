package com.daex.android.framework.desk

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** The client against a scripted Portal, with the traffic `docs/portal.md` describes. */
class DeskClientTest {

    private lateinit var server: MockWebServer
    private lateinit var scope: CoroutineScope
    private lateinit var client: DeskClient

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        client = DeskClient(OkHttpClient(), scope, retryDelayMs = { 50L }, refusedRetryMs = 50L)
    }

    @After
    fun tearDown() {
        client.disconnect()
        sides.forEach { it.socket?.close(1000, "done") }
        scope.cancel()
        server.shutdown()
    }

    private val address get() = DeskAddress(server.hostName, server.port)

    /** One scripted WebSocket on the Portal's side: what the phone sent, and a way to reply. */
    private class PortalSide : WebSocketListener() {
        val received = LinkedBlockingQueue<String>()

        @Volatile var socket: WebSocket? = null
        var onHello: (WebSocket) -> Unit = {}

        override fun onOpen(webSocket: WebSocket, response: Response) {
            socket = webSocket
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            received += text
            if (text.contains("\"type\":\"hello\"")) onHello(webSocket)
        }

        fun next(): String = received.poll(5, TimeUnit.SECONDS) ?: error("the phone sent nothing")
    }

    private fun hello(session: String = "s_1", connection: String = "k_1") =
        """{"v":1,"id":0,"type":"hello","data":{"session":"$session","conversation":"c_1","surface":"text",""" +
            """"root":"/home/u/p","restored":0,"connection":"$connection","last":0,"hands":["read"]}}"""

    private fun status(id: Int, text: String) =
        """{"v":1,"id":$id,"type":"status","data":{"turn":1,"kind":"tool","text":"$text"}}"""

    private val sides = mutableListOf<PortalSide>()

    private fun portal(script: PortalSide.(WebSocket) -> Unit): PortalSide = PortalSide().also { side ->
        sides += side
        side.onHello = { ws -> side.script(ws) }
        server.enqueue(MockResponse().withWebSocketUpgrade(side))
    }

    private fun <T> await(block: suspend () -> T): T = runBlocking { withTimeout(5_000) { block() } }

    @Test
    fun `hello first, then events in order, each once`() {
        val side = portal { ws ->
            ws.send(hello())
            ws.send(status(1, "reading a.py"))
            ws.send(status(1, "reading a.py")) // delivered twice: at least once
            ws.send(status(2, "reading b.py"))
        }
        client.connect(address)

        val sent = side.next()
        assertTrue(sent.contains("\"surface\":\"text\"") && sent.contains("\"since\":0"))
        val events = await { client.events.take(3).toList() }
        assertEquals(listOf("hello", "status", "status"), events.map { it.type })
        assertEquals(listOf(1L, 2L), events.drop(1).map { it.id })
        assertTrue(client.link.value is DeskLink.Following)
    }

    @Test
    fun `asking sends the question with a ref`() {
        val side = portal { ws -> ws.send(hello()) }
        client.connect(address)
        side.next()
        await { client.link.first { it is DeskLink.Following } }

        val ref = client.ask("what changed today?")!!
        val question = side.next()
        assertTrue(question.contains("\"type\":\"message.user\""))
        assertTrue(question.contains("\"ref\":\"$ref\""))
        assertTrue(client.stop(7))
        assertTrue(side.next().contains("\"action\":\"stop\""))
    }

    @Test
    fun `after a drop it reconnects with since and skips what it already had`() {
        val first = portal { ws ->
            ws.send(hello())
            ws.send(status(1, "one"))
            ws.send(status(2, "two"))
        }
        val second = portal { ws ->
            ws.send(hello())
            ws.send(status(2, "two")) // replayed: already handled
            ws.send(status(3, "three"))
        }
        client.connect(address)
        first.next()
        await { client.events.take(3).toList() }
        first.socket!!.close(1001, "going away")

        assertTrue(second.next().contains("\"since\":2"))
        val after = await { client.events.take(2).toList() }
        assertEquals(listOf("hello", "status"), after.map { it.type })
        assertEquals(3L, after[1].id)
    }

    @Test
    fun `a waiting approval sent again after the hello is not taken for a repeat`() {
        val request = """{"v":1,"id":2,"type":"approval.request","data":{"id":"a_1","turn":1,""" +
            """"tool":"edit_file","summary":"edit a.py","detail":"","risk":"write",""" +
            """"project":"/p","expires":"2026-12-17T10:30:00Z"}}"""
        val first = portal { ws ->
            ws.send(hello())
            ws.send(status(1, "one"))
            ws.send(request)
            ws.send(status(3, "three"))
        }
        val second = portal { ws ->
            ws.send(hello())
            ws.send(request) // still waiting: the Portal sends it to every client that joins
            ws.send(status(4, "four"))
        }
        client.connect(address)
        assertTrue(first.next().contains("\"approvals\":true"))
        await { client.events.take(4).toList() }
        first.socket!!.close(1001, "going away")

        assertTrue(second.next().contains("\"since\":3"))
        val after = await { client.events.take(3).toList() }
        assertEquals(listOf("hello", "approval.request", "status"), after.map { it.type })

        assertTrue(client.decide("a_1", approve = true, always = true))
        val answer = second.next()
        assertTrue(answer.contains("\"type\":\"approval.decision\""))
        assertTrue(answer.contains("\"decision\":\"approve\"") && answer.contains("\"always\":true"))
    }

    @Test
    fun `an unpaired phone shows the command the Portal names`() {
        server.enqueue(
            MockResponse().setResponseCode(403)
                .setBody(
                    """{"error": "pixel is not a known device: """ +
                        """on the desktop run `python -m portal devices add pixel`"}"""
                )
        )
        client.connect(address)
        val refused = await { client.link.first { it is DeskLink.Refused } } as DeskLink.Refused
        assertTrue(refused.message.contains("python -m portal devices add pixel"))
    }

    @Test
    fun `no session yet is a refusal, not a drop`() {
        portal { ws ->
            ws.send(
                """{"v":1,"id":0,"type":"error","data":{"turn":null,"code":"protocol",""" +
                    """"message":"no session to follow yet: start one on the desktop"}}"""
            )
            ws.close(1008, "no session")
        }
        client.connect(address)
        val refused = await { client.link.first { it is DeskLink.Refused } } as DeskLink.Refused
        assertEquals("no session to follow yet: start one on the desktop", refused.message)
    }

    @Test
    fun `a new desktop session starts the conversation over`() {
        val first = portal { ws ->
            ws.send(hello(session = "s_1"))
            ws.send(status(5, "old"))
        }
        val second = portal { ws -> ws.send(hello(session = "s_2")) }
        val third = portal { ws -> ws.send(hello(session = "s_2")) }
        client.connect(address)
        first.next()
        await { client.events.take(2).toList() }
        first.socket!!.close(1001, "restart")

        assertTrue(second.next().contains("\"since\":5"))
        // The since belonged to s_1: clear, then replay s_2 from its start.
        assertEquals(DeskProtocol.LOCAL_RESET, await { client.events.first() }.type)
        assertTrue(third.next().contains("\"since\":0"))
        val following = await { client.link.first { it is DeskLink.Following } } as DeskLink.Following
        assertEquals("s_2", following.hello.session)
    }

    private fun team(id: Int, text: String) =
        """{"v":1,"id":$id,"stream":"project:/p","type":"team.message","data":{"kind":"note",""" +
            """"from":{"name":"icarus","session":"s_1"},"to":{"name":"user","session":null},"text":"$text"}}"""

    @Test
    fun `another session is followed from its beginning, and kept through a drop`() {
        val first = portal { ws ->
            ws.send(hello(session = "s_1"))
            ws.send(status(9, "old"))
        }
        val second = portal { ws ->
            ws.send(hello(session = "s_2"))
            ws.send(status(3, "other"))
        }
        val third = portal { ws -> ws.send(hello(session = "s_2")) }
        client.connect(address)
        first.next()
        await { client.events.take(2).toList() }

        client.follow("s_2")
        val asked = second.next()
        assertTrue(asked.contains("\"session\":\"s_2\"") && asked.contains("\"since\":0"))
        val events = await { client.events.take(3).toList() }
        assertEquals(listOf(DeskProtocol.LOCAL_RESET, "hello", "status"), events.map { it.type })

        second.socket!!.close(1001, "going away")
        val again = third.next()
        assertTrue(again.contains("\"session\":\"s_2\"") && again.contains("\"since\":3"))
    }

    @Test
    fun `a new session is asked for once, then followed by its id`() {
        val first = portal { ws -> ws.send(hello(session = "s_1")) }
        val second = portal { ws -> ws.send(hello(session = "s_new")) }
        val third = portal { ws -> ws.send(hello(session = "s_new")) }
        client.connect(address)
        first.next()
        await { client.events.first() }

        client.startNew()
        assertTrue(second.next().contains("\"new\":true"))
        await { client.events.take(2).toList() }
        second.socket!!.close(1001, "going away")
        val again = third.next()
        assertTrue(again.contains("\"session\":\"s_new\"") && !again.contains("\"new\""))
    }

    @Test
    fun `a session deleted on the desktop gives way to the latest one`() {
        val gone = portal { ws ->
            val data = """{"turn":null,"code":"protocol","message":"no session s_9"}"""
            ws.send("""{"v":1,"id":0,"type":"error","data":$data}""")
            ws.close(1008, "no session")
        }
        val latest = portal { ws -> ws.send(hello(session = "s_1")) }
        client.follow("s_9")
        client.connect(address)
        assertTrue(gone.next().contains("\"session\":\"s_9\""))
        assertTrue(!latest.next().contains("\"session\""))
        val following = await { client.link.first { it is DeskLink.Following } } as DeskLink.Following
        assertEquals("s_1", following.hello.session)
    }

    @Test
    fun `the team chat has ids of its own, and comes back after a drop`() {
        val first = portal { ws ->
            ws.send(hello())
            ws.send(status(50, "reading a.py"))
        }
        val second = portal { ws -> ws.send(hello()) }
        client.connect(address)
        first.next()
        await { client.events.take(2).toList() }

        client.openTeam()
        assertTrue(first.next().contains("\"type\":\"team.open\""))
        first.socket!!.send(team(7, "a note")) // below the session's last id, and not a repeat
        first.socket!!.send(team(7, "a note"))
        first.socket!!.send(status(51, "reading b.py"))
        val events = await { client.events.take(2).toList() }
        assertEquals(listOf("team.message", "status"), events.map { it.type })

        first.socket!!.close(1001, "going away")
        assertTrue(second.next().contains("\"since\":51"))
        val reopened = second.next()
        assertTrue(reopened.contains("\"type\":\"team.open\"") && reopened.contains("\"since\":7"))
    }
}
