package io.github.kaleb233.mcas.data.reminder

import com.mcas.core.Ids
import com.mcas.core.api.DailyLogDto
import com.mcas.core.api.DayDetailDto
import com.mcas.core.api.Endpoints
import com.mcas.core.api.ErrorCodes
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.Call
import io.github.kaleb233.mcas.FakeApi
import io.github.kaleb233.mcas.MainDispatcherRule
import io.github.kaleb233.mcas.MemoryPairingStore
import io.github.kaleb233.mcas.MemoryReminderStore
import io.github.kaleb233.mcas.ReminderFakes
import io.github.kaleb233.mcas.TestData
import io.github.kaleb233.mcas.appScope
import io.github.kaleb233.mcas.client.Answer
import io.github.kaleb233.mcas.client.LiveEvent
import io.github.kaleb233.mcas.client.LocalReason
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.data.SessionState
import io.github.kaleb233.mcas.data.Update
import io.github.kaleb233.mcas.local
import io.github.kaleb233.mcas.standaloneGraph
import io.github.kaleb233.mcas.syncGraph
import io.github.kaleb233.mcas.testGraph
import io.github.kaleb233.mcas.testServer
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Filling in the energy of a day in every mode: never over a value the person has not seen, and never lost. */
@OptIn(ExperimentalCoroutinesApi::class)
class DailyEnergyTest {
    @get:Rule
    val main = MainDispatcherRule()

    @get:Rule
    val folder = TemporaryFolder()

    private val day = LocalDate.of(2026, 11, 20)
    private val fakes = ReminderFakes()

    /** A server that keeps the energy of its days; [failure] is how it answers instead. */
    private class Server {
        val stored = mutableMapOf<String, Pair<Int?, Long>>()
        var failure: Problem? = null

        /** Saves the value, but the answer gets lost. */
        var losesAnswers = false

        val api = FakeApi().apply {
            on(Endpoints.day) { call -> failure?.let(::McasException) ?: detail(call.path.getValue("date")) }
            on(Endpoints.patchDailyLog) { call -> failure?.let(::McasException) ?: save(call) }
        }

        private fun log(date: String) = stored[date]?.let { (energy, rev) ->
            DailyLogDto(Ids.dailyLogId(date), date, null, null, energy, null, null, null, null, null, null, rev, 0, 0)
        }

        private fun detail(date: String) = DayDetailDto(
            date, log(date), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(),
            emptyList(), emptyList(),
        )

        private fun save(call: Call): Any {
            val date = call.path.getValue("date")
            val value = (call.input as JsonObject).getValue("energyLevel")
            stored[date] = value.let { if (it is JsonNull) null else (it as JsonPrimitive).content.toInt() } to (stored[date]?.second ?: 0) + 1
            return if (losesAnswers) McasException(Problem.ConnectionLost) else log(date)!!
        }
    }

    private val server = Server()

    private suspend fun TestScope.clientMode(): AppGraph = testGraph(server.api, appScope(), reminders = fakes).also { it.session.load() }

    private val sent get() = server.api.callsTo(Endpoints.patchDailyLog)

    private val waiting get() = fakes.store.state.value.waiting

    @Test
    fun `fills an empty day, dated to the tap`() = runTest {
        val graph = clientMode()
        server.stored["2026-11-20"] = null to 7L
        assertEquals(Filled.Saved, graph.energy.fill(day, 1, seen = null, at = 1234))
        val call = sent.single()
        assertEquals(JsonObject(mapOf("energyLevel" to JsonPrimitive(1))), call.input)
        assertEquals("7", call.query["baseRev"], "the check-in as it was read just before")
        assertEquals(1234, call.editedAt)
        assertEquals(emptyList(), waiting)
        assertEquals(day, graph.energy.filled())
    }

    @Test
    fun `a value from elsewhere stays, one the person saw can be replaced`() = runTest {
        val graph = clientMode()
        server.stored["2026-11-20"] = 2 to 7L
        assertEquals(Filled.Taken(2), graph.energy.fill(day, -1, seen = null))
        assertEquals(0, sent.size)
        assertEquals(emptyList(), waiting)
        assertEquals(Filled.Saved, graph.energy.fill(day, -1, seen = 2))
        assertEquals(-1, server.stored["2026-11-20"]?.first)
        assertEquals(Filled.Saved, graph.energy.fill(day, null, seen = -1), "and taken back")
        assertNull(server.stored.getValue("2026-11-20").first)
        assertNull(graph.energy.filled())
    }

