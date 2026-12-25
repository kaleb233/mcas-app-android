package io.github.kaleb233.mcas.data.reminder

import com.mcas.core.api.DailyLogDto
import com.mcas.core.api.Endpoints
import com.mcas.core.api.Protocol.DailyLogFields
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.data.Connection
import io.github.kaleb233.mcas.data.LocalConnection
import io.github.kaleb233.mcas.data.Session
import io.github.kaleb233.mcas.data.SessionState
import io.github.kaleb233.mcas.data.Update
import io.github.kaleb233.mcas.local.LocalErrors
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.IOException
import java.time.LocalDate

/** What became of a value the person gave for a day. */
sealed interface Filled {
    data object Saved : Filled

    /** Not saved: the day has [level] from elsewhere, which the person had not seen. */
    data class Taken(val level: Int) : Filled

    /** The server cannot be reached; saved as soon as it can. */
    data object Waiting : Filled

    data class Failed(val problem: Problem?) : Filled
}

/** Tries again to save what waits, as soon as there is a network; WorkManager on the phone, a fake in tests. */
interface EnergyRetry {
    fun schedule()
}

/**
 * The energy, the one value every day should have: from the card on top of Today and from the reminder. It fills what is
 * empty and replaces only what the person saw there, so a value from elsewhere is never lost. An answer the paired
 * server cannot take right now is kept until it can – in client mode the only entry that works without a connection.
 */
class DailyEnergy(
    private val session: Session,
    private val store: ReminderStore,
    private val retry: EnergyRetry,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val sending = Mutex()

    /** Days whose value still has to be saved, with that value. */
    val waiting: Flow<Map<LocalDate, Int?>> = store.state.map { state -> state.waiting.associate { LocalDate.parse(it.day) to it.level } }.distinctUntilChanged()

    /** The latest day with a value, as far as the phone knows without asking. */
    suspend fun filled(): LocalDate? = store.state.first().filled

    /** The app has read or saved the value of [day]. */
    suspend fun known(day: LocalDate, level: Int?) {
        val filled = filled()
        if (level != null && (filled == null || filled < day)) store.update { it.copy(filled = day) }
        if (level == null && filled == day) store.update { it.copy(filled = null) }
    }

    /**
     * Saves [level] for [day], given [at] this time by someone who saw [seen] there (null: no value). Null as [level]
     * takes the value back.
     */
    suspend fun fill(day: LocalDate, level: Int?, seen: Int?, at: Long = clock()): Filled = try {
        val answer = keep(day, level, seen, at)
        val filled = withTimeoutOrNull(SEND_MS) { sending.withLock { send(answer) } } ?: Filled.Waiting
        if (filled == Filled.Waiting) retry.schedule()
        filled
    } catch (e: IOException) {
        // The phone's storage is full or failing.
        Filled.Failed(LocalErrors.problemOf(e))
    }

    /** Saves what waits; false as long as something still has to. */
    suspend fun deliver(): Boolean = sending.withLock { store.state.first().waiting.all { send(it) != Filled.Waiting } }

    /** Nothing is set up any more: what waited has nowhere to go. */
    suspend fun forget() {
        if (store.state.first().let { it.waiting.isNotEmpty() || it.filled != null }) store.update { it.copy(waiting = emptyList(), filled = null) }
    }

    /**
     * Whether [day] has no value, as far as can be told in a moment. Without an answer from the server it counts as
     * missing: better asked once too often. False where an answer could not be saved anyway; the app itself says why.
     */
    suspend fun missing(day: LocalDate): Boolean {
        if (store.state.first().waiting.any { it.day == day.toString() }) return false
        val connection = (ready() as? SessionState.Ready)?.connection ?: return false
        try {
            if (connection.api.energyNow(day) != null) return false
        } catch (e: McasException) {
            return mayPass(e.problem)
        }
        // Entered in the web app, and the phone has not heard of it yet.
        val server = (connection as? LocalConnection)?.sync?.link?.api ?: return true
        return try {
            server.energyNow(day) == null
        } catch (e: McasException) {
            true
        }
    }

    /** First of all kept: Android may stop the app before the server has answered. */
    private suspend fun keep(day: LocalDate, level: Int?, seen: Int?, at: Long): EnergyAnswer {
        lateinit var answer: EnergyAnswer
        store.update { state ->
            val before = state.waiting.find { it.day == day.toString() }
            // The one before may have reached the server or not; what it could replace, this one can as well.
            val over = listOfNotNull(seen) + before?.takeIf { it.level == seen }?.over.orEmpty()
            answer = EnergyAnswer(day.toString(), level, over.distinct(), at)
            state.copy(waiting = state.waiting - setOfNotNull(before) + answer)
        }
        return answer
    }

    private suspend fun send(answer: EnergyAnswer): Filled {
        val state = ready()
        val connection = (state as? SessionState.Ready)?.connection
        val filled = when {
            connection != null -> try {
                save(connection.api, answer)
            } catch (e: McasException) {
                if (mayPass(e.problem)) Filled.Waiting else Filled.Failed(e.problem)
            }
            // The data is on its way to this phone: when it is here.
            state is SessionState.Fetching -> Filled.Waiting
            else -> Filled.Failed((state as? SessionState.Unavailable)?.problem)
        }
        if (filled != Filled.Waiting) {
            store.update { it.copy(waiting = it.waiting - answer) }
            if (connection != null && filled !is Filled.Failed) settled(connection, answer, filled)
        }
        return filled
    }

    private suspend fun save(api: McasApi, answer: EnergyAnswer): Filled {
        val path = mapOf("date" to answer.day)
        val log = api.get(Endpoints.day, path).dailyLog
        val there = log?.energyLevel
        if (there == answer.level) return Filled.Saved
        if (there != null && there !in answer.over) return Filled.Taken(there)
        api.call(
            Endpoints.patchDailyLog, JsonObject(mapOf(DailyLogFields.ENERGY_LEVEL to JsonPrimitive(answer.level))), path,
            query = mapOf("baseRev" to "${log?.rev ?: 0}"), editedAt = answer.at,
        )
        return Filled.Saved
    }

    /** The screens that show the day load it again. */
    private suspend fun settled(connection: Connection, answer: EnergyAnswer, filled: Filled) {
        known(LocalDate.parse(answer.day), if (filled is Filled.Taken) filled.level else answer.level)
        connection.changed(Update.Tables(setOf(DAILY_LOGS)))
    }

    /** Android may have started the app just for this: waits until it knows its mode. */
    private suspend fun ready(): SessionState = session.state.first { it != SessionState.Loading }

    private suspend fun McasApi.energyNow(day: LocalDate): Int? =
        withTimeoutOrNull(ASK_MS) { get(Endpoints.day, mapOf("date" to day.toString())).dailyLog.let { it: DailyLogDto? -> it?.energyLevel } }

    companion object {
        private const val DAILY_LOGS = "daily_logs"

        /** How long a tap waits for the server; Android gives an app that works in the background about ten seconds. */
        const val SEND_MS = 7_000L
        const val ASK_MS = 5_000L

        /** Whether the same may work later: the server did not answer, or not as itself. */
        private fun mayPass(problem: Problem): Boolean = when (problem) {
            is Problem.Server -> problem.status >= 500
            is Problem.Local, is Problem.Incompatible, is Problem.Unreadable, Problem.NeedsSetup -> false
            else -> true
        }
    }
}
