package io.github.kaleb233.mcas.client

import com.mcas.core.Ids
import com.mcas.core.Rules
import com.mcas.core.api.ApplyVerdictInput
import com.mcas.core.api.DrinkDto
import com.mcas.core.api.DrinkInput
import com.mcas.core.api.Endpoints
import com.mcas.core.api.EpisodeInput
import com.mcas.core.api.ErrorCodes
import com.mcas.core.api.FoodInput
import com.mcas.core.api.IntakeExceptionInput
import com.mcas.core.api.MealInput
import com.mcas.core.api.MedicationDefInput
import com.mcas.core.api.ProfileContactDto
import com.mcas.core.api.ProfileDiagnosisDto
import com.mcas.core.api.ProfileDto
import com.mcas.core.api.ProfileInput
import com.mcas.core.api.Protocol
import com.mcas.core.api.ScheduleChangeInput
import com.mcas.core.api.ScheduleInput
import com.mcas.core.api.ScheduleResumeInput
import com.mcas.core.api.ScheduleStopInput
import com.mcas.core.api.TagInput
import com.mcas.core.api.TrialDayInput
import com.mcas.core.api.TrialEndInput
import com.mcas.core.api.TrialInput
import com.mcas.core.api.TrialStartInput
import com.mcas.core.api.TrialVerdictInput
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Test

/** The stored profile as the input that keeps it, on its own rev. */
fun ProfileDto.asInput() = ProfileInput(
    name, birthDate, bloodType, diagnoses, intolerances, emergencyMeds, contacts, doctors,
    emergencyPlan, emergencyPlanAuthor, emergencyPlanDate, anesthesiaNotes, notes, baseRev = rev,
)

/**
 * What every [McasApi] keeps, whether the paired server answers ([RemoteApi], run against the real server in the
 * integration tests) or the phone's own database (`LocalApi`, module `:local`): creates that may be repeated, merging
 * with someone else's edits, check-in, final deletes, catalogue entries in use, the regular medication, trials and the profile.
 * Each test writes on days of its own, so a server shared by all tests keeps them apart.
 */
abstract class ApiContract {
    /** The API as the phone uses it. */
    protected abstract val phone: McasApi

    /** Someone else changing the same data in between: the web app, or another screen on the phone. */
    protected abstract val other: McasApi

    /** The zone the server counts days in. */
    protected open val zone: ZoneId = ZoneId.of("Europe/Berlin")

    private fun at(day: LocalDate, hour: Int, minute: Int = 0): Long = day.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    private fun created(): Long = System.currentTimeMillis() - 60_000

    /** A moment after everything written so far: the phone's edit is the newer one. */
    private fun later(): Long {
        Thread.sleep(5)
        return System.currentTimeMillis()
    }

    private fun drink(day: LocalDate, volume: Int = 250, comment: String? = null, id: String = Ids.newId(), baseRev: Long? = null) = DrinkInput(
        date = day.toString(),
        timestamp = at(day, 9, 30),
        volumeMl = volume,
        comment = comment,
        id = id,
        createdAt = if (baseRev == null) created() else null,
        baseRev = baseRev,
    )

    private suspend fun drinksOn(day: LocalDate): List<DrinkDto> = phone.get(Endpoints.day, path = mapOf("date" to day.toString())).drinks

    /** The error code of a refused call; a refusal is a known outcome. */
    private inline fun refused(block: () -> Unit): String {
        val problem = assertFailsWith<McasException>(block = block).problem
        assertTrue(problem is Problem.Server, "$problem")
        assertFalse(problem.outcomeUnknown, "a refusal leaves nothing unknown: $problem")
        return problem.code
    }

    @Test
    fun `a create repeated with the same id is stored once, with other content it is refused`(): Unit = runBlocking {
        val day = LocalDate.of(2026, 9, 1)
        val input = drink(day)
        val first = phone.create(Endpoints.drinks, input)
        val again = phone.create(Endpoints.drinks, input)
        assertEquals(first, again)
        assertEquals(input.id, first.id)
        assertEquals(input.createdAt, first.createdAt)
        assertEquals(listOf(first), drinksOn(day))
        assertEquals(ErrorCodes.ID_CONFLICT, refused { phone.create(Endpoints.drinks, input.copy(volumeMl = 300)) })
        assertEquals(listOf(first), drinksOn(day))
    }

