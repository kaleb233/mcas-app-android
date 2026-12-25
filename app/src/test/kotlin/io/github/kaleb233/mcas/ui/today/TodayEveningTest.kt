package io.github.kaleb233.mcas.ui.today

import androidx.lifecycle.SavedStateHandle
import com.mcas.core.api.DayDetailDto
import com.mcas.core.api.DrinkInput
import com.mcas.core.api.Endpoints
import com.mcas.core.api.EveningInput
import com.mcas.core.api.FoodInput
import com.mcas.core.api.UsualMealDto
import com.mcas.core.api.UsualMealEntryInput
import com.mcas.core.api.UsualMealInput
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.MainDispatcherRule
import io.github.kaleb233.mcas.Notice
import io.github.kaleb233.mcas.ReminderFakes
import io.github.kaleb233.mcas.TestData
import io.github.kaleb233.mcas.appScope
import io.github.kaleb233.mcas.client.LiveEvent
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.create
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.data.reminder.EnergyNote
import io.github.kaleb233.mcas.data.reminder.Filled
import io.github.kaleb233.mcas.data.reminder.KnownMeal
import io.github.kaleb233.mcas.data.reminder.Ratings
import io.github.kaleb233.mcas.local.InProcessServer
import io.github.kaleb233.mcas.testGraph
import io.github.kaleb233.mcas.testServer
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The evening question and the usual meals in Today, with a real server in the same process. */
@OptIn(ExperimentalCoroutinesApi::class)
class TodayEveningTest {
    @get:Rule
    val main = MainDispatcherRule()

    @get:Rule
    val folder = TemporaryFolder()

    private val today = LocalDate.of(2026, 11, 20)
    private var now = at("20:00")
    private val fakes = ReminderFakes()
    private val asUsual = Ratings(0, 0, 0)

    private fun at(time: String, date: LocalDate = today) = date.atTime(LocalTime.parse(time)).atZone(TestData.ZONE).toInstant().toEpochMilli()

    private suspend fun InProcessServer.day(date: LocalDate = today): DayDetailDto = web.get(Endpoints.day, mapOf("date" to "$date"))

    private suspend fun InProcessServer.answer(date: LocalDate, ratings: Ratings = asUsual) =
        web.call(Endpoints.evening, EveningInput(ratings.thirst!!, ratings.night!!, ratings.complaints!!), mapOf("date" to "$date"))

    private class Scene(val graph: AppGraph, val server: InProcessServer, val line: InProcessServer.DeviceApi, val breakfast: UsualMealDto, val dinner: UsualMealDto, val notices: List<Notice>)

    private fun scene(block: suspend TestScope.(Scene) -> Unit) = runTest {
        testServer(folder.newFolder("server"), clock = { now }).use { server ->
            val oats = server.web.create(Endpoints.foods, FoodInput("Haferflocken")).id
            val (breakfast, dinner) = listOf("Fruehstueck" to "08:00", "Abendessen" to "18:30").map { (name, time) ->
                server.web.create(Endpoints.usualMeals, UsualMealInput(name, time, listOf(oats)))
            }
            val line = server.api()
            val graph = testGraph(line, appScope(), clock = { now }, reminders = fakes)
            graph.session.load()
            graph.evening.serverIs(server.revision)
            val notices = mutableListOf<Notice>()
            backgroundScope.launch { graph.notices.collect(notices::add) }
            block(Scene(graph, server, line, breakfast, dinner, notices))
        }
    }

    private fun TestScope.screen(scene: Scene, handle: SavedStateHandle = SavedStateHandle()) = TodayViewModel(scene.graph, handle).also {
        it.shown()
        advanceUntilIdle()
    }

    private val TodayViewModel.asked get() = state.value.evenings.filter { it.answer == null }.map { it.date.dayOfMonth }

