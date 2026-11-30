package io.github.kaleb233.mcas.client

import com.mcas.core.api.Body
import com.mcas.core.api.ChangeEventDto
import com.mcas.core.api.Endpoint
import com.mcas.core.api.Endpoints
import com.mcas.core.api.ErrorDto
import com.mcas.core.api.McasJson
import com.mcas.core.api.Method
import com.mcas.core.api.Protocol
import com.mcas.core.api.ReadyEventDto
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.timeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.URLBuilder
import io.ktor.http.content.TextContent
import io.ktor.http.contentType
import io.ktor.http.takeFrom
import io.ktor.utils.io.readUTF8Line
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.SerializationException
import java.io.Closeable
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/** How the certificate of an HTTPS server is checked. */
enum class TrustMode {
    /** Android's trust store: system CAs and CAs the person installed. */
    System,

    /**
     * Any certificate of the paired address is accepted (the person's choice for self-signed certificates in a home
     * network, ADR 0017). Only for this one address: the client never follows redirects.
     */
    AcceptAny,
}

/** Timeouts of the HTTP calls; the event stream has its own read timeout above the server's 25-second pings. */
data class Timeouts(
    val connectMs: Long = 10_000,
    val requestMs: Long = 30_000,
    val eventsReadMs: Long = 70_000,
)

/**
 * [McasApi] over HTTP: one client per paired address, never sharing connections or a token with another address.
 * Without [token] it is the pairing client, which may only call public endpoints.
 */
