package io.github.kaleb233.mcas.data.reminder

import com.mcas.core.NightTime
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** The question for the energy of [day]: the first one, or the one [again] when there was no answer. */
data class Question(val day: LocalDate, val again: Boolean = false) : Comparable<Question> {
    override fun compareTo(other: Question): Int = compareValuesBy(this, other, Question::day, Question::again)
}

/**
 * When the reminder asks. The first question about a day comes at the time the person chose; as everywhere in the app,
 * a time before noon belongs to the night or the morning after that day ([NightTime]). Without an answer it asks once
 * more at nine the next morning.
 */
object ReminderTimes {
    val AGAIN_AT: LocalTime = LocalTime.of(9, 0)

    /** Until then the day before is what a person means by "today". */
    val NIGHT_ENDS: LocalTime = LocalTime.of(5, 0)

    /** Whether there is a second question: not if the first one comes in the morning already. */
    fun asksAgain(time: LocalTime): Boolean = !NightTime.isNextDay(time) || time < NIGHT_ENDS

    /** The question whose time came last. */
    fun due(now: Long, time: LocalTime, zone: ZoneId): Question = questions(now, time, zone).last { (_, at) -> at <= now }.first

    /** When the next question comes. */
    fun next(now: Long, time: LocalTime, zone: ZoneId): Long = questions(now, time, zone).first { (_, at) -> at > now }.second

    /** How long a question asked [now] may stay: "today" ends with the night, "yesterday" at midnight. */
    fun expires(day: LocalDate, now: Long, zone: ZoneId): Long {
        val today = today(now, zone)
        return if (day >= today) NightTime.timestamp(day, NIGHT_ENDS, zone) else today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    }

    /** Every question around [now] with its time, the earliest first. */
    private fun questions(now: Long, time: LocalTime, zone: ZoneId): List<Pair<Question, Long>> {
        val today = today(now, zone)
        return (-2L..1L).map(today::plusDays).flatMap { day ->
            listOfNotNull(
                Question(day) to NightTime.timestamp(day, time, zone),
                if (asksAgain(time)) Question(day, again = true) to NightTime.timestamp(day, AGAIN_AT, zone) else null,
            )
        }
    }

    private fun today(now: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
}
