package io.github.kaleb233.mcas.data

import com.mcas.core.api.Endpoints
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.local.JoinPreview
import io.github.kaleb233.mcas.local.LoadProgress
import io.github.kaleb233.mcas.local.LocalDatabase
import io.github.kaleb233.mcas.local.LocalErrors
import io.github.kaleb233.mcas.local.LocalStore
import io.github.kaleb233.mcas.local.LocalStoreException
import io.github.kaleb233.mcas.local.Refusal
import io.github.kaleb233.mcas.local.ServerLoad
import io.github.kaleb233.mcas.local.SyncEngine
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface SessionState {
    data object Loading : SessionState

    /** Neither standalone nor paired: the setup shows. */
    data object NotSetUp : SessionState

    data class Ready(
        val connection: Connection,
        /**
         * The data is on this phone only, but the phone is paired with a server: the person has not started to join the
         * two yet ([Session.join]). Null in the other modes.
         */
        val joins: StoredPairing? = null,
    ) : SessionState

    /** The server's data is being loaded onto this phone; everything stays as it was until that is complete. */
    data class Fetching(val fetch: Fetch) : SessionState

    /**
     * The phone's database cannot be opened: damaged, written by a newer app, or the storage is full or failing.
     * Nothing is deleted unless the person decides so; they can try again, restore a backup, keep a copy of the file
     * or start again – with [pairing], the data can be loaded from the server again instead.
     */
    data class Unavailable(val problem: Problem.Local, val pairing: StoredPairing? = null) : SessionState
}

/**
 * Loading the server's data into a new database on this phone ([ServerLoad]), as the loading page shows it. Giving up
 * leads back to [before].
 */
class Fetch internal constructor(
    internal val pairing: StoredPairing,
    internal val before: SessionState,
    internal val load: ServerLoad,
    private val remote: McasApi,
) {
    val progress: StateFlow<LoadProgress> get() = load.progress

    internal val failure = MutableStateFlow<Problem?>(null)

    /** Why loading stopped; trying again goes on from there. */
    val problem: StateFlow<Problem?> = failure.asStateFlow()

    /** The phone has data already: it stays as the previous state. */
    val replaces: Boolean get() = before is SessionState.Unavailable || (before as? SessionState.Ready)?.connection is LocalConnection

    internal var job: Job? = null

    internal fun close() {
        (remote as? AutoCloseable)?.close()
    }
}

/** A backup the person chose, after its checks. */
sealed interface BackupCheck {
    /** Usable: waits (checked, on the current schema) for [Session.startFrom] or [Session.restore]. */
    data class Ready(val backup: LocalStore.Prepared) : BackupCheck

    data class Refused(val reason: Refusal) : BackupCheck

    /** The phone could not check it (storage full or failing, the file could not be read). */
    data class Failed(val problem: Problem.Local) : BackupCheck
}

/**
 * The mode the app runs in and its [Connection] (ADR 0016). The phone's database exists ([LocalStore]): the data is
 * on this phone, in step with a server if the database says so (ADR 0022) – if it does not, a pairing waits for the
 * person to [join] both. There is none, but a pairing: client mode – or the data has to be loaded first, if the person
 * wants it here. A pairing is only removed when the person decides so; a revoked token shows [invalid] or stops the sync
 * instead (ADR 0017: never silently). Changes of the mode and of the phone's files run one at a time, their file work off
 * the main thread.
 */
