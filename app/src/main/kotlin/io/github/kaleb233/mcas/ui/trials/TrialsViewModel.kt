package io.github.kaleb233.mcas.ui.trials

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mcas.core.api.ApplyVerdictInput
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.Endpoints
import com.mcas.core.api.ErrorCodes
import com.mcas.core.api.TrialDayInput
import com.mcas.core.api.TrialDto
import com.mcas.core.api.TrialGroupDto
import com.mcas.core.api.TrialReportDto
import com.mcas.core.api.TrialVerdictInput
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.Notice
import io.github.kaleb233.mcas.client.Compatibility
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.data.Connection
import io.github.kaleb233.mcas.data.RemoteConnection
import io.github.kaleb233.mcas.data.Update
import java.time.LocalDate
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Tables whose changes show in what became of a trial: the days themselves, and what else happened then or was eaten. */
private val TABLES = setOf(
    "trials", "daily_logs", "medication_schedules", "symptom_entries", "episodes", "day_tags", "meal_entries", "medication_entries", "intake_exceptions", "food_challenges",
)

private fun Update.concernsTrials(): Boolean = this is Update.All || this is Update.Tables && tables.any { it in TABLES }

/** Asks for trials. A server from before them does not know what is meant; then the person hears that it is too old. */
private suspend fun <T> Connection.askForTrials(ask: suspend (McasApi) -> T): T = try {
    ask(api)
} catch (e: McasException) {
    val problem = e.problem
    val unheard = problem is Problem.NotMcas || problem is Problem.Server && problem.status == 404
    val tooOld = if (unheard && this is RemoteConnection) Compatibility.problem(api.get(Endpoints.info), Compatibility.TRIALS_REVISION) else null
    throw if (tooOld != null) McasException(tooOld) else e
}

/** What is being tried, for pages that are complete without it: a server from before trials has none. Anything else that fails is said. */
suspend fun Connection.trialsIfAny(): List<TrialGroupDto> = try {
    askForTrials { it.get(Endpoints.trialList) }
} catch (e: McasException) {
    if (e.problem is Problem.Incompatible) emptyList() else throw e
}

// ---- All trials ------------------------------------------------------------------------------

data class TrialsData(
    val today: LocalDate,
    /** By what is tried, the latest first; null until they were loaded. */
    val groups: List<TrialGroupDto>? = null,
    val catalog: CatalogDto? = null,
    val loading: Boolean = true,
    /** Also when the paired server is too old for this page. */
    val problem: Problem? = null,
    val online: Boolean = true,
)

/** What was tried, what is being tried and what came of it (ADR 0025). */
class TrialsViewModel(private val graph: AppGraph) : ViewModel() {
    private val _state = MutableStateFlow(TrialsData(graph.today()))
    val state: StateFlow<TrialsData> = _state.asStateFlow()

    private var loadJob: Job? = null

    init {
        viewModelScope.launch { graph.online.collect { online -> _state.update { it.copy(online = online) } } }
        viewModelScope.launch { graph.fromConnection(null) { it.catalog }.collect { catalog -> _state.update { it.copy(catalog = catalog) } } }
        viewModelScope.launch { graph.updates.collect { if (it.concernsTrials()) load(quiet = true) } }
        // The sheets over this page save by themselves.
        viewModelScope.launch { graph.notices.collect { load(quiet = true) } }
        load()
    }

    /** The person comes back to the page: a day may have passed, or the page of a trial changed something. */
    fun shown() {
        _state.update { it.copy(today = graph.today()) }
        if (_state.value.groups != null) load(quiet = true) else if (_state.value.problem != null) load()
    }

    fun refresh() {
        graph.session.connection?.let {
            it.refreshCatalog()
            it.retry()
        }
        load()
    }

