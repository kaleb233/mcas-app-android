package io.github.kaleb233.mcas.ui.trials

import com.mcas.core.api.MedicationDefDto
import com.mcas.core.api.ScheduleDto
import com.mcas.core.api.TrialCheckDto
import com.mcas.core.api.TrialStartInput
import io.github.kaleb233.mcas.data.RowSave
import io.github.kaleb233.mcas.ui.standing.asDays
import io.github.kaleb233.mcas.ui.trials.TestTrials.SAFE
import io.github.kaleb233.mcas.ui.trials.TestTrials.SEVERE
import io.github.kaleb233.mcas.ui.trials.TestTrials.group
import io.github.kaleb233.mcas.ui.trials.TestTrials.trial
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the form starts with and accepts, and which trial of a thing it is about. */
class TrialsTest {
    private val today = LocalDate.of(2026, 11, 20)
    private val noon: LocalDateTime = today.atTime(12, 0)
    private val phases = listOf(ScheduleDto("p1", "cet", "2026-11-01", null, 10.0, 2, null, null, 1, 0, 0, listOf("08:00", "22:00")))
    private val checked = TrialCheckDto(SAFE, trials = 0, overlaps = null, freeDays = null, challenge = false)

    private fun new(kind: TrialKind, now: LocalDateTime = noon) = TrialDraft.new(kind, now, "1 portion")

    @Test
    fun `it begins with the first whole day until the person says otherwise`() {
        assertEquals(listOf("2026-11-21", "2026-11-21", "2026-11-21", "2026-11-21", "2026-11-20"), TrialKind.entries.map { new(it).start }, "eight in the morning is over, and so is what was taken this morning")
        assertEquals("2026-11-20", new(TrialKind.Food, today.atTime(7, 30)).start)
        val food = new(TrialKind.Food)
        assertEquals(listOf("2026-11-20", "2026-11-20", "2026-11-21"), listOf("18:00", null, "12:00").map { food.copy(time = it).begun(noon).start })
        // Chosen by the person it stays, whatever they say afterwards.
        val chosen = food.copy(start = "2026-11-20", dated = true)
        assertEquals("2026-11-20", chosen.begun(noon).start)
        assertTrue(chosen.hasPassed(noon.toLocalTime()))
        assertEquals("2026-11-28" to "2026-12-02", food.copy(days = null, until = "2026-11-25").movedTo(LocalDate.of(2026, 11, 28)).let { it.start to it.until })
        assertTrue(food.movedTo(today).dated)
    }

    @Test
    fun `once more is the same thing in the same way`() {
        val again = TrialDraft.again(trial(TrialKind.Medication, "que", "2026-10-01", "2026-10-10", dose = 2.5, times = listOf("08:00", "20:00"), everyDays = 3), noon)
        assertEquals(listOf("que", "2.5", listOf("08:00", "20:00"), "3", 10, listOf(3, 5, 7, 10), "2026-11-21"), again.let { listOf(it.thingId, it.dose, it.times, it.everyDays, it.days, it.lengths, it.start) })
        val food = TrialDraft.again(trial(TrialKind.Food, "oats", "2026-10-01", "2026-10-05", amount = "1 bowl", time = "19:00"), noon)
        assertEquals(listOf("oats", "1 bowl", "19:00", 5, listOf(3, 5, 7), "2026-11-20"), food.let { listOf(it.thingId, it.amount, it.time, it.days, it.lengths, it.start) })
        assertNull(TrialDraft.again(trial(TrialKind.Food, "oats", "2026-10-01", "2026-10-05"), noon).time, "without a time it stays without one")
    }

