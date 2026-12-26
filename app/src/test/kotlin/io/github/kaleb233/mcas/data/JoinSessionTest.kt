package io.github.kaleb233.mcas.data

import com.mcas.core.api.DrinkInput
import com.mcas.core.api.Endpoints
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.MainDispatcherRule
import io.github.kaleb233.mcas.MemoryPairingStore
import io.github.kaleb233.mcas.TestData
import io.github.kaleb233.mcas.appScope
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.create
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.local
import io.github.kaleb233.mcas.local.InProcessServer
import io.github.kaleb233.mcas.local.LocalStore
import io.github.kaleb233.mcas.syncGraph
import io.github.kaleb233.mcas.testDriver
import io.github.kaleb233.mcas.testServer
import io.github.kaleb233.mcas.ui.backup.DataViewModel
import io.github.kaleb233.mcas.ui.more.MoreViewModel
import io.github.kaleb233.mcas.ui.sync.JoinViewModel
import io.github.kaleb233.mcas.ui.sync.SyncInfo
import io.github.kaleb233.mcas.ui.sync.SyncNotice
import java.io.File
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * A phone that keeps its data to itself is paired with a server (phase 3e-3): nothing happens to the data before the
 * person starts it, whatever comes in between, and then both are joined.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class JoinSessionTest {
    @get:Rule
    val folder = TemporaryFolder()

    @get:Rule
    val main = MainDispatcherRule()

    private lateinit var server: InProcessServer
    private lateinit var api: InProcessServer.DeviceApi
    private lateinit var dir: File
    private val store = MemoryPairingStore()
    private val day = "2026-11-19"

    @Before
    fun start() {
        server = testServer(folder.newFolder("server"))
        api = server.api("device-1")
        dir = folder.root.resolve("phone")
    }

    @After
    fun stop() = server.close()

    /** The app as it starts: a new process with what is stored on the phone; whatever connection is ready gets started. */
    private suspend fun TestScope.app(): AppGraph = syncGraph(dir, api, appScope(), store).also { graph ->
        graph.session.load()
        appScope().launch { graph.session.state.collect { (it as? SessionState.Ready)?.connection?.start() } }
        advanceUntilIdle()
    }

    /** Standalone mode with an entry from ten days ago and one from yesterday; the server has one from yesterday, too. */
    private suspend fun TestScope.standalone(): AppGraph = app().also { graph ->
        assertNull(graph.session.startStandalone())
        graph.session.local.api.drink(1, "2026-11-10")
        graph.session.local.api.drink(2)
        server.web.drink(3)
        advanceUntilIdle()
    }

    private suspend fun McasApi.drink(volume: Int, date: String = day) =
        create(Endpoints.drinks, DrinkInput(date = date, timestamp = LocalDate.parse(date).atTime(9, 0).atZone(TestData.ZONE).toInstant().toEpochMilli(), volumeMl = volume))

    private suspend fun McasApi.volumes(date: String = day): List<Int> = get(Endpoints.day, path = mapOf("date" to date)).drinks.map { it.volumeMl }.sorted()

    private val AppGraph.joins: StoredPairing? get() = (session.state.value as? SessionState.Ready)?.joins

    @Test
    fun `paired, the phone still keeps its data to itself`() = runTest {
        val graph = standalone()
        val before = graph.session.connection
        graph.session.paired(TestData.PAIRING.copy(sync = true))
        assertSame(before, graph.session.connection, "the app goes on as it was")
        assertTrue(graph.standalone)
        assertEquals(TestData.PAIRING.copy(waiting = true), graph.joins)

        // Also on the next start; nobody asks the server for anything.
        val again = app()
        assertTrue(again.standalone)
        assertNotNull(again.joins)
        again.session.local.api.drink(4)
        advanceUntilIdle()
        assertEquals(emptyList(), api.calls)
        assertEquals(listOf(3), server.web.volumes())
    }

    @Test
    fun `started, both have everything, and it stays that way`() = runTest {
        val graph = standalone()
        graph.session.paired(TestData.PAIRING)
        assertNull(graph.session.join(graph.joins!!, known = false))
        advanceUntilIdle()
        val sync = assertNotNull(graph.sync)
        assertFalse(graph.standalone)
        assertNull(graph.joins)
        assertEquals(listOf(2, 3), server.web.volumes())
        assertEquals(listOf(1), server.web.volumes("2026-11-10"))
        assertEquals(listOf(2, 3), graph.session.local.api.volumes())
        assertNull(sync.engine.state.value.problem)
        assertEquals(TestData.PAIRING.copy(sync = true, joinedAt = TestData.NOW), store.stored)
        assertTrue(graph.session.hasPrevious() && graph.session.previousIsAlone())

        server.web.drink(5)
        val again = app()
        assertEquals(listOf(2, 3, 5), again.session.local.api.volumes())
        assertNotNull(again.sync)
    }

    @Test
    fun `stopped while it starts, the database decides`() = runTest {
        standalone().session.paired(TestData.PAIRING)
        // The database says it is synced, the pairing did not get that far.
        LocalStore(dir, testDriver) { TestData.NOW }.run { open().use { startSync(it, anew = true) } }
        val graph = app()
        assertEquals("device-1", graph.sync?.link?.pairing?.deviceId)
        assertFalse(store.stored!!.waiting)
        assertTrue(store.stored!!.sync)
        assertEquals(listOf(2, 3), server.web.volumes())
    }

    @Test
    fun `not after all, the phone is disconnected again`() = runTest {
        val graph = standalone()
        graph.session.paired(TestData.PAIRING)
        api.down = Problem.Unreachable
        assertEquals(Problem.Unreachable, graph.session.dropPairing())
        assertNotNull(graph.joins, "nothing changes as long as the server does not know")
        assertNotNull(store.stored)

        api.down = null
        assertNull(graph.session.dropPairing())
        assertNull(graph.joins)
        assertNull(store.stored)
        assertEquals(1, api.callsTo(Endpoints.unpair) - 1)
        assertEquals(listOf(2), graph.session.local.api.volumes())

        graph.session.paired(TestData.PAIRING)
        api.down = Problem.Unreachable
        assertNull(graph.session.dropPairing(force = true))
        assertNull(store.stored)
        assertTrue(app().standalone)
    }

    @Test
    fun `the data deleted in the meantime takes the pairing along`() = runTest {
        val graph = standalone()
        graph.session.paired(TestData.PAIRING)
        assertNull(graph.session.deleteLocal())
        advanceUntilIdle()
        assertEquals(SessionState.NotSetUp, graph.session.state.value)
        assertNull(store.stored)
        assertEquals(1, api.callsTo(Endpoints.unpair))

        // Stopped right after the file was gone: the server's data does not come unasked.
        store.stored = TestData.PAIRING.copy(waiting = true)
        val again = app()
        assertEquals(SessionState.NotSetUp, again.session.state.value)
        assertNull(store.stored)
        assertEquals(0, api.callsTo(Endpoints.syncChanges))
    }

    @Test
    fun `data that does not open is the phone's own, a backup brings it back`() = runTest {
        val graph = standalone()
        val backup = graph.session.withBackupCopy { it.readBytes() }!!
        graph.session.paired(TestData.PAIRING)
        File(dir, LocalStore.DATABASE).writeText("damaged")
        val session = app().session
        assertNull(assertIs<SessionState.Unavailable>(session.state.value).pairing, "nothing here was ever on the server")
        assertNull(session.startFrom(assertIs<BackupCheck.Ready>(session.checkBackup(backup.inputStream())).backup))
        assertEquals(listOf(2), session.local.api.volumes())
        assertNotNull(assertIs<SessionState.Ready>(session.state.value).joins, "still waiting")
    }

    @Test
    fun `paired anew before it started, the first pairing is ended`() = runTest {
        val graph = standalone()
        graph.session.paired(TestData.PAIRING)
        graph.session.paired(TestData.PAIRING.copy(deviceId = "device-2", token = "another"))
        advanceUntilIdle()
        assertEquals("device-2", graph.joins?.deviceId)
        assertEquals(1, api.callsTo(Endpoints.unpair))
        assertEquals("device-2", store.stored?.deviceId)
    }

    @Test
    fun `the page shows both sides, starts, and the sync says how it goes`() = runTest {
        val graph = standalone()
        graph.session.paired(TestData.PAIRING)
        val more = MoreViewModel(graph)
        val vm = JoinViewModel(graph)
        api.down = Problem.Unreachable
        vm.load()
        advanceUntilIdle()
        assertEquals(Problem.Unreachable to null, vm.state.value.problem to vm.state.value.preview)
        vm.start()
        advanceUntilIdle()
        assertTrue(graph.standalone, "not without having seen both sides")

        api.down = null
        vm.load()
        advanceUntilIdle()
        assertNull(vm.state.value.problem)
        val preview = assertNotNull(vm.state.value.preview)
        assertEquals(listOf(2, 1, 1), listOf(preview.phone.count, preview.server.count, preview.both))
        assertFalse(preview.known)
        assertEquals(TestData.PAIRING.baseUrl, vm.state.value.pairing?.baseUrl)
        advanceUntilIdle()
        assertEquals(true to "device-1", more.state.value.standalone to more.state.value.joins?.deviceId)

        // The connection breaks at once: what waits is ten days old, but it does not wait for ten days.
        api.down = Problem.Unreachable
        vm.start()
        testScheduler.advanceTimeBy(5_000)
        val state = assertNotNull(graph.sync).engine.state.value
        assertEquals(Problem.Unreachable, state.problem)
        assertEquals(2, state.pending)
        assertTrue(state.pendingSince!! <= TestData.NOW)
        assertNull(SyncNotice.of(SyncInfo(graph.sync!!.link?.pairing, state.copy(problem = null, pendingSince = TestData.NOW - 10 * 86_400_000L)), TestData.NOW))
        assertFalse(more.state.value.standalone)

        api.down = null
        testScheduler.advanceTimeBy(60_000)
        assertEquals(listOf(2, 3), server.web.volumes())
        val data = DataViewModel(graph)
        advanceUntilIdle()
        assertEquals(listOf(true, true, true), data.state.value.let { listOf(it.synced, it.hasPrevious, it.previousAlone) })
        graph.session.connection!!.stop()
    }

    @Test
    fun `a pairing ended in the web app says so, and the page can end it`() = runTest {
        val graph = standalone()
        graph.session.paired(TestData.PAIRING)
        val vm = JoinViewModel(graph)
        api.before = { throw McasException(Problem.Server(401, "device_revoked")) }
        vm.load()
        advanceUntilIdle()
        assertTrue(assertIs<Problem.Server>(vm.state.value.problem).pairingInvalid)
        assertTrue(graph.standalone)

        api.before = { throw McasException(Problem.Unreachable) }
        vm.drop(force = false)
        advanceUntilIdle()
        assertEquals(Problem.Unreachable, vm.state.value.endProblem)
        assertFalse(vm.state.value.over)
        vm.drop(force = true)
        advanceUntilIdle()
        assertEquals(null to true, vm.state.value.pairing to vm.state.value.over)
        assertNull(vm.state.value.endProblem)
        assertNull(store.stored)
    }

    @Test
    fun `a look that takes long disturbs nothing, and there is no way back once it has started`() = runTest {
        val graph = standalone()
        graph.session.paired(TestData.PAIRING)
        val vm = JoinViewModel(graph)
        vm.load()
        advanceUntilIdle()
        // The person comes back to the page, which looks again; meanwhile they start.
        val slow = CompletableDeferred<Unit>()
        api.before = { if (it === Endpoints.info) slow.await() }
        vm.load()
        advanceUntilIdle()
        vm.start()
        vm.drop(force = false)
        slow.complete(Unit)
        advanceUntilIdle()
        assertFalse(graph.standalone)
        assertEquals(0, api.callsTo(Endpoints.unpair))
        assertEquals(listOf(2, 3), server.web.volumes())
        assertNull(vm.state.value.problem)
    }

    @Test
    fun `what is said of one server never stands under the address of another`() = runTest {
        val graph = standalone()
        graph.session.paired(TestData.PAIRING)
        val vm = JoinViewModel(graph)
        vm.load()
        advanceUntilIdle()
        assertNotNull(vm.state.value.preview)
        val other = TestData.PAIRING.copy(baseUrl = "https://other.example.org", deviceId = "device-2")
        val slow = CompletableDeferred<Unit>()
        api.before = { if (it === Endpoints.info) slow.await() }
        vm.load()
        graph.session.paired(other)
        advanceUntilIdle()
        assertEquals(other.baseUrl to null, vm.state.value.let { it.pairing?.baseUrl to it.preview })
        slow.complete(Unit)
        advanceUntilIdle()
        assertNull(vm.state.value.preview, "the answer was about the first")
        vm.start()
        assertNull(graph.session.join(TestData.PAIRING.copy(waiting = true), known = false))
        advanceUntilIdle()
        assertTrue(graph.standalone, "nothing starts with what the person has not seen")
        vm.load()
        advanceUntilIdle()
        assertNotNull(vm.state.value.preview)
    }

    @Test
    fun `without the server for a while, both go on where they parted`() = runTest {
        val graph = standalone()
        graph.session.paired(TestData.PAIRING)
        assertNull(graph.session.join(graph.joins!!, known = false))
        advanceUntilIdle()
        assertNull(graph.session.leaveServer())
        assertTrue(graph.standalone)
        graph.session.local.api.drink(6)
        server.web.drink(7)

        graph.session.paired(TestData.PAIRING.copy(deviceId = "device-2"))
        val vm = JoinViewModel(graph)
        vm.load()
        advanceUntilIdle()
        assertTrue(vm.state.value.preview!!.known)
        vm.start()
        advanceUntilIdle()
        assertEquals(listOf(2, 3, 6, 7), server.web.volumes())
        assertEquals(listOf(2, 3, 6, 7), graph.session.local.api.volumes())
        assertEquals(emptyList(), graph.sync!!.engine.state.value.issues)
    }
}
