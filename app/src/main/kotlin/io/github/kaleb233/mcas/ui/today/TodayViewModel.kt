package io.github.kaleb233.mcas.ui.today

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mcas.core.Ids
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.DailyLogDto
import com.mcas.core.api.DayDetailDto
import com.mcas.core.api.DaySummaryDto
import com.mcas.core.api.DayUsualMealDto
import com.mcas.core.api.Endpoints
import com.mcas.core.api.Protocol.DailyLogFields
import com.mcas.core.api.TrialDayDto
import com.mcas.core.api.TrialDto
import com.mcas.core.api.TrialGroupDto
import com.mcas.core.api.UsualMealEntryInput
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.Notice
import io.github.kaleb233.mcas.data.LocalConnection
import io.github.kaleb233.mcas.data.RemoteConnection
import io.github.kaleb233.mcas.data.SessionState
import io.github.kaleb233.mcas.data.backup.BackupState
import io.github.kaleb233.mcas.data.reaction.Kept
import io.github.kaleb233.mcas.data.reaction.QuickReaction
import io.github.kaleb233.mcas.data.reminder.DailyEvening
import io.github.kaleb233.mcas.data.reminder.EveningAnswer
import io.github.kaleb233.mcas.data.reminder.Filled
import io.github.kaleb233.mcas.data.reminder.KnownMeal
import io.github.kaleb233.mcas.data.reminder.LOOK_MS
import io.github.kaleb233.mcas.data.reminder.Look
import io.github.kaleb233.mcas.data.reminder.Ratings
import io.github.kaleb233.mcas.data.reminder.ReminderTimes
import io.github.kaleb233.mcas.data.reminder.mayPass
import io.github.kaleb233.mcas.client.Compatibility
import io.github.kaleb233.mcas.client.LiveState
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.data.ServerStatus
import io.github.kaleb233.mcas.data.Update
import io.github.kaleb233.mcas.local.LocalErrors
import io.github.kaleb233.mcas.ui.standing.RegularMedication
import io.github.kaleb233.mcas.ui.standing.regularMedications
import io.github.kaleb233.mcas.ui.sync.SyncInfo
import io.github.kaleb233.mcas.ui.sync.SyncNotice
import io.github.kaleb233.mcas.ui.trials.TrialState
import io.github.kaleb233.mcas.ui.trials.end
import io.github.kaleb233.mcas.ui.trials.over
import io.github.kaleb233.mcas.ui.trials.setTrialDay
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.TreeMap

/** What the Today screen shows, as data; texts and formats come in the screen (language changes apply at once). */
data class TodayData(
    val date: LocalDate,
    val today: LocalDate,
    /** [date] was today when the person came to it. The page stays when midnight passes, and goes on when they come back. */
    val followsToday: Boolean = date == today,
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
    /** Whether there is a place for the evening answer and usual meals: an older server has none. */
    val eveningPossible: Boolean = false,
    /** Like [energyDays], for the evening question. */
    val evenings: List<EveningDay> = emptyList(),
    /** What became of an answer given in the check-in of the day on the screen, if there is something to say about it. */
    val checkInEvening: EveningDay? = null,
    val eveningForm: EveningForm? = null,
    /** Usual meals being entered, by id. */
    val enteringMeals: Set<String> = emptySet(),
    /** All trials, for what the day itself does not say: whether to stop, and whether one waits for a verdict. */
    val trials: List<TrialGroupDto> = emptyList(),
    /** They could not be loaded: whether to stop is not known then, and that has to be said. */
    val trialsUnknown: Boolean = false,
    val savingTrial: Boolean = false,
    /** Where each regular medication stands today; empty on another day. */
    val medications: List<RegularMedication> = emptyList(),
    /** Reactions that nobody has said yet how severe or that go on, and those the journal does not have yet; the latest first. */
    val reactions: List<QuickReaction> = emptyList(),
    /** Why the journal did not take one of them, by its id. */
    val reactionProblems: Map<String, Problem?> = emptyMap(),
) {
    /** Another form would take the place of this one, and with it what the person has said there. */
    val canOpenEvening: Boolean get() = eveningForm?.let { it.changed || it.saving } != true

    /**
     * Trials that can be compared now while the person has not said yet what they make of them; for two weeks. Nothing of the
     * same thing goes on or waits then, but another one may be planned already.
     */
    val trialsToJudge: List<Pair<TrialDto, TrialGroupDto>>
        get() = if (date != today) emptyList() else trials.filter { TrialState.of(it) !in setOf(TrialState.Running, TrialState.Waiting) }.mapNotNull { group ->
            group.over(today).firstOrNull()?.takeIf { it.verdict == null && it.end >= today.minusDays(REMIND_DAYS) }?.let { it to group }
        }

    private companion object {
        /** Two weeks to compare with, and two more to look at the result. */
        const val REMIND_DAYS = 30L
    }
}

