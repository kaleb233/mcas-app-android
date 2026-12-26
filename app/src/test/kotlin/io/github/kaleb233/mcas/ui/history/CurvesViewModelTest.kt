package io.github.kaleb233.mcas.ui.history

import androidx.lifecycle.SavedStateHandle
import com.mcas.core.api.DaySummaryDto
import com.mcas.core.api.Endpoints
import com.mcas.core.api.EpisodeInput
import com.mcas.core.api.ErrorCodes
import com.mcas.core.api.MedicationDefInput
import com.mcas.core.api.ScheduleDto
import com.mcas.core.api.ScheduleInput
import com.mcas.core.api.ScheduleResumeInput
import com.mcas.core.api.ScheduleStopInput
import com.mcas.core.api.SymptomEntryInput
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.FakeApi
import io.github.kaleb233.mcas.MainDispatcherRule
import io.github.kaleb233.mcas.TestData
import io.github.kaleb233.mcas.appScope
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.create
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.local
import io.github.kaleb233.mcas.standaloneGraph
import io.github.kaleb233.mcas.testGraph
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CurvesViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    @get:Rule
    val folder = TemporaryFolder()

    private val api = FakeApi().apply { on(Endpoints.scheduleList) { emptyList<ScheduleDto>() } }
    private val today = LocalDate.of(2026, 11, 20)
    private var now = TestData.NOW

    private fun summary(date: String) = DaySummaryDto(date, null, 500, 0, 2, emptyList(), emptyList(), emptyList(), 0, 0, 0, null, emptyList())

    private suspend fun TestScope.open(handle: SavedStateHandle = SavedStateHandle()): CurvesViewModel {
        val graph = testGraph(api, appScope(), clock = { now }).also { it.session.load() }
        return CurvesViewModel(graph, handle).also { advanceUntilIdle() }
    }

    private fun lastQuery() = api.callsTo(Endpoints.days).last().query

    @Test
    fun `it loads the range and the days its first means need`() = runTest {
        var answer = CompletableDeferred(Unit)
        api.on(Endpoints.days) {
            answer.await()
            listOf(summary("2026-11-20"))
        }
        val vm = open()
        assertEquals(mapOf("from" to "2026-10-18", "to" to "2026-11-21"), lastQuery(), "and the day after it, for a reaction across midnight")
        assertEquals(500.0, vm.state.value.curves?.fluids?.mean)
        answer = CompletableDeferred()
        vm.setRange(CurveRange.Year)
        advanceUntilIdle()
        assertNull(vm.state.value.curves, "never the days of another range")
        answer.complete(Unit)
        advanceUntilIdle()
        assertEquals(mapOf("from" to "2025-11-16", "to" to "2026-11-21"), lastQuery())
        assertEquals(52, vm.state.value.curves?.steps?.size)
    }

    @Test
    fun `it goes back and forth by its own length, never into the future`() = runTest {
        val vm = open()
        vm.later()
        assertEquals(today, vm.state.value.end)
        vm.earlier()
        advanceUntilIdle()
        assertEquals(LocalDate.of(2026, 10, 23), vm.state.value.end)
        vm.setRange(CurveRange.Months)
        assertEquals(LocalDate.of(2026, 10, 23), vm.state.value.end, "another length, the same end")
        vm.later()
        assertEquals(today, vm.state.value.end)
    }

    @Test
    fun `a day is marked, and a week can be seen from close up`() = runTest {
        val vm = open()
        vm.select(LocalDate.of(2026, 11, 3))
        assertEquals(CurveStep(LocalDate.of(2026, 11, 3), LocalDate.of(2026, 11, 3)), vm.state.value.selected)
        vm.select(LocalDate.of(2026, 1, 3))
        assertEquals(LocalDate.of(2026, 11, 3), vm.state.value.selected?.first, "no day of this range")
        vm.setRange(CurveRange.Year)
        advanceUntilIdle()
        assertNull(vm.state.value.selected)
        vm.select(LocalDate.of(2026, 8, 5))
        val week = assertNotNull(vm.state.value.selected)
        assertEquals(LocalDate.of(2026, 8, 1) to LocalDate.of(2026, 8, 7), week.first to week.last)
        vm.zoom(week)
        advanceUntilIdle()
        val steps = assertNotNull(vm.state.value.curves).steps
        assertTrue(steps.size == 28 && week.first in steps.map { it.first } && week.last in steps.map { it.first })
        vm.zoom(CurveStep(today.minusDays(6), today))
        assertEquals(today, vm.state.value.end)
    }

    @Test
    fun `range and day survive the app being stopped`() = runTest {
        val handle = SavedStateHandle()
        val vm = open(handle)
        vm.earlier()
        advanceUntilIdle()
        vm.select(LocalDate.of(2026, 10, 7))
        val restored = open(SavedStateHandle(handle.keys().associateWith { handle.get<Any>(it) }))
        assertEquals(LocalDate.of(2026, 10, 23) to LocalDate.of(2026, 10, 7), restored.state.value.let { it.end to it.selected?.first })
    }

    @Test
    fun `over night the charts move on with the day, but not away from an earlier time`() = runTest {
        val vm = open()
        now += 24 * 3_600_000
        vm.shown()
        advanceUntilIdle()
        assertEquals(today.plusDays(1) to today.plusDays(1), vm.state.value.let { it.today to it.end })
        vm.earlier()
        advanceUntilIdle()
        val end = vm.state.value.end
        now += 24 * 3_600_000
        vm.shown()
        advanceUntilIdle()
        assertEquals(end to today.plusDays(2), vm.state.value.let { it.end to it.today })
    }

    @Test
    fun `another range chosen after midnight goes up to the new day`() = runTest {
        val vm = open()
        now += 24 * 3_600_000
        vm.setRange(CurveRange.Months)
        advanceUntilIdle()
        assertEquals(today.plusDays(1), vm.state.value.end)
    }

    @Test
    fun `a server from before the trials still has curves, and a failure keeps those shown`() = runTest {
        api.on(Endpoints.trialList) { McasException(Problem.Server(404, ErrorCodes.NOT_FOUND)) }
        api.on(Endpoints.days) { listOf(summary("2026-11-20")) }
        val vm = open()
        assertNull(vm.state.value.problem)
        assertNotNull(vm.state.value.curves)
        api.on(Endpoints.days) { McasException(Problem.Unreachable) }
        vm.refresh()
        advanceUntilIdle()
        assertEquals(Problem.Unreachable, vm.state.value.problem)
        assertNotNull(vm.state.value.curves)
        val answer = CompletableDeferred<Unit>()
        api.on(Endpoints.days) {
            answer.await()
            McasException(Problem.ConnectionLost)
        }
        vm.setRange(CurveRange.Months)
        advanceUntilIdle()
        assertEquals(null to null, vm.state.value.let { it.curves to it.problem }, "while it loads, nothing is wrong yet")
        answer.complete(Unit)
        advanceUntilIdle()
        assertEquals(null to Problem.ConnectionLost, vm.state.value.let { it.curves to it.problem })
    }

    // ---- With real data --------------------------------------------------------------------

    private fun at(text: String) = LocalDateTime.parse(text).atZone(TestData.ZONE).toInstant().toEpochMilli()

    /** The app without a server; [use] closes its database. */
    private suspend fun TestScope.standalone(use: suspend (AppGraph, McasApi) -> Unit) {
        val graph = standaloneGraph(folder.root.resolve("phone"), appScope(), { now })
        graph.session.load()
        graph.session.startStandalone()
        use(graph, graph.session.local.api)
        graph.session.connection?.close()
    }

    @Test
    fun `a medication lasts until the last day on which something was due`() = runTest {
        standalone { graph, api ->
            suspend fun begin(name: String, day: String): String {
                now = at("${day}T07:00")
                return api.create(Endpoints.medications, MedicationDefInput(name)).id.also {
                    api.create(Endpoints.schedules, ScheduleInput(it, day, dose = 20.0, times = listOf("08:00", "20:00"), countsFrom = now))
                }
            }
            suspend fun rev(id: String) = api.get(Endpoints.scheduleList).filter { it.medicationDefId == id }.maxOf { it.rev }
            suspend fun stop(id: String, time: String, ended: Boolean = true) {
                now = at(time)
                api.call(Endpoints.stopMedication, ScheduleStopInput(baseRev = rev(id), ended = ended), path = mapOf("id" to id))
            }
            val evening = begin("in the evening", "2026-11-01")
            val sameDay = begin("on the same day", "2026-11-01")
            val overNight = begin("off over night", "2026-10-01")
            stop(sameDay, "2026-11-01T12:00")
            stop(evening, "2026-11-10T21:00")
            stop(overNight, "2026-11-10T21:00", ended = false)
            now = at("2026-11-11T07:00")
            api.call(Endpoints.resumeMedication, ScheduleResumeInput(baseRev = rev(overNight)), path = mapOf("id" to overNight))
            now = TestData.NOW
            val vm = CurvesViewModel(graph, SavedStateHandle()).also { advanceUntilIdle() }
            val shown = assertNotNull(vm.state.value.curves).medications.associate { change -> change.medicationId to change.phases.map { it.startDate to it.endDate } }
            // Off from the evening to the next morning, nothing was missed: no change at all.
            assertEquals(mapOf(sameDay to listOf("2026-11-01" to "2026-11-01"), evening to listOf("2026-11-01" to "2026-11-10")), shown)
        }
    }

    @Test
    fun `a reaction across midnight counts once, in whichever range it is seen`() = runTest {
        standalone { graph, api ->
            val symptom = api.get(Endpoints.catalog).symptoms.first().id
            api.create(Endpoints.symptomEntries, SymptomEntryInput("2026-10-23", at("2026-10-23T23:45"), symptomDefId = symptom, severity = 2))
            api.create(Endpoints.episodes, EpisodeInput("2026-10-24", at("2026-10-24T00:20"), at("2026-10-24T03:00"), grade = 3))
            val vm = CurvesViewModel(graph, SavedStateHandle()).also { advanceUntilIdle() }
            val later = assertNotNull(vm.state.value.curves).reactions?.total ?: 0
            vm.earlier()
            advanceUntilIdle()
            assertEquals(LocalDate.of(2026, 10, 23), vm.state.value.end)
            assertEquals(1, later + (assertNotNull(vm.state.value.curves).reactions?.total ?: 0))
        }
    }
}
