package io.github.kaleb233.mcas.data

import com.mcas.core.api.CatalogDto
import com.mcas.core.api.Endpoints
import com.mcas.core.store.queryOne
import com.mcas.core.sync.SyncTables
import io.github.kaleb233.mcas.client.LiveEvent
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.local.LocalApi
import io.github.kaleb233.mcas.local.LocalDatabase
import io.github.kaleb233.mcas.local.SyncEngine
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the visible screens reload after a change somewhere else. */
sealed interface Update {
    /** Everything may have changed (reconnected with a newer state, or a backup was restored). */
    data object All : Update

    /** Rows of these tables were written by the web app or another device. */
    data class Tables(val tables: Set<String>) : Update
}

/**
 * Where the data lives while the app runs (ADR 0016): the paired server ([RemoteConnection]) or the phone's own
 * database ([LocalConnection]), alone or in step with a server. Both answer the same [api] and keep the catalogue
 * (names of foods, tags, …) at hand.
 */
sealed class Connection(protected val scope: CoroutineScope) {
    abstract val api: McasApi

    /** The paired server; null in standalone mode, and as long as a synced phone has lost its pairing. */
    abstract val server: ServerLink?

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

    /** Loads the catalogue unless it is there or on its way. */
    protected fun ensureCatalog() {
        if (_catalog.value == null && catalogJob?.isActive != true) refreshCatalog()
    }

    /** The catalogue for a form that cannot do without it: loaded now if the app could not do that before, and the form hears why not. */
    suspend fun needCatalog(): CatalogDto = _catalog.value ?: api.get(Endpoints.catalog).also { _catalog.value = it }

    /** Puts a catalogue row the app has just created into the cached catalogue at once. */
    fun updateCatalog(change: (CatalogDto) -> CatalogDto) {
        _catalog.value?.let { _catalog.value = change(it) }
    }

    /** The app is visible: only then it talks to the server by itself (battery, privacy). */
    abstract fun start()

    /** The app was left. */
    abstract fun stop()

    /** "Try again" on a screen, or the network is back: reconnects at once where there is something to reconnect. */
    abstract fun retry()

    open fun close() {
        scope.cancel()
    }

    /** Something was written that the visible screens did not write themselves. */
    fun changed(update: Update) {
        _updates.tryEmit(update)
    }

    companion object {
        val CATALOG_TABLES = setOf("containers", "food_items", "tags", "medication_defs", "symptom_defs", "lab_tests", "usual_meals")
    }
}

/** Client mode: every call goes to the paired server, its live events say what changed elsewhere. */
class RemoteConnection(override val server: ServerLink, scope: CoroutineScope) : Connection(scope) {
    override val api: McasApi get() = server.api
    val pairing: StoredPairing get() = server.pairing

    private var lastRev: Long? = null

    init {
        scope.launch {
            server.live.events.collect { event ->
                when (event) {
                    is LiveEvent.Ready -> {
                        val before = lastRev
                        lastRev = event.rev
                        if (before != null && event.rev != before) {
                            changed(Update.All)
                            refreshCatalog()
                        }
                        // Each time: the server may have been updated since.
                        server.refreshStatus()
                    }
                    is LiveEvent.Change -> {
                        lastRev = maxOf(lastRev ?: 0, event.rev)
                        if (server.isNews(event)) changed(Update.Tables(event.tables.toSet()))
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

    override fun start() {
        // Not there yet if Android started the app for a reminder. The status comes with the first live event.
        ensureCatalog()
        server.live.start()
    }

    override fun stop() = server.live.stop()

    override fun retry() = server.live.retryNow()

    override fun close() {
        super.close()
        server.close()
    }
}

/** The sync of the phone's database (ADR 0022): [engine] runs it over [link], which is null while the pairing is lost. */
class Sync(val link: ServerLink?, val engine: SyncEngine)

/**
 * The phone's own database (ADR 0021), answered by [LocalApi] in the phone's time zone. In standalone mode nobody else
 * writes. With [sync], the engine keeps it in step with the server: every screen still reads and writes here and
 * reloads what the sync brings; an edit that meets a change of the server becomes a question.
 */
class LocalConnection(
    val database: LocalDatabase,
    scope: CoroutineScope,
    clock: () -> Long,
    zone: () -> ZoneId,
    private val io: CoroutineDispatcher,
    /** Null in standalone mode. */
    val sync: Sync? = null,
) : Connection(scope) {
    override val api: McasApi = LocalApi(database, clock, zone, io, clash = sync?.engine?.phone)
    override val server: ServerLink? get() = sync?.link

    init {
        scope.launch {
            database.committed.collect { commit ->
                // The app's own writes are no news to its screens.
                if (commit.bySync) changed(Update.Tables(commit.tables))
                if (commit.tables.any { it in CATALOG_TABLES }) refreshCatalog()
            }
        }
        sync?.link?.let { link ->
            scope.launch {
                link.live.events.collect { event ->
                    when (event) {
                        is LiveEvent.Ready -> {
                            link.refreshStatus()
                            sync.engine.soon()
                        }
                        is LiveEvent.Change -> if (link.isNews(event)) sync.engine.soon()
                        LiveEvent.Reset -> sync.engine.now()
                    }
                }
            }
        }
    }

    /** When the row [id] of [table] was deleted, on this phone or – with sync – elsewhere. Null: it was not, or the phone cannot say. */
    suspend fun deletedAt(table: String, id: String): Long? = try {
        val name = checkNotNull(SyncTables.byName(table)).name
        withContext(io) { database.read { sql -> sql.queryOne("SELECT updatedAt FROM $name WHERE id = ? AND deleted = 1", id) { it.getLong(1) } } }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /** The data was replaced (a backup restored, the state before it brought back, or the server's data loaded again). */
    fun reloaded() {
        changed(Update.All)
        refreshCatalog()
        sync?.engine?.resume(other = true)
    }

    override fun start() {
        sync?.link?.live?.start()
        sync?.engine?.start()
    }

    override fun stop() {
        sync?.link?.live?.stop()
        sync?.engine?.stop()
    }

    /** The screens load by themselves; only the sync has something to reconnect. */
    override fun retry() {
        sync?.link?.live?.retryNow()
        sync?.engine?.retry()
    }

    /** Waits for a statement that is running; call it off the main thread. */
    override fun close() {
        super.close()
        sync?.link?.close()
        database.close()
    }
}
