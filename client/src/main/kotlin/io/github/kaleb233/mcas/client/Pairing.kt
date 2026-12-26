package io.github.kaleb233.mcas.client

import com.mcas.core.PairingLink
import com.mcas.core.api.API_VERSION
import com.mcas.core.api.Endpoints
import com.mcas.core.api.InfoDto
import com.mcas.core.api.PairInput
import com.mcas.core.api.PairResultDto

/** Which servers this app works with (ADR 0020). */
object Compatibility {
    /** The oldest server revision with everything client mode relies on (protocol in `core`, `critical`). */
    const val MIN_REVISION = 2

    /** The server revision that lets the app change the regular medication, with notes about its intakes (ADR 0023). */
    const val STANDING_REVISION = 4

    /** The server revision with the evening answer and the usual meals (ADR 0024). */
    const val EVENING_REVISION = 5

    /** The server revision with trials (ADR 0025). */
    const val TRIALS_REVISION = 6

    /** The server revision that syncs everything the app keeps (ADR 0022): trials came last. */
    const val SYNC_REVISION = TRIALS_REVISION

    /** Why the server at hand does not fit, or null; with [sync] it also has to sync with a phone's own database. */
    fun problem(info: InfoDto, sync: Boolean = false): Problem? = problem(info, if (sync) SYNC_REVISION else MIN_REVISION)

    /** Why the server at hand does not fit for something that came with the revision [needed], or null. */
    fun problem(info: InfoDto, needed: Int): Problem? = when {
        info.apiVersion != API_VERSION || info.apiRevision < needed -> Problem.Incompatible(info.apiVersion, info.apiRevision, info.version, needed)
        info.needsSetup -> Problem.NeedsSetup
        else -> null
    }
}

/** What a successful pairing leaves the app: everything it needs to talk to the server from now on. */
data class Paired(val address: ServerAddress, val trust: TrustMode, val deviceId: String, val token: String, val info: InfoDto)

/**
 * Pairing in two steps, so the person sees which server they are about to trust before the code is spent:
 * [check] the address, then [pair] with the one-time code. Both use a client without token.
 */
class Pairing(private val connect: (ServerAddress, TrustMode) -> McasApi = { address, trust -> RemoteApi(address, null, trust) }) {
    /** With [sync], the server also has to be one that syncs. */
    suspend fun check(address: ServerAddress, trust: TrustMode, sync: Boolean = false): InfoDto {
        val api = connect(address, trust)
        try {
            val info = api.get(Endpoints.info)
            Compatibility.problem(info, sync)?.let { throw McasException(it) }
            return info
        } finally {
            (api as? AutoCloseable)?.close()
        }
    }

    suspend fun pair(address: ServerAddress, trust: TrustMode, code: String, deviceName: String, appVersion: String): Paired {
        val api = connect(address, trust)
        try {
            val input = PairInput(PairingLink.normalizeCode(code), deviceName.trim(), platform = "android", appVersion = appVersion)
            val result: PairResultDto = api.call(Endpoints.pair, input).value
            Compatibility.problem(result.info)?.let { throw McasException(it) }
            return Paired(address, trust, result.deviceId, result.token, result.info)
        } finally {
            (api as? AutoCloseable)?.close()
        }
    }
}
