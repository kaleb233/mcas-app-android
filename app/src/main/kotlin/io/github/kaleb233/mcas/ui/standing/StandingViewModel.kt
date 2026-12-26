package io.github.kaleb233.mcas.ui.standing

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.Endpoints
import com.mcas.core.api.ScheduleDto
import com.mcas.core.api.ScheduleResumeInput
import com.mcas.core.api.ScheduleStopInput
import com.mcas.core.api.ScheduleSuggestionDto
import com.mcas.core.api.TrialDto
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.Notice
import io.github.kaleb233.mcas.client.Compatibility
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.data.Connection
import io.github.kaleb233.mcas.data.RemoteConnection
import io.github.kaleb233.mcas.data.RowBook
import io.github.kaleb233.mcas.data.RowResult
import io.github.kaleb233.mcas.data.RowState
import io.github.kaleb233.mcas.data.Update
import io.github.kaleb233.mcas.data.sendRow
import io.github.kaleb233.mcas.ui.trials.trialsIfAny
import io.github.kaleb233.mcas.ui.trials.triedMedications
import java.time.LocalDate
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What became of the switch of a medication: being saved, sent without an answer, or refused. */
data class SwitchState(val saving: Boolean = false, val unknown: Boolean = false, val problem: Problem? = null)

data class StandingData(
    val today: LocalDate,
    /** Null until they were loaded. */
    val phases: List<ScheduleDto>? = null,
    val catalog: CatalogDto? = null,
    /** Medications that are part of a trial now: they are not taken as their plan says, or have none. */
    val tried: List<TrialDto> = emptyList(),
    /** Whether anything is tried could not be loaded. */
    val triedUnknown: Boolean = false,
    /** What the paired server found in earlier intakes; only client mode has them. */
    val suggestions: List<ScheduleSuggestionDto> = emptyList(),
    val loading: Boolean = true,
    /** Also when the paired server is too old for this page. */
    val problem: Problem? = null,
    val online: Boolean = true,
    /** By medication. */
    val switches: Map<String, SwitchState> = emptyMap(),
) {
    val medications: List<RegularMedication> get() = phases?.let { regularMedications(it, today, ::name) }.orEmpty()

    fun name(medicationId: String): String = catalog?.medications?.firstOrNull { it.id == medicationId }?.name ?: "?"

    fun unit(medicationId: String): String? = catalog?.medications?.firstOrNull { it.id == medicationId }?.unit
}

/**
 * The regular medication: what is taken, off or planned, and the switch of each (ADR 0023). `core` works out what
 * switching does to the phases; here only the person's wish goes out, with the version of the plan they saw.
 */
class StandingViewModel(private val graph: AppGraph, handle: SavedStateHandle) : ViewModel() {
    private val _state = MutableStateFlow(StandingData(graph.today()))
    val state: StateFlow<StandingData> = _state.asStateFlow()

    private val book = RowBook(handle)
    private var loadJob: Job? = null

    init {
        for (row in book.rows.values) if (row.state == RowState.Unknown) switched(row.key.substringAfter(':')) { SwitchState(unknown = true) }
        viewModelScope.launch { graph.online.collect { online -> _state.update { it.copy(online = online) } } }
        viewModelScope.launch { graph.fromConnection(null) { it.catalog }.collect { catalog -> _state.update { it.copy(catalog = catalog) } } }
        viewModelScope.launch {
            graph.updates.collect { update -> if (update is Update.All || update is Update.Tables && update.tables.any { it in TABLES }) load(quiet = true) }
        }
        // The sheets over this page save by themselves.
        viewModelScope.launch { graph.notices.collect { load(quiet = true) } }
        load()
    }

