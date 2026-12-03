package io.github.kaleb233.mcas.ui.card

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.Endpoints
import com.mcas.core.api.ProfileDto
import com.mcas.core.api.ProfileIntoleranceDto
import com.mcas.core.api.ScheduleDto
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.Notice
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.data.Update
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate

data class CardData(
    val today: LocalDate,
    val profile: ProfileDto? = null,
    /** Therapy phases running today (web: "Dauermedikation" on the sheet). */
    val phases: List<ScheduleDto> = emptyList(),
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
        viewModelScope.launch { graph.connectivity.online.collect { online -> _state.update { it.copy(online = online) } } }
        viewModelScope.launch { graph.fromConnection(null) { it.catalog }.collect { catalog -> _state.update { it.copy(catalog = catalog) } } }
        viewModelScope.launch {
            graph.updates.collect { update ->
                if (update is Update.All || update is Update.Tables && update.tables.any { it in TABLES }) load(quiet = true)
            }
        }
        // Changes of this phone come back as no live update: the editor's notice reloads the card.
        viewModelScope.launch { graph.notices.collect { if (it is Notice.ProfileSaved) load(quiet = true) } }
        load()
    }

    fun refresh() {
        graph.session.connection?.let {
            it.refreshCatalog()
            it.live.retryNow()
        }
        load()
    }

    private fun load(quiet: Boolean = false) {
        val api = graph.session.connection?.api ?: return
        val today = graph.today()
        loadJob?.cancel()
        if (!quiet) _state.update { it.copy(loading = true) }
        loadJob = viewModelScope.launch {
            try {
                // Both at once; coroutineScope hands the first failure to the catch below.
                val (profile, phases) = coroutineScope {
                    val profile = async { api.get(Endpoints.profile) }
                    val phases = async { api.get(Endpoints.scheduleList) }
                    profile.await() to phases.await()
                }
                _state.update { it.copy(profile = profile, phases = runningPhases(phases, today), today = today, loading = false, problem = null) }
            } catch (e: McasException) {
                _state.update { it.copy(loading = false, problem = e.problem) }
            }
        }
    }

    companion object {
        /** Tables whose changes show on the card. */
        val TABLES = setOf("profile", "medication_schedules", "medication_defs")

        /** Phases that run on [date] (as the web app's sheet takes them). */
        fun runningPhases(phases: List<ScheduleDto>, date: LocalDate): List<ScheduleDto> {
            val day = date.toString()
            return phases.filter { it.startDate <= day && (it.endDate == null || it.endDate!! >= day) }
        }

        private val KIND_ORDER = mapOf("DRUG" to 0, "EXCIPIENT" to 0, "OTHER" to 1, "FOOD" to 2)

        /** Card order of the web app: drugs and excipients first, severe ones first, foods last. */
        fun sortIntolerances(items: List<ProfileIntoleranceDto>): List<ProfileIntoleranceDto> =
            items.sortedWith(compareBy<ProfileIntoleranceDto> { KIND_ORDER[it.kind] ?: 1 }.thenByDescending { it.severe })
    }
}
