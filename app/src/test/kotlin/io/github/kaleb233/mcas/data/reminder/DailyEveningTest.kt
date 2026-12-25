package io.github.kaleb233.mcas.data.reminder

import com.mcas.core.api.DayDetailDto
import com.mcas.core.api.Endpoints
import com.mcas.core.api.EveningInput
import com.mcas.core.api.FoodInput
import com.mcas.core.api.SeenUsualMealInput
import com.mcas.core.api.UsualMealEntryInput
import com.mcas.core.api.UsualMealInput
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.MainDispatcherRule
import io.github.kaleb233.mcas.MemoryPairingStore
import io.github.kaleb233.mcas.ReminderFakes
import io.github.kaleb233.mcas.TestData
import io.github.kaleb233.mcas.appScope
import io.github.kaleb233.mcas.client.Compatibility
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.create
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.local
import io.github.kaleb233.mcas.local.InProcessServer
import io.github.kaleb233.mcas.standaloneGraph
import io.github.kaleb233.mcas.syncGraph
import io.github.kaleb233.mcas.testGraph
import io.github.kaleb233.mcas.testServer
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The evening answer in every mode: nothing the person has not seen is replaced, nothing is lost, no meal comes twice. */
@OptIn(ExperimentalCoroutinesApi::class)
class DailyEveningTest {
    @get:Rule
    val main = MainDispatcherRule()

    @get:Rule
    val folder = TemporaryFolder()

    private val day = LocalDate.of(2026, 11, 20)
    private val now = LocalDateTime.of(day, LocalTime.of(20, 30)).atZone(TestData.ZONE).toInstant().toEpochMilli()
    private val fakes = ReminderFakes()
    private val asUsual = Ratings(0, 0, 0)

    private suspend fun McasApi.day(date: LocalDate = day): DayDetailDto = get(Endpoints.day, mapOf("date" to date.toString()))

    /** Breakfast at eight, dinner at half past six and a late snack, as an answer names them. */
    private suspend fun McasApi.usualMeals(): List<SeenUsualMealInput> {
        val oats = create(Endpoints.foods, FoodInput("Haferflocken")).id
        return listOf("Frühstück" to "08:00", "Abendessen" to "18:30", "Spätes" to "22:00")
            .map { (name, time) -> KnownMeal.of(create(Endpoints.usualMeals, UsualMealInput(name, time, listOf(oats)))).seen }
    }

    private suspend fun AppGraph.question(date: LocalDate = day) = evening.question(date, session.look(date))?.meals?.map { it.name }

    /** Client mode with a real server that runs in the test. */
    private fun client(block: suspend TestScope.(AppGraph, InProcessServer, InProcessServer.DeviceApi) -> Unit) = runTest {
        testServer(folder.newFolder("server"), clock = { now }).use { server ->
            val line = server.api()
            val graph = testGraph(line, appScope(), clock = { now }, reminders = fakes)
            graph.session.load()
            graph.evening.serverIs(server.revision)
            block(graph, server, line)
        }
    }

    @Test
    fun `yes fills the day and enters the meals named, once`() = client { graph, server, _ ->
        val (breakfast, dinner, snack) = server.web.usualMeals()
        assertEquals(listOf("Frühstück", "Abendessen"), graph.question(), "the late snack is still to come")
        assertEquals(listOf("Frühstück", "Abendessen", "Spätes"), graph.question(day.minusDays(1)))
        repeat(2) { assertEquals(Filled.Saved, graph.evening.answer(day, asUsual, listOf(breakfast, dinner), seen = Ratings())) }
        val stored = server.web.day()
        assertEquals(asUsual, Ratings.of(stored.dailyLog))
        assertEquals(2, stored.meals.size)
        assertEquals(setOf(breakfast.id, dinner.id), stored.usualMeals.filter { it.mealEntryId != null }.map { it.meal.id }.toSet())
        assertNull(graph.question(), "answered")
        assertTrue(snack.id !in stored.usualMeals.filter { it.mealEntryId != null }.map { it.meal.id })
    }

    @Test
    fun `an answer from elsewhere stays as it is, without anything of this one`() = client { graph, server, _ ->
        val (breakfast) = server.web.usualMeals()
        server.web.call(Endpoints.evening, EveningInput(1, 0, 0), mapOf("date" to "2026-11-20"))
        assertEquals(Filled.Taken(Ratings(1, 0, 0)), graph.evening.answer(day, asUsual, listOf(breakfast), seen = Ratings()))
        assertEquals(Ratings(1, 0, 0) to 0, server.web.day().let { Ratings.of(it.dailyLog) to it.meals.size }, "breakfast was not ticked there")
        // Seen and changed.
        assertEquals(Filled.Saved, graph.evening.answer(day, Ratings(0, 1, 1), emptyList(), seen = Ratings(1, 0, 0)))
        assertEquals(Ratings(0, 1, 1), Ratings.of(server.web.day().dailyLog))
        // Changed elsewhere after it was seen: some values are the same, but it is another answer.
        server.web.call(Endpoints.evening, EveningInput(0, 1, 0, baseRev = server.web.day().dailyLog!!.rev), mapOf("date" to "2026-11-20"))
        assertEquals(Filled.Taken(Ratings(0, 1, 0)), graph.evening.answer(day, Ratings(1, 1, 1), listOf(breakfast), seen = Ratings(0, 1, 1)))
        assertEquals(Ratings(0, 1, 0) to 0, server.web.day().let { Ratings.of(it.dailyLog) to it.meals.size })
    }

