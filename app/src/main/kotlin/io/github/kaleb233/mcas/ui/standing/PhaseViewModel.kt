package io.github.kaleb233.mcas.ui.standing

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mcas.core.Rules
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.Endpoints
import com.mcas.core.api.ErrorCodes
import com.mcas.core.api.McasJson
import com.mcas.core.api.MedicationDefDto
import com.mcas.core.api.MedicationDefInput
import com.mcas.core.api.ScheduleChangeInput
import com.mcas.core.api.ScheduleDto
import com.mcas.core.api.ScheduleInput
import com.mcas.core.api.ScheduleSuggestionDto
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
import io.github.kaleb233.mcas.ui.entry.plainNumber
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.serializer
import java.time.LocalDate

data class PhaseUiState(
    val mode: PhaseMode,
    val today: LocalDate,
    val draft: PhaseDraft? = null,
    /** The phase to correct or to change; null for a new medication. */
    val phase: ScheduleDto? = null,
    val catalog: CatalogDto? = null,
    val loadProblem: Problem? = null,
    val saving: Boolean = false,
    /** A request went out without an answer: only the same can be sent again. */
    val unknown: Boolean = false,
    val problem: Problem? = null,
    /** The phase was changed elsewhere; the form shows it as it is now. */
    val outdated: Boolean = false,
    /** Dose or times cannot be changed: the medication is not taken any more. */
    val over: Boolean = false,
    val issues: Set<PhaseIssue> = emptySet(),
    val confirmingDelete: Boolean = false,
    val done: Boolean = false,
) {
    val locked: Boolean get() = saving || unknown
    val counting: Boolean get() = draft?.counting(mode, phase, today) == true
}

/**
 * The form of a phase (ADR 0023): sets up a medication, corrects a phase or deletes it, or changes dose and times from a
 * day on – saved safely like every entry (ADR 0018). Phases depend on each other and are never merged: one that was
 * changed elsewhere meanwhile is shown again before anything is saved.
 */
