package io.github.kaleb233.mcas.data

import com.mcas.core.api.Endpoint
import com.mcas.core.api.Endpoints
import com.mcas.core.api.InfoDto
import io.github.kaleb233.mcas.client.Answer
import io.github.kaleb233.mcas.client.LiveConnection
import io.github.kaleb233.mcas.client.LiveEvent
import io.github.kaleb233.mcas.client.LiveState
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.get
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.ZoneId
import kotlin.math.abs

/** How this phone's clock and zone relate to the server's – entries carry phone times. */
data class ServerStatus(val info: InfoDto, val clockSkewMs: Long, val phoneZone: String) {
    /** The server refuses rows dated more than five minutes ahead; warn early. */
    val clockOff: Boolean get() = abs(clockSkewMs) > 2 * 60_000

    val zoneDiffers: Boolean get() = info.timeZone != phoneZone
}

/**
 * The line to the paired server: its API (whose failures are watched for a revoked pairing), the live connection and
 * the server's status. Client mode works on it directly, a phone with its own database syncs over it.
 */
class ServerLink(
    val pairing: StoredPairing,
    private val remote: McasApi,
    private val scope: CoroutineScope,
    private val clock: () -> Long,
    private val phoneZone: () -> ZoneId,
    private val onPairingInvalid: (Problem.Server) -> Unit = {},
) {
    val api: McasApi = WatchedApi(remote) { problem -> if (problem is Problem.Server && problem.pairingInvalid) onPairingInvalid(problem) }

    val live = LiveConnection(remote, scope)
    val liveState: StateFlow<LiveState> get() = live.state

    private val _status = MutableStateFlow<ServerStatus?>(null)
    val status: StateFlow<ServerStatus?> = _status.asStateFlow()

    private val ownSource = "device:${pairing.deviceId}"

    /** Whether someone else wrote it: what this phone sent is no news to it. */
    fun isNews(event: LiveEvent.Change): Boolean = event.sources.any { it != ownSource }

    /** Server version, zone and the clock difference (round trip halved). */
    fun refreshStatus() {
        scope.launch {
            runCatching {
                val sent = clock()
                val info = api.get(Endpoints.info)
                val received = clock()
                _status.value = ServerStatus(info, info.serverTime - (sent + received) / 2, phoneZone().id)
            }
        }
    }

    /**
     * Disconnects this phone at the server (`DELETE /api/devices/me`); null when it is disconnected there, also if it
     * was before.
     */
    suspend fun unpair(): Problem? = try {
        api.call(Endpoints.unpair, Unit)
        null
    } catch (e: McasException) {
        e.problem.takeUnless { it is Problem.Server && it.pairingInvalid }
    }

    fun close() {
        live.stop()
        (remote as? AutoCloseable)?.close()
    }
}

/** Passes every failure to [watch] before it reaches the caller. */
private class WatchedApi(private val api: McasApi, private val watch: (Problem) -> Unit) : McasApi {
    override suspend fun <I, O> call(endpoint: Endpoint<I, O>, input: I, path: Map<String, String>, query: Map<String, String?>, editedAt: Long?): Answer<O> =
        try {
            api.call(endpoint, input, path, query, editedAt)
        } catch (e: McasException) {
            watch(e.problem)
            throw e
        }

    override fun events(): Flow<LiveEvent> = api.events()
}