    private fun load(quiet: Boolean = false) {
        val connection = graph.session.connection ?: return
        loadJob?.cancel()
        if (!quiet) _state.update { it.copy(loading = true, problem = null) }
        loadJob = viewModelScope.launch {
            try {
                val groups = connection.askForTrials { it.get(Endpoints.trialList) }
                // The names of what is tried.
                connection.needCatalog()
                _state.update { it.copy(groups = groups, today = graph.today(), loading = false, problem = null) }
            } catch (e: McasException) {
                _state.update { it.copy(loading = false, problem = e.problem) }
            }
        }
    }
}

// ---- One of them -----------------------------------------------------------------------------

data class TrialData(
    val today: LocalDate,
    /** This trial and all others of the same thing; null until they were loaded. */
    val report: TrialReportDto? = null,
    val catalog: CatalogDto? = null,
    val loading: Boolean = true,
    val problem: Problem? = null,
    val online: Boolean = true,
    /** Something the person said with one tap is being saved. */
    val saving: Boolean = false,
    /** Why it was not saved. */
    val refused: Problem? = null,
    /** Deleted, and nothing else of the kind is left. */
    val gone: Boolean = false,
)

/**
 * All trials of one thing: their days, what they say together, and what the person makes of it. The verdict, and what goes
 * into the catalogue, is theirs alone (ADR 0008). What they say here sets a value each time, so a tap nobody got an answer
 * to may simply be repeated.
 */
class TrialViewModel(private val graph: AppGraph, private val handle: SavedStateHandle, trialId: String) : ViewModel() {
    private val _state = MutableStateFlow(TrialData(graph.today()))
    val state: StateFlow<TrialData> = _state.asStateFlow()

    /** Another trial of the same thing, once this one is deleted. */
    private var trialId: String = handle[ID] ?: trialId
        set(value) {
            field = value
            handle[ID] = value
        }

    private var loadJob: Job? = null

    /** The page is gone, and with it the place that says what was not saved. */
    private var left = false

    /** The person has heard why there is nothing left to show. */
    private var said = false

    init {
        viewModelScope.launch { graph.online.collect { online -> _state.update { it.copy(online = online) } } }
        viewModelScope.launch { graph.fromConnection(null) { it.catalog }.collect { catalog -> _state.update { it.copy(catalog = catalog) } } }
        viewModelScope.launch { graph.updates.collect { if (it.concernsTrials()) load(quiet = true) } }
        viewModelScope.launch {
            graph.notices.collect { notice ->
                if (notice is Notice.Deleted || notice is Notice.GoneMeanwhile) said = true
                load(quiet = true)
            }
        }
        load()
    }

    /** Also without a connection it is another day by now: "not today" means that one. */
    fun shown() {
        _state.update { it.copy(today = graph.today()) }
        if (_state.value.report != null) load(quiet = true) else if (_state.value.problem != null) load()
    }

    /** The page closes before the eyes of the person: unless they have deleted it themselves just now, they hear why. */
    fun closing() {
        if (said) return
        said = true
        graph.notify(Notice.GoneMeanwhile)
    }

    fun refresh() {
        graph.session.connection?.let {
            it.refreshCatalog()
            it.retry()
        }
        load()
    }

    private fun load(quiet: Boolean = false) {
        val connection = graph.session.connection ?: return
        if (_state.value.gone) return
        loadJob?.cancel()
        if (!quiet) _state.update { it.copy(loading = true, problem = null) }
        loadJob = viewModelScope.launch { look(connection) }
    }

    private suspend fun look(connection: Connection) {
        try {
            val report = connection.askForTrials { it.get(Endpoints.trialReport, path = mapOf("id" to trialId)) }
            connection.needCatalog()
            said = false
            _state.update { it.copy(report = report, today = graph.today(), loading = false, problem = null) }
        } catch (e: McasException) {
            if ((e.problem as? Problem.Server)?.status != 404) return _state.update { it.copy(loading = false, problem = e.problem) }
            // Deleted: the page goes on with the others of the same thing.
            val other = _state.value.report?.group?.trials?.firstOrNull { it.id != trialId }
            _state.update { state -> state.copy(report = other?.let { state.report?.without(trialId) }, loading = false, gone = other == null) }
            if (other != null) {
                trialId = other.id
                look(connection)
            }
        }
    }

