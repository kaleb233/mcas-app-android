package io.github.kaleb233.mcas.data.reminder

import com.mcas.core.Ids
import com.mcas.core.api.DailyLogDto
import com.mcas.core.api.DayDetailDto
import com.mcas.core.api.Endpoints
import com.mcas.core.api.ErrorCodes
import com.mcas.core.api.EveningInput
import com.mcas.core.api.FoodInput
import com.mcas.core.api.UsualMealEntryInput
import com.mcas.core.api.UsualMealInput
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.FakeApi
import io.github.kaleb233.mcas.MainDispatcherRule
import io.github.kaleb233.mcas.MemoryPairingStore
import io.github.kaleb233.mcas.ReminderFakes
import io.github.kaleb233.mcas.TestData
import io.github.kaleb233.mcas.appScope
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.create
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.data.ReminderSetting
import io.github.kaleb233.mcas.local.InProcessServer
import io.github.kaleb233.mcas.syncGraph
import io.github.kaleb233.mcas.testGraph
import io.github.kaleb233.mcas.testServer
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Rule
import org.junit.rules.TemporaryFolder

/** When the reminder asks, and what its notification says after a tap. The clock is the test's own ([now]). */
@OptIn(ExperimentalCoroutinesApi::class)
class ReminderTest {
    @get:Rule
    val main = MainDispatcherRule()

    @get:Rule
    val folder = TemporaryFolder()

    private val friday = LocalDate.of(2026, 11, 20)
    private val saturday = friday.plusDays(1)
    private val fakes = ReminderFakes()
    private val shown: Map<LocalDate, DayNote> get() = fakes.notifier.shown.toMap()
    private val api = FakeApi()

    /** Energy per day on the server. */
    private val stored = mutableMapOf<String, Int>()
    private var now = at(friday, "18:00")

    init {
        api.on(Endpoints.day) { call ->
            val date = call.path.getValue("date")
            DayDetailDto(
                date, stored[date]?.let { log(date, it) }, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(),
                emptyList(), emptyList(), emptyList(), emptyList(),
            )
        }
        api.on(Endpoints.patchDailyLog) { call ->
            val date = call.path.getValue("date")
            stored[date] = call.input.toString().filter { it.isDigit() || it == '-' }.toInt()
            log(date, stored.getValue(date))
        }
    }

    private fun log(date: String, energy: Int) = TestData.dailyLog(date, energy)

    private fun at(date: LocalDate, time: String) = LocalDateTime.of(date, LocalTime.parse(time)).atZone(TestData.ZONE).toInstant().toEpochMilli()

    private suspend fun TestScope.app(setting: ReminderSetting = ReminderSetting(on = true)): AppGraph =
        testGraph(api, appScope(), clock = { now }, reminders = fakes).also {
            it.session.load()
            it.reminder.set(setting)
        }

    /** The alarm goes off at the time it was set to. */
    private suspend fun AppGraph.alarm() {
        now = fakes.alarm.at ?: error("no alarm")
        reminder.check()
    }

    @Test
    fun `asks in the evening and once more the next morning`() = runTest {
        val graph = app()
        assertEquals(at(friday, "21:00"), fakes.alarm.at)
        graph.alarm()
        assertEquals(mapOf<LocalDate, DayNote>(friday to EnergyNote.Open), shown)
        assertEquals(at(saturday, "05:00"), fakes.notifier.until)
        assertEquals(at(saturday, "09:00"), fakes.alarm.at)
        graph.alarm()
        assertEquals(listOf<Pair<LocalDate, DayNote>>(friday to EnergyNote.Open, friday to EnergyNote.Open), fakes.notifier.history)
        assertEquals(at(saturday.plusDays(1), "00:00"), fakes.notifier.until)
        graph.alarm()
        assertEquals(mapOf<LocalDate, DayNote>(saturday to EnergyNote.Open), shown, "one question at a time")
    }

    @Test
    fun `does not ask when the value is there`() = runTest {
        val graph = app()
        stored["2026-11-20"] = 1
        graph.alarm()
        graph.alarm()
        assertEquals(emptyList(), fakes.notifier.history)
        assertEquals(at(saturday, "21:00"), fakes.alarm.at, "and goes on")
    }

