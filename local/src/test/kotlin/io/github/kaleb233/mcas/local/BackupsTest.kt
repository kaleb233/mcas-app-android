package io.github.kaleb233.mcas.local

import com.mcas.core.api.DrinkDto
import com.mcas.core.api.Endpoints
import com.mcas.core.store.Migrations
import com.mcas.core.store.exec
import com.mcas.core.store.longOrNull
import com.mcas.core.store.queryOne
import io.github.kaleb233.mcas.client.create
import io.github.kaleb233.mcas.client.get
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDateTime
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BackupsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun standalone() = LocalStore(folder.newFolder(), driver)

    private fun LocalApi.drinksOn(day: String): List<DrinkDto> = runBlocking { get(Endpoints.day, path = mapOf("date" to day)).drinks }

    private fun LocalStore.prepared(file: File): LocalStore.Prepared =
        assertIs<LocalStore.RestoreCheck.Ready>(prepareRestore(file.inputStream())).prepared

    private fun LocalStore.refusal(bytes: ByteArray): Refusal =
        assertIs<LocalStore.RestoreCheck.Refused>(prepareRestore(bytes.inputStream())).reason

    @Test
    fun `a backup replaces the data after its checks, and the state before comes back in one step`() {
        val store = standalone()
        store.withDatabase { db ->
            val api = LocalApi(db, zone = { berlin })
            val kept = runBlocking { api.create(Endpoints.drinks, drink("2026-11-19")) }
            val backup = folder.root.resolve(Backups.fileName(LocalDateTime.of(2026, 11, 20, 8, 15), automatic = false))
            db.copyTo(backup)
            val lastChange = db.read { sql -> sql.queryOne("SELECT MAX(at) FROM change_log") { it.longOrNull(1) } }
            val newer = runBlocking { api.create(Endpoints.drinks, drink("2026-11-20", volume = 500)) }

            val prepared = store.prepared(backup)
            assertEquals(Migrations.LATEST, prepared.version)
            assertEquals(BackupSummary(entries = 1, newestDay = "2026-11-19", lastChange = lastChange), prepared.summary)
            assertEquals(listOf(newer), api.drinksOn("2026-11-20"), "checking changes nothing")

            store.restore(db, prepared)
            assertEquals(listOf(kept), api.drinksOn("2026-11-19"))
            assertEquals(emptyList(), api.drinksOn("2026-11-20"))
            assertTrue(store.previous.isFile)

            store.undoRestore(db)
            assertEquals(listOf(newer), api.drinksOn("2026-11-20"))
            store.undoRestore(db)
            assertEquals(emptyList(), api.drinksOn("2026-11-20"), "the undo can be undone")
            assertEquals(listOf(LocalStore.DATABASE, LocalStore.PREVIOUS), store.dir.list()!!.filter { it != "tmp" }.sorted())
        }
    }

    @Test
    fun `an older backup is brought to the current schema before it is used`() {
        val old = folder.root.resolve("old.db")
        LocalDatabase(driver, old).use { db ->
            db.connect()
            db.withConnection { Migrations.migrate(it, 5) }
        }
        val store = standalone()
        val prepared = store.prepared(old)
        assertEquals(5, prepared.version)
        assertEquals(BackupSummary(entries = 0, newestDay = null, lastChange = null), prepared.summary)
        store.openFrom(prepared).use { db -> assertEquals(Migrations.LATEST, db.read { Migrations.version(it) }) }
    }

    @Test
    fun `every check has its own copy, so an earlier one still stands for its file`() {
        val source = standalone()
        val empty = folder.root.resolve("empty.db")
        val one = folder.root.resolve("one.db")
        source.withDatabase { db ->
            db.copyTo(empty)
            runBlocking { LocalApi(db, zone = { berlin }).create(Endpoints.drinks, drink("2026-11-19")) }
            db.copyTo(one)
        }
        val store = standalone()
        val first = store.prepared(one)
        val second = store.prepared(empty)
        assertEquals(1, first.summary.entries)
        assertEquals(0, second.summary.entries)
        store.discard(second)
        assertEquals(1, File(store.dir, "tmp").listFiles()!!.size, "only the first copy is left")
        store.openFrom(first).use { db -> assertEquals(1, LocalApi(db, zone = { berlin }).drinksOn("2026-11-19").size) }
        assertNull(File(store.dir, "tmp").listFiles()?.firstOrNull(), "opening cleans up")
    }

    @Test
    fun `a backup copy is a checked backup of the data, apart from the database, and cleaned up`() {
        val store = standalone()
        val copy = store.withDatabase { db ->
            runBlocking { LocalApi(db, zone = { berlin }).create(Endpoints.drinks, drink("2026-11-19")) }
            store.backupCopy(db)
        }
        assertEquals("copies", copy.parentFile.name)
        val checked = folder.root.resolve("checked.db")
        copy.copyTo(checked)
        assertEquals(1, assertIs<BackupVerdict.Usable>(Backups.check(driver, checked)).summary.entries)
        store.discardCopy(copy)
        assertFalse(copy.exists())
        assertFailsWith<IllegalArgumentException> { store.discardCopy(store.file) }

        // One that is being written stays when the mode changes. Left over from a backup the app did not finish, it is gone with the
        // next start, and when the database is deleted.
        val left = store.withDatabase { store.backupCopy(it) }
        store.open().close()
        assertTrue(left.exists())
        LocalStore(store.dir, driver).open().close()
        assertFalse(left.exists())
        store.withDatabase { store.backupCopy(it) }
        store.delete()
        assertEquals(emptyList(), store.dir.list()!!.toList())
    }

    @Test
    fun `a backup starts standalone mode, also in place of a database that cannot be opened`() {
        val source = standalone()
        val backup = folder.root.resolve("backup.db")
        source.withDatabase { db ->
            runBlocking { LocalApi(db, zone = { berlin }).create(Endpoints.drinks, drink("2026-11-19")) }
            db.copyTo(backup)
        }

        val fresh = standalone()
        fresh.openFrom(fresh.prepared(backup)).use { db -> assertEquals(1, LocalApi(db, zone = { berlin }).drinksOn("2026-11-19").size) }

        val damaged = standalone()
        damaged.dir.mkdirs()
        damaged.file.writeText("not a database")
        assertFailsWith<LocalStoreException> { damaged.open() }
        damaged.openFrom(damaged.prepared(backup)).use { db -> assertEquals(1, LocalApi(db, zone = { berlin }).drinksOn("2026-11-19").size) }
        assertEquals("not a database", damaged.previous.readText(), "the damaged file stays on the phone")
    }

    @Test
    fun `files that cannot be restored are refused before anything changes`() {
        val store = standalone()
        store.withDatabase { db ->
            val api = LocalApi(db, zone = { berlin })
            val drink = runBlocking { api.create(Endpoints.drinks, drink("2026-11-19")) }
            val valid = folder.root.resolve("valid.db")
            db.copyTo(valid)
            fun changed(change: (com.mcas.core.store.Sql) -> Unit): ByteArray {
                val copy = folder.root.resolve("changed.db")
                valid.copyTo(copy, overwrite = true)
                raw(copy, change)
                return copy.readBytes()
            }

            assertEquals(Refusal.NotABackup, store.refusal(Random(3).nextBytes(64 * 1024)), "random bytes")
            assertEquals(Refusal.NotABackup, store.refusal(ByteArray(0)), "an empty file")
            assertEquals(Refusal.NotABackup, store.refusal("SQLite format 3\u0000".toByteArray()), "only the start of a header")
            val server = folder.root.resolve("server.db")
            raw(server) { sql ->
                sql.exec("CREATE TABLE flyway_schema_history (installed_rank INTEGER PRIMARY KEY, script TEXT)")
                sql.exec("CREATE TABLE users (id TEXT PRIMARY KEY, passwordHash TEXT)")
            }
            assertEquals(Refusal.NotABackup, store.refusal(server.readBytes()), "the server's database")
            assertEquals(Refusal.NewerApp, store.refusal(changed { it.exec("PRAGMA user_version = ${Migrations.LATEST + 1}") }))
            assertEquals(Refusal.BrokenReferences, store.refusal(changed { it.exec("UPDATE drink_entries SET containerId = 'missing'") }))
            assertEquals(Refusal.Damaged, store.refusal(valid.readBytes().let { it.copyOf(it.size / 2) }), "cut off")
            assertEquals(
                Refusal.UnknownSchema,
                store.refusal(changed { it.exec("CREATE TRIGGER wipe AFTER INSERT ON drink_entries BEGIN DELETE FROM drink_entries; END") }),
                "an added trigger",
            )
            assertEquals(Refusal.UnknownSchema, store.refusal(changed { it.exec("CREATE TABLE extra (id TEXT)") }), "an added table")

            assertEquals(listOf(drink), api.drinksOn("2026-11-19"))
            assertNull(File(store.dir, "tmp").listFiles()?.firstOrNull(), "no copy left behind")
        }
    }

    @Test
    fun `automatic backups older than the period are deleted, the newest three and all other files stay`() {
        val now = LocalDateTime.of(2026, 11, 20, 3, 0)
        val names = listOf(
            "mcas-2026-11-19-0300-auto.db",
            "mcas-2026-11-01-0300-auto.db",
            "mcas-2026-10-01-0300-auto.db",
            "mcas-2026-09-01-0300-auto.db",
            "mcas-2026-08-01-0300-auto.db",
            "mcas-2026-01-01-1200-manual.db",
            "mcas-2026-02-30-0300-auto.db",
            "mcas-2026-07-01-0300-auto.db.partial",
            "notes.txt",
        )
        assertEquals(listOf("mcas-2026-09-01-0300-auto.db", "mcas-2026-08-01-0300-auto.db"), Backups.toDelete(names, now, keepDays = 14))
        assertEquals(listOf("mcas-2026-09-01-0300-auto.db", "mcas-2026-08-01-0300-auto.db"), Backups.toDelete(names, now, keepDays = 30))
        assertEquals(
            listOf("mcas-2026-11-01-0300-auto.db", "mcas-2026-10-01-0300-auto.db", "mcas-2026-09-01-0300-auto.db", "mcas-2026-08-01-0300-auto.db"),
            Backups.toDelete(names, now, keepDays = 7, keepNewest = 1),
        )
        assertEquals(emptyList(), Backups.toDelete(names.take(3), now, keepDays = 7), "never fewer than three")
    }

    @Test
    fun `names carry the time and whether the backup was made by hand`() {
        val time = LocalDateTime.of(2026, 11, 20, 8, 5)
        assertEquals("mcas-2026-11-20-0805-manual.db", Backups.fileName(time, automatic = false))
        assertEquals(BackupName(time, automatic = true), Backups.parse(Backups.fileName(time, automatic = true)))
        assertNull(Backups.parse("mcas-2026-11-20-0805-auto.db.partial"))
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Backups.sha256("abc".byteInputStream()))
    }

    private fun <T> LocalStore.withDatabase(block: (LocalDatabase) -> T): T = (if (exists()) open() else create()).use(block)
}
