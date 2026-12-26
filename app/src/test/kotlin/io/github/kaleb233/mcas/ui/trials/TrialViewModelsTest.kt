package io.github.kaleb233.mcas.ui.trials

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import com.mcas.core.api.DayDetailDto
import com.mcas.core.api.Endpoints
import com.mcas.core.api.EpisodeInput
import com.mcas.core.api.FoodInput
import com.mcas.core.api.MealInput
import com.mcas.core.api.MedicationDefInput
import com.mcas.core.api.ScheduleDto
import com.mcas.core.api.ScheduleInput
import com.mcas.core.api.TrialCheckDto
import com.mcas.core.api.TrialDayDto
import com.mcas.core.api.TrialDto
import com.mcas.core.api.TrialEndInput
import com.mcas.core.api.TrialInput
import com.mcas.core.api.TrialReportDto
import com.mcas.core.api.TrialStartInput
import com.mcas.core.api.TrialVerdictInput
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.FakeApi
import io.github.kaleb233.mcas.MainDispatcherRule
import io.github.kaleb233.mcas.MemoryPairingStore
import io.github.kaleb233.mcas.Notice
import io.github.kaleb233.mcas.TestData
import io.github.kaleb233.mcas.appScope
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.create
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.standaloneGraph
import io.github.kaleb233.mcas.syncGraph
import io.github.kaleb233.mcas.testGraph
import io.github.kaleb233.mcas.testServer
import io.github.kaleb233.mcas.ui.EntryKind
import io.github.kaleb233.mcas.ui.entry.EntryViewModel
import io.github.kaleb233.mcas.ui.entry.ReactionDraft
import io.github.kaleb233.mcas.ui.standing.StandingViewModel
import io.github.kaleb233.mcas.ui.today.TodayViewModel
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Rule
import org.junit.rules.TemporaryFolder