    @Test
    fun `what keeps it from starting`() {
        fun TrialDraft.wrong(check: TrialCheckDto? = checked) = issues(phases, check, today)
        for (kind in TrialKind.entries) assertTrue(TrialIssue.WhatMissing in new(kind).wrong(), "$kind")
        assertEquals(emptySet(), new(TrialKind.Food).copy(thingId = "oats").wrong())
        assertEquals(emptySet(), new(TrialKind.Habit).copy(title = "Walk").wrong())

        // Something new is not taken regularly, and what is left out or taken in another dose is.
        val medication = new(TrialKind.Medication).copy(thingId = "que", dose = "5")
        assertEquals(emptySet(), medication.wrong())
        assertEquals(setOf(TrialIssue.Unfitting), medication.copy(thingId = "cet").wrong())
        assertEquals(setOf(TrialIssue.DoseInvalid, TrialIssue.TimesMissing, TrialIssue.EveryDaysRange), medication.copy(dose = "0", times = emptyList(), everyDays = "0").wrong())
        assertEquals(setOf(TrialIssue.Unfitting), new(TrialKind.Omit).copy(thingId = "que").wrong())
        assertEquals(emptySet(), new(TrialKind.Omit).copy(thingId = "cet").wrong())
        val dose = new(TrialKind.Dose).copy(thingId = "cet", dose = "10")
        assertEquals(setOf(TrialIssue.SameDose), dose.wrong())
        assertEquals(setOf(TrialIssue.SameDose), dose.copy(times = listOf("08:00", "22:00")).wrong(), "at the usual times it is the same, too")
        assertEquals(emptySet(), dose.copy(times = listOf("12:00")).wrong())
        assertEquals(emptySet(), dose.copy(dose = "20").wrong())

        val food = new(TrialKind.Food).copy(thingId = "oats")
        assertEquals(setOf(TrialIssue.EndMissing), food.copy(days = null).wrong())
        assertEquals(setOf(TrialIssue.EndMissing), food.copy(days = null, until = "2026-11-19").wrong())
        assertEquals(setOf(TrialIssue.TooLong), food.copy(days = null, until = "2027-03-01").wrong())
        assertEquals(setOf(TrialIssue.AmountTooLong, TrialIssue.CommentTooLong), food.copy(amount = "x".repeat(101), comment = "x".repeat(5001)).wrong())
        assertEquals(setOf(TrialIssue.Overlaps), food.wrong(checked.copy(overlaps = trial(TrialKind.Food, "pear", "2026-11-20", "2026-11-22"))))
    }

    @Test
    fun `it goes with the regular medication on every one of its days`() {
        val zone = ZoneId.of("Europe/Berlin")
        fun at(date: String) = LocalDate.parse(date).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        // Switched off at noon, a day belongs to neither: the morning was taken, the evening is not.
        val off = listOf(phases.single().copy(countsUntil = at("2026-11-23"))).asDays(zone)
        assertEquals("2026-11-22" to 0L, off.single().let { it.endDate to it.countsUntil })
        assertEquals("2026-11-22", listOf(phases.single().copy(endDate = "2026-11-22", countsUntil = at("2026-12-05"))).asDays(zone).single().endDate)
        assertEquals(emptyList(), listOf(phases.single().copy(countsUntil = at("2026-11-01"))).asDays(zone))
        val dose = new(TrialKind.Dose).copy(thingId = "cet", dose = "20", start = "2026-11-20", dated = true, days = 3)
        assertEquals(listOf(true, false), listOf(dose, dose.copy(days = 4)).map { it.fits(off) })
        val again = new(TrialKind.Medication).copy(thingId = "cet", start = "2026-11-23", dated = true)
        assertEquals(listOf(true, false), listOf(again, again.copy(start = "2026-11-22")).map { it.fits(off) })
        assertTrue(new(TrialKind.Food).copy(thingId = "oats").fits(off) && dose.copy(thingId = null).fits(off) && dose.copy(days = null).fits(off), "there is nothing to compare yet")
    }

    @Test
    fun `every medication can be found, and what does not go says why`() {
        fun medication(id: String, active: Boolean = true) = MedicationDefDto(id, id, "mg", null, 0, active, null, false, null, null, 1, 0, 0)
        val over = phases.single().copy(id = "p2", medicationDefId = "old", endDate = "2026-11-10")
        fun offers(kind: TrialKind) = listOf(medication("cet"), medication("old"), medication("que"), medication("away", active = false)).map { new(kind).offer(it, phases + over) }
        assertEquals(listOf(Offer.Regular, Offer.Fitting, Offer.Fitting, Offer.Archived), offers(TrialKind.Medication))
        for (kind in listOf(TrialKind.Dose, TrialKind.Omit)) assertEquals(listOf(Offer.Fitting, Offer.NotNow, null, null), offers(kind))
    }

    @Test
    fun `after a severe reaction a doctor has to know, unless it is only written down`() {
        val food = new(TrialKind.Food).copy(thingId = "oats")
        val severe = checked.copy(safety = SEVERE)
        assertEquals(setOf(TrialIssue.ConfirmationMissing), food.issues(phases, severe, today))
        assertEquals(emptySet(), food.copy(confirmedFor = SEVERE.known).issues(phases, severe, today))
        assertEquals(setOf(TrialIssue.ConfirmationMissing), food.copy(confirmedFor = SEVERE.known).issues(phases, checked.copy(safety = SEVERE.copy(known = SEVERE.known + "e2:4")), today), "something came up since")
        val past = food.copy(start = "2026-11-15", dated = true)
        assertEquals(listOf(true, false), listOf(past.isPast(today), past.copy(days = 7).isPast(today)))
        assertEquals(emptySet(), past.issues(phases, severe, today))
        assertEquals(setOf(TrialIssue.ConfirmationMissing), past.copy(days = 7).issues(phases, severe, today), "it goes on today")
    }

