package io.github.kaleb233.mcas.client

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The event stream against a tiny HTTP server whose pauses the test controls (MockEngine cannot stream). */
class EventsTest {
    private val servers = mutableListOf<Closeable>()

    @AfterTest
    fun close() = servers.forEach { it.close() }

    /** Answers one request with [head] and then writes [parts] – a Long is a pause in ms – and closes. */
    private fun server(head: String, vararg parts: Any): ServerAddress {
        val socket = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
        servers += socket
        thread(isDaemon = true) {
            runCatching {
                socket.accept().use { client: Socket ->
                    val input = client.getInputStream().bufferedReader()
                    while (input.readLine().orEmpty().isNotEmpty()) Unit
                    val out = client.getOutputStream()
                    out.write(head.toByteArray())
                    out.flush()
                    for (part in parts) {
                        if (part is Long) Thread.sleep(part) else out.write(part.toString().toByteArray())
                        out.flush()
                    }
                }
            }
        }
        return ServerAddress(https = false, host = "127.0.0.1", port = socket.localPort)
    }

    private val streamHead = "HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nCache-Control: no-cache\r\nConnection: close\r\n\r\n"

    @Test
    fun `events arrive in order, pings and comments are dropped`(): Unit = runBlocking {
        val address = server(
            streamHead,
            ": hello\n\n",
            "event: ready\ndata: {\"rev\":41}\n\n",
            "event: ping\ndata: {}\n\n",
            "event: change\ndata: {\"rev\":42,\"tables\":[\"drink_entries\"],\n",
            "data: \"sources\":[\"web\"]}\n\n",
            "event: reset\ndata: {}\n\n",
        )
        val api = RemoteApi(address, "mcas_token")
        val events = mutableListOf<LiveEvent>()
        val error = assertFailsWith<McasException> { api.events().toList(events) }
        assertEquals(
            listOf(LiveEvent.Ready(41), LiveEvent.Change(42, listOf("drink_entries"), listOf("web")), LiveEvent.Reset),
            events,
        )
        assertEquals(Problem.ConnectionLost, error.problem, "the server closing the stream counts as lost")
    }

    @Test
    fun `quiet streams stay open longer than the normal read timeout`(): Unit = runBlocking {
        // The server pings every 25 s; OkHttp's default read timeout of 10 s would cut the stream (ADR 0018).
        val address = server(streamHead, "event: ready\ndata: {\"rev\":1}\n\n", 1_500L, "event: reset\ndata: {}\n\n")
        val api = RemoteApi(address, "mcas_token", timeouts = Timeouts(requestMs = 500, eventsReadMs = 5_000))
        val events = mutableListOf<LiveEvent>()
        assertFailsWith<McasException> { api.events().toList(events) }
        assertEquals(listOf(LiveEvent.Ready(1), LiveEvent.Reset), events)
    }

    @Test
    fun `a silent stream times out after its own limit`(): Unit = runBlocking {
        val address = server(streamHead, "event: ready\ndata: {\"rev\":1}\n\n", 3_000L)
        val api = RemoteApi(address, "mcas_token", timeouts = Timeouts(eventsReadMs = 700))
        val error = assertFailsWith<McasException> { api.events().toList() }
        assertTrue(error.problem is Problem.Timeout, "${error.problem}")
    }

    @Test
    fun `a revoked device cannot open the stream`(): Unit = runBlocking {
        val body = """{"error":"device_revoked"}"""
        val address = server("HTTP/1.1 401 Unauthorized\r\nContent-Type: application/json\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body")
        val error = assertFailsWith<McasException> { RemoteApi(address, "mcas_token").events().toList() }
        assertTrue((error.problem as Problem.Server).pairingInvalid)
    }

    @Test
    fun `a page that is not an event stream is not the server`(): Unit = runBlocking {
        val body = "<html>proxy</html>"
        val address = server("HTTP/1.1 200 OK\r\nContent-Type: text/html\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body")
        assertEquals(Problem.NotMcas(200), assertFailsWith<McasException> { RemoteApi(address, "mcas_token").events().toList() }.problem)
    }
}