/**
 * The sheets and pages of trials. What becomes of the days is core's (`TrialService`), so most of this runs on the phone's
 * real database; a scripted server loses answers and changes things meanwhile.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TrialViewModelsTest {
    @get:Rule
    val main = MainDispatcherRule()

    @get:Rule
    val folder = TemporaryFolder()

    /** 20.11.2026, 07:30: breakfast is still to come. */
    private var now = TestData.NOW
    private val today = LocalDate.of(2026, 11, 20)
    private val notices = mutableListOf<Notice>()

    /** The phone's own database of this test. */
    private var opened: AppGraph? = null

    private suspend fun TestScope.standalone(): AppGraph {
        val graph = standaloneGraph(folder.newFolder(), appScope(), clock = { now })
        graph.session.load()
        assertNull(graph.session.startStandalone())
        opened = graph
        return listen(graph)
    }

    private suspend fun TestScope.listen(graph: AppGraph): AppGraph {
        graph.appScope.launch { graph.notices.collect { notices += it } }
        advanceUntilIdle()
        return graph
    }

    @After
    fun close() {
        opened?.session?.connection?.close()
    }

    private val AppGraph.api: McasApi get() = session.connection!!.api

    private suspend fun AppGraph.trials() = api.get(Endpoints.trialList)

    /** The switch that a doctor knows of what the sheet shows. */
    private fun TrialStartViewModel.confirm() = edit { it.copy(confirmedFor = state.value.check!!.safety.known) }

    private fun TrialEditViewModel.confirm() = edit { it.copy(confirmedFor = state.value.asking!!.known) }

    private suspend fun AppGraph.dose(date: LocalDate) = api.get(Endpoints.day, mapOf("date" to date.toString())).standing.map { it.dose }

    /** Taken regularly since the first of November. */
    private suspend fun AppGraph.famotidine(): String {
        val id = api.create(Endpoints.medications, MedicationDefInput("Famotidine")).id
        api.create(Endpoints.schedules, ScheduleInput(id, "2026-11-01", dose = 20.0, times = listOf("08:00"), countsFrom = now - 19 * DAY))
        return id
    }

    private suspend fun AppGraph.trial(kind: String, start: LocalDate, end: LocalDate, food: String? = null, medication: String? = null, dose: Double? = null, title: String? = null): TrialDto =
        api.create(Endpoints.trials, TrialInput(kind, food, medication, title, dose, startDate = "$start", endDate = "$end", start = TrialStartInput(safetyConfirmed = true)))

    private fun TestScope.start(graph: AppGraph, handle: SavedStateHandle = SavedStateHandle(), again: String? = null) =
        TrialStartViewModel(graph, handle, "1 portion", again).also { advanceUntilIdle() }

    private fun TestScope.page(graph: AppGraph, id: String) = TrialViewModel(graph, SavedStateHandle(), id).also { advanceUntilIdle() }

    private fun TestScope.edit(graph: AppGraph, id: String, handle: SavedStateHandle = SavedStateHandle()) = TrialEditViewModel(graph, handle, id).also { advanceUntilIdle() }

    /** The sheet disappears, however it does. */
    private fun leave(vm: ViewModel) = ViewModelStore().apply { put("sheet", vm) }.clear()

    // ---- Starting --------------------------------------------------------------------------------

    @Test
    fun `a food that is new is added along the way and counts from today on`() = runTest {
        val graph = standalone()
        val list = TrialsViewModel(graph).also { advanceUntilIdle() }
        assertEquals(emptyList(), list.state.value.groups)
        val vm = start(graph)
        assertNull(vm.state.value.draft)
        vm.choose(TrialKind.Food)
        vm.save()
        assertEquals(setOf(TrialIssue.WhatMissing), vm.state.value.issues)
        vm.create("Oats")
        advanceUntilIdle()
        val food = graph.session.connection!!.catalog.value!!.foods.single()
        assertEquals("Oats" to food.id, food.name to vm.state.value.draft!!.thingId)
        assertEquals("2026-11-20" to emptySet(), vm.state.value.let { it.draft!!.start to it.issues })
        assertNotNull(vm.state.value.check)
        vm.save()
        advanceUntilIdle()

        assertTrue(vm.state.value.done)
        assertEquals(listOf<Notice>(Notice.Saved()), notices)
        val group = list.state.value.groups!!.single()
        assertEquals(listOf("RUNNING", 1, 5), listOf(group.state, group.day, group.days))
        assertEquals(listOf("2026-11-20", "2026-11-24", "1 portion", "08:00"), group.current.let { listOf(it.startDate, it.endDate, it.amount, it.time) })
    }

    @Test
    fun `another dose for some days leaves the plan alone and shows with the medication`() = runTest {
        val graph = standalone()
        val vm = start(graph)
        vm.choose(TrialKind.Dose)
        advanceUntilIdle()
        assertTrue(vm.state.value.needsRegular)
        vm.otherKind()
        assertNull(vm.state.value.draft)

        val famotidine = graph.famotidine()
        val plan = graph.api.get(Endpoints.scheduleList)
        val again = start(graph)
        again.choose(TrialKind.Dose)
        again.edit { it.copy(thingId = famotidine, dose = "20") }
        advanceUntilIdle()
        assertEquals("2026-11-21", again.state.value.draft!!.start, "this morning's was the usual one")
        again.save()
        assertEquals(setOf(TrialIssue.SameDose), again.state.value.issues)
        again.edit { it.copy(dose = "40", days = 3) }
        again.save()
        advanceUntilIdle()
        assertTrue(again.state.value.done)
        assertEquals(listOf(listOf(20.0), listOf(40.0), listOf(40.0), listOf(20.0)), listOf(0L, 1, 3, 4).map { graph.dose(today.plusDays(it)) })
        assertEquals(plan, graph.api.get(Endpoints.scheduleList))

        now += DAY
        val standing = StandingViewModel(graph, SavedStateHandle()).also { advanceUntilIdle() }
        assertEquals(listOf(famotidine to 40.0), standing.state.value.tried.map { it.medicationDefId to it.dose })
    }

    @Test
    fun `it begins when it is saved, not when the sheet was opened`() = runTest {
        val graph = standalone()
        val famotidine = graph.famotidine()
        val handle = SavedStateHandle()
        val vm = start(graph, handle)
        vm.choose(TrialKind.Dose)
        // The next morning, after the first intake of the day; Android has kept the sheet.
        now += DAY + 3 * HOUR
        val restored = start(graph, handle)
        restored.edit { it.copy(thingId = famotidine, dose = "40", start = "2026-11-21", dated = true) }
        restored.save()
        advanceUntilIdle()
        assertEquals(now, graph.trials().single().current.createdAt)
        assertEquals(listOf(listOf(20.0), listOf(40.0)), listOf(1L, 2).map { graph.dose(today.plusDays(it)) }, "the one of that morning was the usual one")
    }

    @Test
    fun `one at a time, and after a severe reaction only with a doctor`() = runTest {
        val graph = standalone()
        val oats = graph.api.create(Endpoints.foods, FoodInput("Oats")).id
        val pear = graph.api.create(Endpoints.foods, FoodInput("Pear")).id
        val running = graph.trial("FOOD", today, today.plusDays(2), food = pear)
        graph.api.create(Endpoints.episodes, EpisodeInput("2026-11-10", now - 10 * DAY, grade = 3, suspectedFoodIds = listOf(oats)))
        val vm = start(graph)
        vm.choose(TrialKind.Food)
        vm.edit { it.copy(thingId = oats) }
        advanceUntilIdle()
        assertEquals(running.id, vm.state.value.check!!.overlaps!!.id)
        vm.save()
        assertEquals(setOf(TrialIssue.Overlaps, TrialIssue.ConfirmationMissing), vm.state.value.issues)
        vm.edit { it.movedTo(today.plusDays(3)) }
        advanceUntilIdle()
        vm.confirm()
        assertEquals(null to 0, vm.state.value.check!!.let { it.overlaps to it.freeDays })
        // Confirmed is what the person was asked about, nothing else.
        vm.edit { it.copy(thingId = pear) }
        vm.edit { it.copy(thingId = oats) }
        advanceUntilIdle()
        vm.save()
        assertEquals(setOf(TrialIssue.ConfirmationMissing), vm.state.value.issues)
        vm.confirm()
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.state.value.done)
        assertEquals(now, graph.trials().first { it.current.foodItemId == oats }.current.safetyConfirmedAt)

        // Something came up while the form was open: it is not confirmed until the person has seen it.
        val later = start(graph)
        later.choose(TrialKind.Food)
        later.edit { it.copy(thingId = oats).movedTo(today.plusDays(10)) }
        advanceUntilIdle()
        later.confirm()
        later.edit { it.movedTo(today.plusDays(11)) }
        advanceUntilIdle()
        assertEquals(later.state.value.check!!.safety.known, later.state.value.draft!!.confirmedFor, "nothing new")
        graph.api.create(Endpoints.episodes, EpisodeInput("$today", now - HOUR, grade = 4, suspectedFoodIds = listOf(oats)))
        later.edit { it.movedTo(today.plusDays(12)) }
        advanceUntilIdle()
        later.save()
        assertEquals(setOf(TrialIssue.ConfirmationMissing), later.state.value.issues)

        // What was is only written down.
        val past = start(graph)
        past.choose(TrialKind.Food)
        past.edit { it.copy(thingId = oats, start = "2026-10-01", dated = true) }
        advanceUntilIdle()
        past.save()
        advanceUntilIdle()
        assertTrue(past.state.value.done)
    }

    @Test
    fun `an answer that got lost goes out again exactly as it was, also after the app was stopped`() = runTest {
        val api = FakeApi()
        api.on(Endpoints.scheduleList) { emptyList<Any>() }
        api.on(Endpoints.trialCheck) { TrialCheckDto(TestTrials.SAFE, trials = 0, overlaps = null, freeDays = null, challenge = false) }
        api.on(Endpoints.trials.create) { McasException(Problem.Timeout(true)) }
        val graph = testGraph(api, appScope(), clock = { now }).also { it.session.load() }
        listen(graph)
        val handle = SavedStateHandle()
        val vm = start(graph, handle)
        vm.choose(TrialKind.Habit)
        vm.edit { it.copy(title = "Evening walk") }
        advanceUntilIdle()
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.state.value.unknown && vm.state.value.locked)
        vm.edit { it.copy(title = "Something else") }

        now += HOUR
        val restored = start(graph, handle)
        assertTrue(restored.state.value.unknown)
        api.on(Endpoints.trials.create) { TestTrials.trial(TrialKind.Habit, "Evening walk", "2026-11-20", "2026-11-24") }
        restored.save()
        advanceUntilIdle()
        assertTrue(restored.state.value.done)
        val sent = api.callsTo(Endpoints.trials.create).map { it.input }
        assertEquals(2, sent.size)
        assertEquals(sent[0], sent[1])
        assertEquals("Evening walk" to TestData.NOW, (sent[0] as TrialInput).let { it.title to it.createdAt })
    }

    @Test
    fun `started without an answer and changed elsewhere since, it is there`() = runTest {
        val api = FakeApi()
        api.on(Endpoints.trials.create) { McasException(Problem.Timeout(true)) }
        api.on(Endpoints.scheduleList) { emptyList<Any>() }
        api.on(Endpoints.trialCheck) { TrialCheckDto(TestTrials.SAFE, trials = 0, overlaps = null, freeDays = null, challenge = false) }
        val graph = listen(testGraph(api, appScope(), clock = { now }).also { it.session.load() })
        val vm = start(graph)
        vm.choose(TrialKind.Habit)
        vm.edit { it.copy(title = "Evening walk") }
        advanceUntilIdle()
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.state.value.unknown)
        val id = (api.callsTo(Endpoints.trials.create).single().input as TrialInput).id!!
        api.on(Endpoints.trials.create) { McasException(Problem.Server(409, "id_conflict")) }
        api.on(Endpoints.trialReport) { TrialReportDto(TestTrials.group(TestTrials.trial(TrialKind.Habit, "Walking", "2026-11-20", "2026-11-22").copy(id = id)), emptyList()) }
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.state.value.done)
        assertIs<Notice.Saved>(notices.last())
    }

    @Test
    fun `a sheet left open over night asks once more before anything begins`() = runTest {
        val graph = standalone()
        val vm = start(graph)
        vm.choose(TrialKind.Habit)
        vm.edit { it.copy(title = "Evening walk") }
        advanceUntilIdle()
        now += DAY
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.state.value.moved, "the button said the day before")
        assertEquals(listOf(emptyList<Any>(), "2026-11-21", today.plusDays(1)), listOf(graph.trials(), vm.state.value.draft!!.start, vm.state.value.today))
        now += DAY
        vm.shown()
        advanceUntilIdle()
        assertEquals("2026-11-22", vm.state.value.draft!!.start)
        // What the person sees is what is saved.
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.state.value.done && !vm.state.value.moved)
        assertEquals("2026-11-22", graph.trials().single().current.startDate)
    }

    @Test
    fun `a day the person chose may be over the next morning, and they see that before it is saved`() = runTest {
        val graph = standalone()
        val handle = SavedStateHandle()
        val vm = start(graph, handle)
        vm.choose(TrialKind.Habit)
        vm.edit { it.copy(title = "Evening walk").movedTo(today) }
        advanceUntilIdle()
        now += DAY
        vm.shown()
        advanceUntilIdle()
        val seen = { state: TrialStartState -> listOf<Any?>(state.moved, state.draft!!.start, state.today.toString()) }
        assertEquals(listOf<Any?>(true, "2026-11-20", "2026-11-21"), seen(vm.state.value))
        // Writing on does not hide it, another day does.
        vm.edit { it.copy(title = "Walk") }
        assertTrue(vm.state.value.moved)
        vm.edit { it.movedTo(today.plusDays(1)) }
        assertFalse(vm.state.value.moved)

        // The same if Android has stopped the app over night, and while the person goes on writing at midnight.
        now += DAY
        val restored = start(graph, handle)
        assertEquals(listOf<Any?>(true, "2026-11-21", "2026-11-22"), seen(restored.state.value))
        restored.edit { it.movedTo(today.plusDays(2)) }
        now += DAY
        restored.edit { it.copy(title = "Evening walk") }
        assertEquals(listOf<Any?>(true, "2026-11-22", "2026-11-23"), seen(restored.state.value))
        // They have seen it; now it is theirs to say that it began then. A day that was over when they chose it needs no word.
        restored.save()
        advanceUntilIdle()
        assertEquals(true to "2026-11-22", restored.state.value.done to graph.trials().single().current.startDate)
        val past = start(graph)
        past.choose(TrialKind.Habit)
        past.edit { it.copy(title = "Tea").movedTo(today.minusDays(9)) }
        past.shown()
        advanceUntilIdle()
        assertFalse(past.state.value.moved)
        past.save()
        advanceUntilIdle()
        assertTrue(past.state.value.done)
    }

    @Test
    fun `without the catalogue it says why and gets it with the next try`() = runTest {
        val api = FakeApi()
        api.on(Endpoints.catalog) { McasException(Problem.Unreachable) }
        api.on(Endpoints.scheduleList) { emptyList<Any>() }
        val graph = listen(testGraph(api, appScope(), clock = { now }).also { it.session.load() })
        val vm = start(graph)
        vm.choose(TrialKind.Omit)
        assertEquals(listOf<Any?>(null, null, Problem.Unreachable), vm.state.value.let { listOf(it.catalog, it.phases, it.loadProblem) })
        api.on(Endpoints.catalog) { FakeApi.CATALOG }
        vm.shown()
        advanceUntilIdle()
        assertEquals(listOf<Any?>(FakeApi.CATALOG, emptyList<Any>(), null), vm.state.value.let { listOf(it.catalog, it.phases, it.loadProblem) })
        assertEquals(FakeApi.CATALOG, graph.session.connection!!.catalog.value, "for the whole app")
    }

    @Test
    fun `only a medication added in this sheet can still have any unit`() = runTest {
        val graph = standalone()
        val known = graph.api.create(Endpoints.medications, MedicationDefInput("Cetirizine")).id
        val handle = SavedStateHandle()
        val vm = start(graph, handle)
        vm.choose(TrialKind.Medication)
        vm.edit { it.copy(thingId = known) }
        assertFalse(vm.state.value.isNew)
        vm.create("Ketotifen")
        advanceUntilIdle()
        assertTrue(vm.state.value.isNew)
        assertTrue(start(graph, handle).state.value.isNew, "also when Android has brought the sheet back")
        assertFalse(start(graph).state.value.isNew)
        vm.create("cetirizine ")
        assertEquals(known to false, vm.state.value.let { it.draft!!.thingId to it.isNew })
    }

    @Test
    fun `only medications need the plan, and what could not be loaded gets another try`() = runTest {
        val api = FakeApi()
        var fails = true
        api.on(Endpoints.scheduleList) { if (fails) McasException(Problem.Unreachable) else listOf(ScheduleDto("p1", "m1", "2026-11-01", null, 10.0, 1, null, null, 1, 0, 0, listOf("08:00"))) }
        api.on(Endpoints.trialCheck) { TrialCheckDto(TestTrials.SEVERE, trials = 1, overlaps = null, freeDays = null, challenge = false) }
        api.on(Endpoints.trials.create) { TestTrials.trial(TrialKind.Habit, "Evening walk", "2026-11-20", "2026-11-24") }
        val graph = listen(testGraph(api, appScope(), clock = { now }).also { it.session.load() })
        val vm = start(graph)
        assertEquals(Problem.Unreachable, vm.state.value.loadProblem)
        vm.choose(TrialKind.Omit)
        assertFalse(vm.state.value.ready)
        vm.edit { it.copy(thingId = "m1") }
        fails = false
        vm.retry()
        advanceUntilIdle()
        assertEquals(listOf(true, null, true), vm.state.value.let { listOf(it.ready, it.loadProblem, it.check != null) })

        fails = true
        val walk = start(graph)
        walk.choose(TrialKind.Habit)
        walk.edit { it.copy(title = "Evening walk") }
        advanceUntilIdle()
        assertTrue(walk.state.value.ready)
        assertNotNull(walk.state.value.check, "what is to be known before, too")
        walk.confirm()
        walk.save()
        advanceUntilIdle()
        assertTrue(walk.state.value.done)
    }

    /** On another device, while the sheet was in the background. */
    @Test
    fun `what was set up meanwhile can be chosen`() = runTest {
        val graph = standalone()
        val vm = start(graph)
        vm.choose(TrialKind.Omit)
        assertTrue(vm.state.value.needsRegular)
        val famotidine = graph.famotidine()
        vm.shown()
        advanceUntilIdle()
        assertEquals(false to listOf(famotidine), vm.state.value.let { it.needsRegular to it.phases!!.map(ScheduleDto::medicationDefId) })
    }

    @Test
    fun `refused because the plan has changed, it shows the plan as it is now`() = runTest {
        val api = FakeApi()
        val phase = ScheduleDto("p1", "m1", "2026-11-01", null, 10.0, 1, null, null, 1, 0, 0, listOf("08:00"))
        api.on(Endpoints.scheduleList) { listOf(phase) }
        api.on(Endpoints.trialCheck) { TrialCheckDto(TestTrials.SAFE, trials = 0, overlaps = null, freeDays = null, challenge = false) }
        api.on(Endpoints.trials.create) { McasException(Problem.Server(409, "trial_plan")) }
        val graph = listen(testGraph(api, appScope(), clock = { now }).also { it.session.load() })
        val vm = start(graph)
        vm.choose(TrialKind.Omit)
        vm.edit { it.copy(thingId = "m1") }
        advanceUntilIdle()
        api.on(Endpoints.scheduleList) { listOf(phase.copy(endDate = "2026-11-22")) }
        vm.save()
        advanceUntilIdle()
        assertEquals(Problem.Server(409, "trial_plan"), vm.state.value.problem)
        assertEquals("2026-11-22", vm.state.value.phases!!.single().endDate)
        assertFalse(vm.state.value.locked)
        // Whoever leaves now has seen why; whoever left while it was being saved hears it.
        leave(vm)
        assertTrue(notices.none { it is Notice.Failed })
        notices.clear()
        val gate = CompletableDeferred<Unit>()
        api.on(Endpoints.trials.create) { gate.await(); McasException(Problem.Server(409, "trial_plan")) }
        api.on(Endpoints.scheduleList) { listOf(phase) }
        val gone = start(graph)
        gone.choose(TrialKind.Omit)
        gone.edit { it.copy(thingId = "m1") }
        advanceUntilIdle()
        gone.save()
        leave(gone)
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf(Problem.Server(409, "trial_plan")), notices.filterIsInstance<Notice.Failed>().map { it.problem })
    }

    // ---- The page of one thing -------------------------------------------------------------------

    @Test
    fun `without it today, ended, judged and taken over into the catalogue`() = runTest {
        val graph = standalone()
        val oats = graph.api.create(Endpoints.foods, FoodInput("Oats")).id
        val trial = graph.trial("FOOD", today.minusDays(2), today.plusDays(2), food = oats)
        val vm = page(graph, trial.id)
        assertEquals("RUNNING", vm.state.value.report!!.group.state)
        vm.setDay(vm.state.value.report!!.group.current, today, done = false)
        advanceUntilIdle()
        assertEquals(listOf("2026-11-20"), vm.state.value.report!!.group.current.skippedDates)
        assertEquals("SKIPPED", vm.state.value.report!!.parts.single().days.last().part)

        val end = edit(graph, trial.id)
        assertEquals(listOf(today, today.minusDays(1)), end.state.value.lastDays)
        end.end(today.minusDays(1))
        advanceUntilIdle()
        assertTrue(end.state.value.done)
        assertEquals("2026-11-19" to emptyList(), vm.state.value.report!!.group.current.let { it.endDate to it.skippedDates }, "the page over which the sheet lay looks again")

        vm.setVerdict(vm.state.value.report!!.group.current, "NOT_TOLERATED")
        advanceUntilIdle()
        assertEquals("NOT_TOLERATED", vm.state.value.report!!.group.verdict)
        assertEquals("UNKNOWN", graph.session.connection!!.catalog.value!!.foods.single().tolerance, "only when the person takes it over")
        vm.apply(vm.state.value.report!!.group.current)
        advanceUntilIdle()
        assertEquals("AVOID", graph.session.connection!!.catalog.value!!.foods.single().tolerance)
        vm.setVerdict(vm.state.value.report!!.group.current, null)
        advanceUntilIdle()
        assertNull(vm.state.value.report!!.group.verdict)
        assertTrue(notices.all { it is Notice.Saved }, "$notices")
    }

    @Test
    fun `once more, called off, and gone`() = runTest {
        val graph = standalone()
        val first = graph.trial("HABIT", today.minusDays(9), today.minusDays(5), title = "Evening walk")
        val vm = start(graph, again = first.id)
        assertEquals(listOf("Evening walk", 5, "2026-11-20"), vm.state.value.draft!!.let { listOf(it.title, it.days, it.start) })
        vm.otherKind()
        assertNotNull(vm.state.value.draft, "it is about this one")
        vm.edit { it.movedTo(today.plusDays(3)) }
        vm.save()
        advanceUntilIdle()
        val page = page(graph, first.id)
        val planned = page.state.value.report!!.group.trials.first()
        // What waits for its result comes first; the one planned after it can be called off all the same.
        assertEquals(listOf(2, "WAITING", first.id), page.state.value.report!!.group.let { listOf(it.trials.size, it.state, it.trialId) })
        page.drop(planned)
        advanceUntilIdle()
        assertEquals(listOf(first.id), page.state.value.report!!.group.trials.map { it.id })
        assertFalse(page.state.value.gone)
        // The page stays with what is left; with nothing left it closes.
        val edit = edit(graph, first.id)
        edit.delete()
        assertTrue(edit.state.value.confirmingDelete)
        edit.delete()
        advanceUntilIdle()
        assertTrue(edit.state.value.done && page.state.value.gone)
        assertEquals(emptyList(), graph.trials())
        // The person has just done that themselves.
        page.closing()
        advanceUntilIdle()
        assertTrue(Notice.GoneMeanwhile !in notices)
    }

    @Test
    fun `deleted elsewhere, the page says so once, when the person sees it close`() = runTest {
        val graph = standalone()
        val first = graph.trial("HABIT", today.minusDays(9), today.minusDays(5), title = "Evening walk")
        val second = graph.trial("HABIT", today, today.plusDays(2), title = "Evening walk")
        val vm = page(graph, second.id)
        // One is deleted here, and the page goes on with the other.
        edit(graph, second.id).apply { delete() }.delete()
        advanceUntilIdle()
        assertEquals(listOf(first.id), vm.state.value.report!!.group.trials.map { it.id })
        notices.clear()
        // As the sync does it: no sheet of this phone says anything.
        graph.api.call(Endpoints.trials.delete, Unit, mapOf("id" to first.id), mapOf("baseRev" to "${graph.trials().single().current.rev}"))
        vm.shown()
        advanceUntilIdle()
        assertTrue(vm.state.value.gone)
        assertEquals(emptyList(), notices.toList(), "another page may lie over this one")
        vm.closing()
        vm.closing()
        advanceUntilIdle()
        assertEquals(listOf<Notice>(Notice.GoneMeanwhile), notices.toList())
    }

    @Test
    fun `what could not be loaded gets another try when the person comes back`() = runTest {
        val api = FakeApi()
        val trial = TestTrials.trial(TrialKind.Food, "oats", "2026-11-18", "2026-11-24", rev = 3)
        api.on(Endpoints.trialList) { McasException(Problem.Unreachable) }
        api.on(Endpoints.trialReport) { McasException(Problem.Unreachable) }
        val graph = listen(testGraph(api, appScope(), clock = { now }).also { it.session.load() })
        val list = TrialsViewModel(graph).also { advanceUntilIdle() }
        val page = page(graph, trial.id)
        val sheet = edit(graph, trial.id)
        assertEquals(List(3) { Problem.Unreachable }, listOf(list.state.value.problem, page.state.value.problem, sheet.state.value.loadProblem))
        api.on(Endpoints.trialList) { listOf(TestTrials.group(trial, state = "RUNNING")) }
        api.on(Endpoints.trialReport) { TrialReportDto(TestTrials.group(trial, state = "RUNNING"), emptyList()) }
        list.shown()
        page.shown()
        sheet.retry()
        assertEquals(List(3) { null }, listOf(list.state.value.problem, page.state.value.problem, sheet.state.value.loadProblem), "it is being tried")
        sheet.shown()
        // One try at a time: a second answer would write over what the person has typed since the first.
        sheet.retry()
        advanceUntilIdle()
        assertEquals(listOf(1, 1), listOf(list.state.value.groups!!.size, page.state.value.report!!.group.trials.size))
        assertEquals(List(3) { null }, listOf(list.state.value.problem, page.state.value.problem, sheet.state.value.loadProblem))
        assertEquals("2026-11-18", sheet.state.value.draft!!.start)
        sheet.edit { it.copy(comment = "with water") }
        sheet.shown()
        advanceUntilIdle()
        assertEquals("with water", sheet.state.value.draft!!.comment)
    }

    @Test
    fun `what has begun or changed since the page was loaded is not called off`() = runTest {
        val graph = standalone()
        val walk = graph.trial("HABIT", today.plusDays(1), today.plusDays(2), title = "Evening walk")
        val vm = page(graph, walk.id)
        val seen = vm.state.value.report!!.group.current
        now += DAY
        vm.drop(seen)
        advanceUntilIdle()
        assertEquals("stale", assertIs<Problem.Server>(vm.state.value.refused).code)
        assertEquals("RUNNING", vm.state.value.report!!.group.state, "the page shows that it has begun")

        now -= DAY
        graph.api.call(Endpoints.trials.update, TrialInput("HABIT", title = "Evening walk", startDate = seen.startDate, endDate = "${today.plusDays(4)}", baseRev = seen.rev), mapOf("id" to seen.id))
        vm.drop(seen)
        advanceUntilIdle()
        assertEquals("${today.plusDays(4)}", graph.trials().single().current.endDate)
        vm.drop(vm.state.value.report!!.group.current)
        advanceUntilIdle()
        assertEquals(emptyList(), graph.trials())
        assertEquals(listOf(Notice.Deleted()), notices.toList())
    }

    @Test
    fun `not today means the day it is, also without a connection`() = runTest {
        val api = FakeApi()
        val trial = TestTrials.trial(TrialKind.Food, "oats", "2026-11-18", "2026-11-24", rev = 3)
        api.on(Endpoints.trialReport) { TrialReportDto(TestTrials.group(trial, state = "RUNNING"), emptyList()) }
        api.on(Endpoints.setTrialDay) { McasException(Problem.Server(400, "validation", "2026-11-21 is no day of the trial")) }
        val graph = listen(testGraph(api, appScope(), clock = { now }).also { it.session.load() })
        val vm = page(graph, trial.id)
        api.on(Endpoints.trialReport) { McasException(Problem.Unreachable) }
        now += DAY
        vm.shown()
        assertEquals(today.plusDays(1), vm.state.value.today)
        // It was ended elsewhere, but this page has not heard of it: that is what the person reads, not what the server found wrong.
        vm.setDay(trial, today.plusDays(1), done = false)
        advanceUntilIdle()
        assertEquals("stale", assertIs<Problem.Server>(vm.state.value.refused).code)
    }

    @Test
    fun `an old server is named, and what else fails, too`() = runTest {
        val api = FakeApi()
        api.on(Endpoints.trialList) { McasException(Problem.Server(404, "not_found")) }
        val graph = testGraph(api, appScope()).also { it.session.load() }
        val list = TrialsViewModel(graph).also { advanceUntilIdle() }
        assertEquals(6, assertIs<Problem.Incompatible>(list.state.value.problem).needed)
        api.on(Endpoints.trialList) { McasException(Problem.Unreachable) }
        list.refresh()
        advanceUntilIdle()
        assertEquals(Problem.Unreachable to null, list.state.value.let { it.problem to it.groups })
    }

    // ---- Correcting ------------------------------------------------------------------------------

    @Test
    fun `days and dose of a trial with a medication can be put right`() = runTest {
        val graph = standalone()
        val famotidine = graph.famotidine()
        val trial = graph.trial("DOSE", today.minusDays(6), today.minusDays(3), medication = famotidine, dose = 40.0)
        val vm = edit(graph, trial.id)
        vm.edit { it.copy(dose = "", start = "2026-11-13") }
        vm.save()
        assertEquals(setOf(TrialEditIssue.DoseInvalid), vm.state.value.issues)
        vm.edit { it.copy(dose = "30") }
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.state.value.done)
        assertEquals(listOf(listOf(20.0), listOf(30.0), listOf(30.0), listOf(20.0)), listOf(8L, 7, 3, 2).map { graph.dose(today.minusDays(it)) })
    }

    @Test
    fun `changed elsewhere meanwhile, the sheet shows it as it is now`() = runTest {
        val api = FakeApi()
        val before = TestTrials.trial(TrialKind.Food, "oats", "2026-11-10", "2026-11-14", amount = "1 bowl", rev = 3)
        var stored = before
        api.on(Endpoints.trialReport) { TrialReportDto(TestTrials.group(stored), emptyList()) }
        api.on(Endpoints.trials.update) { McasException(Problem.Server(409, "stale")) }
        api.on(Endpoints.endTrial) { McasException(Problem.Server(409, "stale")) }
        val graph = listen(testGraph(api, appScope(), clock = { now }).also { it.session.load() })
        val vm = edit(graph, before.id)
        vm.edit { it.copy(comment = "with water") }
        stored = before.copy(amount = "2 bowls", rev = 4)
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.state.value.outdated && !vm.state.value.done)
        assertEquals("2 bowls" to "", vm.state.value.draft!!.let { it.amount to it.comment }, "nothing is written over unseen")
        api.on(Endpoints.trials.update) { call -> stored.copy(comment = (call.input as TrialInput).comment) }
        vm.edit { it.copy(comment = "with water") }
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.state.value.done)
        assertEquals(4L, (api.callsTo(Endpoints.trials.update).last().input as TrialInput).baseRev)
    }

    @Test
    fun `deleted elsewhere meanwhile, there is nothing left to correct`() = runTest {
        val api = FakeApi()
        val trial = TestTrials.trial(TrialKind.Food, "oats", "2026-11-10", "2026-11-14", rev = 3)
        api.on(Endpoints.trialReport) { TrialReportDto(TestTrials.group(trial), emptyList()) }
        api.on(Endpoints.trials.update) { McasException(Problem.Server(409, "stale")) }
        val graph = listen(testGraph(api, appScope(), clock = { now }).also { it.session.load() })
        val vm = edit(graph, trial.id)
        api.on(Endpoints.trialReport) { McasException(Problem.Server(404, "not_found")) }
        vm.edit { it.copy(comment = "with water") }
        vm.save()
        val late = edit(graph, trial.id)
        assertEquals(listOf(true, true), listOf(vm, late).map { it.state.value.done })
        assertEquals(List(2) { Notice.GoneMeanwhile }, notices.toList<Notice>())
    }

    @Test
    fun `a planned trial moves as a whole, and a first day that is over by now is seen before it is saved`() = runTest {
        val graph = standalone()
        val trial = graph.trial("HABIT", today.plusDays(3), today.plusDays(5), title = "Evening walk")
        val handle = SavedStateHandle()
        val vm = edit(graph, trial.id, handle)
        val days = { sheet: TrialEditViewModel -> sheet.state.value.let { listOf<Any?>(it.moved, it.draft!!.start, it.draft.end) } }
        vm.begin(today)
        assertEquals(listOf<Any?>(false, "2026-11-20", "2026-11-22"), days(vm))
        now += DAY
        // Android has stopped the app over night: the sheet that comes back says so.
        assertEquals(listOf<Any?>(true, "2026-11-20", "2026-11-22"), days(edit(graph, trial.id, handle)))
        vm.save()
        advanceUntilIdle()
        assertEquals(listOf<Any?>(true, "2026-11-20", "2026-11-22"), days(vm))
        assertEquals("${today.plusDays(3)}", graph.trials().single().current.startDate, "nothing yet")
        vm.edit { it.copy(comment = "after all") }
        assertTrue(vm.state.value.moved)
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.state.value.done)
        assertEquals("2026-11-20" to "2026-11-22", graph.trials().single().current.let { it.startDate to it.endDate })

        // One that goes on already began when it did: only its first day is put right.
        val running = edit(graph, trial.id)
        running.begin(today.minusDays(2))
        assertEquals(listOf<Any?>(false, "2026-11-18", "2026-11-22"), days(running))
    }

    @Test
    fun `an end nobody got an answer to is only repeated`() = runTest {
        val api = FakeApi()
        val trial = TestTrials.trial(TrialKind.Food, "oats", "2026-11-18", "2026-11-24", rev = 3)
        api.on(Endpoints.trialReport) { TrialReportDto(TestTrials.group(trial, state = "RUNNING"), emptyList()) }
        api.on(Endpoints.endTrial) { McasException(Problem.Timeout(true)) }
        val graph = listen(testGraph(api, appScope(), clock = { now }).also { it.session.load() })
        val handle = SavedStateHandle()
        val vm = edit(graph, trial.id, handle)
        vm.end(today)
        advanceUntilIdle()
        assertTrue(vm.state.value.unknown)
        vm.end(today.minusDays(1))
        val restored = edit(graph, trial.id, handle)
        api.on(Endpoints.endTrial) { trial.copy(endDate = "2026-11-20", rev = 4) }
        restored.sendAgain()
        advanceUntilIdle()
        assertTrue(restored.state.value.done)
        assertEquals(List(2) { TrialEndInput("2026-11-20", 3, TestData.NOW) }, api.callsTo(Endpoints.endTrial).map { it.input }, "with the moment of the tap, whenever it arrives")
    }

    @Test
    fun `the day that ends it is the one the sheet shows, and ended elsewhere it says so`() = runTest {
        val graph = standalone()
        val oats = graph.api.create(Endpoints.foods, FoodInput("Oats")).id
        val trial = graph.trial("FOOD", today.minusDays(1), today.plusDays(3), food = oats)
        val vm = edit(graph, trial.id)
        now += DAY
        vm.end(today)
        advanceUntilIdle()
        assertTrue(vm.state.value.moved && !vm.state.value.done, "it was offered as today, which is over")
        assertEquals("${today.plusDays(3)}", graph.trials().single().current.endDate)
        assertEquals(listOf(today.plusDays(1), today), vm.state.value.lastDays)
        now += DAY
        vm.shown()
        assertEquals(listOf(today.plusDays(2), today.plusDays(1)), vm.state.value.lastDays)

        // On the web it was ended the day before the one that is offered here.
        val stored = graph.trials().single().current
        graph.api.call(Endpoints.endTrial, TrialEndInput("$today", stored.rev, now), mapOf("id" to trial.id))
        vm.end(today.plusDays(2))
        advanceUntilIdle()
        assertTrue(vm.state.value.outdated && !vm.state.value.done)
        assertEquals(null to emptyList(), vm.state.value.let { it.problem to it.lastDays })
    }

    @Test
    fun `ended now, the usual dose counts from now on and there is nothing more to say about the day`() = runTest {
        val graph = standalone()
        val famotidine = graph.api.create(Endpoints.medications, MedicationDefInput("Famotidine")).id
        graph.api.create(Endpoints.schedules, ScheduleInput(famotidine, "2026-11-01", dose = 20.0, times = listOf("08:00", "20:00"), countsFrom = now - 19 * DAY))
        val trial = graph.trial("DOSE", today.minusDays(1), today, medication = famotidine, dose = 40.0)
        now += 5 * HOUR
        val vm = edit(graph, trial.id)
        assertEquals(listOf(today, today.minusDays(1)), vm.state.value.lastDays, "also on its last day")
        vm.end(today)
        advanceUntilIdle()
        assertTrue(vm.state.value.done)
        assertEquals(listOf(40.0, 20.0), graph.dose(today))
        val group = graph.trials().single()
        assertEquals(listOf("WAITING", now), listOf(group.state, group.current.endsAt))
        assertEquals(emptyList(), edit(graph, trial.id).state.value.lastDays)
        val standing = StandingViewModel(graph, SavedStateHandle()).also { advanceUntilIdle() }
        assertEquals(emptyList(), standing.state.value.tried)
    }

    @Test
    fun `corrected to go on after a severe reaction, it asks for a doctor first`() = runTest {
        val graph = standalone()
        val oats = graph.api.create(Endpoints.foods, FoodInput("Oats")).id
        val trial = graph.api.create(Endpoints.trials, TrialInput("FOOD", oats, startDate = "2026-11-11", endDate = "2026-11-15", start = TrialStartInput()))
        graph.api.create(Endpoints.episodes, EpisodeInput("2026-11-13", now - 7 * DAY, grade = 3, suspectedFoodIds = listOf(oats)))
        val handle = SavedStateHandle()
        val before = edit(graph, trial.id, handle)
        before.edit { it.copy(end = "2026-11-22") }
        before.save()
        advanceUntilIdle()
        assertEquals("safety_confirmation_required", assertIs<Problem.Server>(before.state.value.problem).code)
        // Android has stopped the app meanwhile: the sheet comes back with what it asked.
        val vm = edit(graph, trial.id, handle)
        assertEquals(listOf("2026-11-13"), vm.state.value.asking!!.reasons.map { it.date })
        vm.confirm()
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.state.value.done)
        assertEquals("2026-11-22" to now, graph.trials().single().current.let { it.endDate to it.safetyConfirmedAt })
    }

    @Test
    fun `one that did not begin only does with another beginning, and only after the question`() = runTest {
        val graph = standalone()
        val oats = graph.api.create(Endpoints.foods, FoodInput("Oats")).id
        val trial = graph.api.create(Endpoints.trials, TrialInput("FOOD", oats, startDate = "${today.plusDays(2)}", endDate = "${today.plusDays(4)}", start = TrialStartInput()))
        graph.api.create(Endpoints.episodes, EpisodeInput("$today", now - HOUR, grade = 4, suspectedFoodIds = listOf(oats)))
        assertEquals("HELD", graph.trials().single().state)
        val noted = edit(graph, trial.id)
        noted.edit { it.copy(comment = "after all") }
        noted.save()
        advanceUntilIdle()
        assertTrue(noted.state.value.done, "a note needs nobody's leave")
        assertEquals("HELD", graph.trials().single().state)

        val vm = edit(graph, trial.id)
        // Days after the one on which it did not begin, planned anew: all of its days move along.
        now += 5 * DAY
        vm.shown()
        vm.begin(today.plusDays(8))
        vm.save()
        advanceUntilIdle()
        assertEquals(listOf<Int?>(4), vm.state.value.asking!!.reasons.map { it.grade })
        vm.confirm()
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.state.value.done)
        assertEquals("PLANNED" to now, graph.trials().single().let { it.state to it.current.safetyConfirmedAt })
        assertEquals("2026-11-28" to "2026-11-30", graph.trials().single().current.let { it.startDate to it.endDate })
    }

    /** Food challenges are only in the web app, but a severe step speaks against a trial with that food on the phone, too. */
    @Test
    fun `held back because of a step of a food challenge, it says so and asks`() = runTest {
        testServer(folder.newFolder("server"), clock = { now }).use { server ->
            val oats = server.web.create(Endpoints.foods, FoodInput("Oats")).id
            val trial = server.web.create(Endpoints.trials, TrialInput("FOOD", oats, startDate = "${today.plusDays(2)}", endDate = "${today.plusDays(4)}", start = TrialStartInput()))
            server.severeStep(oats)
            val graph = syncGraph(folder.newFolder("phone"), server.api(), appScope(), store = MemoryPairingStore(TestData.PAIRING.copy(sync = true)), clock = { now })
            graph.session.load()
            graph.session.fetch()
            advanceUntilIdle()
            opened = graph
            val group = graph.trials().single()
            assertEquals("HELD" to listOf("CHALLENGE_SEVERE"), group.let { it.state to it.safety.reasons.map { reason -> reason.kind } })

            val vm = edit(graph, trial.id)
            vm.edit { it.copy(start = "${today.plusDays(3)}") }
            vm.save()
            advanceUntilIdle()
            assertEquals(group.safety.reasons, vm.state.value.asking!!.reasons)
            vm.confirm()
            vm.save()
            advanceUntilIdle()
            assertTrue(vm.state.value.done)
            graph.sync!!.engine.now()
            advanceUntilIdle()
            assertEquals(listOf("PLANNED", "PLANNED"), listOf(server.web, graph.api).map { it.get(Endpoints.trialList).single().state })

            // A new one is asked about before it begins, although nobody has written anything down on this phone.
            val next = start(graph)
            next.choose(TrialKind.Food)
            next.edit { it.copy(thingId = oats).movedTo(today.plusDays(20)) }
            advanceUntilIdle()
            next.save()
            assertEquals(setOf(TrialIssue.ConfirmationMissing), next.state.value.issues)

            // One that goes on: the pages that are open say it as soon as the phone hears of it, although no entry has changed.
            val rice = server.web.create(Endpoints.foods, FoodInput("Rice")).id
            val running = server.web.create(Endpoints.trials, TrialInput("FOOD", rice, startDate = "$today", endDate = "$today", start = TrialStartInput()))
            graph.sync!!.engine.now()
            advanceUntilIdle()
            val page = page(graph, running.id)
            val today = TodayViewModel(graph, SavedStateHandle()).also { advanceUntilIdle() }
            fun warnings() = listOf(page.state.value.report!!.group, today.state.value.trials.first { it.trialId == running.id }).map { it.unconfirmed }
            assertEquals(listOf(false, false), warnings())
            server.severeStep(rice)
            graph.sync!!.engine.now()
            advanceUntilIdle()
            assertEquals(listOf(true, true), warnings())
        }
    }

    @Test
    fun `made about something else, that is what the person is asked about`() = runTest {
        val graph = standalone()
        // The last time there was a severe reaction to it.
        graph.api.create(Endpoints.trials, TrialInput("HABIT", title = "Running", startDate = "2026-11-10", endDate = "2026-11-10"))
        graph.api.create(Endpoints.episodes, EpisodeInput("2026-11-10", now - 10 * 86_400_000L, now - 10 * 86_400_000L + 3_600_000, 4))
        val walk = graph.api.create(Endpoints.trials, TrialInput("HABIT", title = "Walking", startDate = "$today", endDate = "$today", start = TrialStartInput()))
        val vm = TrialEditViewModel(graph, SavedStateHandle(), walk.id).also { advanceUntilIdle() }
        fun save(title: String) {
            vm.edit { it.copy(title = title) }
            vm.save()
            advanceUntilIdle()
        }
        save("Running")
        assertEquals(listOf("2026-11-10"), vm.state.value.asking!!.reasons.map { it.date })
        vm.confirm()
        // Another name again: what was confirmed was not about that.
        vm.edit { it.copy(title = "Runnin") }
        assertEquals(null to null, vm.state.value.draft!!.confirmedFor to vm.state.value.asking)
        save("Running")
        assertFalse(vm.state.value.done)
        vm.confirm()
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.state.value.done)
        assertEquals(listOf("Running", "Running"), graph.trials().single().trials.map { it.title })
    }

    @Test
    fun `what was planned does not begin after a severe reaction that is entered here`() = runTest {
        val graph = standalone()
        val oats = graph.api.create(Endpoints.foods, FoodInput("Oats")).id
        val tomorrow = today.plusDays(1)
        graph.trial("FOOD", tomorrow, tomorrow, food = oats)
        graph.api.create(Endpoints.episodes, EpisodeInput("$today", now - 3_600_000, null, 3, listOf(oats)))
        val trials = TrialsViewModel(graph).also { advanceUntilIdle() }
        val group = trials.state.value.groups!!.single()
        assertEquals(TrialState.Held to true, TrialState.of(group) to group.current.held)
        assertEquals(SafetyStage.Held, group.stage(group.current))
    }

    @Test
    fun `what the catalogue has in any way is not added once more`() = runTest {
        val graph = standalone()
        val peanut = graph.api.create(Endpoints.foods, FoodInput("Peanut", isActive = false))
        val vm = start(graph)
        vm.choose(TrialKind.Food)
        vm.create(" peanut ")
        advanceUntilIdle()
        assertEquals(peanut.id, vm.state.value.draft!!.thingId)
        assertEquals(1, graph.session.connection!!.catalog.value!!.foods.size)
    }

    // ---- Today -----------------------------------------------------------------------------------

    @Test
    fun `today counts by itself, and a result waits for a verdict`() = runTest {
        val graph = standalone()
        val oats = graph.api.create(Endpoints.foods, FoodInput("Oats")).id
        val trial = graph.trial("FOOD", today, today, food = oats)
        val vm = TodayViewModel(graph, SavedStateHandle()).also { advanceUntilIdle() }
        val item = vm.state.value.day!!.trials.single()
        assertEquals(listOf(true, false, 1, 1), listOf(item.done, item.trial.held, item.day, item.days))
        assertEquals(listOf(trial.id), vm.state.value.trials.map { it.trialId })
        vm.setTrialDay(item, done = false)
        advanceUntilIdle()
        assertFalse(vm.state.value.day!!.trials.single().done)
        assertEquals(emptyList(), vm.state.value.trialsToJudge)

        // The two weeks after it are over; a verdict, or two more weeks, and it is quiet again.
        now += 16 * DAY
        val later = TodayViewModel(graph, SavedStateHandle()).also { advanceUntilIdle() }
        assertEquals(listOf(trial.id), later.state.value.trialsToJudge.map { it.first.id })
        later.setDate(today)
        advanceUntilIdle()
        assertEquals(emptyList(), later.state.value.trialsToJudge, "only today")
        now += 16 * DAY
        assertEquals(emptyList(), TodayViewModel(graph, SavedStateHandle()).also { advanceUntilIdle() }.state.value.trialsToJudge)
        now -= 16 * DAY
        val stored = graph.trials().single().current
        graph.api.call(Endpoints.setTrialVerdict, TrialVerdictInput("UNCLEAR", stored.rev), mapOf("id" to stored.id))
        assertEquals(emptyList(), TodayViewModel(graph, SavedStateHandle()).also { advanceUntilIdle() }.state.value.trialsToJudge)
    }

    @Test
    fun `the advice to stop shows on every day of the trial, and not knowing it, too`() = runTest {
        val graph = standalone()
        val oats = graph.api.create(Endpoints.foods, FoodInput("Oats")).id
        val trial = graph.trial("FOOD", today.minusDays(2), today.plusDays(2), food = oats)
        val vm = TodayViewModel(graph, SavedStateHandle()).also { advanceUntilIdle() }
        vm.previousDay()
        advanceUntilIdle()
        // Entered for the day on the screen, which is yesterday.
        graph.api.create(Endpoints.episodes, EpisodeInput("2026-11-19", now - DAY, grade = 4, suspectedFoodIds = listOf(oats)))
        graph.notify(Notice.Saved())
        advanceUntilIdle()
        assertEquals(listOf("2026-11-19", trial.id), vm.state.value.let { listOf(it.day!!.date, it.day.trials.single().trial.id) })
        assertEquals(SafetyStage.Stop, vm.state.value.trials.single().let { it.stage(it.current) })

        val api = FakeApi()
        val item = TrialDayDto(date = "2026-11-20", trial = TestTrials.trial(TrialKind.Food, "oats", "2026-11-18", "2026-11-24"), number = 1, day = 3, days = 7, done = true, timestamp = null)
        api.on(Endpoints.day) { call ->
            DayDetailDto(
                call.path.getValue("date"), null, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(),
                trials = listOf(item),
            )
        }
        api.on(Endpoints.trialList) { McasException(Problem.Timeout(false)) }
        val server = testGraph(api, appScope(), clock = { now }).also { it.session.load() }
        val unknown = TodayViewModel(server, SavedStateHandle()).also { advanceUntilIdle() }
        assertTrue(unknown.state.value.trialsUnknown)
        api.on(Endpoints.trialList) { listOf(TestTrials.group(item.trial, state = "RUNNING")) }
        unknown.refresh()
        advanceUntilIdle()
        assertFalse(unknown.state.value.trialsUnknown)
        // What was loaded before stays, and that there may be more to say by now, too.
        api.on(Endpoints.trialList) { McasException(Problem.Timeout(false)) }
        unknown.refresh()
        advanceUntilIdle()
        assertEquals(1 to true, unknown.state.value.let { it.trials.size to it.trialsUnknown })
    }

    /** Whoever tries something and reacts to it can say so without looking for it. */
    @Test
    fun `what is tried is offered as a suspect`() = runTest {
        val graph = standalone()
        val ids = listOf("Oats", "Pear", "Rice").map { graph.api.create(Endpoints.foods, FoodInput(it)).id }
        val (oats, pear, rice) = ids
        graph.api.create(Endpoints.meals, MealInput("2026-11-19", now - 12 * HOUR, foodIds = listOf(rice)))
        // One at 7 in the morning, half an hour ago; one that began the day before, and nobody knows at what time.
        graph.api.create(Endpoints.trials, TrialInput("FOOD", oats, startDate = "$today", endDate = "$today", time = "07:00", start = TrialStartInput(), createdAt = now - HOUR))
        graph.api.create(Endpoints.trials, TrialInput("FOOD", pear, startDate = "2026-11-19", endDate = "2026-11-19", start = TrialStartInput()))
        val vm = EntryViewModel(graph, SavedStateHandle(), EntryKind.Reaction, today, null).also { advanceUntilIdle() }
        assertEquals(setOf(oats to 0, pear to null, rice to 12), vm.state.value.suspects.map { it.id to it.hoursBefore }.toSet())
        val stored = graph.trials().first { it.current.foodItemId == oats }.current
        graph.api.setTrialDay(stored, today, done = false, now = now)
        val without = EntryViewModel(graph, SavedStateHandle(), EntryKind.Reaction, today, null).also { advanceUntilIdle() }
        assertEquals(setOf(pear, rice), without.state.value.suspects.map { it.id }.toSet())
        // Written down as a meal as well, that says when it was – also that it was after the reaction, which was in the morning.
        graph.api.create(Endpoints.meals, MealInput("2026-11-19", now - 10 * HOUR, foodIds = listOf(pear)))
        val entered = EntryViewModel(graph, SavedStateHandle(), EntryKind.Reaction, today, null).also { advanceUntilIdle() }
        assertEquals(setOf(pear to 10, rice to 12), entered.state.value.suspects.map { it.id to it.hoursBefore }.toSet())
        entered.edit { (it as ReactionDraft).copy(start = it.start.copy(date = "2026-11-19", time = "10:00")) }
        advanceUntilIdle()
        assertEquals(emptyList(), entered.state.value.suspects)
    }

    private companion object {
        const val HOUR = 3_600_000L
        const val DAY = 24 * HOUR
    }
}
