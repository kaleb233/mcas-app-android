package io.github.kaleb233.mcas.ui.entry

import com.mcas.core.Rules
import io.github.kaleb233.mcas.TestData
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** Sheet rules: times, the night, and the limits of core.Rules – the same the server checks. */
class DraftsTest {
    private val zone = TestData.ZONE
    private val day = LocalDate.of(2026, 11, 20)
    private fun ms(date: LocalDate, time: String) = LocalDateTime.of(date, LocalTime.parse(time)).atZone(zone).toInstant().toEpochMilli()
    private val none = Identity()

    @Test
    fun `an unchanged time keeps its seconds, a changed one starts at the full minute`() {
        val stored = ms(day, "14:30:42")
        val time = EntryTime.of(stored, zone)
        assertEquals("14:30", time.time)
        assertEquals(stored, time.timestamp(zone))
        assertEquals(ms(day, "14:31"), time.with(time = LocalTime.of(14, 31)).timestamp(zone))
        assertEquals(stored, time.with(time = LocalTime.of(14, 31)).with(time = LocalTime.of(14, 30)).timestamp(zone))
    }

    @Test
    fun `new entries start now today and at noon on earlier days`() {
        assertEquals(TestData.NOW, EntryTime.default(day, TestData.NOW, zone).timestamp(zone))
        assertEquals(ms(day.minusDays(3), "12:00"), EntryTime.default(day.minusDays(3), TestData.NOW, zone).timestamp(zone))
    }

    @Test
    fun `wake-ups after midnight belong to the evening's night`() {
        val night = NightDraft(evening = "2026-11-19", time = "03:10", volume = "150")
        val input = night.input(zone, none)
        assertEquals("2026-11-19", input.date)
        assertEquals(ms(day, "03:10"), input.wakeTime)
        assertEquals(150, input.drinkVolumeMl)
        assertEquals(ms(day.minusDays(1), "23:40"), night.copy(time = "23:40").input(zone, none).wakeTime)
        assertNull(night.copy(volume = "0").input(zone, none).drinkVolumeMl, "0 ml means nothing drunk")
        val stored = ms(day, "03:10:27")
        assertEquals(stored, night.copy(original = stored).input(zone, none).wakeTime)
        assertEquals(setOf(Issue.NightVolumeRange), assertFailsWith<Invalid> { night.copy(volume = "5000").input(zone, none) }.issues)
    }

    @Test
    fun `drinks need an amount within the rules and send no empty comment`() {
        val drink = DrinkDraft(EntryTime(day.toString(), "10:00"), volume = "250", comment = "  ")
        val input = drink.input(day, zone, Identity(id = "x", createdAt = 1))
        assertEquals(250, input.volumeMl)
        assertNull(input.comment)
        assertEquals("x", input.id)
        assertEquals(1L, input.createdAt)
        for (volume in listOf("", "0", "5001", "abc")) {
            assertEquals(setOf(Issue.VolumeRange), assertFailsWith<Invalid> { drink.copy(volume = volume).input(day, zone, none) }.issues, volume)
        }
        val tooLong = "x".repeat(Rules.COMMENT_MAX + 1)
        assertEquals(setOf(Issue.CommentTooLong), assertFailsWith<Invalid> { drink.copy(comment = tooLong).input(day, zone, none) }.issues)
    }

    @Test
    fun `doses accept a decimal comma`() {
        val medication = MedicationDraft(EntryTime(day.toString(), "08:00"), "med", dose = "2,5")
        assertEquals(2.5, medication.input(day, zone, none).dose)
        assertNull(medication.copy(dose = "").input(day, zone, none).dose)
        assertEquals(setOf(Issue.DoseInvalid), assertFailsWith<Invalid> { medication.copy(dose = "viel").input(day, zone, none) }.issues)
        assertEquals(setOf(Issue.MedicationMissing), assertFailsWith<Invalid> { medication.copy(medicationId = null).input(day, zone, none) }.issues)
    }

    @Test
    fun `vitals need one value and blood pressure only as a pair, systolic above diastolic`() {
        val empty = VitalDraft(EntryTime(day.toString(), "08:00"))
        assertEquals(setOf(Issue.VitalsNeedOne), assertFailsWith<Invalid> { empty.input(day, zone, none) }.issues)
        assertEquals(setOf(Issue.BloodPressurePair), assertFailsWith<Invalid> { empty.copy(systolic = "120").input(day, zone, none) }.issues)
        assertEquals(setOf(Issue.BloodPressurePair), assertFailsWith<Invalid> { empty.copy(systolic = "80", diastolic = "80").input(day, zone, none) }.issues)
        assertEquals(setOf(Issue.HeartRateRange), assertFailsWith<Invalid> { empty.copy(heartRate = "300").input(day, zone, none) }.issues)
        val ok = empty.copy(heartRate = "74", systolic = "118", diastolic = "76").input(day, zone, none)
        assertEquals(Triple(74, 118, 76), Triple(ok.heartRate, ok.systolic, ok.diastolic))
        assertNull(ok.spo2)
    }

    @Test
    fun `a reaction cannot end before it starts`() {
        val start = EntryTime(day.toString(), "22:00")
        val draft = ReactionDraft(start, end = EntryTime(day.toString(), "21:00"))
        assertEquals(setOf(Issue.EndBeforeStart), assertFailsWith<Invalid> { draft.input(day, zone, none) }.issues)
        val overnight = draft.copy(end = EntryTime(day.plusDays(1).toString(), "01:30")).input(day, zone, none)
        assertEquals(ms(day.plusDays(1), "01:30"), overnight.endTime)
        assertEquals(2, overnight.grade, "grade 2 by default, as in the web app")
    }

    @Test
    fun `symptoms need one pick and a duration within the rules`() {
        val draft = SymptomDraft(EntryTime(day.toString(), "14:30"))
        assertEquals(setOf(Issue.SymptomsMissing), assertFailsWith<Invalid> { draft.validate() }.issues)
        val picked = draft.copy(picked = mapOf("flush" to 3, "itching" to 0))
        picked.validate()
        assertEquals(3, picked.input("flush", day, zone, none).severity)
        assertEquals(setOf(Issue.DurationRange), assertFailsWith<Invalid> { picked.copy(duration = "0").validate() }.issues)
    }

    @Test
    fun `tags without time carry no timestamp`() {
        val draft = TagDraft(EntryTime(day.toString(), "15:00"), listOf("a", "b"), withTime = false)
        assertNull(draft.input("a", day, zone, none).timestamp)
        assertEquals(ms(day, "15:00"), draft.copy(withTime = true).input("b", day, zone, none).timestamp)
        assertEquals(setOf(Issue.TagsMissing), assertFailsWith<Invalid> { draft.copy(tagIds = emptyList()).validate() }.issues)
    }
}
