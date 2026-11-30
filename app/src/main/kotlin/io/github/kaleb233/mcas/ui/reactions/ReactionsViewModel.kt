package io.github.kaleb233.mcas.ui.reactions

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.Endpoints
import com.mcas.core.api.EpisodeSummaryDto
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.data.Update
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate

/** How far back the list goes (web: 90 days, 1 year, everything). */
enum class ReactionRange(val days: Long?) { Days90(90), Year(365), All(null) }

data class ReactionsData(
    val today: LocalDate,
    val range: ReactionRange = ReactionRange.Year,
    /** Newest first; null until loaded. */
    val items: List<EpisodeSummaryDto>? = null,
    val catalog: CatalogDto? = null,
    val loading: Boolean = true,
    val problem: Problem? = null,
    val online: Boolean = true,
)

/** The list of reactions in the chosen range, with what the server knows about each (symptoms, doctor flag). */
class ReactionsViewModel(private val graph: AppGraph, private val handle: SavedStateHandle) : ViewModel() {
    private val _state = MutableStateFlow(
        ReactionsData(graph.today(), range = handle.get<String>(RANGE)?.let(ReactionRange::valueOf) ?: ReactionRange.Year),
    )
    val state: StateFlow<ReactionsData> = _state.asStateFlow()

    private var loadJob: Job? = null
    private var reloadJob: Job? = null

    init {
        viewModelScope.launch { graph.connectivity.online.collect { online -> _state.update { it.copy(online = online) } } }
        viewModelScope.launch { graph.fromConnection(null) { it.catalog }.collect { catalog -> _state.update { it.copy(catalog = catalog) } } }
        viewModelScope.launch {
            graph.updates.collect { update ->
                if (update is Update.All || update is Update.Tables && update.tables.any { it in TABLES }) reloadSoon()
            }
        }
        viewModelScope.launch { graph.notices.collect { reloadSoon() } }
        load()
    }

    fun setRange(range: ReactionRange) {
        if (range == _state.value.range) return
        handle[RANGE] = range.name
        _state.update { it.copy(range = range) }
        load()
    }

    fun refresh() {
        graph.session.connection?.let {
            it.refreshCatalog()
            it.live.retryNow()
        }
        load()
    }

    /** The list shows again (back from a reaction): its suspects may have changed there. */
    fun shown() {
        if (_state.value.items != null) load(quiet = true)
    }

    private fun reloadSoon() {
        reloadJob?.cancel()
        reloadJob = viewModelScope.launch {
            delay(300)
            load(quiet = true)
        }
    }

    private fun load(quiet: Boolean = false) {
        val api = graph.session.connection?.api ?: return
        val range = _state.value.range
        val today = graph.today()
        val from = range.days?.let { today.minusDays(it) } ?: EARLIEST
        loadJob?.cancel()
        if (!quiet) _state.update { it.copy(loading = true) }
        loadJob = viewModelScope.launch {
            try {
                val items = api.get(Endpoints.episodeList, query = mapOf("from" to from.toString(), "to" to today.toString()))
                _state.update { if (it.range == range) it.copy(items = items, loading = false, problem = null, today = today) else it }
            } catch (e: McasException) {
                _state.update { it.copy(loading = false, problem = e.problem) }
            }
        }
    }

    companion object {
        private const val RANGE = "range"

        /** "Everything": the first day the server accepts. */
        val EARLIEST: LocalDate = LocalDate.of(2000, 1, 1)

        /** Tables whose changes show in the list (reactions, their symptoms and medications). */
        val TABLES = setOf("episodes", "symptom_entries", "medication_entries", "day_tags")
    }
}
