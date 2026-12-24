package io.github.kaleb233.mcas.data

import com.mcas.core.api.DrinkInput
import com.mcas.core.api.Endpoints
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.FakeScheduler
import io.github.kaleb233.mcas.MemoryBackupStore
import io.github.kaleb233.mcas.MemoryPairingStore
import io.github.kaleb233.mcas.TestData
import io.github.kaleb233.mcas.appScope
import io.github.kaleb233.mcas.client.LiveEvent
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.create
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.data.backup.BackupState
import io.github.kaleb233.mcas.local
import io.github.kaleb233.mcas.local.InProcessServer
import io.github.kaleb233.mcas.local.LocalStore
import io.github.kaleb233.mcas.remote
import io.github.kaleb233.mcas.syncGraph
import io.github.kaleb233.mcas.testServer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Every way into the sync, through it and out again (ADR 0022) – also when it is broken off in between. */
@OptIn(ExperimentalCoroutinesApi::class)
class SyncSessionTest {
    @get:Rule
    val folder = TemporaryFolder()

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

    /** The app as it starts: a new process with what is stored on the phone. */
    private suspend fun TestScope.app(scheduler: FakeScheduler = FakeScheduler(), backupStore: MemoryBackupStore = MemoryBackupStore()): AppGraph =
        syncGraph(dir, api, appScope(), store, scheduler = scheduler, backupStore = backupStore).also {
            it.session.load()
            runCurrent()
        }

    /** The app after a complete setup with sync, in use. */
    private suspend fun TestScope.synced(scheduler: FakeScheduler = FakeScheduler(), backupStore: MemoryBackupStore = MemoryBackupStore()): AppGraph {
        store.stored = TestData.PAIRING.copy(sync = true)
        val graph = app(scheduler, backupStore)
        graph.session.fetch()
        advanceUntilIdle()
        assertNotNull(graph.sync, "synced")
        // Like AppGraph.runWhileVisible: whatever connection is ready gets started.
        appScope().launch { graph.session.state.collect { (it as? SessionState.Ready)?.connection?.start() } }
        advanceUntilIdle()
        return graph
    }

    private fun input(volume: Int) = DrinkInput(date = day, timestamp = TestData.NOW - 86_400_000, volumeMl = volume)

    private suspend fun McasApi.drink(volume: Int) = create(Endpoints.drinks, input(volume))

    private suspend fun McasApi.volumes(): List<Int> = get(Endpoints.day, path = mapOf("date" to day)).drinks.map { it.volumeMl }.sorted()

    private fun Session.fetching(): Fetch = assertIs<SessionState.Fetching>(state.value).fetch

    private val database: File get() = File(dir, LocalStore.DATABASE)

    @Test
    fun `set up with sync, the data is loaded first and stays on the next start`() = runTest {
        server.web.drink(100)
        val session = app().session
        assertEquals(SessionState.NotSetUp, session.state.value)
        session.paired(TestData.PAIRING.copy(sync = true))
        assertNull(session.connection, "nothing to show before everything is here")
        assertFalse(session.fetching().replaces)
        assertEquals(0, api.callsTo(Endpoints.syncChanges), "nothing starts unseen")

        session.fetch()
        advanceUntilIdle()
        assertEquals(listOf(100), session.local.api.volumes())
        assertEquals(TestData.PAIRING.deviceId, session.local.sync?.link?.pairing?.deviceId)

        val again = app()
        assertEquals(listOf(100), again.session.local.api.volumes())
        assertNotNull(again.sync)
        assertFalse(again.standalone)
        assertTrue(again.online.first(), "everything works without a connection")
    }

    @Test
    fun `a load that breaks off goes on, giving up means online`() = runTest {
        server.web.drink(100)
        api.down = Problem.Unreachable
        val session = app().session
        session.paired(TestData.PAIRING.copy(sync = true))
        session.fetch()
        advanceUntilIdle()
        assertEquals(Problem.Unreachable, session.fetching().problem.value)
        assertTrue(store.stored!!.sync)

        // The app is stopped here: the next start still wants to load.
        assertNull(app().session.connection)

        session.cancelFetch()
        assertEquals(listOf(100), session.remote.let { api.down = null; it.api.volumes() })
        assertFalse(store.stored!!.sync, "the next start does not load either")
        assertFalse(database.exists())
        assertIs<RemoteConnection>(app().session.connection)
    }

    @Test
    fun `from client mode the data comes along, giving up changes nothing`() = runTest {
        server.web.drink(100)
        store.stored = TestData.PAIRING
        val session = app().session
        val online = session.remote
        val gate = CompletableDeferred<Unit>()
        api.before = { if (it === Endpoints.syncChanges) gate.await() }
        session.keepOnPhone()
        session.fetch()
        runCurrent()
        launch { session.cancelFetch() }
        runCurrent()
        assertSame(online, session.connection, "the same connection goes on")
        assertFalse(store.stored!!.sync)

        api.before = {}
        session.keepOnPhone()
        session.fetch()
        advanceUntilIdle()
        assertEquals(listOf(100), session.local.api.volumes())
        assertTrue(store.stored!!.sync)
    }

