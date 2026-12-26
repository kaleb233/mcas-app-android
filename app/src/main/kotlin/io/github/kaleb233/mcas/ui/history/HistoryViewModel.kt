package io.github.kaleb233.mcas.ui.history

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.DaySummaryDto
import com.mcas.core.api.Endpoints
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.data.Update
import io.github.kaleb233.mcas.ui.today.TodayViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth

/** The two ways to look back: a month, or the days next to each other as charts. */
enum class HistoryView { Calendar, Curves }

/** One month of the journal at a glance; [days] holds only days with data (the server sends no empty ones). */
data class HistoryData(
    val month: YearMonth,
    val today: LocalDate,
    val selected: LocalDate,
    val days: Map<LocalDate, DaySummaryDto> = emptyMap(),
    /** The month [days] belongs to; null until it was loaded. */
    val loaded: YearMonth? = null,
    val loading: Boolean = true,
    val problem: Problem? = null,
    val online: Boolean = true,
    val catalog: CatalogDto? = null,
    val view: HistoryView = HistoryView.Calendar,
)

/** The month calendar: loads the day summaries of a month and follows changes from elsewhere. */
class HistoryViewModel(private val graph: AppGraph, private val handle: SavedStateHandle) : ViewModel() {
    private val _state: MutableStateFlow<HistoryData>
    val state: StateFlow<HistoryData>

    private var loadJob: Job? = null
    private var reloadJob: Job? = null

    init {
        val today = graph.today()
        val month = handle.get<String>(MONTH)?.let(YearMonth::parse) ?: YearMonth.from(today)
        val selected = handle.get<String>(SELECTED)?.let(LocalDate::parse) ?: defaultDay(month, today)
        _state = MutableStateFlow(HistoryData(month, today, selected, view = handle.get<String>(VIEW)?.let(HistoryView::valueOf) ?: HistoryView.Calendar))
        state = _state.asStateFlow()
        viewModelScope.launch { graph.online.collect { online -> _state.update { it.copy(online = online) } } }
        viewModelScope.launch { graph.fromConnection(null) { it.catalog }.collect { catalog -> _state.update { it.copy(catalog = catalog) } } }
        viewModelScope.launch {
            graph.updates.collect { update ->
                if (update is Update.All || update is Update.Tables && update.tables.any { it in TodayViewModel.DAY_TABLES }) reloadSoon()
            }
        }
        viewModelScope.launch { graph.notices.collect { reloadSoon() } }
        load()
    }

    fun previousMonth() = setMonth(_state.value.month.minusMonths(1))

    fun nextMonth() {
        val next = _state.value.month.plusMonths(1)
        if (next <= YearMonth.from(graph.today())) setMonth(next)
    }

    fun setView(view: HistoryView) {
        handle[VIEW] = view.name
        _state.update { it.copy(view = view) }
    }

    fun select(date: LocalDate) {
        val current = _state.value
        if (date > graph.today() || YearMonth.from(date) != current.month) return
        handle[SELECTED] = date.toString()
        _state.update { it.copy(selected = date) }
    }

    fun refresh() {
        graph.session.connection?.let {
            it.refreshCatalog()
            it.retry()
        }
        load()
    }

    /** The screen shows again (e.g. back from a day): changes made meanwhile on this phone become visible. */
    fun shown() {
        if (_state.value.loaded != null) load(quiet = true)
    }

    private fun setMonth(month: YearMonth) {
        val today = graph.today()
        val selected = defaultDay(month, today)
        handle[MONTH] = month.toString()
        handle[SELECTED] = selected.toString()
        _state.update { it.copy(month = month, today = today, selected = selected, days = emptyMap(), loaded = null) }
        load()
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
        val month = _state.value.month
        val today = graph.today()
        loadJob?.cancel()
        if (!quiet) _state.update { it.copy(loading = true) }
        loadJob = viewModelScope.launch {
            try {
                // With the day before and after: a reaction counts on the day it started, also across midnight.
                val days = api.get(Endpoints.days, query = mapOf("from" to month.atDay(1).minusDays(1).toString(), "to" to month.atEndOfMonth().plusDays(1).toString()))
                val inMonth = days.map { LocalDate.parse(it.date) to it }.filter { (date, _) -> YearMonth.from(date) == month }.toMap()
                _state.update {
                    if (it.month == month) it.copy(days = inMonth, loaded = month, loading = false, problem = null, today = today) else it
                }
            } catch (e: McasException) {
                _state.update { it.copy(loading = false, problem = e.problem) }
            }
        }
    }

    companion object {
        private const val MONTH = "month"
        private const val SELECTED = "selected"
        private const val VIEW = "view"

        /** Today in the current month, otherwise the month's last day. */
        fun defaultDay(month: YearMonth, today: LocalDate): LocalDate =
            if (YearMonth.from(today) == month) today else minOf(month.atEndOfMonth(), today)
    }
}
