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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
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
import kotlin.math.abs

sealed interface SessionState {
    data object Loading : SessionState

    data object Unpaired : SessionState

    data class Paired(val connection: Connection) : SessionState
}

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
 * The paired server while the app runs: the API (whose failures are watched for a revoked pairing), the catalogue,
 * the live connection and what changed elsewhere.
 */
class Connection(
    val pairing: StoredPairing,
    private val remote: McasApi,
    private val scope: CoroutineScope,
    private val clock: () -> Long,
    private val phoneZone: () -> String,
    private val onPairingInvalid: (Problem.Server) -> Unit,
) {
    val api: McasApi = WatchedApi(remote) { problem -> if (problem is Problem.Server && problem.pairingInvalid) onPairingInvalid(problem) }
    private val ownSource = "device:${pairing.deviceId}"

    val live = LiveConnection(remote, scope)
    val liveState: StateFlow<LiveState> get() = live.state

    private val _catalog = MutableStateFlow<CatalogDto?>(null)
    val catalog: StateFlow<CatalogDto?> = _catalog.asStateFlow()

    private val _status = MutableStateFlow<ServerStatus?>(null)
    val status: StateFlow<ServerStatus?> = _status.asStateFlow()

    private val _updates = MutableSharedFlow<Update>(extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val updates: SharedFlow<Update> = _updates.asSharedFlow()

    private var lastRev: Long? = null
    private var catalogJob: Job? = null

    init {
        scope.launch {
            live.events.collect { event ->
                when (event) {
                    is LiveEvent.Ready -> {
                        val before = lastRev
                        lastRev = event.rev
                        if (before != null && event.rev != before) {
                            _updates.emit(Update.All)
                            refreshCatalog()
                        }
                        if (before == null) refreshStatus()
                    }
                    is LiveEvent.Change -> {
                        lastRev = maxOf(lastRev ?: 0, event.rev)
                        if (event.sources.any { it != ownSource }) _updates.emit(Update.Tables(event.tables.toSet()))
                        if (event.tables.any { it in CATALOG_TABLES }) refreshCatalog()
                    }
                    LiveEvent.Reset -> {
                        _updates.emit(Update.All)
                        refreshCatalog()
                    }
                }
            }
        }
    }

    /** Loads the catalogue (names of foods, tags, …) again; failures keep the last one. */
    fun refreshCatalog() {
        if (catalogJob?.isActive == true) return
        catalogJob = scope.launch { runCatching { _catalog.value = api.get(Endpoints.catalog) } }
    }

    /** Server version, zone and the clock difference (round trip halved). */
    fun refreshStatus() {
        scope.launch {
            runCatching {
                val sent = clock()
                val info = api.get(Endpoints.info)
                val received = clock()
                _status.value = ServerStatus(info, info.serverTime - (sent + received) / 2, phoneZone())
            }
        }
    }

    /** Puts a catalogue row the app has just created into the cached catalogue at once. */
    fun updateCatalog(change: (CatalogDto) -> CatalogDto) {
        _catalog.value?.let { _catalog.value = change(it) }
    }

    fun close() {
        live.stop()
        scope.cancel()
        (remote as? AutoCloseable)?.close()
    }

    companion object {
        val CATALOG_TABLES = setOf("containers", "food_items", "tags", "medication_defs", "symptom_defs", "lab_tests")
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

/**
 * Whether and with which server the app is paired. The pairing is only removed when the person decides so – a
 * revoked token shows [invalid] instead (ADR 0017: never silently).
 */
class Session(
    private val store: PairingStore,
    private val appScope: CoroutineScope,
    private val connect: (StoredPairing) -> McasApi,
    private val clock: () -> Long = System::currentTimeMillis,
    private val phoneZone: () -> String = { java.time.ZoneId.systemDefault().id },
) {
    private val _state = MutableStateFlow<SessionState>(SessionState.Loading)
    val state: StateFlow<SessionState> = _state.asStateFlow()

    private val _invalid = MutableStateFlow<Problem.Server?>(null)
    val invalid: StateFlow<Problem.Server?> = _invalid.asStateFlow()

    val connection: Connection? get() = (state.value as? SessionState.Paired)?.connection

    suspend fun load() {
        val pairing = store.load()
        _state.value = if (pairing == null) SessionState.Unpaired else SessionState.Paired(open(pairing))
    }

    suspend fun paired(pairing: StoredPairing) {
        store.save(pairing)
        connection?.close()
        _invalid.value = null
        _state.value = SessionState.Paired(open(pairing))
    }

    /** Disconnects at the server (`DELETE /api/devices/me`); the pairing stays when that fails, unless [force]. */
    suspend fun disconnect(force: Boolean = false): Problem? {
        val current = connection ?: return null
        val problem = try {
            current.api.call(Endpoints.unpair, Unit)
            null
        } catch (e: McasException) {
            // Already disconnected in the web app: nothing left to do at the server.
            e.problem.takeUnless { it is Problem.Server && it.pairingInvalid }
        }
        if (problem != null && !force) return problem
        forget()
        return null
    }

    /** Removes the pairing from this phone only (after "pair again" or a forced disconnect). */
    suspend fun forget() {
        connection?.close()
        store.clear()
        _invalid.value = null
        _state.value = SessionState.Unpaired
    }

    private fun open(pairing: StoredPairing): Connection {
        val scope = CoroutineScope(appScope.coroutineContext + SupervisorJob(appScope.coroutineContext[Job]))
        return Connection(pairing, connect(pairing), scope, clock, phoneZone) { problem -> _invalid.value = problem }.also {
            it.refreshCatalog()
            it.refreshStatus()
        }
    }
}
