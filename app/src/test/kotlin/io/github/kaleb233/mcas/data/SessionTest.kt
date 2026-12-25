package io.github.kaleb233.mcas.data

import com.mcas.core.Ids
import com.mcas.core.api.DrinkInput
import com.mcas.core.api.Endpoints
import com.mcas.core.api.FoodInput
import io.github.kaleb233.mcas.FakeApi
import io.github.kaleb233.mcas.MemoryPairingStore
import io.github.kaleb233.mcas.TestData
import io.github.kaleb233.mcas.appScope
import io.github.kaleb233.mcas.client.LiveEvent
import io.github.kaleb233.mcas.client.LocalReason
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.create
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.local
import io.github.kaleb233.mcas.local.LocalStore
import io.github.kaleb233.mcas.local.Refusal
import io.github.kaleb233.mcas.remote
import io.github.kaleb233.mcas.standaloneGraph
import io.github.kaleb233.mcas.testDriver
import io.github.kaleb233.mcas.unusedLocalStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class SessionTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val api = FakeApi()
    private val store = MemoryPairingStore(TestData.PAIRING)

    private fun session(scope: CoroutineScope, local: LocalStore = unusedLocalStore(), visible: Boolean = true) =
        Session(store, local, scope, connect = { api }, clock = { TestData.NOW }, phoneZone = { TestData.ZONE }, io = Dispatchers.Unconfined, visible = { visible })

    private fun drink(day: String, volume: Int = 250) = DrinkInput(
        date = day,
        timestamp = LocalDate.parse(day).atTime(9, 30).atZone(TestData.ZONE).toInstant().toEpochMilli(),
        volumeMl = volume,
        id = Ids.newId(),
    )

    private suspend fun Session.drinksOn(day: String) = connection!!.api.get(Endpoints.day, path = mapOf("date" to day)).drinks.map { it.volumeMl }

    /** A standalone app in a folder of its own, started with a new database. */
    private suspend fun TestScope.standalone(dir: File = folder.newFolder()): Session =
        standaloneGraph(dir, appScope()).session.also {
            it.load()
            assertNull(it.startStandalone())
        }

    @Test
    fun `started in the background, the server is left alone until someone opens the app`() = runTest {
        val session = session(appScope(), visible = false)
        session.load()
        advanceUntilIdle()
        assertEquals(emptyList(), api.calls)
        session.connection!!.start()
        advanceUntilIdle()
        assertEquals(1, api.callsTo(Endpoints.catalog).size)
        assertNotNull(session.connection!!.catalog.value)
        // Opened again: it has what it needs.
        session.connection!!.stop()
        session.connection!!.start()
        advanceUntilIdle()
        assertEquals(1, api.callsTo(Endpoints.catalog).size)
        session.connection!!.stop()
    }

    @Test
    fun `without a database or a pairing, the setup shows`() = runTest {
        store.stored = null
        val session = session(appScope())
        session.load()
        assertEquals(SessionState.NotSetUp, session.state.value)
    }

    @Test
    fun `a revoked token is reported, never silently forgotten`() = runTest {
        val session = session(appScope())
        session.load()
        api.on(Endpoints.thisDevice) { McasException(Problem.Server(401, "device_revoked")) }
        assertFailsWith<McasException> { session.connection!!.api.get(Endpoints.thisDevice) }
        assertEquals(Problem.Server(401, "device_revoked"), session.invalid.value)
        assertIs<SessionState.Ready>(session.state.value)
        assertNotNull(store.stored)

        session.forget()
        assertEquals(SessionState.NotSetUp, session.state.value)
        assertNull(store.stored)
    }

    @Test
    fun `disconnecting needs the server unless the person says otherwise`() = runTest {
        val session = session(appScope())
        session.load()
        api.on(Endpoints.unpair) { McasException(Problem.Unreachable) }
        assertEquals(Problem.Unreachable, session.disconnect())
        assertNotNull(store.stored)
        assertNull(session.disconnect(force = true))
        assertNull(store.stored)

        // Already disconnected in the web app: nothing to do at the server.
        store.stored = TestData.PAIRING
        session.load()
        api.on(Endpoints.unpair) { McasException(Problem.Server(401, "device_revoked")) }
        assertNull(session.disconnect())
        assertEquals(SessionState.NotSetUp, session.state.value)
    }

    @Test
    fun `changes of this device are not reloaded, others and reconnects are`() = runTest {
        val session = session(appScope())
        session.load()
        val connection = session.remote
        val updates = mutableListOf<Update>()
        appScope().launch { connection.updates.collect { updates += it } }
        connection.server.live.start()
        advanceUntilIdle()
        api.events.emit(LiveEvent.Ready(5))
        api.events.emit(LiveEvent.Change(6, listOf("drink_entries"), listOf("device:device-1")))
        api.events.emit(LiveEvent.Change(7, listOf("meal_entries", "food_items"), listOf("web")))
        api.events.emit(LiveEvent.Ready(9))
        api.events.emit(LiveEvent.Reset)
        advanceUntilIdle()
        assertEquals(listOf(Update.Tables(setOf("meal_entries", "food_items")), Update.All, Update.All), updates)
        connection.server.live.stop()
    }

    @Test
    fun `clock and zone of the server are compared with the phone`() = runTest {
        val session = session(appScope())
        session.load()
        advanceUntilIdle()
        val status = session.remote.server.status.value!!
        assertEquals(FakeApi.INFO.serverTime - TestData.NOW, status.clockSkewMs)
        assertEquals(true, status.clockOff)
        assertEquals(false, status.zoneDiffers)
    }

    @Test
    fun `standalone mode starts with a new database and opens it again on the next start, before a pairing`() = runTest {
        val dir = folder.newFolder()
        val session = standalone(dir)
        assertTrue(session.standaloneAvailable())
        session.connection!!.api.create(Endpoints.drinks, drink("2026-11-20", volume = 300))
        advanceUntilIdle()
        assertTrue(session.connection!!.catalog.value!!.symptoms.isNotEmpty(), "with the built-in symptoms")

        // The phone's database wins over a pairing (both together will mean "with sync").
        session.connection!!.close()
        val again = session(appScope(), LocalStore(dir, testDriver))
        again.load()
        assertIs<LocalConnection>(again.connection)
        assertEquals(listOf(300), again.drinksOn("2026-11-20"))
        assertNotNull(store.stored, "the pairing is left alone")
    }

    @Test
    fun `own changes reload the catalogue but are no news for the screens`() = runTest {
        val session = standalone()
        val updates = mutableListOf<Update>()
        appScope().launch { session.connection!!.updates.collect { updates += it } }
        advanceUntilIdle()
        val food = session.connection!!.api.create(Endpoints.foods, FoodInput(name = "Rice", id = Ids.newId()))
        session.connection!!.api.create(Endpoints.drinks, drink("2026-11-20"))
        advanceUntilIdle()
        assertEquals(listOf(food.id), session.connection!!.catalog.value!!.foods.map { it.id })
        assertEquals(emptyList(), updates)
    }

    @Test
    fun `a database that does not open is shown and kept, never deleted by itself`() = runTest {
        val dir = folder.newFolder()
        val noise = Random(7).nextBytes(8192)
        File(dir, LocalStore.DATABASE).writeBytes(noise)
        val session = standaloneGraph(dir, appScope()).session
        session.load()
        assertEquals(LocalReason.Damaged, assertIs<SessionState.Unavailable>(session.state.value).problem.reason)
        assertContentEquals(noise, File(dir, LocalStore.DATABASE).readBytes())
        assertNull(session.startStandalone(), "no new database over it")
        assertContentEquals(noise, File(dir, LocalStore.DATABASE).readBytes())

        val copy = ByteArrayOutputStream()
        assertNull(session.copyDatabaseFile(copy))
        assertContentEquals(noise, copy.toByteArray())

        session.load()
        assertIs<SessionState.Unavailable>(session.state.value, "trying again changes nothing")
        assertNull(session.deleteLocal())
        assertEquals(SessionState.NotSetUp, session.state.value)
        assertFalse(File(dir, LocalStore.DATABASE).exists())
    }

    @Test
    fun `a backup replaces the data after its checks, reloads the screens and can be undone`() = runTest {
        val session = standalone()
        val local = session.local
        local.api.create(Endpoints.drinks, drink("2026-11-19", volume = 200))
        val backup = folder.root.resolve("mcas-2026-11-20-0815-manual.db")
        local.database.copyTo(backup)
        local.api.create(Endpoints.drinks, drink("2026-11-20", volume = 500))
        val updates = mutableListOf<Update>()
        appScope().launch { local.updates.collect { updates += it } }
        advanceUntilIdle()

        assertEquals(BackupCheck.Refused(Refusal.NotABackup), session.checkBackup(Random(1).nextBytes(4096).inputStream()))
        val check = assertIs<BackupCheck.Ready>(session.checkBackup(backup.inputStream()))
        assertEquals(1, check.backup.summary.entries)
        assertEquals(listOf(500), session.drinksOn("2026-11-20"), "checking changes nothing")
        assertFalse(session.hasPrevious())

        assertNull(session.restore(check.backup))
        advanceUntilIdle()
        assertEquals(listOf<Update>(Update.All), updates)
        assertEquals(listOf(200), session.drinksOn("2026-11-19"))
        assertEquals(emptyList(), session.drinksOn("2026-11-20"))
        assertTrue(session.hasPrevious())

        assertNull(session.undoRestore())
        assertEquals(listOf(500), session.drinksOn("2026-11-20"))
        assertIs<LocalConnection>(session.connection)
    }

    @Test
    fun `a backup in place of data that does not open keeps that file as the previous state`() = runTest {
        val source = standalone()
        source.local.api.create(Endpoints.drinks, drink("2026-11-19", volume = 200))
        val backup = folder.root.resolve("backup.db")
        source.local.database.copyTo(backup)

        val dir = folder.newFolder()
        val noise = Random(9).nextBytes(8192)
        File(dir, LocalStore.DATABASE).writeBytes(noise)
        val session = standaloneGraph(dir, appScope()).session
        session.load()
        assertIs<SessionState.Unavailable>(session.state.value)
        val check = assertIs<BackupCheck.Ready>(session.checkBackup(backup.inputStream()))
        assertNull(session.startFrom(check.backup))
        assertEquals(listOf(200), session.drinksOn("2026-11-19"))
        assertContentEquals(noise, File(dir, LocalStore.PREVIOUS).readBytes())
    }

    @Test
    fun `leaving standalone mode deletes its data on the phone and shows the setup`() = runTest {
        val dir = folder.newFolder()
        val session = standalone(dir)
        session.connection!!.api.create(Endpoints.drinks, drink("2026-11-20"))
        assertNull(session.deleteLocal())
        assertEquals(SessionState.NotSetUp, session.state.value)
        assertEquals(emptyList(), dir.list()!!.toList())
        // Set up again: a new, empty database.
        assertNull(session.startStandalone())
        assertEquals(emptyList(), session.drinksOn("2026-11-20"))
    }

    @Test
    fun `standalone mode counts as online and has no server`() = runTest {
        val graph = standaloneGraph(folder.newFolder(), appScope())
        graph.session.load()
        assertFalse(graph.online.first(), "no network before the database is open")
        assertNull(graph.session.startStandalone())
        assertTrue(graph.online.first())
        assertTrue(graph.standalone)
        assertNull(graph.session.disconnect())
        assertIs<LocalConnection>(graph.session.connection)
    }
}
