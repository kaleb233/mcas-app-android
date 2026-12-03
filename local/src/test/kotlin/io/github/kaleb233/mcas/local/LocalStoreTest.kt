package io.github.kaleb233.mcas.local

import com.mcas.core.Rules
import com.mcas.core.api.Endpoints
import com.mcas.core.store.Migrations
import com.mcas.core.store.exec
import com.mcas.core.store.queryOne
import io.github.kaleb233.mcas.client.LocalReason
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.create
import io.github.kaleb233.mcas.client.get
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.random.Random
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LocalStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val now = 1_795_132_800_000L // 2026-11-20T00:00:00Z

    private fun store() = LocalStore(folder.root.resolve("standalone"), driver) { now }

    private fun failure(block: () -> Unit): LocalReason = assertFailsWith<LocalStoreException>(block = block).problem.reason

    @Test
    fun `the bundled SQLite runs here`() {
        assertTrue(store().available())
    }

    @Test
    fun `a new database has the built-in rows, its settings and opens again unchanged`() {
        val store = store()
        assertFalse(store.exists())
        val seeded = store.create().use { db ->
            db.read { sql ->
                assertEquals(Migrations.LATEST, Migrations.version(sql))
                assertEquals(Migrations.APPLICATION_ID, Migrations.applicationId(sql))
                assertEquals("delete", sql.queryOne("PRAGMA journal_mode") { it.getString(1) })
                assertEquals(1, sql.count("PRAGMA foreign_keys"))
                assertEquals(2, sql.count("PRAGMA synchronous"), "FULL")
            }
            val catalog = runBlocking { LocalApi(db).get(Endpoints.catalog) }
            assertTrue(catalog.symptoms.isNotEmpty())
            assertTrue(catalog.labTests.isNotEmpty())
            db.read { it.count("SELECT COUNT(*) FROM change_log") }
        }
        assertTrue(store.exists())
        assertEquals(listOf(LocalStore.DATABASE), store.dir.list()!!.sorted(), "nothing left in tmp/")
        store.open().use { db -> assertEquals(seeded, db.read { it.count("SELECT COUNT(*) FROM change_log") }, "seeds are added once") }
    }

    @Test
    fun `an older database is brought to the current schema, a newer one is refused`() {
        val store = store()
        store.dir.mkdirs()
        LocalDatabase(driver, store.file).use { db ->
            db.connect()
            db.withConnection { Migrations.migrate(it, 5) }
        }
        store.open().use { db -> assertEquals(Migrations.LATEST, db.read { Migrations.version(it) }) }

        raw(store.file) { it.exec("PRAGMA user_version = ${Migrations.LATEST + 1}") }
        assertEquals(LocalReason.NewerApp, failure { store.open() })
        assertEquals(Migrations.LATEST + 1, raw(store.file) { Migrations.version(it) }, "left as it was")
    }

    @Test
    fun `files that are not a database of this app are damaged and stay as they are`() {
        val store = store()
        store.dir.mkdirs()
        val noise = Random(7).nextBytes(32 * 1024)
        store.file.writeBytes(noise)
        assertEquals(LocalReason.Damaged, failure { store.open() })
        assertContentEquals(noise, store.file.readBytes())

        store.file.writeBytes(ByteArray(0))
        assertEquals(LocalReason.Damaged, failure { store.open() }, "an empty file")

        store.file.delete()
        raw(store.file) { sql ->
            sql.exec("PRAGMA application_id = 42")
            sql.exec("CREATE TABLE notes (text TEXT)")
        }
        assertEquals(LocalReason.Damaged, failure { store.open() }, "another app's database")
        assertTrue(store.exists())
    }

    @Test
    fun `a database cut off by a failing storage is damaged`() {
        val store = store()
        store.create().use { db ->
            val api = LocalApi(db, zone = { berlin })
            runBlocking { repeat(40) { api.create(Endpoints.drinks, drink("2026-11-19", comment = "x".repeat(Rules.COMMENT_MAX))) } }
        }
        val bytes = store.file.readBytes()
        store.file.writeBytes(bytes.copyOf(bytes.size / 2))
        assertEquals(LocalReason.Damaged, failure { store.open() })
    }

    @Test
    fun `leftovers of a stopped setup or restore are removed, a stopped undo is finished`() {
        val store = store()
        store.create().close()
        val tmp = File(store.dir, "tmp")
        tmp.mkdirs()
        File(tmp, "new.db").writeText("half built")
        File(tmp, "restore.db").writeText("a copy of a chosen file")
        store.open().close()
        assertFalse(tmp.exists())

        // Stopped after the swap of an undo: the replaced state exists only in tmp/ and becomes the previous state.
        tmp.mkdirs()
        File(tmp, "replaced.db").writeText("the state before the undo")
        store.open().close()
        assertEquals("the state before the undo", store.previous.readText())

        // Stopped before the swap: the copy is not needed, the previous state stays.
        tmp.mkdirs()
        File(tmp, "replaced.db").writeText("a copy of the current state")
        store.open().close()
        assertEquals("the state before the undo", store.previous.readText())
        assertFalse(tmp.exists())
    }

    @Test
    fun `a full storage fails the write, leaves nothing half saved and the database usable`() {
        store().create().use { db ->
            val api = LocalApi(db, zone = { berlin })
            val pages = db.read { sql -> sql.queryOne("PRAGMA page_count") { it.getLong(1) } }
            db.withConnection { it.exec("PRAGMA max_page_count = $pages") }

            var saved = 0
            val problem = assertFailsWith<McasException> {
                runBlocking {
                    repeat(10_000) {
                        api.create(Endpoints.drinks, drink("2026-11-19", comment = "x".repeat(Rules.COMMENT_MAX)))
                        saved++
                    }
                }
            }.problem
            assertEquals(LocalReason.StorageFull, (problem as Problem.Local).reason, "$problem")
            assertFalse(problem.outcomeUnknown)
            db.read { sql ->
                assertEquals(saved, sql.count("SELECT COUNT(*) FROM drink_entries"))
                assertEquals(saved, sql.count("SELECT COUNT(*) FROM change_log WHERE tbl = 'drink_entries'"))
            }

            db.withConnection { it.exec("PRAGMA max_page_count = 1073741823") }
            runBlocking { api.create(Endpoints.drinks, drink("2026-11-19")) }
            assertEquals(saved + 1, db.read { it.count("SELECT COUNT(*) FROM drink_entries") })
        }
    }

    @Test
    fun `leaving removes the files of standalone mode`() {
        val store = store()
        store.create().close()
        store.previous.writeText("an earlier state")
        store.delete()
        assertFalse(store.exists())
        assertEquals(emptyList(), store.dir.list()!!.toList())
        assertEquals(LocalReason.Failed, failure { store.open() })
    }
}
