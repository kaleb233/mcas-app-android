package io.github.kaleb233.mcas.ui.sync

import androidx.lifecycle.SavedStateHandle
import com.mcas.core.api.API_REVISION
import com.mcas.core.api.DrinkDto
import com.mcas.core.api.DrinkInput
import com.mcas.core.api.Endpoints
import com.mcas.core.sync.SyncAnswer
import com.mcas.core.sync.SyncQuestion
import com.mcas.core.sync.SyncSide
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.MainDispatcherRule
import io.github.kaleb233.mcas.MemoryPairingStore
import io.github.kaleb233.mcas.TestData
import io.github.kaleb233.mcas.appScope
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.create
import io.github.kaleb233.mcas.client.delete
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.client.update
import io.github.kaleb233.mcas.data.RemoteConnection
import io.github.kaleb233.mcas.data.SessionState
import io.github.kaleb233.mcas.local
import io.github.kaleb233.mcas.local.InProcessServer
import io.github.kaleb233.mcas.local.SyncState
import io.github.kaleb233.mcas.syncGraph
import io.github.kaleb233.mcas.testServer
import io.github.kaleb233.mcas.ui.setup.PairViewModel
import io.github.kaleb233.mcas.ui.today.TodayViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the pages of the sync do with a real phone database and a server in the same process. */
@OptIn(ExperimentalCoroutinesApi::class)
class SyncViewModelsTest {
    @get:Rule
    val folder = TemporaryFolder()

    @get:Rule
    val main = MainDispatcherRule()

    private lateinit var server: InProcessServer
    private lateinit var api: InProcessServer.DeviceApi
    private val store = MemoryPairingStore(TestData.PAIRING.copy(sync = true))
    private var now = TestData.NOW
    private val day = "2026-11-19"

    @Before
    fun start() {
        server = testServer(folder.newFolder("server")) { now }
        api = server.api("device-1")
    }

    @After
    fun stop() = server.close()

    private suspend fun TestScope.synced(online: Boolean = true): AppGraph {
        val graph = syncGraph(folder.root.resolve("phone"), api, appScope(), store, clock = { now }, online = online)
        graph.session.load()
        graph.session.fetch()
        advanceUntilIdle()
        graph.session.connection!!.start()
        advanceUntilIdle()
        return graph
    }

    private fun drink(volume: Int) = DrinkInput(date = day, timestamp = TestData.NOW - 86_400_000, volumeMl = volume)

    private suspend fun McasApi.drinks(): List<DrinkDto> = get(Endpoints.day, path = mapOf("date" to day)).drinks.sortedBy { it.volumeMl }

    private suspend fun McasApi.change(drink: DrinkDto, volume: Int) = update(Endpoints.drinks, drink.id, drink(volume).copy(baseRev = drink.rev), now)

    /** Two drinks changed differently on both sides, and one deleted here that was changed there. */
    private suspend fun TestScope.disagree(graph: AppGraph) {
        for (volume in 1..3) server.web.create(Endpoints.drinks, drink(volume))
        graph.sync!!.engine.now()
        advanceUntilIdle()
        api.down = Problem.Unreachable
        for ((index, drink) in server.web.drinks().withIndex()) server.web.change(drink, 100 + index)
        val mine = graph.session.local.api.drinks()
        graph.session.local.api.change(mine[0], 200)
        graph.session.local.api.change(mine[1], 201)
        graph.session.local.api.delete(Endpoints.drinks, mine[2].id, mine[2].rev, now)
        api.down = null
        graph.sync!!.engine.now()
        advanceUntilIdle()
    }

    @Test
    fun `the loading page shows how far it is and leads back`() = runTest {
        for (volume in 1..5) server.web.create(Endpoints.drinks, drink(volume))
        val graph = syncGraph(folder.root.resolve("phone"), api, appScope(), store)
        graph.session.load()
        val vm = LoadViewModel(graph, assertIs<SessionState.Fetching>(graph.session.state.value).fetch)
        api.down = Problem.HostNotFound
        vm.load()
        advanceUntilIdle()
        assertEquals(Problem.HostNotFound, vm.state.value.problem)
        assertFalse(vm.state.value.replaces)
        api.down = null
        vm.load()
        advanceUntilIdle()
        assertNull(vm.state.value.problem)
        val progress = vm.state.value.progress
        assertEquals(progress.total, progress.loaded)
        assertNotNull(graph.sync)
    }

    @Test
    fun `the sync page syncs, says what waits and why`() = runTest {
        val graph = synced(online = false)
        val vm = SyncViewModel(graph)
        advanceUntilIdle()
        assertEquals(0 to null, vm.state.value.info.state.pending to SyncNotice.of(vm.state.value.info, now))
        assertFalse(vm.state.value.online)

        api.down = Problem.Unreachable
        graph.session.local.api.create(Endpoints.drinks, drink(100))
        vm.syncNow()
        advanceTimeByAndSettle()
        assertEquals(1, vm.state.value.info.state.pending)
        assertEquals(Problem.Unreachable, vm.state.value.info.state.problem)
        assertNull(SyncNotice.of(vm.state.value.info, now), "a few seconds are nothing to worry about")
        val since = now
        now += SyncNotice.WAIT_MS + 1
        assertEquals(SyncNotice.Waiting(since, Problem.Unreachable), SyncNotice.of(vm.state.value.info, now))

        api.down = null
        vm.syncNow()
        advanceUntilIdle()
        assertEquals(listOf(100), server.web.drinks().map { it.volumeMl })
        assertEquals(now, vm.state.value.info.state.lastSuccess)
    }

