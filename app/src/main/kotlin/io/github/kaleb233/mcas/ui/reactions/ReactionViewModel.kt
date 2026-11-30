package io.github.kaleb233.mcas.ui.reactions

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.Endpoints
import com.mcas.core.api.EpisodeDto
import com.mcas.core.api.EpisodeInput
import com.mcas.core.api.EpisodeSummaryDto
import com.mcas.core.api.McasJson
import com.mcas.core.api.TimelineDto
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.Notice
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.data.RowBook
import io.github.kaleb233.mcas.data.RowResult
import io.github.kaleb233.mcas.data.RowSave
import io.github.kaleb233.mcas.data.RowState
import io.github.kaleb233.mcas.data.Update
import io.github.kaleb233.mcas.data.sendRow
import io.github.kaleb233.mcas.ui.today.TodayViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate

/** The suspects of a reaction: foods and tags the person marked. */
data class Suspects(val foods: List<String>, val tags: List<String>)

data class ReactionData(
    val id: String,
    val date: LocalDate,
    /** For dates: the year shows only when it is not this one. */
    val today: LocalDate = date,
    val summary: EpisodeSummaryDto? = null,
    /** From [hours] before the start until the end of the reaction (plus its two-hour tail). */
    val timeline: TimelineDto? = null,
    val hours: Int = HOURS.first(),
    val catalog: CatalogDto? = null,
    val loading: Boolean = true,
    val problem: Problem? = null,
    /** The reaction is gone (deleted here or elsewhere). */
    val gone: Boolean = false,
    val online: Boolean = true,
    /** Suspects as being saved; shown instead of the stored ones meanwhile. */
    val pending: Suspects? = null,
    val saving: Boolean = false,
    /** The last change was sent without an answer: only the same can go out again ("send again"). */
    val unknown: Boolean = false,
    val saveProblem: Problem? = null,
) {
    val suspects: Suspects?
        get() = pending ?: summary?.episode?.let { Suspects(it.suspectedFoodIds, it.suspectedTagIds) }

    val locked: Boolean get() = saving || unknown
}

/** Options for the history before the reaction, in hours (web: 24/48/72). */
val HOURS = listOf(24, 48, 72)

/**
 * One reaction with its history: what happened in the hours before. Suspects are marked by the person only; each change
 * is saved safely (ADR 0018) with the reaction's rev, merged field by field with changes made elsewhere.
 */
