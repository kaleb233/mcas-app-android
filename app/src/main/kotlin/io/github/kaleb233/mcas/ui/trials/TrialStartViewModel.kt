package io.github.kaleb233.mcas.ui.trials

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.Endpoints
import com.mcas.core.api.ErrorCodes
import com.mcas.core.api.FoodInput
import com.mcas.core.api.McasJson
import com.mcas.core.api.MedicationDefInput
import com.mcas.core.api.ScheduleDto
import com.mcas.core.api.TrialCheckDto
import com.mcas.core.api.TrialDto
import com.mcas.core.api.TrialInput
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.Notice
import io.github.kaleb233.mcas.client.Answer
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.data.RowBook
import io.github.kaleb233.mcas.data.RowResult
import io.github.kaleb233.mcas.data.RowSave
import io.github.kaleb233.mcas.data.RowState
import io.github.kaleb233.mcas.data.sendRow
import io.github.kaleb233.mcas.ui.standing.asDays
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TrialStartState(
    val now: LocalDateTime,
    /** Null: the person has yet to say which kind. */
    val draft: TrialDraft? = null,
    /** Started for something certain; there is no other kind to choose. */
    val again: Boolean = false,
    val catalog: CatalogDto? = null,
    /** The plans of the regular medication, as whole days; null until they were loaded. */
    val phases: List<ScheduleDto>? = null,
    /** What is to be known before this is tried; null while it is not known (yet). */
    val check: TrialCheckDto? = null,
    val loadProblem: Problem? = null,
    val saving: Boolean = false,
    /** A request went out without an answer: only the same can be sent again. */
    val unknown: Boolean = false,
    val problem: Problem? = null,
    val issues: Set<TrialIssue> = emptySet(),
    /** Time has passed since the sheet said when it begins: the person sees it as it is now before it is saved. */
    val moved: Boolean = false,
    /** What this form has added to the catalogue. */
    val added: Set<String> = emptySet(),
    val done: Boolean = false,
) {
    val today: LocalDate get() = now.toLocalDate()
    val locked: Boolean get() = saving || unknown

    /** What the form has to know about the regular medication is there; food and habits have nothing to do with it. */
    val ready: Boolean get() = phases != null || draft?.kind?.ofMedication == false

    /** The medication was added with this form: nothing was entered with it before, so its unit can still be any. */
    val isNew: Boolean get() = draft?.thingId != null && draft.thingId in added

    /** It is about something taken regularly, and nothing is. */
    val needsRegular: Boolean get() = (draft?.kind == TrialKind.Dose || draft?.kind == TrialKind.Omit) && phases?.isEmpty() == true
}

/**
 * Starts a trial (ADR 0025), saved safely like every entry (ADR 0018). While the person fills in the form, it asks what is
 * to be known before: another trial on these days, one that ended just before, or a severe reaction to the same thing. The
 * app never says what to try, and never a dose.
 */