    @Test
    fun `a server without the sync says so before anything is stored`() = runTest {
        server.revision = 2
        store.stored = TestData.PAIRING
        val session = app().session
        session.keepOnPhone()
        session.fetch()
        advanceUntilIdle()
        assertEquals(3, assertIs<Problem.Incompatible>(session.fetching().problem.value).needed)
        session.cancelFetch()
        assertIs<RemoteConnection>(session.connection)
    }

    @Test
    fun `what the web app changes arrives while the app is open, own changes go out`() = runTest {
        val graph = synced()
        val updates = mutableListOf<Update>()
        appScope().launch { graph.updates.collect { updates += it } }
        runCurrent()
        graph.session.local.api.drink(100)
        advanceUntilIdle()
        assertEquals(listOf(100), server.web.volumes())
        assertEquals(emptyList(), updates, "the app's own writes are no news to its screens")

        val calls = api.callsTo(Endpoints.syncChanges)
        api.live.emit(LiveEvent.Change(1, listOf("drink_entries"), listOf("device:device-1")))
        advanceUntilIdle()
        assertEquals(calls, api.callsTo(Endpoints.syncChanges), "its own changes come back as an event")
        server.web.drink(200)
        api.live.emit(LiveEvent.Change(2, listOf("drink_entries"), listOf("web")))
        advanceUntilIdle()
        assertEquals(listOf(100, 200), graph.session.local.api.volumes())
        assertEquals(listOf<Update>(Update.Tables(setOf("drink_entries"))), updates)

        // Left: no connection in the background, not even when the network changes.
        graph.session.connection!!.stop()
        advanceUntilIdle()
        val quiet = api.calls.size
        graph.session.connection!!.retry()
        advanceTimeBy(3_600_000)
        assertEquals(quiet, api.calls.size)
    }

    @Test
    fun `a lost pairing does not turn the phone into one of its own`() = runTest {
        synced().session.local.api.drink(100)
        advanceUntilIdle()
        // The Keystore lost the key: the pairing cannot be read any more.
        store.stored = null
        val graph = app()
        val sync = assertNotNull(graph.sync)
        assertNull(sync.link)
        assertFalse(graph.standalone)
        graph.session.local.api.drink(200)
        graph.session.connection!!.start()
        advanceUntilIdle()
        assertEquals(1, sync.engine.state.value.pending)

        // Paired again: it goes on where it was, without loading anything anew.
        graph.session.paired(TestData.PAIRING.copy(token = "another"))
        graph.session.connection!!.start()
        advanceUntilIdle()
        assertTrue(store.stored!!.sync)
        assertEquals(listOf(100, 200), server.web.volumes())
        assertEquals(0, graph.sync!!.engine.state.value.pending)
    }

    @Test
    fun `after a restored server its data can be taken, the state before comes back on request`() = runTest {
        server.web.drink(100)
        val graph = synced()
        val backup = server.backup()
        graph.session.local.api.drink(200)
        advanceUntilIdle()
        server.restore(backup)
        graph.sync!!.engine.now()
        advanceUntilIdle()
        assertTrue(assertIs<Problem.Server>(graph.sync!!.engine.state.value.problem).dataReplaced)

        // Broken off: the phone goes on with what it has.
        val before = graph.session.connection
        graph.session.fetchAgain()
        assertTrue(graph.session.fetching().replaces)
        graph.session.cancelFetch()
        assertSame(before, graph.session.connection)
        assertEquals(listOf(100, 200), graph.session.local.api.volumes())

        graph.session.fetchAgain()
        graph.session.fetch()
        advanceUntilIdle()
        assertEquals(listOf(100), graph.session.local.api.volumes())
        assertNull(graph.sync!!.engine.state.value.problem)
        assertTrue(graph.session.hasPrevious())

        assertNull(graph.session.undoRestore())
        advanceUntilIdle()
        assertEquals(listOf(100, 200), graph.session.local.api.volumes())
        assertTrue(assertIs<Problem.Server>(graph.sync!!.engine.state.value.problem).dataReplaced, "the question is open again")
    }