class Session(
    private val store: PairingStore,
    private val local: LocalStore,
    private val appScope: CoroutineScope,
    private val connect: (StoredPairing) -> McasApi,
    private val clock: () -> Long = System::currentTimeMillis,
    private val phoneZone: () -> ZoneId = ZoneId::systemDefault,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    /** Whether someone looks at the app; if not (a reminder), the server is only asked for what the reminder needs. */
    private val visible: () -> Boolean = { true },
) {
    private val _state = MutableStateFlow<SessionState>(SessionState.Loading)
    val state: StateFlow<SessionState> = _state.asStateFlow()

    private val _invalid = MutableStateFlow<Problem.Server?>(null)
    val invalid: StateFlow<Problem.Server?> = _invalid.asStateFlow()

    private val changing = Mutex()

    val connection: Connection? get() = (state.value as? SessionState.Ready)?.connection

    suspend fun load() = changing.withLock {
        closeCurrent()
        val pairing = store.load()
        _state.value = when {
            withContext(io) { local.exists() } -> reopenLocal(pairing)
            pairing == null -> SessionState.NotSetUp
            // The data that was to be joined is gone; the server's is not loaded unasked.
            pairing.waiting -> SessionState.NotSetUp.also { store.clear() }
            // The app was stopped before the data was here: loaded anew.
            pairing.sync -> startFetch(pairing, SessionState.Ready(openRemote(pairing.copy(sync = false))))
            else -> SessionState.Ready(openRemote(pairing))
        }
    }

    /** Whether standalone mode works on this phone: its SQLite library loads. */
    suspend fun standaloneAvailable(): Boolean = withContext(io) { local.available() }

    /**
     * The phone was paired: client mode, or the data is loaded first ([StoredPairing.sync]). A synced phone that was
     * paired again goes on with the data it has. One that keeps its data to itself goes on doing so until the person
     * starts to [join] both.
     */
    suspend fun paired(pairing: StoredPairing) = changing.withLock {
        val current = state.value
        val own = (current as? SessionState.Ready)?.connection as? LocalConnection
        if (own != null && own.sync == null) {
            val waiting = pairing.copy(sync = false, waiting = true)
            store.save(waiting)
            _state.value = SessionState.Ready(own, waiting)
            // Paired anew before the first one was used.
            current.joins?.let(::unpairLater)
            return@withLock
        }
        val synced = own != null
        val stored = if (synced) pairing.copy(sync = true) else pairing
        store.save(stored)
        closeCurrent()
        _invalid.value = null
        _state.value = when {
            synced -> reopenLocal(stored)
            stored.sync -> startFetch(stored, SessionState.Ready(openRemote(stored.copy(sync = false))))
            else -> SessionState.Ready(openRemote(stored))
        }
    }

    /**
     * Client mode: disconnects at the server (`DELETE /api/devices/me`); the pairing stays when that fails, unless
     * [force].
     */
    suspend fun disconnect(force: Boolean = false): Problem? {
        val current = connection as? RemoteConnection ?: return null
        current.server.unpair()?.let { if (!force) return it }
        forget()
        return null
    }

    // ---- With sync (ADR 0022) --------------------------------------------------------------

    /** What is on this phone and on the server that waits to be joined with it, to show before the person starts; null when none waits. */
    suspend fun preview(): JoinPreview? {
        val current = state.value as? SessionState.Ready ?: return null
        val waiting = current.joins ?: return null
        val own = current.connection as LocalConnection
        val today = Instant.ofEpochMilli(clock()).atZone(phoneZone()).toLocalDate()
        return ask(waiting) { server -> JoinPreview.load(own.database, own.api, server, today, clock, io) }
    }

    private suspend fun <T> ask(pairing: StoredPairing, block: suspend (McasApi) -> T): T {
        val remote = connect(pairing)
        try {
            return block(remote)
        } finally {
            (remote as? AutoCloseable)?.close()
        }
    }

    /**
     * Joins this phone's data with that of the server [with], because the person saw what comes together and started it: from
     * now on both are kept in step. The state before stays as the previous one. The sync does the rest, and goes on by itself
     * if it is broken off. Unless both were in step before and the server still has that data ([known]), everything is
     * compared from the beginning. If another server waits by now, nothing happens.
     */
    suspend fun join(with: StoredPairing, known: Boolean): Problem.Local? = changing.withLock {
        val current = state.value as? SessionState.Ready ?: return@withLock null
        val waiting = current.joins?.takeIf { it == with } ?: return@withLock null
        failure {
            withContext(io) { local.startSync((current.connection as LocalConnection).database, anew = !known) }
            closeCurrent()
            // The database says that it is synced now, so the pairing follows, also after a restart in between.
            _state.value = reopenLocal(waiting)
        }
    }

    /**
     * The person does not want to join after all: this phone is disconnected at the server and keeps its data to
     * itself as before. Should the server not answer, everything stays, unless [force].
     */
    suspend fun dropPairing(force: Boolean = false): Problem? {
        val waiting = (state.value as? SessionState.Ready)?.joins ?: return null
        unpair(waiting)?.let { if (!force) return it }
        changing.withLock {
            val current = state.value as? SessionState.Ready
            if (current?.joins == waiting) {
                store.clear()
                _state.value = current.copy(joins = null)
            }
        }
        return null
    }

    /** Disconnects this phone at a server it is paired with but not connected to; null when it is disconnected there. */
    private suspend fun unpair(pairing: StoredPairing): Problem? = try {
        ask(pairing) { it.call(Endpoints.unpair, Unit) }
        null
    } catch (e: McasException) {
        e.problem.takeUnless { it is Problem.Server && it.pairingInvalid }
    }

    /** The same for a pairing nobody needs any more: if the server does not answer, the web app still lists the phone. */
    private fun unpairLater(pairing: StoredPairing) {
        appScope.launch { unpair(pairing) }
    }

    /** From client mode: the person wants the data on this phone, too. It is loaded first ([fetch]). */
    suspend fun keepOnPhone() = changing.withLock {
        val current = connection as? RemoteConnection ?: return@withLock
        val pairing = current.pairing.copy(sync = true)
        store.save(pairing)
        _state.value = startFetch(pairing, SessionState.Ready(current))
    }

    /**
     * Loads the server's data again: it was replaced by a backup and the person wants it as it is there now, or the
     * phone's database does not open. What is on the phone stays as the previous state.
     */
    suspend fun fetchAgain() = changing.withLock {
        val before = state.value
        val pairing = when (before) {
            is SessionState.Ready -> (before.connection as? LocalConnection)?.sync?.link?.pairing
            is SessionState.Unavailable -> before.pairing
            else -> null
        } ?: return@withLock
        _state.value = startFetch(pairing, before)
    }

    private suspend fun startFetch(pairing: StoredPairing, before: SessionState): SessionState {
        val connection = (before as? SessionState.Ready)?.connection
        connection?.stop()
        (connection as? LocalConnection)?.sync?.engine?.pause()
        val remote = connect(pairing)
        return SessionState.Fetching(Fetch(pairing, before, ServerLoad(local, remote, clock, io), remote))
    }

    /** Loads, or goes on after a failure; the loading page asks for it, so it never starts unseen. */
    fun fetch() {
        val fetch = (state.value as? SessionState.Fetching)?.fetch ?: return
        if (fetch.job?.isActive == true) return
        fetch.failure.value = null
        fetch.job = appScope.launch {
            try {
                val loaded = fetch.load.load()
                changing.withLock { withContext(NonCancellable) { finish(fetch, loaded) } }
            } catch (e: McasException) {
                fetch.failure.value = e.problem
            } catch (e: LocalStoreException) {
                fetch.failure.value = e.problem
            }
        }
    }

    /** Everything is there: the app works with the new database from now on. */
    private suspend fun finish(fetch: Fetch, loaded: LocalDatabase) {
        val before = fetch.before
        val current = (before as? SessionState.Ready)?.connection
        try {
            if (current is LocalConnection) {
                withContext(io) { local.replace(current.database, loaded) }
                _state.value = before
                current.reloaded()
            } else {
                _state.value = openLocal(fetch.pairing) { local.adopt(loaded) }
                withContext(io) { current?.close() }
            }
        } catch (e: LocalStoreException) {
            // Not in place (no space for it, for example): trying again loads it once more.
            fetch.load.cancel()
            throw e
        }
        fetch.close()
    }

    /** Gives up loading: everything stays as it was; a phone that was just set up works online for now. */
    suspend fun cancelFetch() {
        val fetch = (state.value as? SessionState.Fetching)?.fetch ?: return
        fetch.job?.cancelAndJoin()
        changing.withLock {
            // Finished in the last moment.
            if ((state.value as? SessionState.Fetching)?.fetch !== fetch) return
            fetch.load.cancel()
            fetch.close()
            val before = fetch.before
            val connection = (before as? SessionState.Ready)?.connection
            if (connection is RemoteConnection) store.save(fetch.pairing.copy(sync = false))
            (connection as? LocalConnection)?.sync?.engine?.resume(other = false)
            _state.value = before
        }
    }

    /** Ends the sync and works online only: deletes the data on this phone, the pairing stays. */
    suspend fun onlineOnly(): Problem.Local? = changing.withLock {
        val pairing = when (val current = state.value) {
            is SessionState.Ready -> (current.connection as? LocalConnection)?.sync?.link?.pairing
            is SessionState.Unavailable -> current.pairing
            else -> null
        } ?: return@withLock null
        // Noted first: if the app is stopped in between, the data is not loaded again against the person's will.
        val online = pairing.copy(sync = false)
        store.save(online)
        closeCurrent()
        val problem = failure { withContext(io) { local.delete() } }
        _state.value = if (withContext(io) { local.exists() }) {
            store.save(pairing)
            reopenLocal(pairing)
        } else {
            SessionState.Ready(openRemote(online))
        }
        problem
    }

    /**
     * Ends the sync and keeps the data on this phone only. The server is told first; should that fail, everything
     * stays, unless [force]. What the phone knows of the server stays as well, so it can go on there later.
     */
    suspend fun leaveServer(force: Boolean = false): Problem? {
        val sync = (connection as? LocalConnection)?.sync ?: return null
        sync.link?.unpair()?.let { if (!force) return it }
        return changing.withLock {
            // The pairing first: a synced phone without one says so, and the person can do this again.
            store.clear()
            closeCurrent()
            _state.value = try {
                openLocal(pairing = null) { local.open().also { local.setSynced(it, false) } }
            } catch (e: LocalStoreException) {
                SessionState.Unavailable(e.problem)
            }
            null
        }
    }

    /** Removes the pairing from this phone only (after "pair again" or a forced disconnect). */
    suspend fun forget() = changing.withLock {
        store.clear()
        _invalid.value = null
        if (connection is RemoteConnection) {
            closeCurrent()
            _state.value = SessionState.NotSetUp
        }
    }

    /** Starts standalone mode with a new database (only while the app is not set up). */
    suspend fun startStandalone(): Problem.Local? = changing.withLock {
        if (state.value != SessionState.NotSetUp) return@withLock null
        failure { _state.value = openLocal(pairing = null) { local.create() } }
    }

    /**
     * Checks a backup the person chose: a private copy, brought to the current schema. Nothing else changes until
     * [startFrom] or [restore] (or [discard]).
     */
    suspend fun checkBackup(source: InputStream): BackupCheck = changing.withLock {
        withContext(io) {
            try {
                when (val check = local.prepareRestore(source)) {
                    is LocalStore.RestoreCheck.Ready -> BackupCheck.Ready(check.prepared)
                    is LocalStore.RestoreCheck.Refused -> BackupCheck.Refused(check.reason)
                }
            } catch (e: Exception) {
                BackupCheck.Failed(LocalErrors.problemOf(e))
            }
        }
    }

    /** Forgets a checked backup the person did not use. */
    suspend fun discard(backup: LocalStore.Prepared) {
        withContext(io) { runCatching { local.discard(backup) } }
    }

    /**
     * Starts standalone mode with a checked backup: at setup, or in place of a database that cannot be opened (which
     * stays on the phone as the previous state).
     */
    suspend fun startFrom(backup: LocalStore.Prepared): Problem.Local? = changing.withLock {
        val current = state.value
        if (current != SessionState.NotSetUp && current !is SessionState.Unavailable) return@withLock null
        failure { _state.value = openLocal(waiting()) { local.openFrom(backup) } }
    }

    /** The pairing of a phone whose data waits to be joined, also while that data does not open. */
    private suspend fun waiting(): StoredPairing? = store.load()?.takeIf { it.waiting }

    // ---- The phone's own data --------------------------------------------------------------

    /** Replaces standalone mode's data with a checked backup; the state before stays as the previous state. */
    suspend fun restore(backup: LocalStore.Prepared): Problem.Local? = changing.withLock {
        // Not while syncing: the server's state would come back anyway.
        val current = (connection as? LocalConnection)?.takeIf { it.sync == null } ?: return@withLock null
        failure {
            withContext(io) { local.restore(current.database, backup) }
            current.reloaded()
        }
    }

    /** Whether the state before the last restore (or before the server's data was loaded again) is kept on this phone. */
    suspend fun hasPrevious(): Boolean = withContext(io) { local.previous.isFile }

    /** Whether that state is from before this phone's data was joined with a server's. */
    suspend fun previousIsAlone(): Boolean = withContext(io) { local.previousIsAlone() }

    /** Brings back the previous state (and keeps the replaced one the same way). */
    suspend fun undoRestore(): Problem.Local? = changing.withLock {
        val current = connection as? LocalConnection ?: return@withLock null
        val engine = current.sync?.engine
        engine?.pause()
        failure {
            withContext(io) { local.undoRestore(current.database) }
            current.reloaded()
        }?.also { engine?.resume(other = false) }
    }

    /**
     * A consistent copy of the phone's data for a backup, handed to [use] and deleted afterwards; null when the data is
     * not on this phone. Only making the copy waits for other changes of the mode – writing it somewhere
     * (a slow cloud folder) does not hold them up. A failed copy throws [LocalStoreException].
     */
    suspend fun <T> withBackupCopy(use: suspend (File) -> T): T? {
        val copy = changing.withLock {
            val current = connection as? LocalConnection ?: return null
            withContext(io) { local.backupCopy(current.database) }
        }
        try {
            return use(copy)
        } finally {
            withContext(NonCancellable + io) { local.discardCopy(copy) }
        }
    }

    /** Copies the database file as it is to [target]: one that cannot be opened, to keep it or get help. */
    suspend fun copyDatabaseFile(target: OutputStream): Problem.Local? = changing.withLock {
        if (state.value !is SessionState.Unavailable) return@withLock null
        failure { withContext(io) { local.file.inputStream().use { input -> target.use { input.copyTo(it) } } } }
    }

    /**
     * Deletes standalone mode's data on this phone (backups elsewhere stay) and goes back to the setup. Should that
     * fail, the data is opened again as far as it can be.
     */
    suspend fun deleteLocal(): Problem.Local? = changing.withLock {
        if (connection is RemoteConnection) return@withLock null
        val waiting = waiting()
        closeCurrent()
        val problem = failure { withContext(io) { local.delete() } }
        _state.value = when {
            problem != null && withContext(io) { local.exists() } -> reopenLocal(waiting)
            else -> {
                waiting?.let {
                    store.clear()
                    unpairLater(it)
                }
                SessionState.NotSetUp
            }
        }
        problem
    }

    /** Runs [block]; a failure of the phone's database or files is returned, not thrown. */
    private suspend fun failure(block: suspend () -> Unit): Problem.Local? = try {
        block()
        null
    } catch (e: LocalStoreException) {
        e.problem
    } catch (e: java.io.IOException) {
        LocalErrors.problemOf(e)
    }

    private suspend fun closeCurrent() {
        val current = connection ?: return
        // A local database waits for a statement that is still running.
        withContext(io) { current.close() }
    }

    /** The database that is there, or why it does not open. */
    private suspend fun reopenLocal(pairing: StoredPairing?): SessionState = try {
        openLocal(pairing) { local.open() }
    } catch (e: LocalStoreException) {
        SessionState.Unavailable(e.problem, pairing?.takeIf { it.sync })
    }

    /**
     * Ready with the database [open] returns; if that is a synced one, over the [pairing]. A database that exists but
     * does not open is [SessionState.Unavailable]; when there is none (it was never made), the failure is thrown.
     */
    private suspend fun openLocal(pairing: StoredPairing?, open: () -> LocalDatabase): SessionState = try {
        val (database, synced) = withContext(io) { open().let { it to local.isSynced(it) } }
        val scope = childScope()
        val sync = if (synced) {
            val link = pairing?.let { joined(it) }?.let { ServerLink(it, connect(it), scope, clock, phoneZone) }
            Sync(link, SyncEngine(database, link?.api, scope, clock, io, phoneZone))
        } else {
            null
        }
        SessionState.Ready(
            LocalConnection(database, scope, clock, phoneZone, io, sync).also { it.refreshCatalog() },
            joins = pairing?.takeIf { !synced && it.waiting },
        )
    } catch (e: LocalStoreException) {
        if (!withContext(io) { local.exists() }) throw e
        SessionState.Unavailable(e.problem, pairing?.takeIf { it.sync })
    }

    /** The database is synced, so its pairing no longer [waits][StoredPairing.waiting]. */
    private suspend fun joined(pairing: StoredPairing): StoredPairing {
        if (!pairing.waiting) return pairing
        val joined = pairing.copy(sync = true, waiting = false, joinedAt = clock())
        try {
            store.save(joined)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The Keystore refuses: what is stored still leads here on the next start.
        }
        return joined
    }

    private fun openRemote(pairing: StoredPairing): RemoteConnection {
        val scope = childScope()
        val link = ServerLink(pairing, connect(pairing), scope, clock, phoneZone) { problem -> _invalid.value = problem }
        return RemoteConnection(link, scope).also {
            if (visible()) {
                it.refreshCatalog()
                link.refreshStatus()
            }
        }
    }

    private fun childScope() = CoroutineScope(appScope.coroutineContext + SupervisorJob(appScope.coroutineContext[Job]))
}
