package io.github.kaleb233.mcas.ui.standing

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mcas.core.Rules
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.Endpoints
import com.mcas.core.api.ErrorCodes
import com.mcas.core.api.IntakeExceptionDto
import com.mcas.core.api.IntakeExceptionInput
import com.mcas.core.api.McasJson
import com.mcas.core.api.StandingIntakeDto
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.Notice
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.data.RowBook
import io.github.kaleb233.mcas.data.RowResult
import io.github.kaleb233.mcas.data.RowSave
import io.github.kaleb233.mcas.data.RowState
import io.github.kaleb233.mcas.data.sendRow
import io.github.kaleb233.mcas.ui.entry.parseDecimal
import io.github.kaleb233.mcas.ui.entry.plainNumber
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.time.LocalDate

enum class IntakeChoice { Planned, Skipped, Other }

/** One planned intake with what the person says about it. */
@Serializable
data class IntakeDraft(val intake: StandingIntakeDto, val choice: IntakeChoice, val dose: String) {
    /** The dose is needed only where it was another one. */
    val invalid: Boolean get() = choice == IntakeChoice.Other && parseDecimal(dose).let { it == null || it !in Rules.DOSE }

    private val taken: Boolean get() = choice != IntakeChoice.Skipped
    private val otherDose: Double? get() = if (choice == IntakeChoice.Other) parseDecimal(dose) else null

    val changed: Boolean get() = this.taken != intake.taken || taken && (otherDose ?: intake.plannedDose) != intake.dose

    fun input() = IntakeExceptionInput(intake.medicationDefId, intake.date, intake.notedTime, taken, otherDose, intake.rev)

    /** It is stored like this as [rev]: what the person changes from here on is based on that. */
    fun saved(rev: Long) = copy(intake = intake.copy(taken = taken, dose = if (taken) otherDose ?: intake.plannedDose else null, rev = rev))

    companion object {
        fun of(intake: StandingIntakeDto) = IntakeDraft(
            intake,
            when {
                !intake.taken -> IntakeChoice.Skipped
                intake.isDifferent -> IntakeChoice.Other
                else -> IntakeChoice.Planned
            },
            (intake.dose ?: intake.plannedDose)?.let(::plainNumber).orEmpty(),
        )
    }
}

data class IntakeUiState(
    val medicationId: String,
    val date: LocalDate,
    val today: LocalDate,
    /** Null until they are loaded. */
    val intakes: List<IntakeDraft>? = null,
    val catalog: CatalogDto? = null,
    val loadProblem: Problem? = null,
    val saving: Boolean = false,
    /** A request went out without an answer: only the same can be sent again. */
    val unknown: Boolean = false,
    val problem: Problem? = null,
    /** Something was noted elsewhere meanwhile; the sheet shows it as it is now. */
    val outdated: Boolean = false,
    /** The person tried to save another dose that is none. */
    val checked: Boolean = false,
    /** It is taken as planned from now on, so it can be paused from here. */
    val running: Boolean = false,
    val done: Boolean = false,
) {
    val locked: Boolean get() = saving || unknown

    /** Not while something is said that is not saved yet: the other sheet takes the place of this one. */
    val canPause: Boolean get() = running && !locked && intakes?.none { it.changed } == true
}

/**
 * What was different about the planned intakes of one medication on a day (ADR 0023): left out, another dose, or as
 * planned after all. Only what the person changed is saved, each intake on its own; notes are never merged, so one that
 * was made elsewhere meanwhile is shown before anything is saved over it.
 */
