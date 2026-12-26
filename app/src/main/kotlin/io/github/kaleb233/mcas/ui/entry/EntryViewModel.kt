package io.github.kaleb233.mcas.ui.entry

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.Crud
import com.mcas.core.api.DayDetailDto
import com.mcas.core.api.DayTagInput
import com.mcas.core.api.DrinkInput
import com.mcas.core.api.Endpoints
import com.mcas.core.api.EpisodeDto
import com.mcas.core.api.EpisodeInput
import com.mcas.core.api.FoodDto
import com.mcas.core.api.FoodInput
import com.mcas.core.api.McasJson
import com.mcas.core.api.MealInput
import com.mcas.core.api.MedicationDefDto
import com.mcas.core.api.MedicationDefInput
import com.mcas.core.api.MedicationEntryInput
import com.mcas.core.api.NightEntryInput
import com.mcas.core.api.StandingIntakeDto
import com.mcas.core.api.SymptomEntryInput
import com.mcas.core.api.TagDto
import com.mcas.core.api.TagInput
import com.mcas.core.api.TimelineDto
import com.mcas.core.api.VitalInput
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
import io.github.kaleb233.mcas.ui.EntryKind
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.serializer
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** A food or tag from the 24 hours before a reaction, offered as suspect (never chosen by the app itself). */
/** [hoursBefore] is null if it is only known on which day it was. */
data class SuspectOption(val id: String, val isFood: Boolean, val hoursBefore: Int?)

data class EntryUiState(
    val kind: EntryKind,
    val date: LocalDate,
    val today: LocalDate,
    val editing: Boolean,
    val draft: Draft? = null,
    val catalog: CatalogDto? = null,
    /** Loading the entry to edit failed. */
    val loadProblem: Problem? = null,
    val saving: Boolean = false,
    /** A row was sent without an answer: only the same data may go out again ("send again"). */
    val unknown: Boolean = false,
    val problem: Problem? = null,
    val issues: Set<Issue> = emptySet(),
    /** Keys of rows already saved in a multi-row save (they cannot change any more). */
    val savedKeys: Set<String> = emptySet(),
    val suspects: List<SuspectOption> = emptyList(),
    /** Reactions of the day, for "part of reaction" on a symptom. */
    val episodes: List<EpisodeDto> = emptyList(),
    /** New symptoms are entered for one of them: it was begun with one tap, or is open on Today. */
    val forReaction: Boolean = false,
    /** Symptoms the person had in several reactions of the last months, the most frequent first. */
    val often: List<String> = emptyList(),
    /** The regular medication of the day, for a new medication entry: what counts by itself need not be entered. */
    val standing: List<StandingIntakeDto> = emptyList(),
    /** When the sheet was opened. */
    val now: Long = 0,
    val confirmingDelete: Boolean = false,
    /** Whether there is a place for usual meals: an older server has none. */
    val usualMeals: Boolean = false,
    val done: Boolean = false,
) {
    val locked: Boolean get() = saving || unknown

    /** A meal of the journal that is not a usual one yet can become one. */
    val canRemember: Boolean
        get() {
            val foods = (draft as? MealDraft)?.foodIds?.toSet().orEmpty()
            return usualMeals && editing && !locked && foods.isNotEmpty() && catalog?.usualMeals.orEmpty().none { it.foodIds.toSet() == foods }
        }
}

/**
 * One entry sheet: creates, edits or deletes an entry of [kind] safely (ADR 0018). Draft and row states live in the
 * [SavedStateHandle]; requests run in the app's scope, so leaving the sheet never cuts a save off.
 */
