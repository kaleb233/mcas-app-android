package io.github.kaleb233.mcas

import android.content.Context
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import io.github.kaleb233.mcas.client.Pairing
import io.github.kaleb233.mcas.client.RemoteApi
import io.github.kaleb233.mcas.data.AndroidConnectivity
import io.github.kaleb233.mcas.data.Connection
import io.github.kaleb233.mcas.data.Connectivity
import io.github.kaleb233.mcas.data.DataStoreSettings
import io.github.kaleb233.mcas.data.EncryptedPairingStore
import io.github.kaleb233.mcas.data.KeystorePairingKey
import io.github.kaleb233.mcas.data.Session
import io.github.kaleb233.mcas.data.SessionState
import io.github.kaleb233.mcas.data.SettingsStore
import io.github.kaleb233.mcas.data.Update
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

    /** A flow of the paired server's connection; [fallback] while the app is not paired. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun <T> fromConnection(fallback: T, pick: (Connection) -> Flow<T>): Flow<T> =
        session.state.flatMapLatest { if (it is SessionState.Paired) pick(it.connection) else flowOf(fallback) }

    /** Changes made elsewhere (web app, other devices) while paired. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val updates: Flow<Update>
        get() = session.state.flatMapLatest { if (it is SessionState.Paired) it.connection.updates else emptyFlow() }

    companion object {
        fun create(context: Context): AppGraph {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            val session = Session(
                store = EncryptedPairingStore(File(context.noBackupFilesDir, "pairing.bin"), KeystorePairingKey()),
                appScope = scope,
                connect = { pairing -> RemoteApi(pairing.address, pairing.token, pairing.trust) },
            )
            val connectivity = AndroidConnectivity(context) { session.connection?.live?.retryNow() }
            val graph = AppGraph(DataStoreSettings(context), session, connectivity, Pairing(), scope)
            scope.launch { session.load() }
            // Live updates only while the app is visible: no connection in the background (battery, privacy).
            ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    session.connection?.live?.start()
                }

                override fun onStop(owner: LifecycleOwner) {
                    session.connection?.live?.stop()
                }
            })
            scope.launch {
                session.state.collect { state ->
                    val visible = ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
                    if (state is SessionState.Paired && visible) state.connection.live.start()
                }
            }
            return graph
        }
    }
}