    fun shown() {
        _state.update { it.copy(today = graph.today()) }
        if (_state.value.phases != null) load(quiet = true) else if (_state.value.problem != null) load()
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
                val phases = coroutineScope {
                    // An older server has phases, but no times and no switches.
                    val info = if (connection is RemoteConnection) async { connection.api.get(Endpoints.info) } else null
                    val phases = async { connection.api.get(Endpoints.scheduleList) }
                    connection.needCatalog()
                    info?.await()?.let { Compatibility.problem(it, Compatibility.STANDING_REVISION) }?.let { throw McasException(it) }
                    phases.await()
                }
                _state.update { it.copy(phases = phases, today = graph.today(), loading = false, problem = null) }
                loadTried(connection, phases.filter { it.isRunning(graph.today()) })
                if (connection is RemoteConnection) loadSuggestions(connection.api)
            } catch (e: McasException) {
                _state.update { it.copy(loading = false, problem = e.problem) }
            }
        }
    }

    private suspend fun loadTried(connection: Connection, running: List<ScheduleDto>) {
        val tried = try {
            connection.trialsIfAny().triedMedications(running)
        } catch (e: McasException) {
            return _state.update { it.copy(triedUnknown = true) }
        }
        _state.update { it.copy(tried = tried, triedUnknown = false) }
    }

    /** Extra: without them the page is complete, too. */
    private suspend fun loadSuggestions(api: McasApi) {
        val suggestions = try {
            api.get(Endpoints.scheduleSuggestions)
        } catch (e: McasException) {
            return
        }
        _state.update { it.copy(suggestions = suggestions) }
    }

    /** Switches [medicationId] on or off from this moment on; off means until further notice. */
    fun switch(medicationId: String, on: Boolean) {
        val current = _state.value
        val state = current.switches[medicationId]
        if (state?.saving == true || state?.unknown == true) return
        val rev = current.medications.firstOrNull { it.medicationId == medicationId }?.rev ?: return
        send(medicationId, on, rev)
    }

    /** The answer to a switch got lost: exactly the same goes out once more. */
    fun sendAgain(medicationId: String) {
        val unknown = book.rows.values.firstOrNull { it.state == RowState.Unknown && it.key.substringAfter(':') == medicationId } ?: return
        send(medicationId, on = unknown.key.startsWith(ON), rev = 0)
    }

    private fun send(medicationId: String, on: Boolean, rev: Long) {
        val api = graph.session.connection?.api ?: return
        val now = graph.clock()
        val row = book.row("${if (on) ON else OFF}$medicationId", now, now, again = true)
        val path = mapOf("id" to medicationId)
        switched(medicationId) { SwitchState(saving = true) }
        // Goes on when the person leaves the page.
        graph.appScope.launch {
            val result = if (on) {
                sendRow(api, row, Endpoints.resumeMedication, ScheduleResumeInput.serializer(), { ScheduleResumeInput(rev, now, row.id) }, book::persist, path)
            } else {
                sendRow(api, row, Endpoints.stopMedication, ScheduleStopInput.serializer(), { ScheduleStopInput(rev, at = now, newId = row.id) }, book::persist, path)
            }
            when (result) {
                is RowResult.Saved -> {
                    val phases = result.answer.value
                    _state.update { it.copy(phases = it.phases.orEmpty().filter { phase -> phase.medicationDefId != medicationId } + phases) }
                    switched(medicationId) { null }
                    graph.notify(Notice.Saved())
                }
                RowResult.Gone -> {
                    book.forget(row.key)
                    switched(medicationId) { null }
                    load(quiet = true)
                }
                is RowResult.Unknown -> {
                    switched(medicationId) { SwitchState(unknown = true, problem = result.problem) }
                    if (left) graph.notify(Notice.Failed(result.problem))
                }
                is RowResult.Failed -> {
                    book.forget(row.key)
                    switched(medicationId) { SwitchState(problem = result.problem) }
                    if (left) graph.notify(Notice.Failed(result.problem))
                    // Somebody changed the plan meanwhile: the page shows it as it is now.
                    load(quiet = true)
                }
            }
        }
    }

    /** The page is gone, and with it the place that says what became of a switch. */
    private var left = false

    override fun onCleared() {
        left = true
        _state.value.switches.values.firstOrNull { it.unknown }?.let { graph.notify(Notice.Failed(it.problem ?: Problem.ConnectionLost)) }
    }

    private fun switched(medicationId: String, change: (SwitchState?) -> SwitchState?) = _state.update { state ->
        val switch = change(state.switches[medicationId])
        state.copy(switches = if (switch == null) state.switches - medicationId else state.switches + (medicationId to switch))
    }

    companion object {
        private const val ON = "on:"
        private const val OFF = "off:"

        /** Tables whose changes show on the page. */
        val TABLES = setOf("medication_schedules", "medication_defs", "trials")
    }
}
