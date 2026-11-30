package io.github.kaleb233.mcas.client

import java.net.URI
import java.util.Locale

/**
 * Where the server is: scheme, host, port and an optional base path, normalised so that the same server always gives
 * the same text (`https://mcas.example.org`, `http://192.168.1.20:8420`). The pairing is bound to it.
 */
data class ServerAddress(val https: Boolean, val host: String, val port: Int? = null, val basePath: String = "") {
    init {
        require(host.isNotBlank()) { "host is empty" }
        require(port == null || port in 1..65535) { "port out of range" }
        require(basePath.isEmpty() || basePath.startsWith("/") && !basePath.endsWith("/")) { "base path must start, but not end, with /" }
    }

    val scheme: String get() = if (https) "https" else "http"

    /** Scheme, host and port – no path. */
    val origin: String
        get() {
            val bracketed = if (':' in host) "[$host]" else host
            val defaultPort = if (https) 443 else 80
            return if (port == null || port == defaultPort) "$scheme://$bracketed" else "$scheme://$bracketed:$port"
        }

    /** What every API path is appended to. */
    val baseUrl: String get() = origin + basePath

    /** For display: without scheme, as typed (`mcas.example.org:8443`). */
    val withoutScheme: String get() = baseUrl.substringAfter("://")

    override fun toString() = baseUrl

    companion object {
        /**
         * Reads what a person typed or a pairing link carried. A scheme in [text] wins over [https]; without one,
         * [https] decides. Null if the text is not a server address (no host, a query, user info, another scheme).
         */
        fun parse(text: String, https: Boolean = true): ServerAddress? {
            val trimmed = text.trim()
            if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return null
            val schemeEnd = trimmed.indexOf("://")
            val scheme = if (schemeEnd >= 0) trimmed.substring(0, schemeEnd).lowercase(Locale.ROOT) else if (https) "https" else "http"
            if (scheme != "http" && scheme != "https") return null
            val rest = (if (schemeEnd >= 0) trimmed.substring(schemeEnd + 3) else trimmed).trimEnd('/')
            if (rest.isEmpty() || rest.startsWith("/") || rest.endsWith(":")) return null
            val uri = runCatching { URI("$scheme://$rest") }.getOrNull() ?: return null
            if (uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null) return null
            // java.net.URI leaves the host empty for names it finds unusual (an underscore, as in many homelab
            // host names); then host and port come from the authority as typed.
            val authority = uri.rawAuthority ?: return null
            if ('@' in authority) return null
            val (rawHost, rawPort) = uri.host?.let { it to uri.port.takeIf { p -> p != -1 } } ?: splitAuthority(authority) ?: return null
            val host = rawHost.removeSurrounding("[", "]").lowercase(Locale.ROOT).takeIf { it.isNotEmpty() } ?: return null
            if (rawPort != null && rawPort !in 1..65535) return null
            val port = rawPort.takeIf { it != (if (scheme == "https") 443 else 80) }
            val path = uri.rawPath.orEmpty().trimEnd('/')
            return ServerAddress(scheme == "https", host, port, path)
        }

        private fun splitAuthority(authority: String): Pair<String, Int?>? {
            val colon = authority.lastIndexOf(':')
            if (colon < 0 || authority.endsWith("]")) return authority to null
            val port = authority.substring(colon + 1).toIntOrNull() ?: return null
            return authority.substring(0, colon) to port
        }
    }
}
