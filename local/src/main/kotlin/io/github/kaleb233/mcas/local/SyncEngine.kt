package io.github.kaleb233.mcas.local

import com.mcas.core.api.Endpoints
import com.mcas.core.api.SyncPageDto
import com.mcas.core.store.RowStore
import com.mcas.core.sync.PhoneSync
import com.mcas.core.sync.SyncAnswer
import com.mcas.core.sync.SyncIssue
import com.mcas.core.sync.SyncSide
import com.mcas.core.sync.SyncTables
import com.mcas.core.sync.run
import io.github.kaleb233.mcas.client.Compatibility
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.get
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
    /** Changes are being exchanged right now. */
    val running: Boolean = false,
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
    private val retryMs: List<Long> = listOf(30_000, 60_000, 120_000, 300_000),
) {
    /** The phone's half of the sync; [LocalApi] asks it where an edit meets a change of the server. */
    val phone = PhoneSync(database.forSync, RowStore(clock, database))

    private val _state = MutableStateFlow(SyncState())
    val state: StateFlow<SyncState> = _state.asStateFlow()

    /** The app is in use: only then a failed run is tried again by itself. */
    private var inUse = false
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

    /** Runs at once, or once more after the run that is going on; the job ends when that is done. */
    fun now(): Job {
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
        if (timer?.isActive == true) return
        timer = scope.launch {
            delay(BUNDLE_MS)
            timer = null
            if (api == null || state.value.problem?.let(::needsPerson) == true) refresh() else now()
        }
    }

    /** Carries out what the person decided about a row and sends it. */
    suspend fun answer(table: String, id: String, answer: SyncAnswer): Problem.Local? = decide { phone.answer(table, id, answer) }

    /** Settles every question in favour of [side]; refused rows stay. */
    suspend fun answerAll(side: SyncSide): Problem.Local? = decide { phone.answerAll(side) }

    /** The server's data was replaced and the person wants to join it with the phone's: everything is compared anew. */
    suspend fun startOver(): Problem.Local? = decide { phone.startOver() }

    private suspend fun decide(change: () -> Unit): Problem.Local? = try {
        withContext(io) { change() }
        refresh()
        now()
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        LocalErrors.problemOf(e)
    }

    private suspend fun sync() {
        val api = api ?: return refresh()
        _state.update { it.copy(running = true) }
        var complete = true
        val problem = attempt {
            complete = withContext(io) { phone.run(changes = { api.syncChanges(it) }, push = { api.call(Endpoints.syncPush, it).value }) }
        }?.let { explain(api, it) }
        refresh(problem)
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

    /** A server without the sync's endpoints is too old (an older version was installed again). */
    private suspend fun explain(api: McasApi, problem: Problem): Problem {
        val missing = problem is Problem.NotMcas && problem.status == 404 || problem is Problem.Server && problem.status == 404
        if (!missing) return problem
        var tooOld: Problem? = null
        attempt { tooOld = Compatibility.problem(api.get(Endpoints.info), sync = true) }
        return tooOld ?: problem
    }

    /** Reads from the database what the screens show. */
    private suspend fun refresh(problem: Problem? = state.value.problem) {
        var next = state.value.copy(problem = problem)
        val failure = attempt {
            next = withContext(io) {
                val pending = phone.pending()
                SyncState(lastSuccess = phone.lastSuccess(), pending = pending.count, pendingSince = pending.since, issues = phone.issues(), problem = problem)
            }
        }
        _state.value = next.copy(running = false, problem = failure ?: next.problem)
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

/** The page of the server's changes at [position], for the tables this version of the app keeps. */
internal suspend fun McasApi.syncChanges(position: PhoneSync.Position): SyncPageDto = get(
    Endpoints.syncChanges,
    query = mapOf("since" to position.since.toString(), "mark" to position.mark, "tables" to SyncTables.all.joinToString(",") { it.name }),
)