    @Test
    fun `yes answers the day and enters the meals named, and the answer stays until the person comes back`() = scene { scene ->
        fakes.notifier.show(today, EnergyNote.Open, 0)
        val vm = screen(scene)
        assertEquals(EveningDay(today, listOf(scene.breakfast, scene.dinner).map(KnownMeal::of)), vm.state.value.evenings.single())
        vm.answerAsUsual(today)
        assertTrue(vm.state.value.evenings.single().saving)
        assertEquals(emptyMap(), fakes.notifier.shown, "answered here, the reminder goes")
        advanceUntilIdle()
        val answered = vm.state.value.evenings.single()
        assertEquals(asUsual to false, answered.answer to answered.saving)
        assertEquals(2, scene.server.day().meals.size)
        assertEquals(2, vm.state.value.day?.meals?.size, "the journal below shows them")
        vm.shown()
        advanceUntilIdle()
        assertEquals(emptyList(), vm.state.value.evenings)
    }

    @Test
    fun `today is not asked about before the evening`() = scene { scene ->
        now = at("16:30")
        val vm = screen(scene)
        assertEquals(emptyList(), vm.state.value.evenings)
        assertTrue(vm.state.value.eveningPossible, "but it can be answered")
        now = at("17:00")
        vm.shown()
        advanceUntilIdle()
        assertEquals(listOf(20), vm.asked)
        assertEquals(listOf("Fruehstueck"), vm.state.value.evenings.single().meals.map { it.name }, "dinner is still to come")
    }

    @Test
    fun `days before are open only after one that was answered`() = scene { scene ->
        scene.server.web.create(Endpoints.drinks, DrinkInput("2026-11-17", at("10:00", today.minusDays(3)), volumeMl = 200))
        val vm = screen(scene)
        assertEquals(listOf(20), vm.asked, "someone new to it is asked once, not four times")
        scene.server.answer(today.minusDays(3))
        scene.server.answer(today.minusDays(1), Ratings(1, 0, 0))
        vm.shown()
        advanceUntilIdle()
        assertEquals(listOf(20, 18), vm.asked)
        vm.previousDay()
        advanceUntilIdle()
        assertEquals(emptyList(), vm.asked, "another day has it in the check-in")
        vm.nextDay()
        advanceUntilIdle()
        assertEquals(listOf(20, 18), vm.asked)
        vm.answerAsUsual(today.minusDays(2))
        advanceUntilIdle()
        assertEquals(asUsual, Ratings.of(scene.server.day(today.minusDays(2)).dailyLog))
        assertEquals(2, scene.server.day(today.minusDays(2)).meals.size)
        assertEquals(listOf(20), vm.asked)
    }

    @Test
    fun `no opens the form, and only what was eaten is entered`() = scene { scene ->
        val vm = screen(scene)
        vm.openEvening(today)
        advanceUntilIdle()
        val form = assertNotNull(vm.state.value.eveningForm)
        assertEquals(asUsual to setOf(scene.breakfast.id, scene.dinner.id), form.ratings to form.eaten)
        vm.editEvening { it.copy(ratings = Ratings(1, 0, -1), eaten = setOf(scene.dinner.id)) }
        vm.saveEvening()
        assertTrue(vm.state.value.eveningForm!!.saving)
        advanceUntilIdle()
        assertNull(vm.state.value.eveningForm)
        assertEquals(Ratings(1, 0, -1), vm.state.value.evenings.single().answer)
        val stored = scene.server.day()
        assertEquals(Ratings(1, 0, -1), Ratings.of(stored.dailyLog))
        assertEquals(listOf(scene.dinner.id), stored.usualMeals.filter { it.mealEntryId != null }.map { it.meal.id })

        // Changed later: the form starts with what is stored, and breakfast stays left out.
        vm.openEvening(today)
        advanceUntilIdle()
        assertEquals(Ratings(1, 0, -1) to emptySet<String>(), vm.state.value.eveningForm!!.let { it.ratings to it.eaten })
        vm.clearEvening()
        advanceUntilIdle()
        assertNull(vm.state.value.eveningForm)
        assertEquals(Ratings(), Ratings.of(scene.server.day().dailyLog))
        assertEquals(1, scene.server.day().meals.size, "eaten is eaten")
        assertEquals(listOf(20), vm.asked, "open again")
    }