    @Test
    fun `whatever wakes the app up, no question comes twice`() = runTest {
        val graph = app()
        graph.alarm()
        fakes.notifier.shown.clear()
        now = at(friday, "23:10")
        graph.reminder.check()
        now = at(saturday, "07:00")
        graph.reminder.check()
        assertEquals(emptyMap(), shown, "dismissed is dismissed")
        // The phone was off at nine.
        now = at(saturday, "11:30")
        graph.reminder.check()
        assertEquals(mapOf<LocalDate, DayNote>(friday to EnergyNote.Open), shown)
    }

    @Test
    fun `starts with the next question, not with one whose time is over`() = runTest {
        now = at(friday, "22:00")
        val graph = app()
        assertEquals(at(saturday, "09:00"), fakes.alarm.at)
        graph.reminder.check()
        assertEquals(emptyMap(), shown)
        // Moved to a time that is still to come today: asked again, for whoever tries it out.
        graph.alarm()
        graph.reminder.set(ReminderSetting(on = true, LocalTime.of(9, 30)))
        graph.reminder.set(ReminderSetting(on = true, LocalTime.of(21, 0)))
        assertEquals(at(saturday, "21:00"), fakes.alarm.at)
        graph.alarm()
        assertEquals(mapOf<LocalDate, DayNote>(saturday to EnergyNote.Open), shown)
    }

    @Test
    fun `switched off it is silent`() = runTest {
        val graph = app()
        graph.alarm()
        graph.reminder.set(ReminderSetting(on = false))
        assertNull(fakes.alarm.at)
        assertEquals(emptyMap(), shown)
        now = at(saturday, "09:00")
        graph.reminder.check()
        graph.reminder.start()
        assertNull(fakes.alarm.at)
        assertEquals(emptyMap(), shown)
    }

    @Test
    fun `the clock can go back`() = runTest {
        val graph = app()
        graph.alarm()
        fakes.notifier.shown.clear()
        // Flown west: it is afternoon again, and in the evening the day is still without a value.
        now = at(friday, "15:00")
        graph.reminder.check()
        assertEquals(emptyMap(), shown)
        assertEquals(at(friday, "21:00"), fakes.alarm.at)
        graph.alarm()
        assertEquals(mapOf<LocalDate, DayNote>(friday to EnergyNote.Open), shown)
    }

    @Test
    fun `a new process sets the alarm again`() = runTest {
        val graph = app()
        fakes.alarm.at = null
        graph.reminder.start()
        assertEquals(at(friday, "21:00"), fakes.alarm.at)
        assertEquals(emptyMap(), shown)
    }

    @Test
    fun `a tap saves for the day of the question, also after midnight`() = runTest {
        val graph = app()
        graph.alarm()
        now = at(saturday, "00:20")
        graph.reminder.answer(EnergyTap(friday, 1, seen = null))
        assertEquals(mapOf("2026-11-20" to 1), stored)
        assertEquals(mapOf<LocalDate, DayNote>(friday to EnergyNote.Saved(1)), shown)
        assertEquals(now + Reminder.NOTE_MS, fakes.notifier.until, "says so for a moment")
        // A slip: the notification marks +1, another tap replaces it.
        graph.reminder.answer(EnergyTap(friday, 2, seen = 1))
        assertEquals(mapOf("2026-11-20" to 2), stored)
        graph.alarm()
        assertEquals(2, api.callsTo(Endpoints.patchDailyLog).size)
        assertEquals(EnergyNote.Saved(2), fakes.notifier.history.last().second, "no question in the morning")
    }

    @Test
    fun `the notification says what became of the answer`() = runTest {
        val graph = app()
        graph.alarm()
        stored["2026-11-20"] = -1
        graph.reminder.answer(EnergyTap(friday, 2, seen = null))
        assertEquals(mapOf<LocalDate, DayNote>(friday to EnergyNote.Taken(-1)), shown)

        api.on(Endpoints.day) { McasException(Problem.Unreachable) }
        graph.reminder.answer(EnergyTap(friday, 2, seen = -1))
        assertEquals(mapOf<LocalDate, DayNote>(friday to EnergyNote.Waiting(2)), shown)

        api.on(Endpoints.day) { McasException(Problem.Server(401, ErrorCodes.DEVICE_REVOKED)) }
        graph.reminder.answer(EnergyTap(friday, 2, seen = 2))
        assertEquals(mapOf<LocalDate, DayNote>(friday to EnergyNote.Failed), shown)
        assertEquals(at(saturday, "05:00"), fakes.notifier.until, "stays, or the person would think it is saved")
    }

