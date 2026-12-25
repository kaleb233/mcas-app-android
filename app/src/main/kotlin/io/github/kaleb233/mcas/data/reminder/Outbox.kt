package io.github.kaleb233.mcas.data.reminder

import com.mcas.core.api.DayDetailDto
import com.mcas.core.api.Endpoints
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.data.Connection
import io.github.kaleb233.mcas.data.LocalConnection
import io.github.kaleb233.mcas.data.RemoteConnection
import io.github.kaleb233.mcas.data.Session
import io.github.kaleb233.mcas.data.SessionState
import io.github.kaleb233.mcas.local.LocalErrors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.time.LocalDate

/** What became of something the person said about a day. */
sealed interface Filled<out T> {
    data object Saved : Filled<Nothing>

    /** Not saved, or only in part: the day has [value] from elsewhere, which the person had not seen. */
    data class Taken<T>(val value: T) : Filled<T>

    /** The server cannot be reached; saved as soon as it can. */
    data object Waiting : Filled<Nothing>

    data class Failed(val problem: Problem?) : Filled<Nothing>
}

/** Tries again to save what waits, as soon as there is a network; WorkManager on the phone, a fake in tests. */
interface AnswerRetry {
    fun schedule()
}

/** Something the person said about [day] that is not saved yet. */
interface DayAnswer {
    val day: String
}

/** The answers of one kind that wait, and how they are saved. */
internal interface AnswerKind<A : DayAnswer, T> {
    fun waiting(state: ReminderState): List<A>

    fun with(state: ReminderState, waiting: List<A>): ReminderState

    /** Fills what is empty and replaces only what the person saw. */
    suspend fun save(api: McasApi, answer: A): Filled<T>

    /** It has a place now, or its place was taken: the screens that show the day load it again. */
    suspend fun settled(connection: Connection, answer: A, filled: Filled<T>)
}

/**
 * The way of an answer to where the data lives. First of all it is kept, because Android may stop the app before the
 * server has answered; one the paired server cannot take right now stays until it can. In client mode this is the only
 * thing that can be entered without a connection.
 */
internal class Outbox<A : DayAnswer, T>(
    private val session: Session,
    private val store: ReminderStore,
    private val retry: AnswerRetry,
    private val kind: AnswerKind<A, T>,
) {
    private val sending = Mutex()
    private val _outcomes = MutableStateFlow<Map<LocalDate, Filled<T>>>(emptyMap())

    /**
     * What became of the last answer to each day since the app was started. It is known before the answer stops waiting, so
     * a screen that showed it as waiting never has to guess.
     */
    val outcomes: StateFlow<Map<LocalDate, Filled<T>>> = _outcomes.asStateFlow()

    /** Keeps the answer that [make] forms from the one still waiting for the same day (null: none), and sends it. */
    suspend fun give(day: LocalDate, make: (A?) -> A): Filled<T> = try {
        val answer = keep(day, make)
        val filled = withTimeoutOrNull(SEND_MS) { sending.withLock { send(answer) } } ?: Filled.Waiting
        if (filled == Filled.Waiting) retry.schedule()
        filled
    } catch (e: IOException) {
        // The phone's storage is full or failing.
        Filled.Failed(LocalErrors.problemOf(e))
    }

    /** Saves what waits; false as long as something still has to. */
    suspend fun deliver(): Boolean = sending.withLock { kind.waiting(store.state.first()).all { send(it) != Filled.Waiting } }

    private suspend fun keep(day: LocalDate, make: (A?) -> A): A {
        lateinit var answer: A
        _outcomes.update { it - day }
        store.update { state ->
            val waiting = kind.waiting(state)
            val before = waiting.find { it.day == day.toString() }
            answer = make(before)
            kind.with(state, waiting - setOfNotNull(before) + answer)
        }
        return answer
    }

    private suspend fun send(answer: A): Filled<T> {
        val state = session.ready()
        val connection = (state as? SessionState.Ready)?.connection
        val filled = when {
            connection != null -> try {
                kind.save(connection.api, answer)
            } catch (e: McasException) {
                if (mayPass(e.problem)) Filled.Waiting else Filled.Failed(e.problem)
            }
            // The data is on its way to this phone: when it is here.
            state is SessionState.Fetching -> Filled.Waiting
            else -> Filled.Failed((state as? SessionState.Unavailable)?.problem)
        }
        if (filled != Filled.Waiting) {
            _outcomes.update { it + (LocalDate.parse(answer.day) to filled) }
            store.update { kind.with(it, kind.waiting(it) - answer) }
            if (connection != null && filled !is Filled.Failed) kind.settled(connection, answer, filled)
        }
        return filled
    }

    companion object {
        /** How long a tap waits for the server; Android gives an app that works in the background about ten seconds. */
        const val SEND_MS = 7_000L
    }
}

/** What can be told in a moment about a day. */
sealed interface Look {
    /** As stored on the phone, and with sync also at the server, where the web app may have been faster. */
    data class Days(val days: List<DayDetailDto>) : Look

    /** The server does not answer: better asked once too often. */
    data object Unreachable : Look

    /** An answer could not be saved anyway; the app itself says why. */
    data object Nowhere : Look
}

/** Looks at what is stored for [day]. */
suspend fun Session.look(day: LocalDate): Look {
    val connection = (ready() as? SessionState.Ready)?.connection ?: return Look.Nowhere
    val here = try {
        connection.api.dayNow(day) ?: return Look.Unreachable
    } catch (e: McasException) {
        return if (mayPass(e.problem)) Look.Unreachable else Look.Nowhere
    }
    val server = (connection as? LocalConnection)?.sync?.link?.api
    val there = try {
        server?.dayNow(day)
    } catch (e: McasException) {
        null
    }
    return Look.Days(listOfNotNull(here, there))
}

/** Android may have started the app just for this: waits until it knows its mode. */
internal suspend fun Session.ready(): SessionState = state.first { it != SessionState.Loading }

/** Whether every answer goes straight to the paired server. */
internal val Session.isClient: Boolean get() = connection is RemoteConnection

private suspend fun McasApi.dayNow(day: LocalDate): DayDetailDto? =
    withTimeoutOrNull(LOOK_MS) { get(Endpoints.day, mapOf("date" to day.toString())) }

/** How long to wait for the server before going on with what the phone knows. */
internal const val LOOK_MS = 5_000L

/** Whether the same may work later: the server did not answer, or not as itself. */
internal fun mayPass(problem: Problem): Boolean = when (problem) {
    is Problem.Server -> problem.status >= 500
    is Problem.Local, is Problem.Incompatible, is Problem.Unreadable, Problem.NeedsSetup -> false
    else -> true
}
