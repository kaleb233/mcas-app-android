package io.github.kaleb233.mcas.ui.standing

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import com.mcas.core.api.DayDetailDto
import com.mcas.core.api.Endpoints
import com.mcas.core.api.InfoDto
import com.mcas.core.api.IntakeExceptionDto
import com.mcas.core.api.IntakeExceptionInput
import com.mcas.core.api.MedicationDefInput
import com.mcas.core.api.MedicationEntryInput
import com.mcas.core.api.ScheduleChangeInput
import com.mcas.core.api.ScheduleDto
import com.mcas.core.api.ScheduleInput
import com.mcas.core.api.ScheduleResumeInput
import com.mcas.core.api.ScheduleStopInput
import com.mcas.core.api.ScheduleSuggestionDto
import com.mcas.core.api.StandingIntakeDto
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.FakeApi
import io.github.kaleb233.mcas.MainDispatcherRule
import io.github.kaleb233.mcas.Notice
import io.github.kaleb233.mcas.TestData
import io.github.kaleb233.mcas.appScope
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.create
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.standaloneGraph
import io.github.kaleb233.mcas.testGraph
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The page and the sheets of the regular medication. What happens to the phases is core's (`SchedulePlan`), so most of this
 * runs on the phone's real database; a scripted server loses answers and changes things meanwhile.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class StandingViewModelsTest {
    @get:Rule
    val main = MainDispatcherRule()

    @get:Rule
    val folder = TemporaryFolder()

    /** 20.11.2026, 07:30: the morning intakes are still to come. */
    private var now = TestData.NOW
    private val today = LocalDate.of(2026, 11, 20)
    private val notices = mutableListOf<Notice>()

    private suspend fun TestScope.listen(graph: AppGraph): AppGraph {
        graph.appScope.launch { graph.notices.collect { notices += it } }
        advanceUntilIdle()
        return graph
    }

    private suspend fun TestScope.standalone(): AppGraph {
        val graph = standaloneGraph(folder.newFolder(), appScope(), clock = { now })
        graph.session.load()
        assertNull(graph.session.startStandalone())
        opened = graph
        return listen(graph)
    }

    /** The phone's own database of this test. */
    private var opened: AppGraph? = null

    @After
    fun close() {
        opened?.session?.connection?.close()
    }

    private val AppGraph.api: McasApi get() = session.connection!!.api

    private suspend fun AppGraph.medication(name: String = "Cetirizine") = api.create(Endpoints.medications, MedicationDefInput(name, defaultDose = 10.0, kind = "H1")).id

    private suspend fun AppGraph.phases() = api.get(Endpoints.scheduleList).map { listOf(it.startDate, it.endDate, it.dose, it.times.joinToString(), it.paused) }

    private suspend fun AppGraph.intakes(date: LocalDate = today) = api.get(Endpoints.day, mapOf("date" to date.toString())).standing

    /** Counts since the first of November, so there is something to look back on. */
    private suspend fun AppGraph.running(medication: String, vararg times: String = arrayOf("08:00", "22:00")) =
        api.create(Endpoints.schedules, ScheduleInput(medication, "2026-11-01", dose = 10.0, times = times.toList(), countsFrom = now - 19 * DAY))

    private fun TestScope.page(graph: AppGraph, handle: SavedStateHandle = SavedStateHandle()) = StandingViewModel(graph, handle).also { advanceUntilIdle() }

    // ---- On the phone's own database -------------------------------------------------------------

    @Test
    fun `setting up a medication that is new, too`() = runTest {
        val graph = standalone()
        val page = page(graph)
        assertEquals(emptyList(), page.state.value.medications)

        val vm = PhaseViewModel(graph, SavedStateHandle(), PhaseMode.New)
        advanceUntilIdle()
        assertEquals("2026-11-20", vm.state.value.draft!!.start)
        vm.save()
        assertEquals(setOf(PhaseIssue.MedicationMissing, PhaseIssue.TimesMissing), vm.state.value.issues)
        vm.createMedication("Ketotifen")
        advanceUntilIdle()
        assertEquals("Ketotifen", graph.session.connection!!.catalog.value!!.medications.single().name)
        vm.edit { it.copy(start = "2026-10-01", dose = "1", everyDays = "2").withTime("22:00") }
        vm.save()
        advanceUntilIdle()

        assertTrue(vm.state.value.done)
        assertEquals(listOf<Notice>(Notice.Saved()), notices)
        val medication = page.state.value.medications.single()
        assertEquals(MedicationState.Running to "Ketotifen", medication.state to page.state.value.name(medication.medicationId))
        assertEquals(listOf("2026-10-01", 1.0, listOf("22:00"), 2, today.atStartOfDay(TestData.ZONE).toInstant().toEpochMilli()), medication.phase.let { listOf(it.startDate, it.dose, it.times, it.everyDays, it.countsFrom) })
        assertEquals(emptyList(), graph.intakes(today.minusDays(1)), "earlier days stay as they were entered")
    }

    @Test
    fun `set up in the afternoon, today shows it at once, and nothing that was entered already counts twice`() = runTest {
        val graph = standalone()
        now += 9 * 3_600_000L
        suspend fun setUp(name: String, vararg times: String): List<Pair<String, Boolean>> {
            val medication = graph.medication(name)
            if (name != "Cetirizine") graph.api.create(Endpoints.medicationEntries, MedicationEntryInput("$today", now - 8 * 3_600_000L, medication))
            advanceUntilIdle()
            val vm = PhaseViewModel(graph, SavedStateHandle(), PhaseMode.New)
            advanceUntilIdle()
            vm.edit { it.copy(medicationId = medication, times = times.toList()) }
            vm.save()
            advanceUntilIdle()
            assertTrue(vm.state.value.done)
            return graph.intakes().filter { it.medicationDefId == medication }.map { it.time to it.taken }
        }
        assertEquals(listOf("08:00" to true), setUp("Cetirizine", "08:00"))
        // Entered at half past eight.
        assertEquals(listOf("14:00" to true, "22:00" to true), setUp("Famotidine", "08:00", "14:00", "22:00"))
        assertEquals(emptyList(), graph.intakes(today.minusDays(1)))
    }

    @Test
    fun `picking a medication brings its usual dose and ramp-up along`() = runTest {
        val graph = standalone()
        val id = graph.api.create(Endpoints.medications, MedicationDefInput("Cromoglicate", defaultDose = 200.0, kind = "STABILIZER")).id
        advanceUntilIdle()
        val vm = PhaseViewModel(graph, SavedStateHandle(), PhaseMode.New)
        advanceUntilIdle()
        vm.pickMedication(id)
        assertEquals(listOf<Any?>(id, "200", "28"), vm.state.value.draft!!.let { listOf(it.medicationId, it.dose, it.rampUp) })

        // Not that one after all: what was filled in goes with it, what was typed stays.
        val other = graph.medication()
        advanceUntilIdle()
        vm.pickMedication(other)
        assertEquals(listOf<Any?>(other, "10", "7"), vm.state.value.draft!!.let { listOf(it.medicationId, it.dose, it.rampUp) })
        vm.edit { it.copy(dose = "5", rampUp = "3") }
        vm.pickMedication(id)
        assertEquals(listOf("5", "3"), vm.state.value.draft!!.let { listOf(it.dose, it.rampUp) })
    }

    @Test
    fun `the switch turns a medication off and on again`() = runTest {
        val graph = standalone()
        val id = graph.medication()
        graph.running(id)
        val page = page(graph)
        page.switch(id, on = false)
        advanceUntilIdle()
        assertEquals(MedicationState.Paused, page.state.value.medications.single().state)
        assertEquals(emptyMap(), page.state.value.switches)
        assertEquals(emptyList(), graph.intakes(), "neither the one at eight nor the one at ten counts")

        // The same afternoon: it goes on as one phase, and what was due meanwhile was left out.
        now += 8 * HOUR
        page.switch(id, on = true)
        advanceUntilIdle()
        assertEquals(MedicationState.Running, page.state.value.medications.single().state)
        assertEquals(1, page.state.value.phases!!.size)
        assertEquals(listOf("08:00" to false, "22:00" to true), graph.intakes().map { it.time to it.taken })
        assertEquals(List(2) { Notice.Saved() }, notices.toList<Notice>())
    }

    @Test
    fun `pausing until a day, and changing when it goes on`() = runTest {
        val graph = standalone()
        val id = graph.medication()
        graph.running(id)
        val vm = PauseViewModel(graph, SavedStateHandle(), id, ending = false, open = false)
        advanceUntilIdle()
        assertEquals(today.plusDays(7), vm.state.value.day)
        vm.setDay(today.plusDays(3))
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.state.value.done)
        assertEquals(listOf(listOf("2026-11-01", "2026-11-19", 10.0, "08:00, 22:00", false), listOf("2026-11-23", null, 10.0, "08:00, 22:00", false)), graph.phases())

        // Off already: the sheet starts with the day it goes on.
        val again = PauseViewModel(graph, SavedStateHandle(), id, ending = false, open = false)
        advanceUntilIdle()
        assertEquals(listOf<Any>(true, false, today.plusDays(3)), again.state.value.let { listOf(it.off, it.open, it.day) })
        again.setOpen(true)
        assertEquals(listOf("2026-11-23"), again.state.value.dropped.map { it.startDate }, "said before it goes")
        again.save()
        advanceUntilIdle()
        val off = listOf(listOf("2026-11-01", "2026-11-19", 10.0, "08:00, 22:00", true))
        assertEquals(off, graph.phases())

        // Until further notice already: saved again nothing changes, and a day can still be said.
        suspend fun sheet() = PauseViewModel(graph, SavedStateHandle(), id, ending = false, open = false).also { advanceUntilIdle() }
        sheet().let { vm ->
            assertTrue(vm.state.value.open)
            vm.save()
            advanceUntilIdle()
            assertNull(vm.state.value.problem)
            assertTrue(vm.state.value.done)
        }
        assertEquals(off, graph.phases())
        sheet().let { vm ->
            vm.setOpen(false)
            vm.setDay(today.plusDays(1))
            vm.save()
            advanceUntilIdle()
        }
        assertEquals(listOf("2026-11-19", null), graph.phases().map { it[1] })
        assertEquals("2026-11-21", graph.phases().last()[0])
    }

    @Test
    fun `what is planned can start at once`() = runTest {
        val graph = standalone()
        val id = graph.medication()
        graph.api.create(Endpoints.schedules, ScheduleInput(id, "2026-12-01", "2026-12-14", 10.0, times = listOf("08:00", "22:00"), countsFrom = now))
        val page = page(graph)
        assertEquals(MedicationState.Planned, page.state.value.medications.single().state)
        page.switch(id, on = true)
        advanceUntilIdle()
        assertEquals(MedicationState.Running, page.state.value.medications.single().state)
        assertEquals(listOf(listOf("2026-11-20", "2026-12-14", 10.0, "08:00, 22:00", false)), graph.phases(), "the end stays as planned")
    }

    @Test
    fun `a pause may reach into what is planned next, but not past the end of everything`() = runTest {
        val graph = standalone()
        val id = graph.medication()
        // The last day of ten milligrams, twenty from tomorrow on.
        graph.api.create(Endpoints.schedules, ScheduleInput(id, "2026-11-01", "2026-11-20", 10.0, times = listOf("22:00"), countsFrom = now))
        graph.api.create(Endpoints.schedules, ScheduleInput(id, "2026-11-21", dose = 20.0, times = listOf("22:00"), countsFrom = now))
        suspend fun sheet(medication: String) = PauseViewModel(graph, SavedStateHandle(), medication, ending = false, open = false).also { advanceUntilIdle() }
        val vm = sheet(id)
        assertEquals(listOf<Any?>(null, today.plusDays(7), false), vm.state.value.let { listOf(it.latest, it.day, it.open) })
        vm.setDay(today.plusDays(2))
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.state.value.done)
        assertEquals(listOf("2026-11-19", null), graph.phases().map { it[1] })
        assertEquals(listOf<Any?>("2026-11-22", 20.0), graph.phases().last().let { listOf(it[0], it[2]) })

        // Its last day and nothing after it: there is no day to come back on.
        val last = graph.medication("Vitamin C")
        graph.api.create(Endpoints.schedules, ScheduleInput(last, "2026-11-01", "2026-11-20", 10.0, times = listOf("22:00"), countsFrom = now))
        sheet(last).let {
            assertFalse(it.state.value.comesBack)
            assertTrue(it.state.value.open)
            it.save()
            advanceUntilIdle()
            assertTrue(it.state.value.done)
        }
    }

    @Test
    fun `ending keeps the history, and it can be taken again`() = runTest {
        val graph = standalone()
        val id = graph.medication()
        graph.running(id)
        now += 2 * HOUR
        val vm = PauseViewModel(graph, SavedStateHandle(), id, ending = true, open = false)
        advanceUntilIdle()
        vm.save()
        advanceUntilIdle()
        val page = page(graph)
        assertEquals(MedicationState.Ended, page.state.value.medications.single().state)
        assertEquals(listOf("08:00"), graph.intakes().map { it.time }, "what was due before still counts")

        now += DAY
        page.switch(id, on = true)
        advanceUntilIdle()
        assertEquals(listOf("2026-11-20", null), page.state.value.medications.single().phases.map { it.endDate })
        assertEquals(LocalDate.of(2026, 11, 21).toString(), page.state.value.medications.single().phase.startDate)
    }

    @Test
    fun `another dose for a while, then as before`() = runTest {
        val graph = standalone()
        val id = graph.medication()
        val phase = graph.running(id)
        val vm = PhaseViewModel(graph, SavedStateHandle(), PhaseMode.Change, phase.id)
        advanceUntilIdle()
        assertEquals(listOf<Any?>("2026-11-20", null, "10", true), vm.state.value.let { listOf(it.draft!!.start, it.draft!!.end, it.draft!!.dose, it.counting) })
        vm.edit { it.copy(dose = "20", end = "2026-11-26") }
        vm.save()
        advanceUntilIdle()
        assertEquals(
            listOf(
                listOf("2026-11-01", "2026-11-19", 10.0, "08:00, 22:00", false), listOf("2026-11-20", "2026-11-26", 20.0, "08:00, 22:00", false),
                listOf("2026-11-27", null, 10.0, "08:00, 22:00", false),
            ),
            graph.phases(),
        )
        assertEquals(listOf(20.0, 20.0), graph.intakes().map { it.dose })
    }

    @Test
    fun `correcting a phase, and deleting one that was never true`() = runTest {
        val graph = standalone()
        val id = graph.medication()
        val phase = graph.running(id)
        val vm = PhaseViewModel(graph, SavedStateHandle(), PhaseMode.Edit, phase.id)
        advanceUntilIdle()
        vm.edit { it.withTime("21:30", instead = "22:00").copy(comment = "with water") }
        vm.save()
        advanceUntilIdle()
        assertEquals(listOf("08:00", "21:30"), graph.intakes(today.minusDays(5)).map { it.time }, "the past is right, too")

        val delete = PhaseViewModel(graph, SavedStateHandle(), PhaseMode.Edit, phase.id)
        advanceUntilIdle()
        delete.delete()
        assertTrue(delete.state.value.confirmingDelete)
        assertEquals(1, graph.phases().size, "only on the second tap")
        delete.delete()
        advanceUntilIdle()
        assertEquals(emptyList(), graph.phases())
        assertEquals(Notice.Deleted(), notices.last())
    }

    @Test
    fun `a phase that counts with entries can count by itself from now on`() = runTest {
        val graph = standalone()
        val phase = graph.api.create(Endpoints.schedules, ScheduleInput(graph.medication(), "2026-11-01", dose = 10.0, timesPerDay = 1))
        val vm = PhaseViewModel(graph, SavedStateHandle(), PhaseMode.Edit, phase.id, count = true)
        advanceUntilIdle()
        vm.save()
        assertEquals(setOf(PhaseIssue.TimesMissing), vm.state.value.issues)
        vm.edit { it.withTime("22:00") }
        vm.save()
        advanceUntilIdle()
        assertEquals(listOf("22:00"), graph.intakes().map { it.time })
        assertEquals(emptyList(), graph.intakes(today.minusDays(1)))
    }

    @Test
    fun `what was different about the intakes of a day`() = runTest {
        val graph = standalone()
        val id = graph.medication()
        graph.running(id)
        val yesterday = today.minusDays(1)
        fun sheet() = IntakeViewModel(graph, SavedStateHandle(), id, yesterday).also { advanceUntilIdle() }
        val vm = sheet()
        vm.edit("08:00") { it.copy(choice = IntakeChoice.Skipped) }
        vm.edit("22:00") { it.copy(choice = IntakeChoice.Other, dose = "") }
        vm.save()
        assertTrue(vm.state.value.checked, "another dose needs a number")
        vm.edit("22:00") { it.copy(dose = "2,5") }
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.state.value.done)
        assertEquals(listOf("08:00" to null, "22:00" to 2.5), graph.intakes(yesterday).map { it.time to it.dose })

        // As planned after all; what did not change is not sent again.
        val again = sheet()
        assertEquals(listOf(IntakeChoice.Skipped, IntakeChoice.Other), again.state.value.intakes!!.map { it.choice })
        val before = graph.intakes(yesterday).map { it.rev }
        again.edit("08:00") { it.copy(choice = IntakeChoice.Planned) }
        again.save()
        advanceUntilIdle()
        val after = graph.intakes(yesterday)
        assertEquals(listOf(true to 10.0, true to 2.5), after.map { it.taken to it.dose })
        assertEquals(listOf(true, false), after.map { it.rev }.zip(before) { new, old -> new != old })

        notices.clear()
        sheet().also { it.save() }.also { assertTrue(it.state.value.done, "nothing to save") }
        assertEquals(emptyList(), notices.toList())
        assertFalse(sheet().state.value.running, "pausing is about now, not about yesterday")
    }

    @Test
    fun `what is taken today can be paused from its intakes, but not over something unsaved`() = runTest {
        val graph = standalone()
        val id = graph.medication()
        val phase = graph.running(id)
        fun sheet() = IntakeViewModel(graph, SavedStateHandle(), id, today).also { advanceUntilIdle() }
        val vm = sheet()
        assertTrue(vm.state.value.canPause)
        vm.edit("22:00") { it.copy(choice = IntakeChoice.Skipped) }
        assertFalse(vm.state.value.canPause)
        vm.edit("22:00") { it.copy(choice = IntakeChoice.Planned) }
        assertTrue(vm.state.value.canPause)
        now += 3_600_000
        graph.api.call(Endpoints.stopMedication, ScheduleStopInput(baseRev = phase.rev), path = mapOf("id" to id))
        assertFalse(sheet().state.value.running)
    }

    // ---- With a server ---------------------------------------------------------------------------

    private val api = FakeApi().apply { on(Endpoints.info) { info(4) } }

    private fun info(revision: Int): InfoDto = FakeApi.INFO.copy(apiRevision = revision)

    private var stored = ScheduleDto("p1", "m1", "2026-11-01", null, 10.0, 2, 7, null, 5, 0, 0, listOf("08:00", "22:00"), 1, countsFrom = 1)

    private suspend fun TestScope.paired(): AppGraph {
        api.on(Endpoints.scheduleList) { listOf(stored) }
        api.on(Endpoints.scheduleSuggestions) { emptyList<ScheduleSuggestionDto>() }
        api.on(Endpoints.day) { day(emptyList()) }
        return listen(testGraph(api, appScope(), clock = { now }).also { it.session.load() })
    }

    @Test
    fun `an older server is asked for an update, it cannot do any of this`() = runTest {
        api.on(Endpoints.info) { info(3) }
        val page = page(paired())
        assertEquals(4, assertIs<Problem.Incompatible>(page.state.value.problem).needed)
        assertNull(page.state.value.phases)
    }

    /** What is on trial is not taken as the plan says: whoever reads the plan has to know that this may be missing. */
    @Test
    fun `it says so if it is not known what is tried`() = runTest {
        api.on(Endpoints.info) { info(6) }
        api.on(Endpoints.trialList) { McasException(Problem.NotMcas(502)) }
        val vm = page(paired())
        assertTrue(vm.state.value.triedUnknown)
        api.on(Endpoints.trialList) { emptyList<Any>() }
        vm.shown()
        advanceUntilIdle()
        assertFalse(vm.state.value.triedUnknown)
        // One from before trials has none.
        api.on(Endpoints.info) { info(5) }
        api.on(Endpoints.trialList) { McasException(Problem.NotMcas(200)) }
        vm.shown()
        advanceUntilIdle()
        assertFalse(vm.state.value.triedUnknown)
    }

    @Test
    fun `suggestions are extra, one is adopted in the form`() = runTest {
        val graph = paired()
        val suggestion = ScheduleSuggestionDto("m1", "2026-08-01", "2026-11-19", 1, 10.0, 90, listOf("21:30"))
        api.on(Endpoints.scheduleSuggestions) { listOf(suggestion) }
        assertEquals(listOf(suggestion), page(graph).state.value.suggestions)
        val vm = PhaseViewModel(graph, SavedStateHandle(), PhaseMode.New, suggestion = suggestion)
        advanceUntilIdle()
        assertEquals(listOf<Any?>("m1", "2026-08-01", "2026-11-19", "10", listOf("21:30")), vm.state.value.draft!!.let { listOf(it.medicationId, it.start, it.end, it.dose, it.times) })
        assertFalse(vm.state.value.counting, "it is over: its entries tell")

        api.on(Endpoints.scheduleSuggestions) { McasException(Problem.Server(500, "internal")) }
        page(graph).state.value.let { assertEquals(emptyList<ScheduleSuggestionDto>() to null, it.suggestions to it.problem) }
    }

    @Test
    fun `a switch without an answer goes out again exactly as it was, also after the app was stopped`() = runTest {
        val graph = paired()
        api.on(Endpoints.stopMedication) { McasException(Problem.ConnectionLost) }
        val handle = SavedStateHandle()
        page(graph, handle).switch("m1", on = false)
        advanceUntilIdle()

        val page = page(graph, handle)
        assertEquals(SwitchState(unknown = true), page.state.value.switches["m1"])
        page.switch("m1", on = true)
        assertEquals(0, api.callsTo(Endpoints.resumeMedication).size, "first the one that is unclear")
        now += HOUR
        api.on(Endpoints.stopMedication) {
            stored = stored.copy(endDate = "2026-11-19", countsUntil = 9, paused = true, rev = 6)
            listOf(stored)
        }
        page.sendAgain("m1")
        advanceUntilIdle()
        val (first, second) = api.callsTo(Endpoints.stopMedication).map { it.input as ScheduleStopInput }
        assertEquals(first, second)
        assertEquals(TestData.NOW to 5L, first.at to first.baseRev)
        assertEquals(MedicationState.Paused, page.state.value.medications.single().state)
        assertEquals(emptyMap(), page.state.value.switches)

        api.on(Endpoints.resumeMedication) {
            stored = stored.copy(endDate = null, countsUntil = 0, paused = false, rev = 7)
            listOf(stored)
        }
        page.switch("m1", on = true)
        advanceUntilIdle()
        assertEquals(now to 6L, (api.callsTo(Endpoints.resumeMedication).single().input as ScheduleResumeInput).let { it.at to it.baseRev })
        assertEquals(MedicationState.Running, page.state.value.medications.single().state)
    }

    @Test
    fun `a switch the server refuses says why and shows the plan as it is now`() = runTest {
        val graph = paired()
        val page = page(graph)
        stored = stored.copy(dose = 20.0, rev = 8)
        api.on(Endpoints.stopMedication) { McasException(Problem.Server(409, "stale")) }
        page.switch("m1", on = false)
        advanceUntilIdle()
        assertEquals("stale", (page.state.value.switches["m1"]?.problem as Problem.Server).code)
        assertEquals(20.0, page.state.value.medications.single().phase.dose)
    }

    @Test
    fun `a phase changed elsewhere is shown again before anything is saved`() = runTest {
        val graph = paired()
        val vm = PhaseViewModel(graph, SavedStateHandle(), PhaseMode.Edit, "p1")
        advanceUntilIdle()
        vm.edit { it.copy(dose = "5") }
        stored = stored.copy(times = listOf("21:00"), timesPerDay = 1, rev = 9)
        api.on(Endpoints.schedules.update) { call -> if ((call.input as ScheduleInput).baseRev == 9L) stored else McasException(Problem.Server(409, "stale")) }
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.state.value.outdated)
        assertFalse(vm.state.value.done)
        assertEquals(listOf("21:00") to "10", vm.state.value.draft!!.let { it.times to it.dose })
        vm.edit { it.copy(dose = "5") }
        assertFalse(vm.state.value.outdated)
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.state.value.done)

        // Gone meanwhile: there is nothing left to correct.
        val late = PhaseViewModel(graph, SavedStateHandle(), PhaseMode.Edit, "p1")
        advanceUntilIdle()
        api.on(Endpoints.scheduleList) { emptyList<ScheduleDto>() }
        api.on(Endpoints.schedules.update) { McasException(Problem.Server(409, "stale")) }
        late.save()
        advanceUntilIdle()
        assertEquals(Notice.GoneMeanwhile, notices.last())
    }

    @Test
    fun `a change is about what is taken now, whatever happened to the phase since`() = runTest {
        val graph = paired()
        val vm = PhaseViewModel(graph, SavedStateHandle(), PhaseMode.Change, "p1")
        advanceUntilIdle()
        vm.edit { it.copy(dose = "20") }
        // The web app was faster: five milligrams from today on.
        val old = stored.copy(endDate = "2026-11-19", rev = 6)
        val newer = stored.copy(id = "p2", startDate = "2026-11-20", dose = 5.0, rev = 7)
        api.on(Endpoints.scheduleList) { listOf(old, newer) }
        api.on(Endpoints.changeSchedule) { call -> if (call.path["id"] == "p2") newer else McasException(Problem.Server(409, "stale")) }
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.state.value.outdated)
        assertEquals(listOf<Any?>("p2", "5", "2026-11-21"), vm.state.value.let { listOf(it.phase!!.id, it.draft!!.dose, it.draft!!.start) })
        vm.edit { it.copy(dose = "20") }
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.state.value.done)
        assertEquals(listOf<Any?>("p2", 7L), api.callsTo(Endpoints.changeSchedule).last().let { listOf(it.path["id"], (it.input as ScheduleChangeInput).baseRev) })

        // Opened from a page that was still there from yesterday, and nothing is taken any more.
        api.on(Endpoints.scheduleList) { listOf(old) }
        val late = PhaseViewModel(graph, SavedStateHandle(), PhaseMode.Change, "p1")
        advanceUntilIdle()
        assertTrue(late.state.value.over)
        assertNull(late.state.value.draft, "nothing to change, and nothing that could be saved")
    }

    @Test
    fun `a correction that had arrived is not taken for someone else's`() = runTest {
        val graph = paired()
        val vm = PhaseViewModel(graph, SavedStateHandle(), PhaseMode.Edit, "p1")
        advanceUntilIdle()
        vm.edit { it.copy(dose = "5") }
        api.on(Endpoints.schedules.update) {
            stored = stored.copy(dose = 5.0, rev = 6)
            McasException(Problem.ConnectionLost)
        }
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.state.value.unknown)
        vm.edit { it.copy(dose = "7") }
        assertEquals("5", vm.state.value.draft!!.dose, "locked until it is clear")
        api.on(Endpoints.schedules.update) { McasException(Problem.Server(409, "stale")) }
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.state.value.done)
        assertEquals(listOf<Notice>(Notice.Saved()), notices)
    }

    @Test
    fun `a deletion without an answer is what goes out again, not the form`() = runTest {
        val graph = paired()
        val handle = SavedStateHandle()
        api.on(Endpoints.schedules.delete) { McasException(Problem.Timeout(outcomeUnknown = true)) }
        val vm = PhaseViewModel(graph, handle, PhaseMode.Edit, "p1")
        advanceUntilIdle()
        vm.delete()
        vm.delete()
        advanceUntilIdle()
        assertTrue(vm.state.value.unknown)

        // Also after the app was stopped; the server had deleted it already.
        val again = PhaseViewModel(graph, handle, PhaseMode.Edit, "p1")
        advanceUntilIdle()
        assertTrue(again.state.value.unknown)
        api.on(Endpoints.schedules.delete) { Unit }
        again.save()
        advanceUntilIdle()
        assertTrue(again.state.value.done)
        assertEquals(Notice.Deleted(), notices.last())
        assertEquals(listOf("5", "5"), api.callsTo(Endpoints.schedules.delete).map { it.query["baseRev"] })
        assertEquals(0, api.callsTo(Endpoints.schedules.update).size)
    }

    @Test
    fun `a new phase that overlaps stays in the form with the reason`() = runTest {
        val graph = paired()
        api.on(Endpoints.schedules.create) { McasException(Problem.Server(409, "schedule_overlap")) }
        val vm = PhaseViewModel(graph, SavedStateHandle(), PhaseMode.New)
        advanceUntilIdle()
        vm.edit { it.copy(medicationId = "m1").withTime("22:00") }
        vm.save()
        advanceUntilIdle()
        assertEquals("schedule_overlap", (vm.state.value.problem as Problem.Server).code)
        assertFalse(vm.state.value.locked)
    }

    @Test
    fun `nothing goes out as long as it is not known what was entered today`() = runTest {
        val graph = paired()
        api.on(Endpoints.schedules.create) { stored }
        api.on(Endpoints.day) { McasException(Problem.Unreachable) }
        val vm = PhaseViewModel(graph, SavedStateHandle(), PhaseMode.New)
        advanceUntilIdle()
        vm.edit { it.copy(medicationId = "m1").withTime("22:00") }
        vm.save()
        advanceUntilIdle()
        assertEquals(Problem.Unreachable to false, vm.state.value.let { it.problem to it.locked })
        assertEquals(emptyList(), api.callsTo(Endpoints.schedules.create))
        api.on(Endpoints.day) { day(emptyList()) }
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.state.value.done)
    }

    @Test
    fun `two notes, the second without an answer - only that one goes out again`() = runTest {
        val graph = paired()
        fun intake(time: String, rev: Long = 0, taken: Boolean = true) =
            StandingIntakeDto("m1", "p1", "2026-11-19", time, 0, taken, 10.0.takeIf { taken }, 10.0, time, rev)
        var intakes = listOf(intake("08:00"), intake("22:00"))
        api.on(Endpoints.day) { day(intakes) }
        var lose = true
        api.on(Endpoints.saveIntakeException) { call ->
            val input = call.input as IntakeExceptionInput
            if (input.time == "22:00" && lose) {
                // It arrives, only the answer does not.
                intakes = listOf(intake("08:00", 7, taken = false), intake("22:00", 8, taken = false))
                McasException(Problem.ConnectionLost)
            } else if (input.time == "22:00") {
                McasException(Problem.Server(409, "stale"))
            } else {
                IntakeExceptionDto("x", "m1", input.date, input.time, input.taken, input.dose, 7, 0, 0)
            }
        }
        val vm = IntakeViewModel(graph, SavedStateHandle(), "m1", LocalDate.of(2026, 11, 19))
        advanceUntilIdle()
        for (time in listOf("08:00", "22:00")) vm.edit(time) { it.copy(choice = IntakeChoice.Skipped) }
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.state.value.unknown)
        lose = false
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.state.value.done)
        assertEquals(listOf("08:00", "22:00", "22:00"), api.callsTo(Endpoints.saveIntakeException).map { (it.input as IntakeExceptionInput).time })
    }

    @Test
    fun `a note made elsewhere meanwhile is shown before it is replaced`() = runTest {
        val graph = paired()
        fun intake(rev: Long, taken: Boolean) = StandingIntakeDto("m1", "p1", "2026-11-19", "22:00", 0, taken, 10.0.takeIf { taken }, 10.0, "22:00", rev)
        api.on(Endpoints.day) { day(listOf(intake(0, taken = true))) }
        val vm = IntakeViewModel(graph, SavedStateHandle(), "m1", LocalDate.of(2026, 11, 19))
        advanceUntilIdle()
        vm.edit("22:00") { it.copy(choice = IntakeChoice.Other, dose = "5") }
        api.on(Endpoints.day) { day(listOf(intake(4, taken = false))) }
        api.on(Endpoints.saveIntakeException) { McasException(Problem.Server(409, "stale")) }
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.state.value.outdated)
        assertEquals(IntakeChoice.Skipped, vm.state.value.intakes!!.single().choice)
        assertNotNull(vm.state.value.intakes!!.single().intake.rev.takeIf { it == 4L })
    }

    @Test
    fun `an id that may be spent is not used for the next pause`() = runTest {
        val graph = paired()
        val vm = PauseViewModel(graph, SavedStateHandle(), "m1", ending = false, open = false)
        advanceUntilIdle()
        // It arrives without an answer; then the web app switches it off for good, and the planned phase is deleted.
        api.on(Endpoints.stopMedication) { McasException(Problem.ConnectionLost) }
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.state.value.unknown)
        api.on(Endpoints.stopMedication) { McasException(Problem.Server(409, "stale")) }
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.state.value.outdated)

        // What is deleted by now was not saved.
        api.on(Endpoints.stopMedication) { McasException(Problem.Server(409, "deleted")) }
        vm.save()
        advanceUntilIdle()
        assertFalse(vm.state.value.done)
        assertEquals(emptyList<Notice>(), notices)

        api.on(Endpoints.stopMedication) { listOf(stored) }
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.state.value.done)
        val ids = api.callsTo(Endpoints.stopMedication).map { (it.input as ScheduleStopInput).newId }
        assertEquals(ids[0], ids[1], "the same request once more")
        assertEquals(3, ids.toSet().size, "after that each attempt has its own: $ids")
    }

    // ---- Left while it is being saved ------------------------------------------------------------

    /** Back, or another page: Android clears the view model without asking it. */
    private fun ViewModel.leave() = ViewModelStore().also { it.put("vm", this) }.clear()

    @Test
    fun `whoever leaves while it is being saved hears that it failed`() = runTest {
        val graph = paired()
        api.on(Endpoints.day) { day(listOf(StandingIntakeDto("m1", "p1", "2026-11-19", "22:00", 0, true, 10.0, 10.0, "22:00", 0))) }
        val refused = Problem.Server(400, "validation")
        lateinit var answer: CompletableDeferred<Unit>
        for (endpoint in listOf(Endpoints.stopMedication, Endpoints.saveIntakeException, Endpoints.schedules.update)) {
            api.on(endpoint) { answer.await(); McasException(refused) }
        }
        suspend fun check(name: String, vm: ViewModel, save: () -> Unit) {
            answer = CompletableDeferred()
            notices.clear()
            advanceUntilIdle()
            save()
            advanceUntilIdle()
            vm.leave()
            answer.complete(Unit)
            advanceUntilIdle()
            assertEquals(listOf<Notice>(Notice.Failed(refused)), notices.filter { it != Notice.Look }, name)
        }
        PauseViewModel(graph, SavedStateHandle(), "m1", ending = true, open = false).let { check("ending", it, it::save) }
        IntakeViewModel(graph, SavedStateHandle(), "m1", LocalDate.of(2026, 11, 19)).let { vm ->
            check("a note", vm) {
                vm.edit("22:00") { it.copy(choice = IntakeChoice.Skipped) }
                vm.save()
            }
        }
        PhaseViewModel(graph, SavedStateHandle(), PhaseMode.Edit, "p1").let { check("a correction", it, it::save) }
        StandingViewModel(graph, SavedStateHandle()).let { vm -> check("the switch", vm) { vm.switch("m1", on = false) } }
    }

    @Test
    fun `whoever leaves without an answer is told, and the pages look again`() = runTest {
        val graph = paired()
        api.on(Endpoints.stopMedication) { McasException(Problem.ConnectionLost) }
        val sheet = PauseViewModel(graph, SavedStateHandle(), "m1", ending = true, open = false)
        advanceUntilIdle()
        sheet.save()
        advanceUntilIdle()
        assertEquals(emptyList<Notice>(), notices, "the sheet itself says it")
        sheet.close()
        sheet.leave()
        advanceUntilIdle()
        assertEquals(listOf<Notice>(Notice.Failed(Problem.ConnectionLost)), notices)

        // Some of it was saved, some refused: nothing to say, but what the pages show is old.
        notices.clear()
        fun intake(time: String) = StandingIntakeDto("m1", "p1", "2026-11-19", time, 0, true, 10.0, 10.0, time, 0)
        api.on(Endpoints.day) { day(listOf(intake("08:00"), intake("22:00"))) }
        api.on(Endpoints.saveIntakeException) { call ->
            val input = call.input as IntakeExceptionInput
            if (input.time == "22:00") McasException(Problem.Server(400, "validation")) else IntakeExceptionDto("x", "m1", input.date, input.time, false, null, 7, 0, 0)
        }
        val notes = IntakeViewModel(graph, SavedStateHandle(), "m1", LocalDate.of(2026, 11, 19))
        advanceUntilIdle()
        for (time in listOf("08:00", "22:00")) notes.edit(time) { it.copy(choice = IntakeChoice.Skipped) }
        notes.save()
        advanceUntilIdle()
        notes.leave()
        advanceUntilIdle()
        assertEquals(listOf<Notice>(Notice.Look), notices)
    }

    private fun day(standing: List<StandingIntakeDto>) = DayDetailDto(
        "2026-11-19", null, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), standing,
    )

    private companion object {
        const val HOUR = 3_600_000L
        const val DAY = 24 * HOUR
    }
}
