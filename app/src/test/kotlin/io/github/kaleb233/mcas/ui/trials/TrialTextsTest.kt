package io.github.kaleb233.mcas.ui.trials

import androidx.test.core.app.ApplicationProvider
import com.mcas.core.analysis.Sign
import com.mcas.core.api.FoodDto
import com.mcas.core.api.MedicationDefDto
import com.mcas.core.api.SafetyReasonDto
import com.mcas.core.api.TrialClearSignDto
import com.mcas.core.api.TrialDayDto
import com.mcas.core.api.TrialDayValuesDto
import com.mcas.core.api.TrialNumbersDto
import com.mcas.core.api.TrialOtherDto
import com.mcas.core.api.TrialPartDto
import com.mcas.core.api.TrialResultDto
import com.mcas.core.api.TrialSignDaysDto
import io.github.kaleb233.mcas.FakeApi
import io.github.kaleb233.mcas.ui.trials.TestTrials.SEVERE
import io.github.kaleb233.mcas.ui.trials.TestTrials.group
import io.github.kaleb233.mcas.ui.trials.TestTrials.trial
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Trials and what came of them in words (texts in English), as in the web app. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-rGB")
class TrialTextsTest {
    private val res = ApplicationProvider.getApplicationContext<android.content.Context>().resources
    private val texts = TrialTexts(res, Locale.UK)
    private val today = LocalDate.of(2026, 11, 20)
    private val catalog = FakeApi.CATALOG.copy(
        foods = listOf(FoodDto("oats", "Oats", "GRAIN", false, false, true, null, false, false, "UNKNOWN", null, 1, 0, 0)),
        medications = listOf(MedicationDefDto("fam", "Famotidine", "mg", 20.0, 1, true, "H2", false, null, null, 1, 0, 0)),
    )
    private val oats = trial(TrialKind.Food, "oats", "2026-10-24", "2026-10-28", amount = "1 portion", time = "12:30")
    private val dose = trial(TrialKind.Dose, "fam", "2026-10-24", "2026-10-28", dose = 12.5)

    private fun result(outcome: String, vararg leading: Sign, trials: Int = 1, clear: List<TrialClearSignDto> = emptyList()) =
        TrialResultDto(outcome, Sign.entries.map { it.name }, leading.map { it.name }, clear, trials)

    @Test
    fun `names what is tried, and when and how`() {
        assertEquals(
            listOf("Oats", "Famotidine 12.5\u00a0mg", "Without Famotidine", "Evening walk", "?"),
            listOf(oats, dose, trial(TrialKind.Omit, "fam", "2026-10-24", "2026-10-24"), trial(TrialKind.Habit, "Evening walk", "2026-10-24", "2026-10-24"), trial(TrialKind.Food, "gone", "2026-10-24", "2026-10-24")).map { texts.name(it, catalog) },
        )
        assertEquals("5 days from Sat 24 Oct · 1 portion at 12:30", texts.facts(oats))
        assertEquals("1 day on Sat 24 Oct · at 12:30 · 1 day left out", texts.facts(oats.copy(endDate = "2026-10-24", amount = null, skippedDates = listOf("2026-10-24"))))
        assertEquals("5 days from Sat 24 Oct · 08:00, 20:00 · every 3 days", texts.facts(trial(TrialKind.Medication, "fam", "2026-10-24", "2026-10-28", dose = 5.0, times = listOf("08:00", "20:00"), everyDays = 3)))
    }

    @Test
    fun `what is taken as long as it lasts`() {
        val day = LocalDate.of(2026, 10, 25)
        assertEquals("On trial until Wed 28 Oct: 12.5\u00a0mg", texts.now(dose, "mg", day))
        assertEquals("On trial until Wed 28 Oct: 12.5\u00a0mg · 08:00 · every 2 days", texts.now(dose.copy(times = listOf("08:00"), everyDays = 2), "mg", day))
        val omit = trial(TrialKind.Omit, "fam", "2026-10-24", "2026-10-28", skipped = listOf("2026-10-25"))
        assertEquals("Left out in a trial until Wed 28 Oct", texts.now(omit, "mg", day.plusDays(1)))
        // A day that was left out of the trial: what is taken then is something else.
        assertEquals("Left out in a trial until Wed 28 Oct, as usual today", texts.now(omit, "mg", day))
        assertEquals("On trial until Wed 28 Oct: 5\u00a0mg · 08:00, not today", texts.now(trial(TrialKind.Medication, "fam", "2026-10-24", "2026-10-28", dose = 5.0, times = listOf("08:00"), skipped = listOf("2026-10-25")), "mg", day))
    }

