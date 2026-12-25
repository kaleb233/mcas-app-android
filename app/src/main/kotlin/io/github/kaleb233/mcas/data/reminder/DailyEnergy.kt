package io.github.kaleb233.mcas.data.reminder

import com.mcas.core.api.DayDetailDto
import com.mcas.core.api.Endpoints
import com.mcas.core.api.Protocol.DailyLogFields
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.data.Connection
import io.github.kaleb233.mcas.data.Session
import io.github.kaleb233.mcas.data.Update
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDate

/**
 * The energy, the one value every day should have: from the card on top of Today and from the reminder. It fills what is
 * empty and replaces only what the person saw there, so a value from elsewhere is never lost ([Outbox]).
 */
class DailyEnergy(
    private val session: Session,
    private val store: ReminderStore,
    retry: AnswerRetry,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val outbox = Outbox(session, store, retry, Kind())

    /** Days whose value still has to be saved, with that value. */
    val waiting: Flow<Map<LocalDate, Int?>> = store.state.map { state -> state.waiting.associate { LocalDate.parse(it.day) to it.level } }.distinctUntilChanged()

    /** What became of the last value given for each day. */
    val outcomes: StateFlow<Map<LocalDate, Filled<Int>>> get() = outbox.outcomes

    /** The day as [fill] has just read it, in client mode. */
    @Volatile
    private var read: DayDetailDto? = null

    /** What there is to see of [day] without asking a slow server once more, right after [fill]; null if nothing. */
    fun justRead(day: LocalDate): Look.Days? = read?.takeIf { it.date == day.toString() }?.let { Look.Days(listOf(it)) }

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
    suspend fun fill(day: LocalDate, level: Int?, seen: Int?, at: Long = clock()): Filled<Int> = outbox.give(day) { before ->
        // The one before may have reached the server or not; what it could replace, this one can as well.
        val over = listOfNotNull(seen) + before?.takeIf { it.level == seen }?.over.orEmpty()
        EnergyAnswer(day.toString(), level, over.distinct(), at)
    }

    /** Saves what waits; false as long as something still has to. */
    suspend fun deliver(): Boolean = outbox.deliver()

    /** Whether [day] has no value, as far as [look] can tell. */
    suspend fun missing(day: LocalDate, look: Look? = null): Boolean {
        if (store.state.first().waiting.any { it.day == day.toString() }) return false
        return when (val found = look ?: session.look(day)) {
            is Look.Days -> found.days.all { it.dailyLog?.energyLevel == null }
            Look.Unreachable -> true
            Look.Nowhere -> false
        }
    }

    private inner class Kind : AnswerKind<EnergyAnswer, Int> {
        override fun waiting(state: ReminderState) = state.waiting

        override fun with(state: ReminderState, waiting: List<EnergyAnswer>) = state.copy(waiting = waiting)

        override suspend fun save(api: McasApi, answer: EnergyAnswer): Filled<Int> {
            val path = mapOf("date" to answer.day)
            val day = api.get(Endpoints.day, path)
            if (session.isClient) read = day
            val log = day.dailyLog
            val there = log?.energyLevel
            if (there == answer.level) return Filled.Saved
            if (there != null && there !in answer.over) return Filled.Taken(there)
            api.call(
                Endpoints.patchDailyLog, JsonObject(mapOf(DailyLogFields.ENERGY_LEVEL to JsonPrimitive(answer.level))), path,
                query = mapOf("baseRev" to "${log?.rev ?: 0}"), editedAt = answer.at,
            )
            return Filled.Saved
        }

        override suspend fun settled(connection: Connection, answer: EnergyAnswer, filled: Filled<Int>) {
            known(LocalDate.parse(answer.day), if (filled is Filled.Taken) filled.value else answer.level)
            connection.changed(Update.Tables(setOf(DAILY_LOGS)))
        }
    }

    internal companion object {
        const val DAILY_LOGS = "daily_logs"
    }
}