    @Test
    fun `a change on an older rev is merged with the edits made meanwhile, conflicts are named`(): Unit = runBlocking {
        val day = LocalDate.of(2026, 9, 2)
        val base = phone.create(Endpoints.drinks, drink(day, comment = "Wasser"))
        val meanwhile = other.update(Endpoints.drinks, base.id, drink(day, volume = 300, comment = "Wasser", id = base.id, baseRev = base.rev), later()).value

        // The phone still knows base.rev and changes only the comment: both changes survive.
        val merged = phone.update(Endpoints.drinks, base.id, drink(day, comment = "Leitungswasser", id = base.id, baseRev = base.rev), later())
        assertEquals(emptyList(), merged.conflicts)
        assertEquals(300, merged.value.volumeMl)
        assertEquals("Leitungswasser", merged.value.comment)
        assertTrue(merged.value.rev > meanwhile.rev)

        // Both change the volume: the newer edit (the phone's) wins and the field is named.
        other.update(Endpoints.drinks, base.id, drink(day, volume = 400, comment = "Leitungswasser", id = base.id, baseRev = merged.value.rev), later())
        val newer = phone.update(Endpoints.drinks, base.id, drink(day, volume = 350, comment = "Leitungswasser", id = base.id, baseRev = merged.value.rev), later())
        assertEquals(listOf("volumeMl"), newer.conflicts)
        assertEquals(350, newer.value.volumeMl)

        // An edit made before the other one loses, and is named too. Well before: the server takes the time a request
        // needs for a wrong clock of the phone, so a slow one makes the edit look newer.
        val early = System.currentTimeMillis() - 60_000
        other.update(Endpoints.drinks, base.id, drink(day, volume = 500, comment = "Leitungswasser", id = base.id, baseRev = newer.value.rev), later())
        val older = phone.update(Endpoints.drinks, base.id, drink(day, volume = 450, comment = "Leitungswasser", id = base.id, baseRev = newer.value.rev), early)
        assertEquals(listOf("volumeMl"), older.conflicts)
        assertEquals(500, older.value.volumeMl)
        assertEquals(listOf(older.value), drinksOn(day))
    }

    @Test
    fun `check-in fields are set and cleared one by one, invalid values are refused`(): Unit = runBlocking {
        val day = "2026-09-03"
        val path = mapOf("date" to day)
        val set = phone.call(Endpoints.patchDailyLog, JsonObject(mapOf("energyLevel" to JsonPrimitive(2), "symptomFree" to JsonPrimitive(true))), path, editedAt = later()).value
        assertEquals(Ids.dailyLogId(day), set.id)
        assertEquals(2, set.energyLevel)
        assertEquals(true, set.symptomFree)
        val cleared = phone.call(Endpoints.patchDailyLog, JsonObject(mapOf("symptomFree" to JsonNull)), path, editedAt = later()).value
        assertNull(cleared.symptomFree)
        assertEquals(2, cleared.energyLevel, "other fields stay")
        assertEquals(ErrorCodes.VALIDATION, refused { phone.call(Endpoints.patchDailyLog, JsonObject(mapOf("energyLevel" to JsonPrimitive(7))), path, editedAt = later()) })
        assertEquals(cleared, phone.get(Endpoints.day, path = path).dailyLog)
    }

