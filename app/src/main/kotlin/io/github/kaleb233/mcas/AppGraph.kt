package io.github.kaleb233.mcas

import android.content.Context
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import io.github.kaleb233.mcas.client.Pairing
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.RemoteApi
import io.github.kaleb233.mcas.local.LocalStore
import io.github.kaleb233.mcas.data.AndroidConnectivity
import io.github.kaleb233.mcas.data.Connection
import io.github.kaleb233.mcas.data.LocalConnection
import io.github.kaleb233.mcas.data.Connectivity
import io.github.kaleb233.mcas.data.DataStoreSettings
import io.github.kaleb233.mcas.data.EncryptedPairingStore
import io.github.kaleb233.mcas.data.KeystorePairingKey
import io.github.kaleb233.mcas.data.RowBook
import io.github.kaleb233.mcas.data.ServerLink
import io.github.kaleb233.mcas.data.Session
import io.github.kaleb233.mcas.data.SessionState
import io.github.kaleb233.mcas.data.SettingsStore
import io.github.kaleb233.mcas.data.Sync
import io.github.kaleb233.mcas.data.Update
import io.github.kaleb233.mcas.data.backup.AndroidDocuments
import io.github.kaleb233.mcas.data.backup.BackupService
import io.github.kaleb233.mcas.data.backup.DataStoreBackupStore
import io.github.kaleb233.mcas.data.backup.WorkManagerScheduler
import io.github.kaleb233.mcas.data.reaction.AndroidReactionNotifier
import io.github.kaleb233.mcas.data.reaction.DataStoreReactionStore
import io.github.kaleb233.mcas.data.reaction.QuickReactions
import io.github.kaleb233.mcas.data.reminder.AndroidReminderAlarm
import io.github.kaleb233.mcas.data.reminder.AndroidReminderNotifier
import io.github.kaleb233.mcas.data.reminder.DailyEnergy
import io.github.kaleb233.mcas.data.reminder.DailyEvening
import io.github.kaleb233.mcas.data.reminder.DataStoreReminderStore
import io.github.kaleb233.mcas.data.reminder.Reminder
import io.github.kaleb233.mcas.data.reminder.WorkManagerEnergyRetry
import io.github.kaleb233.mcas.ui.sync.SyncInfo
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
import kotlinx.coroutines.flow.map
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

    /** A usual meal was entered with one tap; from here the person can change the entry [id]. */
    data class MealEntered(val name: String, val id: String, val date: LocalDate) : Notice

    /** The entry was deleted elsewhere while it was being edited. */
    data object GoneMeanwhile : Notice

    data class Failed(val problem: Problem) : Notice

    /** Something may have changed that nobody announced; the pages load again, and nothing is said. */
    data object Look : Notice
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
    /** The value every day should have, how the rest of the day was, and the notification that asks for both. */
    val energy: DailyEnergy,
    val evening: DailyEvening,
    val reminder: Reminder,
    /** Reactions begun with one tap, until the journal has all of them. */
    val reactions: QuickReactions,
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

    /**
     * A sheet is gone, by its buttons, with Back or because another page came. A save that is still running reports by
     * itself. Otherwise the person hears here of what went out without an answer, and after anything that was sent the
     * pages look at what is stored now.
     */
    fun sheetLeft(book: RowBook, saving: Boolean, problem: Problem?) {
        when {
            saving || book.rows.isEmpty() -> Unit
            book.unknown -> notify(Notice.Failed(problem ?: Problem.ConnectionLost))
            else -> notify(Notice.Look)
        }
    }

    /** Today on this phone (entries carry phone times). */
    fun today(): LocalDate = Instant.ofEpochMilli(clock()).atZone(zone()).toLocalDate()

    /** A flow of the current connection; [fallback] while there is none (setup, loading, data unavailable). */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun <T> fromConnection(fallback: T, pick: (Connection) -> Flow<T>): Flow<T> =
        session.state.flatMapLatest { if (it is SessionState.Ready) pick(it.connection) else flowOf(fallback) }

    /** A flow of the paired server; [fallback] without one (in standalone mode, or when the pairing is lost). */
    fun <T> fromServer(fallback: T, pick: (ServerLink) -> Flow<T>): Flow<T> = fromConnection(fallback) { it.server?.let(pick) ?: flowOf(fallback) }

    /** A flow of the sync; [fallback] in the other modes. */
    fun <T> fromSync(fallback: T, pick: (Sync) -> Flow<T>): Flow<T> =
        fromConnection(fallback) { (it as? LocalConnection)?.sync?.let(pick) ?: flowOf(fallback) }

    /** Pairing and state of the sync; null in the other modes. */
    val syncInfo: Flow<SyncInfo?> get() = fromSync(null) { sync -> sync.engine.state.map { SyncInfo(sync.link?.pairing, it) } }

    /** What the visible screens reload: changes made elsewhere (web app, other devices) or a restored backup. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val updates: Flow<Update>
        get() = session.state.flatMapLatest { (it as? SessionState.Ready)?.connection?.updates ?: emptyFlow() }

    /** Whether the data can be reached: always when it is on this phone, otherwise with a network. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val online: Flow<Boolean>
        get() = session.state.flatMapLatest { if ((it as? SessionState.Ready)?.connection is LocalConnection) flowOf(true) else connectivity.online }

    /** The data is on this phone only. */
    val standalone: Boolean get() = (session.connection as? LocalConnection)?.let { it.sync == null } == true

    /** The sync, if the phone keeps its data in step with a server. */
    val sync: Sync? get() = (session.connection as? LocalConnection)?.sync

    /**
     * Live updates and the sync only while the app is visible: no connection in the background (battery, privacy). The
     * one exception is the reminder: it looks once whether the day has a value, and sends the answer.
     */
    internal fun runWhileVisible(lifecycle: Lifecycle) {
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                session.connection?.start()
                appScope.launch { deliver() }
            }

            override fun onStop(owner: LifecycleOwner) {
                session.connection?.stop()
            }
        })
        appScope.launch {
            session.state.collect { state ->
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) (state as? SessionState.Ready)?.connection?.start()
            }
        }
    }

    /** Saves the answers of the person that wait; false as long as one still has to. */
    suspend fun deliver(): Boolean {
        // Each in any case, whatever becomes of the others.
        return listOf(reactions.deliver(), energy.deliver(), evening.deliver()).all { it }
    }

    /** Answers that wait are saved as soon as there is data to save them in, and forgotten when there is none any more. */
    internal fun followMode() {
        appScope.launch {
            session.state.collect { state ->
                when (state) {
                    is SessionState.Ready -> deliver()
                    SessionState.NotSetUp -> {
                        reminder.forget()
                        reactions.forget()
                    }
                    else -> Unit
                }
            }
        }
        appScope.launch { fromServer(null) { it.status }.collect { status -> status?.let { evening.serverIs(it.info.apiRevision) } } }
    }

    companion object {
        fun create(context: Context): AppGraph {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            val session = Session(
                store = EncryptedPairingStore(File(context.noBackupFilesDir, "pairing.bin"), KeystorePairingKey()),
                // The phone's own database: outside Android's backups like the pairing (ADR 0021).
                local = LocalStore(File(context.noBackupFilesDir, "standalone"), BundledSQLiteDriver()),
                appScope = scope,
                connect = { pairing -> RemoteApi(pairing.address, pairing.token, pairing.trust) },
                visible = { ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) },
            )
            val connectivity = AndroidConnectivity(context) { session.connection?.retry() }
            val backups = BackupService(session, DataStoreBackupStore(context), AndroidDocuments(context), WorkManagerScheduler(context))
            val settings = DataStoreSettings(context)
            val reminders = DataStoreReminderStore(context)
            val retry = WorkManagerEnergyRetry(context)
            val energy = DailyEnergy(session, reminders, retry)
            val evening = DailyEvening(session, reminders, retry)
            val reminder = Reminder(session, energy, evening, settings, reminders, AndroidReminderAlarm(context), AndroidReminderNotifier(context))
            val reactions = QuickReactions(session, DataStoreReactionStore(context), retry, AndroidReactionNotifier(context))
            val graph = AppGraph(settings, session, connectivity, Pairing(), backups, energy, evening, reminder, reactions, scope)
            scope.launch {
                session.load()
                backups.ensureScheduled()
                reminder.start()
            }
            graph.followMode()
            graph.runWhileVisible(ProcessLifecycleOwner.get().lifecycle)
            return graph
        }
    }
}