    @Test
    fun `a slip can be put right at once, also while the day is not loaded again`() = scene { scene ->
        val vm = screen(scene)
        vm.openEvening(today)
        advanceUntilIdle()
        vm.editEvening { it.copy(ratings = Ratings(1, 0, 0), eaten = setOf(scene.dinner.id)) }
        // From here on every look at the day takes a while.
        scene.line.before = { if (it === Endpoints.day) delay(1_000) }
        vm.saveEvening()
        advanceTimeBy(1_100)
        assertEquals(Ratings(1, 0, 0) to false, vm.state.value.evenings.single().let { it.answer to it.saving })
        assertEquals(Ratings(), Ratings.of(vm.state.value.day?.dailyLog), "the day on the screen is still the old one")
        vm.openEvening(today)
        advanceUntilIdle()
        val form = assertNotNull(vm.state.value.eveningForm)
        assertEquals(Triple(Ratings(1, 0, 0), emptySet<String>(), listOf(scene.breakfast.id)), Triple(form.ratings, form.eaten, form.meals.map { it.id }))
        vm.editEvening { it.copy(ratings = Ratings(1, 0, 1)) }
        vm.saveEvening()
        advanceUntilIdle()
        assertEquals(Ratings(1, 0, 1) to null, vm.state.value.evenings.single().let { it.answer to it.filled })
        assertEquals(Ratings(1, 0, 1) to 1, scene.server.day().let { Ratings.of(it.dailyLog) to it.meals.size })
    }

    @Test
    fun `an answer is there even if the day cannot be loaded after it`() = scene { scene ->
        now = at("12:00")
        val vm = screen(scene)
        vm.openEvening(today, inCheckIn = true)
        advanceUntilIdle()
        vm.editEvening { it.copy(ratings = Ratings(1, 0, 0), eaten = setOf(scene.breakfast.id)) }
        scene.line.after = { if (it === Endpoints.evening) scene.line.down = Problem.Unreachable }
        vm.saveEvening()
        advanceUntilIdle()
        assertEquals(Ratings(1, 0, 0) to null, vm.state.value.checkInEvening?.let { it.answer to it.filled })
        vm.shown()
        advanceUntilIdle()
        assertEquals(Ratings(1, 0, 0), vm.state.value.checkInEvening?.answer, "still")
        // Changed without a connection: it goes on from the answer, and breakfast is entered.
        vm.openEvening(today, inCheckIn = true)
        advanceUntilIdle()
        assertEquals(Triple(Ratings(1, 0, 0), listOf(scene.dinner.id), emptySet<String>()), vm.state.value.eveningForm?.let { Triple(it.ratings, it.meals.map(KnownMeal::id), it.eaten) })
        vm.closeEvening()
        scene.line.after = {}
        scene.line.down = null
        vm.refresh()
        advanceUntilIdle()
        assertEquals(Ratings(1, 0, 0) to null, vm.state.value.let { Ratings.of(it.day?.dailyLog) to it.checkInEvening }, "now the day says it")
    }