class PhaseViewModel(
    private val graph: AppGraph,
    private val handle: SavedStateHandle,
    val mode: PhaseMode,
    private val phaseId: String? = null,
    suggestion: ScheduleSuggestionDto? = null,
    /** Correcting a phase so that it counts without entries from today on. */
    private val count: Boolean = false,
) : ViewModel() {
    private val api: McasApi? get() = graph.session.connection?.api
    private val openedAt: Long = handle[OPENED_AT] ?: graph.clock().also { handle[OPENED_AT] = it }
    private val book = RowBook(handle)

    private val _state = MutableStateFlow(PhaseUiState(mode, graph.today()))
    val state: StateFlow<PhaseUiState> = _state.asStateFlow()

    init {
        val saved = handle.get<String>(DRAFT)?.let { McasJson.decodeFromString(PhaseDraft.serializer(), it) }
        val phase = handle.get<String>(PHASE)?.let { McasJson.decodeFromString(ScheduleDto.serializer(), it) }
        _state.update { it.copy(draft = saved, phase = phase, unknown = book.unknown) }
        viewModelScope.launch { graph.session.connection?.catalog?.collect { catalog -> _state.update { it.copy(catalog = catalog) } } }
        if (saved == null) viewModelScope.launch { start(suggestion) }
    }

    private suspend fun start(suggestion: ScheduleSuggestionDto?) {
        when {
            phaseId != null -> {
                val phase = try {
                    find(api ?: return)
                } catch (e: McasException) {
                    _state.update { it.copy(loadProblem = e.problem) }
                    return
                }
                when {
                    phase != null -> show(phase)
                    mode == PhaseMode.Change -> _state.update { it.copy(over = true) }
                    else -> _state.update { it.copy(loadProblem = Problem.Server(404, ErrorCodes.NOT_FOUND)) }
                }
            }
            suggestion != null -> {
                val catalog = graph.session.connection?.catalog?.filterNotNull()?.first() ?: return
                setDraft(suggestion.toDraft(catalog.medications.firstOrNull { it.id == suggestion.medicationDefId }?.kind))
            }
            else -> setDraft(PhaseDraft(graph.today().toString()))
        }
    }

    /**
     * The phase the form is about. A change is about what is taken now: the phase it was opened for may be over by then,
     * because somebody else has changed the plan or because a day has passed.
     */
    private suspend fun find(api: McasApi): ScheduleDto? {
        val phases = api.get(Endpoints.scheduleList)
        val phase = phases.firstOrNull { it.id == phaseId }
        if (mode != PhaseMode.Change) return phase
        val medication = phase?.medicationDefId ?: _state.value.phase?.medicationDefId
        val now = regularMedications(phases.filter { it.medicationDefId == medication }, graph.today()) { it }.singleOrNull()
        return now?.takeIf { it.state == MedicationState.Running }?.phase
    }

    private fun show(phase: ScheduleDto) {
        handle[PHASE] = McasJson.encodeToString(ScheduleDto.serializer(), phase)
        _state.update { it.copy(phase = phase, today = graph.today()) }
        setDraft(if (mode == PhaseMode.Change) phase.toChangeDraft(graph.today()) else phase.toDraft().let { it.copy(counts = it.counts || count) })
    }

    fun edit(change: (PhaseDraft) -> PhaseDraft) {
        val current = _state.value
        if (current.locked) return
        setDraft(change(current.draft ?: return))
        _state.update { it.copy(issues = emptySet(), problem = null, outdated = false, confirmingDelete = false) }
    }

    /** Takes the usual dose and the usual ramp-up of its kind along, unless the person has typed something else. */
    fun pickMedication(id: String) {
        val medications = _state.value.catalog?.medications.orEmpty()
        fun dose(medication: MedicationDefDto?) = medication?.defaultDose?.let(::plainNumber).orEmpty()
        fun rampUp(medication: MedicationDefDto?) = "${Rules.defaultRampUp(medication?.kind)}"
        val picked = medications.firstOrNull { it.id == id }
        edit { draft ->
            // What came along with another medication goes with it.
            val before = medications.firstOrNull { it.id == draft.medicationId }
            draft.copy(
                medicationId = id,
                dose = if (draft.dose.isBlank() || draft.dose == dose(before)) dose(picked) else draft.dose,
                rampUp = if (draft.rampUp.isBlank() || draft.rampUp == rampUp(before)) rampUp(picked) else draft.rampUp,
            )
        }
    }

    fun createMedication(name: String) {
        if (name.isBlank() || _state.value.locked) return
        val api = api ?: return
        val row = book.row("medication:${name.trim().lowercase()}", openedAt, graph.clock())
        _state.update { it.copy(saving = true, problem = null) }
        viewModelScope.launch {
            val result = sendRow(
                api, row, Endpoints.medications.create, MedicationDefInput.serializer(),
                { MedicationDefInput(name.trim(), id = row.id, createdAt = row.createdAt) }, ::persist,
            )
            _state.update { it.copy(saving = false) }
            when (result) {
                is RowResult.Saved -> {
                    val medication = result.answer.value
                    graph.session.connection?.updateCatalog { it.copy(medications = it.medications.filter { known -> known.id != medication.id } + medication) }
                    pickMedication(medication.id)
                }
                RowResult.Gone -> Unit
                is RowResult.Unknown -> _state.update { it.copy(problem = result.problem) }
                is RowResult.Failed -> _state.update { it.copy(problem = result.problem) }
            }
        }
    }

    fun save() {
        val current = _state.value
        if (current.saving) return
        // "Send again" repeats what went out without an answer: a deletion, a new medication, or the phase.
        val unknown = book.rows.values.firstOrNull { it.state == RowState.Unknown }
        if (unknown?.key == DELETE) return sendDelete()
        if (unknown != null && unknown.key != MAIN) return sendMedicationAgain(unknown)
        val draft = current.draft ?: return
        val counting = current.counting
        if (unknown == null) {
            val issues = draft.issues(counting)
            if (issues.isNotEmpty()) {
                _state.update { it.copy(issues = issues) }
                return
            }
        }
        val api = api ?: return
        val phase = current.phase
        val now = graph.clock()
        _state.update { it.copy(saving = true, problem = null, outdated = false) }
        graph.appScope.launch {
            // What has gone out says it already.
            val since = if (unknown != null || !counting || mode == PhaseMode.Change || phase != null && phase.countsFrom != 0L) now else try {
                since(api, draft.medicationId!!)
            } catch (e: McasException) {
                return@launch stopped(e.problem)
            }
            val result: RowResult<ScheduleDto> = when (mode) {
                PhaseMode.New -> {
                    val row = book.row(MAIN, openedAt, now)
                    sendRow(api, row, Endpoints.schedules.create, ScheduleInput.serializer(), { draft.createInput(row, counting, since) }, ::persist)
                }
                PhaseMode.Edit -> sendRow(
                    api, book.row(MAIN, openedAt, now, phaseId), Endpoints.schedules.update, ScheduleInput.serializer(), { draft.updateInput(phase!!, counting, since) },
                    ::persist, mapOf("id" to phaseId!!), arrived = { sent -> find(api)?.takeIf { it.says(sent) } },
                )
                PhaseMode.Change -> {
                    val row = book.row(MAIN, openedAt, now)
                    val running = phase!!
                    sendRow(api, row, Endpoints.changeSchedule, ScheduleChangeInput.serializer(), { draft.changeInput(row, running) }, ::persist, mapOf("id" to running.id))
                }
            }
            when (result) {
                is RowResult.Saved -> finish(Notice.Saved())
                RowResult.Gone -> finish(Notice.GoneMeanwhile)
                is RowResult.Unknown -> stopped(result.problem)
                is RowResult.Failed -> {
                    if (mode == PhaseMode.Change) book.forget(MAIN)
                    if ((result.problem as? Problem.Server)?.code == ErrorCodes.STALE) showAgain(api, result.problem) else stopped(result.problem)
                }
            }
        }
    }

    /** From when on it counts without entries if that begins now ([countsSince]). */
    private suspend fun since(api: McasApi, medication: String): Long {
        val today = graph.today()
        val entered = api.get(Endpoints.day, path = mapOf("date" to today.toString())).medications
        return countsSince(entered.filter { it.medicationDefId == medication }.map { it.timestamp }, today, graph.zone())
    }

    /** The phase was changed elsewhere: the person sees it as it is now and decides again. */
    private suspend fun showAgain(api: McasApi, problem: Problem) {
        if (_state.value.done) return stopped(problem)
        val phase = try {
            find(api)
        } catch (e: McasException) {
            return stopped(e.problem)
        }
        if (phase == null) {
            return if (mode == PhaseMode.Change) _state.update { it.copy(saving = false, over = true, draft = null) } else finish(Notice.GoneMeanwhile)
        }
        show(phase)
        _state.update { it.copy(saving = false, outdated = true) }
    }

    private fun sendMedicationAgain(row: RowSave) {
        _state.update { it.copy(unknown = false) }
        createMedication(row.key.substringAfter(':'))
    }

    /** Only for what was set up by mistake; a medication that was taken is ended instead. */
    fun delete() {
        val current = _state.value
        if (mode != PhaseMode.Edit || current.locked) return
        if (!current.confirmingDelete) _state.update { it.copy(confirmingDelete = true) } else sendDelete()
    }

    private fun sendDelete() {
        val id = phaseId ?: return
        val api = api ?: return
        val rev = _state.value.phase?.rev ?: 0
        _state.update { it.copy(saving = true, problem = null) }
        graph.appScope.launch {
            val result = sendRow(
                api, book.row(DELETE, openedAt, graph.clock(), id), Endpoints.schedules.delete, Unit.serializer(), { }, ::persist,
                mapOf("id" to id), mapOf("baseRev" to "$rev"),
            )
            when (result) {
                is RowResult.Saved -> finish(Notice.Deleted(result.answer.conflicts))
                RowResult.Gone -> finish(Notice.Deleted())
                is RowResult.Unknown -> stopped(result.problem)
                is RowResult.Failed -> stopped(result.problem)
            }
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

    private fun finish(notice: Notice) {
        graph.notify(notice)
        _state.update { it.copy(saving = false, done = true) }
    }

    private fun stopped(problem: Problem) {
        // The sheet may be closed already; then the person still learns that it was not saved.
        if (_state.value.done) graph.notify(Notice.Failed(problem))
        _state.update { it.copy(saving = false, problem = problem) }
    }

    private fun setDraft(draft: PhaseDraft) {
        handle[DRAFT] = McasJson.encodeToString(PhaseDraft.serializer(), draft)
        _state.update { it.copy(draft = draft) }
    }

    private fun persist(row: RowSave) {
        book.persist(row)
        _state.update { it.copy(unknown = book.unknown) }
    }

    private companion object {
        const val DRAFT = "draft"
        const val PHASE = "phase"
        const val OPENED_AT = "openedAt"
        const val MAIN = "main"
        const val DELETE = "delete"
    }
}