    @Test
    fun `only what belongs to the kind goes out`() {
        val row = RowSave("main", "id", 7)
        val food = new(TrialKind.Food).copy(thingId = "oats", dose = "5", times = listOf("08:00"), amount = " 1 bowl ", comment = " ", confirmedFor = SEVERE.known).input(row)
        assertEquals(listOf("FOOD", "oats", null, null, null, null, null, "1 bowl", "08:00", null, "id", 7L), food.let { listOf(it.kind, it.foodItemId, it.medicationDefId, it.title, it.dose, it.times, it.everyDays, it.amount, it.time, it.comment, it.id, it.createdAt) })
        assertEquals(TrialStartInput(safetyConfirmed = true, safetyConfirmedFor = SEVERE.known), food.start)
        val dose = new(TrialKind.Dose).copy(thingId = "cet", dose = "2,5").input(row)
        assertEquals(listOf("DOSE", null, "cet", 2.5, emptyList<String>(), null, null, "2026-11-21", "2026-11-25"), dose.let { listOf(it.kind, it.foodItemId, it.medicationDefId, it.dose, it.times, it.everyDays, it.time, it.startDate, it.endDate) })
        assertEquals(listOf(listOf("08:00"), 1), new(TrialKind.Medication).copy(thingId = "que", dose = "5").input(row).let { listOf(it.times, it.everyDays) })
        assertEquals(listOf("Walk", null, null), new(TrialKind.Habit).copy(title = " Walk ").input(row).let { listOf(it.title, it.times, it.amount) })
    }

    @Test
    fun `corrected to begin today, it says what of today counts`() {
        val noon = today.atTime(12, 0)
        val food = trial(TrialKind.Food, "oats", "2026-11-22", "2026-11-24", time = "08:00")
        val moved = food.toEditDraft().copy(start = "$today")
        assertNull(food.toEditDraft().countsToday(food, noon))
        assertEquals(CountsToday.EatenAlready, moved.countsToday(food, noon))
        for (time in listOf("18:00", null)) assertNull(moved.copy(time = time).countsToday(food, noon))
        val running = trial(TrialKind.Food, "oats", "$today", "2026-11-24", time = "18:00")
        assertNull(running.toEditDraft().copy(end = "2026-11-25").countsToday(running, noon))
        assertEquals(CountsToday.EatenAlready, running.toEditDraft().copy(time = "08:00").countsToday(running, noon))
        val dose = trial(TrialKind.Dose, "cet", "2026-11-22", "2026-11-24", dose = 5.0)
        assertEquals(CountsToday.FromNow, dose.toEditDraft().copy(start = "$today").countsToday(dose, noon))
        val begun = trial(TrialKind.Dose, "cet", "2026-11-19", "2026-11-24", dose = 5.0)
        assertNull(begun.toEditDraft().copy(start = "$today").countsToday(begun, noon), "from the morning on")
        assertEquals(CountsToday.FromNow, begun.copy(held = true).let { it.toEditDraft().copy(start = "$today").countsToday(it, noon) })
    }

    @Test
    fun `a correction keeps what the form does not show`() {
        val stored = trial(TrialKind.Food, "oats", "2026-11-10", "2026-11-14", amount = "1 bowl", time = "08:00", skipped = listOf("2026-11-11", "2026-11-14"), verdict = "UNCLEAR", rev = 9)
        val draft = stored.toEditDraft()
        assertEquals(emptySet(), draft.issues(TrialKind.Food))
        val input = draft.copy(end = "2026-11-13", time = null).input(stored)
        // What was said about a day stays with it: it may be one of the trial again.
        assertEquals(listOf("oats", "2026-11-13", "1 bowl", null, listOf("2026-11-11", "2026-11-14"), "UNCLEAR", 9L), input.let { listOf(it.foodItemId, it.endDate, it.amount, it.time, it.skippedDates, it.verdict, it.baseRev) })
        assertNull(input.start, "nothing is started")
        assertEquals(TrialStartInput(safetyConfirmed = true, safetyConfirmedFor = SEVERE.known) to null, draft.copy(confirmedFor = SEVERE.known).input(stored).let { it.start to it.safetyConfirmedAt })
        assertEquals(setOf(TrialEditIssue.TooLong), draft.copy(start = "2026-07-01").issues(TrialKind.Food))
        assertEquals(setOf(TrialEditIssue.TitleMissing), draft.copy(title = " ").issues(TrialKind.Habit))

        val medication = trial(TrialKind.Medication, "que", "2026-11-10", "2026-11-14", dose = 2.5, times = listOf("08:00"), everyDays = 2)
        val dosed = medication.toEditDraft()
        assertEquals(setOf(TrialEditIssue.DoseInvalid, TrialEditIssue.TimesMissing, TrialEditIssue.EveryDaysRange), dosed.copy(dose = "", times = emptyList(), everyDays = "x").issues(TrialKind.Medication))
        assertEquals(emptySet(), dosed.copy(times = emptyList()).issues(TrialKind.Dose), "another dose at the usual times")
        assertEquals(listOf(5.0, listOf("08:00"), 2), dosed.copy(dose = "5").input(medication).let { listOf(it.dose, it.times, it.everyDays) })
        assertNull(trial(TrialKind.Omit, "cet", "2026-11-10", "2026-11-14").let { it.toEditDraft().input(it).dose })
    }