    @Test
    fun `an answer from elsewhere is not mixed with the one in the form, nor deleted unseen`() = scene { scene ->
        scene.server.answer(today, Ratings(0, 0, 1))
        val vm = screen(scene)
        vm.openEvening(today, inCheckIn = true)
        advanceUntilIdle()
        vm.editEvening { it.copy(ratings = Ratings(1, 0, 1)) }
        scene.server.web.call(Endpoints.evening, EveningInput(0, 1, 0, baseRev = scene.server.day().dailyLog!!.rev), mapOf("date" to "$today"))
        vm.saveEvening()
        advanceUntilIdle()
        assertEquals(Ratings(0, 1, 0), Ratings.of(scene.server.day().dailyLog))
        assertEquals(Filled.Taken(Ratings(0, 1, 0)), vm.state.value.checkInEvening?.filled)

        vm.openEvening(today, inCheckIn = true)
        advanceUntilIdle()
        scene.server.web.call(Endpoints.evening, EveningInput(1, 1, 1, baseRev = scene.server.day().dailyLog!!.rev), mapOf("date" to "$today"))
        vm.clearEvening()
        advanceUntilIdle()
        assertEquals(Ratings(1, 1, 1), Ratings.of(scene.server.day().dailyLog))
        assertEquals(null to Filled.Taken(Ratings(1, 1, 1)), vm.state.value.let { it.eveningForm to it.checkInEvening?.filled })
        // Seen now, it can go.
        vm.openEvening(today, inCheckIn = true)
        advanceUntilIdle()
        vm.clearEvening()
        advanceUntilIdle()
        assertEquals(Ratings(), Ratings.of(scene.server.day().dailyLog))
        assertNull(vm.state.value.checkInEvening, "what was deleted is not shown any more")
    }

    @Test
    fun `an answer deleted at noon does not bring up the question of the evening`() = scene { scene ->
        now = at("12:00")
        val vm = screen(scene)
        vm.openEvening(today, inCheckIn = true)
        advanceUntilIdle()
        vm.saveEvening()
        advanceUntilIdle()
        vm.openEvening(today, inCheckIn = true)
        advanceUntilIdle()
        vm.clearEvening()
        advanceUntilIdle()
        assertEquals(emptyList<EveningDay>() to null, vm.state.value.let { it.evenings to it.checkInEvening })
        // The same if it is deleted in the web app.
        vm.openEvening(today, inCheckIn = true)
        advanceUntilIdle()
        vm.saveEvening()
        advanceUntilIdle()
        val log = scene.server.day().dailyLog!!
        val nothing = JsonObject(listOf("thirst", "nightRating", "complaints").associateWith { JsonNull })
        scene.server.web.call(Endpoints.patchDailyLog, nothing, mapOf("date" to "$today"), mapOf("baseRev" to "${log.rev}"))
        vm.refresh()
        advanceUntilIdle()
        assertEquals(emptyList<EveningDay>() to null, vm.state.value.let { it.evenings to it.checkInEvening })
    }

    @Test
    fun `a form that comes late does not cover another day`() = scene { scene ->
        scene.server.answer(today.minusDays(3))
        val vm = screen(scene)
        scene.line.before = { if (it === Endpoints.day) delay(3_000) }
        vm.openEvening(today.minusDays(1))
        advanceTimeBy(1_000)
        vm.setDate(today.minusDays(6))
        advanceUntilIdle()
        assertNull(vm.state.value.eveningForm)
    }

    @Test
    fun `what the person is filling in is not thrown away`() = scene { scene ->
        scene.server.answer(today.minusDays(3))
        val vm = screen(scene)
        vm.openEvening(today.minusDays(1))
        advanceUntilIdle()
        assertTrue(vm.state.value.canOpenEvening, "nothing said yet")
        vm.openEvening(today)
        advanceUntilIdle()
        assertEquals(today, vm.state.value.eveningForm?.date)
        vm.editEvening { it.copy(ratings = Ratings(1, 0, 0)) }
        assertFalse(vm.state.value.canOpenEvening)
        // "No" of another day, a tap beside the buttons of the reminder, and "no" there.
        vm.openEvening(today.minusDays(1))
        vm.remindedOf(null)
        vm.remindedOf(today.minusDays(1))
        advanceUntilIdle()
        assertEquals(today to Ratings(1, 0, 0), vm.state.value.eveningForm?.let { it.date to it.ratings })
        vm.closeEvening()
        vm.setDate(today.minusDays(6))
        vm.remindedOf(today.minusDays(1))
        advanceUntilIdle()
        assertEquals(today to today.minusDays(1), vm.state.value.let { it.date to it.eveningForm?.date })
    }

