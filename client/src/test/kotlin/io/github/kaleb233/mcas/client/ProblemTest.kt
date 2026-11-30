package io.github.kaleb233.mcas.client

import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.net.UnknownServiceException
import java.security.cert.CertPathValidatorException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProblemTest {
    @Test
    fun `failures before the request left the phone are told apart`() {
        assertEquals(Problem.HostNotFound, Problem.of(UnknownHostException("nas.local")))
        assertEquals(Problem.Unreachable, Problem.of(ConnectException("Failed to connect to /192.168.1.20:8420")))
        val untrusted = SSLHandshakeException("java.security.cert.CertPathValidatorException: Trust anchor for certification path not found.")
            .apply { initCause(CertPathValidatorException("Trust anchor for certification path not found.")) }
        assertEquals(Problem.CertificateUntrusted, Problem.of(untrusted))
        assertEquals(Problem.CertificateNameMismatch, Problem.of(SSLPeerUnverifiedException("Hostname nas.local not verified")))
        assertEquals(Problem.TlsFailed, Problem.of(SSLException("Unrecognized SSL message, plaintext connection?")))
        assertEquals(
            Problem.CleartextBlocked,
            Problem.of(UnknownServiceException("CLEARTEXT communication to nas.local not permitted by network security policy")),
        )
        assertEquals(Problem.Timeout(outcomeUnknown = false), Problem.of(SocketTimeoutException("connect timed out")))
        for (problem in listOf(Problem.HostNotFound, Problem.Unreachable, Problem.CertificateUntrusted, Problem.Timeout(false))) {
            assertFalse(problem.outcomeUnknown, "$problem")
        }
    }

    @Test
    fun `after sending, the outcome is unknown`() {
        assertEquals(Problem.Timeout(outcomeUnknown = true), Problem.of(SocketTimeoutException("timeout")))
        assertEquals(Problem.ConnectionLost, Problem.of(IOException("unexpected end of stream on http://nas.local/...")))
        assertTrue(Problem.ConnectionLost.outcomeUnknown)
        assertTrue(Problem.Server(502, "internal").outcomeUnknown)
        assertTrue(Problem.NotMcas(504).outcomeUnknown)
        assertFalse(Problem.Server(409, "stale").outcomeUnknown)
        assertFalse(Problem.NotMcas(404).outcomeUnknown)
    }

    @Test
    fun `when several addresses were tried the most telling failure wins`() {
        // localhost on IPv6 refused, on IPv4 the certificate was not trusted: OkHttp throws the first, keeps the rest.
        val refused = ConnectException("Failed to connect to localhost/[0:0:0:0:0:0:0:1]:443")
        refused.addSuppressed(SSLHandshakeException("PKIX path building failed").apply { initCause(java.security.cert.CertificateException("no path")) })
        assertEquals(Problem.CertificateUntrusted, Problem.of(refused))
        assertEquals(Problem.Unreachable, Problem.of(ConnectException("refused").apply { addSuppressed(ConnectException("refused too")) }))
    }

    @Test
    fun `causes are found when wrapped`() {
        assertEquals(Problem.HostNotFound, Problem.of(RuntimeException("engine failed", IllegalStateException(UnknownHostException("x")))))
        assertEquals(Problem.Unreachable, Problem.of(McasException(Problem.Unreachable)))
    }

    @Test
    fun `only a revoked or unknown token ends the pairing`() {
        assertTrue(Problem.Server(401, "device_revoked").pairingInvalid)
        assertTrue(Problem.Server(401, "unauthorized").pairingInvalid)
        assertFalse(Problem.Server(403, "device_forbidden").pairingInvalid)
        assertFalse(Problem.Server(401, "invalid_credentials").pairingInvalid)
    }
}
