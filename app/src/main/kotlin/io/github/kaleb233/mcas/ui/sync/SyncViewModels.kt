package io.github.kaleb233.mcas.ui.sync

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.Endpoints
import com.mcas.core.api.EpisodeDto
import com.mcas.core.sync.SyncAnswer
import com.mcas.core.sync.SyncIssue
import com.mcas.core.sync.SyncSide
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.data.Fetch
import io.github.kaleb233.mcas.data.ServerStatus
import io.github.kaleb233.mcas.data.SessionState
import io.github.kaleb233.mcas.data.StoredPairing
import io.github.kaleb233.mcas.local.Decision
import io.github.kaleb233.mcas.local.JoinPreview
import io.github.kaleb233.mcas.local.LoadProgress
import io.github.kaleb233.mcas.local.SyncState
import io.github.kaleb233.mcas.local.sameAs
import io.github.kaleb233.mcas.local.sameValues
import java.time.LocalDate
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Loading the server's data onto this phone. */
data class LoadPageState(
    val progress: LoadProgress = LoadProgress(),
    val problem: Problem? = null,
    /** There is data on the phone already; it is kept as the previous state. */
    val replaces: Boolean = false,
    val cancelling: Boolean = false,
)

class LoadViewModel(private val graph: AppGraph, fetch: Fetch) : ViewModel() {
    private val _state = MutableStateFlow(LoadPageState(replaces = fetch.replaces))
    val state: StateFlow<LoadPageState> = _state.asStateFlow()

    init {
        viewModelScope.launch { fetch.progress.collect { progress -> _state.update { it.copy(progress = progress) } } }
        viewModelScope.launch { fetch.problem.collect { problem -> _state.update { it.copy(problem = problem) } } }
    }

    /** Also when the page comes back to the front: a load that broke off meanwhile goes on. */
    fun load() = graph.session.fetch()

    fun cancel() {
        _state.update { it.copy(cancelling = true) }
        graph.appScope.launch { graph.session.cancelFetch() }
    }
}

/** The page before this phone's own data is joined with the server's: what is on both sides, and the start. */
data class JoinPageState(
    /** The server that waits; null while the app starts. */
    val pairing: StoredPairing? = null,
    /** What is on both sides, that of [pairing] and no other; null until both were asked. */
    val preview: JoinPreview? = null,
    /** Why it cannot be said what is on both sides. */
    val problem: Problem? = null,
    val starting: Boolean = false,
    /** Why it did not start. */
    val startProblem: Problem.Local? = null,
    /** Nothing waits any more: the phone was disconnected, and the page has nothing left to say. */
    val over: Boolean = false,
    /** The phone is being disconnected again. */
    val ending: Boolean = false,
    /** Disconnecting at the server failed; the person may still disconnect this phone. */
    val endProblem: Problem? = null,
)

class JoinViewModel(private val graph: AppGraph) : ViewModel() {
    private val _state = MutableStateFlow(JoinPageState())
    val state: StateFlow<JoinPageState> = _state.asStateFlow()

    private var loading: Job? = null

    init {
        viewModelScope.launch {
            graph.session.state.collect { session ->
                if (session !is SessionState.Ready) return@collect
                val before = _state.value.pairing
                if (before != null && before != session.joins) loading?.cancel()
                // What is known is about one server: under the address of another it would be wrong.
                _state.update { if (session.joins == before && before != null) it else JoinPageState(session.joins, over = session.joins == null) }
            }
        }
    }

    /** Whenever the page comes to the front: both sides may have changed. What was there stays until the answer. */
    fun load() {
        val asked = (graph.session.state.value as? SessionState.Ready)?.joins ?: return
        if (_state.value.starting) return
        loading?.cancel()
        _state.update { it.copy(problem = null) }
        loading = viewModelScope.launch {
            try {
                val preview = graph.session.preview() ?: return@launch
                _state.update { if (it.pairing == asked) it.copy(preview = preview) else it }
            } catch (e: McasException) {
                _state.update { if (it.pairing == asked) it.copy(problem = e.problem) else it }
            }
        }
    }

