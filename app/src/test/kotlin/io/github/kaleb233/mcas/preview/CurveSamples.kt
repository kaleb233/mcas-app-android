package io.github.kaleb233.mcas.preview

import com.mcas.core.Ids
import com.mcas.core.api.DailyLogDto
import com.mcas.core.api.DaySummaryDto
import com.mcas.core.api.DayVitalsDto
import com.mcas.core.api.ScheduleDto
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.preview.Samples.Companion.TODAY
import io.github.kaleb233.mcas.ui.history.CurveRange
import io.github.kaleb233.mcas.ui.history.Curves
import io.github.kaleb233.mcas.ui.history.CurvesData
import io.github.kaleb233.mcas.ui.history.HistoryData
import io.github.kaleb233.mcas.ui.history.HistoryView
import java.time.LocalDate
import java.util.Random
import kotlin.math.roundToInt
import kotlin.math.sin

/** Invented days for the charts: worse during the trial with tomato, better since the summer. */
val Samples.curves: CurveSamples get() = CurveSamples(this)

class CurveSamples(private val samples: Samples) {
    /** The calendar's data with the charts chosen. */
    val history: HistoryData get() = samples.history().copy(view = HistoryView.Curves)

    private val tomato = LocalDate.of(2026, 10, 24)..LocalDate.of(2026, 10, 28)

    private fun day(date: LocalDate, all: Boolean): DaySummaryDto {
        val random = Random(date.toEpochDay() * 7919)
        val bad = date in tomato
        val drift = sin((TODAY.toEpochDay() - date.toEpochDay()) / 45.0) * 0.6 + (date.toEpochDay() - TODAY.toEpochDay()) / 260.0 + 0.7
        val energy = (drift + random.nextGaussian() * 0.8 - if (bad) 1.9 else 0.0).roundToInt().coerceIn(-3, 3)
        // Now and then nothing was entered, in the summer for two weeks.
        val known = random.nextInt(14) != 0 && date !in LocalDate.of(2026, 7, 6)..LocalDate.of(2026, 7, 19)
        val answered = known && date >= LocalDate.of(2026, 8, 1)
        fun answer(share: Double): Int? = if (!answered) null else if (random.nextDouble() < if (bad) 0.75 else share) 1 else if (random.nextDouble() < 0.07) -1 else 0
        val grade = when {
            date == TODAY.minusDays(8) -> 3
            random.nextInt(if (bad) 2 else 9) == 0 -> 1 + random.nextInt(2)
            else -> null
        }
        val burden = if (grade != null) grade * 2 + random.nextInt(3) else if (random.nextInt(8) == 0) 2 else 0
        val measured = all && date.dayOfWeek.value % 3 == 1
        val log = DailyLogDto(
            Ids.dailyLogId(date.toString()), date.toString(),
            (68.0 + random.nextGaussian() * 0.4 - drift * 0.8).let { (it * 10).roundToInt() / 10.0 }.takeIf { all && date.dayOfWeek.value % 2 == 1 },
            (68.7 + random.nextGaussian() * 0.4 - drift * 0.8).let { (it * 10).roundToInt() / 10.0 }.takeIf { all && date.dayOfWeek.value == 5 },
            energy, null, null, (1_200 + random.nextInt(9) * 100).takeIf { all && random.nextInt(3) > 0 }, (1.005 + random.nextInt(5) * 0.005).takeIf { all && random.nextInt(3) > 0 }, null, null,
            answer(0.15), answer(0.18), answer(0.12), rev = 1, createdAt = samples.created, updatedAt = samples.created,
        ).takeIf { known }
        val vitals = if (!measured) emptyList() else listOf(DayVitalsDto("SITTING", 66.0 + random.nextInt(14), 112.0 + random.nextInt(14), 70.0 + random.nextInt(10), null, 2, 0))
        return DaySummaryDto(
            date.toString(), log, if (known) 1_300 + random.nextInt(9) * 100 else 0, if (known) random.nextInt(4) * 100 else 0, if (known) 3 else 0, emptyList(), emptyList(), emptyList(),
            if (known) random.nextInt(4) else 0, burden, if (grade != null) 1 else 0, grade.takeIf { random.nextInt(6) != 0 || it == 3 }, vitals,
        )
    }

    private fun phase(medication: String, start: String, end: String?, dose: Double) =
        ScheduleDto(samples.id("$medication-$start"), samples.id(medication), start, end, dose, 2, 0, null, 1, samples.created, samples.created, listOf("08:00", "20:00"))

    private val phases = listOf(
        phase("cetirizine", "2026-03-02", null, 10.0),
        phase("famotidine", "2026-02-10", "2026-11-02", 20.0), phase("famotidine", "2026-11-03", null, 40.0),
        phase("cromoglicate", "2026-06-15", "2026-08-20", 200.0),
    )

    /** With [select] a day or week is marked; [all] false: someone who enters little more than the energy. */
    fun data(range: CurveRange, select: LocalDate? = null, all: Boolean = true, trials: Boolean = true): CurvesData {
        val days = (0..range.days + Curves.BEFORE).map { TODAY.minusDays(it) }.map { date ->
            day(date, all).let { if (all) it else it.copy(fluidDayMl = 0, fluidNightMl = 0, nightWakeCount = 0, reactionCount = 0, symptomBurden = 0, maxEpisodeGrade = null) }
        }
        val curves = Curves.of(range, TODAY, days, if (trials) samples.trials.list().groups.orEmpty() else emptyList(), if (trials) phases else emptyList())
        return CurvesData(TODAY, range, curves = curves, selected = select?.let { date -> curves.steps.first { date in it } }, loading = false, catalog = samples.trials.catalog())
    }

    /** Four weeks half a year ago, in which nothing was entered. */
    fun empty(): CurvesData {
        val end = TODAY.minusWeeks(28)
        return CurvesData(TODAY, end = end, curves = Curves.of(CurveRange.Weeks, end, emptyList(), emptyList(), emptyList()), loading = false)
    }

    /** Someone who has just begun: a few meals and drinks, of which there is nothing to draw yet. */
    fun begun(): CurvesData {
        val day = DaySummaryDto(TODAY.toString(), null, 0, 0, 2, emptyList(), emptyList(), emptyList(), 0, 0, 0, null, emptyList())
        return CurvesData(TODAY, curves = Curves.of(CurveRange.Weeks, TODAY, listOf(day), emptyList(), emptyList()), loading = false)
    }

    fun unreachable() = CurvesData(TODAY, loading = false, problem = Problem.Unreachable, online = false)

    fun failed() = CurvesData(TODAY, loading = false, problem = Problem.Timeout(outcomeUnknown = false))
}