    @Test
    fun `the check-in has the form for any day`() = scene { scene ->
        val vm = screen(scene)
        vm.setDate(today.minusDays(5))
        advanceUntilIdle()
        vm.openEvening(today.minusDays(5), inCheckIn = true)
        advanceUntilIdle()
        assertTrue(vm.state.value.eveningForm!!.inCheckIn)
        vm.saveEvening()
        advanceUntilIdle()
        assertEquals(asUsual, Ratings.of(vm.state.value.day?.dailyLog))
        assertEquals(emptyList(), vm.state.value.evenings)
        vm.openEvening(today.minusDays(5), inCheckIn = true)
        advanceUntilIdle()
        vm.nextDay()
        assertNull(vm.state.value.eveningForm, "belongs to its day")
    }

    @Test
    fun `an answer from the check-in is shown there, not on top`() = scene { scene ->
        now = at("16:59")
        val vm = screen(scene)
        vm.openEvening(today, inCheckIn = true)
        advanceUntilIdle()
        // The evening begins while the person is choosing: the form stays where it is.
        now = at("17:01")
        vm.refresh()
        advanceUntilIdle()
        assertEquals(emptyList(), vm.state.value.evenings)
        vm.closeEvening()
        assertEquals(listOf(20), vm.asked, "now it is asked on top")

        now = at("12:00")
        val noon = screen(scene)
        noon.openEvening(today, inCheckIn = true)
        advanceUntilIdle()
        noon.editEvening { it.copy(ratings = Ratings(1, 0, 0)) }
        noon.saveEvening()
        assertEquals(emptyList(), noon.state.value.evenings)
        advanceUntilIdle()
        assertEquals(emptyList(), noon.state.value.evenings)
        assertEquals(Ratings(1, 0, 0) to null, noon.state.value.let { Ratings.of(it.day?.dailyLog) to it.checkInEvening })
    }

    @Test
    fun `the check-in says when an answer waits, or was given elsewhere before`() = scene { scene ->
        val (date, before) = today.minusDays(5) to today.minusDays(6)
        val vm = screen(scene)
        vm.setDate(date)
        advanceUntilIdle()
        vm.openEvening(date, inCheckIn = true)
        advanceUntilIdle()
        scene.line.down = Problem.Unreachable
        vm.saveEvening()
        advanceUntilIdle()
        assertNull(vm.state.value.eveningForm)
        assertEquals(asUsual to Filled.Waiting, vm.state.value.checkInEvening?.let { it.answer to it.filled })
        vm.previousDay()
        advanceUntilIdle()
        assertNull(vm.state.value.checkInEvening, "belongs to its day")
        vm.nextDay()
        advanceUntilIdle()
        assertEquals(Filled.Waiting, vm.state.value.checkInEvening?.filled, "stays as long as it waits")
        scene.line.down = null
        scene.graph.deliver()
        advanceUntilIdle()
        assertEquals(asUsual to null, vm.state.value.let { Ratings.of(it.day?.dailyLog) to it.checkInEvening })

        vm.previousDay()
        advanceUntilIdle()
        vm.openEvening(before, inCheckIn = true)
        advanceUntilIdle()
        scene.server.answer(before, Ratings(1, 1, 0))
        vm.saveEvening()
        advanceUntilIdle()
        assertEquals(Ratings(1, 1, 0) to Filled.Taken(Ratings(1, 1, 0)), vm.state.value.checkInEvening?.let { it.answer to it.filled })
        vm.shown()
        advanceUntilIdle()
        assertNull(vm.state.value.checkInEvening, "read")
    }

