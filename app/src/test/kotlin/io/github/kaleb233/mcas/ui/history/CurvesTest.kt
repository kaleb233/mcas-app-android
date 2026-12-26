package io.github.kaleb233.mcas.ui.history

import com.mcas.core.api.ChallengeSafetyDto
import com.mcas.core.api.DailyLogDto
import com.mcas.core.api.DaySummaryDto
import com.mcas.core.api.DayVitalsDto
import com.mcas.core.api.ScheduleDto
import com.mcas.core.api.TrialDto
import com.mcas.core.api.TrialGroupDto
import com.mcas.core.api.TrialResultDto
import org.junit.Test
import java.time.LocalDate
import kotlin.math.roundToInt
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CurvesTest {
    private val today = LocalDate.of(2026, 11, 20)

    private fun day(
        ago: Long, energy: Int? = null, thirst: Int? = null, night: Int? = null, complaints: Int? = null, weight: Double? = null, reactions: Int = 0, grade: Int? = null, burden: Int = 0,
        wakes: Int = 0, fluids: Pair<Int, Int> = 0 to 0, vitals: List<DayVitalsDto> = emptyList(), evening: Double? = null, urine: Int? = null,
    ): DaySummaryDto {
        val date = today.minusDays(ago).toString()
        val log = DailyLogDto("log-$date", date, weight, evening, energy, null, null, urine, null, null, null, thirst, night, complaints, rev = 1, createdAt = 1, updatedAt = 1)
        return DaySummaryDto(date, log, fluids.first, fluids.second, 0, emptyList(), emptyList(), emptyList(), wakes, burden, reactions, grade, vitals)
    }

    private fun pulse(position: String, rate: Double) = DayVitalsDto(position, rate, null, null, null, 1, 0)

    private fun pressure(position: String, upper: Double, lower: Double) = DayVitalsDto(position, null, upper, lower, null, 1, 0)

    private fun phase(medication: String, start: String, end: String?, dose: Double, everyDays: Int = 1) =
        ScheduleDto("$medication-$start", medication, start, end, dose, 1, 0, null, 1, 1, 1, listOf("08:00"), everyDays = everyDays)

    private fun curves(range: CurveRange, days: List<DaySummaryDto>, trials: List<TrialGroupDto> = emptyList(), phases: List<ScheduleDto> = emptyList()) =
        Curves.of(range, today, days, trials, phases)

    @Test
    fun `days one by one, a year by weeks that end today`() {
        val weeks = Curves.steps(CurveRange.Weeks, today)
        assertEquals(28 to (LocalDate.of(2026, 10, 24) to today), weeks.size to (weeks.first().first to weeks.last().last))
        assertTrue(weeks.all { it.isDay })
        val year = Curves.steps(CurveRange.Year, today)
        assertEquals(52, year.size)
        assertEquals(CurveStep(LocalDate.of(2026, 11, 14), today), year.last())
        assertEquals(LocalDate.of(2025, 11, 22), year.first().first)
        // One after the other without a gap, also where the clocks change.
        assertTrue(year.zipWithNext().all { (a, b) -> a.last.plusDays(1) == b.first && b.days.size == 7 })
        assertEquals(91, Curves.steps(CurveRange.Months, today).flatMap { it.days }.distinct().size)
    }

    @Test
    fun `a gap stays a gap, and there is a mean of 7 days only from 4 on`() {
        // Entered 10 to 4 days ago and today; the days before the range count for its first means.
        val energy = assertNotNull(curves(CurveRange.Weeks, (4L..10L).map { day(it, energy = 1) } + day(0, energy = -3) + (28L..33L).map { day(it, energy = 2) }).energy)
        assertEquals(8 to 28, energy.filled to energy.days, "what lies before the range is not counted")
        assertEquals((7 * 1.0 - 3) / 8, energy.mean, 1e-9)
        assertEquals(listOf(1.0, null, null, null, -3.0), energy.values.takeLast(5))
        // Three days ago: 9 to 3 days ago, six of them known. Today: 6 to 0 days ago, four known.
        assertEquals(listOf(1.0, 1.0, 1.0, 0.0), energy.smooth.takeLast(4).map { it })
        assertEquals(2.0, energy.smooth.first(), "from the six days before it")
        assertNull(energy.smooth[3], "only three known days are left")
        assertNull(curves(CurveRange.Weeks, listOf(day(30, energy = 2))).energy, "nothing within the range")
    }

    @Test
    fun `a week needs four days for its mean`() {
        val energy = assertNotNull(curves(CurveRange.Year, (0L..3L).map { day(it, energy = 2) } + (7L..9L).map { day(it, energy = 2) }).energy)
        assertEquals(listOf(null, 2.0), energy.values.takeLast(2))
        assertEquals(7, energy.filled)
        assertTrue(energy.smooth.isEmpty())
    }

    @Test
    fun `an evening without an answer is not one as usual`() {
        val days = curves(CurveRange.Weeks, listOf(day(0, thirst = 1, night = 0), day(1, thirst = -1), day(2, energy = 1)))
        val evenings = assertNotNull(days.evenings)
        assertEquals(listOf(null, -1.0, 1.0), evenings.thirst.takeLast(3))
        assertEquals(listOf(null, null, 0.0), evenings.night.takeLast(3))
        assertTrue(evenings.complaints.all { it == null })
        assertNull(curves(CurveRange.Weeks, listOf(day(0, energy = 1))).evenings)
        // For a week: how many of the answers said more.
        val year = assertNotNull(curves(CurveRange.Year, (0L..3L).map { day(it, thirst = if (it == 0L) 1 else 0, night = if (it < 3) 1 else null) }).evenings)
        assertEquals(0.25, year.thirst.last())
        assertNull(year.night.last(), "three answers say too little")
    }

    @Test
    fun `reactions, nights and drinks add up`() {
        val days = listOf(day(0, reactions = 2, grade = 3, burden = 7, wakes = 2, fluids = 1_500 to 300), day(1, reactions = 1, burden = 2, fluids = 900 to 0), day(2, energy = 1))
        val curves = curves(CurveRange.Weeks, days)
        assertEquals(listOf(0, 1, 2) to listOf(null, null, 3), assertNotNull(curves.reactions).let { it.counts.takeLast(3) to it.grades.takeLast(3) })
        assertEquals(3, curves.reactions.total)
        assertEquals(listOf(0, 0, 2), curves.wakes?.takeLast(3))
        val fluids = assertNotNull(curves.fluids)
        assertEquals(1_350.0, fluids.mean, "only of the days on which something was entered")
        assertEquals(listOf(null, 900.0, 1_500.0), fluids.day.takeLast(3))
        val quiet = curves(CurveRange.Weeks, listOf(day(0, energy = 1)))
        assertNull(quiet.reactions)
        assertNull(quiet.wakes)
        assertNull(quiet.fluids)
        assertTrue(!quiet.isEmpty && curves(CurveRange.Weeks, emptyList()).isEmpty)
    }

    @Test
    fun `pulse at rest in the position most days have, sitting if in doubt`() {
        val sitting = curves(CurveRange.Weeks, listOf(day(0, vitals = listOf(pulse("SUPINE", 60.0), pulse("SITTING", 70.0)))))
        assertEquals("SITTING" to 70.0, sitting.pulse?.let { it.position to it.curve.last })
        val supine = curves(CurveRange.Weeks, listOf(day(0, vitals = listOf(pulse("SITTING", 70.0))), day(1, vitals = listOf(pulse("SUPINE", 61.0))), day(2, vitals = listOf(pulse("SUPINE", 60.0)))))
        assertEquals("SUPINE" to 61.0, supine.pulse?.let { it.position to it.curve.last })
        assertNull(supine.pressure)
        // The pulse is mostly taken lying down, the pressure always sitting: each in its own position.
        val both = curves(CurveRange.Weeks, (0L..5L).map { day(it, vitals = listOf(pulse("SUPINE", 60.0)) + if (it > 2) listOf(pressure("SITTING", 120.0, 80.0)) else emptyList()) })
        assertEquals("SUPINE" to "SITTING", both.pulse?.position to both.pressure?.position)
        assertEquals(120.0 to 80.0, both.pressure?.let { it.curve.last to it.lower?.last })
    }

    @Test
    fun `the newest value is known with its day, and 0 is one as well`() {
        val curves = curves(CurveRange.Weeks, listOf(day(24, weight = 70.0), day(1, evening = 64.0), day(2, urine = 900), day(0, urine = 0)))
        assertEquals(today.minusDays(24) to today.minusDays(1), curves.weightMorning?.lastDay to curves.weightEvening?.lastDay)
        assertEquals(0.0 to today, curves.urineVolume?.let { it.last to it.lastDay })
        assertEquals(listOf(900.0, null, 0.0), curves.urineVolume?.values?.takeLast(3))
    }

    @Test
    fun `the days around the range are only there to calculate`() {
        val curves = curves(CurveRange.Weeks, listOf(day(-1, energy = 3, reactions = 1), day(0, energy = 1), day(28, energy = 3)))
        assertEquals(setOf(today), curves.days.keys)
        assertEquals(1.0 to 1, curves.energy?.let { it.mean to it.filled })
        assertNull(curves.reactions)
    }

    private fun trial(start: String, end: String, held: Boolean = false) = TrialDto(
        "trial-$start", "FOOD", "oats", null, null, null, emptyList(), 1, start, end, null, null, null, null, emptyList(), null, null, held, null, 1, 1, 1,
    )

    private fun group(vararg trials: TrialDto) =
        TrialGroupDto(trials.toList(), trials.first().id, "OVER", result = TrialResultDto("GAPS", emptyList(), emptyList(), emptyList(), 1), verdict = null, safety = ChallengeSafetyDto(false, false, emptyList()))

    @Test
    fun `trials that lie in the range, but none that never began`() {
        val curves = curves(CurveRange.Weeks, emptyList(), listOf(group(trial("2026-11-16", "2026-11-20"), trial("2026-10-20", "2026-10-24")), group(trial("2026-10-01", "2026-10-23")), group(trial("2026-11-05", "2026-11-07", held = true)), group(trial("2026-11-21", "2026-11-25"))))
        assertEquals(listOf("2026-10-20", "2026-11-16"), curves.trials.map { it.startDate })
        assertEquals(1, curves.trialsIn(CurveStep(today, today)).size)
        assertTrue(curves.trialsIn(CurveStep(today.minusDays(10), today.minusDays(10))).isEmpty())
    }

    @Test
    fun `only medication that was not the same all along`() {
        val curves = curves(
            CurveRange.Weeks, emptyList(),
            phases = listOf(
                phase("same", "2026-01-01", null, 10.0),
                // Corrected in between, but it stayed what it was.
                phase("corrected", "2026-01-01", "2026-11-05", 10.0), phase("corrected", "2026-11-06", null, 10.0),
                phase("changed", "2026-01-01", "2026-11-02", 20.0), phase("changed", "2026-11-03", null, 40.0),
                phase("over", "2026-01-01", "2026-10-30", 5.0),
                phase("begun", "2026-11-10", null, 5.0),
                phase("before", "2026-01-01", "2026-10-23", 5.0), phase("planned", "2026-11-21", null, 5.0),
            ),
        )
        assertEquals(
            listOf("over" to "2026-10-31", "changed" to "2026-11-03", "begun" to "2026-11-10"), curves.medications.map { it.medicationId to it.since.toString() }, "in the order in which it changed",
        )
        assertEquals(2, curves.medications.single { it.medicationId == "changed" }.phases.size)
        assertTrue(curves.isEmpty, "what was taken is no curve")
        fun step(date: String) = LocalDate.parse(date).let { CurveStep(it, it) }
        assertEquals(listOf("over"), curves.medicationsIn(step("2026-10-30")).map { it.medicationId }, "its last day")
        assertEquals(listOf("changed"), curves.medicationsIn(step("2026-11-03")).map { it.medicationId })
        assertTrue(curves.medicationsIn(step("2026-11-02")).isEmpty() && curves.medicationsIn(step("2026-11-06")).isEmpty())
    }

    @Test
    fun `the same plan day after day is no change, wherever the range begins, and of two plans for a day the later one counts`() {
        fun phases(vararg phases: ScheduleDto) = curves(CurveRange.Weeks, emptyList(), phases = phases.toList()).medications.map { change -> change.phases.map { it.startDate to it.endDate } }
        // Corrected on the first day of the range, on the one after it, and long before.
        for (start in listOf("2026-10-24", "2026-10-25", "2026-02-01")) {
            assertEquals(emptyList(), phases(phase("m", "2026-01-01", LocalDate.parse(start).minusDays(1).toString(), 10.0), phase("m", start, null, 10.0)))
        }
        assertEquals(
            listOf(listOf("2026-01-01" to "2026-11-04", "2026-11-05" to null)), phases(phase("m", "2026-01-01", null, 10.0), phase("m", "2026-11-05", null, 10.0, everyDays = 2)),
            "a sync may leave two open plans; another rhythm is a change",
        )
        assertEquals(emptyList(), phases(phase("m", "2026-01-01", null, 10.0), phase("m", "2026-11-05", null, 10.0)))
    }

    @Test
    fun `round scales around what there is`() {
        fun around(vararg values: Double) = assertNotNull(Scale.around(values.toList(), finest = 0.001)).let { Triple(it.min, it.max, it.digits) }
        assertEquals(listOf(1.0, 5.0, 20.0, 3_000.0), listOf(0.0, 5.0, 17.0, 2_300.0).map { Scale.fromZero(it).max })
        assertEquals(Triple(66.0, 70.0, 0), around(66.4, 69.3))
        assertEquals(listOf(66.0, 68.0, 70.0), Scale.around(listOf(66.4, 69.3), finest = 0.1)?.ticks)
        // No line between two values that nobody can measure: it would have the name of one of them.
        assertEquals(listOf(70.0, 71.0), Scale.around(listOf(70.0, 71.0), finest = 1.0)?.ticks)
        assertEquals(listOf(1.010, 1.011), Scale.around(listOf(1.010, 1.011), finest = 0.001)?.ticks?.map { (it * 1_000).roundToInt() / 1_000.0 })
        val (low, high, digits) = around(1.005, 1.025)
        assertEquals(1.005, low, 1e-9)
        assertEquals(1.025, high, 1e-9)
        assertEquals(3, digits)
        // One value alone, or always the same: it still needs a height.
        assertTrue(around(68.0).let { it.first < 68.0 || it.second > 68.0 } && around(0.0).let { it.first < it.second })
        assertNull(Scale.around(emptyList(), finest = 1.0))
    }
}
