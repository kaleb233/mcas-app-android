package io.github.kaleb233.mcas.ui.history

import com.mcas.core.api.DailyLogDto
import com.mcas.core.api.DaySummaryDto
import com.mcas.core.api.DayVitalsDto
import com.mcas.core.api.ScheduleDto
import com.mcas.core.api.TrialDto
import com.mcas.core.api.TrialGroupDto
import io.github.kaleb233.mcas.ui.standing.samePlan
import io.github.kaleb233.mcas.ui.trials.end
import io.github.kaleb233.mcas.ui.trials.start
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** How far back the curves go. A year goes by weeks: a day would be too thin to see, let alone to tap. */
enum class CurveRange(val days: Long, val stepDays: Int = 1) {
    Weeks(28),
    Months(91),
    Year(364, stepDays = 7),
}

/** What a curve shows at one place: a day, or a week of a year. */
data class CurveStep(val first: LocalDate, val last: LocalDate) {
    val isDay: Boolean get() = first == last
    val days: List<LocalDate> get() = (0..ChronoUnit.DAYS.between(first, last)).map(first::plusDays)

    operator fun contains(date: LocalDate): Boolean = date in first..last
}

/** A value for every step; null where there is none, which is not zero. */
typealias CurveValues = List<Double?>

/** The energy: its value or weekly mean, the mean of 7 days up to each day, and over all days that have one ([filled] of [days]). */
class EnergyCurve(val values: CurveValues, val smooth: CurveValues, val mean: Double, val filled: Int, val days: Int)

/**
 * The answers of the evening, for each step 1 more or worse, 0 as usual, -1 less or better, null no answer. For a week it is the share of
 * the answers that said more or worse.
 */
class EveningCurve(val thirst: CurveValues, val night: CurveValues, val complaints: CurveValues)

/** Reactions: how many per step, and for days the highest grade and what the symptoms add up to. */
class ReactionCurve(val counts: List<Int>, val grades: List<Int?>, val burden: List<Int>) {
    val total: Int = counts.sum()
}

class FluidCurve(val day: CurveValues, val night: CurveValues, val mean: Double)

/** Something measured now and then; [last] is the newest value, as entered on [lastDay]. */
class MeasuredCurve(val values: CurveValues, val last: Double, val lastDay: LocalDate)

/** Something taken at rest, in the [position] in which it was taken on most days (ADR 0014); for the blood pressure with the [lower] value. */
class RestingCurve(val position: String, val curve: MeasuredCurve, val lower: MeasuredCurve? = null)

/** A medication that was begun, changed or ended within the range, first on [since]; its [phases], the oldest first. */
data class MedicationChange(val medicationId: String, val since: LocalDate, val phases: List<ScheduleDto>)

/**
 * What the days of a range look like next to each other. A curve is null if nothing of it was entered. It shows what was, never why: a
 * gap stays a gap, and there is a mean only where most of the days have a value.
 */
