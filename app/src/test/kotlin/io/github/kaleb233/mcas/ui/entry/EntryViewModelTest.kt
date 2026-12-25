package io.github.kaleb233.mcas.ui.entry

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import com.mcas.core.Ids
import com.mcas.core.api.DayDetailDto
import com.mcas.core.api.DrinkDto
import com.mcas.core.api.DrinkInput
import com.mcas.core.api.Endpoints
import com.mcas.core.api.NightEntryDto
import com.mcas.core.api.NightEntryInput
import com.mcas.core.api.StandingIntakeDto
import com.mcas.core.api.SymptomEntryDto
import com.mcas.core.api.SymptomEntryInput
import io.github.kaleb233.mcas.FakeApi
import io.github.kaleb233.mcas.appScope
import io.github.kaleb233.mcas.MainDispatcherRule
import io.github.kaleb233.mcas.Notice
import io.github.kaleb233.mcas.TestData
import io.github.kaleb233.mcas.client.Answer
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.testGraph
import io.github.kaleb233.mcas.ui.EntryKind
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Safe saving in the sheets (ADR 0018 on the phone): client ids, resending, several rows, edits and deletes. */
@OptIn(ExperimentalCoroutinesApi::class)
class EntryViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val day = LocalDate.of(2026, 11, 20)
    private val api = FakeApi()
    private val notices = mutableListOf<Notice>()

    private fun drinkDto(input: DrinkInput, id: String = input.id!!, rev: Long = 1) =
        DrinkDto(id, input.date, input.timestamp, input.containerId, input.volumeMl, input.isNight, input.comment, rev, TestData.NOW, TestData.NOW)

    private suspend fun TestScope.open(kind: EntryKind, id: String? = null, handle: SavedStateHandle = SavedStateHandle()): EntryViewModel {
        val graph = testGraph(api, appScope())
        graph.session.load()
        graph.appScope.launch { graph.notices.collect { notices += it } }
        return EntryViewModel(graph, handle, kind, day, id).also { advanceUntilIdle() }
    }

    @Test
    fun `a new entry carries the client id and creation time fixed when the sheet opened`() = runTest {
        api.on(Endpoints.drinks.create) { drinkDto(it.input as DrinkInput) }
        val vm = open(EntryKind.Drink)
        vm.edit { (it as DrinkDraft).copy(volume = "300") }
        vm.save()
        advanceUntilIdle()

        val sent = api.callsTo(Endpoints.drinks.create).single().input as DrinkInput
        assertTrue(Ids.isValid(sent.id!!))
        assertEquals(TestData.NOW, sent.createdAt)
        assertEquals(TestData.NOW, sent.timestamp, "today: now, to the second")
        assertEquals(300, sent.volumeMl)
        assertTrue(vm.state.value.done)
        assertEquals(listOf<Notice>(Notice.Saved()), notices)
    }

    @Test
    fun `whoever leaves with Back while it is being saved hears that it failed`() = runTest {
        val answer = CompletableDeferred<Unit>()
        api.on(Endpoints.drinks.create) { answer.await(); McasException(Problem.Server(400, "validation")) }
        val vm = open(EntryKind.Drink)
        vm.edit { (it as DrinkDraft).copy(volume = "300") }
        vm.save()
        advanceUntilIdle()
        // Android clears the view model without asking it.
        ViewModelStore().also { it.put("vm", vm) }.clear()
        answer.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf<Notice>(Notice.Failed(Problem.Server(400, "validation"))), notices)
    }

    @Test
    fun `the medication sheet knows what counts by itself that day`() = runTest {
        val planned = StandingIntakeDto("med-1", "p1", "2026-11-20", "08:00", TestData.NOW + 1_800_000, true, 10.0, 10.0, "08:00", 0)
        api.on(Endpoints.day) { emptyDay().copy(standing = listOf(planned)) }
        assertEquals(listOf(planned), open(EntryKind.Medication).state.value.standing)
        assertEquals(emptyList(), open(EntryKind.Drink).state.value.standing)

        // Without an answer there is no hint, and the sheet works as ever.
        api.on(Endpoints.day) { McasException(Problem.Unreachable) }
        val vm = open(EntryKind.Medication)
        assertEquals(emptyList(), vm.state.value.standing)
        assertEquals(null, vm.state.value.problem)
    }

    @Test
    fun `after a lost answer only the same data goes out again, also after the app was stopped`() = runTest {
        val outcomes = ArrayDeque<Any>(listOf(McasException(Problem.Timeout(outcomeUnknown = true))))
        api.on(Endpoints.drinks.create) { outcomes.removeFirstOrNull() ?: drinkDto(it.input as DrinkInput) }
        val handle = SavedStateHandle()
        val vm = open(EntryKind.Drink, handle = handle)
        vm.edit { (it as DrinkDraft).copy(volume = "250") }
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.state.value.unknown)
        assertTrue(vm.state.value.locked)
        vm.edit { (it as DrinkDraft).copy(volume = "500") }
        assertEquals("250", (vm.state.value.draft as DrinkDraft).volume, "no change while the outcome is unknown")

        // Android stopped the app; the sheet comes back from its saved state.
        val restored = open(EntryKind.Drink, handle = SavedStateHandle(handle.keys().associateWith { handle.get<Any>(it) }))
        assertTrue(restored.state.value.unknown)
        restored.save()
        advanceUntilIdle()
        val (first, second) = api.callsTo(Endpoints.drinks.create).map { it.input as DrinkInput }
        assertEquals(first, second)
        assertTrue(restored.state.value.done)
    }

    @Test
    fun `several symptoms are saved row by row and a failure does not repeat saved rows`() = runTest {
        val dyspnea = Ids.symptomId("dyspnea")
        var refuse = true
        api.on(Endpoints.symptomEntries.create) { call ->
            val input = call.input as SymptomEntryInput
            if (refuse && input.symptomDefId == dyspnea) McasException(Problem.Server(400, "validation", "severity"))
            else SymptomEntryDto(input.id!!, input.date, input.timestamp, false, input.symptomDefId, input.severity, null, null, null, 1, 0, 0)
        }
        api.on(Endpoints.day) { emptyDay() }
        val vm = open(EntryKind.Symptom)
        val flush = Ids.symptomId("flush")
        vm.edit { (it as SymptomDraft).copy(picked = linkedMapOf(flush to 2, dyspnea to 3)) }
        vm.save()
        advanceUntilIdle()
        assertEquals(setOf(flush), vm.state.value.savedKeys)
        assertEquals(Problem.Server(400, "validation", "severity"), vm.state.value.problem)

        refuse = false
        vm.save()
        advanceUntilIdle()
        val sent = api.callsTo(Endpoints.symptomEntries.create).map { (it.input as SymptomEntryInput).symptomDefId }
        assertEquals(listOf(flush, dyspnea, dyspnea), sent)
        assertTrue(vm.state.value.done)
    }

    @Test
    fun `an edit merges with base rev and edit time and reports fields changed on the web`() = runTest {
        val stored = drinkDto(DrinkInput(day.toString(), TestData.NOW - 3_600_000, volumeMl = 250, id = "drink-1"), rev = 7)
        api.on(Endpoints.day) { emptyDay().copy(drinks = listOf(stored)) }
        api.on(Endpoints.drinks.update) { call -> Answer(drinkDto(call.input as DrinkInput, id = "drink-1", rev = 9), listOf("volumeMl")) }
        val vm = open(EntryKind.Drink, id = "drink-1")
        assertEquals("250", (vm.state.value.draft as DrinkDraft).volume)
        vm.edit { (it as DrinkDraft).copy(comment = "Leitungswasser") }
        vm.save()
        advanceUntilIdle()

        val call = api.callsTo(Endpoints.drinks.update).single()
        val input = call.input as DrinkInput
        assertEquals(mapOf("id" to "drink-1"), call.path)
        assertEquals(7L, input.baseRev)
        assertEquals(stored.timestamp, input.timestamp, "an unchanged time keeps its seconds")
        assertEquals(TestData.NOW, call.editedAt)
        assertEquals(listOf<Notice>(Notice.Saved(listOf("volumeMl"))), notices)
    }

    @Test
    fun `deleting asks twice and sends the base rev`() = runTest {
        val stored = drinkDto(DrinkInput(day.toString(), TestData.NOW, volumeMl = 250, id = "drink-1"), rev = 7)
        api.on(Endpoints.day) { emptyDay().copy(drinks = listOf(stored)) }
        api.on(Endpoints.drinks.delete) { Unit }
        val vm = open(EntryKind.Drink, id = "drink-1")
        vm.delete()
        assertTrue(vm.state.value.confirmingDelete)
        assertEquals(emptyList(), api.callsTo(Endpoints.drinks.delete))
        vm.delete()
        advanceUntilIdle()
        assertEquals(mapOf("baseRev" to "7"), api.callsTo(Endpoints.drinks.delete).single().query)
        assertEquals(listOf<Notice>(Notice.Deleted()), notices)
    }

    @Test
    fun `send again after a delete without an answer repeats the delete, never a change`() = runTest {
        val stored = drinkDto(DrinkInput(day.toString(), TestData.NOW, volumeMl = 250, id = "drink-1"), rev = 7)
        api.on(Endpoints.day) { emptyDay().copy(drinks = listOf(stored)) }
        val outcomes = ArrayDeque<Any>(listOf(McasException(Problem.Timeout(outcomeUnknown = true))))
        api.on(Endpoints.drinks.delete) { outcomes.removeFirstOrNull() ?: Unit }
        val vm = open(EntryKind.Drink, id = "drink-1")
        vm.delete()
        vm.delete()
        advanceUntilIdle()
        assertTrue(vm.state.value.unknown)

        vm.save() // the sheet's "send again"
        advanceUntilIdle()
        assertEquals(2, api.callsTo(Endpoints.drinks.delete).size)
        assertEquals(emptyList(), api.callsTo(Endpoints.drinks.update))
        assertTrue(vm.state.value.done)
        assertEquals(listOf<Notice>(Notice.Deleted()), notices)
    }

    @Test
    fun `an entry deleted elsewhere closes the sheet with a hint`() = runTest {
        val stored = drinkDto(DrinkInput(day.toString(), TestData.NOW, volumeMl = 250, id = "drink-1"))
        api.on(Endpoints.day) { emptyDay().copy(drinks = listOf(stored)) }
        api.on(Endpoints.drinks.update) { McasException(Problem.Server(409, "deleted")) }
        val vm = open(EntryKind.Drink, id = "drink-1")
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.state.value.done)
        assertEquals(listOf<Notice>(Notice.GoneMeanwhile), notices)
    }

    @Test
    fun `invalid input never reaches the server`() = runTest {
        val vm = open(EntryKind.Drink)
        vm.edit { (it as DrinkDraft).copy(volume = "0") }
        vm.save()
        advanceUntilIdle()
        assertEquals(setOf(Issue.VolumeRange), vm.state.value.issues)
        assertEquals(emptyList(), api.callsTo(Endpoints.drinks.create))
    }

    @Test
    fun `a night logged in the morning is about the night that just ended`() = runTest {
        api.on(Endpoints.nightEntries.create) { call ->
            val input = call.input as NightEntryInput
            NightEntryDto(input.id!!, input.date, input.wakeTime, input.drinkVolumeMl, input.comment, 1, 0, 0)
        }
        val vm = open(EntryKind.Night)
        assertEquals(day.minusDays(1).toString(), (vm.state.value.draft as NightDraft).evening)
        vm.save()
        advanceUntilIdle()
        val sent = api.callsTo(Endpoints.nightEntries.create).single().input as NightEntryInput
        assertEquals("2026-11-19", sent.date)
        assertEquals(day.atTime(3, 0).atZone(TestData.ZONE).toInstant().toEpochMilli(), sent.wakeTime)
    }

    private fun emptyDay() = DayDetailDto(
        day.toString(), null, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(),
        emptyList(), emptyList(),
    )
}
