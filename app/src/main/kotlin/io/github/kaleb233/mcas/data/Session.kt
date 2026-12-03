package io.github.kaleb233.mcas.data

import com.mcas.core.api.Endpoints
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.local.LocalDatabase
import io.github.kaleb233.mcas.local.LocalErrors
import io.github.kaleb233.mcas.local.LocalStore
import io.github.kaleb233.mcas.local.LocalStoreException
import io.github.kaleb233.mcas.local.Refusal
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.time.ZoneId

sealed interface SessionState {
    data object Loading : SessionState

    /** Neither standalone nor paired: the setup shows. */
    data object NotSetUp : SessionState

    data class Ready(val connection: Connection) : SessionState

    /**
     * Standalone mode's database cannot be opened: damaged, written by a newer app, or the storage is full or failing.
     * Nothing is deleted unless the person decides so; they can try again, restore a backup, keep a copy of the file
     * or start again.
     */
    data class Unavailable(val problem: Problem.Local) : SessionState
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
 * The mode the app runs in and its [Connection]. Standalone mode means: the phone's database exists ([LocalStore]); it
 * wins over a stored pairing (in 3e, both together will mean "with sync"). A pairing is only removed when the person
 * decides so – a revoked token shows [invalid] instead (ADR 0017: never silently). Changes of the mode and of the
 * phone's files run one at a time, their file work off the main thread.
 */
class Session(
    private val store: PairingStore,
    private val local: LocalStore,
    private val appScope: CoroutineScope,
    private val connect: (StoredPairing) -> McasApi,
    private val clock: () -> Long = System::currentTimeMillis,
    private val phoneZone: () -> ZoneId = ZoneId::systemDefault,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val _state = MutableStateFlow<SessionState>(SessionState.Loading)
    val state: StateFlow<SessionState> = _state.asStateFlow()

    private val _invalid = MutableStateFlow<Problem.Server?>(null)
    val invalid: StateFlow<Problem.Server?> = _invalid.asStateFlow()

    private val changing = Mutex()

    val connection: Connection? get() = (state.value as? SessionState.Ready)?.connection

    suspend fun load() = changing.withLock {
        closeCurrent()
        _state.value = when {
            withContext(io) { local.exists() } -> try {
                openLocal { local.open() }
            } catch (e: LocalStoreException) {
                SessionState.Unavailable(e.problem)
            }
            else -> store.load()?.let { SessionState.Ready(openRemote(it)) } ?: SessionState.NotSetUp
        }
    }

    /** Whether standalone mode works on this phone: its SQLite library loads. */
    suspend fun standaloneAvailable(): Boolean = withContext(io) { local.available() }

    suspend fun paired(pairing: StoredPairing) = changing.withLock {
        store.save(pairing)
        closeCurrent()
        _invalid.value = null
        _state.value = SessionState.Ready(openRemote(pairing))
    }

    /** Disconnects at the server (`DELETE /api/devices/me`); the pairing stays when that fails, unless [force]. */
    suspend fun disconnect(force: Boolean = false): Problem? {
        val current = connection as? RemoteConnection ?: return null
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
        failure { _state.value = openLocal { local.create() } }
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
        failure { _state.value = openLocal { local.openFrom(backup) } }
    }

    /** Replaces standalone mode's data with a checked backup; the state before stays as the previous state. */
    suspend fun restore(backup: LocalStore.Prepared): Problem.Local? = changing.withLock {
        val current = connection as? LocalConnection ?: return@withLock null
        failure {
            withContext(io) { local.restore(current.database, backup) }
            current.reloaded()
        }
    }

    /** Whether the state before the last restore is kept on this phone. */
    suspend fun hasPrevious(): Boolean = withContext(io) { local.previous.isFile }

    /** Brings back the state before the last restore (and keeps the replaced one the same way). */
    suspend fun undoRestore(): Problem.Local? = changing.withLock {
        val current = connection as? LocalConnection ?: return@withLock null
        failure {
            withContext(io) { local.undoRestore(current.database) }
            current.reloaded()
        }
    }

    /**
     * A consistent copy of standalone mode's data for a backup, handed to [use] and deleted afterwards; null when the
     * app is not in standalone mode. Only making the copy waits for other changes of the mode – writing it somewhere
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
        closeCurrent()
        val problem = failure { withContext(io) { local.delete() } }
        _state.value = when {
            problem == null -> SessionState.NotSetUp
            withContext(io) { local.exists() } -> try {
                openLocal { local.open() }
            } catch (e: LocalStoreException) {
                SessionState.Unavailable(e.problem)
            }
            else -> SessionState.NotSetUp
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

    /**
     * Ready with the database [open] returns. A database that exists but does not open is [SessionState.Unavailable];
     * when there is none (it was never made), the failure is thrown.
     */
    private suspend fun openLocal(open: () -> LocalDatabase): SessionState = try {
        val database = withContext(io) { open() }
        SessionState.Ready(LocalConnection(database, childScope(), clock, phoneZone, io).also { it.refreshCatalog() })
    } catch (e: LocalStoreException) {
        if (!withContext(io) { local.exists() }) throw e
        SessionState.Unavailable(e.problem)
    }

    private fun openRemote(pairing: StoredPairing): RemoteConnection =
        RemoteConnection(pairing, connect(pairing), childScope(), clock, phoneZone) { problem -> _invalid.value = problem }.also {
            it.refreshCatalog()
            it.refreshStatus()
        }

    private fun childScope() = CoroutineScope(appScope.coroutineContext + SupervisorJob(appScope.coroutineContext[Job]))
}
