package io.github.kaleb233.mcas.client

import com.mcas.core.api.ErrorCodes
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.PortUnreachableException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.net.UnknownServiceException
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import kotlinx.serialization.json.JsonElement

/**
 * Why a call failed, told apart so the app can say what to do about it. [outcomeUnknown] marks failures after which
 * the server may have carried the request out anyway: a write is then sent again with exactly the same data (the
 * client id makes that safe, ADR 0018) before anything else.
 */
sealed interface Problem {
    val outcomeUnknown: Boolean get() = false

    /** The name does not resolve (typo, no network, or a name only the home network or VPN knows). */
    data object HostNotFound : Problem

    /** Nothing answers at the address: refused, no route, network down. The request did not leave the phone. */
    data object Unreachable : Problem

    /** No answer in time; [outcomeUnknown] once the request may have been sent. */
    data class Timeout(override val outcomeUnknown: Boolean) : Problem

    /** The connection broke while waiting for the answer. */
    data object ConnectionLost : Problem {
        override val outcomeUnknown get() = true
    }

    /** HTTPS with a certificate the phone does not trust (self-signed, own CA not installed). */
    data object CertificateUntrusted : Problem

    /** The certificate is trusted but issued for another name (often: old certificates without a SAN entry). */
    data object CertificateNameMismatch : Problem

    /** The TLS handshake failed otherwise, e.g. HTTPS sent to a port that speaks plain HTTP. */
    data object TlsFailed : Problem

    /** Android's network security policy refused plain HTTP to this address. */
    data object CleartextBlocked : Problem

    /** The server answered with a redirect, which the app never follows (the pairing is bound to one address). */
    data class Redirected(val location: String?, val toHttps: Boolean) : Problem

    /** Something other than the MCAS API answered: a proxy's error page, a router, another service. */
    data class NotMcas(val status: Int) : Problem {
        override val outcomeUnknown get() = status >= 500
    }

    /** The server answered with an error ([ErrorCodes]) and what there is to say about it; 5xx may have happened after the write. */
    data class Server(val status: Int, val code: String, val message: String? = null, val details: JsonElement? = null) : Problem {
        override val outcomeUnknown get() = status >= 500

        /** The token no longer works: the device was disconnected in the web app or the data was replaced. */
        val pairingInvalid: Boolean get() = status == 401 && (code == ErrorCodes.DEVICE_REVOKED || code == ErrorCodes.UNAUTHORIZED)

        /**
         * The sync stopped: the server has other data than the phone last saw, e.g. from a restored backup
         * (ADR 0022). The person decides how to go on.
         */
        val dataReplaced: Boolean get() = status == 409 && code == ErrorCodes.EPOCH_CHANGED
    }

    /** The server speaks another API level or is older than this app needs: revision [needed] at least (ADR 0020). */
    data class Incompatible(val apiVersion: Int, val apiRevision: Int, val serverVersion: String, val needed: Int = Compatibility.MIN_REVISION) : Problem

    /** The server has no account yet: set it up in the browser first. */
    data object NeedsSetup : Problem

    /** An answer the app could not read although it came from the API (should not happen). */
    data class Unreadable(val detail: String) : Problem

    /**
     * The phone's own database (standalone mode, ADR 0021) failed. Its writes are transactions: a failed one is
     * rolled back, so nothing is half saved and the outcome is known.
     */
    data class Local(val reason: LocalReason, val detail: String? = null) : Problem

    companion object {
        /**
         * The problem behind an exception of the HTTP stack. Ktor and OkHttp wrap their causes differently, so causes
         * and suppressed exceptions are searched; the most telling problem wins (a certificate before "unreachable").
         */
        fun of(error: Throwable): Problem {
            val chain = related(error)
            fun has(predicate: (Throwable) -> Boolean) = chain.any(predicate)
            return when {
                has { it is McasException } -> chain.firstNotNullOf { (it as? McasException)?.problem }
                has { it is UnknownServiceException && it.message.orEmpty().contains("CLEARTEXT", ignoreCase = true) } -> CleartextBlocked
                has { it is UnknownHostException } -> HostNotFound
                has { it is SSLPeerUnverifiedException } -> CertificateNameMismatch
                has { it is CertPathValidatorException || it is CertificateException } -> CertificateUntrusted
                has { it is SSLHandshakeException && it.message.orEmpty().contains("trust", ignoreCase = true) } -> CertificateUntrusted
                has { it is SSLException } -> TlsFailed
                has { it is ConnectException || it is NoRouteToHostException || it is PortUnreachableException } -> Unreachable
                has(::isConnectTimeout) -> Timeout(outcomeUnknown = false)
                has { it is SocketTimeoutException || it is InterruptedIOException || it.isKtorTimeout() } -> Timeout(outcomeUnknown = true)
                has { it is EOFException || it is SocketException || it is IOException } -> ConnectionLost
                else -> ConnectionLost
            }
        }

        /**
         * The exception, its causes and what it suppressed: OkHttp throws the failure of the first address it tried
         * and keeps those of further addresses there – e.g. "refused" on IPv6 with the certificate problem of IPv4.
         */
        private fun related(error: Throwable): List<Throwable> {
            val seen = LinkedHashSet<Throwable>()
            fun visit(e: Throwable, depth: Int) {
                if (depth > 8 || !seen.add(e)) return
                e.cause?.let { visit(it, depth + 1) }
                e.suppressed.forEach { visit(it, depth + 1) }
            }
            visit(error, 0)
            return seen.toList()
        }

        private fun isConnectTimeout(error: Throwable): Boolean =
            error.javaClass.name == "io.ktor.client.network.sockets.ConnectTimeoutException" ||
                error is SocketTimeoutException && error.message.orEmpty().contains("connect", ignoreCase = true)

        /** Ktor's own timeouts (request and socket) are not SocketTimeoutExceptions on every engine. */
        private fun Throwable.isKtorTimeout(): Boolean =
            javaClass.name == "io.ktor.client.plugins.HttpRequestTimeoutException" ||
                javaClass.name == "io.ktor.client.network.sockets.SocketTimeoutException"
    }
}

/** Why the phone's own database failed. */
enum class LocalReason {
    /** The phone's storage is full. */
    StorageFull,

    /** Reading or writing failed otherwise (storage error, a file that cannot be opened). */
    Failed,

    /** The file is damaged or not a database of this app. */
    Damaged,

    /** The data was written by a newer version of the app. */
    NewerApp,
}

/** A failed call with its [problem]. */
class McasException(val problem: Problem, cause: Throwable? = null) : Exception(problem.toString(), cause)