    @Test
    fun `where only a part was said elsewhere, the rest is filled in`() = client { graph, server, _ ->
        val (breakfast) = server.web.usualMeals()
        server.web.call(Endpoints.patchDailyLog, JsonObject(mapOf("thirst" to JsonPrimitive(1))), mapOf("date" to "2026-11-20"))
        assertEquals(Filled.Taken(Ratings(1, 0, 0)), graph.evening.answer(day, asUsual, listOf(breakfast), seen = Ratings()))
        assertEquals(Ratings(1, 0, 0) to 1, server.web.day().let { Ratings.of(it.dailyLog) to it.meals.size })
    }

    @Test
    fun `an answer is taken back only if it is the one the person sees`() = client { graph, server, line ->
        val (breakfast) = server.web.usualMeals()
        graph.evening.answer(day, asUsual, listOf(breakfast), seen = Ratings())
        assertEquals(Filled.Taken(asUsual), graph.evening.clear(day, seen = Ratings(1, 0, 0)))
        line.down = Problem.Unreachable
        assertEquals(Filled.Failed(Problem.Unreachable), graph.evening.clear(day, seen = asUsual))
        line.down = null
        repeat(2) { assertEquals(Filled.Saved, graph.evening.clear(day, seen = asUsual)) }
        assertEquals(Ratings() to 1, server.web.day().let { Ratings.of(it.dailyLog) to it.meals.size }, "eaten is eaten")
    }

    @Test
    fun `without a connection nobody is asked again about a day they have answered`() = client { graph, server, _ ->
        server.web.usualMeals()
        graph.evening.answer(day, Ratings(1, 0, 0), emptyList(), seen = Ratings())
        assertNull(graph.evening.question(day, Look.Unreachable))
        graph.evening.clear(day, seen = Ratings(1, 0, 0))
        assertEquals(emptyList(), graph.evening.question(day, Look.Unreachable)?.meals?.map { it.name }, "no day was loaded yet")
        // Answered in the web app, as far as the phone has seen it.
        server.web.call(Endpoints.evening, EveningInput(0, 0, 0, baseRev = server.web.day().dailyLog!!.rev), mapOf("date" to "2026-11-20"))
        graph.evening.known(server.web.day())
        assertNull(graph.evening.question(day, Look.Unreachable))
        assertEquals(listOf("Frühstück", "Abendessen", "Spätes"), graph.evening.question(day.minusDays(1), Look.Unreachable)?.meals?.map { it.name })
    }

    @Test
    fun `without the server the answer waits, a newer one takes its place, and no meal is forgotten`() = client { graph, server, line ->
        val (breakfast, dinner, snack) = server.web.usualMeals()
        graph.evening.known(server.web.day())
        line.down = Problem.Unreachable
        assertEquals(listOf("Frühstück", "Abendessen"), graph.evening.question(day, Look.Unreachable)?.meals?.map { it.name }, "from memory")
        assertEquals(Filled.Waiting, graph.evening.answer(day, asUsual, listOf(breakfast), seen = Ratings()))
        assertEquals(1, fakes.retry.scheduled)
        assertNull(graph.evening.question(day, Look.Unreachable), "answered, only not sent yet")
        assertEquals(asUsual to listOf(breakfast), graph.evening.waiting.first().getValue(day).let { it.ratings to it.meals })
        // Given without having seen that one: both meals were eaten.
        assertEquals(Filled.Waiting, graph.evening.answer(day, Ratings(1, 0, 0), listOf(dinner), seen = Ratings()))
        assertEquals(setOf(breakfast, dinner), graph.evening.waiting.first().getValue(day).meals.toSet())
        // Seen and changed: only what it says now.
        assertEquals(Filled.Waiting, graph.evening.answer(day, Ratings(0, 0, 1), listOf(dinner, snack), seen = Ratings(1, 0, 0)))
        assertFalse(graph.deliver())
        line.down = null
        assertTrue(graph.deliver())
        val stored = server.web.day()
        assertEquals(Ratings(0, 0, 1), Ratings.of(stored.dailyLog))
        assertEquals(setOf(dinner.id, snack.id), stored.usualMeals.filter { it.mealEntryId != null }.map { it.meal.id }.toSet())
        assertEquals(emptyMap(), graph.evening.waiting.first())
    }

