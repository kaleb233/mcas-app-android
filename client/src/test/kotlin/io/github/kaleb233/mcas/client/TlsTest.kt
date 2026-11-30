package io.github.kaleb233.mcas.client

import com.mcas.core.api.Endpoints
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** HTTPS with a self-signed certificate, as many home servers have it. */
class TlsTest {
    private val server = MockWebServer()

    private val info = """{"name":"MCAS","version":"0.0.13","schemaVersion":"7","timeZone":"Europe/Berlin","needsSetup":false,"serverTime":1,"maxFileBytes":1,"apiVersion":1,"apiRevision":2}"""

    private fun start(commonName: String) {
        val certificate = HeldCertificate.Builder().commonName(commonName).addSubjectAlternativeName(commonName).build()
        server.useHttps(HandshakeCertificates.Builder().heldCertificate(certificate).build().sslSocketFactory())
        server.enqueue(MockResponse.Builder().addHeader("Content-Type", "application/json").body(info).build())
        server.start()
    }

    @AfterTest
    fun stop() = server.close()

    private fun address() = ServerAddress(https = true, host = server.hostName, port = server.port)

    @Test
    fun `an untrusted certificate is reported as such`(): Unit = runBlocking {
        start("localhost")
        val error = assertFailsWith<McasException> { RemoteApi(address(), null).get(Endpoints.info) }
        assertEquals(Problem.CertificateUntrusted, error.problem, error.stackTraceToString())
    }

    @Test
    fun `with the check switched off any certificate of the address works`(): Unit = runBlocking {
        start("some-other-name.example")
        val info = RemoteApi(address(), null, TrustMode.AcceptAny).get(Endpoints.info)
        assertEquals(2, info.apiRevision)
    }
}
