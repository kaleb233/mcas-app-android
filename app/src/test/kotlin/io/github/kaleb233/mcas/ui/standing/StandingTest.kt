package io.github.kaleb233.mcas.ui.standing

import com.mcas.core.Rules
import com.mcas.core.api.ScheduleDto
import com.mcas.core.api.StandingIntakeDto
import io.github.kaleb233.mcas.TestData
import io.github.kaleb233.mcas.data.RowSave
import io.github.kaleb233.mcas.ui.components.nextTime
import io.github.kaleb233.mcas.ui.screens.StandingActions
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the app reads out of the phases, and what the form makes of what was typed (rules of the web app's `lib/standing.ts`). */
class StandingTest {
    private val today = LocalDate.of(2026, 11, 20)

    private fun phase(id: String = "p1", start: String = "2026-11-01", end: String? = null, medication: String = "m1", dose: Double? = 10.0, times: List<String> = listOf("22:00")) =
        ScheduleDto(id, medication, start, end, dose, times.size, 7, "Notiz", 5, 0, 0, times, 1, countsFrom = 1)

    private fun state(vararg phases: ScheduleDto) =
        regularMedications(phases.toList(), today) { it }.single().let { Triple(it.state, it.phase.id, it.planned.map(ScheduleDto::id)) }

    @Test
    fun `runs on its first and last day, unless it was switched off`() {
        assertEquals(Triple(MedicationState.Running, "p1", emptyList()), state(phase()))
        assertEquals(MedicationState.Running, state(phase(start = "2026-11-20", end = "2026-11-20")).first)
        assertEquals(MedicationState.Paused, state(phase(end = "2026-11-20").copy(countsUntil = 9, paused = true)).first)
        assertEquals(MedicationState.Ended, state(phase(end = "2026-11-20").copy(countsUntil = 9)).first)
        assertEquals(MedicationState.Ended, state(phase(end = "2026-11-19")).first)
    }

    @Test
    fun `knows what comes next`() {
        val later = phase("p2", "2026-12-01")
        assertEquals(Triple(MedicationState.Running, "p1", listOf("p2")), state(later, phase(end = "2026-11-30")))
        assertEquals(Triple(MedicationState.Paused, "p1", listOf("p2")), state(phase(end = "2026-11-18").copy(countsUntil = 9), later))
        assertEquals(Triple(MedicationState.Planned, "p2", listOf("p2")), state(phase(end = "2026-10-31"), later))
        assertEquals(Triple(MedicationState.Planned, "p2", listOf("p2", "p3")), state(phase("p3", "2026-12-05"), later))
    }

    @Test
    fun `of two plans for the same days the later one counts, as in core`() {
        assertEquals("p2", state(phase(), phase("p2", "2026-11-10")).second)
    }

    @Test
    fun `sorts by state and name, and the plan has the version of its newest phase`() {
        val list = listOf(phase(medication = "zinc"), phase("p2", medication = "aspirin").copy(rev = 9), phase("p3", "2026-10-01", "2026-10-31", "aspirin"), phase("p4", end = "2026-11-02", medication = "alpha"))
        val medications = regularMedications(list, today) { it }
        assertEquals(listOf("aspirin", "zinc", "alpha"), medications.map { it.medicationId })
        assertEquals(9, medications.first().rev)
        assertEquals(listOf("p3", "p2"), medications.first().phases.map { it.id })
    }

    @Test
    fun `switching off asks first when something planned would go with it`() {
        val calls = mutableListOf<String>()
        val actions = StandingActions(switch = { id, on -> calls += "$id ${if (on) "on" else "off"}" }, pause = { id, open -> calls += "$id asks, open=$open" })
        val plain = regularMedications(listOf(phase()), today) { it }.single()
        val planned = regularMedications(listOf(phase(end = "2026-11-30"), phase("p2", "2026-12-01")), today) { it }.single()
        actions.toggle(plain, on = false)
        actions.toggle(planned, on = false)
        actions.toggle(planned, on = true)
        assertEquals(listOf("m1 off", "m1 asks, open=true", "m1 on"), calls)
    }

    private fun intake(time: String, at: Long, taken: Boolean = true, dose: Double? = 10.0) = StandingIntakeDto("m1", "p1", "2026-11-20", time, at, taken, dose, 10.0, time, 0)

    @Test
    fun `notices an entry for an intake that counts already`() {
        val hour = 3_600_000L
        val intakes = listOf(intake("08:00", 8 * hour), intake("12:00", 12 * hour, taken = false, dose = null), intake("22:00", 22 * hour))
        assertEquals("08:00", countsAlready(intakes, "m1", 10 * hour)?.time)
        assertNull(countsAlready(intakes, "m1", 10 * hour + 1))
        assertNull(countsAlready(intakes, "m1", 12 * hour), "left out, so an entry says it was taken after all")
        assertNull(countsAlready(intakes, "m2", 8 * hour))
        assertNull(countsAlready(intakes, null, 8 * hour))
        assertEquals(listOf(false, true, true), listOf(intakes[0], intakes[1], intake("08:00", 0, dose = 5.0)).map { it.isDifferent })
    }

    @Test
    fun `offers a free time`() {
        assertEquals(LocalTime.of(8, 0), nextTime(emptyList()))
        assertEquals(LocalTime.of(22, 0), nextTime(listOf(LocalTime.of(8, 0))))
        assertEquals(LocalTime.of(0, 0), nextTime(listOf(8, 12, 18, 22).map { LocalTime.of(it, 0) }))
        assertNotNull(nextTime((0..23).map { LocalTime.of(it, 0) }))
    }

    // ---- The form ------------------------------------------------------------------------------

    private val row = RowSave("main", "00000000-0000-4000-8000-000000000001", createdAt = 1_000)
    private val draft = PhaseDraft("2026-11-01", null, "m1", "2,5", listOf("08:00", "22:00"), everyDays = "2", rampUp = "28", comment = " abends ")

    @Test
    fun `a new medication counts since the moment it is told`() {
        assertTrue(draft.counting(PhaseMode.New, null, today))
        val input = draft.createInput(row, counting = true, since = 5_000)
        assertEquals(listOf<Any?>("m1", "2026-11-01", null, 2.5, 2, 28, "abends"), listOf(input.medicationDefId, input.startDate, input.endDate, input.dose, input.timesPerDay, input.rampUpDays, input.comment))
        assertEquals(listOf<Any?>(row.id, 1_000L, null), listOf(input.id, input.createdAt, input.baseRev))
        assertEquals(listOf<Any?>(listOf("08:00", "22:00"), 2, 5_000L), listOf(input.times, input.everyDays, input.countsFrom))
        assertEquals(0L, draft.createInput(row, counting = false, since = 5_000).countsFrom)
    }

    @Test
    fun `today names what is taken but counts with entries only, until it is entered`() {
        val entries = phase().copy(countsFrom = 0, times = emptyList())
        fun missing(vararg phases: ScheduleDto, known: Set<String> = emptySet()) = withoutEntry(regularMedications(phases.toList(), today) { it }, today, known).map { it.medicationId }
        assertEquals(listOf("m1"), missing(entries, phase("p2", medication = "m2")))
        assertEquals(emptyList(), missing(entries, known = setOf("m1")))
        assertEquals(emptyList(), missing(entries.copy(endDate = "2026-11-19")))
        assertEquals(emptyList(), missing(entries.copy(countsUntil = 5, paused = true)))
        assertEquals(emptyList(), missing(entries.copy(startDate = "2026-11-21")))
        assertEquals(listOf(emptyList(), listOf("m1")), listOf("2026-11-19", "2026-11-18").map { missing(entries.copy(startDate = it, everyDays = 2)) }, "every other day")
    }

    @Test
    fun `today names what was switched off today, not what was before`() {
        fun off(vararg phases: ScheduleDto) = switchedOff(regularMedications(phases.toList(), today) { it }, today, TestData.ZONE).map { it.medicationId }
        fun at(day: String) = LocalDate.parse(day).atTime(9, 0).atZone(TestData.ZONE).toInstant().toEpochMilli()
        assertEquals(listOf("m1"), off(phase(end = "2026-11-20").copy(countsUntil = at("2026-11-20"), paused = true)))
        assertEquals(listOf("m1"), off(phase(end = "2026-11-20").copy(countsUntil = at("2026-11-20")), phase("p2", "2026-11-27")))
        assertEquals(emptyList(), off(phase(end = "2026-11-12").copy(countsUntil = at("2026-11-12"), paused = true)))
        assertEquals(emptyList(), off(phase(end = "2026-11-20").copy(countsUntil = at("2026-11-20"))), "ended is not paused")
        assertEquals(emptyList(), off(phase()))
    }

    @Test
    fun `it counts from the beginning of the day on, but nothing that was entered that day twice`() {
        fun at(time: String) = today.atTime(LocalTime.parse(time)).atZone(TestData.ZONE).toInstant().toEpochMilli()
        fun counting(planned: List<String>, vararg entered: String) = planned.filter { at(it) >= countsSince(entered.map(::at), today, TestData.ZONE) }
        assertEquals(listOf("00:00", "08:00", "22:00"), counting(listOf("00:00", "08:00", "22:00")))
        assertEquals(listOf("14:00", "22:00"), counting(listOf("08:00", "14:00", "22:00"), "08:05"))
        assertEquals(listOf("22:00"), counting(listOf("08:00", "14:00", "22:00"), "07:20", "14:10"))
        // Taken late, or early: it is that intake all the same.
        assertEquals(listOf("22:00"), counting(listOf("08:00", "22:00"), "11:00"))
        assertEquals(emptyList(), counting(listOf("08:00", "18:00"), "16:00"))
    }

    @Test
    fun `what was over before it was set up is told by its entries, what has counted keeps doing so`() {
        val over = draft.copy(end = "2026-11-19")
        assertFalse(over.counting(PhaseMode.New, null, today))
        assertTrue(draft.copy(end = "2026-11-20").counting(PhaseMode.New, null, today))
        assertFalse(over.counting(PhaseMode.Edit, phase().copy(countsFrom = 0), today))
        assertTrue(over.counting(PhaseMode.Edit, phase(), today), "correcting a note must not take away what it has counted")
        assertFalse(draft.copy(counts = false).counting(PhaseMode.Edit, phase(), today))
        assertEquals(listOf(true, false), listOf(phase(), phase().copy(countsFrom = 0)).map { draft.copy(counts = it.countsFrom == 0L).counting(PhaseMode.Change, it, today) }, "a change goes on as before")
    }

    @Test
    fun `correcting keeps when it counts, another last day takes switching off back`() {
        val off = phase(end = "2026-11-18").copy(countsFrom = 7, countsUntil = 9, paused = true)
        val same = off.toDraft().updateInput(off, counting = true, since = 5_000)
        assertTrue(off.says(same))
        assertEquals(listOf<Any?>(7L, 9L, true, 5L), listOf(same.countsFrom, same.countsUntil, same.paused, same.baseRev))
        val open = off.toDraft().copy(end = null).updateInput(off, counting = true, since = 5_000)
        assertEquals(listOf<Any?>(7L, 0L, false), listOf(open.countsFrom, open.countsUntil, open.paused))
        assertFalse(off.says(open))
        assertEquals(5_000L, phase().copy(countsFrom = 0).let { it.toDraft().updateInput(it, counting = true, since = 5_000) }.countsFrom)
        assertEquals(0L, off.toDraft().updateInput(off, counting = false, since = 5_000).countsFrom)
    }

    @Test
    fun `a change starts today, after the first day of the phase and before it ends`() {
        fun start(start: String, end: String?) = phase(start = start, end = end).toChangeDraft(today).start
        assertEquals("2026-11-20", start("2026-11-01", null))
        assertEquals("2026-11-21", start("2026-11-20", null))
        assertEquals("2026-11-10", start("2026-11-01", "2026-11-10"))
        val draft = phase().toChangeDraft(today)
        assertEquals(listOf<Any?>("10", listOf("22:00"), "0", ""), listOf(draft.dose, draft.times, draft.rampUp, draft.comment))
        val input = draft.copy(dose = "20", end = "2026-11-30").changeInput(row, phase())
        assertEquals(listOf<Any?>("2026-11-20", "2026-11-30", 20.0, 5L, row.id), listOf(input.date, input.until, input.dose, input.baseRev, input.newId))
        assertNotNull(input.returnId)
    }

    @Test
    fun `the form says what is missing or wrong`() {
        assertEquals(emptySet(), draft.issues(counting = true))
        assertEquals(setOf(PhaseIssue.MedicationMissing, PhaseIssue.TimesMissing), PhaseDraft("2026-11-01").issues(counting = true))
        assertEquals(emptySet(), draft.copy(times = emptyList(), timesPerDay = "3", dose = "", rampUp = "").issues(counting = false))
        val wrong = draft.copy(
            end = "2026-10-31", dose = "viel", times = emptyList(), timesPerDay = "0", everyDays = "", rampUp = "9999", comment = "x".repeat(Rules.COMMENT_MAX + 1),
        )
        assertEquals(PhaseIssue.entries.toSet() - PhaseIssue.MedicationMissing - PhaseIssue.TimesMissing, wrong.issues(counting = false))
        assertEquals(3, draft.copy(times = emptyList(), timesPerDay = "3").createInput(row, false, 0).timesPerDay)
    }

    @Test
    fun `times are sorted and each there once`() {
        assertEquals(listOf("06:00", "08:00", "22:00"), draft.withTime("06:00").times)
        assertEquals(listOf("08:00", "21:30"), draft.withTime("21:30", instead = "22:00").times)
        assertEquals(listOf("08:00"), draft.withTime("08:00", instead = "22:00").times)
    }

    @Test
    fun `a note is about what was different`() {
        val planned = IntakeDraft.of(intake("22:00", 0))
        assertFalse(planned.changed)
        val skipped = planned.copy(choice = IntakeChoice.Skipped)
        assertTrue(skipped.changed)
        assertEquals(listOf<Any?>(false, null), skipped.input().let { listOf(it.taken, it.dose) })
        val other = planned.copy(choice = IntakeChoice.Other, dose = "5")
        assertEquals(listOf<Any?>(true, 5.0), other.input().let { listOf(it.taken, it.dose) })
        assertTrue(other.changed)
        assertTrue(planned.copy(choice = IntakeChoice.Other, dose = "").invalid)
        assertFalse(planned.copy(choice = IntakeChoice.Other, dose = "10").changed, "the planned dose is no other dose")
        // Stored: from here on it is based on what was saved.
        val stored = other.saved(rev = 8)
        assertFalse(stored.changed)
        assertEquals(8, stored.copy(choice = IntakeChoice.Planned).input().baseRev)
        assertEquals(IntakeChoice.Other to "5", IntakeDraft.of(stored.intake).let { it.choice to it.dose })
        assertEquals(IntakeChoice.Skipped, IntakeDraft.of(skipped.saved(9).intake).choice)
    }
}