    @Test
    fun `deletes are final, may be repeated and name a change they override`(): Unit = runBlocking {
        val day = LocalDate.of(2026, 9, 4)
        val input = drink(day)
        val row = phone.create(Endpoints.drinks, input)
        assertEquals(emptyList(), phone.delete(Endpoints.drinks, row.id, row.rev, later()).conflicts)
        phone.delete(Endpoints.drinks, row.id, row.rev, later())
        assertEquals(emptyList(), drinksOn(day))
        assertEquals(ErrorCodes.DELETED, refused { phone.update(Endpoints.drinks, row.id, drink(day, volume = 300, id = row.id, baseRev = row.rev), later()) })
        assertEquals(ErrorCodes.DELETED, refused { phone.create(Endpoints.drinks, input) }, "a repeated create does not bring it back")

        // Deleting on an older rev still deletes, and says that it overrode a change.
        val changed = phone.create(Endpoints.drinks, drink(day, volume = 200))
        other.update(Endpoints.drinks, changed.id, drink(day, volume = 220, id = changed.id, baseRev = changed.rev), later())
        assertEquals(listOf(Protocol.DELETED_AFTER_CHANGE), phone.delete(Endpoints.drinks, changed.id, changed.rev, later()).conflicts)
        assertEquals(emptyList(), drinksOn(day))
    }

    @Test
    fun `a catalogue entry in use is archived instead of deleted, also when only suspected`(): Unit = runBlocking {
        val day = LocalDate.of(2026, 9, 5)
        val suffix = Ids.newId().take(8)
        val suspected = phone.create(Endpoints.foods, FoodInput(name = "Contract suspect $suffix", id = Ids.newId(), createdAt = created()))
        val eaten = phone.create(Endpoints.foods, FoodInput(name = "Contract meal $suffix", id = Ids.newId(), createdAt = created()))
        val tag = phone.create(Endpoints.tags, TagInput(name = "Contract tag $suffix", id = Ids.newId(), createdAt = created()))
        phone.create(Endpoints.meals, MealInput(date = day.toString(), timestamp = at(day, 12), foodIds = listOf(eaten.id), id = Ids.newId(), createdAt = created()))
        val reaction = phone.create(
            Endpoints.episodes,
            EpisodeInput(
                date = day.toString(), startTime = at(day, 14), grade = 2, suspectedFoodIds = listOf(suspected.id),
                suspectedTagIds = listOf(tag.id), id = Ids.newId(), createdAt = created(),
            ),
        )

        // Eaten in a meal or only suspected in a reaction: either way the entry stays.
        assertEquals(ErrorCodes.IN_USE, refused { phone.delete(Endpoints.foods, eaten.id, eaten.rev, later()) })
        assertEquals(ErrorCodes.IN_USE, refused { phone.delete(Endpoints.foods, suspected.id, suspected.rev, later()) })
        assertEquals(ErrorCodes.IN_USE, refused { phone.delete(Endpoints.tags, tag.id, tag.rev, later()) })
        val archived = phone.update(Endpoints.foods, suspected.id, FoodInput(name = suspected.name, isActive = false, baseRev = suspected.rev), later()).value
        assertFalse(archived.isActive)
        assertEquals(archived, phone.get(Endpoints.catalog).foods.single { it.id == suspected.id })

        // Without the reaction nothing uses the suspects any more.
        phone.delete(Endpoints.episodes, reaction.id, reaction.rev, later())
        phone.delete(Endpoints.foods, suspected.id, archived.rev, later())
        phone.delete(Endpoints.tags, tag.id, tag.rev, later())
        val catalog = phone.get(Endpoints.catalog)
        assertTrue(catalog.foods.none { it.id == suspected.id })
        assertTrue(catalog.tags.none { it.id == tag.id })
        assertTrue(catalog.foods.any { it.id == eaten.id }, "still eaten in the meal")
    }

