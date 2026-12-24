package io.github.kaleb233.mcas.ui.today

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.DailyLogDto
import com.mcas.core.api.DayDetailDto
import com.mcas.core.api.Endpoints
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.data.LocalConnection
import io.github.kaleb233.mcas.data.SessionState
import io.github.kaleb233.mcas.data.backup.BackupState
import io.github.kaleb233.mcas.client.LiveState
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.data.ServerStatus
import io.github.kaleb233.mcas.data.Update
import io.github.kaleb233.mcas.ui.sync.SyncInfo
import io.github.kaleb233.mcas.ui.sync.SyncNotice
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.time.Instant
import java.time.LocalDate

/** What the Today screen shows, as data; texts and formats come in the screen (language changes apply at once). */
data class TodayData(
    val date: LocalDate,
    val today: LocalDate,
    val day: DayDetailDto? = null,
    val catalog: CatalogDto? = null,
    val loading: Boolean = true,
    val problem: Problem? = null,
    val online: Boolean = true,
    val live: LiveState = LiveState.Off,
    val status: ServerStatus? = null,
    /** Check-in fields being saved, with the value shown meanwhile. */
    val pendingCheckIn: Map<String, JsonElement> = emptyMap(),
    val checkInProblem: Problem? = null,
    /** Standalone mode without a recent backup (BackupState.overdue); null when there is nothing to warn about. */
    val backupDue: BackupDue? = null,
    /** With sync: what the person has to do, if anything. */
    val syncNotice: SyncNotice? = null,
)

/** When the last backup was made (epoch ms); null: there is none yet. */
data class BackupDue(val lastSuccess: Long?)

/** The journal of one day: loads it, follows changes from elsewhere and saves the check-in field by field. */
class TodayViewModel(private val graph: AppGraph, private val handle: SavedStateHandle) : ViewModel() {
    private fun today(): LocalDate = Instant.ofEpochMilli(graph.clock()).atZone(graph.zone()).toLocalDate()

    private val _state = MutableStateFlow(TodayData(handle.get<String>(DATE)?.let(LocalDate::parse) ?: today(), today()))
    val state: StateFlow<TodayData> = _state.asStateFlow()

    private var loadJob: Job? = null
    private var reloadJob: Job? = null

    /** Standalone mode's backups (null in the other modes). Declared before init, which may set it at once. */
    private var standaloneBackup: BackupState? = null

    /** The sync, if there is one. */
    private var syncInfo: SyncInfo? = null

    init {
        viewModelScope.launch { graph.online.collect { online -> _state.update { it.copy(online = online) } } }
        viewModelScope.launch { graph.fromConnection(null) { it.catalog }.collect { catalog -> _state.update { it.copy(catalog = catalog) } } }
        viewModelScope.launch { graph.fromServer(LiveState.Off) { it.liveState }.collect { live -> _state.update { it.copy(live = live) } } }
        viewModelScope.launch { graph.fromServer(null) { it.status }.collect { status -> _state.update { it.copy(status = status) } } }
        viewModelScope.launch {
            graph.updates.collect { update ->
                if (update is Update.All || update is Update.Tables && update.tables.any { it in DAY_TABLES }) reloadSoon()
            }
        }
        viewModelScope.launch { graph.notices.collect { reloadSoon() } }
        viewModelScope.launch {
            combine(graph.session.state, graph.backups.state) { session, backup ->
                // With sync the server has the data as well.
                backup.takeIf { ((session as? SessionState.Ready)?.connection as? LocalConnection)?.let { it.sync == null } == true }
            }.collect { backup ->
                standaloneBackup = backup
                checkNotices()
            }
        }
        viewModelScope.launch {
            graph.syncInfo.collect { info ->
                syncInfo = info
                checkNotices()
            }
        }
        load()
    }

    /** Also on every load: both depend on the time that has passed, not only on something happening. */
    private fun checkNotices() {
        val now = graph.clock()
        val due = standaloneBackup?.takeIf { it.overdue(now) }?.let { BackupDue(it.lastSuccess) }
        _state.update { it.copy(backupDue = due, syncNotice = syncInfo?.let { info -> SyncNotice.of(info, now) }) }
    }

    fun previousDay() = setDate(_state.value.date.minusDays(1))

    fun nextDay() = setDate(_state.value.date.plusDays(1))

    fun setDate(date: LocalDate) {
        val today = today()
        if (date > today) return
        handle[DATE] = date.toString()
        _state.update { it.copy(date = date, today = today, day = null, pendingCheckIn = emptyMap(), checkInProblem = null) }
        load()
    }

    /** Reloads the day (and the catalogue, should a name be missing). */
    fun refresh() {
        graph.session.connection?.let {
            it.refreshCatalog()
            it.retry()
        }
        load()
    }

    private fun reloadSoon() {
        reloadJob?.cancel()
        // Bundles bursts of changes (several rows of one save) into one request.
        reloadJob = viewModelScope.launch {
            delay(300)
            load(quiet = true)
        }
    }

    private fun load(quiet: Boolean = false) {
        checkNotices()
        val api = graph.session.connection?.api ?: return
        val date = _state.value.date
        loadJob?.cancel()
        if (!quiet) _state.update { it.copy(loading = true) }
        loadJob = viewModelScope.launch {
            try {
                val day = api.get(Endpoints.day, path = mapOf("date" to date.toString()))
                _state.update { if (it.date == date) it.copy(day = day, loading = false, problem = null, today = today()) else it }
            } catch (e: McasException) {
                _state.update { it.copy(loading = false, problem = e.problem) }
            }
        }
    }

    /**
     * Saves one check-in field (JSON null clears it), based on the check-in the person saw ([seen], its rev). The
     * field shows the new value at once; a failure brings the stored one back and says why.
     */
    fun setCheckIn(field: String, value: JsonElement, seen: Long? = null) {
        val api = graph.session.connection?.api ?: return
        val date = _state.value.date
        _state.update { it.copy(pendingCheckIn = it.pendingCheckIn + (field to value), checkInProblem = null) }
        val editedAt = graph.clock()
        viewModelScope.launch {
            val result = runCatching {
                api.call(
                    Endpoints.patchDailyLog, JsonObject(mapOf(field to value)), path = mapOf("date" to date.toString()),
                    query = mapOf("baseRev" to seen?.toString()), editedAt = editedAt,
                ).value
            }
            _state.update { current ->
                if (current.date != date) return@update current
                val pending = if (current.pendingCheckIn[field] == value) current.pendingCheckIn - field else current.pendingCheckIn
                result.fold(
                    onSuccess = { log: DailyLogDto -> current.copy(day = current.day?.copy(dailyLog = log), pendingCheckIn = pending) },
                    onFailure = { error -> current.copy(pendingCheckIn = pending, checkInProblem = (error as? McasException)?.problem ?: Problem.of(error)) },
                )
            }
        }
    }

    companion object {
        private const val DATE = "date"

        /** Tables whose changes show on the day. */
        val DAY_TABLES = setOf(
            "daily_logs", "drink_entries", "meal_entries", "meal_food_cross_ref", "medication_entries", "day_tags", "night_entries",
            "symptom_entries", "episodes", "vital_entries", "lab_results", "attachments", "stand_tests",
        )
    }
}