    /** The retry timer never ends while the server is away: only the time of one bundle passes. */
    private fun TestScope.advanceTimeByAndSettle() {
        testScheduler.advanceTimeBy(2_000)
        testScheduler.runCurrent()
    }

    @Test
    fun `every question can be answered on its own page`() = runTest {
        val graph = synced()
        disagree(graph)
        val list = SettleViewModel(graph)
        advanceUntilIdle()
        val issues = assertNotNull(list.state.value.issues)
        assertEquals(listOf(null, null, SyncQuestion.DELETED_ON_PHONE), issues.map { it.question }.sortedBy { it != null })

        val first = issues.first { it.question == null }
        val page = SettleItemViewModel(graph, first.table.name, first.id)
        advanceUntilIdle()
        assertEquals("device:device-1", page.state.value.own)
        assertFalse(page.state.value.complete)
        page.apply()
        advanceUntilIdle()
        assertEquals(3, list.state.value.issues?.size, "nothing is chosen in advance")
        page.choose("volumeMl", SyncSide.PHONE)
        page.apply()
        advanceUntilIdle()
        assertTrue(page.state.value.done)
        assertEquals(2, list.state.value.issues?.size)
        assertTrue(200 in server.web.drinks().map { it.volumeMl } || 201 in server.web.drinks().map { it.volumeMl })

        val deleted = issues.first { it.question != null }
        val second = SettleItemViewModel(graph, deleted.table.name, deleted.id)
        advanceUntilIdle()
        second.answer(SyncAnswer.Delete)
        advanceUntilIdle()
        assertTrue(second.state.value.done)
        assertEquals(2, server.web.drinks().size)
    }

    @Test
    fun `one side can count for everything, after a confirmation`() = runTest {
        val graph = synced()
        disagree(graph)
        val vm = SettleViewModel(graph)
        advanceUntilIdle()
        assertEquals(3, vm.state.value.decidable)
        vm.confirm()
        advanceUntilIdle()
        assertEquals(3, vm.state.value.issues?.size, "nothing without choosing a side first")
        vm.choose(SyncSide.SERVER)
        vm.choose(null)
        vm.confirm()
        advanceUntilIdle()
        assertEquals(3, vm.state.value.issues?.size, "cancelled")

        vm.choose(SyncSide.SERVER)
        vm.confirm()
        advanceUntilIdle()
        assertEquals(emptyList(), vm.state.value.issues)
        assertEquals(listOf(100, 101, 102), graph.session.local.api.drinks().map { it.volumeMl })
        assertEquals(listOf(100, 101, 102), server.web.drinks().map { it.volumeMl })
    }

    @Test
    fun `a question that changes while the person decides is asked anew`() = runTest {
        val graph = synced()
        disagree(graph)
        val list = SettleViewModel(graph)
        advanceUntilIdle()
        val issue = list.state.value.issues!!.first { it.question == null }
        val page = SettleItemViewModel(graph, issue.table.name, issue.id)
        advanceUntilIdle()
        page.choose("volumeMl", SyncSide.PHONE)
        list.choose(SyncSide.PHONE)

        // A run without news leaves the choice alone.
        graph.sync!!.engine.now()
        advanceUntilIdle()
        assertTrue(page.state.value.complete)
        assertEquals(SyncSide.PHONE, list.state.value.confirming)
        assertFalse(page.state.value.changed || list.state.value.changed)

        server.web.change(server.web.drinks().single { it.id == issue.id }, 150)
        graph.sync!!.engine.now()
        advanceUntilIdle()
        assertTrue(page.state.value.changed && list.state.value.changed)
        assertFalse(page.state.value.complete, "the choice was made for another value")
        assertNull(list.state.value.confirming)
        page.apply()
        list.confirm()
        advanceUntilIdle()
        assertEquals(3, list.state.value.issues?.size)

        page.choose("volumeMl", SyncSide.SERVER)
        assertFalse(page.state.value.changed)
        page.apply()
        advanceUntilIdle()
        assertTrue(page.state.value.done)
        assertEquals(150, graph.session.local.api.drinks().single { it.id == issue.id }.volumeMl)
        assertEquals(2, list.state.value.issues?.size)
    }