    @Test
    fun `the sync goes on by itself after the data was replaced, given up or refused`() = runTest {
        server.web.drink(100)
        val graph = synced()
        val engine = graph.sync!!.engine

        suspend fun goesOn(volume: Int) {
            // Fails once, and is tried again without anyone asking.
            api.down = Problem.Unreachable
            graph.session.local.api.drink(volume)
            advanceTimeBy(5_000)
            assertEquals(Problem.Unreachable, engine.state.value.problem)
            api.down = null
            advanceTimeBy(300_000)
            assertTrue(volume in server.web.volumes(), "$volume")
            assertNull(engine.state.value.problem)
        }

        graph.session.fetchAgain()
        runCurrent()
        graph.session.cancelFetch()
        goesOn(1)
        assertIs<Problem.Local>(graph.session.undoRestore(), "there is no previous state yet")
        goesOn(2)
        graph.session.fetchAgain()
        graph.session.fetch()
        advanceUntilIdle()
        goesOn(3)
        assertNull(graph.session.undoRestore())
        advanceUntilIdle()
        goesOn(4)
        assertEquals(server.web.volumes(), graph.session.local.api.volumes())
    }

    @Test
    fun `synced data that does not open is loaded again, the file stays`() = runTest {
        server.web.drink(100)
        synced()
        database.writeText("damaged")
        val session = app().session
        val unavailable = assertIs<SessionState.Unavailable>(session.state.value)
        assertEquals(TestData.PAIRING.deviceId, unavailable.pairing?.deviceId)

        session.fetchAgain()
        session.cancelFetch()
        assertEquals<SessionState>(unavailable, session.state.value)

        session.fetchAgain()
        session.fetch()
        advanceUntilIdle()
        assertEquals(listOf(100), session.local.api.volumes())
        assertEquals("damaged", File(dir, LocalStore.PREVIOUS).readText())
    }

    @Test
    fun `working online only deletes the data here and keeps the pairing`() = runTest {
        server.web.drink(100)
        val scheduler = FakeScheduler().apply { scheduled = true }
        val backupStore = MemoryBackupStore(BackupState(keepDays = 30))
        val graph = synced(scheduler, backupStore)
        assertNull(graph.backups.leave(graph.session::onlineOnly))
        assertEquals(listOf(100), graph.session.remote.api.volumes())
        assertFalse(database.exists())
        assertFalse(store.stored!!.sync)
        assertEquals(BackupState() to false, backupStore.current.value to scheduler.scheduled)
        assertIs<RemoteConnection>(app().session.connection)
    }

    @Test
    fun `without the server the data stays on the phone alone`() = runTest {
        val graph = synced()
        graph.session.local.api.drink(100)
        advanceUntilIdle()
        api.down = Problem.Unreachable
        assertEquals(Problem.Unreachable, graph.session.leaveServer())
        assertNotNull(graph.sync, "nothing changes as long as the server does not know")

        assertNull(graph.session.leaveServer(force = true))
        assertTrue(graph.standalone)
        assertNull(store.stored)
        assertEquals(listOf(100), graph.session.local.api.volumes())
        assertTrue(app().standalone, "also on the next start")

        // Disconnected at the server, too, when it answers.
        api.down = null
        dir = folder.root.resolve("second")
        val other = synced()
        val before = api.callsTo(Endpoints.unpair)
        assertNull(other.session.leaveServer())
        assertEquals(before + 1, api.callsTo(Endpoints.unpair))
        assertTrue(other.standalone)
    }

    @Test
    fun `a backup cannot be put into synced data`() = runTest {
        val graph = synced()
        graph.session.local.api.drink(100)
        advanceUntilIdle()
        val copy = graph.session.withBackupCopy { it.readBytes() }!!
        graph.session.local.api.drink(200)
        val check = assertIs<BackupCheck.Ready>(graph.session.checkBackup(copy.inputStream()))
        assertNull(graph.session.restore(check.backup))
        assertEquals(listOf(100, 200), graph.session.local.api.volumes())
        graph.session.discard(check.backup)
    }

    @Test
    fun `a failure while putting the loaded data in place leaves everything as it was`() = runTest {
        server.web.drink(100)
        store.stored = TestData.PAIRING
        val session = app().session
        val online = session.remote
        session.keepOnPhone()
        // The folder for the phone's data cannot be made.
        dir.writeText("in the way")
        session.fetch()
        advanceUntilIdle()
        assertIs<Problem.Local>(session.fetching().problem.value)
        session.cancelFetch()
        assertSame(online, session.connection)
        assertEquals(listOf(100), session.remote.api.volumes())
        dir.delete()
    }

    @Test
    fun `an error of the server while loading is told`() = runTest {
        store.stored = TestData.PAIRING.copy(sync = true)
        val session = app().session
        api.after = { if (it === Endpoints.syncChanges) throw McasException(Problem.Server(500, "internal")) }
        session.fetch()
        advanceUntilIdle()
        assertEquals(Problem.Server(500, "internal"), session.fetching().problem.value)
        api.after = {}
        session.fetch()
        advanceUntilIdle()
        assertIs<LocalConnection>(session.connection)
    }
}