class ReactionViewModel(
    private val graph: AppGraph,
    private val handle: SavedStateHandle,
    private val id: String,
    private val date: LocalDate,
) : ViewModel() {
    private val book = RowBook(handle, ROWS)
    private val _state = MutableStateFlow(ReactionData(id, date, graph.today(), hours = handle[HOURS_KEY] ?: HOURS.first()))
    val state: StateFlow<ReactionData> = _state.asStateFlow()

    private var loadJob: Job? = null
    private var reloadJob: Job? = null

    init {
        val unknown = book.rows[SUSPECTS]?.takeIf { it.state == RowState.Unknown }
        if (unknown != null) {
            // Restored after Android stopped the app: show what is being sent and allow only sending it again.
            val sent = unknown.sentJson?.let { McasJson.decodeFromString(EpisodeInput.serializer(), it) }
            _state.update { it.copy(unknown = true, pending = sent?.let { input -> Suspects(input.suspectedFoodIds, input.suspectedTagIds) }) }
        }
        viewModelScope.launch { graph.connectivity.online.collect { online -> _state.update { it.copy(online = online) } } }
        viewModelScope.launch { graph.fromConnection(null) { it.catalog }.collect { catalog -> _state.update { it.copy(catalog = catalog) } } }
        viewModelScope.launch {
            graph.updates.collect { update ->
                val tables = TodayViewModel.DAY_TABLES
                if (update is Update.All || update is Update.Tables && update.tables.any { it in tables }) reloadSoon()
            }
        }
        viewModelScope.launch { graph.notices.collect { reloadSoon() } }
        load()
    }

    fun setHours(hours: Int) {
        if (hours !in HOURS || hours == _state.value.hours) return
        handle[HOURS_KEY] = hours
        _state.update { it.copy(hours = hours) }
        load(quiet = true)
    }

    fun toggleFood(foodId: String) = change { it.copy(foods = it.foods.toggle(foodId)) }

    fun toggleTag(tagId: String) = change { it.copy(tags = it.tags.toggle(tagId)) }

    /** After an unknown outcome: the same change once more (safe, the server answers with the stored reaction). */
    fun sendAgain() {
        val row = book.rows[SUSPECTS]?.takeIf { it.state == RowState.Unknown } ?: return
        if (_state.value.saving) return
        save(row, null)
    }

    fun refresh() {
        graph.session.connection?.let {
            it.refreshCatalog()
            it.live.retryNow()
        }
        load()
    }

    /** The screen shows again (back from editing): reload quietly. */
    fun shown() {
        if (_state.value.summary != null) load(quiet = true)
    }

    private fun change(edit: (Suspects) -> Suspects) {
        val current = _state.value
        if (current.locked) return
        val episode = current.summary?.episode ?: return
        val next = edit(current.suspects ?: return)
        val row = book.row(SUSPECTS, episode.createdAt, graph.clock(), id = episode.id, again = true)
        save(row, episode.input(next))
    }

    private fun save(row: RowSave, input: EpisodeInput?) {
        val api = graph.session.connection?.api ?: return
        val sending = input ?: row.sentJson?.let { McasJson.decodeFromString(EpisodeInput.serializer(), it) } ?: return
        _state.update { it.copy(saving = true, saveProblem = null, pending = Suspects(sending.suspectedFoodIds, sending.suspectedTagIds)) }
        // In the app's scope: leaving the screen does not cut the save off.
        graph.appScope.launch {
            val result = sendRow(api, row, Endpoints.episodes.update, EpisodeInput.serializer(), { sending }, book::persist, path = mapOf("id" to id))
            when (result) {
                is RowResult.Saved -> {
                    val saved = result.answer.value
                    _state.update { s ->
                        s.copy(saving = false, unknown = false, pending = null, summary = s.summary?.copy(episode = saved))
                    }
                    // Only worth a message when the web app changed something meanwhile; the chips show the rest.
                    if (result.answer.conflicts.isNotEmpty()) graph.notify(Notice.Saved(result.answer.conflicts))
                }
                RowResult.Gone -> {
                    _state.update { it.copy(saving = false, unknown = false, pending = null, gone = true) }
                    graph.notify(Notice.GoneMeanwhile)
                }
                is RowResult.Unknown -> _state.update { it.copy(saving = false, unknown = true, saveProblem = result.problem) }
                is RowResult.Failed -> _state.update { it.copy(saving = false, unknown = false, pending = null, saveProblem = result.problem) }
            }
        }
    }

    private fun reloadSoon() {
        reloadJob?.cancel()
        reloadJob = viewModelScope.launch {
            delay(300)
            load(quiet = true)
        }
    }

    private fun load(quiet: Boolean = false) {
        val api = graph.session.connection?.api ?: return
        val hours = _state.value.hours
        loadJob?.cancel()
        if (!quiet) _state.update { it.copy(loading = true) }
        loadJob = viewModelScope.launch {
            try {
                // A day on either side: editing the start may move the reaction to the day before or after.
                val summary = api.get(
                    Endpoints.episodeList, query = mapOf("from" to date.minusDays(1).toString(), "to" to date.plusDays(1).toString()),
                ).firstOrNull { it.episode.id == id }
                if (summary == null) {
                    _state.update { it.copy(loading = false, gone = true) }
                    return@launch
                }
                val (from, to) = window(summary.episode, hours)
                val timeline = api.get(Endpoints.timeline, query = mapOf("from" to from.toString(), "to" to to.toString()))
                _state.update {
                    // A reload that started before a save finished must not bring the older reaction back.
                    val known = it.summary?.episode
                    val newest = if (known != null && known.rev > summary.episode.rev) summary.copy(episode = known) else summary
                    it.copy(summary = newest, timeline = timeline, loading = false, problem = null)
                }
            } catch (e: McasException) {
                _state.update { it.copy(loading = false, problem = e.problem) }
            }
        }
    }

    companion object {
        private const val ROWS = "rows"
        private const val SUSPECTS = "suspects"
        private const val HOURS_KEY = "hours"
        private const val HOUR_MS = 3_600_000L

        /** Open reactions count six hours, and symptoms up to two hours after the end belong to them (server rule). */
        private const val OPEN_MS = 6 * HOUR_MS
        private const val TAIL_MS = 2 * HOUR_MS

        /** The server answers windows of at most 15 days. */
        private const val MAX_WINDOW_MS = 15 * 24 * HOUR_MS

        /** The history window: [hours] before the start until the reaction's end plus its tail. */
        fun window(episode: EpisodeDto, hours: Int): Pair<Long, Long> {
            val from = episode.startTime - hours * HOUR_MS
            val to = (episode.endTime ?: (episode.startTime + OPEN_MS)) + TAIL_MS
            return from to minOf(to, from + MAX_WINDOW_MS)
        }

        private fun List<String>.toggle(id: String) = if (id in this) this - id else this + id

        /** The stored reaction with other suspects, based on its rev (the server merges what changed meanwhile). */
        fun EpisodeDto.input(suspects: Suspects) = EpisodeInput(
            date = date,
            startTime = startTime,
            endTime = endTime,
            grade = grade,
            suspectedFoodIds = suspects.foods,
            suspectedTagIds = suspects.tags,
            comment = comment,
            baseRev = rev,
        )
    }
}
