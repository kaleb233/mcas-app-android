package io.github.kaleb233.mcas.ui.trials

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.ChallengeSafetyDto
import com.mcas.core.api.Endpoints
import com.mcas.core.api.ErrorCodes
import com.mcas.core.api.McasJson
import com.mcas.core.api.TrialDto
import com.mcas.core.api.TrialEndInput
import com.mcas.core.api.TrialInput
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
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.serializer

/** The two sheets about one trial: ending it, and correcting it. */
data class TrialEditState(
    val now: LocalDateTime,
    val trial: TrialDto? = null,
    val draft: TrialEditDraft? = null,
    val catalog: CatalogDto? = null,
    val loadProblem: Problem? = null,
    val saving: Boolean = false,
    /** A request went out without an answer: only the same can be sent again. */
    val unknown: Boolean = false,
    val problem: Problem? = null,
    /** Changed elsewhere meanwhile; the sheet shows the trial as it is now. */
    val outdated: Boolean = false,
    /**
     * Time has passed since the sheet was seen: the day it offered for the end is another one now, or the first day the person
     * chose is over. They see that before anything is saved.
     */
    val moved: Boolean = false,
    val issues: Set<TrialEditIssue> = emptySet(),
    /** Saved, it would go on or begin after all, and a doctor has to know first: this is why. */
    val asking: ChallengeSafetyDto? = null,
    val confirmingDelete: Boolean = false,
    val done: Boolean = false,
) {
    val today: LocalDate get() = now.toLocalDate()
    val locked: Boolean get() = saving || unknown

    /** Ending: what the last day may have been, today up to now or yesterday. */
    val lastDays: List<LocalDate> get() = trial?.takeUnless { it.isOver(today) }?.let { trial -> listOf(today, today.minusDays(1)).filter { it >= trial.start } }.orEmpty()
}

/** Ends a trial before the day planned, corrects what was written down about it, or deletes one that never was; saved safely (ADR 0018). */
class TrialEditViewModel(private val graph: AppGraph, private val handle: SavedStateHandle, private val trialId: String) : ViewModel() {
    private val api: McasApi? get() = graph.session.connection?.api
    private val openedAt: Long = handle[OPENED_AT] ?: graph.clock().also { handle[OPENED_AT] = it }
    private val book = RowBook(handle)

    private val _state = MutableStateFlow(TrialEditState(now(), unknown = book.unknown))
    val state: StateFlow<TrialEditState> = _state.asStateFlow()

    /** The day on which the sheet was last seen; Android may have stopped the app in between. */
    private var seenOn: LocalDate = handle.get<String>(SEEN_ON)?.let(LocalDate::parse) ?: _state.value.today
        set(value) {
            field = value
            handle[SEEN_ON] = value.toString()
        }

    private var loadJob: Job? = null

    init {
        val trial = handle.get<String>(TRIAL)?.let { McasJson.decodeFromString(TrialDto.serializer(), it) }
        val draft = handle.get<String>(DRAFT)?.let { McasJson.decodeFromString(TrialEditDraft.serializer(), it) }
        val asking = handle.get<String>(ASKING)?.let { McasJson.decodeFromString(ChallengeSafetyDto.serializer(), it) }
        _state.update { it.copy(trial = trial, draft = draft, asking = asking) }
        viewModelScope.launch { graph.session.connection?.catalog?.collect { catalog -> _state.update { it.copy(catalog = catalog) } } }
        if (trial == null) load() else if (!_state.value.locked) catchUp()
    }

    /** Only until the trial is there: what the person has written since would be gone. */
    private fun load() {
        if (loadJob?.isActive == true) return
        loadJob = viewModelScope.launch {
            try {
                api?.let { show(find(it)) }
            } catch (e: McasException) {
                if (e.isGone) finish(Notice.GoneMeanwhile) else _state.update { it.copy(loadProblem = e.problem) }
            }
        }
    }

    /** What could not be loaded gets another try. */
    fun retry() {
        graph.session.connection?.retry()
        _state.update { it.copy(loadProblem = null) }
        load()
    }