    @Test
    fun `no works without a connection, and what was said can be changed before it is saved`() = scene { scene ->
        screen(scene)
        scene.line.down = Problem.Unreachable
        // Started by the notification: nothing is loaded, but the phone knows the usual meals.
        val vm = screen(scene)
        assertNull(vm.state.value.day)
        vm.openEvening(today)
        advanceUntilIdle()
        assertEquals(asUsual to setOf(scene.breakfast.id, scene.dinner.id), vm.state.value.eveningForm?.let { it.ratings to it.eaten })
        vm.editEvening { it.copy(ratings = Ratings(1, 0, 0), eaten = setOf(scene.dinner.id)) }
        vm.saveEvening()
        advanceUntilIdle()
        assertEquals(Ratings(1, 0, 0) to Filled.Waiting, vm.state.value.evenings.single().let { it.answer to it.filled })

        vm.openEvening(today)
        advanceUntilIdle()
        assertEquals(Ratings(1, 0, 0) to setOf(scene.dinner.id), vm.state.value.eveningForm?.let { it.ratings to it.eaten })
        vm.editEvening { it.copy(ratings = Ratings(0, 1, 0), eaten = setOf(scene.breakfast.id)) }
        vm.saveEvening()
        advanceUntilIdle()
        assertEquals(emptyList(), scene.notices)
        scene.line.down = null
        scene.graph.deliver()
        advanceUntilIdle()
        val stored = scene.server.day()
        assertEquals(Ratings(0, 1, 0), Ratings.of(stored.dailyLog))
        assertEquals(listOf(scene.breakfast.id), stored.usualMeals.filter { it.mealEntryId != null }.map { it.meal.id })
    }

    @Test
    fun `no in the notification is about its own day`() = scene { scene ->
        now = at("09:00")
        val vm = screen(scene)
        assertEquals(emptyList(), vm.state.value.evenings)
        vm.openEvening(today.minusDays(1))
        advanceUntilIdle()
        assertEquals(today.minusDays(1), vm.state.value.eveningForm?.date)
        assertEquals(setOf(scene.breakfast.id, scene.dinner.id), vm.state.value.eveningForm?.eaten)
        vm.closeEvening()
        assertEquals(listOf(19), vm.asked, "the question is still open")
        // "Yes" after all enters what it names.
        assertEquals(listOf("Fruehstueck", "Abendessen"), vm.state.value.evenings.single().meals.map { it.name })
        vm.answerAsUsual(today.minusDays(1))
        advanceUntilIdle()
        assertEquals(2, scene.server.day(today.minusDays(1)).meals.size)
    }

    @Test
    fun `started without a connection, the question is there and the answer waits`() = scene { scene ->
        screen(scene)
        scene.line.down = Problem.Unreachable
        val vm = screen(scene)
        assertNull(vm.state.value.day)
        assertEquals(listOf(today) to listOf(today), vm.state.value.let { state -> state.energyDays.map { it.date } to state.evenings.map { it.date } })
        vm.openEvening(today)
        advanceUntilIdle()
        vm.closeEvening()
        vm.answerAsUsual(today)
        advanceUntilIdle()
        assertEquals(Filled.Waiting, vm.state.value.evenings.single().filled)
        scene.line.down = null
        scene.graph.deliver()
        advanceUntilIdle()
        assertEquals(asUsual to 2, scene.server.day().let { Ratings.of(it.dailyLog) to it.meals.size })
        assertEquals(asUsual to null, vm.state.value.evenings.single().let { it.answer to it.filled })
    }

    @Test
    fun `a question asked without a look at the day goes when it was answered elsewhere`() = scene { scene ->
        screen(scene)
        scene.server.answer(today, Ratings(1, 0, 0))
        scene.line.down = Problem.Unreachable
        val vm = screen(scene)
        assertEquals(listOf(20), vm.asked)
        scene.line.down = null
        vm.refresh()
        advanceUntilIdle()
        assertEquals(emptyList(), vm.state.value.evenings)
        // Before the evening nothing is asked, connection or not.
        now = at("12:00")
        scene.line.down = Problem.Unreachable
        assertEquals(emptyList(), screen(scene).state.value.evenings)
    }

    @Test
    fun `the evening begins while the app is open without a connection`() = scene { scene ->
        now = at("16:30")
        val vm = screen(scene)
        scene.line.down = Problem.Unreachable
        now = at("19:00")
        vm.shown()
        advanceUntilIdle()
        assertEquals(listOf("Fruehstueck", "Abendessen"), vm.state.value.evenings.single().meals.map { it.name })
    }

