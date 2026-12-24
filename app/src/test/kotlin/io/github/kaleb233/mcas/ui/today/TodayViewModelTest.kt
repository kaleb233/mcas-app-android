package io.github.kaleb233.mcas.ui.today

import androidx.lifecycle.SavedStateHandle
import com.mcas.core.Ids
import com.mcas.core.api.DailyLogDto
import com.mcas.core.api.DayDetailDto
import com.mcas.core.api.Endpoints
import io.github.kaleb233.mcas.FakeApi
import io.github.kaleb233.mcas.appScope
import io.github.kaleb233.mcas.MainDispatcherRule
import io.github.kaleb233.mcas.TestData
import io.github.kaleb233.mcas.client.LiveEvent
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.remote
import io.github.kaleb233.mcas.testGraph
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Rule
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class TodayViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val api = FakeApi()
    private val today = LocalDate.of(2026, 11, 20)

    private fun day(date: String, log: DailyLogDto? = null) = DayDetailDto(
        date, log, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(),
    )

    private fun log(energy: Int?) = DailyLogDto(Ids.dailyLogId("2026-11-20"), "2026-11-20", null, null, energy, null, null, null, null, null, null, 3, 0, 0)

    @Test
    fun `loads today and never a day in the future`() = runTest {
        api.on(Endpoints.day) { call -> day(call.path.getValue("date")) }
        val graph = testGraph(api, appScope()).also { it.session.load() }
        val vm = TodayViewModel(graph, SavedStateHandle())
        advanceUntilIdle()
        assertEquals(today, vm.state.value.date)
        assertEquals("2026-11-20", vm.state.value.day?.date)
        vm.nextDay()
        assertEquals(today, vm.state.value.date)
        vm.previousDay()
        advanceUntilIdle()
        assertEquals("2026-11-19", vm.state.value.day?.date)
    }

    @Test
    fun `check-in fields are saved one by one and a failure brings the stored value back`() = runTest {
        api.on(Endpoints.day) { day("2026-11-20", log(1)) }
        var fail = false
        api.on(Endpoints.patchDailyLog) { if (fail) McasException(Problem.Unreachable) else log(2) }
        val graph = testGraph(api, appScope()).also { it.session.load() }
        val vm = TodayViewModel(graph, SavedStateHandle())
        advanceUntilIdle()

        vm.setCheckIn("energyLevel", JsonPrimitive(2))
        advanceUntilIdle()
        val call = api.callsTo(Endpoints.patchDailyLog).single()
        assertEquals(JsonObject(mapOf("energyLevel" to JsonPrimitive(2))), call.input)
        assertEquals(mapOf("date" to "2026-11-20"), call.path)
        assertEquals(TestData.NOW, call.editedAt)
        assertEquals(2, vm.state.value.day?.dailyLog?.energyLevel)
        assertEquals(emptyMap(), vm.state.value.pendingCheckIn)

        fail = true
        vm.setCheckIn("energyLevel", JsonPrimitive(-1))
        advanceUntilIdle()
        assertEquals(Problem.Unreachable, vm.state.value.checkInProblem)
        assertEquals(2, vm.state.value.day?.dailyLog?.energyLevel)
        assertEquals(emptyMap(), vm.state.value.pendingCheckIn)
    }

    @Test
    fun `a change from the web reloads the day, bundled`() = runTest {
        api.on(Endpoints.day) { day("2026-11-20") }
        val graph = testGraph(api, appScope()).also { it.session.load() }
        val vm = TodayViewModel(graph, SavedStateHandle())
        advanceUntilIdle()
        val connection = graph.session.remote
        connection.server.live.start()
        advanceUntilIdle()
        api.events.emit(LiveEvent.Ready(10))
        api.events.emit(LiveEvent.Change(11, listOf("drink_entries"), listOf("web")))
        api.events.emit(LiveEvent.Change(12, listOf("meal_entries"), listOf("web")))
        advanceTimeBy(400)
        assertEquals(2, api.callsTo(Endpoints.day).size, "two changes, one reload")
        assertNull(vm.state.value.problem)
        connection.server.live.stop()
    }
}
