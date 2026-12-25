package io.github.kaleb233.mcas.data.reminder

import com.mcas.core.Ids
import com.mcas.core.api.DailyLogDto
import com.mcas.core.api.DayDetailDto
import com.mcas.core.api.DayUsualMealDto
import com.mcas.core.api.Endpoints
import com.mcas.core.api.ErrorCodes
import com.mcas.core.api.EveningDto
import com.mcas.core.api.EveningInput
import com.mcas.core.api.Protocol.DailyLogFields
import com.mcas.core.api.SeenUsualMealInput
import com.mcas.core.api.UsualMealDto
import io.github.kaleb233.mcas.client.Compatibility
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.data.Connection
import io.github.kaleb233.mcas.data.LocalConnection
import io.github.kaleb233.mcas.data.Session
import io.github.kaleb233.mcas.data.SessionState
import io.github.kaleb233.mcas.data.Update
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

/** How a day compares with the person's usual ones (ADR 0024): -1 less or better, 0 as usual, 1 more or worse; null: not said. */
@Serializable
data class Ratings(val thirst: Int? = null, val night: Int? = null, val complaints: Int? = null) {
    val answered: Boolean get() = thirst != null && night != null && complaints != null

    /** What this does not say is as in [other]. */
    fun or(other: Ratings) = Ratings(thirst ?: other.thirst, night ?: other.night, complaints ?: other.complaints)

    /** "Everything else as usual": what was said already stays. */
    fun elseAsUsual() = or(ALL_AS_USUAL)

    companion object {
        const val AS_USUAL = 0
        private val ALL_AS_USUAL = Ratings(AS_USUAL, AS_USUAL, AS_USUAL)

        fun of(log: DailyLogDto?) = Ratings(log?.thirst, log?.nightRating, log?.complaints)
    }
}

/** A usual meal as far as the reminder needs it, in the version [rev]. */
@Serializable
data class KnownMeal(val id: String, val name: String, val time: String, val rev: Long) {
    /** How an answer names it: what is changed in it later does not change what was eaten. */
    val seen: SeenUsualMealInput get() = SeenUsualMealInput(id, rev)

    companion object {
        fun of(meal: UsualMealDto) = KnownMeal(meal.id, meal.name, meal.time, meal.rev)
    }
}

/** The question "everything else as usual?" for a day, and the usual [meals] that "yes" enters. */
data class EveningQuestion(val meals: List<KnownMeal>)

/**
 * The evening answer (ADR 0024): whether the day was like most, apart from its energy, and which usual meals the person
 * had. Like the energy it never replaces what they have not seen, and waits for the server when it has to ([Outbox]). It
 * counts as a whole, meals included, or not at all: half of one and half of another is what nobody said.
 */