class Curves(
    val steps: List<CurveStep>,
    val days: Map<LocalDate, DaySummaryDto>,
    val trials: List<TrialDto>,
    val medications: List<MedicationChange>,
    val energy: EnergyCurve?,
    val evenings: EveningCurve?,
    val reactions: ReactionCurve?,
    val wakes: List<Int>?,
    val fluids: FluidCurve?,
    val weightMorning: MeasuredCurve?,
    val weightEvening: MeasuredCurve?,
    val urineSg: MeasuredCurve?,
    val urineVolume: MeasuredCurve?,
    val pulse: RestingCurve?,
    val pressure: RestingCurve?,
) {
    /** There is no curve to show; [days] may have entries all the same. What was tried or taken alone is no curve either. */
    val isEmpty: Boolean =
        listOf(energy, evenings, reactions, wakes, fluids, weightMorning, weightEvening, urineSg, urineVolume, pulse, pressure).all { it == null }

    /** The trials that were going on in [step]. */
    fun trialsIn(step: CurveStep): List<TrialDto> = trials.filter { it.start <= step.last && it.end >= step.first }

    /** The medications of which a phase began or ended in [step]. */
    fun medicationsIn(step: CurveStep): List<MedicationChange> = medications.filter { change ->
        change.phases.withIndex().any { (i, phase) -> phase.start in step || phase.end.let { it != null && it in step && it < steps.last().last && change.phases.getOrNull(i + 1)?.start != it.plusDays(1) } }
    }

    companion object {
        /** Days before the range that the first mean over 7 days needs. */
        const val BEFORE = 6L

        /** Days after it: a reaction that goes on after midnight belongs to the day on which it began. */
        const val AFTER = 1L

        /** A mean over a week needs a value on most of its days, or the days that are missing decide (as in the web). */
        private const val ENOUGH = 4

        fun steps(range: CurveRange, end: LocalDate): List<CurveStep> {
            val count = range.days / range.stepDays
            return (count - 1 downTo 0).map { end.minusDays(it * range.stepDays) }.map { CurveStep(it.minusDays(range.stepDays - 1L), it) }
        }

        fun of(range: CurveRange, end: LocalDate, summaries: List<DaySummaryDto>, trials: List<TrialGroupDto>, phases: List<ScheduleDto>): Curves {
            val steps = steps(range, end)
            val first = steps.first().first
            val days = summaries.associateBy { LocalDate.parse(it.date) }
            fun log(date: LocalDate): DailyLogDto? = days[date]?.dailyLog

            /** The value of a day, or the mean of a week in which at least [enough] days have one. */
            fun values(enough: Int, of: (LocalDate) -> Number?): CurveValues = steps.map { step ->
                val known = step.days.mapNotNull { of(it)?.toDouble() }
                known.takeIf { it.isNotEmpty() && (step.isDay || it.size >= enough) }?.average()
            }

            fun measured(of: (LocalDate) -> Number?): MeasuredCurve? {
                val (day, last) = steps.asReversed().firstNotNullOfOrNull { step -> step.days.asReversed().firstNotNullOfOrNull { day -> of(day)?.let { day to it } } } ?: return null
                return MeasuredCurve(values(1, of), last.toDouble(), day)
            }

            val energy = steps.flatMap { it.days }.mapNotNull { log(it)?.energyLevel }.takeIf { it.isNotEmpty() }?.let { known ->
                val smooth = if (range.stepDays > 1) emptyList() else steps.map { step ->
                    (0..BEFORE).mapNotNull { log(step.first.minusDays(it))?.energyLevel }.takeIf { it.size >= ENOUGH }?.average()
                }
                EnergyCurve(values(ENOUGH) { log(it)?.energyLevel }, smooth, known.average(), known.size, range.days.toInt())
            }

            fun answers(of: (DailyLogDto) -> Int?): CurveValues = steps.map { step ->
                val known = step.days.mapNotNull { log(it)?.let(of) }
                when {
                    step.isDay -> known.firstOrNull()?.toDouble()
                    known.size < ENOUGH -> null
                    else -> known.count { it > 0 }.toDouble() / known.size
                }
            }
            val evenings = EveningCurve(answers { it.thirst }, answers { it.nightRating }, answers { it.complaints })
                .takeIf { steps.any { step -> step.days.any { day -> log(day)?.let { it.thirst ?: it.nightRating ?: it.complaints } != null } } }

            val inRange = steps.map { step -> step.days.mapNotNull(days::get) }
            val reactions = ReactionCurve(
                counts = inRange.map { step -> step.sumOf { it.reactionCount } },
                grades = inRange.map { step -> step.mapNotNull { it.maxEpisodeGrade }.maxOrNull() },
                burden = inRange.map { step -> step.sumOf { it.symptomBurden } },
            ).takeIf { it.total > 0 || it.burden.any { burden -> burden > 0 } }
            val fluidDays = inRange.flatten().filter { it.fluidDayMl + it.fluidNightMl > 0 }
            fun fluid(of: (DaySummaryDto) -> Int) = values(ENOUGH) { date -> days[date]?.takeIf { it.fluidDayMl + it.fluidNightMl > 0 }?.let(of) }
            fun resting(value: (DayVitalsDto) -> Double?, lower: ((DayVitalsDto) -> Double?)? = null): RestingCurve? {
                val position = position(inRange.flatten()) { value(it) != null } ?: return null
                fun curve(of: (DayVitalsDto) -> Double?) = measured { date -> days[date]?.vitals?.firstOrNull { it.position == position }?.let(of) }
                return curve(value)?.let { RestingCurve(position, it, lower?.let(::curve)) }
            }

            return Curves(
                steps = steps,
                days = days.filterKeys { it in first..end },
                trials = trials.flatMap { it.trials }.filter { !it.held && it.start <= end && it.end >= first }.sortedBy { it.start },
                medications = changes(phases, first, end),
                energy = energy,
                evenings = evenings,
                reactions = reactions,
                wakes = inRange.map { step -> step.sumOf { it.nightWakeCount } }.takeIf { counts -> counts.any { it > 0 } },
                fluids = fluidDays.takeIf { it.isNotEmpty() }
                    ?.let { FluidCurve(fluid { it.fluidDayMl }, fluid { it.fluidNightMl }, it.map { day -> day.fluidDayMl + day.fluidNightMl }.average()) },
                weightMorning = measured { log(it)?.weightMorningKg },
                weightEvening = measured { log(it)?.weightEveningKg },
                urineSg = measured { log(it)?.urinSG },
                urineVolume = measured { log(it)?.urinVolumeMl },
                pulse = resting({ it.heartRate }),
                pressure = resting({ it.systolic }, { it.diastolic }),
            )
        }

        /** The position with the most days that have it; sitting if there are as many of another. */
        private fun position(days: List<DaySummaryDto>, has: (DayVitalsDto) -> Boolean): String? =
            days.flatMap { day -> day.vitals.filter(has).map { it.position }.distinct() }
                .groupingBy { it }.eachCount().entries.maxWithOrNull(compareBy({ it.value }, { it.key == "SITTING" }, { it.key }))?.key

        /**
         * Medications of which a phase begins or ends between [first] and [end], in the order in which that happened. The last day of a phase
         * is the last one on which something was due, also if it was switched off that evening (core, `SchedulePlan.stop`).
         */
        private fun changes(phases: List<ScheduleDto>, first: LocalDate, end: LocalDate): List<MedicationChange> =
            phases.groupBy { it.medicationDefId }.mapNotNull { (medication, all) ->
                val taken = all.sortedBy { it.start }.fold(emptyList(), ::joined).filter { it.start <= end && (it.end ?: end) >= first }
                val since = taken.flatMap { listOfNotNull(it.start, it.end?.plusDays(1)) }.filter { it in first..end }.minOrNull()
                since?.let { MedicationChange(medication, it, taken) }
            }.sortedBy { it.since }

        /** Two plans for the same days, until a conflict of the sync is settled, are the later one; the same plan day after day is no change. */
        private fun joined(phases: List<ScheduleDto>, next: ScheduleDto): List<ScheduleDto> {
            val last = phases.lastOrNull() ?: return listOf(next)
            val rest = phases.dropLast(1)
            val before = if (last.end.let { it == null || it >= next.start }) last.copy(endDate = next.start.minusDays(1).toString()) else last
            return when {
                before.start >= next.start -> rest + next
                before.end?.plusDays(1) == next.start && samePlan(before, next) -> rest + next.copy(startDate = before.startDate)
                else -> rest + before + next
            }
        }
    }
}

private val ScheduleDto.start: LocalDate get() = LocalDate.parse(startDate)
private val ScheduleDto.end: LocalDate? get() = endDate?.let(LocalDate::parse)
