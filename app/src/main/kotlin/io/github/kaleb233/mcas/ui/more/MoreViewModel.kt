package io.github.kaleb233.mcas.ui.more

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mcas.core.api.CatalogDto
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.client.LiveState
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.data.AppSettings
import io.github.kaleb233.mcas.data.ServerStatus
import io.github.kaleb233.mcas.data.SessionState
import io.github.kaleb233.mcas.data.StoredPairing
import io.github.kaleb233.mcas.data.ThemeChoice
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MoreData(
    val pairing: StoredPairing? = null,
    val live: LiveState = LiveState.Off,
    val status: ServerStatus? = null,
    val settings: AppSettings = AppSettings(),
    val disconnecting: Boolean = false,
    /** Disconnecting at the server failed; the person may still remove the pairing from this phone. */
    val disconnectProblem: Problem? = null,
    /** For the number of entries per catalogue. */
    val catalog: CatalogDto? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class MoreViewModel(private val graph: AppGraph) : ViewModel() {
    private val _state = MutableStateFlow(MoreData())
    val state: StateFlow<MoreData> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            graph.session.state.collect { session ->
                _state.update { it.copy(pairing = (session as? SessionState.Paired)?.connection?.pairing) }
            }
        }
        viewModelScope.launch {
            graph.session.state.flatMapLatest { if (it is SessionState.Paired) it.connection.liveState else flowOf(LiveState.Off) }
                .collect { live -> _state.update { it.copy(live = live) } }
        }
        viewModelScope.launch {
            graph.session.state.flatMapLatest { if (it is SessionState.Paired) it.connection.status else flowOf(null) }
                .collect { status -> _state.update { it.copy(status = status) } }
        }
        viewModelScope.launch { graph.settings.settings.collect { settings -> _state.update { it.copy(settings = settings) } } }
        viewModelScope.launch { graph.fromConnection(null) { it.catalog }.collect { catalog -> _state.update { it.copy(catalog = catalog) } } }
        graph.session.connection?.refreshStatus()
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

    fun retryLive() = graph.session.connection?.live?.retryNow()
}
