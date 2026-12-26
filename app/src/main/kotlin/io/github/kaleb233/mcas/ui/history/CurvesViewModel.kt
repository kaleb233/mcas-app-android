package io.github.kaleb233.mcas.ui.history

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.Endpoints
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.data.Update
import io.github.kaleb233.mcas.ui.today.TodayViewModel
import io.github.kaleb233.mcas.ui.trials.trialsIfAny
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate

/** The curves of a range that ends with [end], and the day or week that is marked in all of them. */
data class CurvesData(
    val today: LocalDate,
    val range: CurveRange = CurveRange.Weeks,
    val end: LocalDate = today,
    /** Null until this very range was loaded. */
    val curves: Curves? = null,
    val selected: CurveStep? = null,
    val loading: Boolean = true,
    val problem: Problem? = null,
    val online: Boolean = true,
    val catalog: CatalogDto? = null,
)

/** Loads the days of a range with what was tried and taken in it, in one go, and follows changes from elsewhere. */
class CurvesViewModel(private val graph: AppGraph, private val handle: SavedStateHandle) : ViewModel() {
    private val _state = MutableStateFlow(
        graph.today().let { today ->
            CurvesData(
                today,
                range = handle.get<String>(RANGE)?.let(CurveRange::valueOf) ?: CurveRange.Weeks,
                end = handle.get<String>(END)?.let(LocalDate::parse) ?: today,
            )
        },
    )
    val state: StateFlow<CurvesData> = _state.asStateFlow()

    private var loadJob: Job? = null
    private var reloadJob: Job? = null

    init {
        handle.get<String>(SELECTED)?.let(LocalDate::parse)?.let { date -> _state.update { it.copy(selected = it.stepOf(date)) } }
        viewModelScope.launch { graph.online.collect { online -> _state.update { it.copy(online = online) } } }
        viewModelScope.launch { graph.fromConnection(null) { it.catalog }.collect { catalog -> _state.update { it.copy(catalog = catalog) } } }
        viewModelScope.launch {
            graph.updates.collect { update ->
                if (update is Update.All || update is Update.Tables && update.tables.any { it in TABLES }) reloadSoon()
            }
        }
        viewModelScope.launch { graph.notices.collect { reloadSoon() } }
        load()
    }

    /** Another range that ends on the same day; one up to today moves on with it. */
    fun setRange(range: CurveRange) = _state.value.let { if (range != it.range) show(range, if (it.end == it.today) graph.today() else it.end) }

    fun earlier() = _state.value.let { show(it.range, it.end.minusDays(it.range.days)) }

    fun later() = _state.value.let { if (it.end < graph.today()) show(it.range, it.end.plusDays(it.range.days)) }

    /** A week of the year from close up, with the days before and after it. */
    fun zoom(step: CurveStep) = show(CurveRange.Weeks, step.last.plusDays((CurveRange.Weeks.days - 7) / 2))

    /** Marks the day or week with [date]; null marks nothing. */
    fun select(date: LocalDate?) {
        val step = date?.let { _state.value.stepOf(it) }
        if (date != null && step == null) return
        handle[SELECTED] = step?.last?.toString()
        _state.update { it.copy(selected = step) }
    }

    fun refresh() {
        graph.session.connection?.let {
            it.refreshCatalog()
            it.retry()
        }
        load()
    }

    /** The page shows again: changes made meanwhile on this phone become visible, and over night the range moves on with the day. */
    fun shown() {
        val current = _state.value
        val today = graph.today()
        when {
            current.today == today -> if (current.curves != null || current.problem != null) load(quiet = true)
            current.end == current.today -> show(current.range, today)
            else -> {
                // The range stays; what is called yesterday does not.
                _state.update { it.copy(today = today) }
                load(quiet = true)
            }
        }
    }

    private fun show(range: CurveRange, end: LocalDate) {
        val today = graph.today()
        val last = minOf(end, today)
        handle[RANGE] = range.name
        handle[END] = last.toString().takeIf { last != today }
        handle[SELECTED] = null
        _state.update { it.copy(today = today, range = range, end = last, curves = null, selected = null, problem = null) }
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
        val connection = graph.session.connection ?: return
        val (range, end) = _state.value.let { it.range to it.end }
        loadJob?.cancel()
        if (!quiet) _state.update { it.copy(loading = true) }
        loadJob = viewModelScope.launch {
            try {
                val curves = coroutineScope {
                    val (from, to) = end.minusDays(range.days - 1 + Curves.BEFORE) to end.plusDays(Curves.AFTER)
                    val days = async { connection.api.get(Endpoints.days, query = mapOf("from" to from.toString(), "to" to to.toString())) }
                    val trials = async { connection.trialsIfAny() }
                    val phases = async { connection.api.get(Endpoints.scheduleList) }
                    Curves.of(range, end, days.await(), trials.await(), phases.await())
                }
                _state.update { it.copy(curves = curves, loading = false, problem = null) }
            } catch (e: McasException) {
                _state.update { it.copy(loading = false, problem = e.problem) }
            }
        }
    }

    private fun CurvesData.stepOf(date: LocalDate): CurveStep? = Curves.steps(range, end).firstOrNull { date in it }

    private companion object {
        const val RANGE = "curveRange"
        const val END = "curveEnd"
        const val SELECTED = "curveSelected"
        val TABLES = TodayViewModel.DAY_TABLES + setOf("trials", "medication_schedules")
    }
}