    @Test
    fun `a slow server gets a word in between`() = runTest {
        val graph = app()
        graph.alarm()
        val slow = CompletableDeferred<Unit>()
        val saving = object : io.github.kaleb233.mcas.client.McasApi by api {
            override suspend fun <I, O> call(
                endpoint: com.mcas.core.api.Endpoint<I, O>, input: I, path: Map<String, String>, query: Map<String, String?>, editedAt: Long?,
            ) = slow.await().let { api.call(endpoint, input, path, query, editedAt) }
        }
        val other = testGraph(saving, appScope(), clock = { now }, reminders = fakes).also { it.session.load() }
        val answer = launch { other.reminder.answer(EnergyTap(friday, 2, seen = null)) }
        runCurrent()
        assertEquals(mapOf<LocalDate, DayNote>(friday to EnergyNote.Open), shown)
        advanceTimeBy(Reminder.SLOW_MS + 1)
        assertEquals(mapOf<LocalDate, DayNote>(friday to EnergyNote.Sending(2)), shown)
        slow.complete(Unit)
        answer.join()
        assertEquals(mapOf<LocalDate, DayNote>(friday to EnergyNote.Saved(2)), shown)
    }

    @Test
    fun `answered in the app, the question goes`() = runTest {
        val graph = app()
        graph.alarm()
        graph.reminder.settled(saturday)
        assertEquals(mapOf<LocalDate, DayNote>(friday to EnergyNote.Open), shown)
        graph.reminder.settled(friday)
        assertEquals(emptyMap(), shown)
    }

    @Test
    fun `with sync the answer goes to the server at once`() = runTest {
        testServer(folder.newFolder("server"), clock = { now }).use { server ->
            val graph = syncGraph(
                folder.newFolder("phone"), server.api(), appScope(), store = MemoryPairingStore(TestData.PAIRING.copy(sync = true)), clock = { now }, reminders = fakes,
            )
            graph.session.load()
            graph.session.fetch()
            advanceUntilIdle()
            // Nobody looks at the app: without the tap, nothing would be sent.
            graph.reminder.answer(EnergyTap(friday, 3, seen = null))
            assertEquals(3, server.stored()?.energyLevel)
            assertEquals(mapOf<LocalDate, DayNote>(friday to EveningNote.Ask(EnergyNote.Saved(3), emptyList())), shown)
            graph.reminder.answer(EveningYes(friday, emptyList()))
            assertEquals(Ratings(0, 0, 0), Ratings.of(server.stored()))
            assertEquals(mapOf<LocalDate, DayNote>(friday to EveningNote.Saved(emptyList())), shown)
            graph.session.connection?.close()
        }
    }

    // ---- Everything else as usual? (ADR 0024) ----------------------------------------------

    private suspend fun InProcessServer.stored(date: LocalDate = friday) = web.get(Endpoints.day, mapOf("date" to date.toString())).dailyLog

    /** Client mode with a server that knows the evening answer and two usual meals, breakfast and dinner. */
    private fun evening(block: suspend TestScope.(AppGraph, InProcessServer, InProcessServer.DeviceApi, List<KnownMeal>) -> Unit) = runTest {
        testServer(folder.newFolder("server"), clock = { now }).use { server ->
            val food = server.web.create(Endpoints.foods, FoodInput("Haferflocken")).id
            val meals = listOf("Frühstück" to "08:00", "Abendessen" to "18:30").map { (name, time) ->
                KnownMeal.of(server.web.create(Endpoints.usualMeals, UsualMealInput(name, time, listOf(food))))
            }
            val line = server.api()
            val graph = testGraph(line, appScope(), clock = { now }, reminders = fakes)
            graph.session.load()
            graph.evening.serverIs(server.revision)
            graph.reminder.set(ReminderSetting(on = true))
            block(graph, server, line, meals)
        }
    }

    @Test
    fun `after the energy it asks whether everything else was as usual, and yes enters the meals`() = evening { graph, server, _, meals ->
        graph.alarm()
        assertEquals(mapOf<LocalDate, DayNote>(friday to EnergyNote.Open), shown)
        graph.reminder.answer(EnergyTap(friday, 1, seen = null))
        assertEquals(mapOf<LocalDate, DayNote>(friday to EveningNote.Ask(EnergyNote.Saved(1), meals)), shown)
        assertEquals(at(saturday, "05:00"), fakes.notifier.until, "a question stays")
        graph.reminder.answer(EveningYes(friday, meals))
        assertEquals(mapOf<LocalDate, DayNote>(friday to EveningNote.Saved(meals)), shown)
        assertEquals(now + Reminder.NOTE_MS, fakes.notifier.until)
        val day = server.web.get(Endpoints.day, mapOf("date" to "2026-11-20"))
        assertEquals(1, day.dailyLog?.energyLevel)
        assertEquals(Ratings(0, 0, 0), Ratings.of(day.dailyLog))
        assertEquals(2, day.meals.size)
        graph.alarm()
        assertEquals(EveningNote.Saved(meals), fakes.notifier.history.last().second, "no question in the morning")
    }

