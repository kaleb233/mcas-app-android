package io.github.kaleb233.mcas.local

import com.mcas.core.SeedCatalog
import com.mcas.core.api.Endpoints
import com.mcas.core.api.FoodInput
import com.mcas.core.api.MealInput
import com.mcas.core.store.exec
import io.github.kaleb233.mcas.client.LocalReason
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.create
import io.github.kaleb233.mcas.client.get
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Loading a server's data into a new database: complete or not at all, and what happens to the one that is there. */
class ServerLoadTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val now = 1_795_132_800_000L // 2026-11-20T00:00:00Z
    private val day = "2026-11-19"

    private fun server() = InProcessServer(folder.newFolder(), driver, { now }, berlin)

    private fun store() = LocalStore(folder.newFolder(), driver) { now }

    private fun api(db: LocalDatabase) = LocalApi(db, { now }, { berlin })

    private suspend fun McasApi.volumes(): List<Int> = get(Endpoints.day, path = mapOf("date" to day)).drinks.map { it.volumeMl }.sorted()

    private fun tmp(store: LocalStore): List<String> = File(store.dir, "tmp").list().orEmpty().sorted()

    @Test
    fun `everything arrives page by page and becomes the phone's database`(): Unit = runBlocking {
        server().use { server ->
            val food = server.web.create(Endpoints.foods, FoodInput(name = "Reis"))
            server.web.create(Endpoints.meals, MealInput(date = day, timestamp = now - 1_000, foodIds = listOf(food.id)))
            for (volume in 1..25) server.web.create(Endpoints.drinks, drink(day, volume))
            server.pageSize = 10
            val store = store()
            val load = ServerLoad(store, server.api(), { now })
            val loaded = load.load()
            assertFalse(store.exists(), "not in place yet")
            val total = SeedCatalog.symptoms.size + 27
            assertEquals(LoadProgress(total, total), load.progress.value)

            store.adopt(loaded).use { db ->
                assertTrue(store.isSynced(db))
                assertEquals((1..25).toList(), api(db).volumes())
                assertEquals(listOf(food.id), api(db).get(Endpoints.day, path = mapOf("date" to day)).meals.single().foodIds)
            }
            assertFalse(store.previous.exists(), "there was nothing before")
            assertEquals(emptyList(), tmp(store))
        }
    }

    @Test
    fun `an interrupted load goes on where it stopped`(): Unit = runBlocking {
        server().use { server ->
            for (volume in 1..30) server.web.create(Endpoints.drinks, drink(day, volume))
            server.pageSize = 10
            val api = server.api()
            var pages = 0
            api.before = { if (it === Endpoints.syncChanges && ++pages == 3) throw McasException(Problem.ConnectionLost) }
            val store = store()
            val load = ServerLoad(store, api, { now })
            assertEquals(Problem.ConnectionLost, assertFailsWith<McasException> { load.load() }.problem)
            val before = load.progress.value
            assertEquals(20, before.loaded)

            store.adopt(load.load()).use { db -> assertEquals((1..30).toList(), api(db).volumes()) }
            assertEquals(before.total, load.progress.value.loaded, "no page twice")
        }
    }

    @Test
    fun `giving up leaves nothing behind`(): Unit = runBlocking {
        server().use { server ->
            server.web.create(Endpoints.drinks, drink(day, 100))
            val api = server.api()
            api.after = { if (it === Endpoints.syncChanges) throw McasException(Problem.ConnectionLost) }
            val store = store()
            val load = ServerLoad(store, api, { now })
            assertFailsWith<McasException> { load.load() }
            assertEquals(listOf("loading.db"), tmp(store))
            load.cancel()
            assertEquals(emptyList(), tmp(store))
            assertFalse(store.exists())
        }
    }

    @Test
    fun `a server that was replaced in between starts from the beginning`(): Unit = runBlocking {
        server().use { server ->
            server.web.create(Endpoints.drinks, drink(day, 1))
            val backup = server.backup()
            for (volume in 2..30) server.web.create(Endpoints.drinks, drink(day, volume))
            server.pageSize = 10
            val api = server.api()
            var pages = 0
            api.after = { if (it === Endpoints.syncChanges && ++pages == 3) server.restore(backup) }
            val store = store()
            val load = ServerLoad(store, api, { now })
            assertTrue(assertIs<Problem.Server>(assertFailsWith<McasException> { load.load() }.problem).dataReplaced)
            store.adopt(load.load()).use { db -> assertEquals(listOf(1), api(db).volumes(), "only what the server has now") }
        }
    }

    @Test
    fun `a server without the sync is too old`(): Unit = runBlocking {
        server().use { server ->
            for (revision in listOf(2, 3)) {
                server.revision = revision
                val store = store()
                val problem = assertFailsWith<McasException> { ServerLoad(store, server.api(), { now }).load() }.problem
                assertEquals(4, assertIs<Problem.Incompatible>(problem).needed)
                assertEquals(emptyList(), tmp(store))
            }
        }
    }

    @Test
    fun `loading again keeps the state before, and it can be brought back`(): Unit = runBlocking {
        server().use { server ->
            server.web.create(Endpoints.drinks, drink(day, 100))
            val store = store()
            store.adopt(ServerLoad(store, server.api(), { now }).load()).use { db ->
                api(db).create(Endpoints.drinks, drink(day, 200))
                val loaded = ServerLoad(store, server.api(), { now }).load()
                assertEquals(listOf(100, 200), api(db).volumes(), "the app goes on with what it has")

                store.replace(db, loaded)
                assertEquals(listOf(100), api(db).volumes(), "the same database, the server's data")
                assertTrue(store.isSynced(db))
                store.undoRestore(db)
                assertEquals(listOf(100, 200), api(db).volumes())
                assertTrue(store.isSynced(db))
            }
        }
    }

    @Test
    fun `a database that does not open stays as the previous state`(): Unit = runBlocking {
        server().use { server ->
            server.web.create(Endpoints.drinks, drink(day, 100))
            val store = store()
            store.file.writeText("damaged")
            store.adopt(ServerLoad(store, server.api(), { now }).load()).use { db ->
                assertEquals(listOf(100), api(db).volumes())
                assertEquals("damaged", store.previous.readText())
                // It was the reason to load again: bringing it back is refused, nothing changes.
                assertEquals(LocalReason.Damaged, assertFailsWith<LocalStoreException> { store.undoRestore(db) }.problem.reason)
                assertEquals(listOf(100), api(db).volumes())
                assertEquals("damaged", store.previous.readText())
            }
        }
    }

    @Test
    fun `a backup made while syncing starts a phone on its own`(): Unit = runBlocking {
        server().use { server ->
            server.web.create(Endpoints.drinks, drink(day, 100))
            val store = store()
            val backup = store.adopt(ServerLoad(store, server.api(), { now }).load()).use { db ->
                val copy = store.backupCopy(db)
                copy.readBytes().also { store.discardCopy(copy) }
            }
            val other = store()
            val prepared = assertIs<LocalStore.RestoreCheck.Ready>(other.prepareRestore(backup.inputStream())).prepared
            other.openFrom(prepared).use { db ->
                assertFalse(other.isSynced(db))
                assertEquals(listOf(100), api(db).volumes())
                other.setSynced(db, true)
                assertTrue(other.isSynced(db))
            }
        }
    }

    @Test
    fun `the previous state is brought to the app's version before it comes back`() {
        val store = store()
        store.create().use { db ->
            // Kept by an older version of the app.
            LocalDatabase(driver, store.previous).use { old ->
                old.connect()
                old.withConnection { com.mcas.core.store.Migrations.migrate(it, 7) }
            }
            store.undoRestore(db)
            assertEquals(com.mcas.core.store.Migrations.LATEST, db.read { com.mcas.core.store.Migrations.version(it) })
            assertFalse(store.isSynced(db))
        }
        raw(store.file) { it.exec("PRAGMA quick_check") }
    }
}
