package io.github.kaleb233.mcas.ui.today

import androidx.lifecycle.SavedStateHandle
import com.mcas.core.Ids
import com.mcas.core.api.DailyLogDto
import com.mcas.core.api.DayDetailDto
import com.mcas.core.api.DaySummaryDto
import com.mcas.core.api.Endpoint
import com.mcas.core.api.Endpoints
import io.github.kaleb233.mcas.FakeApi
import io.github.kaleb233.mcas.ReminderFakes
import io.github.kaleb233.mcas.appScope
import io.github.kaleb233.mcas.MainDispatcherRule
import io.github.kaleb233.mcas.TestData
import io.github.kaleb233.mcas.client.Answer
import io.github.kaleb233.mcas.client.LiveEvent
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.data.reminder.EnergyAnswer
import io.github.kaleb233.mcas.data.reminder.EnergyNote
import io.github.kaleb233.mcas.data.reminder.Filled
import io.github.kaleb233.mcas.remote
import io.github.kaleb233.mcas.testGraph
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import org.junit.Rule
import java.time.LocalDate
import java.time.LocalTime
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

    private fun log(energy: Int?) = TestData.dailyLog("2026-11-20", energy, rev = 3)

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
        // What counts without an entry belongs to the day, too.
        for ((i, table) in listOf("medication_schedules", "intake_exceptions").withIndex()) {
            api.events.emit(LiveEvent.Change(13L + i, listOf(table), listOf("web")))
            advanceTimeBy(400)
            assertEquals(3 + i, api.callsTo(Endpoints.day).size, table)
        }
        assertNull(vm.state.value.problem)
        connection.server.live.stop()
    }

    // ---- The energy of every day -----------------------------------------------------------

    private val fakes = ReminderFakes()
    private var now = TestData.NOW

    private fun at(date: LocalDate, time: String) = date.atTime(LocalTime.parse(time)).atZone(TestData.ZONE).toInstant().toEpochMilli()

    /** Days with entries, and their energy. */
    private fun journal(vararg energy: Pair<String, Int?>) {
        val stored = energy.toMap().toMutableMap()
        fun log(date: String) = TestData.dailyLog(date, stored[date], rev = 3)
        api.on(Endpoints.day) { call -> call.path.getValue("date").let { date -> day(date, if (date in stored) log(date) else null) } }
        api.on(Endpoints.days) { call ->
            val range = call.query.getValue("from")!!..call.query.getValue("to")!!
            stored.keys.filter { it in range }.map { date -> DaySummaryDto(date, log(date), 0, 0, 1, emptyList(), emptyList(), emptyList(), 0, 0, 0, null, emptyList()) }
        }
        api.on(Endpoints.patchDailyLog) { call ->
            val date = call.path.getValue("date")
            stored[date] = ((call.input as JsonObject).getValue("energyLevel") as JsonPrimitive).intOrNull
            log(date)
        }
    }

    private suspend fun TestScope.screen(handle: SavedStateHandle = SavedStateHandle()): TodayViewModel {
        val graph = testGraph(api, appScope(), clock = { now }, reminders = fakes).also { it.session.load() }
        return TodayViewModel(graph, handle).also {
            it.shown()
            advanceUntilIdle()
        }
    }

    private val TodayViewModel.asked get() = state.value.energyDays.map { it.date.dayOfMonth to it.level }

    @Test
    fun `asks for today and for days of the last three without a value`() = runTest {
        journal("2026-11-12" to 1, "2026-11-16" to null, "2026-11-17" to null, "2026-11-18" to 2)
        val vm = screen()
        // Today, yesterday (no entry at all) and the 17th; the 16th is too long ago.
        assertEquals(listOf(20 to null, 19 to null, 17 to null), vm.asked)
        vm.previousDay()
        advanceUntilIdle()
        assertEquals(emptyList(), vm.asked, "another day has its scale in the check-in")
        vm.nextDay()
        advanceUntilIdle()
        assertEquals(listOf(20 to null, 19 to null, 17 to null), vm.asked)
    }

    @Test
    fun `does not ask about days before the journal was in use`() = runTest {
        journal("2026-11-19" to null)
        assertEquals(listOf(20 to null, 19 to null), screen().asked)
        journal()
        assertEquals(listOf<Pair<Int, Int?>>(20 to null), screen().asked)
    }

    @Test
    fun `a day that got its value stays until the person comes back`() = runTest {
        journal("2026-11-18" to 1, "2026-11-19" to 1)
        fakes.notifier.show(today, EnergyNote.Open, 0)
        val vm = screen()
        assertEquals(listOf<Pair<Int, Int?>>(20 to null), vm.asked)
        vm.fillEnergy(today, 2)
        assertEquals(EnergyDay(today, 2, saving = true), vm.state.value.energyDays.single())
        assertEquals(emptyMap(), fakes.notifier.shown, "answered here, the reminder goes")
        advanceUntilIdle()
        assertEquals(EnergyDay(today, 2), vm.state.value.energyDays.single())
        assertEquals(2, vm.state.value.day?.dailyLog?.energyLevel, "the check-in knows it, too")
        // A slip is put right on the same scale.
        vm.fillEnergy(today, 1)
        advanceUntilIdle()
        assertEquals(listOf<Pair<Int, Int?>>(20 to 1), vm.asked)
        vm.shown()
        advanceUntilIdle()
        assertEquals(emptyList(), vm.asked)
        assertEquals(today, fakes.store.state.value.filled)
    }

    @Test
    fun `the last of two quick taps counts`() = runTest {
        journal()
        val vm = screen()
        vm.fillEnergy(today, 2)
        vm.fillEnergy(today, -1)
        advanceUntilIdle()
        assertEquals(EnergyDay(today, -1), vm.state.value.energyDays.single())
        assertEquals(-1, vm.state.value.day?.dailyLog?.energyLevel)
        vm.fillEnergy(today, null)
        advanceUntilIdle()
        assertEquals(EnergyDay(today, null), vm.state.value.energyDays.single(), "taken back")
        assertNull(vm.state.value.day?.dailyLog?.energyLevel)
    }

    @Test
    fun `says when the value waits, was there already or was refused`() = runTest {
        journal()
        val vm = screen()
        api.on(Endpoints.day) { McasException(Problem.Unreachable) }
        vm.fillEnergy(today, 1)
        advanceUntilIdle()
        assertEquals(EnergyDay(today, 1, filled = Filled.Waiting), vm.state.value.energyDays.single())
        vm.shown()
        advanceUntilIdle()
        assertEquals(EnergyDay(today, 1, filled = Filled.Waiting), vm.state.value.energyDays.single(), "stays as long as it waits")

        // The server is back, and somebody has entered another value in the web app.
        journal("2026-11-20" to -2)
        vm.fillEnergy(today, 3)
        advanceUntilIdle()
        assertEquals(EnergyDay(today, -2, filled = Filled.Taken(-2)), vm.state.value.energyDays.single())

        val refused = Problem.Server(400, "validation")
        api.on(Endpoints.patchDailyLog) { McasException(refused) }
        vm.fillEnergy(today, 3)
        advanceUntilIdle()
        assertEquals(EnergyDay(today, -2, filled = Filled.Failed(refused)), vm.state.value.energyDays.single(), "shows what counts")
    }

    @Test
    fun `an error is history when the person comes back`() = runTest {
        journal()
        val refused = Problem.Server(400, "validation")
        api.on(Endpoints.patchDailyLog) { McasException(refused) }
        val vm = screen()
        vm.fillEnergy(today, 3)
        advanceUntilIdle()
        assertEquals(EnergyDay(today, null, filled = Filled.Failed(refused)), vm.state.value.energyDays.single())
        vm.shown()
        advanceUntilIdle()
        assertEquals(EnergyDay(today), vm.state.value.energyDays.single())
    }

    @Test
    fun `a day that could not be loaded is tried again when the person comes back`() = runTest {
        journal("2026-11-20" to 1)
        api.on(Endpoints.day) { McasException(Problem.Unreachable) }
        val vm = screen()
        assertEquals(Problem.Unreachable, vm.state.value.problem)
        journal("2026-11-20" to 1)
        vm.shown()
        advanceUntilIdle()
        assertNull(vm.state.value.problem)
        assertEquals("2026-11-20", vm.state.value.day?.date)
        assertEquals(emptyList(), vm.asked, "there is a value")
    }

    @Test
    fun `an answer from the notification that waits shows here and is gone once saved`() = runTest {
        journal()
        api.on(Endpoints.day) { McasException(Problem.Unreachable) }
        fakes.store.update { it.copy(waiting = listOf(EnergyAnswer("2026-11-20", 2, emptyList(), now))) }
        val graph = testGraph(api, appScope(), clock = { now }, reminders = fakes).also { it.session.load() }
        val vm = TodayViewModel(graph, SavedStateHandle())
        vm.shown()
        advanceUntilIdle()
        assertEquals(EnergyDay(today, 2, filled = Filled.Waiting), vm.state.value.energyDays.single())
        journal()
        graph.energy.deliver()
        advanceUntilIdle()
        assertEquals(EnergyDay(today, 2), vm.state.value.energyDays.single())
        assertEquals(2, vm.state.value.day?.dailyLog?.energyLevel)
    }

    @Test
    fun `the card says what became of a value that waited`() = runTest {
        journal()
        val graph = testGraph(api, appScope(), clock = { now }, reminders = fakes).also { it.session.load() }
        val vm = TodayViewModel(graph, SavedStateHandle())
        vm.shown()
        advanceUntilIdle()
        api.on(Endpoints.day) { McasException(Problem.Unreachable) }
        vm.fillEnergy(today, 1)
        advanceUntilIdle()
        // Meanwhile another one was entered in the web app.
        journal("2026-11-20" to -2)
        graph.energy.deliver()
        advanceUntilIdle()
        assertEquals(EnergyDay(today, -2, filled = Filled.Taken(-2)), vm.state.value.energyDays.single())

        api.on(Endpoints.day) { McasException(Problem.Unreachable) }
        vm.fillEnergy(today, 3)
        advanceUntilIdle()
        val revoked = Problem.Server(401, "device_revoked")
        api.on(Endpoints.day) { McasException(revoked) }
        graph.energy.deliver()
        advanceUntilIdle()
        assertEquals(EnergyDay(today, null, filled = Filled.Failed(revoked)), vm.state.value.energyDays.single())
    }

    @Test
    fun `the scale takes its place before the day is loaded`() = runTest {
        journal("2026-11-20" to 1)
        val answer = CompletableDeferred<Unit>()
        val slow = object : McasApi by api {
            override suspend fun <I, O> call(endpoint: Endpoint<I, O>, input: I, path: Map<String, String>, query: Map<String, String?>, editedAt: Long?): Answer<O> {
                answer.await()
                return api.call(endpoint, input, path, query, editedAt)
            }
        }
        suspend fun screen() = TodayViewModel(testGraph(slow, appScope(), clock = { now }, reminders = fakes).also { it.session.load() }, SavedStateHandle())
        val unknown = screen()
        fakes.store.update { it.copy(filled = today) }
        val known = screen()
        runCurrent()
        assertEquals(listOf<Pair<Int, Int?>>(20 to null), unknown.asked, "probably missing")
        assertEquals(emptyList(), known.asked, "nothing has to move")
        answer.complete(Unit)
        advanceUntilIdle()
        assertEquals(emptyList(), unknown.asked, "there was a value")
        assertEquals(emptyList(), known.asked)
    }

    @Test
    fun `at night it asks about the day that is over, not about the one that just began`() = runTest {
        journal("2026-11-18" to 1)
        now = at(today, "00:40")
        assertEquals(listOf<Pair<Int, Int?>>(19 to null), screen().asked)
        now = at(today, "05:00")
        assertEquals(listOf<Pair<Int, Int?>>(20 to null, 19 to null), screen().asked)
    }

    @Test
    fun `left open overnight, the app shows the new day`() = runTest {
        journal("2026-11-20" to null)
        val vm = screen()
        now = at(today.plusDays(1), "07:00")
        vm.shown()
        advanceUntilIdle()
        assertEquals(today.plusDays(1), vm.state.value.date)
        assertEquals(today.plusDays(1), vm.state.value.today)
        assertEquals(listOf<Pair<Int, Int?>>(21 to null, 20 to null), vm.asked)
        // An older day the person looks at stays.
        vm.previousDay()
        now = at(today.plusDays(2), "07:00")
        vm.shown()
        advanceUntilIdle()
        assertEquals(today, vm.state.value.date)
    }

    @Test
    fun `the check-in's own scale also answers the reminder`() = runTest {
        journal("2026-11-20" to 1)
        val vm = screen()
        fakes.notifier.show(today, EnergyNote.Open, 0)
        vm.setCheckIn("energyLevel", JsonPrimitive(3))
        advanceUntilIdle()
        assertEquals(emptyMap(), fakes.notifier.shown)
        assertEquals(today, fakes.store.state.value.filled)
        vm.setCheckIn("energyLevel", JsonNull)
        advanceUntilIdle()
        assertNull(fakes.store.state.value.filled)
    }
}