    /** From here on both are kept in step; the sync's own page takes over. */
    fun start() {
        val current = _state.value
        val (pairing, preview) = (current.pairing ?: return) to (current.preview ?: return)
        if (current.starting || current.ending) return
        // The look at both sides would find the phone's database closed.
        loading?.cancel()
        _state.update { it.copy(starting = true, problem = null, startProblem = null) }
        graph.appScope.launch {
            val problem = graph.session.join(pairing, preview.known)
            _state.update { it.copy(starting = false, startProblem = problem) }
        }
    }

    /** Not after all: the phone is disconnected again; [force] when the server cannot be told. Too late once it has started. */
    fun drop(force: Boolean) {
        if (_state.value.starting || _state.value.ending) return
        _state.update { it.copy(ending = true, endProblem = null) }
        graph.appScope.launch {
            val problem = graph.session.dropPairing(force)
            _state.update { it.copy(ending = false, endProblem = problem) }
        }
    }
}

/** The page "Sync": where it stands, what the person has to decide, and the ways out. */
data class SyncPageState(
    val info: SyncInfo = SyncInfo(null, SyncState()),
    val online: Boolean = true,
    val status: ServerStatus? = null,
    /** The sync is being ended. */
    val ending: Boolean = false,
    /** Disconnecting at the server failed; the person may still disconnect this phone. */
    val leaveProblem: Problem? = null,
    val deleteProblem: Problem.Local? = null,
    val joinProblem: Problem.Local? = null,
)

class SyncViewModel(private val graph: AppGraph) : ViewModel() {
    private val _state = MutableStateFlow(SyncPageState())
    val state: StateFlow<SyncPageState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            graph.syncInfo.collect { info -> if (info != null) _state.update { it.copy(info = info) } }
        }
        viewModelScope.launch { graph.connectivity.online.collect { online -> _state.update { it.copy(online = online) } } }
        viewModelScope.launch { graph.fromServer(null) { it.status }.collect { status -> _state.update { it.copy(status = status) } } }
        graph.session.connection?.server?.refreshStatus()
    }

    fun syncNow() {
        val sync = graph.sync ?: return
        sync.link?.live?.retryNow()
        sync.engine.now()
    }

    /** The server's data was replaced: both are joined, differences become questions. */
    fun join() {
        _state.update { it.copy(joinProblem = null) }
        graph.appScope.launch {
            val decision = graph.sync?.engine?.startOver()
            _state.update { it.copy(joinProblem = decision.problem) }
        }
    }

    /** The server's data counts: everything is loaded again, the loading page takes over. */
    fun takeServer() {
        graph.appScope.launch { graph.session.fetchAgain() }
    }

    /** Deletes the data on this phone and works online. */
    fun onlineOnly() {
        _state.update { it.copy(ending = true, deleteProblem = null, leaveProblem = null) }
        graph.appScope.launch {
            val problem = graph.backups.leave(graph.session::onlineOnly)
            _state.update { it.copy(ending = false, deleteProblem = problem) }
        }
    }

    /** Keeps the data and disconnects; [force] when the server cannot be told. */
    fun leaveServer(force: Boolean) {
        _state.update { it.copy(ending = true, deleteProblem = null, leaveProblem = null) }
        graph.appScope.launch {
            val problem = graph.session.leaveServer(force)
            _state.update { it.copy(ending = false, leaveProblem = problem) }
        }
    }
}

private val Decision?.problem: Problem.Local? get() = (this as? Decision.Failed)?.problem

/** The page "Settle differences": every open question, and answering all of them at once. */
data class SettleState(
    /** Null until they are read. */
    val issues: List<SyncIssue>? = null,
    val catalog: CatalogDto? = null,
    /** The side the person wants for everything, until they confirm it. */
    val confirming: SyncSide? = null,
    val busy: Boolean = false,
    /** Other questions than those the person was about to decide: they have to look again. */
    val changed: Boolean = false,
    val problem: Problem.Local? = null,
) {
    /** The questions an answer for all settles; a refused entry only the person can put right. */
    val decidable: Int get() = issues.orEmpty().count { it.answers(SyncSide.PHONE).isNotEmpty() }
}