    /** The person comes back to the sheet, perhaps the next day; what could not be loaded gets another try. */
    fun shown() {
        val current = _state.value
        if (!current.locked) catchUp()
        if (current.loadProblem != null) load()
    }

    /** Whether the first day the person chose is over since they last saw the sheet. */
    private fun catchUp(): Boolean {
        val now = now()
        val slipped = _state.value.draft?.let { isOver(it, now.toLocalDate()) } == true
        _state.update { it.copy(now = now, moved = it.moved || slipped) }
        seenOn = now.toLocalDate()
        return slipped
    }

    private fun isOver(draft: TrialEditDraft, today: LocalDate): Boolean = draft.start != _state.value.trial?.startDate && draft.from < today && draft.from >= seenOn

    private val McasException.isGone: Boolean get() = (problem as? Problem.Server)?.status == 404

    private fun now(): LocalDateTime = Instant.ofEpochMilli(graph.clock()).atZone(graph.zone()).toLocalDateTime()

    private suspend fun find(api: McasApi): TrialDto = api.get(Endpoints.trialReport, path = mapOf("id" to trialId)).group.trials.first { it.id == trialId }

    private fun show(trial: TrialDto) {
        handle[TRIAL] = McasJson.encodeToString(TrialDto.serializer(), trial)
        _state.update { it.copy(trial = trial, now = now(), loadProblem = null, moved = false) }
        ask(null)
        setDraft(trial.toEditDraft())
        seenOn = _state.value.today
    }

    fun edit(change: (TrialEditDraft) -> TrialEditDraft) {
        val current = _state.value
        if (current.locked) return
        val before = current.draft ?: return
        val after = change(before)
        // What was asked and confirmed was about something else.
        val other = after.title.trim() != before.title.trim()
        setDraft(if (other) after.copy(confirmedFor = null) else after)
        if (other) ask(null)
        val now = now()
        val moved = after.start == before.start && (current.moved || isOver(after, now.toLocalDate()))
        _state.update { it.copy(now = now, issues = emptySet(), problem = null, outdated = false, confirmingDelete = false, moved = moved) }
        seenOn = now.toLocalDate()
    }

    /** Another first day. One that has yet to begin moves with all of its days, as it was planned. */
    fun begin(day: LocalDate) {
        val trial = _state.value.trial ?: return
        val ahead = trial.isAhead(now().toLocalDate())
        edit { draft -> draft.copy(start = day.toString(), end = if (ahead) draft.last.plusDays(ChronoUnit.DAYS.between(draft.from, day)).toString() else draft.end) }
    }

    /** [last] was its last day; today it ends with this moment. */
    fun end(last: LocalDate) {
        val trial = _state.value.trial ?: return
        if (_state.value.locked) return
        if (now().toLocalDate() != _state.value.today) return _state.update { it.copy(now = now(), moved = true) }
        val now = graph.clock()
        send(END) { api, row ->
            sendRow(api, row, Endpoints.endTrial, TrialEndInput.serializer(), { TrialEndInput(last.toString(), trial.rev, now) }, ::persist, mapOf("id" to trialId))
        }
    }

    fun save() {
        val trial = _state.value.trial ?: return
        val draft = _state.value.draft ?: return
        if (_state.value.locked) return
        if (catchUp()) return
        val issues = draft.issues(trial.what)
        if (issues.isNotEmpty()) return _state.update { it.copy(issues = issues) }
        send(MAIN) { api, row ->
            sendRow(api, row, Endpoints.trials.update, TrialInput.serializer(), { draft.input(trial) }, ::persist, mapOf("id" to trialId))
        }
    }

    /** Only for a trial that never was: one that was stopped is ended instead. */
    fun delete() {
        val current = _state.value
        val rev = current.trial?.rev ?: return
        if (current.locked) return
        if (!current.confirmingDelete) return _state.update { it.copy(confirmingDelete = true) }
        sendDelete(rev)
    }

    private fun sendDelete(rev: Long) = send(DELETE) { api, row ->
        sendRow(api, row, Endpoints.trials.delete, Unit.serializer(), { }, ::persist, mapOf("id" to trialId), mapOf("baseRev" to "$rev"))
    }