/** A day whose energy was missing when the person came to the screen; it may have got its value since. */
data class EnergyDay(
    val date: LocalDate,
    val level: Int? = null,
    val saving: Boolean = false,
    /** What the person should know: the value waits for the server, there was one already, or it was not saved. */
    val filled: Filled<Int>? = null,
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

    /** The same for the evening question. */
    private val evenings = TreeMap<LocalDate, EveningDay>(reverseOrder())

    /** The answers to it that wait for the server. */
    private var waitingEvenings: Map<LocalDate, EveningAnswer> = emptyMap()

    /** Gets the form for a day; the person may have gone on before it is here. */
    private var openJob: Job? = null

    /** When the person is reminded, if they are. */
    private var reminderTime: LocalTime? = null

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
        viewModelScope.launch { graph.energy.waiting.combine(graph.energy.outcomes, ::Pair).collect { (waiting, became) -> showWaiting(waiting, became) } }
        viewModelScope.launch {
            graph.evening.possible.collect { possible ->
                val news = possible && !_state.value.eveningPossible
                _state.update { it.copy(eveningPossible = possible) }
                // The server has just said that it knows the question, for example after an update: now it has its turn.
                if (news && _state.value.day != null) load(quiet = true)
            }
        }
        viewModelScope.launch { graph.evening.waiting.combine(graph.evening.outcomes, ::Pair).collect { (waiting, became) -> showWaitingEvenings(waiting, became) } }
        viewModelScope.launch { graph.settings.settings.collect { settings -> reminderTime = settings.reminder.takeIf { it.on }?.time } }
        viewModelScope.launch {
            graph.reactions.kept.combine(graph.reactions.problems, ::Pair).collect { (kept, problems) ->
                _state.update { it.copy(reactions = kept.filter(::isOpen).sortedByDescending(QuickReaction::start), reactionProblems = problems) }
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
        val newDay = today != _state.value.today
        openJob?.cancel()
        // Today is not a day the person chose: tomorrow, after Android has stopped the app, it is another one.
        if (date == today) handle.remove<String>(DATE) else handle[DATE] = date.toString()
        _state.update { it.copy(date = date, today = today, followsToday = date == today, day = null, medications = emptyList(), pendingCheckIn = emptyMap(), checkInProblem = null, eveningForm = null) }
        settleEnergy()
        settleEvenings()
        if (newDay) viewModelScope.launch { expectEnergy() }
        load()
    }

    /** The person comes to this screen: the app was opened, or they were in another tab. */
    fun shown() {
        val state = _state.value
        // The app stayed open overnight: what was today is over.
        if (state.followsToday && state.date != today()) return setDate(today())
        settleEnergy()
        settleEvenings()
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
        graph.appScope.launch { graph.lookAtReactions() }
        load()
    }

    /** The reminder was tapped: to today, and with [different] to what was different on that day. What the person is filling in stays. */
    fun remindedOf(different: LocalDate?) {
        if (!_state.value.canOpenEvening) return
        setDate(today())
        different?.let(::openEvening)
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
        reloadJob?.cancel()
        if (!quiet) _state.update { it.copy(loading = true) }
        loadJob = viewModelScope.launch {
            try {
                coroutineScope {
                    // Both at once: the card on top takes its place together with the day.
                    val recent = if (date == today()) async { recentDays(api, date) } else null
                    val day = loadDay(api, date)
                    forgetNewMeals(day)
                    learnEnergy(day, recent)
                    _state.update { if (it.date == date) it.copy(day = day, loading = false, problem = null, today = today()) else it }
                    showEnergy()
                    // On any day of a trial: something severe is often entered for the day before.
                    if (date == today() || day.trials.isNotEmpty()) launch { loadTrials(api) }
                    if (date == today()) launch { loadMedications(date) }
                    learnEvenings(api, day, recent?.await().orEmpty())
                    showEvenings()
                }
            } catch (e: McasException) {
                _state.update { it.copy(loading = false, problem = e.problem) }
                if (mayPass(e.problem)) askWithoutLooking()
            }
        }
    }

    /** Without them the day is there all the same. An older server has none, and no day with one either. */
    private suspend fun loadTrials(api: McasApi) {
        val trials = try {
            api.get(Endpoints.trialList)
        } catch (e: McasException) {
            return _state.update { it.copy(trialsUnknown = true) }
        }
        _state.update { it.copy(trials = trials, trialsUnknown = false) }
    }

    /** For what the planned intakes do not say. Without it the day is there all the same. An older server knows no intakes that count by themselves. */
    private suspend fun loadMedications(today: LocalDate) {
        val connection = graph.session.connection ?: return
        val phases = try {
            val info = (connection as? RemoteConnection)?.let { it.server.status.value?.info ?: it.api.get(Endpoints.info) }
            if (info != null && Compatibility.problem(info, Compatibility.STANDING_REVISION) != null) return
            connection.api.get(Endpoints.scheduleList)
        } catch (e: McasException) {
            return
        }
        val names = connection.catalog.value?.medications.orEmpty().associate { it.id to it.name }
        _state.update { if (it.date == today) it.copy(medications = regularMedications(phases, today) { id -> names[id].orEmpty() }) else it }
    }

    // ---- Reactions that are open -----------------------------------------------------------

    private fun isOpen(reaction: QuickReaction): Boolean = reaction.grade == null || reaction.waits || reaction.goesOn(graph.clock())

    fun gradeReaction(reaction: QuickReaction, grade: Int) = say { graph.reactions.grade(reaction.id, grade) }

    fun overReaction(reaction: QuickReaction) = graph.clock().let { at -> say { graph.reactions.over(reaction.id, at) } }

    fun discardReaction(reaction: QuickReaction) {
        graph.appScope.launch {
            try {
                graph.reactions.discard(reaction.id)
            } catch (e: IOException) {
                graph.notify(Notice.Failed(LocalErrors.problemOf(e)))
            }
        }
    }

    /** Goes on when the person leaves the screen. What has not reached the journal says so in its card. */
    private fun say(what: suspend () -> Kept) {
        // What is being loaded was read before that.
        loadJob?.cancel()
        graph.appScope.launch {
            val kept = try {
                what()
            } catch (e: IOException) {
                // The phone's storage is full: what the person said is not even kept here.
                return@launch graph.notify(Notice.Failed(LocalErrors.problemOf(e)))
            }
            when (kept) {
                Kept.Saved -> graph.notify(Notice.Saved())
                Kept.Gone -> graph.notify(Notice.GoneMeanwhile)
                Kept.Waiting, is Kept.Failed -> load(quiet = true)
            }
        }
    }

    private suspend fun loadDay(api: McasApi, date: LocalDate): DayDetailDto =
        api.get(Endpoints.day, path = mapOf("date" to date.toString())).also { graph.evening.known(it) }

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
        if (level != null && (Ratings.of(day.dailyLog).answered || !_state.value.eveningPossible)) graph.reminder.settled(date)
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

    private fun showWaiting(waiting: Map<LocalDate, Int?>, became: Map<LocalDate, Filled<Int>>) {
        for ((date, day) in energyDays.toMap()) {
            if (day.filled != Filled.Waiting || day.saving || date in waiting) continue
            energyDays[date] = when (val filled = became[date]) {
                is Filled.Taken -> EnergyDay(date, filled.value, filled = filled)
                is Filled.Failed -> EnergyDay(date, filled = filled)
                else -> day.copy(filled = null)
            }
        }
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
                is Filled.Taken -> EnergyDay(date, filled.value, filled = filled)
                Filled.Waiting -> EnergyDay(date, level, filled = filled)
                is Filled.Failed -> EnergyDay(date, before.level, filled = filled)
            }
            showEnergy()
        }
    }

    // ---- The evening question (ADR 0024) ----------------------------------------------------

    /**
     * Today is asked about in the evening. The days before are open if they come after one that was answered: otherwise
     * someone who has just heard of the question would be asked four times at once.
     */
    private suspend fun learnEvenings(api: McasApi, day: DayDetailDto, recent: List<DaySummaryDto>) {
        val date = LocalDate.parse(day.date)
        if (!graph.evening.possible.first()) return
        if (date in evenings || date == today() && eveningHasBegun()) learnEvening(date, day)
        // At once: the days before may take a moment.
        showEvenings()
        if (date != today()) return
        val answers = recent.associate { LocalDate.parse(it.date) to Ratings.of(it.dailyLog) }
        val first = answers.filterValues { it.answered }.keys.minOrNull() ?: return
        coroutineScope {
            (1..OPEN_DAYS).map(date::minusDays).filter { it in evenings || it > first && answers[it]?.answered != true }
                .map { open -> async { dayOrNull(api, open)?.let { open to it } } }
                .forEach { loading -> loading.await()?.let { (open, detail) -> learnEvening(open, detail) } }
        }
    }

    private fun eveningHasBegun() = Evenings.hasBegun(graph.clock(), graph.zone(), reminderTime)

    /** The server cannot be reached. The question can be answered all the same: the answer waits. */
    private suspend fun askWithoutLooking() {
        val today = today()
        if (_state.value.date != today || today in evenings || !eveningHasBegun() || !graph.evening.possible.first()) return
        val day = _state.value.day
        if (day != null) learnEvening(today, day) else graph.evening.question(today, Look.Unreachable)?.let { evenings[today] = EveningDay(today, it.meals, unseen = true) }
        showEvenings()
    }

    private suspend fun dayOrNull(api: McasApi, date: LocalDate): DayDetailDto? = try {
        loadDay(api, date)
    } catch (e: McasException) {
        null
    }

    /** [day] as stored: without an answer it is asked about, one that is asked about shows it. */
    private fun learnEvening(date: LocalDate, day: DayDetailDto) {
        val stored = Ratings.of(day.dailyLog)
        val meals = DailyEvening.due(day.usualMeals, date, graph.clock(), graph.zone()).map { KnownMeal.of(it.meal) }
        val asked = evenings[date]
        when {
            // What the person said counts until it is saved.
            asked != null && (asked.saving || asked.filled == Filled.Waiting) -> Unit
            // An answer taken back in the check-in does not bring up a question that would not be asked otherwise.
            !stored.answered && if (date == today()) !eveningHasBegun() else asked?.inCheckIn == true -> evenings.remove(date)
            !stored.answered -> evenings[date] = EveningDay(date, meals, stored, filled = asked?.filled as? Filled.Failed)
            asked == null -> Unit
            asked.unseen && asked.answer == null -> evenings.remove(date)
            else -> evenings[date] = if (asked.answer == stored) asked.copy(seen = stored) else EveningDay(date, seen = stored, answer = stored, inCheckIn = asked.inCheckIn)
        }
    }

    private suspend fun showWaitingEvenings(waiting: Map<LocalDate, EveningAnswer>, became: Map<LocalDate, Filled<Ratings>>) {
        val known = graph.evening.meals().associateBy { it.id }
        waitingEvenings = waiting
        for ((date, day) in evenings.toMap()) {
            if (day.filled != Filled.Waiting || day.saving || date in waiting) continue
            evenings[date] = when (val filled = became[date]) {
                is Filled.Taken -> EveningDay(date, seen = filled.value, answer = filled.value, filled = filled, inCheckIn = day.inCheckIn)
                // Refused: a question again, with the meals that were named.
                is Filled.Failed -> day.copy(answer = null, filled = filled)
                else -> day.copy(seen = day.answer ?: day.seen, filled = null)
            }
        }
        for ((date, answer) in waiting) {
            val day = evenings[date]
            // Every answer waits for a moment; the one being saved here shows what becomes of it by itself.
            if (day?.saving == true) continue
            evenings[date] = EveningDay(date, answer.meals.mapNotNull { known[it.id] }, day?.seen ?: Ratings(), answer.ratings, filled = Filled.Waiting, inCheckIn = day?.inCheckIn == true)
        }
        showEvenings()
    }

    /** The person comes back to the card: what they answered is settled, and what went wrong then is history. */
    private fun settleEvenings() {
        val shown = _state.value.day
        // What the day on the screen does not say yet stays until it does.
        fun isTold(day: EveningDay) = shown == null || shown.date != day.date.toString() || Ratings.of(shown.dailyLog) == day.answer
        evenings.values.removeAll { it.answer != null && !it.saving && it.filled != Filled.Waiting && isTold(it) }
        for ((date, day) in evenings.toMap()) if (day.filled is Filled.Failed) evenings[date] = day.copy(filled = null)
        showEvenings()
    }

    private fun showEvenings() = _state.update { state ->
        val first = state.today.minusDays(OPEN_DAYS)
        // A form in the check-in stays there, also when the evening begins meanwhile.
        val form = state.eveningForm?.takeIf { it.inCheckIn }?.date
        val onTop = if (state.date == state.today) evenings.values.filter { it.date >= first && !it.inCheckIn && it.date != form } else emptyList()
        // In the check-in only what the loaded day does not say itself.
        val here = evenings[state.date]?.takeIf { !it.saving && it !in onTop }
        val tells = here != null && if (here.answer == null) here.filled is Filled.Failed else here.filled != null || here.answer != Ratings.of(state.day?.dailyLog)
        state.copy(evenings = onTop, checkInEvening = here.takeIf { tells })
    }

    /** "Yes": everything else was as usual on [date], and the usual meals named there were eaten. */
    fun answerAsUsual(date: LocalDate) {
        val day = evenings[date]?.takeIf { it.answer == null } ?: return
        saveEvening(date, day.seen.elseAsUsual(), day.meals, day.seen)
    }

    /** "No", or a change afterwards: the form for [date]. What the person is filling in about another day stays. */
    fun openEvening(date: LocalDate, inCheckIn: Boolean = false) {
        val api = graph.session.connection?.api ?: return
        if (!_state.value.canOpenEvening) return
        graph.reminder.settled(date)
        openJob?.cancel()
        openJob = viewModelScope.launch {
            val told = evenings[date]?.takeIf { it.answer != null && !it.saving && it.filled != Filled.Waiting }
            // Right after an answer, the loaded day is the one before it.
            val day = _state.value.day?.takeIf { it.date == date.toString() && (told == null || Ratings.of(it.dailyLog) == told.answer) } ?: try {
                withTimeoutOrNull(LOOK_MS) { loadDay(api, date) }
            } catch (e: McasException) {
                // Without a connection the answer waits, so it can also be given.
                if (!mayPass(e.problem)) {
                    graph.notify(Notice.Failed(e.problem))
                    return@launch
                }
                null
            }
            val form = EveningForm.of(date, day, graph.evening.meals(), waitingEvenings[date], graph.clock(), graph.zone(), inCheckIn, told)
            // Cancelled, the form leaves the question it came from.
            if (date !in evenings && !inCheckIn) {
                evenings[date] = EveningDay(date, form.meals.filter { it.id in form.eaten }, form.seen, answer = form.seen.takeIf { it.answered })
            }
            _state.update { it.copy(eveningForm = form) }
            showEvenings()
        }
    }

    fun editEvening(change: (EveningForm) -> EveningForm) = _state.update { state ->
        state.copy(eveningForm = state.eveningForm?.let { if (it.saving) it else change(it).copy(failed = null, changed = true) })
    }

    fun closeEvening() {
        openJob?.cancel()
        _state.update { it.copy(eveningForm = null) }
        showEvenings()
    }

    fun saveEvening() {
        val form = _state.value.eveningForm?.takeUnless { it.saving } ?: return
        _state.update { it.copy(eveningForm = form.copy(saving = true, failed = null)) }
        if (form.inCheckIn) evenings[form.date] = (evenings[form.date] ?: EveningDay(form.date, seen = form.seen)).copy(inCheckIn = true)
        saveEvening(form.date, form.ratings, form.meals.filter { it.id in form.eaten }, form.seen)
    }

    private fun saveEvening(date: LocalDate, ratings: Ratings, meals: List<KnownMeal>, seen: Ratings) {
        val before = (evenings[date] ?: EveningDay(date, seen = seen)).copy(unseen = false)
        val answered = before.copy(meals = meals, seen = ratings, answer = ratings, filled = null)
        evenings[date] = before.copy(answer = ratings, saving = true, filled = null)
        showEvenings()
        graph.reminder.settled(date)
        // Goes on when the person leaves the screen.
        val saved = graph.appScope.async { graph.evening.answer(date, ratings, meals.map { it.seen }, seen) }
        viewModelScope.launch {
            val filled = saved.await()
            evenings[date] = when (filled) {
                Filled.Saved -> answered
                is Filled.Taken -> before.copy(meals = emptyList(), seen = filled.value, answer = filled.value, filled = filled)
                Filled.Waiting -> answered.copy(seen = before.seen, filled = filled)
                // What was stored before still is; one that waited is gone.
                is Filled.Failed -> before.copy(answer = before.answer?.takeUnless { before.filled == Filled.Waiting }, filled = filled)
            }
            _state.update { state ->
                val form = state.eveningForm?.takeIf { it.date == date } ?: return@update state
                state.copy(eveningForm = if (filled is Filled.Failed) form.copy(saving = false, failed = filled) else null)
            }
            showEvenings()
            // What is being loaded now may still be the day before the answer.
            if (filled != Filled.Waiting) load(quiet = true)
        }
    }

    /** Takes the answer of the form's day back, if it still is the one the person sees; meals that were entered with it stay. */
    fun clearEvening() {
        val form = _state.value.eveningForm?.takeUnless { it.saving } ?: return
        _state.update { it.copy(eveningForm = form.copy(saving = true, failed = null)) }
        // Goes on when the person leaves the screen.
        val cleared = graph.appScope.async { graph.evening.clear(form.date, form.seen) }
        viewModelScope.launch {
            val filled = cleared.await()
            when (filled) {
                is Filled.Failed -> Unit
                is Filled.Taken -> evenings[form.date] = EveningDay(form.date, seen = filled.value, answer = filled.value, filled = filled, inCheckIn = form.inCheckIn)
                else -> evenings.remove(form.date)
            }
            _state.update { state ->
                if (state.eveningForm?.date != form.date) state else state.copy(eveningForm = (filled as? Filled.Failed)?.let { form.copy(failed = it) })
            }
            showEvenings()
            if (filled !is Filled.Failed) load(quiet = true)
        }
    }

    /**
     * Enters a usual meal on the day of the screen with one tap. The same tap again is the same entry; if that was deleted
     * before, it becomes a new one, whose id is kept until the day shows it ([forgetNewMeals]).
     */
    fun enterMeal(usual: DayUsualMealDto) {
        val api = graph.session.connection?.api ?: return
        val (date, meal) = _state.value.date to usual.meal
        if (meal.id in _state.value.enteringMeals) return
        _state.update { it.copy(enteringMeals = it.enteringMeals + meal.id) }
        val now = graph.clock()
        val key = newMealKey(meal.id, date)
        val newId = if (usual.removed) handle.get<String>(key) ?: Ids.newId().also { handle[key] = it } else null
        graph.appScope.launch {
            val notice = try {
                val input = UsualMealEntryInput(date.toString(), Evenings.eatenAt(meal, date, now, graph.zone()), newId)
                val entry = api.call(Endpoints.enterUsualMeal, input, path = mapOf("id" to meal.id), editedAt = now).value
                Notice.MealEntered(meal.name, entry.id, date)
            } catch (e: McasException) {
                // Refused: the id may be used up by an earlier attempt nobody got an answer to.
                if (!e.problem.outcomeUnknown) handle.remove<String>(key)
                Notice.Failed(e.problem)
            }
            _state.update { it.copy(enteringMeals = it.enteringMeals - meal.id) }
            // Every screen that shows the day loads it again.
            graph.notify(notice)
        }
    }

    private fun newMealKey(meal: String, date: LocalDate) = "$NEW_MEAL$meal/$date"

    /**
     * The person did without what is tried on the day of the screen, or not after all. A tap nobody got an answer to may
     * simply be repeated: it says how it was, not what to change.
     */
    fun setTrialDay(item: TrialDayDto, done: Boolean) {
        val api = graph.session.connection?.api ?: return
        if (_state.value.savingTrial) return
        _state.update { it.copy(savingTrial = true) }
        graph.appScope.launch {
            val notice = try {
                val trial = api.setTrialDay(item.trial, LocalDate.parse(item.date), done, graph.clock())
                fun shown(other: TrialDayDto) = if (other.trial.id == trial.id && other.date == item.date) other.copy(trial = trial, done = done) else other
                _state.update { it.copy(day = it.day?.copy(trials = it.day.trials.map(::shown))) }
                Notice.Saved()
            } catch (e: McasException) {
                Notice.Failed(e.problem)
            }
            _state.update { it.copy(savingTrial = false) }
            graph.notify(notice)
        }
    }

    /** The entries for which an id was kept are in the journal: taken out once more, they would be new ones again. */
    private fun forgetNewMeals(day: DayDetailDto) {
        for (usual in day.usualMeals) if (!usual.removed) handle.remove<String>(newMealKey(usual.meal.id, LocalDate.parse(day.date)))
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
        private const val NEW_MEAL = "newMeal/"

        /** Further back nobody remembers well enough how a day was. */
        const val OPEN_DAYS = 3L

        /** Without any entry for that long, the journal was not in use. */
        private const val IN_USE_DAYS = 10L

        /** Tables whose changes show on the day. */
        val DAY_TABLES = setOf(
            "daily_logs", "drink_entries", "meal_entries", "meal_food_cross_ref", "medication_entries", "day_tags", "night_entries",
            "symptom_entries", "episodes", "vital_entries", "lab_results", "attachments", "stand_tests",
            "medication_schedules", "intake_exceptions", "usual_meals", "trials",
            // Only the web app shows them, but a severe step speaks against a trial with that food.
            "food_challenges",
        )
    }
}