    @Test
    fun `the line in the list says what matters now`() {
        val next = trial(TrialKind.Food, "oats", "2026-12-10", "2026-12-12")
        assertEquals("Day 3 of 5 · Trial 1", texts.line(group(next, oats, state = "RUNNING", current = oats, day = 3, days = 5)))
        assertEquals("5 days · Result on Fri 13 Nov", texts.line(group(oats, state = "WAITING", day = 2, days = 14, resultOn = "2026-11-13")))
        assertEquals("5 days · too few days to compare with", texts.line(group(oats, state = "WAITING", day = 0, days = 0, comparable = false)), "there is nothing to wait for")
        assertEquals(listOf("3 days from Thu 10 Dec", "3 days from Thu 10 Dec"), listOf("PLANNED", "HELD").map { texts.line(group(next, oats, state = it)) })
        val worse = group(oats, result = result("WORSE", Sign.ENERGY, Sign.THIRST))
        assertEquals("1 trial · less energy, more thirst", texts.line(worse))
        // A severe reaction comes first; once a doctor knows, both are said.
        assertEquals("1 trial", texts.line(worse.copy(safety = SEVERE)))
        assertEquals("1 trial · less energy, more thirst · discussed with a doctor", texts.line(worse.copy(safety = SEVERE.copy(confirmed = true))))
        assertNull(texts.words(group(oats, state = "WAITING")))
        assertEquals(listOf("no clear difference", "too little entered", "too few days to compare with", "not assessed yet"), listOf("NO_CLEAR_DIFFERENCE", "GAPS", "TOO_FEW_DAYS", "TOO_LITTLE_HISTORY").map { texts.words(group(oats, result = result(it))) })
        assertEquals("better nights", texts.words(group(oats, result = result("NO_CLEAR_DIFFERENCE", clear = listOf(TrialClearSignDto("NIGHT", false))))))
    }

    @Test
    fun `a result never says more than the comparison does`() {
        fun text(result: TrialResultDto, vararg trials: String = arrayOf("2026-10-24"), severe: Boolean = false) =
            texts.resultText(group(*trials.map { trial(TrialKind.Food, "oats", it, LocalDate.parse(it).plusDays(4).toString()) }.toTypedArray(), result = result, safety = if (severe) SEVERE else TestTrials.SAFE), today)
        assertEquals(
            "Most clearly in Energy and Thirst. Such a difference hardly ever occurs in your calendar otherwise. Repeating it makes this more certain. The comparison says that these days were different, not why.",
            text(result("WORSE", Sign.ENERGY, Sign.THIRST)),
        )
        assertEquals("That does not mean yet that you tolerate it. A single trial misses many differences. Repeating it shows more.", text(result("NO_CLEAR_DIFFERENCE")))
        assertTrue("Worked out from 2 trials together." in text(result("NO_CLEAR_DIFFERENCE", trials = 2), "2026-10-24", "2026-09-24"))
        assertTrue("Worked out from 1 of 2 trials; the rest lacks answers or days to compare with." in text(result("NO_CLEAR_DIFFERENCE"), "2026-10-24", "2026-09-24"))
        assertTrue("Worked out" !in text(result("NO_CLEAR_DIFFERENCE"), "2026-12-24", "2026-10-24"), "one that is still to come is none of them")
        // After a severe reaction nothing invites to do it again.
        for (outcome in listOf("WORSE", "BETTER", "NO_CLEAR_DIFFERENCE")) {
            val severe = text(result(outcome, Sign.ENERGY), severe = true)
            assertTrue(severe.startsWith("The reaction above weighs more than this comparison."), severe)
            assertFalse("epeating" in severe, severe)
        }
        for (outcome in listOf("GAPS", "TOO_FEW_DAYS", "TOO_LITTLE_HISTORY", "WAITING", "RUNNING")) assertTrue(text(result(outcome, trials = 0)).isNotBlank())
        assertEquals("Result on Wed 9 Dec", texts.resultTitle(group(oats, state = "RUNNING", resultOn = "2026-12-09")))
        // Too close to another one there will never be anything to say, whatever is still entered.
        for (state in listOf("RUNNING", "WAITING")) {
            val alone = group(oats, state = state, comparable = false)
            assertEquals("Cannot be compared", texts.resultTitle(alone))
            assertTrue("at least 5 before and 5 after" in texts.resultText(alone, today))
        }
    }

    @Test
    fun `compared by the energy alone, it says so`() {
        fun alone(outcome: String) = group(oats, result = TrialResultDto(outcome, listOf("ENERGY"), emptyList(), emptyList(), 1))
        assertEquals(listOf("Less energy than usual", "More energy than usual", "Energy: no clear difference"), listOf("WORSE", "BETTER", "NO_CLEAR_DIFFERENCE").map { texts.resultTitle(alone(it)) })
        assertEquals(listOf("less energy", "more energy", "energy: no clear difference"), listOf("WORSE", "BETTER", "NO_CLEAR_DIFFERENCE").map { texts.words(alone(it)) })
        for (outcome in listOf("WORSE", "BETTER", "NO_CLEAR_DIFFERENCE")) {
            assertTrue("Only the energy is compared." in texts.resultText(alone(outcome), today), outcome)
            assertFalse("Only the energy" in texts.resultText(group(oats, result = result(outcome)), today), outcome)
        }
    }