    @Test
    fun `a regular medication counts without entries, its notes and phases are never merged`(): Unit = runBlocking {
        val day = LocalDate.of(2026, 9, 7)
        val name = "Contract regular ${Ids.newId().take(8)}"
        val medication = phone.create(Endpoints.medications, MedicationDefInput(name, id = Ids.newId(), createdAt = created()))
        suspend fun intakes(on: LocalDate) =
            phone.get(Endpoints.day, path = mapOf("date" to on.toString())).standing.filter { it.medicationDefId == medication.id }.map { it.time to it.dose }

        // Taken since the first, counting by itself since the seventh.
        val input = ScheduleInput(
            medication.id, "2026-09-01", dose = 10.0, times = listOf("22:00", "08:00"), countsFrom = at(day, 0), id = Ids.newId(), createdAt = created(),
        )
        val phase = phone.create(Endpoints.schedules, input)
        assertEquals(phase, phone.create(Endpoints.schedules, input))
        assertEquals(emptyList(), intakes(day.minusDays(1)))
        assertEquals(listOf<Pair<String, Double?>>("08:00" to 10.0, "22:00" to 10.0), intakes(day))
        assertEquals(ErrorCodes.SCHEDULE_OVERLAP, refused { phone.create(Endpoints.schedules, input.copy(startDate = "2026-09-30", id = Ids.newId())) })
        assertEquals(ErrorCodes.IN_USE, refused { phone.delete(Endpoints.medications, medication.id, medication.rev, later()) })

        // Left out in the morning. Sent again it is refused: whoever asks has to look whether it had arrived.
        val skipped = IntakeExceptionInput(medication.id, day.toString(), "08:00", taken = false, baseRev = 0)
        val note = phone.call(Endpoints.saveIntakeException, skipped, editedAt = later()).value
        assertEquals(ErrorCodes.STALE, refused { phone.call(Endpoints.saveIntakeException, skipped, editedAt = later()) })
        assertEquals(listOf("08:00" to null, "22:00" to 10.0), intakes(day))
        other.call(Endpoints.saveIntakeException, skipped.copy(taken = true, dose = 5.0, baseRev = note.rev), editedAt = later())
        assertEquals(ErrorCodes.STALE, refused { phone.call(Endpoints.saveIntakeException, skipped.copy(taken = true, baseRev = note.rev), editedAt = later()) })
        assertEquals(listOf<Pair<String, Double?>>("08:00" to 5.0, "22:00" to 10.0), intakes(day))

        // Off since noon two days later, on again two days after that; the same call once more changes nothing.
        val path = mapOf("id" to medication.id)
        val off = ScheduleStopInput(baseRev = phase.rev, at = at(day.plusDays(2), 12), newId = Ids.newId())
        val stopped = phone.call(Endpoints.stopMedication, off, path, editedAt = later()).value
        assertEquals(stopped, phone.call(Endpoints.stopMedication, off, path, editedAt = later()).value)
        val on = ScheduleResumeInput(baseRev = stopped.maxOf { it.rev }, at = at(day.plusDays(4), 12), newId = Ids.newId())
        val resumed = phone.call(Endpoints.resumeMedication, on, path, editedAt = later()).value
        assertEquals(resumed, phone.call(Endpoints.resumeMedication, on, path, editedAt = later()).value)
        assertEquals(listOf<Pair<String, Double?>>("08:00" to 10.0), intakes(day.plusDays(2)))
        assertEquals(emptyList(), intakes(day.plusDays(3)))
        assertEquals(listOf<Pair<String, Double?>>("22:00" to 10.0), intakes(day.plusDays(4)))
        assertEquals(ErrorCodes.STALE, refused { phone.call(Endpoints.stopMedication, off.copy(at = at(day.plusDays(6), 12)), path, editedAt = later()) })

        // Another dose for two days, then as before.
        val last = resumed.maxBy { it.startDate }
        val change = ScheduleChangeInput(
            day.plusDays(6).toString(), dose = 20.0, baseRev = last.rev, newId = Ids.newId(), until = day.plusDays(7).toString(), returnId = Ids.newId(),
        )
        val changed = phone.call(Endpoints.changeSchedule, change, mapOf("id" to last.id), editedAt = later()).value
        assertEquals(changed, phone.call(Endpoints.changeSchedule, change, mapOf("id" to last.id), editedAt = later()).value)
        assertEquals(listOf(10.0, 20.0, 20.0, 10.0), (5L..8L).map { intakes(day.plusDays(it)).last().second })

        // Never true after all: phases go, and their notes with them.
        for (row in phone.get(Endpoints.scheduleList).filter { it.medicationDefId == medication.id }) phone.delete(Endpoints.schedules, row.id, row.rev, later())
        assertEquals(emptyList(), intakes(day))
        phone.delete(Endpoints.medications, medication.id, medication.rev, later())
    }

