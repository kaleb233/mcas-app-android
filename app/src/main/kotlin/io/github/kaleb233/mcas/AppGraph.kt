package io.github.kaleb233.mcas

import android.content.Context
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import io.github.kaleb233.mcas.client.Pairing
import io.github.kaleb233.mcas.client.RemoteApi
import io.github.kaleb233.mcas.local.LocalStore
import io.github.kaleb233.mcas.data.AndroidConnectivity
import io.github.kaleb233.mcas.data.Connection
import io.github.kaleb233.mcas.data.LocalConnection
import io.github.kaleb233.mcas.data.RemoteConnection
import io.github.kaleb233.mcas.data.Connectivity
import io.github.kaleb233.mcas.data.DataStoreSettings
import io.github.kaleb233.mcas.data.EncryptedPairingStore
import io.github.kaleb233.mcas.data.KeystorePairingKey
import io.github.kaleb233.mcas.data.Session
import io.github.kaleb233.mcas.data.SessionState
import io.github.kaleb233.mcas.data.SettingsStore
import io.github.kaleb233.mcas.data.Update
import io.github.kaleb233.mcas.data.backup.AndroidDocuments
import io.github.kaleb233.mcas.data.backup.BackupService
import io.github.kaleb233.mcas.data.backup.DataStoreBackupStore
import io.github.kaleb233.mcas.data.backup.WorkManagerScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Messages for the screen the person looks at, e.g. the result of a save that went on after its sheet closed. */
sealed interface Notice {
    data class Saved(val conflicts: List<String> = emptyList()) : Notice

    data class Deleted(val conflicts: List<String> = emptyList()) : Notice

    /** The profile was saved; the emergency card loads it again. */
    data class ProfileSaved(val conflicts: List<String> = emptyList()) : Notice

    /** The entry was deleted elsewhere while it was being edited. */
    data object GoneMeanwhile : Notice

    data class Failed(val problem: io.github.kaleb233.mcas.client.Problem) : Notice
}

/**
 * Everything the screens need, wired by hand (no DI framework): one instance per process, created in [McasApplication].
 * Tests build the parts they need with fakes instead.
 */
class AppGraph(
    val settings: SettingsStore,
    val session: Session,
    val connectivity: Connectivity,
    val pairing: Pairing,
    /** Standalone mode's backups (by hand, daily, restore). */
    val backups: BackupService,
    /** Saves continue here when their sheet is closed (ADR 0018: a save is never cut off by navigation). */
    val appScope: CoroutineScope,
    val clock: () -> Long = System::currentTimeMillis,
    val zone: () -> ZoneId = ZoneId::systemDefault,
    val appVersion: String = BuildConfig.VERSION_NAME,
) {
    private val _notices = MutableSharedFlow<Notice>(extraBufferCapacity = 8)
    val notices: SharedFlow<Notice> = _notices.asSharedFlow()

    fun notify(notice: Notice) {
        _notices.tryEmit(notice)
    }

    /** Today on this phone (entries carry phone times). */
    fun today(): LocalDate = Instant.ofEpochMilli(clock()).atZone(zone()).toLocalDate()

    /** A flow of the current connection; [fallback] while there is none (setup, loading, data unavailable). */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun <T> fromConnection(fallback: T, pick: (Connection) -> Flow<T>): Flow<T> =
        session.state.flatMapLatest { if (it is SessionState.Ready) pick(it.connection) else flowOf(fallback) }

    /** A flow of the paired server's connection; [fallback] otherwise (also in standalone mode). */
    fun <T> fromServer(fallback: T, pick: (RemoteConnection) -> Flow<T>): Flow<T> =
        fromConnection(fallback) { if (it is RemoteConnection) pick(it) else flowOf(fallback) }

    /** What the visible screens reload: changes made elsewhere (web app, other devices) or a restored backup. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val updates: Flow<Update>
        get() = session.state.flatMapLatest { (it as? SessionState.Ready)?.connection?.updates ?: emptyFlow() }

    /** Whether the data can be reached: always in standalone mode, otherwise with a network. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val online: Flow<Boolean>
        get() = session.state.flatMapLatest { if ((it as? SessionState.Ready)?.connection is LocalConnection) flowOf(true) else connectivity.online }

    /** Whether the app runs in standalone mode. */
    val standalone: Boolean get() = session.connection is LocalConnection

    companion object {
        fun create(context: Context): AppGraph {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            val session = Session(
                store = EncryptedPairingStore(File(context.noBackupFilesDir, "pairing.bin"), KeystorePairingKey()),
                // Standalone mode's database: outside Android's backups like the pairing (ADR 0021).
                local = LocalStore(File(context.noBackupFilesDir, "standalone"), BundledSQLiteDriver()),
                appScope = scope,
                connect = { pairing -> RemoteApi(pairing.address, pairing.token, pairing.trust) },
            )
            val connectivity = AndroidConnectivity(context) { session.connection?.retry() }
            val backups = BackupService(session, DataStoreBackupStore(context), AndroidDocuments(context), WorkManagerScheduler(context))
            val graph = AppGraph(DataStoreSettings(context), session, connectivity, Pairing(), backups, scope)
            scope.launch {
                session.load()
                backups.ensureScheduled()
            }
            // Live updates only while the app is visible: no connection in the background (battery, privacy).
            ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    (session.connection as? RemoteConnection)?.live?.start()
                }

                override fun onStop(owner: LifecycleOwner) {
                    (session.connection as? RemoteConnection)?.live?.stop()
                }
            })
            scope.launch {
                session.state.collect { state ->
                    val visible = ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
                    if (visible) ((state as? SessionState.Ready)?.connection as? RemoteConnection)?.live?.start()
                }
            }
            return graph
        }
    }
}
