package io.github.kaleb233.mcas.ui.more

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mcas.core.api.CatalogDto
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.client.LiveState
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.data.AppSettings
import io.github.kaleb233.mcas.data.LocalConnection
import io.github.kaleb233.mcas.data.ReminderSetting
import io.github.kaleb233.mcas.data.RemoteConnection
import io.github.kaleb233.mcas.data.ServerStatus
import io.github.kaleb233.mcas.data.SessionState
import io.github.kaleb233.mcas.data.StoredPairing
import io.github.kaleb233.mcas.data.ThemeChoice
import io.github.kaleb233.mcas.data.backup.BackupState
import io.github.kaleb233.mcas.ui.sync.SyncInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MoreData(
    /** Client mode: the paired server. */
    val pairing: StoredPairing? = null,
    /** Standalone mode: the data is on this phone only. */
    val standalone: Boolean = false,
    /** Standalone mode: paired, but the person has not started to join the data with the server's. */
    val joins: StoredPairing? = null,
    /** The data is on this phone and in step with the server. */
    val sync: SyncInfo? = null,
    val live: LiveState = LiveState.Off,
    val status: ServerStatus? = null,
    val settings: AppSettings = AppSettings(),
    val disconnecting: Boolean = false,
    /** Disconnecting at the server failed; the person may still remove the pairing from this phone. */
    val disconnectProblem: Problem? = null,
    /** For the number of entries per catalogue. */
    val catalog: CatalogDto? = null,
    /** Backups of the data on this phone: last one, daily or not, last failure. */
    val backup: BackupState = BackupState(),
    /** Android does not show the app's notifications: the reminder has no effect. */
    val reminderBlocked: Boolean = false,
    /** The same for a reaction that goes on: only Today knows about it. */
    val reactionBlocked: Boolean = false,
    /** Android was asked for the permission since this page was opened: it does not ask again after a no. */
    val askedToNotify: Boolean = false,
)

class MoreViewModel(private val graph: AppGraph) : ViewModel() {
    private val _state = MutableStateFlow(MoreData())
    val state: StateFlow<MoreData> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            graph.session.state.collect { session ->
                val ready = session as? SessionState.Ready
                val connection = ready?.connection
                _state.update {
                    it.copy(
                        pairing = (connection as? RemoteConnection)?.pairing,
                        standalone = connection is LocalConnection && connection.sync == null,
                        joins = ready?.joins,
                    )
                }
            }
        }
        viewModelScope.launch { graph.syncInfo.collect { info -> _state.update { it.copy(sync = info) } } }
        viewModelScope.launch { graph.fromServer(LiveState.Off) { it.liveState }.collect { live -> _state.update { it.copy(live = live) } } }
        viewModelScope.launch { graph.fromServer(null) { it.status }.collect { status -> _state.update { it.copy(status = status) } } }
        viewModelScope.launch { graph.settings.settings.collect { settings -> _state.update { it.copy(settings = settings) } } }
        viewModelScope.launch { graph.fromConnection(null) { it.catalog }.collect { catalog -> _state.update { it.copy(catalog = catalog) } } }
        viewModelScope.launch { graph.backups.state.collect { backup -> _state.update { it.copy(backup = backup) } } }
        graph.session.connection?.server?.refreshStatus()
    }

    /** The person comes to this screen, maybe from the phone's settings. */
    fun shown() = _state.update { it.copy(reminderBlocked = !graph.reminder.allowed, reactionBlocked = !graph.reactions.allowed) }

    fun askedToNotify() = _state.update { it.copy(askedToNotify = true) }

    fun setReminder(setting: ReminderSetting) {
        graph.appScope.launch { graph.reminder.set(setting) }
    }

    fun setTheme(theme: ThemeChoice) {
        viewModelScope.launch { graph.settings.setTheme(theme) }
    }

    /** First at the server; if it cannot be reached, [force] removes the pairing from this phone anyway. */
    fun disconnect(force: Boolean = false) {
        _state.update { it.copy(disconnecting = true, disconnectProblem = null) }
        graph.appScope.launch {
            val problem = graph.session.disconnect(force)
            _state.update { it.copy(disconnecting = false, disconnectProblem = problem) }
        }
    }

    fun retryLive() = graph.session.connection?.retry()
}