    /** The answer got lost: exactly the same goes out once more. */
    fun sendAgain() {
        if (_state.value.saving) return
        // What is sent is kept with the row; what is said here in its place never leaves the phone.
        when (book.rows.values.firstOrNull { it.state == RowState.Unknown }?.key) {
            END -> send(END) { api, row -> sendRow(api, row, Endpoints.endTrial, TrialEndInput.serializer(), { error("kept") }, ::persist, mapOf("id" to trialId)) }
            MAIN -> send(MAIN) { api, row -> sendRow(api, row, Endpoints.trials.update, TrialInput.serializer(), { error("kept") }, ::persist, mapOf("id" to trialId)) }
            DELETE -> sendDelete(_state.value.trial?.rev ?: 0)
        }
    }

    private fun send(key: String, attempt: suspend (McasApi, RowSave) -> RowResult<*>) {
        val api = api ?: return
        val now = graph.clock()
        val row = book.row(key, openedAt, now, trialId)
        _state.update { it.copy(saving = true, problem = null, outdated = false, moved = false) }
        graph.appScope.launch {
            when (val result = attempt(api, row)) {
                is RowResult.Saved -> finish(if (key == DELETE) Notice.Deleted(result.answer.conflicts) else Notice.Saved(result.answer.conflicts))
                RowResult.Gone -> finish(if (key == DELETE) Notice.Deleted() else Notice.GoneMeanwhile)
                is RowResult.Unknown -> stopped(result.problem)
                is RowResult.Failed -> {
                    val refused = result.problem as? Problem.Server
                    when {
                        refused?.code == ErrorCodes.STALE -> showAgain(api, refused)
                        // Ended or moved elsewhere: the day that was offered here is none of its days any more.
                        refused?.code == ErrorCodes.VALIDATION && key == END -> showAgain(api, refused)
                        refused?.code == ErrorCodes.SAFETY_CONFIRMATION_REQUIRED -> askForDoctor(refused)
                        else -> stopped(result.problem)
                    }
                }
            }
        }
    }

    /** Changed elsewhere, and nobody can tell what of it: the person sees the trial as it is now and decides again. */
    private suspend fun showAgain(api: McasApi, problem: Problem) {
        if (_state.value.done) return stopped(problem)
        try {
            val trial = find(api)
            if (trial.rev == _state.value.trial?.rev) return stopped(problem)
            show(trial)
            _state.update { it.copy(saving = false, outdated = true, confirmingDelete = false) }
        } catch (e: McasException) {
            if (e.isGone) finish(Notice.GoneMeanwhile) else stopped(e.problem)
        }
    }

    /** The answer says what a doctor has to know: the person sees it and can confirm, also once more if something came up since. */
    private fun askForDoctor(problem: Problem.Server) {
        stopped(problem)
        val safety = problem.details?.let { McasJson.decodeFromJsonElement(ChallengeSafetyDto.serializer(), it) } ?: return
        _state.value.draft?.let { setDraft(it.copy(confirmedFor = null)) }
        ask(safety)
    }

    /** Kept like the draft: without it a sheet that Android has brought back would say that a doctor has to know, but not of what. */
    private fun ask(safety: ChallengeSafetyDto?) {
        if (safety == null) handle.remove<String>(ASKING) else handle[ASKING] = McasJson.encodeToString(ChallengeSafetyDto.serializer(), safety)
        _state.update { it.copy(asking = safety) }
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
        if (_state.value.done) graph.notify(Notice.Failed(problem))
        _state.update { it.copy(saving = false, problem = problem) }
    }

    private fun setDraft(draft: TrialEditDraft) {
        handle[DRAFT] = McasJson.encodeToString(TrialEditDraft.serializer(), draft)
        _state.update { it.copy(draft = draft) }
    }

    private fun persist(row: RowSave) {
        book.persist(row)
        _state.update { it.copy(unknown = book.unknown) }
    }

    private companion object {
        const val TRIAL = "trial"
        const val DRAFT = "draft"
        const val ASKING = "asking"
        const val OPENED_AT = "openedAt"
        const val SEEN_ON = "seenOn"
        const val MAIN = "main"
        const val END = "end"
        const val DELETE = "delete"
    }
}