    @Test
    fun `without the server the answer waits and is saved later`() = runTest {
        val graph = clientMode()
        server.failure = Problem.Unreachable
        assertEquals(Filled.Waiting, graph.energy.fill(day, 1, seen = null, at = 1234))
        assertEquals(1, fakes.retry.scheduled)
        assertEquals(mapOf(day to 1), graph.energy.waiting.first())
        assertFalse(graph.energy.deliver(), "still not there")
        assertFalse(graph.energy.missing(day), "answered, only not sent yet")

        val updates = mutableListOf<Update>()
        val watching = launch { graph.updates.collect { updates += it } }
        runCurrent()
        server.failure = null
        assertTrue(graph.energy.deliver())
        advanceUntilIdle()
        assertEquals(1234, sent.last().editedAt)
        assertEquals(1, server.stored["2026-11-20"]?.first)
        assertEquals(emptyMap(), graph.energy.waiting.first())
        assertEquals(listOf<Update>(Update.Tables(setOf("daily_logs"))), updates, "Today shows it")
        assertTrue(graph.energy.deliver())
        assertEquals(1, server.api.callsTo(Endpoints.patchDailyLog).count { it.editedAt == 1234L }, "sent once")
        watching.cancel()
    }

    @Test
    fun `a server that never answers does not hold the tap for long`() = runTest {
        val silent = object : McasApi {
            override suspend fun <I, O> call(
                endpoint: com.mcas.core.api.Endpoint<I, O>, input: I, path: Map<String, String>, query: Map<String, String?>, editedAt: Long?,
            ): Answer<O> = awaitCancellation()

            override fun events(): Flow<LiveEvent> = server.api.events
        }
        val graph = testGraph(silent, appScope(), reminders = fakes).also { it.session.load() }
        assertEquals(Filled.Waiting, graph.energy.fill(day, 1, seen = null))
        assertEquals(DailyEnergy.SEND_MS, currentTime)
        assertEquals(listOf(1), waiting.map { it.level })
        assertEquals(1, fakes.retry.scheduled)
        assertTrue(graph.energy.missing(day.minusDays(1)), "asked rather than forgotten")
        assertEquals(DailyEnergy.SEND_MS + DailyEnergy.ASK_MS, currentTime)
    }

    @Test
    fun `an answer that got lost is not written twice`() = runTest {
        val graph = clientMode()
        server.losesAnswers = true
        assertEquals(Filled.Waiting, graph.energy.fill(day, 1, seen = null))
        server.losesAnswers = false
        assertTrue(graph.energy.deliver())
        assertEquals(1, sent.size)
        assertEquals(1, server.stored["2026-11-20"]?.first)
    }

    @Test
    fun `the last of several taps counts, whether or not the one before arrived`() = runTest {
        val graph = clientMode()
        for (arrived in listOf(true, false)) {
            server.stored["2026-11-20"] = 2 to 7L
            // The person saw +2, replaces it with +1 and then with −3; only the first try may have reached the server.
            if (arrived) server.losesAnswers = true else server.failure = Problem.Unreachable
            assertEquals(Filled.Waiting, graph.energy.fill(day, 1, seen = 2))
            server.failure = Problem.Unreachable
            assertEquals(Filled.Waiting, graph.energy.fill(day, -3, seen = 1))
            assertEquals(1, waiting.size)
            server.losesAnswers = false
            server.failure = null
            assertTrue(graph.energy.deliver())
            assertEquals(-3, server.stored["2026-11-20"]?.first, "arrived: $arrived")
        }
    }

    @Test
    fun `a value entered in the web meanwhile stays`() = runTest {
        val graph = clientMode()
        server.failure = Problem.HostNotFound
        graph.energy.fill(day, 1, seen = null)
        server.failure = null
        server.stored["2026-11-20"] = -2 to 9L
        assertTrue(graph.energy.deliver())
        assertEquals(-2, server.stored["2026-11-20"]?.first)
        assertEquals(emptyList(), waiting)
    }

    @Test
    fun `what the server refuses is not kept`() = runTest {
        val graph = clientMode()
        val refused = Problem.Server(401, ErrorCodes.DEVICE_REVOKED)
        server.failure = refused
        assertEquals(Filled.Failed(refused), graph.energy.fill(day, 1, seen = null))
        assertEquals(emptyList(), waiting)
        assertEquals(0, fakes.retry.scheduled)
        assertFalse(graph.energy.missing(day), "asking makes no sense before the phone is paired again")
    }