    @Test
    fun `the app says what became of an answer that waited`() = scene { scene ->
        val vm = screen(scene)
        scene.line.down = Problem.Unreachable
        vm.answerAsUsual(today)
        advanceUntilIdle()
        scene.server.answer(today, Ratings(1, 1, 0))
        scene.line.down = null
        scene.graph.deliver()
        advanceUntilIdle()
        assertEquals(Ratings(1, 1, 0) to Filled.Taken(Ratings(1, 1, 0)), vm.state.value.evenings.single().let { it.answer to it.filled })
        assertEquals(0, scene.server.day().meals.size)
    }

    @Test
    fun `an answer that waited and was refused is a question again`() = scene { scene ->
        val vm = screen(scene)
        scene.line.down = Problem.Unreachable
        vm.answerAsUsual(today)
        advanceUntilIdle()
        val revoked = Problem.Server(401, "device_revoked")
        scene.line.down = revoked
        scene.graph.deliver()
        advanceUntilIdle()
        val day = vm.state.value.evenings.single()
        assertEquals(null to Filled.Failed(revoked), day.answer to day.filled)
        assertEquals(listOf("Fruehstueck", "Abendessen"), day.meals.map { it.name })
        // The same in the check-in.
        scene.line.down = null
        val before = today.minusDays(5)
        vm.setDate(before)
        advanceUntilIdle()
        vm.openEvening(before, inCheckIn = true)
        advanceUntilIdle()
        scene.line.down = Problem.Unreachable
        vm.saveEvening()
        advanceUntilIdle()
        assertEquals(Filled.Waiting, vm.state.value.checkInEvening?.filled)
        scene.line.down = revoked
        scene.graph.deliver()
        advanceUntilIdle()
        assertEquals(null to Filled.Failed(revoked), vm.state.value.checkInEvening?.let { it.answer to it.filled })
    }

    @Test
    fun `an updated server is noticed while the app is running`() = scene { scene ->
        scene.server.revision = 4
        scene.graph.evening.serverIs(4)
        scene.graph.followMode()
        val connection = scene.graph.session.connection!!
        connection.start()
        advanceTimeBy(100)
        scene.line.live.emit(LiveEvent.Ready(1))
        val vm = TodayViewModel(scene.graph, SavedStateHandle())
        vm.shown()
        advanceTimeBy(1_000)
        assertEquals(false to emptyList<EveningDay>(), vm.state.value.let { it.eveningPossible to it.evenings })
        scene.server.revision = 5
        scene.line.live.emit(LiveEvent.Ready(1))
        advanceTimeBy(1_000)
        assertEquals(true to listOf(20), vm.state.value.eveningPossible to vm.asked)
        connection.stop()
    }

    @Test
    fun `without a connection the answer waits, and says so`() = scene { scene ->
        val vm = screen(scene)
        scene.line.down = Problem.Unreachable
        vm.answerAsUsual(today)
        advanceUntilIdle()
        assertEquals(asUsual to Filled.Waiting, vm.state.value.evenings.single().let { it.answer to it.filled })
        vm.shown()
        advanceUntilIdle()
        assertEquals(Filled.Waiting, vm.state.value.evenings.single().filled, "stays as long as it waits")
        scene.line.down = null
        scene.graph.deliver()
        advanceUntilIdle()
        assertEquals(asUsual to null, vm.state.value.evenings.single().let { it.answer to it.filled })
        assertEquals(asUsual, Ratings.of(scene.server.day().dailyLog))
    }