    @Test
    fun `a day that is none of it says whether the person said so`() {
        val day = "2026-10-24"
        fun words(kind: TrialKind, done: Boolean, said: Boolean = false, byHand: Boolean = false) =
            res.getString(dayLabel(TrialDayDto(trial(kind, "x", day, day, skipped = if (said) listOf(day) else emptyList()), day, 1, 1, 1, done, byHand, timestamp = null)))
        assertEquals(listOf("counts as eaten", "counts as taken", "counts as taken", "counts as left out", "counts as done"), TrialKind.entries.map { words(it, done = true) })
        assertEquals(listOf("not eaten", "not taken", "as usual", "taken after all", "not done"), TrialKind.entries.map { words(it, done = false, said = true) })
        assertEquals(listOf("nothing of it taken", "as usual", "does not count as left out"), listOf(TrialKind.Medication, TrialKind.Dose, TrialKind.Omit).map { words(it, done = false) })
        assertEquals("what you enter counts", words(TrialKind.Dose, done = true, byHand = true))
    }

    @Test
    fun `numbers are counted the way they stand out`() {
        fun numbers(sign: Sign, trial: TrialSignDaysDto, around: TrialSignDaysDto) = TrialNumbersDto(sign.name, trial, around)
        val day = TrialDayValuesDto("2026-10-24", "TRIAL", -1, 1, null, null)
        val part = TrialPartDto(
            oats.id, listOf(day),
            listOf(
                numbers(Sign.ENERGY, TrialSignDaysDto(6, -1.33, 0, 5), TrialSignDaysDto(27, 0.04, 9, 8)), numbers(Sign.THIRST, TrialSignDaysDto(6, 0.7, 4, 0), TrialSignDaysDto(27, 0.1, 3, 1)),
                numbers(Sign.NIGHT, TrialSignDaysDto(6, -0.5, 1, 4), TrialSignDaysDto(27, 0.0, 2, 2)), numbers(Sign.COMPLAINTS, TrialSignDaysDto(0, null, 0, 0), TrialSignDaysDto(27, 0.0, 2, 2)),
            ),
            emptyList(), emptyList(),
        )
        val worse = texts.rows(part, result("WORSE", Sign.ENERGY, clear = listOf(TrialClearSignDto("NIGHT", false))))
        assertEquals(
            listOf(TrialRow("Average energy", "−1.3", "0", true), TrialRow("more thirst", "4 of 6", "3 of 27", false), TrialRow("better night", "4 of 6", "2 of 27", true), TrialRow("more complaints", "–", "2 of 27", false)),
            worse,
        )
        assertEquals("less thirst", texts.rows(part, result("BETTER"))[1].label)
        assertEquals(1, texts.rows(part.copy(days = listOf(day.copy(thirst = null))), result("WORSE")).size, "whoever never answers in the evening has only the energy")
        assertEquals("You also ate it on 3 of the days it is compared with. That makes a difference look smaller than it is.", texts.alike(oats, part.copy(alike = 3)))
        assertNull(texts.alike(oats, part))
        assertNull(texts.alike(trial(TrialKind.Habit, "Walk", "2026-10-24", "2026-10-28"), part.copy(alike = 3)))
        assertEquals(
            "What else changed in that time: Famotidine (Thu 5 Nov), challenge Oats (Fri 6 Nov), trial Famotidine 12.5\u00a0mg on the same days (Sat 24 Oct)",
            texts.others(listOf(TrialOtherDto("MEDICATION", "2026-11-05", "fam"), TrialOtherDto("CHALLENGE", "2026-11-06", "oats"), TrialOtherDto("TRIAL", "2026-10-24", dose.id, dose)), catalog),
        )
    }

    @Test
    fun `reasons to talk to a doctor`() {
        fun reason(kind: String, grade: Int?) = SafetyReasonDto(kind, 0, "2026-11-19", grade, emptyList(), null, null, null)
        assertEquals(
            listOf("Grade 3 reaction on 19 Nov 2026, during a trial", "Airways/circulation on 19 Nov 2026", "Grade 4 reaction on 19 Nov 2026, noted as a suspect", "Airways/circulation on 19 Nov 2026, in a challenge"),
            listOf(reason("TRIAL_REACTION", 3), reason("CRITICAL_SYMPTOM", 1), reason("LINKED_EPISODE", 4), reason("CHALLENGE_SEVERE", null)).map(texts::reason),
        )
        assertEquals("Grade 3 reaction on 19 Nov 2026", texts.reaction(reason("TRIAL_REACTION", 3)))
    }

    @Test
    fun `what was tried before a reaction, by its last day in that time`() {
        fun day(date: String, day: Int, done: Boolean = true) = TrialDayDto(oats, date, 1, day, 5, done, timestamp = null)
        assertEquals("Oats (day 3 of 5)", texts.summary(listOf(day("2026-10-25", 2), day("2026-10-26", 3), day("2026-10-27", 4, done = false)), catalog))
        assertNull(texts.summary(listOf(day("2026-10-25", 2, done = false)), catalog))
    }
}
