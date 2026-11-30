package io.github.kaleb233.mcas.ui.catalog

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mcas.core.api.CatalogDto
import io.github.kaleb233.mcas.AppGraph
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CatalogListState(
    val type: CatalogType,
    /** The cached catalogue of the connection (null until it was loaded once). */
    val catalog: CatalogDto? = null,
    val query: String = "",
    val showArchived: Boolean = false,
    val online: Boolean = true,
)

/** One catalogue as a list: search and archived entries on request; the entries come from the shared catalogue. */
class CatalogViewModel(private val graph: AppGraph, private val handle: SavedStateHandle, type: CatalogType) : ViewModel() {
    private val _state = MutableStateFlow(
        CatalogListState(type, query = handle[QUERY] ?: "", showArchived = handle[ARCHIVED] ?: false),
    )
    val state: StateFlow<CatalogListState> = _state.asStateFlow()

    init {
        viewModelScope.launch { graph.connectivity.online.collect { online -> _state.update { it.copy(online = online) } } }
        viewModelScope.launch { graph.fromConnection(null) { it.catalog }.collect { catalog -> _state.update { it.copy(catalog = catalog) } } }
        graph.session.connection?.refreshCatalog()
    }

    fun setQuery(query: String) {
        handle[QUERY] = query
        _state.update { it.copy(query = query) }
    }

    fun setShowArchived(show: Boolean) {
        handle[ARCHIVED] = show
        _state.update { it.copy(showArchived = show) }
    }

    fun refresh() {
        graph.session.connection?.let {
            it.refreshCatalog()
            it.live.retryNow()
        }
    }

    companion object {
        private const val QUERY = "query"
        private const val ARCHIVED = "archived"
    }
}
