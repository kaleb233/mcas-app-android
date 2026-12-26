package io.github.kaleb233.mcas.ui.card

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.Endpoints
import com.mcas.core.api.ProfileDto
import com.mcas.core.api.ProfileIntoleranceDto
import com.mcas.core.api.ScheduleDto
import com.mcas.core.api.TrialDto
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.data.Update
import io.github.kaleb233.mcas.ui.standing.isRunning
import io.github.kaleb233.mcas.ui.trials.isOver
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

data class CardData(
    val today: LocalDate,
    val profile: ProfileDto? = null,
    /** Therapy phases running today (web: "Dauermedikation" on the sheet). */
    val phases: List<ScheduleDto> = emptyList(),
    /** Medications that are part of a trial today: what is really taken is what matters here. */
    val tried: List<TrialDto> = emptyList(),
    val catalog: CatalogDto? = null,
    val loading: Boolean = true,
    val problem: Problem? = null,
    val online: Boolean = true,
) {
    /** Nothing was ever saved: the card shows only the band and the way to the profile. */
    val empty: Boolean get() = profile != null && profile.rev == 0L
}

/**
 * The emergency card, online only (decision 30.11.2026): profile, running therapy phases and the catalogue's
 * excipients, loaded whenever the card is shown. Nothing is stored on the phone.
 */
class EmergencyCardViewModel(private val graph: AppGraph) : ViewModel() {
    private val _state = MutableStateFlow(CardData(graph.today()))
    val state: StateFlow<CardData> = _state.asStateFlow()

    private var loadJob: Job? = null

    init {
        viewModelScope.launch { graph.online.collect { online -> _state.update { it.copy(online = online) } } }
        viewModelScope.launch { graph.fromConnection(null) { it.catalog }.collect { catalog -> _state.update { it.copy(catalog = catalog) } } }
        viewModelScope.launch {
            graph.updates.collect { update ->
                if (update is Update.All || update is Update.Tables && update.tables.any { it in TABLES }) load(quiet = true)
            }
        }
        // Changes of this phone come back as no live update: whatever was saved, the card looks again.
        viewModelScope.launch { graph.notices.collect { load(quiet = true) } }
        load()
    }

    /** The person comes back to the card, perhaps days later: a trial may have ended by itself since, and the server may be there again. */
    fun shown() {
        val today = graph.today()
        // Also while nothing can be loaded: what is said about today is about this day.
        _state.update { state -> state.copy(today = today, phases = runningPhases(state.phases, today), tried = state.tried.filterNot { it.isOver(today) }) }
        if (_state.value.profile != null) load(quiet = true) else if (_state.value.problem != null) load()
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
        val api = connection.api
        val today = graph.today()
        loadJob?.cancel()
        if (!quiet) _state.update { it.copy(loading = true, problem = null) }
        loadJob = viewModelScope.launch {
            try {
                // All at once; coroutineScope hands the first failure to the catch below.
                val (profile, phases, trials) = coroutineScope {
                    val profile = async { api.get(Endpoints.profile) }
                    val phases = async { api.get(Endpoints.scheduleList) }
                    // Anything that fails leaves the card incomplete: then there is none, instead of a wrong one.
                    val trials = async { connection.trialsIfAny() }
                    // The names of the medications.
                    connection.needCatalog()
                    Triple(profile.await(), runningPhases(phases.await(), today), trials.await())
                }
                _state.update { it.copy(profile = profile, phases = phases, tried = trials.triedMedications(phases), today = today, loading = false, problem = null) }
            } catch (e: McasException) {
                _state.update { it.copy(loading = false, problem = e.problem) }
            }
        }
    }

    companion object {
        /** Tables whose changes show on the card. */
        val TABLES = setOf("profile", "medication_schedules", "medication_defs", "trials")

        /** Phases that run on [date] and are not switched off (as the web app's sheet takes them). */
        fun runningPhases(phases: List<ScheduleDto>, date: LocalDate): List<ScheduleDto> = phases.filter { it.isRunning(date) }

        private val KIND_ORDER = mapOf("DRUG" to 0, "EXCIPIENT" to 0, "OTHER" to 1, "FOOD" to 2)

        /** Card order of the web app: drugs and excipients first, severe ones first, foods last. */
        fun sortIntolerances(items: List<ProfileIntoleranceDto>): List<ProfileIntoleranceDto> =
            items.sortedWith(compareBy<ProfileIntoleranceDto> { KIND_ORDER[it.kind] ?: 1 }.thenByDescending { it.severe })
    }
}