    private fun TrialReportDto.without(id: String) = copy(group = group.copy(trials = group.trials.filter { it.id != id }), parts = parts.filter { it.trialId != id })

    /** The person did without on [date], or not after all. */
    fun setDay(trial: TrialDto, date: LocalDate, done: Boolean) = tell { api -> show(api.setTrialDay(trial, date, done, graph.clock())) }

    /** Null takes the verdict back. */
    fun setVerdict(trial: TrialDto, verdict: String?) = tell { api ->
        show(api.call(Endpoints.setTrialVerdict, TrialVerdictInput(verdict, trial.rev), path = mapOf("id" to trial.id), editedAt = graph.clock()).value)
    }

    /** Takes the verdict over as the food's tolerance, only on this request. */
    fun apply(trial: TrialDto) {
        val food = _state.value.catalog?.foods?.firstOrNull { it.id == trial.foodItemId } ?: return
        val connection = graph.session.connection ?: return
        tell { api ->
            val changed = api.call(Endpoints.applyTrialVerdict, ApplyVerdictInput(food.rev), path = mapOf("id" to trial.id), editedAt = graph.clock()).value
            connection.updateCatalog { catalog -> catalog.copy(foods = catalog.foods.map { if (it.id == changed.id) changed else it }) }
        }
    }

    /**
     * Calls off a trial that has not begun, as far as this page knows. If it has by now, or was changed elsewhere, the person
     * sees that first: deleting is final, and the server does not ask.
     */
    fun drop(trial: TrialDto) = tell(Notice.Deleted()) { api ->
        val now = api.get(Endpoints.trialReport, path = mapOf("id" to trial.id)).group.trials.first { it.id == trial.id }
        if (now.rev != trial.rev || !now.held && now.start <= graph.today()) throw McasException(CHANGED)
        api.call(Endpoints.trials.delete, Unit, path = mapOf("id" to trial.id), query = mapOf("baseRev" to "${trial.rev}"), editedAt = graph.clock())
    }

    private fun tell(saved: Notice = Notice.Saved(), write: suspend (McasApi) -> Unit) {
        val api = graph.session.connection?.api ?: return
        if (_state.value.saving) return
        _state.update { it.copy(saving = true, refused = null) }
        // Goes on when the person leaves the page.
        graph.appScope.launch {
            try {
                asSeen { write(api) }
                _state.update { it.copy(saving = false) }
                // This page, too, looks again: the numbers follow from what was said.
                graph.notify(saved)
            } catch (e: McasException) {
                _state.update { it.copy(saving = false, refused = e.problem) }
                if (left) graph.notify(Notice.Failed(e.problem)) else load(quiet = true)
            }
        }
    }

    /** What was saved shows at once. */
    private fun show(trial: TrialDto) = _state.update { state ->
        val report = state.report ?: return@update state
        val group = report.group.copy(trials = report.group.trials.map { if (it.id == trial.id) trial else it })
        state.copy(report = report.copy(group = group.copy(verdict = group.over(state.today).firstOrNull()?.verdict)))
    }

    override fun onCleared() {
        left = true
    }

    private companion object {
        const val ID = "trialId"
    }
}

/** Says that the person did without on [date], or not after all. */
suspend fun McasApi.setTrialDay(trial: TrialDto, date: LocalDate, done: Boolean, now: Long): TrialDto = asSeen {
    call(Endpoints.setTrialDay, TrialDayInput(done, trial.rev), path = mapOf("id" to trial.id, "date" to date.toString()), editedAt = now).value
}

private val CHANGED = Problem.Server(409, ErrorCodes.STALE)

/** One tap has nothing in it that the person could have got wrong: what the server finds wrong with it, the trial has changed since they saw it. */
private suspend fun <T> asSeen(tell: suspend () -> T): T = try {
    tell()
} catch (e: McasException) {
    throw if ((e.problem as? Problem.Server)?.code == ErrorCodes.VALIDATION) McasException(CHANGED) else e
}