class EntryViewModel(
    private val graph: AppGraph,
    private val handle: SavedStateHandle,
    val kind: EntryKind,
    openedFor: LocalDate,
    private val entryId: String?,
    /** The reaction that new symptoms came with, or the one that the [tap] at that time turns out to be about. */
    private val reactionId: String? = null,
    private val tap: Long? = null,
) : ViewModel() {
    private val zone: ZoneId get() = graph.zone()
    private val api: McasApi? get() = graph.session.connection?.api
    private val today = Instant.ofEpochMilli(graph.clock()).atZone(zone).toLocalDate()

    /** The day of the entry. New symptoms may turn out to belong to a reaction of another day than the one they were opened for. */
    private var date: LocalDate = handle.get<String>(DAY)?.let(LocalDate::parse) ?: openedFor

    /** The reaction new symptoms are entered for, as far as it is certain which one that is. */
    private var reaction: String? = handle[REACTION]

    private val _state = MutableStateFlow(EntryUiState(kind, date, today, editing = entryId != null))
    val state: StateFlow<EntryUiState> = _state.asStateFlow()

    /** When the sheet opened: the creation time of every new row it saves. */
    private val openedAt: Long = handle[OPENED_AT] ?: graph.clock().also { handle[OPENED_AT] = it }
    private val book = RowBook(handle, ROWS)
    private var baseRev: Long? = handle[BASE_REV]
    private var suspectsJob: Job? = null

    init {
        val saved = handle.get<String>(DRAFT)?.let { McasJson.decodeFromString(Draft.serializer(), it) }
        _state.update {
            it.copy(
                draft = saved,
                unknown = book.unknown,
                savedKeys = book.doneKeys,
                now = openedAt,
            )
        }
        viewModelScope.launch { graph.session.connection?.catalog?.collect { catalog -> _state.update { it.copy(catalog = catalog) } } }
        viewModelScope.launch { graph.evening.possible.collect { possible -> _state.update { it.copy(usualMeals = possible) } } }
        viewModelScope.launch { start(saved) }
    }

    private suspend fun start(saved: Draft?) {
        val needsDay = saved == null && entryId != null || kind == EntryKind.Symptom
        val came = if (saved == null && reactionId != null) cameWith(reactionId) else null
        // Both at once, and before the sheet shows its fields: later, they would move under the finger.
        val (day, often) = coroutineScope {
            val often = if (kind == EntryKind.Symptom && entryId == null) async { frequentSymptoms() } else null
            (if (needsDay) loadDay() ?: return@coroutineScope null else null) to often?.await().orEmpty()
        } ?: return
        if (day != null) {
            // It may have begun before midnight.
            val episodes = if (reaction == null || day.episodes.any { it.id == reaction }) day.episodes else day.episodes + episodesBefore()
            _state.update { state -> state.copy(episodes = episodes, forReaction = episodes.any { it.id == reaction }, often = often) }
        }
        val draft = saved ?: if (entryId != null) {
            val found = day?.let(::existing) ?: run {
                _state.update { it.copy(loadProblem = Problem.Server(404, "not_found")) }
                return
            }
            found
        } else {
            fresh(came)
        }
        if (saved == null) setDraft(draft)
        if (draft is ReactionDraft) loadSuspects(draft)
        if (draft is MedicationDraft && entryId == null) loadStanding()
    }

    /**
     * Finds out what new symptoms are entered for, and when they came if that was not with the beginning. As long as nobody can say which reaction
     * the tap was about, they are entered for none, at the time of the tap: what is that near to a reaction counts for it all the same.
     */
    private suspend fun cameWith(id: String): Long? {
        val kept = graph.reactionOf(id, tap)
        val doubtful = kept?.doubtful
        val came = doubtful ?: tap?.takeIf { kept != null && kept.tappedAt != it }
        reaction = if (kept == null) id else kept.id.takeIf { doubtful == null }
        if (kept != null) date = if (came == null) LocalDate.parse(kept.day) else Instant.ofEpochMilli(came).atZone(zone).toLocalDate()
        handle[REACTION] = reaction
        handle[DAY] = date.toString()
        _state.update { it.copy(date = date) }
        return came
    }

    /** What came with several reactions of the last three months. Without an answer the sheet only lists them all. */
    private suspend fun frequentSymptoms(): List<String> {
        val reactions = try {
            withTimeoutOrNull(OFTEN_MS) { api?.get(Endpoints.episodeList, query = mapOf("from" to today.minusDays(OFTEN_DAYS).toString(), "to" to today.toString())) } ?: return emptyList()
        } catch (e: McasException) {
            return emptyList()
        }
        // The newest reactions come first: among symptoms that came equally often, the one that came last does so, too.
        return reactions.flatMap { it.symptomDefIds.distinct() }.groupingBy { it }.eachCount().filterValues { it > 1 }.entries.sortedByDescending { it.value }.take(OFTEN_MAX).map { it.key }
    }

    /** Extra: the sheet does not wait for it, and without it there is only no hint. */
    private suspend fun loadStanding() {
        val day = try {
            api?.get(Endpoints.day, path = mapOf("date" to date.toString())) ?: return
        } catch (e: McasException) {
            return
        }
        _state.update { it.copy(standing = day.standing) }
    }

    private suspend fun loadDay(): DayDetailDto? {
        val api = api ?: return null
        return try {
            api.get(Endpoints.day, path = mapOf("date" to date.toString()))
        } catch (e: McasException) {
            _state.update { it.copy(loadProblem = e.problem) }
            null
        }
    }

    private suspend fun episodesBefore(): List<EpisodeDto> = try {
        api?.get(Endpoints.day, path = mapOf("date" to date.minusDays(1).toString()))?.episodes.orEmpty()
    } catch (e: McasException) {
        emptyList()
    }

    /** The entry to edit as a draft (and its rev, the base of the change). */
    private fun existing(day: DayDetailDto): Draft? {
        val id = entryId ?: return null
        val noon = EntryTime(date.toString(), "12:00")
        val (draft, rev) = when (kind) {
            EntryKind.Drink -> day.drinks.firstOrNull { it.id == id }?.let { it.toDraft(zone) to it.rev }
            EntryKind.Meal -> day.meals.firstOrNull { it.id == id }?.let { it.toDraft(zone) to it.rev }
            EntryKind.Medication -> day.medications.firstOrNull { it.id == id }?.let { it.toDraft(zone) to it.rev }
            EntryKind.Tag -> day.dayTags.firstOrNull { it.id == id }?.let { it.toDraft(zone, noon) to it.rev }
            EntryKind.Night -> day.nightEntries.firstOrNull { it.id == id }?.let { it.toDraft(zone) to it.rev }
            EntryKind.Symptom -> day.symptoms.firstOrNull { it.id == id }?.let { it.toDraft(zone) to it.rev }
            EntryKind.Reaction -> day.episodes.firstOrNull { it.id == id }?.let { it.toDraft(zone) to it.rev }
            EntryKind.Vitals -> day.vitals.firstOrNull { it.id == id }?.let { it.toDraft(zone) to it.rev }
        } ?: return null
        baseRev = rev
        handle[BASE_REV] = rev
        return draft
    }

    /** A new entry; symptoms that [came] at a known time are entered for that. */
    private suspend fun fresh(came: Long?): Draft {
        val time = EntryTime.default(date, openedAt, zone)
        return when (kind) {
            EntryKind.Drink -> DrinkDraft(time)
            EntryKind.Meal -> MealDraft(time)
            EntryKind.Medication -> MedicationDraft(time)
            EntryKind.Tag -> TagDraft(time)
            EntryKind.Night -> {
                // In the morning a wake-up is mostly about the night that just ended (whose evening was yesterday).
                val morning = date == today && Instant.ofEpochMilli(openedAt).atZone(zone).hour < 12
                NightDraft(evening = (if (morning) date.minusDays(1) else date).toString())
            }
            EntryKind.Symptom -> {
                val episode = _state.value.episodes.find { it.id == reaction }
                val at = came ?: episode?.startTime
                SymptomDraft(if (at != null) EntryTime.of(at, zone) else time, episodeId = episode?.id)
            }
            EntryKind.Reaction -> ReactionDraft(time)
            EntryKind.Vitals -> VitalDraft(time, position = graph.settings.settings.first().vitalPosition)
        }
    }

    /** Takes the person's change; nothing changes while a row's outcome is unknown. */
    fun edit(change: (Draft) -> Draft) {
        val current = _state.value
        if (current.locked) return
        val draft = current.draft ?: return
        val next = change(draft)
        setDraft(next)
        _state.update { it.copy(issues = emptySet(), problem = null, confirmingDelete = false) }
        if (next is ReactionDraft && draft is ReactionDraft && next.start != draft.start) loadSuspects(next)
    }

    private fun setDraft(draft: Draft) {
        handle[DRAFT] = McasJson.encodeToString(Draft.serializer(), draft)
        _state.update { it.copy(draft = draft) }
    }

    private fun persist(row: RowSave) {
        book.persist(row)
        _state.update { it.copy(unknown = book.unknown, savedKeys = book.doneKeys) }
    }

    private fun row(key: String, id: String? = null): RowSave = book.row(key, openedAt, graph.clock(), id)

    fun save() {
        if (_state.value.saving) return
        // "Send again" after a delete without an answer repeats the delete, never a change.
        if (book.rows[DELETE]?.state == RowState.Unknown) return sendDelete()
        // After a new catalogue entry without an answer it is about that one; the person saves the rest when it is there.
        book.rows.values.find { it.state == RowState.Unknown && isCatalogItem(it.key) }?.let { return sendCatalogItem(it) }
        val draft = _state.value.draft ?: return
        val issues = try {
            validate(draft)
            emptySet()
        } catch (e: Invalid) {
            e.issues
        }
        if (issues.isNotEmpty() && !_state.value.unknown) {
            _state.update { it.copy(issues = issues) }
            return
        }
        val api = api ?: return
        _state.update { it.copy(saving = true, problem = null) }
        graph.appScope.launch {
            val outcome = if (entryId == null) createAll(api, draft) else updateOne(api, draft, entryId)
            finish(outcome)
        }
    }

    fun delete() {
        if (entryId == null || _state.value.locked) return
        if (!_state.value.confirmingDelete) {
            _state.update { it.copy(confirmingDelete = true) }
            return
        }
        sendDelete()
    }

    private fun sendDelete() {
        val id = entryId ?: return
        val api = api ?: return
        val crud = crud(kind)
        _state.update { it.copy(saving = true, problem = null) }
        graph.appScope.launch {
            val row = row(DELETE, id)
            val result = sendRow(
                api, row, crud.delete, Unit.serializer(), { }, ::persist,
                path = mapOf("id" to id), query = mapOf("baseRev" to (baseRev ?: 0).toString()),
            )
            if (kind == EntryKind.Reaction && (result is RowResult.Saved || result == RowResult.Gone)) graph.reactionDeleted(id)
            finish(
                when (result) {
                    is RowResult.Saved -> Outcome.Done(Notice.Deleted(result.answer.conflicts))
                    RowResult.Gone -> Outcome.Done(Notice.Deleted())
                    is RowResult.Unknown -> Outcome.Stopped(result.problem)
                    is RowResult.Failed -> Outcome.Stopped(result.problem)
                },
            )
        }
    }

    fun cancelDelete() = _state.update { it.copy(confirmingDelete = false) }

    private sealed interface Outcome {
        data class Done(val notice: Notice) : Outcome

        data class Stopped(val problem: Problem) : Outcome
    }

    private fun finish(outcome: Outcome) {
        when (outcome) {
            is Outcome.Done -> {
                graph.notify(outcome.notice)
                _state.update { it.copy(saving = false, done = true) }
            }
            is Outcome.Stopped -> {
                // The sheet may be closed already; then the person still learns that it was not saved.
                if (_state.value.done) graph.notify(Notice.Failed(outcome.problem))
                _state.update { it.copy(saving = false, problem = outcome.problem) }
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

    private fun validate(draft: Draft) {
        val identity = Identity()
        when (draft) {
            is DrinkDraft -> draft.input(date, zone, identity)
            is MealDraft -> draft.input(date, zone, identity)
            is MedicationDraft -> draft.input(date, zone, identity)
            is TagDraft -> draft.validate()
            is NightDraft -> draft.input(zone, identity)
            is SymptomDraft -> draft.validate()
            is ReactionDraft -> draft.input(date, zone, identity)
            is VitalDraft -> draft.input(date, zone, identity)
        }
    }

    private suspend fun createAll(api: McasApi, draft: Draft): Outcome {
        val keys = when (draft) {
            is TagDraft -> draft.tagIds
            is SymptomDraft -> draft.picked.filter { it.value > 0 }.keys.toList()
            else -> listOf(MAIN)
        } + book.rows.values.filter { it.state == RowState.Unknown && it.key != DELETE }.map(RowSave::key)
        for (key in keys.distinct()) {
            val row = row(key)
            if (row.state == RowState.Done) continue
            val identity = Identity(id = row.id, createdAt = row.createdAt)
            val result = when (draft) {
                is DrinkDraft -> sendRow(api, row, Endpoints.drinks.create, DrinkInput.serializer(), { draft.input(date, zone, identity) }, ::persist)
                is MealDraft -> sendRow(api, row, Endpoints.meals.create, MealInput.serializer(), { draft.input(date, zone, identity) }, ::persist)
                is MedicationDraft ->
                    sendRow(api, row, Endpoints.medicationEntries.create, MedicationEntryInput.serializer(), { draft.input(date, zone, identity) }, ::persist)
                is TagDraft -> sendRow(api, row, Endpoints.dayTags.create, DayTagInput.serializer(), { draft.input(key, date, zone, identity) }, ::persist)
                is NightDraft -> sendRow(api, row, Endpoints.nightEntries.create, NightEntryInput.serializer(), { draft.input(zone, identity) }, ::persist)
                is SymptomDraft ->
                    sendRow(api, row, Endpoints.symptomEntries.create, SymptomEntryInput.serializer(), { draft.input(key, date, zone, identity) }, ::persist)
                is ReactionDraft -> sendRow(api, row, Endpoints.episodes.create, EpisodeInput.serializer(), { draft.input(date, zone, identity) }, ::persist)
                is VitalDraft -> sendRow(api, row, Endpoints.vitals.create, VitalInput.serializer(), { draft.input(date, zone, identity) }, ::persist)
            }
            when (result) {
                is RowResult.Saved, RowResult.Gone -> Unit
                is RowResult.Unknown -> return Outcome.Stopped(result.problem)
                is RowResult.Failed -> return Outcome.Stopped(result.problem)
            }
        }
        if (draft is VitalDraft) graph.settings.setVitalPosition(draft.position)
        return Outcome.Done(Notice.Saved())
    }

    private suspend fun updateOne(api: McasApi, draft: Draft, id: String): Outcome {
        val row = row(MAIN, id)
        val identity = Identity(baseRev = baseRev)
        val path = mapOf("id" to id)
        val result = when (draft) {
            is DrinkDraft -> sendRow(api, row, Endpoints.drinks.update, DrinkInput.serializer(), { draft.input(date, zone, identity) }, ::persist, path)
            is MealDraft -> sendRow(api, row, Endpoints.meals.update, MealInput.serializer(), { draft.input(date, zone, identity) }, ::persist, path)
            is MedicationDraft ->
                sendRow(api, row, Endpoints.medicationEntries.update, MedicationEntryInput.serializer(), { draft.input(date, zone, identity) }, ::persist, path)
            is TagDraft ->
                sendRow(api, row, Endpoints.dayTags.update, DayTagInput.serializer(), { draft.input(draft.tagIds.first(), date, zone, identity) }, ::persist, path)
            is NightDraft -> sendRow(api, row, Endpoints.nightEntries.update, NightEntryInput.serializer(), { draft.input(zone, identity) }, ::persist, path)
            is SymptomDraft -> sendRow(
                api, row, Endpoints.symptomEntries.update, SymptomEntryInput.serializer(),
                { draft.input(draft.picked.keys.first(), date, zone, identity) }, ::persist, path,
            )
            is ReactionDraft -> sendRow(api, row, Endpoints.episodes.update, EpisodeInput.serializer(), { draft.input(date, zone, identity) }, ::persist, path)
            is VitalDraft -> sendRow(api, row, Endpoints.vitals.update, VitalInput.serializer(), { draft.input(date, zone, identity) }, ::persist, path)
        }
        return when (result) {
            is RowResult.Saved -> Outcome.Done(Notice.Saved(result.answer.conflicts))
            RowResult.Gone -> Outcome.Done(Notice.GoneMeanwhile)
            is RowResult.Unknown -> Outcome.Stopped(result.problem)
            is RowResult.Failed -> Outcome.Stopped(result.problem)
        }
    }

    // ---- New catalogue entries right from the sheet (details later in the catalogues) ----------------------

    fun createFood(name: String) = createCatalogItem(NEW_FOOD, name)

    fun createTag(name: String) = createCatalogItem(NEW_TAG, name)

    fun createMedication(name: String) = createCatalogItem(NEW_MEDICATION, name)

    private fun createCatalogItem(type: String, name: String) {
        if (name.isBlank() || _state.value.locked) return
        sendCatalogItem(row(type + name.trim().lowercase()), name.trim())
    }

    private fun isCatalogItem(key: String) = NEW_ITEMS.any { key.startsWith(it) }

    /** Creates the entry that [row] stands for and picks it. One that was sent already goes out as it was, whatever its [name]. */
    private fun sendCatalogItem(row: RowSave, name: String = "") = when {
        row.key.startsWith(NEW_FOOD) -> sendCatalogItem(row, Endpoints.foods, FoodInput.serializer(), { FoodInput(name, id = row.id, createdAt = row.createdAt) }) { food: FoodDto ->
            graph.session.connection?.updateCatalog { it.copy(foods = it.foods.filter { known -> known.id != food.id } + food) }
            edit { draft -> if (draft is MealDraft) draft.copy(foodIds = draft.foodIds + food.id) else draft }
        }
        row.key.startsWith(NEW_TAG) -> sendCatalogItem(row, Endpoints.tags, TagInput.serializer(), { TagInput(name, id = row.id, createdAt = row.createdAt) }) { tag: TagDto ->
            graph.session.connection?.updateCatalog { it.copy(tags = it.tags.filter { known -> known.id != tag.id } + tag) }
            edit { draft -> if (draft is TagDraft) draft.copy(tagIds = draft.tagIds + tag.id) else draft }
        }
        else -> sendCatalogItem(row, Endpoints.medications, MedicationDefInput.serializer(), { MedicationDefInput(name, id = row.id, createdAt = row.createdAt) }) {
            medication: MedicationDefDto ->
            graph.session.connection?.updateCatalog { it.copy(medications = it.medications.filter { known -> known.id != medication.id } + medication) }
            edit { draft -> if (draft is MedicationDraft) draft.copy(medicationId = medication.id) else draft }
        }
    }

    private fun <I, D> sendCatalogItem(row: RowSave, crud: Crud<I, D>, serializer: KSerializer<I>, input: () -> I, added: (D) -> Unit) {
        val api = api ?: return
        _state.update { it.copy(saving = true, problem = null) }
        viewModelScope.launch {
            val result = sendRow(api, row, crud.create, serializer, input, ::persist)
            _state.update { it.copy(saving = false) }
            when (result) {
                is RowResult.Saved -> added(result.answer.value)
                RowResult.Gone -> Unit
                is RowResult.Unknown -> _state.update { it.copy(problem = result.problem) }
                is RowResult.Failed -> _state.update { it.copy(problem = result.problem) }
            }
        }
    }

    /** Foods and tags of the 24 hours before the start, as the web app offers them (tags of category symptom excluded). */
    private fun loadSuspects(draft: ReactionDraft) {
        val api = api ?: return
        suspectsJob?.cancel()
        suspectsJob = viewModelScope.launch {
            delay(300)
            val start = draft.start.timestamp(zone)
            val timeline: TimelineDto = try {
                api.get(Endpoints.timeline, query = mapOf("from" to (start - DAY_MS).toString(), "to" to start.toString()))
            } catch (e: McasException) {
                return@launch
            }
            val tags = _state.value.catalog?.tags?.associateBy(TagDto::id).orEmpty()
            fun hours(at: Long) = ((start - at) / HOUR_MS).toInt().coerceAtLeast(0)
            val eaten = timeline.meals.flatMap { meal -> meal.foodIds.map { it to meal.timestamp } }
            // What is tried is eaten without an entry; if there is one, that tells when it was.
            val tried = timeline.trials.filter { it.done && !it.logged }.mapNotNull { day -> day.trial.foodItemId?.let { it to day.timestamp } }
            val foods = (eaten + tried).filter { (_, at) -> at == null || at in start - DAY_MS..start }.sortedByDescending { it.second ?: start }
                .distinctBy { it.first }.map { (id, at) -> SuspectOption(id, isFood = true, hoursBefore = at?.let(::hours)) }
            val dayTags = timeline.dayTags.filter { tags[it.tagId]?.category != "SYMPTOM" }
                .sortedByDescending { it.timestamp ?: 0 }
                .distinctBy { it.tagId }
                .map { SuspectOption(it.tagId, isFood = false, hoursBefore = it.timestamp?.let(::hours)) }
            _state.update { it.copy(suspects = foods + dayTags) }
        }
    }

    companion object {
        private const val DRAFT = "draft"
        private const val ROWS = "rows"
        private const val BASE_REV = "baseRev"
        private const val OPENED_AT = "openedAt"
        private const val DAY = "day"
        private const val REACTION = "reaction"
        private const val MAIN = "main"
        private const val DELETE = "delete"

        /** Keys of catalogue entries created from the sheet, followed by their name. */
        private const val NEW_FOOD = "food:"
        private const val NEW_TAG = "tag:"
        private const val NEW_MEDICATION = "medication:"
        private val NEW_ITEMS = listOf(NEW_FOOD, NEW_TAG, NEW_MEDICATION)
        /** How far back "often" looks, how many it names, and how long the sheet waits for it. */
        private const val OFTEN_DAYS = 90L
        private const val OFTEN_MAX = 6
        private const val OFTEN_MS = 2_000L
        private const val HOUR_MS = 3_600_000L
        private const val DAY_MS = 24 * HOUR_MS

        fun crud(kind: EntryKind): Crud<*, *> = when (kind) {
            EntryKind.Drink -> Endpoints.drinks
            EntryKind.Meal -> Endpoints.meals
            EntryKind.Medication -> Endpoints.medicationEntries
            EntryKind.Tag -> Endpoints.dayTags
            EntryKind.Night -> Endpoints.nightEntries
            EntryKind.Symptom -> Endpoints.symptomEntries
            EntryKind.Reaction -> Endpoints.episodes
            EntryKind.Vitals -> Endpoints.vitals
        }
    }
}