class DailyEvening(
    private val session: Session,
    private val store: ReminderStore,
    retry: AnswerRetry,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    private val outbox = Outbox(session, store, retry, Kind())

    /** The answers that still have to be saved, by day. */
    val waiting: Flow<Map<LocalDate, EveningAnswer>> = store.state.map { state -> state.evenings.associateBy { LocalDate.parse(it.day) } }.distinctUntilChanged()

    /** What became of the last answer to each day. */
    val outcomes: StateFlow<Map<LocalDate, Filled<Ratings>>> get() = outbox.outcomes

    /** Of the last answer saved for each day, the usual meals that did not get an entry: taken out of the day before, for example. */
    private val leftOut = ConcurrentHashMap<LocalDate, Set<String>>()

    /** Whether there is a place for the answer: always on the phone itself, at a server only from [Compatibility.EVENING_REVISION] on. */
    val possible: Flow<Boolean> = combine(session.state, store.state) { session, state -> session.hasPlace(state) }.distinctUntilChanged()

    private fun SessionState.hasPlace(state: ReminderState): Boolean =
        (this as? SessionState.Ready)?.connection?.let { it is LocalConnection || (state.serverRevision ?: 0) >= Compatibility.EVENING_REVISION } == true

    /** The paired server said which version it is. Kept, so the reminder knows without asking first. */
    suspend fun serverIs(revision: Int) {
        if (store.state.first().serverRevision != revision) store.update { it.copy(serverRevision = revision) }
    }

    /** The app has read a day: what it says is there for a reminder without a connection. */
    suspend fun known(day: DayDetailDto) {
        val meals = day.usualMeals.map { KnownMeal.of(it.meal) }
        if (store.state.first().usualMeals != meals) store.update { it.copy(usualMeals = meals) }
        known(LocalDate.parse(day.date), Ratings.of(day.dailyLog).answered)
    }

    private suspend fun known(day: LocalDate, answered: Boolean) {
        val latest = store.state.first().answered
        if (answered && (latest == null || latest < day)) store.update { it.copy(answered = day) }
        if (!answered && latest == day) store.update { it.copy(answered = null) }
    }

    /** The person's usual meals as last seen: all there is to go by without a connection. */
    suspend fun meals(): List<KnownMeal> = store.state.first().usualMeals

    /**
     * Saves [ratings] for [day] and enters the usual [meals], given [at] this time by someone who saw [seen] there. What
     * has an entry already, or was taken out of the day, is left as it is.
     */
    suspend fun answer(day: LocalDate, ratings: Ratings, meals: List<SeenUsualMealInput>, seen: Ratings, at: Long = clock()): Filled<Ratings> {
        require(ratings.answered) { "an answer says all three" }
        return outbox.give(day) { before ->
            // Whoever saw the answer that still waits changes it as a whole. Otherwise its usual meals were eaten all the same.
            val changed = before?.takeIf { it.ratings == seen }
            val eaten = if (changed != null) meals else (before?.meals.orEmpty() + meals).associateBy { it.id }.values.toList()
            EveningAnswer(day.toString(), ratings, eaten, (listOf(seen) + changed?.over.orEmpty()).distinct(), at)
        }
    }

    /** Those of the usual [meals] that are in the journal of [day] since its last answer was saved. */
    fun entered(day: LocalDate, meals: List<KnownMeal>): List<KnownMeal> = meals.filter { it.id !in leftOut[day].orEmpty() }

    /** Takes the answer of [day] back if it still is the one the person has [seen]; its meals stay. This does not wait for the server. */
    suspend fun clear(day: LocalDate, seen: Ratings, at: Long = clock()): Filled<Ratings> {
        val connection = (session.ready() as? SessionState.Ready)?.connection ?: return Filled.Failed(null)
        val path = mapOf("date" to day.toString())
        return try {
            val log = connection.api.get(Endpoints.day, path).dailyLog
            val there = Ratings.of(log)
            if (there != seen && there != Ratings()) return Filled.Taken(there)
            if (there == seen) {
                val nothing = JsonObject(listOf(DailyLogFields.THIRST, DailyLogFields.NIGHT_RATING, DailyLogFields.COMPLAINTS).associateWith { JsonNull })
                connection.api.call(Endpoints.patchDailyLog, nothing, path, mapOf("baseRev" to "${log?.rev ?: 0}"), at)
            }
            known(day, answered = false)
            connection.changed(Update.Tables(setOf(DailyEnergy.DAILY_LOGS)))
            Filled.Saved
        } catch (e: McasException) {
            Filled.Failed(e.problem)
        }
    }

    /** Saves what waits; false as long as something still has to. */
    suspend fun deliver(): Boolean = outbox.deliver()

    /** What is to be asked about [day], as far as [look] can tell; null when it is answered or there is no place for it. */
    suspend fun question(day: LocalDate, look: Look): EveningQuestion? {
        val state = store.state.first()
        if (!session.ready().hasPlace(state) || state.evenings.any { it.day == day.toString() }) return null
        return when (look) {
            is Look.Days -> look.days.takeIf { days -> days.none { Ratings.of(it.dailyLog).answered } }?.let { days ->
                // The first one is what the person works with; the server may not know a new usual meal yet, but what became of the others.
                val settled = days.drop(1).flatMap { it.usualMeals }.filter { it.mealEntryId != null || it.removed }.map { it.meal.id }
                EveningQuestion(due(days.first().usualMeals, day, clock(), zone()).filter { it.meal.id !in settled }.map { KnownMeal.of(it.meal) })
            }
            // Which of them are entered already, the server knows: it enters nothing twice.
            Look.Unreachable -> if (state.answered == day) null else EveningQuestion(over(state.usualMeals, day, clock(), zone()))
            Look.Nowhere -> null
        }
    }

    private inner class Kind : AnswerKind<EveningAnswer, Ratings> {
        override fun waiting(state: ReminderState) = state.evenings

        override fun with(state: ReminderState, waiting: List<EveningAnswer>) = state.copy(evenings = waiting)

        override suspend fun save(api: McasApi, answer: EveningAnswer): Filled<Ratings> {
            repeat(TRIES - 1) {
                try {
                    return send(api, answer)
                } catch (e: McasException) {
                    // Somebody else answered in this very moment: look again.
                    if ((e.problem as? Problem.Server)?.code != ErrorCodes.STALE) throw e
                }
            }
            return send(api, answer)
        }

        private suspend fun send(api: McasApi, answer: EveningAnswer): Filled<Ratings> {
            val path = mapOf("date" to answer.day)
            val log = api.get(Endpoints.day, path).dailyLog
            val there = Ratings.of(log)
            val mine = there == answer.ratings || there in answer.over
            if (there.answered && !mine) return Filled.Taken(there)
            // Where only a part was said elsewhere, that stays and the rest is filled in.
            val ratings = if (mine) answer.ratings else there.or(answer.ratings)
            val saved = api.call(
                Endpoints.evening, EveningInput(ratings.thirst!!, ratings.night!!, ratings.complaints!!, answer.meals, baseRev = log?.rev ?: 0), path, editedAt = answer.at,
            ).value
            leftOut[LocalDate.parse(answer.day)] = withoutEntry(answer, saved)
            return if (ratings == answer.ratings) Filled.Saved else Filled.Taken(ratings)
        }

        /** As far as the entries tell: one that stands for a usual meal has an id of its own. */
        private fun withoutEntry(answer: EveningAnswer, saved: EveningDto): Set<String> {
            if (saved.meals.size >= answer.meals.size) return emptySet()
            val entries = saved.meals.map { it.id }.toSet()
            return answer.meals.map { it.id }.filter { Ids.usualMealEntryId(it, answer.day) !in entries }.toSet()
        }

        override suspend fun settled(connection: Connection, answer: EveningAnswer, filled: Filled<Ratings>) {
            known(LocalDate.parse(answer.day), answered = true)
            connection.changed(Update.Tables(setOf(DailyEnergy.DAILY_LOGS, MEALS)))
        }
    }

    companion object {
        private const val MEALS = "meal_entries"
        private const val TRIES = 3

        /** Usual meals without an entry on [day] whose time has come, but none that was taken out of the day. */
        fun due(usual: List<DayUsualMealDto>, day: LocalDate, now: Long, zone: ZoneId): List<DayUsualMealDto> =
            usual.filter { it.mealEntryId == null && !it.removed && isOver(it.meal.time, day, now, zone) }

        /** Those of the usual [meals] whose time has come on [day]. */
        fun over(meals: List<KnownMeal>, day: LocalDate, now: Long, zone: ZoneId): List<KnownMeal> = meals.filter { isOver(it.time, day, now, zone) }

        private fun isOver(time: String, day: LocalDate, now: Long, zone: ZoneId): Boolean =
            !day.atTime(LocalTime.parse(time)).atZone(zone).toInstant().isAfter(Instant.ofEpochMilli(now))
    }
}