    @Test
    fun `another answer from elsewhere stays, and an error is said`() = scene { scene ->
        val vm = screen(scene)
        scene.server.answer(today, Ratings(1, 1, 0))
        vm.answerAsUsual(today)
        advanceUntilIdle()
        assertEquals(Ratings(1, 1, 0) to Filled.Taken(Ratings(1, 1, 0)), vm.state.value.evenings.single().let { it.answer to it.filled })
        vm.openEvening(today)
        advanceUntilIdle()
        val refused = Problem.Server(400, "validation")
        scene.line.before = { if (it === Endpoints.evening) throw McasException(refused) }
        vm.saveEvening()
        advanceUntilIdle()
        assertEquals(Filled.Failed(refused) to false, vm.state.value.eveningForm!!.let { it.failed to it.saving })
        vm.editEvening { it.copy(ratings = asUsual) }
        assertNull(vm.state.value.eveningForm!!.failed)
        vm.closeEvening()
        assertEquals(Ratings(1, 1, 0), vm.state.value.evenings.single().answer, "what is stored still is")
    }

    @Test
    fun `a usual meal is one tap, and one that was taken out comes back as a new entry`() = scene { scene ->
        val vm = screen(scene)
        fun usual(id: String) = vm.state.value.day!!.usualMeals.single { it.meal.id == id }
        vm.enterMeal(usual(scene.dinner.id))
        assertEquals(setOf(scene.dinner.id), vm.state.value.enteringMeals)
        vm.enterMeal(usual(scene.dinner.id))
        advanceUntilIdle()
        assertEquals(emptySet(), vm.state.value.enteringMeals)
        val entry = scene.server.day().meals.single()
        assertEquals(now, entry.timestamp, "just now")
        assertEquals(Notice.MealEntered("Abendessen", entry.id, today), scene.notices.single())
        assertEquals(entry.id, usual(scene.dinner.id).mealEntryId)

        scene.server.web.call(Endpoints.meals.delete, Unit, mapOf("id" to entry.id), mapOf("baseRev" to "${entry.rev}"))
        vm.shown()
        advanceUntilIdle()
        assertTrue(usual(scene.dinner.id).removed)
        scene.line.after = { if (it === Endpoints.enterUsualMeal) scene.line.down = Problem.ConnectionLost.also { problem -> throw McasException(problem) } }
        scene.line.before = { if (it === Endpoints.day) throw McasException(Problem.Unreachable) }
        vm.enterMeal(usual(scene.dinner.id))
        advanceUntilIdle()
        assertEquals(Notice.Failed(Problem.ConnectionLost), scene.notices.last())
        assertTrue(usual(scene.dinner.id).removed, "the day on the screen does not know")
        scene.line.after = {}
        scene.line.before = {}
        vm.enterMeal(usual(scene.dinner.id))
        advanceUntilIdle()
        assertEquals(1, scene.server.day().meals.size, "the answer got lost, the entry did not")
        val second = scene.server.day().meals.single()
        assertFalse(second.id == entry.id)

        // Taken out once more it is a new one again; tapped twice before the day is loaded, it still is one.
        scene.server.web.call(Endpoints.meals.delete, Unit, mapOf("id" to second.id), mapOf("baseRev" to "${second.rev}"))
        vm.shown()
        advanceUntilIdle()
        scene.line.before = { if (it === Endpoints.day) delay(1_000) }
        repeat(2) {
            assertTrue(usual(scene.dinner.id).removed)
            vm.enterMeal(usual(scene.dinner.id))
            advanceTimeBy(100)
            assertEquals(emptySet(), vm.state.value.enteringMeals)
        }
        advanceUntilIdle()
        assertEquals(1, scene.server.day().meals.size)
        assertFalse(scene.server.day().meals.single().id in setOf(entry.id, second.id))
    }

    @Test
    fun `an older server gets no question`() = scene { scene ->
        scene.graph.evening.serverIs(4)
        val vm = screen(scene)
        assertFalse(vm.state.value.eveningPossible)
        assertEquals(emptyList(), vm.state.value.evenings)
    }

    @Test
    fun `what was entered elsewhere is not offered again`() = scene { scene ->
        scene.server.web.call(Endpoints.enterUsualMeal, UsualMealEntryInput("$today"), mapOf("id" to scene.breakfast.id))
        assertEquals(listOf("Abendessen"), screen(scene).state.value.evenings.single().meals.map { it.name })
    }
}