    @Test
    fun `a replaced server waits for the choice, joining brings back what it lost`() = runTest {
        server.web.create(Endpoints.drinks, drink(100))
        val graph = synced()
        val backup = server.backup()
        server.web.create(Endpoints.drinks, drink(200))
        graph.sync!!.engine.now()
        advanceUntilIdle()
        server.restore(backup)
        val vm = SyncViewModel(graph)
        vm.syncNow()
        advanceUntilIdle()
        assertEquals(SyncNotice.Replaced, SyncNotice.of(vm.state.value.info, now))
        vm.join()
        advanceUntilIdle()
        assertNull(SyncNotice.of(vm.state.value.info, now))
        assertEquals(listOf(100, 200), server.web.drinks().map { it.volumeMl })

        server.restore(backup)
        vm.syncNow()
        advanceUntilIdle()
        vm.takeServer()
        advanceUntilIdle()
        assertIs<SessionState.Fetching>(graph.session.state.value)
    }

    @Test
    fun `both ways out of the sync`() = runTest {
        val graph = synced()
        val vm = SyncViewModel(graph)
        api.down = Problem.Unreachable
        vm.leaveServer(force = false)
        advanceTimeByAndSettle()
        assertEquals(Problem.Unreachable, vm.state.value.leaveProblem)
        assertFalse(vm.state.value.ending)
        assertNotNull(graph.sync)

        api.down = null
        vm.onlineOnly()
        advanceUntilIdle()
        assertIs<RemoteConnection>(graph.session.connection)
    }

    @Test
    fun `today says what is to do, and nothing otherwise`() = runTest {
        val graph = synced()
        val vm = TodayViewModel(graph, SavedStateHandle())
        advanceUntilIdle()
        assertNull(vm.state.value.syncNotice)
        assertNull(vm.state.value.backupDue, "the server has the data as well")
        disagree(graph)
        assertEquals(SyncNotice.Questions(3), vm.state.value.syncNotice)

        api.down = Problem.Server(401, "device_revoked")
        graph.sync!!.engine.now()
        advanceUntilIdle()
        assertEquals(SyncNotice.Unpaired, vm.state.value.syncNotice, "the most important first")
    }

    @Test
    fun `a check-in on top of an unseen change is asked`() = runTest {
        val graph = synced()
        fun patch(energy: Int) = JsonObject(mapOf("energyLevel" to JsonPrimitive(energy)))
        server.web.call(Endpoints.patchDailyLog, patch(1), path = mapOf("date" to "2026-11-20"))
        graph.sync!!.engine.now()
        advanceUntilIdle()
        val vm = TodayViewModel(graph, SavedStateHandle())
        advanceUntilIdle()
        val seen = vm.state.value.day!!.dailyLog!!.rev
        server.web.call(Endpoints.patchDailyLog, patch(3), path = mapOf("date" to "2026-11-20"))
        graph.sync!!.engine.now()
        advanceUntilIdle()
        vm.setCheckIn("energyLevel", JsonPrimitive(-1), seen)
        advanceUntilIdle()
        assertEquals(-1, vm.state.value.day?.dailyLog?.energyLevel, "the phone keeps what the person entered")
        assertEquals(setOf("energyLevel"), graph.sync!!.engine.state.value.issues.single().fields)

        // What they saw is no question.
        vm.setCheckIn("symptomFree", JsonPrimitive(true), vm.state.value.day!!.dailyLog!!.rev)
        advanceUntilIdle()
        assertEquals(setOf("energyLevel"), graph.sync!!.engine.state.value.issues.single().fields)
    }

    @Test
    fun `pairing with sync needs a server that syncs`() = runTest {
        store.stored = null
        server.revision = 2
        val graph = syncGraph(folder.root.resolve("phone"), api, appScope(), store)
        graph.session.load()
        fun viewModel(sync: Boolean) = PairViewModel(graph, SavedStateHandle(), "Pixel", sync).also { vm -> vm.edit { it.copy(address = "mcas.example.org", code = "ABCD-EFGH") } }
        val vm = viewModel(sync = true)
        vm.check()
        advanceUntilIdle()
        assertEquals(5, assertIs<Problem.Incompatible>(vm.state.value.problem).needed)
        val online = viewModel(sync = false)
        online.check()
        advanceUntilIdle()
        assertNotNull(online.state.value.confirm, "client mode needs less")
        server.revision = API_REVISION
        vm.check()
        advanceUntilIdle()
        assertNotNull(vm.state.value.confirm)
        assertTrue(vm.state.value.sync)
    }

    @Test
    fun `the badge and the notices follow the state`() {
        val paired = TestData.PAIRING
        fun of(problem: Problem?) = SyncNotice.of(SyncInfo(paired, SyncState(known = true, problem = problem)), now)
        assertEquals(SyncNotice.Unpaired, SyncNotice.of(SyncInfo(null, SyncState()), now))
        assertEquals(SyncNotice.Unpaired, of(Problem.Server(401, "unauthorized")))
        assertEquals(SyncNotice.Replaced, of(Problem.Server(409, "epoch_changed")))
        assertIs<SyncNotice.Incompatible>(of(Problem.Incompatible(1, 2, "0.0.9", 3)))
        for (problem in listOf(null, Problem.Unreachable, Problem.ConnectionLost, Problem.Server(500, "internal"))) assertNull(of(problem), "$problem")
    }
}
