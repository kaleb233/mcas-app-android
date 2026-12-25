package io.github.kaleb233.mcas.ui.today

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.DailyLogDto
import com.mcas.core.api.DayDetailDto
import com.mcas.core.api.DaySummaryDto
import com.mcas.core.api.Endpoints
import com.mcas.core.api.Protocol.DailyLogFields
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.data.LocalConnection
import io.github.kaleb233.mcas.data.SessionState
import io.github.kaleb233.mcas.data.backup.BackupState
import io.github.kaleb233.mcas.data.reminder.Filled
import io.github.kaleb233.mcas.data.reminder.ReminderTimes
import io.github.kaleb233.mcas.client.LiveState
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.data.ServerStatus
import io.github.kaleb233.mcas.data.Update
import io.github.kaleb233.mcas.ui.sync.SyncInfo
import io.github.kaleb233.mcas.ui.sync.SyncNotice
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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
import java.util.TreeMap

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
    /** The days the card on top asks about, the latest first; its scale for today replaces the one in the check-in. */
    val energyDays: List<EnergyDay> = emptyList(),
)

/** A day whose energy was missing when the person came to the screen; it may have got its value since. */
data class EnergyDay(
    val date: LocalDate,
    val level: Int? = null,
    val saving: Boolean = false,
    /** What the person should know: the value waits for the server, there was one already, or it was not saved. */
    val filled: Filled? = null,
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

    /** What the card on top asks since the person came here. A day that gets its value stays, so a slip can be put right. */
    private val energyDays = TreeMap<LocalDate, EnergyDay>(reverseOrder())

    /** In [energyDays] before it was loaded. */
    private var expected: LocalDate? = null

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
        viewModelScope.launch { expectEnergy() }
        viewModelScope.launch { graph.energy.waiting.collect(::showWaiting) }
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
        val newDay = today != _state.value.today
        handle[DATE] = date.toString()
        _state.update { it.copy(date = date, today = today, day = null, pendingCheckIn = emptyMap(), checkInProblem = null) }
        settleEnergy()
        if (newDay) viewModelScope.launch { expectEnergy() }
        load()
    }

    /** The person comes to this screen: the app was opened, or they were in another tab. */
    fun shown() {
        val state = _state.value
        // The app stayed open overnight: what was today is over.
        if (state.date == state.today && state.today != today()) return setDate(today())
        settleEnergy()
        when {
            state.day != null -> load(quiet = true)
            // Without a connection last time; maybe there is one now.
            state.problem != null -> load()
        }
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
                coroutineScope {
                    // Both at once: the card on top takes its place together with the day.
                    val recent = if (date == today()) async { recentDays(api, date) } else null
                    val day = api.get(Endpoints.day, path = mapOf("date" to date.toString()))
                    learnEnergy(day, recent)
                    _state.update { if (it.date == date) it.copy(day = day, loading = false, problem = null, today = today()) else it }
                    showEnergy()
                }
            } catch (e: McasException) {
                _state.update { it.copy(loading = false, problem = e.problem) }
            }
        }
    }

    // ---- The energy of every day -----------------------------------------------------------

    /** The days before [today] that say which of them were left without a value; none if they cannot be loaded. */
    private suspend fun recentDays(api: McasApi, today: LocalDate): List<DaySummaryDto> = try {
        api.get(Endpoints.days, query = mapOf("from" to today.minusDays(IN_USE_DAYS).toString(), "to" to today.minusDays(1).toString()))
    } catch (e: McasException) {
        emptyList()
    }

    private suspend fun learnEnergy(day: DayDetailDto, recent: Deferred<List<DaySummaryDto>>?) {
        val date = LocalDate.parse(day.date)
        val level = day.dailyLog?.energyLevel
        graph.energy.known(date, level)
        if (level != null) graph.reminder.settled(date)
        if (recent == null) return
        if (asksToday() || date in energyDays) learnEnergy(date, level)
        val levels = recent.await().associate { LocalDate.parse(it.date) to it.dailyLog?.energyLevel }
        // Not about days before the journal was in use, nor after a long break.
        val first = levels.keys.minOrNull() ?: return
        for (back in 1..OPEN_DAYS) date.minusDays(back).takeIf { it >= first }?.let { learnEnergy(it, levels[it]) }
    }

    /** [level] is stored for [date]: a day without a value is asked about, one that is asked about shows it. */
    private fun learnEnergy(date: LocalDate, level: Int?) {
        val asked = energyDays[date]
        when {
            asked == null -> if (level == null) energyDays[date] = EnergyDay(date)
            // What the person chose counts until it is saved.
            asked.saving || asked.filled == Filled.Waiting -> Unit
            level != null && expected == date -> energyDays.remove(date)
            asked.level != level -> energyDays[date] = EnergyDay(date, level)
        }
        if (expected == date) expected = null
    }

    /**
     * Today's scale takes its place on top before the day is loaded, unless the phone knows that there is a value: with a
     * slow server the page would otherwise move under the person's finger.
     */
    private suspend fun expectEnergy() {
        val today = today()
        if (!asksToday() || graph.energy.filled() == today || _state.value.day != null || today in energyDays) return
        expected = today
        energyDays[today] = EnergyDay(today)
        showEnergy()
    }

    /** At night the day that just began has nothing to tell yet; the one before is what the person means. */
    private fun asksToday(): Boolean = Instant.ofEpochMilli(graph.clock()).atZone(graph.zone()).toLocalTime() >= ReminderTimes.NIGHT_ENDS

    private fun showWaiting(waiting: Map<LocalDate, Int?>) {
        for ((date, day) in energyDays.toMap()) if (day.filled == Filled.Waiting && date !in waiting) energyDays[date] = day.copy(filled = null)
        for ((date, level) in waiting) {
            // Every value waits for a moment; the one being saved here shows what becomes of it by itself.
            if (energyDays[date]?.saving == true) continue
            energyDays[date] = EnergyDay(date, level, filled = Filled.Waiting)
            if (expected == date) expected = null
        }
        showEnergy()
    }

    /** The person comes back to the card: what they filled in is settled, and what went wrong then is history. */
    private fun settleEnergy() {
        energyDays.values.removeAll { it.level != null && !it.saving && it.filled != Filled.Waiting }
        for ((date, day) in energyDays.toMap()) if (day.filled is Filled.Failed) energyDays[date] = EnergyDay(date)
        showEnergy()
    }

    private fun showEnergy() = _state.update { state ->
        val first = state.today.minusDays(OPEN_DAYS)
        state.copy(energyDays = if (state.date == state.today) energyDays.values.filter { it.date >= first } else emptyList())
    }

    /** The person chose [level] for [date] in the card on top; null takes the value back. */
    fun fillEnergy(date: LocalDate, level: Int?) {
        val before = energyDays[date] ?: return
        val chosen = EnergyDay(date, level, saving = true)
        energyDays[date] = chosen
        if (expected == date) expected = null
        showEnergy()
        graph.reminder.settled(date)
        // Goes on when the person leaves the screen.
        val saved = graph.appScope.async { graph.energy.fill(date, level, before.level) }
        viewModelScope.launch {
            val filled = saved.await()
            // Another value was tapped meanwhile: that one counts.
            if (energyDays[date] !== chosen) return@launch
            energyDays[date] = when (filled) {
                Filled.Saved -> EnergyDay(date, level)
                is Filled.Taken -> EnergyDay(date, filled.level, filled = filled)
                Filled.Waiting -> EnergyDay(date, level, filled = filled)
                is Filled.Failed -> EnergyDay(date, before.level, filled = filled)
            }
            showEnergy()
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
            if (field == DailyLogFields.ENERGY_LEVEL) result.onSuccess { log -> graph.energy.known(date, log.energyLevel) }
        }
        if (field == DailyLogFields.ENERGY_LEVEL) graph.reminder.settled(date)
    }

    companion object {
        private const val DATE = "date"

        /** Further back nobody remembers well enough how a day was. */
        const val OPEN_DAYS = 3L

        /** Without any entry for that long, the journal was not in use. */
        private const val IN_USE_DAYS = 10L

        /** Tables whose changes show on the day. */
        val DAY_TABLES = setOf(
            "daily_logs", "drink_entries", "meal_entries", "meal_food_cross_ref", "medication_entries", "day_tags", "night_entries",
            "symptom_entries", "episodes", "vital_entries", "lab_results", "attachments", "stand_tests",
            "medication_schedules", "intake_exceptions",
        )
    }
}
