package io.github.kaleb233.mcas.ui.history

import androidx.lifecycle.SavedStateHandle
import com.mcas.core.api.DaySummaryDto
import com.mcas.core.api.Endpoints
import io.github.kaleb233.mcas.FakeApi
import io.github.kaleb233.mcas.MainDispatcherRule
import io.github.kaleb233.mcas.appScope
import io.github.kaleb233.mcas.client.LiveEvent
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.remote
import io.github.kaleb233.mcas.testGraph
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class HistoryViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val api = FakeApi()
    private val today = LocalDate.of(2026, 11, 20)

    private fun summary(date: String, reactions: Int = 0) =
        DaySummaryDto(date, null, 500, 0, 2, emptyList(), emptyList(), emptyList(), 0, 0, reactions, null, emptyList())

    private var graph: io.github.kaleb233.mcas.AppGraph? = null

    private suspend fun TestScope.open(handle: SavedStateHandle = SavedStateHandle()): HistoryViewModel {
        val graph = testGraph(api, appScope()).also { it.session.load() }
        this@HistoryViewModelTest.graph = graph
        return HistoryViewModel(graph, handle).also { advanceUntilIdle() }
    }

    @Test
    fun `a month loads from the day before, so a reaction across midnight counts once`() = runTest {
        // The server counts a reaction on the day it started; the day before belongs to last month and is dropped.
        api.on(Endpoints.days) { listOf(summary("2026-10-31", reactions = 1), summary("2026-11-01"), summary("2026-11-03", reactions = 2)) }
        val vm = open()
        val query = api.callsTo(Endpoints.days).single().query
        assertEquals(mapOf("from" to "2026-10-31", "to" to "2026-12-01"), query, "with the days before and after, for a reaction across midnight")
        val state = vm.state.value
        assertEquals(YearMonth.of(2026, 11), state.loaded)
        assertEquals(setOf(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 3)), state.days.keys)
        assertEquals(2, state.days.getValue(LocalDate.of(2026, 11, 3)).reactionCount)
        assertEquals(today, state.selected)
    }

    @Test
    fun `months go back and forth but never into the future`() = runTest {
        api.on(Endpoints.days) { emptyList<DaySummaryDto>() }
        val vm = open()
        vm.nextMonth()
        assertEquals(YearMonth.of(2026, 11), vm.state.value.month)
        vm.previousMonth()
        advanceUntilIdle()
        assertEquals(YearMonth.of(2026, 10), vm.state.value.month)
        assertEquals(LocalDate.of(2026, 10, 31), vm.state.value.selected, "a past month opens on its last day")
        assertEquals(mapOf("from" to "2026-09-30", "to" to "2026-11-01"), api.callsTo(Endpoints.days).last().query)
        vm.nextMonth()
        advanceUntilIdle()
        assertEquals(today, vm.state.value.selected)
    }

    @Test
    fun `only days of the shown month up to today can be selected`() = runTest {
        api.on(Endpoints.days) { emptyList<DaySummaryDto>() }
        val vm = open()
        vm.select(LocalDate.of(2026, 11, 21))
        vm.select(LocalDate.of(2026, 10, 2))
        assertEquals(today, vm.state.value.selected)
        vm.select(LocalDate.of(2026, 11, 2))
        assertEquals(LocalDate.of(2026, 11, 2), vm.state.value.selected)
    }

    @Test
    fun `month and day survive the app being stopped`() = runTest {
        api.on(Endpoints.days) { emptyList<DaySummaryDto>() }
        val handle = SavedStateHandle()
        val vm = open(handle)
        vm.previousMonth()
        vm.select(LocalDate.of(2026, 10, 7))
        val restored = open(SavedStateHandle(handle.keys().associateWith { handle.get<Any>(it) }))
        assertEquals(YearMonth.of(2026, 10), restored.state.value.month)
        assertEquals(LocalDate.of(2026, 10, 7), restored.state.value.selected)
    }

    @Test
    fun `a change elsewhere reloads quietly, a failure keeps the month shown`() = runTest {
        var fail = false
        api.on(Endpoints.days) { if (fail) McasException(Problem.Unreachable) else listOf(summary("2026-11-02")) }
        val vm = open()
        val live = graph!!.session.remote.server.live
        live.start()
        advanceUntilIdle()
        api.events.emit(LiveEvent.Ready(4))
        fail = true
        api.events.emit(LiveEvent.Change(5, listOf("drink_entries"), listOf("web")))
        advanceUntilIdle()
        assertEquals(Problem.Unreachable, vm.state.value.problem)
        assertEquals(setOf(LocalDate.of(2026, 11, 2)), vm.state.value.days.keys)
        fail = false
        vm.refresh()
        advanceUntilIdle()
        assertNull(vm.state.value.problem)
        live.stop()
    }
}