    @Test
    fun `an answer that waits enters what was eaten, also when the usual meal is changed meanwhile`() = client { graph, server, line ->
        val (breakfast) = server.web.usualMeals()
        val bread = server.web.create(Endpoints.foods, FoodInput("Brot")).id
        line.down = Problem.Unreachable
        assertEquals(Filled.Waiting, graph.evening.answer(day, asUsual, listOf(breakfast), seen = Ratings()))
        server.web.call(Endpoints.usualMeals.update, UsualMealInput("Frühstück", "09:30", listOf(bread), baseRev = breakfast.rev), mapOf("id" to breakfast.id))
        line.down = null
        assertTrue(graph.deliver())
        val meal = server.web.day().meals.single()
        assertFalse(bread in meal.foodIds)
        assertEquals(LocalTime.of(8, 0), java.time.Instant.ofEpochMilli(meal.timestamp).atZone(TestData.ZONE).toLocalTime())
    }

    @Test
    fun `somebody else answers in the very same moment`() = client { graph, server, line ->
        graph.evening.answer(day, asUsual, emptyList(), seen = Ratings())
        val rev = server.web.day().dailyLog!!.rev
        var others = 0
        line.before = { if (it === Endpoints.evening && others++ == 0) server.web.call(Endpoints.evening, EveningInput(0, 1, 0, baseRev = rev), mapOf("date" to "2026-11-20")) }
        assertEquals(Filled.Taken(Ratings(0, 1, 0)), graph.evening.answer(day, Ratings(1, 0, 0), emptyList(), seen = asUsual))
        assertEquals(Ratings(0, 1, 0), Ratings.of(server.web.day().dailyLog))
    }

    @Test
    fun `an answer whose reply got lost is not a stranger's`() = client { graph, server, line ->
        val (breakfast) = server.web.usualMeals()
        line.after = { if (it === Endpoints.evening) throw McasException(Problem.ConnectionLost) }
        assertEquals(Filled.Waiting, graph.evening.answer(day, asUsual, listOf(breakfast), seen = Ratings()))
        line.after = {}
        assertEquals(asUsual, Ratings.of(server.web.day().dailyLog), "it had arrived")
        assertEquals(Filled.Saved, graph.evening.answer(day, Ratings(0, 0, 1), emptyList(), seen = asUsual))
        assertEquals(Ratings(0, 0, 1), Ratings.of(server.web.day().dailyLog))
        assertEquals(1, server.web.day().meals.size)
    }

    @Test
    fun `an older server is not asked for something it does not know`() = client { graph, _, _ ->
        graph.evening.serverIs(Compatibility.EVENING_REVISION - 1)
        assertFalse(graph.evening.possible.first())
        assertNull(graph.question())
        assertNull(graph.evening.question(day, Look.Unreachable))
        graph.evening.serverIs(Compatibility.EVENING_REVISION)
        assertTrue(graph.evening.possible.first())
        assertEquals(emptyList(), graph.question())
    }

    @Test
    fun `standalone mode keeps it in the phone's own database`() = runTest {
        val graph = standaloneGraph(folder.root, appScope(), clock = { now }, reminders = fakes)
        graph.session.load()
        graph.session.startStandalone()
        val api = graph.session.local.api
        val (breakfast, dinner) = api.usualMeals()
        // Taken out of the day: not eaten, so it is not offered.
        val entry = api.call(Endpoints.enterUsualMeal, UsualMealEntryInput("2026-11-20"), mapOf("id" to breakfast.id)).value
        api.call(Endpoints.meals.delete, Unit, mapOf("id" to entry.id), mapOf("baseRev" to "${entry.rev}"))
        assertTrue(graph.evening.possible.first())
        assertEquals(listOf("Abendessen"), graph.question())
        assertEquals(Filled.Saved, graph.evening.answer(day, asUsual, listOf(breakfast, dinner), seen = Ratings()))
        assertEquals(listOf(dinner.id), api.day().usualMeals.filter { it.mealEntryId != null }.map { it.meal.id })
        assertNull(graph.question())
        graph.session.connection?.close()
    }

    @Test
    fun `with sync, an answer in the web app is one the phone has not heard of yet`() = runTest {
        testServer(folder.newFolder("server"), clock = { now }).use { server ->
            val (breakfast) = server.web.usualMeals()
            val graph = syncGraph(folder.newFolder("phone"), server.api(), appScope(), store = MemoryPairingStore(TestData.PAIRING.copy(sync = true)), clock = { now }, reminders = fakes)
            graph.session.load()
            graph.session.fetch()
            advanceUntilIdle()
            server.web.call(Endpoints.enterUsualMeal, UsualMealEntryInput("2026-11-20"), mapOf("id" to breakfast.id))
            assertEquals(listOf("Abendessen"), graph.question(), "entered in the web app")
            // Made on the phone while there was no connection: the server has not heard of it.
            val api = graph.session.local.api
            api.create(Endpoints.usualMeals, UsualMealInput("Mittag", "12:00", listOf(api.create(Endpoints.foods, FoodInput("Suppe")).id)))
            assertEquals(listOf("Mittag", "Abendessen"), graph.question())
            server.web.call(Endpoints.evening, EveningInput(0, 0, 0), mapOf("date" to "2026-11-20"))
            assertNull(graph.question())
            graph.session.connection?.close()
        }
    }
}