    @Test
    fun `a trial stands beside the regular medication and is compared, ended and judged`(): Unit = runBlocking {
        val day = LocalDate.of(2026, 9, 21)
        val medication = phone.create(Endpoints.medications, MedicationDefInput("Contract tried ${Ids.newId().take(8)}", id = Ids.newId(), createdAt = created()))
        val phase = phone.create(
            Endpoints.schedules, ScheduleInput(medication.id, "2026-09-01", dose = 10.0, times = listOf("08:00"), countsFrom = at(day.minusDays(10), 0), id = Ids.newId(), createdAt = created()),
        )
        suspend fun doses(vararg days: Long) = days.map { n -> phone.get(Endpoints.day, path = mapOf("date" to day.plusDays(n).toString())).standing.single { it.medicationDefId == medication.id }.dose }

        // Started once, however often it is sent; one at a time.
        val input = TrialInput(
            "DOSE", medicationDefId = medication.id, dose = 20.0, startDate = day.toString(), endDate = day.plusDays(4).toString(), id = Ids.newId(), createdAt = created(), start = TrialStartInput(),
        )
        val trial = phone.create(Endpoints.trials, input)
        assertEquals(trial, phone.create(Endpoints.trials, input))
        assertEquals(listOf<Double?>(10.0, 20.0, 20.0, 10.0), doses(-1, 0, 4, 5))
        val question = mapOf("kind" to "HABIT", "title" to "Walk", "startDate" to day.plusDays(4).toString(), "endDate" to day.plusDays(6).toString())
        assertEquals(trial.id, phone.get(Endpoints.trialCheck, query = question).overlaps?.id)
        assertEquals(ErrorCodes.TRIAL_OVERLAP, refused { phone.create(Endpoints.trials, input.copy(kind = "OMIT", dose = null, id = Ids.newId())) })
        assertEquals(ErrorCodes.IN_USE, refused { phone.delete(Endpoints.medications, medication.id, medication.rev, later()) })

        // Left out on one day here, described there. Whoever ends it has seen what it is now.
        val path = mapOf("id" to trial.id)
        val without = phone.call(Endpoints.setTrialDay, TrialDayInput(false, trial.rev), path + ("date" to day.plusDays(1).toString()), editedAt = later()).value
        assertEquals(listOf<Double?>(20.0, 10.0), doses(0, 1))
        val described = other.update(
            Endpoints.trials, trial.id, input.copy(skippedDates = without.skippedDates, comment = "with water", baseRev = without.rev, id = null, createdAt = null, start = null), later(),
        ).value
        val end = TrialEndInput(day.plusDays(2).toString(), without.rev)
        assertEquals(ErrorCodes.STALE, refused { phone.call(Endpoints.endTrial, end, path, editedAt = later()) })
        val ended = phone.call(Endpoints.endTrial, end.copy(baseRev = described.rev), path, editedAt = later()).value
        assertEquals(ended, phone.call(Endpoints.endTrial, end.copy(baseRev = described.rev), path, editedAt = later()).value, "sent again it changes nothing")
        assertEquals(listOf(day.plusDays(2).toString(), listOf(day.plusDays(1).toString()), "with water"), listOf(ended.endDate, ended.skippedDates, ended.comment))
        assertEquals(listOf<Double?>(20.0, 10.0), doses(2, 3))

        val judged = phone.call(Endpoints.setTrialVerdict, TrialVerdictInput("BETTER", ended.rev), path, editedAt = later()).value
        val report = phone.get(Endpoints.trialReport, path = path)
        assertEquals(listOf(trial.id, "OVER", "BETTER"), report.group.let { listOf(it.trialId, it.state, it.verdict) })
        assertEquals(listOf("TRIAL", "SKIPPED", "TRIAL", "NEXT"), report.parts.single().days.filter { it.date in day.toString()..day.plusDays(3).toString() }.map { it.part })
        assertEquals(ErrorCodes.NO_VERDICT, refused { phone.call(Endpoints.applyTrialVerdict, ApplyVerdictInput(1), path, editedAt = later()) })

        // It never was: with it goes what it made of its days.
        phone.delete(Endpoints.trials, trial.id, judged.rev, later())
        assertEquals(listOf<Double?>(10.0, 10.0), doses(0, 2))
        phone.delete(Endpoints.schedules, phase.id, phase.rev, later())
        phone.delete(Endpoints.medications, medication.id, medication.rev, later())
    }

