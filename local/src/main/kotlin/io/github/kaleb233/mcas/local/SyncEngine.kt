package io.github.kaleb233.mcas.local

import com.mcas.core.api.Endpoints
import com.mcas.core.api.SyncPageDto
import com.mcas.core.merge.FieldValues
import com.mcas.core.service.TrialService
import com.mcas.core.store.RowStore
import com.mcas.core.store.queryOne
import com.mcas.core.sync.PhoneSync
import com.mcas.core.sync.SyncAnswer
import com.mcas.core.sync.SyncContent
import com.mcas.core.sync.SyncIssue
import com.mcas.core.sync.SyncQuestion
import com.mcas.core.sync.SyncSide
import com.mcas.core.sync.SyncTables
import com.mcas.core.sync.run
import io.github.kaleb233.mcas.client.Compatibility
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.get
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where the sync of the phone's database stands. */
data class SyncState(
    /** False until the rest was read from the database once. */
    val known: Boolean = false,
    /** Changes are being exchanged right now. */
    val running: Boolean = false,
    /** While it runs: how many of the server's entries are still to come. */
    val toLoad: Int = 0,
    /** When everything was last loaded and sent, apart from what waits for an answer (epoch ms); null if never. */
    val lastSuccess: Long? = null,
    /** Changes waiting to be sent, and when the oldest of them was made. */
    val pending: Int = 0,
    val pendingSince: Long? = null,
    /** What the person has to decide, the oldest first. */
    val issues: List<SyncIssue> = emptyList(),
    /** Why the last run stopped; null once one came through. */
    val problem: Problem? = null,
)

/** What became of something the person decided. */
sealed interface Decision {
    /** Carried out; it goes to the server next. */
    data object Done : Decision

    /** Not carried out: what they saw has changed in the meantime, so they have to look again. */
    data object Outdated : Decision

    /** Not carried out: the phone's database failed. */
    data class Failed(val problem: Problem.Local) : Decision
}

/**
 * Keeps the phone's database in step with the server while the app is in use (ADR 0022); the rules are core's
 * ([PhoneSync]), this decides when. One run at a time: when the app is opened, a second after something was saved,
 * when the server has news or answers again, and once more when the person leaves the app. After a failure it tries
 * again with growing pauses. Where only the person can go on (another server's data, a revoked pairing, a server that
 * is too old), it stops until they open the app again or ask for a run.
 *
 * Without [api] the pairing is lost: nothing runs, but the state still says what waits. Belongs to one thread, the
 * dispatcher of [scope]; the database and the network work on [io].
 */