    @Test
    fun `the reminder asks only where the value is missing, or nobody can tell`() = runTest {
        val graph = clientMode()
        assertTrue(graph.energy.missing(day))
        server.stored["2026-11-20"] = null to 3L
        assertTrue(graph.energy.missing(day), "a check-in without energy")
        server.stored["2026-11-20"] = 0 to 4L
        assertFalse(graph.energy.missing(day))
        for (problem in listOf(Problem.Unreachable, Problem.Timeout(true), Problem.NotMcas(502), Problem.CertificateUntrusted, Problem.Server(503, "x"))) {
            server.failure = problem
            assertTrue(graph.energy.missing(day), "$problem")
        }
    }

    @Test
    fun `a full storage is a failure, not a crash`() = runTest {
        val graph = clientMode()
        fakes.store.failure = IOException("No space left on device")
        assertEquals(Problem.Local(LocalReason.StorageFull), assertIs<Filled.Failed>(graph.energy.fill(day, 1, seen = null)).problem?.let { (it as Problem.Local).copy(detail = null) })
        assertEquals(0, sent.size)
    }

    @Test
    fun `without any data there is nothing to ask and nothing to keep`() = runTest {
        val graph = testGraph(server.api, appScope(), store = MemoryPairingStore(), reminders = fakes).also { it.session.load() }
        assertEquals(SessionState.NotSetUp, graph.session.state.value)
        assertFalse(graph.energy.missing(day))
        assertEquals(Filled.Failed(null), graph.energy.fill(day, 1, seen = null))
        assertEquals(emptyList(), waiting)
    }

    @Test
    fun `standalone mode saves into the phone's own database`() = runTest {
        val graph = standaloneGraph(folder.root, appScope(), reminders = fakes)
        graph.session.load()
        graph.session.startStandalone()
        assertTrue(graph.energy.missing(day))
        assertEquals(Filled.Saved, graph.energy.fill(day, 2, seen = null))
        assertEquals(2, graph.session.local.api.get(Endpoints.day, mapOf("date" to "2026-11-20")).dailyLog?.energyLevel)
        assertFalse(graph.energy.missing(day))
        assertEquals(Filled.Taken(2), graph.energy.fill(day, 1, seen = null))
        assertEquals(0, fakes.retry.scheduled)
        graph.session.connection?.close()
    }

    @Test
    fun `with sync, the server is asked for what the phone does not know yet`() = runTest {
        testServer(folder.newFolder("server")).use { server ->
            val graph = syncGraph(folder.newFolder("phone"), server.api(), appScope(), store = MemoryPairingStore(TestData.PAIRING.copy(sync = true)), reminders = fakes)
            graph.session.load()
            graph.session.fetch()
            advanceUntilIdle()
            assertIs<SessionState.Ready>(graph.session.state.value)
            assertTrue(graph.energy.missing(day))
            server.api().call(Endpoints.patchDailyLog, JsonObject(mapOf("energyLevel" to JsonPrimitive(1))), mapOf("date" to "2026-11-20"))
            assertFalse(graph.energy.missing(day), "entered in the web app")
            assertNull(graph.session.local.api.get(Endpoints.day, mapOf("date" to "2026-11-20")).dailyLog, "the phone has not synced since")
            graph.session.connection?.close()
        }
    }

    @Test
    fun `an answer that waits goes with the phone into another mode`() = runTest {
        fakes.store.update { it.copy(waiting = listOf(EnergyAnswer("2026-11-20", 3, emptyList(), 5))) }
        val graph = standaloneGraph(folder.root, appScope(), reminders = fakes)
        graph.session.load()
        graph.session.startStandalone()
        graph.followMode()
        advanceUntilIdle()
        assertEquals(3, graph.session.local.api.get(Endpoints.day, mapOf("date" to "2026-11-20")).dailyLog?.energyLevel)
        assertEquals(emptyList(), waiting)
        graph.session.connection?.close()
    }

    @Test
    fun `nothing is kept once the app is not set up any more`() = runTest {
        val store = MemoryReminderStore(ReminderState(Question(day), listOf(EnergyAnswer("2026-11-20", 3, emptyList(), 5)), day))
        val graph = testGraph(server.api, appScope(), store = MemoryPairingStore(), reminders = ReminderFakes(store, notifier = fakes.notifier))
        fakes.notifier.show(day, EnergyNote.Open, 0)
        graph.followMode()
        graph.session.load()
        advanceUntilIdle()
        assertEquals(ReminderState(Question(day)), store.state.value)
        assertTrue(fakes.notifier.shown.isEmpty())
    }
}