class IntakeViewModel(private val graph: AppGraph, private val handle: SavedStateHandle, private val medicationId: String, private val date: LocalDate) : ViewModel() {
    private val book = RowBook(handle)
    private val _state = MutableStateFlow(IntakeUiState(medicationId, date, graph.today(), unknown = book.unknown))
    val state: StateFlow<IntakeUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch { graph.session.connection?.catalog?.collect { catalog -> _state.update { it.copy(catalog = catalog) } } }
        val saved = handle.get<String>(DRAFT)?.let { McasJson.decodeFromString(ListSerializer(IntakeDraft.serializer()), it) }
        if (saved != null) {
            _state.update { it.copy(intakes = saved) }
        } else {
            viewModelScope.launch {
                try {
                    graph.session.connection?.api?.let { set(load(it)) }
                } catch (e: McasException) {
                    _state.update { it.copy(loadProblem = e.problem) }
                }
            }
        }
        // Pausing is about now, so only today offers it; and what is tried is ended as a trial.
        if (date == graph.today()) {
            viewModelScope.launch {
                val phases = try {
                    graph.session.connection?.api?.get(Endpoints.scheduleList)
                } catch (e: McasException) {
                    null
                }
                _state.update { state -> state.copy(running = phases.orEmpty().any { it.medicationDefId == medicationId && it.isRunning(date) }) }
            }
        }
    }

    private suspend fun load(api: McasApi): List<IntakeDraft> =
        api.get(Endpoints.day, mapOf("date" to date.toString())).standing.filter { it.medicationDefId == medicationId }.map(IntakeDraft::of)

    fun edit(time: String, change: (IntakeDraft) -> IntakeDraft) {
        val current = _state.value
        if (current.locked) return
        set(current.intakes.orEmpty().map { if (it.intake.time == time) change(it) else it })
        _state.update { it.copy(problem = null, outdated = false, checked = false) }
    }

    fun save() {
        val current = _state.value
        val intakes = current.intakes ?: return
        if (current.saving) return
        if (!current.unknown && intakes.any { it.invalid }) return _state.update { it.copy(checked = true) }
        // What went out without an answer goes first, then whatever else is different.
        val waiting = intakes.filter { it.changed || book.rows[it.intake.notedTime]?.state == RowState.Unknown }
        if (waiting.isEmpty()) return close()
        val api = graph.session.connection?.api ?: return
        _state.update { it.copy(saving = true, problem = null, outdated = false) }
        graph.appScope.launch {
            for (draft in waiting) {
                val now = graph.clock()
                val row = book.row(draft.intake.notedTime, now, now, id = medicationId, again = true)
                val result = sendRow(
                    api, row, Endpoints.saveIntakeException, IntakeExceptionInput.serializer(), draft::input, ::persist, arrived = { sent -> stored(api, sent) },
                )
                when (result) {
                    is RowResult.Saved -> set(_state.value.intakes.orEmpty().map { if (it.intake.time == draft.intake.time) it.saved(result.answer.value.rev) else it })
                    RowResult.Gone -> Unit
                    is RowResult.Unknown -> return@launch stopped(result.problem)
                    is RowResult.Failed ->
                        return@launch if ((result.problem as? Problem.Server)?.code == ErrorCodes.STALE) showAgain(api, result.problem) else stopped(result.problem)
                }
            }
            graph.notify(Notice.Saved())
            _state.update { it.copy(saving = false, done = true) }
        }
    }

    /** What is noted about the intake now, if that is what was sent. */
    private suspend fun stored(api: McasApi, sent: IntakeExceptionInput): IntakeExceptionDto? {
        val intake = load(api).map { it.intake }.firstOrNull { it.notedTime == sent.time } ?: return null
        val same = intake.taken == sent.taken && (!sent.taken || intake.dose == (sent.dose ?: intake.plannedDose))
        return if (same) IntakeExceptionDto("", sent.medicationDefId, sent.date, sent.time, sent.taken, sent.dose, intake.rev, 0, 0) else null
    }

    private suspend fun showAgain(api: McasApi, problem: Problem) {
        if (_state.value.done) return stopped(problem)
        try {
            set(load(api))
            _state.update { it.copy(saving = false, outdated = true) }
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

    private fun set(intakes: List<IntakeDraft>) {
        handle[DRAFT] = McasJson.encodeToString(ListSerializer(IntakeDraft.serializer()), intakes)
        _state.update { it.copy(intakes = intakes) }
    }

    private fun persist(row: RowSave) {
        book.persist(row)
        _state.update { it.copy(unknown = book.unknown) }
    }

    private companion object {
        const val DRAFT = "draft"
    }
}