class SyncEngine(
    private val database: LocalDatabase,
    private val api: McasApi?,
    private val scope: CoroutineScope,
    clock: () -> Long = System::currentTimeMillis,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    zone: () -> ZoneId = ZoneId::systemDefault,
    private val retryMs: List<Long> = listOf(30_000, 60_000, 120_000, 300_000),
) {
    private val store = RowStore(clock, database)

    /**
     * The phone's half of the sync; [LocalApi] asks it where an edit meets a change of the server. What it hears of a severe
     * reaction may hold a trial back that was planned here.
     */
    val phone = PhoneSync(database.forSync, store) { TrialService.holdBack(it, store, zone()) }

    private val _state = MutableStateFlow(SyncState())
    val state: StateFlow<SyncState> = _state.asStateFlow()

    /** The app is in use: only then something runs without the person having changed anything. */
    private var inUse = false
    private var paused = false
    private var running: Job? = null
    private var again = false
    private var timer: Job? = null
    private var retry: Job? = null
    private var failures = 0

    init {
        scope.launch { database.committed.collect { commit -> if (!commit.bySync) soon() } }
        scope.launch { refresh() }
    }

    /** The app was opened. */
    fun start() {
        inUse = true
        now()
    }

    /** The app was left: what waits goes out once more, after that nothing runs any more. */
    fun stop() {
        inUse = false
        retry?.cancel()
        if (timer?.isActive == true || state.value.pending > 0) now()
    }

    /** The network is back. Android also tells an app nobody looks at. */
    fun retry() {
        if (inUse) now()
    }

    /**
     * The data is about to be replaced: stops at once, also in the middle of a run (it can end anywhere, ADR 0022), and
     * starts none until [resume]. A run in between would put a page for the old data into the new.
     */
    suspend fun pause() {
        paused = true
        timer?.cancel()
        retry?.cancel()
        running?.cancelAndJoin()
        _state.update { it.copy(running = false, toLoad = 0) }
    }

    /** The data can be used again. If it is [other] data than before, what had stopped the sync no longer counts. */
    fun resume(other: Boolean) {
        paused = false
        if (other) _state.update { it.copy(problem = null) }
        if (inUse) now() else scope.launch { refresh() }
    }

    /** Runs at once, or once more after the run that is going on; the job ends when that is done. */
    fun now(): Job {
        if (paused) return Job().also { it.complete() }
        timer?.cancel()
        retry?.cancel()
        running?.takeIf { it.isActive }?.let {
            again = true
            return it
        }
        return scope.launch {
            do {
                again = false
                sync()
            } while (again)
        }.also { running = it }
    }

    /** Something was saved or announced: runs in a second, together with what else happens until then. */
    fun soon() {
        if (paused || timer?.isActive == true) return
        timer = scope.launch {
            delay(BUNDLE_MS)
            timer = null
            if (api == null || state.value.problem?.let(::needsPerson) == true) refresh() else now()
        }
    }

    /**
     * Carries out what the person decided about the question they [saw] and sends it. A run may be taking over a newer
     * version from the server at this moment; an answer never counts for something they have not seen.
     */
    suspend fun answer(saw: SyncIssue, answer: SyncAnswer): Decision = decide(
        { phone.issues().any { it.sameAs(saw) } },
        { phone.answer(saw.table.name, saw.id, answer) },
    )

    /** Settles every question in favour of [side], if they are still those the person [saw]; refused rows stay. */
    suspend fun answerAll(saw: List<SyncIssue>, side: SyncSide): Decision = decide({ phone.issues().sameAs(saw) }, { phone.answerAll(side) })

    /** Whether the server may know the row [id] of [table]: it came from there, or was on its way there, with or without an answer. */
    suspend fun mayKnow(table: String, id: String): Boolean {
        var known = true
        attempt { known = withContext(io) { database.read { sql -> sql.queryOne("SELECT 1 FROM sync_rows WHERE tbl = ? AND rowId = ?", table, id) { true } ?: false } } }
        return known
    }

    /** Whether the server has the row [id] of [table] just as it is on the phone, and nothing of it is on its way. */
    suspend fun inStep(table: String, id: String): Boolean {
        var same = false
        val name = checkNotNull(SyncTables.byName(table)).name
        attempt {
            same = withContext(io) {
                database.read { sql ->
                    sql.queryOne("SELECT 1 FROM sync_rows s JOIN $name t ON t.id = s.rowId WHERE s.tbl = ? AND t.id = ? AND s.base IS NOT NULL AND s.sent IS NULL AND s.localRev = t.rev", name, id) { true }
                } ?: false
            }
        }
        return same
    }

    /** The server's data was replaced and the person wants to join it with the phone's: everything is compared anew. */
    suspend fun startOver(): Decision = decide({ true }, { phone.startOver() })

    private suspend fun decide(asSeen: () -> Boolean, change: () -> Unit): Decision {
        val decision = try {
            withContext(io) {
                database.alone {
                    if (asSeen()) {
                        change()
                        Decision.Done
                    } else {
                        Decision.Outdated
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return Decision.Failed(LocalErrors.problemOf(e))
        }
        refresh()
        if (decision == Decision.Done) now()
        return decision
    }

    private suspend fun sync() {
        val api = api ?: return refresh()
        _state.update { it.copy(running = true) }
        var complete = true
        val problem = attempt {
            complete = withContext(io) {
                phone.run(
                    changes = { position ->
                        // After each message, so the first sync of much data can be watched.
                        val left = phone.pending().count
                        _state.update { it.copy(pending = left) }
                        api.syncChanges(position)
                    },
                    push = { api.call(Endpoints.syncPush, it).value },
                    loaded = { left -> _state.update { it.copy(toLoad = left) } },
                )
            }
        }?.let { explain(api, it) }
        refresh { it.copy(running = false, toLoad = 0, problem = problem) }
        when {
            problem == null -> {
                failures = 0
                // Others kept changing the same rows; it goes on in a moment.
                if (!complete) soon()
            }
            inUse && !needsPerson(problem) -> {
                val pause = retryMs[failures.coerceAtMost(retryMs.lastIndex)]
                failures++
                retry = scope.launch {
                    delay(pause)
                    now()
                }
            }
        }
    }

    /**
     * A server without the sync's endpoints, or one that does not know all of this app's tables, is too old: the app was
     * updated first, or an older version of the server was installed again.
     */
    private suspend fun explain(api: McasApi, problem: Problem): Problem {
        val unknown = problem is Problem.NotMcas && problem.status == 404 || problem is Problem.Server && problem.status in setOf(400, 404)
        if (!unknown) return problem
        var tooOld: Problem? = null
        attempt { tooOld = Compatibility.problem(api.get(Endpoints.info), sync = true) }
        return tooOld ?: problem
    }

    /** Reads from the database what the screens show, and adds what [also] says about a run that ended. */
    private suspend fun refresh(also: (SyncState) -> SyncState = { it }) {
        var read: (SyncState) -> SyncState = { it }
        val failure = attempt {
            read = withContext(io) {
                val (pending, issues, last) = Triple(phone.pending(), phone.issues(), phone.lastSuccess());
                { it.copy(known = true, lastSuccess = last, pending = pending.count, pendingSince = pending.since, issues = issues) }
            }
        }
        _state.update { state -> also(read(state)).let { if (failure == null) it else it.copy(problem = failure) } }
    }

    /** Runs [block]; what it failed with, or null. */
    private suspend fun attempt(block: suspend () -> Unit): Problem? = try {
        block()
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // Closed meanwhile (the mode was changed): nobody waits for this any more.
        currentCoroutineContext().ensureActive()
        (e as? McasException)?.problem ?: LocalErrors.problemOf(e)
    }

    companion object {
        /** How long changes are collected before they go out together. */
        const val BUNDLE_MS = 1_000L

        /** Whether trying again by itself is pointless: the person has to do something first. */
        fun needsPerson(problem: Problem): Boolean =
            problem is Problem.Server && (problem.dataReplaced || problem.pairingInvalid) || problem is Problem.Incompatible || problem == Problem.NeedsSetup
    }
}

/**
 * Whether this is still the question the person saw as [other]: about the same entry, with the same values to choose
 * from – or, where it is about the entry as a whole, with the same entry on both sides. A refused entry has nothing to
 * choose from.
 */
fun SyncIssue.sameAs(other: SyncIssue): Boolean {
    if (table.name != other.table.name || id != other.id || question != other.question || fields != other.fields) return false
    return when (question) {
        null -> fields.all { sameValues(other, it) }
        SyncQuestion.REJECTED -> true
        else -> phone.sameAs(other.phone) && server.sameAs(other.server)
    }
}

/** Whether both sides still have the values for the [group] of fields that they had in [other]. */
fun SyncIssue.sameValues(other: SyncIssue, group: String): Boolean = table.groups.getValue(group).all { field ->
    FieldValues.same(phone.fields[field], other.phone.fields[field]) && FieldValues.same(server?.fields?.get(field), other.server?.fields?.get(field))
}

fun List<SyncIssue>.sameAs(others: List<SyncIssue>): Boolean = size == others.size && zip(others).all { (issue, other) -> issue.sameAs(other) }

private fun SyncContent?.sameAs(other: SyncContent?): Boolean = if (this == null || other == null) this === other else sameAs(other)

/** The page of the server's changes at [position], for the tables this version of the app keeps; [limit] rows, or as many as the server sees fit. */
internal suspend fun McasApi.syncChanges(position: PhoneSync.Position, limit: Int? = null): SyncPageDto = get(
    Endpoints.syncChanges,
    query = mapOf("since" to position.since.toString(), "mark" to position.mark, "tables" to SyncTables.all.joinToString(",") { it.name }, "limit" to limit?.toString()),
)