    @Test
    fun `with the energy there it asks only for the rest`() = evening { graph, server, _, meals ->
        graph.energy.fill(friday, 2, seen = null)
        graph.alarm()
        assertEquals(mapOf<LocalDate, DayNote>(friday to EveningNote.Ask(null, meals)), shown)
        server.web.call(Endpoints.evening, EveningInput(1, 0, 0), mapOf("date" to "2026-11-20"))
        fakes.notifier.shown.clear()
        graph.alarm()
        assertEquals(emptyMap(), shown, "said in the web app meanwhile")
    }

    @Test
    fun `an answer to the question that comes too late replaces nothing`() = evening { graph, server, _, meals ->
        graph.alarm()
        server.web.call(Endpoints.evening, EveningInput(1, 0, 1), mapOf("date" to "2026-11-20"))
        graph.reminder.answer(EveningYes(friday, meals))
        assertEquals(mapOf<LocalDate, DayNote>(friday to EveningNote.Taken), shown)
        assertEquals(Ratings(1, 0, 1), Ratings.of(server.stored()))
    }

    @Test
    fun `without a connection both answers wait and both arrive`() = evening { graph, server, line, meals ->
        graph.evening.known(server.web.get(Endpoints.day, mapOf("date" to "2026-11-20")))
        line.down = Problem.Unreachable
        graph.alarm()
        graph.reminder.answer(EnergyTap(friday, -1, seen = null))
        assertEquals(mapOf<LocalDate, DayNote>(friday to EveningNote.Ask(EnergyNote.Waiting(-1), meals)), shown)
        graph.reminder.answer(EveningYes(friday, meals))
        assertEquals(mapOf<LocalDate, DayNote>(friday to EveningNote.Waiting(meals)), shown)
        line.down = null
        assertTrue(graph.deliver())
        val day = server.web.get(Endpoints.day, mapOf("date" to "2026-11-20"))
        assertEquals(-1 to Ratings(0, 0, 0), day.dailyLog?.energyLevel to Ratings.of(day.dailyLog))
        assertEquals(2, day.meals.size)
    }

    @Test
    fun `a slow server is not asked twice for the same day`() = evening { graph, _, line, meals ->
        now = at(friday, "21:00")
        line.before = { delay(3_000) }
        // As long as Android lets the app work for a notification.
        launch { withTimeoutOrNull(9_000) { graph.reminder.answer(EnergyTap(friday, 1, seen = null)) } }.join()
        assertEquals(EveningNote.Ask(EnergyNote.Saved(1), meals), fakes.notifier.history.last().second)
    }

    @Test
    fun `only meals that got an entry are said to be in the journal`() = evening { graph, server, line, meals ->
        now = at(friday, "21:00")
        graph.evening.known(server.web.get(Endpoints.day, mapOf("date" to "2026-11-20")))
        val (breakfast, dinner) = meals
        val path = mapOf("id" to breakfast.id)
        val entry = server.web.call(Endpoints.enterUsualMeal, UsualMealEntryInput("2026-11-20"), path).value
        server.web.call(Endpoints.meals.delete, Unit, mapOf("id" to entry.id), mapOf("baseRev" to "${entry.rev}"))
        // Asked without a connection, both were named; meanwhile breakfast was taken out of the day.
        line.down = Problem.Unreachable
        assertEquals(meals, graph.evening.question(friday, Look.Unreachable)?.meals)
        line.down = null
        graph.reminder.answer(EveningYes(friday, meals))
        assertEquals(mapOf<LocalDate, DayNote>(friday to EveningNote.Saved(listOf(dinner))), shown)
    }

    @Test
    fun `an older server is asked for nothing but the energy`() = evening { graph, _, _, _ ->
        graph.evening.serverIs(4)
        graph.alarm()
        graph.reminder.answer(EnergyTap(friday, 0, seen = null))
        assertEquals(mapOf<LocalDate, DayNote>(friday to EnergyNote.Saved(0)), shown)
        assertEquals(now + Reminder.NOTE_MS, fakes.notifier.until)
    }
}