class TrialStartViewModel(
    private val graph: AppGraph,
    private val handle: SavedStateHandle,
    /** How much is usually eaten, in the person's language. */
    private val portion: String,
    /** The trial to be done once more. */
    private val againId: String? = null,
) : ViewModel() {
    private val api: McasApi? get() = graph.session.connection?.api
    private val openedAt: Long = handle[OPENED_AT] ?: graph.clock().also { handle[OPENED_AT] = it }
    private val book = RowBook(handle)

    private val _state = MutableStateFlow(TrialStartState(now(), again = againId != null, unknown = book.unknown, added = added()))
    val state: StateFlow<TrialStartState> = _state.asStateFlow()

    /** The day on which the sheet last said when it begins; Android may have stopped the app in between. */
    private var seenOn: LocalDate = handle.get<String>(SEEN_ON)?.let(LocalDate::parse) ?: _state.value.today
        set(value) {
            field = value
            handle[SEEN_ON] = value.toString()
        }

    private var loadJob: Job? = null
    private var checkJob: Job? = null

    init {
        handle.get<String>(DRAFT)?.let { saved -> _state.update { it.copy(draft = McasJson.decodeFromString(TrialDraft.serializer(), saved)) } }
        viewModelScope.launch { graph.session.connection?.catalog?.collect { catalog -> _state.update { it.copy(catalog = catalog) } } }
        load()
        if (!_state.value.locked) catchUp()
    }

    private fun added(): Set<String> = book.rows.values.filter { it.key.startsWith(MEDICATION) && it.state == RowState.Done }.map { it.id }.toSet()

    private fun now(): LocalDateTime = Instant.ofEpochMilli(graph.clock()).atZone(graph.zone()).toLocalDateTime()

    private fun load() {
        val connection = graph.session.connection ?: return
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            try {
                connection.needCatalog()
                val phases = connection.api.get(Endpoints.scheduleList).asDays(graph.zone())
                val news = phases != _state.value.phases
                _state.update { it.copy(phases = phases, now = now(), loadProblem = null) }
                if (againId != null && _state.value.draft == null) {
                    val trial = find(connection.api, againId)
                    setDraft(TrialDraft.again(trial, now()))
                }
                if (news || _state.value.check == null) look()
            } catch (e: McasException) {
                _state.update { it.copy(loadProblem = e.problem) }
            }
        }
    }

    private suspend fun find(api: McasApi, id: String): TrialDto = api.get(Endpoints.trialReport, path = mapOf("id" to id)).group.trials.first { it.id == id }

    /** What could not be loaded gets another try. */
    fun retry() {
        graph.session.connection?.let {
            it.refreshCatalog()
            it.retry()
        }
        _state.update { it.copy(loadProblem = null) }
        load()
    }

    /** The person comes back to the sheet, perhaps the next day: what follows from the time and from the plan may be something else by now. */
    fun shown() {
        val current = _state.value
        if (current.locked) return
        catchUp()
        if (current.loadProblem != null || current.phases != null && current.draft?.kind?.ofMedication == true) load()
    }

    /** Whether the sheet says something else about its first day now than it did before. A day the person chose may be over: they have to see that. */
    private fun catchUp(): Boolean {
        val now = now()
        val before = _state.value
        val draft = before.draft?.begun(now)
        val changed = now.toLocalDate() != seenOn || draft?.start != before.draft?.start
        _state.update { it.copy(now = now, moved = it.moved || draft != null && isOver(draft, now.toLocalDate())) }
        seenOn = now.toLocalDate()
        if (draft != null && changed) {
            setDraft(draft)
            look()
        }
        return changed
    }

    /** Whether the first day of [draft] is over on [today] and was not when the sheet was last seen. */
    private fun isOver(draft: TrialDraft, today: LocalDate): Boolean = draft.from < today && draft.from >= seenOn

    fun choose(kind: TrialKind) {
        if (_state.value.locked) return
        _state.update { it.copy(now = now()) }
        setDraft(TrialDraft.new(kind, now(), portion))
        look()
    }

    /** Back to the kinds. */
    fun otherKind() {
        if (_state.value.locked || _state.value.again) return
        handle.remove<String>(DRAFT)
        checkJob?.cancel()
        _state.update { it.copy(draft = null, check = null, issues = emptySet(), problem = null) }
    }

    fun edit(change: (TrialDraft) -> TrialDraft) {
        val current = _state.value
        if (current.locked) return
        val before = current.draft ?: return
        val now = now()
        val after = change(before).begun(now)
        // What was confirmed was about something else.
        setDraft(if (after.thingId != before.thingId || after.title != before.title) after.copy(confirmedFor = null) else after)
        _state.update { it.copy(now = now, issues = emptySet(), problem = null, moved = after.start == before.start && (it.moved || isOver(after, now.toLocalDate()))) }
        seenOn = now.toLocalDate()
        if (after.question() != before.question()) look()
    }

    /** Asks what is to be known about the draft as it is now, once the person pauses. */
    private fun look() {
        checkJob?.cancel()
        _state.update { it.copy(check = null) }
        val current = _state.value
        val draft = current.draft ?: return
        if (!current.ready || !draft.complete(current.phases.orEmpty())) return
        val api = api ?: return
        checkJob = viewModelScope.launch {
            delay(PAUSE_MS)
            val check = try {
                api.get(Endpoints.trialCheck, query = draft.question())
            } catch (e: McasException) {
                // The start is checked again by whoever answers it.
                return@launch
            }
            _state.update { if (it.draft?.question() == draft.question()) it.copy(check = check) else it }
        }
    }

    /** Adds a food or a medication the catalogue does not have yet, and takes it. What it has, it has once: its history goes with it. */
    fun create(name: String) {
        val draft = _state.value.draft ?: return
        if (name.isBlank() || _state.value.locked) return
        val catalog = _state.value.catalog
        val known = if (draft.kind == TrialKind.Food) catalog?.foods?.map { it.id to it.name } else catalog?.medications?.map { it.id to it.name }
        known?.firstOrNull { (_, other) -> other.trim().equals(name.trim(), ignoreCase = true) }?.let { (id, _) -> return edit { it.copy(thingId = id) } }
        createThing(if (draft.kind == TrialKind.Food) FOOD else MEDICATION, name.trim())
    }

    private fun createThing(what: String, name: String) {
        val api = api ?: return
        val connection = graph.session.connection ?: return
        val row = book.row("$what${name.lowercase()}", openedAt, graph.clock())
        _state.update { it.copy(saving = true, problem = null) }
        viewModelScope.launch {
            val result: RowResult<String> = if (what == FOOD) {
                sendRow(api, row, Endpoints.foods.create, FoodInput.serializer(), { FoodInput(name, id = row.id, createdAt = row.createdAt) }, ::persist).then { food ->
                    connection.updateCatalog { it.copy(foods = it.foods.filter { known -> known.id != food.id } + food) }
                    food.id
                }
            } else {
                sendRow(api, row, Endpoints.medications.create, MedicationDefInput.serializer(), { MedicationDefInput(name, id = row.id, createdAt = row.createdAt) }, ::persist).then { medication ->
                    connection.updateCatalog { it.copy(medications = it.medications.filter { known -> known.id != medication.id } + medication) }
                    medication.id
                }
            }
            _state.update { it.copy(saving = false) }
            when (result) {
                is RowResult.Saved -> edit { it.copy(thingId = result.answer.value) }
                RowResult.Gone -> Unit
                is RowResult.Unknown -> _state.update { it.copy(problem = result.problem) }
                is RowResult.Failed -> _state.update { it.copy(problem = result.problem) }
            }
        }
    }

    fun save() {
        val current = _state.value
        if (current.saving) return
        // "Send again" repeats what went out without an answer: something new in the catalogue, or the trial.
        val unknown = book.rows.values.firstOrNull { it.state == RowState.Unknown }
        if (unknown != null && unknown.key != MAIN) {
            _state.update { it.copy(unknown = false) }
            return createThing(unknown.key.substringBefore(':') + ":", unknown.key.substringAfter(':'))
        }
        val draft = current.draft ?: return
        if (unknown == null) {
            if (!current.ready) return load()
            // The button said another day: the person sees the one it would be now, and decides once more.
            if (catchUp()) return _state.update { it.copy(moved = true, issues = emptySet(), problem = null) }
            val issues = draft.issues(current.phases.orEmpty(), current.check, graph.today())
            if (issues.isNotEmpty()) return _state.update { it.copy(issues = issues) }
        }
        val api = api ?: return
        val now = graph.clock()
        // It begins with this moment, not with the one the sheet was opened: what was due before is as usual.
        val row = book.row(MAIN, now, now).let { if (it.state == RowState.Pending) it.copy(createdAt = now) else it }
        _state.update { it.copy(saving = true, problem = null, moved = false) }
        graph.appScope.launch {
            // Started without the phone hearing of it, and changed elsewhere since: it is there.
            when (val result = sendRow(api, row, Endpoints.trials.create, TrialInput.serializer(), { draft.input(row) }, ::persist, arrived = { find(api, row.id) })) {
                is RowResult.Saved -> {
                    graph.notify(Notice.Saved())
                    _state.update { it.copy(saving = false, done = true) }
                }
                RowResult.Gone -> {
                    // Started and deleted again meanwhile, somewhere else.
                    graph.notify(Notice.GoneMeanwhile)
                    _state.update { it.copy(saving = false, done = true) }
                }
                is RowResult.Unknown -> stopped(result.problem)
                is RowResult.Failed -> refused(result.problem)
            }
        }
    }

    /** Something has changed since the form asked: it asks again, so the person sees what stands in the way. */
    private fun refused(problem: Problem) {
        stopped(problem)
        when ((problem as? Problem.Server)?.code) {
            ErrorCodes.TRIAL_OVERLAP, ErrorCodes.SAFETY_CONFIRMATION_REQUIRED -> look()
            ErrorCodes.TRIAL_PLAN -> load()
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

    private fun setDraft(draft: TrialDraft) {
        handle[DRAFT] = McasJson.encodeToString(TrialDraft.serializer(), draft)
        _state.update { it.copy(draft = draft) }
    }

    private fun persist(row: RowSave) {
        book.persist(row)
        _state.update { it.copy(unknown = book.unknown, added = added()) }
    }

    private fun <A, B> RowResult<A>.then(use: (A) -> B): RowResult<B> = when (this) {
        is RowResult.Saved -> RowResult.Saved(Answer(use(answer.value), answer.conflicts))
        RowResult.Gone -> RowResult.Gone
        is RowResult.Unknown -> this
        is RowResult.Failed -> this
    }

    private companion object {
        const val DRAFT = "draft"
        const val OPENED_AT = "openedAt"
        const val SEEN_ON = "seenOn"
        const val MAIN = "main"
        const val FOOD = "food:"
        const val MEDICATION = "medication:"

        /** Typing is over. */
        const val PAUSE_MS = 300L
    }
}