class RemoteApi(
    val address: ServerAddress,
    private val token: String?,
    val trust: TrustMode = TrustMode.System,
    private val timeouts: Timeouts = Timeouts(),
    engine: HttpClientEngine? = null,
    private val clock: () -> Long = System::currentTimeMillis,
) : McasApi, Closeable {
    private val client: HttpClient = (if (engine != null) HttpClient(engine) { configure() } else HttpClient(OkHttp) {
        configure()
        engine {
            config {
                followRedirects(false)
                followSslRedirects(false)
                if (trust == TrustMode.AcceptAny) {
                    val acceptAny = AcceptAnyTrustManager()
                    val context = SSLContext.getInstance("TLS").apply { init(null, arrayOf(acceptAny), SecureRandom()) }
                    sslSocketFactory(context.socketFactory, acceptAny)
                    hostnameVerifier { _, _ -> true }
                }
            }
        }
    })

    private fun io.ktor.client.HttpClientConfig<*>.configure() {
        expectSuccess = false
        followRedirects = false
        install(HttpTimeout) {
            connectTimeoutMillis = timeouts.connectMs
            requestTimeoutMillis = timeouts.requestMs
            socketTimeoutMillis = timeouts.requestMs
        }
    }

    override suspend fun <I, O> call(
        endpoint: Endpoint<I, O>,
        input: I,
        path: Map<String, String>,
        query: Map<String, String?>,
        editedAt: Long?,
    ): Answer<O> {
        val url = url(endpoint, path, query)
        val response = send {
            this.url.takeFrom(url)
            method = HttpMethod.parse(endpoint.method.name)
            common()
            if (endpoint.method != Method.GET && endpoint.method != Method.POST && token != null) {
                // Changes from a device merge field by field; the edit time decides which of two edits is newer.
                header(Protocol.MERGE_HEADER, Protocol.MERGE_FIELDS)
                header(Protocol.EDITED_AT_HEADER, (editedAt ?: clock()).toString())
                header(Protocol.CLIENT_TIME_HEADER, clock().toString())
            }
            when (val body = endpoint.request) {
                is Body.Json -> setBody(TextContent(McasJson.encodeToString(body.serializer, input), ContentType.Application.Json))
                Body.None -> Unit
                is Body.Raw -> throw IllegalArgumentException("$endpoint takes a raw body; it has its own call")
            }
        }
        return read(endpoint, response)
    }

    override fun events(): Flow<LiveEvent> = flow {
        val url = url(Endpoints.events, emptyMap(), emptyMap())
        try {
            client.prepareRequest {
                this.url.takeFrom(url)
                method = HttpMethod.Get
                common()
                // JSON too: otherwise the server cannot say why it refuses the stream (406 instead of 401 device_revoked).
                header(HttpHeaders.Accept, "text/event-stream, application/json")
                timeout {
                    requestTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS
                    socketTimeoutMillis = timeouts.eventsReadMs
                }
            }.execute { response ->
                failure(response)?.let { throw McasException(it) }
                if (response.contentType()?.match(ContentType.Text.EventStream) != true) throw McasException(Problem.NotMcas(response.status.value))
                val channel = response.bodyAsChannel()
                var event: String? = null
                val data = StringBuilder()
                while (true) {
                    val line = channel.readUTF8Line() ?: break
                    when {
                        line.isEmpty() -> {
                            parseEvent(event, data.toString())?.let { emit(it) }
                            event = null
                            data.clear()
                        }
                        line.startsWith(":") -> Unit
                        line.startsWith("event:") -> event = line.substringAfter(':').trim()
                        line.startsWith("data:") -> {
                            if (data.isNotEmpty()) data.append('\n')
                            data.append(line.substringAfter(':').removePrefix(" "))
                        }
                    }
                }
                throw McasException(Problem.ConnectionLost)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: McasException) {
            throw e
        } catch (e: Exception) {
            throw McasException(Problem.of(e), e)
        }
    }

    override fun close() = client.close()

    private fun parseEvent(name: String?, data: String): LiveEvent? = try {
        when (name) {
            Protocol.Events.READY -> LiveEvent.Ready(McasJson.decodeFromString(ReadyEventDto.serializer(), data).rev)
            Protocol.Events.CHANGE -> McasJson.decodeFromString(ChangeEventDto.serializer(), data).let { LiveEvent.Change(it.rev, it.tables, it.sources) }
            Protocol.Events.RESET -> LiveEvent.Reset
            else -> null
        }
    } catch (e: SerializationException) {
        throw McasException(Problem.Unreadable("event $name: ${e.message}"), e)
    }

    private fun HttpRequestBuilder.common() {
        header(Protocol.CSRF_HEADER, Protocol.CSRF_VALUE)
        if (token != null) header(HttpHeaders.Authorization, "Bearer $token")
    }

    private suspend fun send(block: HttpRequestBuilder.() -> Unit): HttpResponse = try {
        client.request(block)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        throw McasException(Problem.of(e), e)
    }

    private fun url(endpoint: Endpoint<*, *>, path: Map<String, String>, query: Map<String, String?>): String {
        require(path.keys == endpoint.pathParams.toSet()) { "$endpoint needs path parameters ${endpoint.pathParams}, got ${path.keys}" }
        val allowed = endpoint.query.associateBy { it.name }
        val unknown = query.keys - allowed.keys
        require(unknown.isEmpty()) { "$endpoint has no query parameters $unknown" }
        val missing = endpoint.query.filter { it.required && query[it.name] == null }.map { it.name }
        require(missing.isEmpty()) { "$endpoint needs query parameters $missing" }
        val builder = URLBuilder(address.baseUrl + endpoint.pathWith(*path.toList().toTypedArray()))
        for ((name, value) in query) if (value != null) builder.parameters.append(name, value)
        return builder.buildString()
    }

    @Suppress("UNCHECKED_CAST")
    private suspend fun <O> read(endpoint: Endpoint<*, O>, response: HttpResponse): Answer<O> {
        failure(response)?.let { throw McasException(it) }
        val conflicts = response.headers[Protocol.CONFLICTS_HEADER]?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        val value: O = when (val body = endpoint.response) {
            Body.None -> Unit as O
            is Body.Json -> {
                if (response.contentType()?.match(ContentType.Application.Json) != true) throw McasException(Problem.NotMcas(response.status.value))
                val text = response.bodyAsText()
                try {
                    McasJson.decodeFromString(body.serializer, text)
                } catch (e: SerializationException) {
                    throw McasException(Problem.Unreadable("$endpoint: ${e.message}"), e)
                } catch (e: IllegalArgumentException) {
                    throw McasException(Problem.Unreadable("$endpoint: ${e.message}"), e)
                }
            }
            is Body.Raw -> throw IllegalArgumentException("$endpoint answers with raw bytes; it has its own call")
        }
        return Answer(value, conflicts)
    }

    /** The problem of a response that is not a success, or null for 2xx. */
    private suspend fun failure(response: HttpResponse): Problem? {
        val status = response.status.value
        if (status in 200..299) return null
        if (status in 300..399) {
            val location = response.headers[HttpHeaders.Location]
            return Problem.Redirected(location, toHttps = !address.https && location?.startsWith("https://", ignoreCase = true) == true)
        }
        if (response.contentType()?.match(ContentType.Application.Json) != true) return Problem.NotMcas(status)
        val error = runCatching { McasJson.decodeFromString(ErrorDto.serializer(), response.bodyAsText()) }.getOrNull()
            ?: return Problem.NotMcas(status)
        return Problem.Server(status, error.error, error.message)
    }
}

/** Accepts every certificate – only installed when the person switched the check off for their own server. */
private class AcceptAnyTrustManager : X509TrustManager {
    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
}