class SettleViewModel(private val graph: AppGraph) : ViewModel() {
    private val _state = MutableStateFlow(SettleState())
    val state: StateFlow<SettleState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            graph.fromSync(null) { sync -> sync.engine.state }.collect { sync ->
                if (sync?.known != true) return@collect
                _state.update { state ->
                    val outdated = state.confirming != null && state.issues?.sameAs(sync.issues) == false
                    state.copy(issues = sync.issues, confirming = state.confirming.takeUnless { outdated }, changed = state.changed || outdated)
                }
            }
        }
        viewModelScope.launch { graph.fromConnection(null) { it.catalog }.collect { catalog -> _state.update { it.copy(catalog = catalog) } } }
    }

    fun choose(side: SyncSide?) = _state.update { it.copy(confirming = side, changed = false, problem = null) }

    fun confirm() {
        val current = _state.value
        val side = current.confirming ?: return
        val engine = graph.sync?.engine ?: return
        _state.update { it.copy(confirming = null, busy = true) }
        graph.appScope.launch {
            val decision = engine.answerAll(current.issues.orEmpty(), side)
            _state.update { it.copy(busy = false, changed = decision == Decision.Outdated, problem = decision.problem) }
        }
    }
}

/** One question with both versions of the entry. */
data class SettleItemState(
    /** Null until it is read; [done] when it is settled. */
    val issue: SyncIssue? = null,
    val catalog: CatalogDto? = null,
    /** Reactions of the entry's day and the day before, for "part of reaction". */
    val episodes: List<EpisodeDto> = emptyList(),
    /** This phone as the server names it. */
    val own: String? = null,
    /** For each group of fields the side the person chose. */
    val choices: Map<String, SyncSide> = emptyMap(),
    val busy: Boolean = false,
    /** Something else is to decide than when the person opened the page: they have to look again. */
    val changed: Boolean = false,
    val problem: Problem.Local? = null,
    val done: Boolean = false,
) {
    val complete: Boolean get() = issue != null && issue.fields.all { it in choices }

    /** The question as it is [now]. A choice counts only for the values the person saw. */
    internal fun asked(now: SyncIssue): SettleItemState {
        val saw = issue ?: return copy(issue = now)
        return copy(
            issue = now,
            choices = choices.filterKeys { it in now.fields && now.sameValues(saw, it) },
            // An answer that is being carried out changes the question as well.
            changed = changed || !busy && !now.sameAs(saw),
        )
    }
}

class SettleItemViewModel(private val graph: AppGraph, private val table: String, private val id: String) : ViewModel() {
    private val _state = MutableStateFlow(SettleItemState(own = graph.session.connection?.server?.let { "device:${it.pairing.deviceId}" }))
    val state: StateFlow<SettleItemState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            graph.fromSync(null) { sync -> sync.engine.state }.collect { sync ->
                if (sync?.known != true) return@collect
                val issue = sync.issues.firstOrNull { it.table.name == table && it.id == id }
                _state.update { state ->
                    // Settled here, by an edit, or by another device: nothing is left to decide.
                    if (issue == null) state.copy(done = true) else state.asked(issue)
                }
                if (issue != null && "episodeId" in issue.table.groups) loadEpisodes(issue)
            }
        }
        viewModelScope.launch { graph.fromConnection(null) { it.catalog }.collect { catalog -> _state.update { it.copy(catalog = catalog) } } }
    }

    private suspend fun loadEpisodes(issue: SyncIssue) {
        val api = graph.session.connection?.api ?: return
        val date = (issue.phone.fields["date"] as? String)?.let(LocalDate::parse) ?: return
        val episodes = try {
            listOf(date.minusDays(1), date).flatMap { api.get(Endpoints.day, path = mapOf("date" to it.toString())).episodes }
        } catch (_: McasException) {
            return
        }
        _state.update { it.copy(episodes = episodes) }
    }

    fun choose(group: String, side: SyncSide) = _state.update { it.copy(choices = it.choices + (group to side), changed = false, problem = null) }

    fun apply() {
        val current = _state.value
        if (current.complete) answer(SyncAnswer.Fields(current.choices))
    }

    /** Runs in the app's scope: leaving the page never cuts a decision off. */
    fun answer(answer: SyncAnswer) {
        val engine = graph.sync?.engine ?: return
        val current = _state.value
        val saw = current.issue?.takeUnless { current.busy } ?: return
        _state.update { it.copy(busy = true, changed = false, problem = null) }
        graph.appScope.launch {
            val decision = engine.answer(saw, answer)
            _state.update { it.copy(busy = false, changed = decision == Decision.Outdated, problem = decision.problem) }
        }
    }
}
