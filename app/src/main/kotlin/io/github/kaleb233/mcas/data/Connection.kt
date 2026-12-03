package io.github.kaleb233.mcas.data

import com.mcas.core.api.CatalogDto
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
import io.github.kaleb233.mcas.local.LocalApi
import io.github.kaleb233.mcas.local.LocalDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.ZoneId
import kotlin.math.abs

/** What the visible screens reload after a change somewhere else. */
sealed interface Update {
    /** Everything may have changed (reconnected with a newer state, or a backup was restored). */
    data object All : Update

    /** Rows of these tables were written by the web app or another device. */
    data class Tables(val tables: Set<String>) : Update
}

/** How this phone's clock and zone relate to the server's – entries carry phone times. */
data class ServerStatus(val info: InfoDto, val clockSkewMs: Long, val phoneZone: String) {
    /** The server refuses rows dated more than five minutes ahead; warn early. */
    val clockOff: Boolean get() = abs(clockSkewMs) > 2 * 60_000

    val zoneDiffers: Boolean get() = info.timeZone != phoneZone
}

/**
 * Where the data lives while the app runs (ADR 0016): the paired server ([RemoteConnection]) or the phone's own
 * database in standalone mode ([LocalConnection]). Both answer the same [api] and keep the catalogue (names of foods,
 * tags, …) at hand.
 */
sealed class Connection(protected val scope: CoroutineScope) {
    abstract val api: McasApi

    private val _catalog = MutableStateFlow<CatalogDto?>(null)
    val catalog: StateFlow<CatalogDto?> = _catalog.asStateFlow()

    private val _updates = MutableSharedFlow<Update>(extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** What the visible screens reload: changes made elsewhere, or everything after a restored backup. */
    val updates: SharedFlow<Update> = _updates.asSharedFlow()

    private var catalogJob: Job? = null
    private var catalogAgain = false

    /** Loads the catalogue again; failures keep the last one. A request while one runs loads once more afterwards. */
    fun refreshCatalog() {
        if (catalogJob?.isActive == true) {
            catalogAgain = true
            return
        }
        catalogJob = scope.launch {
            do {
                catalogAgain = false
                try {
                    _catalog.value = api.get(Endpoints.catalog)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Keeps the last catalogue; the screens show their own errors.
                }
            } while (catalogAgain)
        }
    }

    /** Puts a catalogue row the app has just created into the cached catalogue at once. */
    fun updateCatalog(change: (CatalogDto) -> CatalogDto) {
        _catalog.value?.let { _catalog.value = change(it) }
    }

    /** "Try again" on a screen: reconnects at once where there is something to reconnect. */
    abstract fun retry()

    open fun close() {
        scope.cancel()
    }

    protected fun changed(update: Update) {
        _updates.tryEmit(update)
    }

    companion object {
        val CATALOG_TABLES = setOf("containers", "food_items", "tags", "medication_defs", "symptom_defs", "lab_tests")
    }
}

/**
 * The paired server: the API (whose failures are watched for a revoked pairing), the live connection, the server's
 * status and what changed elsewhere.
 */
class RemoteConnection(
    val pairing: StoredPairing,
    private val remote: McasApi,
    scope: CoroutineScope,
    private val clock: () -> Long,
    private val phoneZone: () -> ZoneId,
    private val onPairingInvalid: (Problem.Server) -> Unit,
) : Connection(scope) {
    override val api: McasApi = WatchedApi(remote) { problem -> if (problem is Problem.Server && problem.pairingInvalid) onPairingInvalid(problem) }
    private val ownSource = "device:${pairing.deviceId}"

    val live = LiveConnection(remote, scope)
    val liveState: StateFlow<LiveState> get() = live.state

    private val _status = MutableStateFlow<ServerStatus?>(null)
    val status: StateFlow<ServerStatus?> = _status.asStateFlow()

    private var lastRev: Long? = null

    init {
        scope.launch {
            live.events.collect { event ->
                when (event) {
                    is LiveEvent.Ready -> {
                        val before = lastRev
                        lastRev = event.rev
                        if (before != null && event.rev != before) {
                            changed(Update.All)
                            refreshCatalog()
                        }
                        if (before == null) refreshStatus()
                    }
                    is LiveEvent.Change -> {
                        lastRev = maxOf(lastRev ?: 0, event.rev)
                        // The app's own writes are no news to its screens.
                        if (event.sources.any { it != ownSource }) changed(Update.Tables(event.tables.toSet()))
                        if (event.tables.any { it in CATALOG_TABLES }) refreshCatalog()
                    }
                    LiveEvent.Reset -> {
                        changed(Update.All)
                        refreshCatalog()
                    }
                }
            }
        }
    }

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

    override fun retry() = live.retryNow()

    override fun close() {
        live.stop()
        super.close()
        (remote as? AutoCloseable)?.close()
    }
}

/**
 * Standalone mode (ADR 0021): the phone's own database, answered by [LocalApi] in the phone's time zone. Nobody else
 * writes, so nothing arrives from elsewhere; the catalogue follows the app's own changes, and a restored backup
 * reloads everything ([reloaded]).
 */
class LocalConnection(
    val database: LocalDatabase,
    scope: CoroutineScope,
    clock: () -> Long,
    zone: () -> ZoneId,
    io: CoroutineDispatcher,
) : Connection(scope) {
    override val api: McasApi = LocalApi(database, clock, zone, io)

    init {
        scope.launch {
            database.committed.collect { tables -> if (tables.any { it in CATALOG_TABLES }) refreshCatalog() }
        }
    }

    /** The data was replaced (a backup restored, or the state before it brought back). */
    fun reloaded() {
        changed(Update.All)
        refreshCatalog()
    }

    /** Nothing to reconnect: the screens load again by themselves. */
    override fun retry() = Unit

    /** Waits for a statement that is running; call it off the main thread. */
    override fun close() {
        super.close()
        database.close()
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