    @Test
    fun `what goes on comes before what is planned after it`() {
        val (planned, running, first) = listOf("2026-12-10" to "2026-12-12", "2026-11-18" to "2026-11-22", "2026-10-01" to "2026-10-05").map { (from, to) -> trial(TrialKind.Food, "oats", from, to) }
        val group = group(planned, running, first, state = "RUNNING", current = running)
        assertEquals(running, group.current)
        assertEquals(listOf(first), group.over(today))
        assertEquals(listOf(running, first), group.over(LocalDate.of(2026, 11, 23)))
        // Ended during its last day, it is over right then.
        val ended = trial(TrialKind.Food, "oats", "2026-11-18", "2026-11-20", endsAt = 1)
        assertEquals(listOf(ended, first), group(planned, ended, first, state = "WAITING", current = ended).over(today))
        // One that does not begin is never over, however long ago it would have ended.
        assertEquals(listOf(running, first), group.copy(trials = listOf(planned.copy(held = true), running, first)).over(LocalDate.of(2027, 1, 1)))
        assertEquals(TrialState.Held to TrialState.Planned.section, group(planned.copy(held = true), state = "HELD").let { TrialState.of(it) to TrialState.of(it).section })
        assertEquals(TrialState.Over, TrialState.of(group.copy(state = "SOMETHING_NEW")))
    }

    @Test
    fun `a severe reaction during the trial says stop, one before it to talk first`() {
        val (planned, running) = listOf("2026-12-10" to "2026-12-12", "2026-11-18" to "2026-11-22").map { (from, to) -> trial(TrialKind.Food, "oats", from, to) }
        val group = group(planned, running, state = "RUNNING", current = running, safety = SEVERE)
        assertEquals(listOf(SafetyStage.Stop, null), listOf(running, planned).map(group::stage))
        val before = group.copy(safety = SEVERE.copy(reasons = SEVERE.reasons.map { it.copy(trialId = "oats/2026-08-01") }))
        assertEquals(SafetyStage.Before, before.stage(running))
        assertEquals(listOf(SafetyStage.Before, SafetyStage.Held), listOf(running, planned.copy(held = true)).map(before::stage))
        for (state in listOf("WAITING", "OVER", "PLANNED")) assertNull(group.copy(state = state).stage(running), state)
    }

    @Test
    fun `which medications are tried now`() {
        val dose = trial(TrialKind.Dose, "cet", "2026-11-18", "2026-11-22", dose = 20.0)
        val oats = trial(TrialKind.Food, "oats", "2026-11-18", "2026-11-22")
        assertEquals(listOf(dose), listOf(group(oats, state = "RUNNING"), group(dose, state = "RUNNING"), group(dose, state = "HELD"), group(dose, state = "WAITING")).triedMedications(phases))
        // Not taken at all any more, it is not taken in another dose either. Something new needs no plan.
        val new = trial(TrialKind.Medication, "que", "2026-11-18", "2026-11-22", dose = 5.0)
        assertEquals(listOf(new), listOf(group(dose, state = "RUNNING"), group(new, state = "RUNNING")).triedMedications(emptyList()))
        assertEquals(listOf(true, false, false), listOf(SEVERE, SEVERE.copy(confirmed = true), SAFE).map { group(oats, safety = it).unconfirmed })
        assertFalse(TrialKind.Habit.ofMedication)
        assertEquals(TrialKind.Habit, TrialKind.of("SOMETHING_NEW"))
    }
}