    @Test
    fun `the profile is saved on its rev, merged with edits made meanwhile and kept within the rules`(): Unit = runBlocking {
        // A new profile has rev 0; the first save creates it.
        val before = phone.get(Endpoints.profile)
        val saved = phone.call(Endpoints.saveProfile, before.asInput().copy(name = "Alex Example", notes = null), editedAt = later()).value
        assertEquals("Alex Example", saved.name)
        assertTrue(saved.rev > before.rev)

        // Someone adds a note; the phone, still on saved.rev, sets the blood type: both survive.
        other.call(Endpoints.saveProfile, saved.asInput().copy(notes = "Latex-free gloves"), editedAt = later())
        val merged = phone.call(Endpoints.saveProfile, saved.asInput().copy(bloodType = "A+"), editedAt = later())
        assertEquals(emptyList(), merged.conflicts)
        assertEquals("A+", merged.value.bloodType)
        assertEquals("Latex-free gloves", merged.value.notes)

        // Both change the note: the newer edit (the phone's) wins and the field is named.
        other.call(Endpoints.saveProfile, merged.value.asInput().copy(notes = "From elsewhere"), editedAt = later())
        val newer = phone.call(Endpoints.saveProfile, merged.value.asInput().copy(notes = "From the phone"), editedAt = later())
        assertEquals(listOf("notes"), newer.conflicts)
        assertEquals("From the phone", newer.value.notes)

        // Sent again with the same edit time (its answer was lost): stored once, nothing named.
        val contact = newer.value.asInput().copy(contacts = listOf(ProfileContactDto("Sam Example", "partner", "+49 30 0000000")))
        val editedAt = later()
        val first = phone.call(Endpoints.saveProfile, contact, editedAt = editedAt)
        val resent = phone.call(Endpoints.saveProfile, contact, editedAt = editedAt)
        assertEquals(emptyList(), resent.conflicts)
        assertEquals(first.value, resent.value)

        // The rules of core: list limits and allowed values.
        val current = resent.value.asInput()
        val diagnoses = List(Rules.Profile.MAX_DIAGNOSES + 1) { ProfileDiagnosisDto("Diagnosis $it", "SUSPECTED", null) }
        assertEquals(ErrorCodes.VALIDATION, refused { phone.call(Endpoints.saveProfile, current.copy(diagnoses = diagnoses), editedAt = later()) })
        assertEquals(ErrorCodes.VALIDATION, refused { phone.call(Endpoints.saveProfile, current.copy(bloodType = "C+"), editedAt = later()) })
        assertEquals(resent.value, phone.get(Endpoints.profile))
    }

    @Test
    fun `days and reactions are listed for the range asked`(): Unit = runBlocking {
        val day = LocalDate.of(2026, 9, 6)
        val drink = phone.create(Endpoints.drinks, drink(day, volume = 330))
        val reaction = phone.create(Endpoints.episodes, EpisodeInput(date = day.toString(), startTime = at(day, 16), grade = 3, id = Ids.newId(), createdAt = created()))
        val range = mapOf("from" to day.toString(), "to" to day.toString())

        val summary = phone.get(Endpoints.days, query = range).single()
        assertEquals(day.toString(), summary.date)
        assertEquals(drink.volumeMl, summary.fluidDayMl)
        val listed = phone.get(Endpoints.episodeList, query = range).single()
        assertEquals(reaction.id, listed.episode.id)
        assertTrue(listed.critical, "grade 3 is one to discuss with a doctor")
        // Only days with data; no test writes in August.
        assertEquals(emptyList(), phone.get(Endpoints.days, query = mapOf("from" to "2026-08-01", "to" to "2026-08-03")))
        assertEquals(ErrorCodes.VALIDATION, refused { phone.get(Endpoints.days, query = mapOf("from" to day.toString(), "to" to day.minusDays(1).toString())) })
    }
}
