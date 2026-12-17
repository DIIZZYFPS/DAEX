package com.daex.android.framework.remote

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DeskModelDiscoveryTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private val address get() = "127.0.0.1:${server.port}"

    private fun discover() = runBlocking { DeskModelDiscovery.discover(address, OkHttpClient()) }

    @Test
    fun `the Portal says where its model is lent`() {
        server.enqueue(
            MockResponse().setBody(
                """{"base": "http://127.0.0.1:8796/v1", "port": 8796, "path": "/v1", "api": "openai",
                   "ready": true, "model": "/m/Qwen4-00001-of-00002.gguf", "name": "Qwen4", "n_ctx": 131072}"""
            )
        )
        assertEquals(DeskModel.Found("http://127.0.0.1:8796/v1", "Qwen4", 131072), discover())
        assertEquals("/v1/model", server.takeRequest().path)
    }

    @Test
    fun `a model server that is down is said, not tried`() {
        server.enqueue(MockResponse().setBody("""{"ready": false, "error": "the model server is not answering"}"""))
        assertEquals(DeskModel.Unavailable("the model server is not answering"), discover())
    }

    @Test
    fun `an unpaired phone gets the desktop's words`() {
        server.enqueue(
            MockResponse().setResponseCode(403)
                .setBody("""{"error": "pixel is asking to connect: accept it in the DAEX TUI on the desktop"}""")
        )
        val result = discover() as DeskModel.Unavailable
        assertTrue(result.reason.startsWith("pixel is asking to connect"))
    }

    @Test
    fun `a Portal from before lending falls back to llama-server's own port`() {
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error": "not found"}"""))
        assertEquals(DeskModel.Found("http://127.0.0.1:8080/v1", null, null), discover())
    }

    @Test
    fun `no address and no desktop are both said`() {
        val none = runBlocking { DeskModelDiscovery.discover("", OkHttpClient()) }
        assertTrue((none as DeskModel.Unavailable).reason.contains("address"))
        server.shutdown()
        val gone = discover() as DeskModel.Unavailable
        assertTrue(gone.reason.startsWith("can't reach the desktop"))
    }
}
