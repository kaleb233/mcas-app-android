package io.github.kaleb233.mcas.ui.profile

import androidx.lifecycle.SavedStateHandle
import com.mcas.core.Rules
import com.mcas.core.api.Endpoints
import com.mcas.core.api.MedicationDefDto
import com.mcas.core.api.ProfileContactDto
import com.mcas.core.api.ProfileDto
import com.mcas.core.api.ProfileInput
import com.mcas.core.api.ProfileMedicationDto
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.FakeApi
import io.github.kaleb233.mcas.MainDispatcherRule
import io.github.kaleb233.mcas.Notice
import io.github.kaleb233.mcas.TestData
import io.github.kaleb233.mcas.appScope
import io.github.kaleb233.mcas.client.Answer
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.testGraph
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The profile editor: loading, the form's rules, the catalogue's names and safe saving (ADR 0018). */
@OptIn(ExperimentalCoroutinesApi::class)
class ProfileViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val api = FakeApi()
    private val notices = mutableListOf<Notice>()
    private var now = TestData.NOW
    private lateinit var graph: AppGraph

    private val stored = ProfileDto(
        "Alex Example", "1990-03-12", "A+", emptyList(), emptyList(), emptyList(), listOf(ProfileContactDto("Sam", "partner", "+49 170 0000000")),
        emptyList(), null, null, null, null, null, 4, TestData.NOW - 86_400_000,
    )

    private fun saved(input: ProfileInput, rev: Long = 5) = ProfileDto(
        input.name, input.birthDate, input.bloodType, input.diagnoses, input.intolerances, input.emergencyMeds, input.contacts, input.doctors,
        input.emergencyPlan, input.emergencyPlanAuthor, input.emergencyPlanDate, input.anesthesiaNotes, input.notes, rev, now,
    )

    private suspend fun TestScope.open(handle: SavedStateHandle = SavedStateHandle()): ProfileViewModel {
        if (!::graph.isInitialized) {
            graph = testGraph(api, appScope(), clock = { now })
            graph.session.load()
            graph.appScope.launch { graph.notices.collect { notices += it } }
            advanceUntilIdle()
        }
        return ProfileViewModel(graph, handle).also { advanceUntilIdle() }
    }

    private fun sent() = api.callsTo(Endpoints.saveProfile).map { it.input as ProfileInput }

    @Test
    fun `the stored profile fills the form, nothing to save yet`() = runTest {
        api.on(Endpoints.profile) { stored }
        val vm = open()
        val state = vm.state.value
        assertEquals(stored.toInput(), state.draft)
        assertEquals(4, state.draft!!.baseRev)
        assertFalse(state.loading)
        assertFalse(state.dirty)
    }

    @Test
    fun `saving sends the cleaned form on the stored rev and closes with the fields changed elsewhere`() = runTest {
        api.on(Endpoints.profile) { stored }
        api.on(Endpoints.saveProfile) { call -> Answer(saved(call.input as ProfileInput), conflicts = listOf("notes")) }
        val vm = open()
        vm.edit { it.copy(name = "  Alex E. ", notes = "Latex gloves only after asking.", contacts = it.contacts + ProfileContactDto(" ", " ", " ")) }
        assertTrue(vm.state.value.dirty)
        now += 60_000
        vm.save()
        advanceUntilIdle()

        val call = api.callsTo(Endpoints.saveProfile).single()
        val input = call.input as ProfileInput
        assertEquals("Alex E.", input.name)
        assertEquals(4, input.baseRev)
        assertEquals(stored.contacts, input.contacts, "the empty row is dropped")
        assertEquals(now, call.editedAt, "the merge knows when the person saved")
        assertTrue(vm.state.value.done)
        assertEquals(listOf<Notice>(Notice.ProfileSaved(listOf("notes"))), notices)
    }

    @Test
    fun `a started row without its required field is shown, nothing is sent`() = runTest {
        api.on(Endpoints.profile) { stored }
        val vm = open()
        vm.edit { it.copy(contacts = it.contacts + ProfileContactDto(" Kim ", null, " "), birthDate = "2026-12-24") }
        vm.save()
        advanceUntilIdle()
        assertEquals(
            setOf(ProfileIssue(ProfileField.ContactPhone, FieldProblem.Missing, 1), ProfileIssue(ProfileField.BirthDate, FieldProblem.Date)),
            vm.state.value.issues,
        )
        assertEquals("Kim", vm.state.value.draft!!.contacts[1].name, "the form shows what is checked")
        assertEquals(emptyList(), sent())

        vm.edit { it.copy(contacts = it.contacts.dropLast(1)) }
        assertEquals(emptySet(), vm.state.value.issues, "editing clears the marks")
    }

    @Test
    fun `the catalogue lends names only, as many as still fit`() = runTest {
        val pens = (1..Rules.Profile.MAX_EMERGENCY_MEDS + 2).map { MedicationDefDto("pen-$it", "Pen $it", "mg", 0.3, it, true, "EMERGENCY", true, null, null, 1, 0, 0) }
        api.on(Endpoints.catalog) { FakeApi.CATALOG.copy(medications = pens) }
        api.on(Endpoints.profile) { stored.copy(emergencyMeds = listOf(ProfileMedicationDto("pen-1", "Pen 1", "0.3 mg", "as in the plan"))) }
        val vm = open()
        vm.takeOverMedications()
        val meds = vm.state.value.draft!!.emergencyMeds
        assertEquals(Rules.Profile.MAX_EMERGENCY_MEDS, meds.size)
        assertEquals(ProfileMedicationDto("pen-1", "Pen 1", "0.3 mg", "as in the plan"), meds.first(), "what was there stays")
        assertTrue(meds.drop(1).all { it.dose == null && it.instructions == null }, "never a dose from the catalogue")
        assertEquals((2..Rules.Profile.MAX_EMERGENCY_MEDS).map { "pen-$it" }, meds.drop(1).map { it.medicationDefId })
    }

    @Test
    fun `without an answer the form is locked and only the same data goes out again`() = runTest {
        api.on(Endpoints.profile) { stored }
        val outcomes = ArrayDeque<Any>(listOf(McasException(Problem.Timeout(outcomeUnknown = true))))
        api.on(Endpoints.saveProfile) { call -> outcomes.removeFirstOrNull() ?: saved(call.input as ProfileInput) }
        val vm = open()
        vm.edit { it.copy(notes = "Carry two pens.") }
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.state.value.unknown)
        assertTrue(vm.state.value.locked)
        assertFalse(vm.state.value.done)

        vm.edit { it.copy(notes = "Something else") }
        assertEquals("Carry two pens.", vm.state.value.draft!!.notes, "locked until the outcome is clear")
        now += 120_000
        vm.save()
        advanceUntilIdle()

        val calls = api.callsTo(Endpoints.saveProfile)
        assertEquals(2, calls.size)
        assertEquals(calls[0].input, calls[1].input)
        assertEquals(calls[0].editedAt, calls[1].editedAt, "the same edit time as the first attempt")
        assertTrue(vm.state.value.done)
        assertEquals(listOf<Notice>(Notice.ProfileSaved()), notices)
    }

    @Test
    fun `a request without an answer survives the app being stopped`() = runTest {
        api.on(Endpoints.profile) { stored }
        val outcomes = ArrayDeque<Any>(listOf(McasException(Problem.ConnectionLost)))
        api.on(Endpoints.saveProfile) { call -> outcomes.removeFirstOrNull() ?: saved(call.input as ProfileInput) }
        val handle = SavedStateHandle()
        open(handle).apply {
            edit { it.copy(bloodType = "0-") }
            save()
        }
        advanceUntilIdle()

        // Android stopped the app; the page comes back with what its saved state kept.
        val again = open(SavedStateHandle(handle.keys().associateWith { handle.get<Any>(it) }))
        assertTrue(again.state.value.unknown)
        assertEquals("0-", again.state.value.draft!!.bloodType, "the kept draft wins over the server's profile")
        again.save()
        advanceUntilIdle()
        assertEquals(1, sent().distinct().size)
        assertEquals("0-", sent().last().bloodType)
        assertTrue(again.state.value.done)
    }

    @Test
    fun `a clear refusal unlocks the form, the next save has a new edit time`() = runTest {
        api.on(Endpoints.profile) { stored }
        val outcomes = ArrayDeque<Any>(listOf(McasException(Problem.Server(400, "validation", "name"))))
        api.on(Endpoints.saveProfile) { call -> outcomes.removeFirstOrNull() ?: saved(call.input as ProfileInput) }
        val vm = open()
        vm.edit { it.copy(name = "Alex") }
        vm.save()
        advanceUntilIdle()
        assertEquals(Problem.Server(400, "validation", "name"), vm.state.value.problem)
        assertFalse(vm.state.value.locked)

        vm.edit { it.copy(name = "Alex Example-Smith") }
        now += 30_000
        vm.save()
        advanceUntilIdle()
        val calls = api.callsTo(Endpoints.saveProfile)
        assertEquals("Alex Example-Smith", (calls[1].input as ProfileInput).name)
        assertEquals(now, calls[1].editedAt)
        assertTrue(vm.state.value.done)
    }

    @Test
    fun `leaving asks first when something would be lost`() = runTest {
        api.on(Endpoints.profile) { stored }
        val vm = open()
        vm.back()
        assertTrue(vm.state.value.done, "nothing changed: leaves at once")

        val edited = open()
        edited.edit { it.copy(notes = "draft") }
        edited.back()
        assertTrue(edited.state.value.confirmingDiscard)
        assertFalse(edited.state.value.done)
        edited.keepEditing()
        assertFalse(edited.state.value.confirmingDiscard)
        edited.back()
        edited.discard()
        assertTrue(edited.state.value.done)
        assertEquals(emptyList(), sent())
    }

    @Test
    fun `without the server there is no form, and trying again loads it`() = runTest {
        var reachable = false
        api.on(Endpoints.profile) { if (reachable) stored else McasException(Problem.Unreachable) }
        val vm = open()
        assertNull(vm.state.value.draft)
        assertEquals(Problem.Unreachable, vm.state.value.loadProblem)

        reachable = true
        vm.retry()
        advanceUntilIdle()
        assertEquals(stored.toInput(), vm.state.value.draft)
        assertNull(vm.state.value.loadProblem)
    }

    @Test
    fun `the first profile is created on base 0`() = runTest {
        val empty = stored.copy(name = null, birthDate = null, bloodType = null, contacts = emptyList(), rev = 0, updatedAt = null)
        api.on(Endpoints.profile) { empty }
        api.on(Endpoints.saveProfile) { call -> saved(call.input as ProfileInput, rev = 1) }
        val vm = open()
        assertFalse(vm.state.value.dirty)
        vm.edit { it.copy(name = "Alex") }
        assertTrue(vm.state.value.dirty)
        vm.save()
        advanceUntilIdle()
        assertEquals(0, sent().single().baseRev)
        assertEquals("Alex", sent().single().name)
        assertTrue(vm.state.value.done)
    }
}
