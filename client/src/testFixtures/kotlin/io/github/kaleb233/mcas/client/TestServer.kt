package io.github.kaleb233.mcas.client

import com.mcas.core.api.Body
import com.mcas.core.api.CredentialsInput
import com.mcas.core.api.Endpoint
import com.mcas.core.api.Endpoints
import com.mcas.core.api.ErrorDto
import com.mcas.core.api.McasJson
import com.mcas.core.api.Protocol
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import java.io.Closeable
import java.io.File
import java.net.CookieManager
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.time.Duration
import kotlin.concurrent.thread

/**
 * The server under test: the submodule's build started on the JVM (`mcas.serverInstall`), or one that already runs
 * (`mcas.testServer`, e.g. the published image in CI). One per test run; the web session sets it up if needed.
 */
object TestServer {
    const val USERNAME = "tester"
    const val PASSWORD = "correct-horse-battery"

    val address: ServerAddress by lazy {
        System.getProperty("mcas.testServer")?.let { ServerAddress.parse(it) ?: error("not an address: $it") } ?: startLocal()
    }

    /** The web app's side: a logged-in session that makes pairing codes and changes rows like the browser would. */
    val web: WebSession by lazy { WebSession(address).also { it.signIn() } }

    private fun startLocal(): ServerAddress {
        val install = File(System.getProperty("mcas.serverInstall") ?: error("mcas.serverInstall or mcas.testServer must be set"))
        val port = ServerSocket(0).use { it.localPort }
        val data = Files.createTempDirectory("mcas-it-").toFile()
        val process = ProcessBuilder(install.resolve("bin/mcas-server").absolutePath)
            .apply {
                environment() += mapOf(
                    "JAVA_HOME" to System.getProperty("java.home"),
                    "MCAS_HOST" to "127.0.0.1",
                    "MCAS_PORT" to "$port",
                    "MCAS_DATA_DIR" to data.absolutePath,
                    "MCAS_AUTO_BACKUPS" to "false",
                    "MCAS_TZ" to "Europe/Berlin",
                )
            }
            .redirectErrorStream(true)
            .redirectOutput(data.resolve("server.log"))
            .start()
        Runtime.getRuntime().addShutdownHook(Thread { process.destroy(); data.deleteRecursively() })
        val address = ServerAddress(https = false, host = "127.0.0.1", port = port)
        val probe = HttpClient.newHttpClient()
        val deadline = System.currentTimeMillis() + 60_000
        while (true) {
            check(process.isAlive) { "server stopped: " + data.resolve("server.log").readText() }
            val up = runCatching {
                probe.send(HttpRequest.newBuilder(URI("${address.baseUrl}/healthz")).build(), HttpResponse.BodyHandlers.discarding()).statusCode() == 200
            }.getOrDefault(false)
            if (up) return address
            check(System.currentTimeMillis() < deadline) { "server did not start: " + data.resolve("server.log").readText() }
            Thread.sleep(200)
        }
    }
}

/** Calls the API as the web app: session cookie, no merge header (409 stale instead of merging). */
class WebSession(private val address: ServerAddress) {
    private val http = HttpClient.newBuilder().cookieHandler(CookieManager()).connectTimeout(Duration.ofSeconds(5)).build()

    fun signIn() {
        val credentials = CredentialsInput(TestServer.USERNAME, TestServer.PASSWORD)
        val setup = raw(Endpoints.setup, credentials)
        if (setup.statusCode() != 201) check(raw(Endpoints.login, credentials).statusCode() == 200) { "cannot log in" }
    }

    fun pairingCode(): String = call(Endpoints.createPairingCode, Unit).code

    fun <I, O> call(endpoint: Endpoint<I, O>, input: I, path: Map<String, String> = emptyMap(), query: String = ""): O {
        val response = raw(endpoint, input, path, query)
        check(response.statusCode() == endpoint.status) {
            "$endpoint: ${response.statusCode()} ${runCatching { McasJson.decodeFromString(ErrorDto.serializer(), response.body()) }.getOrNull() ?: response.body()}"
        }
        @Suppress("UNCHECKED_CAST")
        return when (val body = endpoint.response) {
            is Body.Json -> McasJson.decodeFromString(body.serializer, response.body())
            else -> Unit as O
        }
    }

    fun <I> raw(endpoint: Endpoint<I, *>, input: I, path: Map<String, String> = emptyMap(), query: String = ""): HttpResponse<String> {
        val publisher = when (val body = endpoint.request) {
            is Body.Json -> HttpRequest.BodyPublishers.ofString(McasJson.encodeToString(body.serializer, input))
            else -> HttpRequest.BodyPublishers.noBody()
        }
        val request = HttpRequest.newBuilder(URI(address.baseUrl + endpoint.pathWith(*path.toList().toTypedArray()) + query))
            .method(endpoint.method.name, publisher)
            .header("Content-Type", "application/json")
            .header(Protocol.CSRF_HEADER, Protocol.CSRF_VALUE)
            .timeout(Duration.ofSeconds(20))
            .build()
        return http.send(request, HttpResponse.BodyHandlers.ofString())
    }
}

/** The web app as an [McasApi] (the contract's other writer): no merging, no live events. */
fun WebSession.asApi(): McasApi = object : McasApi {
    override suspend fun <I, O> call(
        endpoint: Endpoint<I, O>,
        input: I,
        path: Map<String, String>,
        query: Map<String, String?>,
        editedAt: Long?,
    ): Answer<O> {
        endpoint.checkParameters(path, query)
        val present = query.filterValues { it != null }
        val text = if (present.isEmpty()) "" else present.entries.joinToString("&", prefix = "?") { (name, value) -> name + "=" + URLEncoder.encode(value, "UTF-8") }
        return Answer(this@asApi.call(endpoint, input, path, text))
    }

    override fun events(): Flow<LiveEvent> = emptyFlow()
}

/**
 * Passes each request on to [target] but drops the answer: the server carries the request out, the client never
 * learns it – the case the client ids exist for.
 */
class LosingProxy(private val target: ServerAddress) : Closeable {
    private val socket = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    val address = ServerAddress(https = false, host = "127.0.0.1", port = socket.localPort)

    init {
        thread(isDaemon = true) {
            while (!socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                thread(isDaemon = true) {
                    runCatching {
                        client.use {
                            Socket(target.host, target.port ?: 80).use { upstream ->
                                thread(isDaemon = true) { runCatching { client.getInputStream().copyTo(upstream.getOutputStream()) } }
                                // The first bytes of the answer: the server has committed the write.
                                upstream.getInputStream().read(ByteArray(8192))
                            }
                        }
                    }
                }
            }
        }
    }

    override fun close() = socket.close()
}
