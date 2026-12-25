package io.github.kaleb233.mcas.ui.standing

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.Endpoints
import com.mcas.core.api.ErrorCodes
import com.mcas.core.api.ScheduleStopInput
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.Notice
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.data.RowBook
import io.github.kaleb233.mcas.data.RowResult
import io.github.kaleb233.mcas.data.RowSave
import io.github.kaleb233.mcas.data.sendRow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate

data class PauseUiState(
    /** Ending the medication instead of pausing it. */
    val ending: Boolean,
    val today: LocalDate,
    val medication: RegularMedication? = null,
    val catalog: CatalogDto? = null,
    /** Until further notice; otherwise it goes on by itself on [day]. */
    val open: Boolean = false,
    val day: LocalDate = today.plusDays(7),
    val loadProblem: Problem? = null,
    val saving: Boolean = false,
    /** A request went out without an answer: only the same can be sent again. */
    val unknown: Boolean = false,
    val problem: Problem? = null,
    /** The plan was changed elsewhere; the sheet shows it as it is now. */
    val outdated: Boolean = false,
    val done: Boolean = false,
) {
    val locked: Boolean get() = saving || unknown

    /** It is switched off already; only when it goes on is still to say. */
    val off: Boolean get() = medication?.state == MedicationState.Paused

    /** The last day on which it can go on by itself: the end of what is taken now and planned after that, if there is one. */
    val latest: LocalDate? get() = medication?.let { it.planned.lastOrNull() ?: it.phase.takeIf { _ -> it.state == MedicationState.Running } }?.endDate?.let(LocalDate::parse)

    /** Whether a day is left to come back on; otherwise it can only stay off. */
    val comesBack: Boolean get() = latest.let { it == null || it > today }

    /** What was planned for later and goes with this. */
    val dropped get() = if (ending || open) medication?.planned.orEmpty() else emptyList()
}

/** Pauses a regular medication until a day or until further notice, or ends it; what that means is said before (ADR 0023). */
class PauseViewModel(
    private val graph: AppGraph,
    private val handle: SavedStateHandle,
    private val medicationId: String,
    ending: Boolean,
    /** Asked because switching off drops what is planned for later. */
    open: Boolean,
) : ViewModel() {
    private val book = RowBook(handle)
    private val _state = MutableStateFlow(PauseUiState(ending, graph.today(), open = handle[OPEN] ?: open, unknown = book.unknown))
    val state: StateFlow<PauseUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch { graph.session.connection?.catalog?.collect { catalog -> _state.update { it.copy(catalog = catalog) } } }
        viewModelScope.launch {
            try {
                graph.session.connection?.api?.let { load(it) }
            } catch (e: McasException) {
                _state.update { it.copy(loadProblem = e.problem) }
            }
        }
    }

    private suspend fun load(api: McasApi, outdated: Boolean = false) {
        val today = graph.today()
        val phases = api.get(Endpoints.scheduleList).filter { it.medicationDefId == medicationId }
        val medication = regularMedications(phases, today) { it }.firstOrNull()
        val next = medication?.takeIf { it.state == MedicationState.Paused }?.planned?.firstOrNull()?.let { LocalDate.parse(it.startDate) }
        _state.update { state ->
            val day = handle.get<String>(DAY)?.let(LocalDate::parse) ?: next ?: today.plusDays(7)
            val loaded = state.copy(medication = medication, today = today, outdated = outdated, loadProblem = if (medication == null) Problem.Server(404, ErrorCodes.NOT_FOUND) else null)
            // Off without a day to come back, or with one: the sheet starts with what is so.
            loaded.copy(open = !loaded.comesBack || handle[OPEN] ?: if (loaded.off) next == null else state.open, day = loaded.latest?.let { minOf(day, it) } ?: day)
        }
    }

    fun setOpen(open: Boolean) {
        if (_state.value.locked) return
        handle[OPEN] = open
        _state.update { it.copy(open = open, problem = null, outdated = false) }
    }

    fun setDay(day: LocalDate) {
        if (_state.value.locked) return
        handle[DAY] = day.toString()
        _state.update { it.copy(day = day, problem = null, outdated = false) }
    }

    fun save() {
        val current = _state.value
        val medication = current.medication
        if (current.saving || medication == null && !current.unknown) return
        val api = graph.session.connection?.api ?: return
        val now = graph.clock()
        val row = book.row(MAIN, now, now)
        val input = {
            ScheduleStopInput(
                medication!!.rev, resumeOn = current.day.toString().takeUnless { current.ending || current.open }, ended = current.ending, at = now, newId = row.id,
            )
        }
        _state.update { it.copy(saving = true, problem = null, outdated = false) }
        graph.appScope.launch {
            val result = sendRow(api, row, Endpoints.stopMedication, ScheduleStopInput.serializer(), input, ::persist, mapOf("id" to medicationId))
            when (result) {
                is RowResult.Saved -> {
                    graph.notify(Notice.Saved())
                    _state.update { it.copy(saving = false, done = true) }
                }
                is RowResult.Unknown -> stopped(result.problem)
                // The phase it would have come back with is deleted: nothing was saved.
                RowResult.Gone -> {
                    book.forget(MAIN)
                    showAgain(api, Problem.Server(409, ErrorCodes.DELETED))
                }
                is RowResult.Failed -> {
                    book.forget(MAIN)
                    if ((result.problem as? Problem.Server)?.code == ErrorCodes.STALE) showAgain(api, result.problem) else stopped(result.problem)
                }
            }
        }
    }

    /** Somebody changed the plan meanwhile: the person sees what they would switch off now and decides again. */
    private suspend fun showAgain(api: McasApi, problem: Problem) {
        if (_state.value.done) return stopped(problem)
        try {
            load(api, outdated = true)
            _state.update { it.copy(saving = false) }
        } catch (e: McasException) {
            stopped(e.problem)
        }
    }

    /** Sheet closed by the person: a save still running goes on in the app scope and reports back. */
    fun close() = _state.update { it.copy(done = true) }

    /** The sheet is gone, whoever closed it: what is still being saved reports by itself from here on. */
    override fun onCleared() {
        val saving = _state.value.saving
        close()
        graph.sheetLeft(book, saving, _state.value.problem)
    }

    private fun stopped(problem: Problem) {
        if (_state.value.done) graph.notify(Notice.Failed(problem))
        _state.update { it.copy(saving = false, problem = problem) }
    }

    private fun persist(row: RowSave) {
        book.persist(row)
        _state.update { it.copy(unknown = book.unknown) }
    }

    private companion object {
        const val OPEN = "open"
        const val DAY = "day"
        const val MAIN = "main"
    }
}
