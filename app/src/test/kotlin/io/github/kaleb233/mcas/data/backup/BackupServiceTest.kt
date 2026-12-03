package io.github.kaleb233.mcas.data.backup

import com.mcas.core.Ids
import com.mcas.core.api.DrinkInput
import com.mcas.core.api.Endpoints
import io.github.kaleb233.mcas.FakeApi
import io.github.kaleb233.mcas.FakeScheduler
import io.github.kaleb233.mcas.FileDocuments
import io.github.kaleb233.mcas.MemoryBackupStore
import io.github.kaleb233.mcas.TestData
import io.github.kaleb233.mcas.appScope
import io.github.kaleb233.mcas.client.create
import io.github.kaleb233.mcas.data.BackupCheck
import io.github.kaleb233.mcas.data.SessionState
import io.github.kaleb233.mcas.local.BackupVerdict
import io.github.kaleb233.mcas.local.Backups
import io.github.kaleb233.mcas.local.LocalStore
import io.github.kaleb233.mcas.standaloneGraph
import io.github.kaleb233.mcas.testDriver
import io.github.kaleb233.mcas.testGraph
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BackupServiceTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val store = MemoryBackupStore()
    private val documents = FileDocuments()
    private val scheduler = FakeScheduler()
    private var now = TestData.NOW

    private val hour = 60 * 60 * 1000L

    /** Standalone mode with one drink, set up like the app does it. */
    private suspend fun TestScope.standalone(dir: File = folder.newFolder()) =
        standaloneGraph(dir, appScope(), clock = { now }, backupStore = store, documents = documents, scheduler = scheduler).also { graph ->
            graph.session.load()
            assertNull(graph.session.startStandalone())
            graph.session.connection!!.api.create(
                Endpoints.drinks,
                DrinkInput(date = "2026-11-19", timestamp = LocalDate.of(2026, 11, 19).atTime(9, 0).atZone(TestData.ZONE).toInstant().toEpochMilli(), volumeMl = 250, id = Ids.newId()),
            )
        }

    /** The entries in a backup file, after its checks (on a copy: the check opens it for writing). */
    private fun entriesIn(file: File): Int {
        val copy = folder.newFile()
        file.copyTo(copy, overwrite = true)
        return assertIs<BackupVerdict.Usable>(Backups.check(testDriver, copy)).summary.entries
    }

    private fun autoName(at: Long) = Backups.fileName(java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(at), TestData.ZONE), automatic = true)

    @Test
    fun `a backup by hand counts once it is read back, a failed one leaves no file`() = runTest {
        val backups = standalone().backups
        val target = folder.newFolder("downloads")
        val good = File(target, backups.manualName())
        assertEquals("mcas-2026-11-20-0730-manual.db", good.name)
        good.createNewFile()
        assertNull(backups.saveTo(good.path))
        assertEquals(1, entriesIn(good))
        assertEquals(now, store.current.value.lastSuccess)
        assertFalse(store.current.value.lastSuccessAutomatic)

        val damaged = File(target, "damaged.db").apply { createNewFile() }
        documents.damaging = true
        assertEquals(BackupFailure.WriteFailed, backups.saveTo(damaged.path))
        assertFalse(damaged.exists(), "a backup that arrived changed is deleted")
        documents.damaging = false

        val full = File(target, "full.db").apply { createNewFile() }
        documents.full = true
        assertEquals(BackupFailure.StorageFull, backups.saveTo(full.path))
        assertFalse(full.exists())
        assertEquals(listOf(good.name), target.list()!!.toList())
    }

    @Test
    fun `outside standalone mode there is nothing to save`() = runTest {
        val graph = testGraph(FakeApi(), appScope(), backupStore = store, documents = documents, scheduler = scheduler)
        graph.session.load()
        val file = folder.newFile("mcas.db")
        assertEquals(BackupFailure.WriteFailed, graph.backups.saveTo(file.path))
        assertFalse(file.exists())
        graph.backups.runAutomatic(force = true)
        assertEquals(BackupState(), store.current.value)
    }

    @Test
    fun `daily backups go into the chosen folder, skip within 20 hours and delete only old automatic ones`() = runTest {
        val backups = standalone().backups
        val dir = folder.newFolder("Backups")
        val others = listOf("mcas-2026-01-01-1200-manual.db", "notes.txt", "mcas-2026-10-01-0300-auto.db.partial.txt")
        val old = listOf("mcas-2026-10-01-0300-auto.db", "mcas-2026-10-02-0300-auto.db", "mcas-2026-10-03-0300-auto.db", "mcas-2026-10-04-0300-auto.db")
        (others + old + "mcas-2026-11-19-0300-auto.db.partial").forEach { File(dir, it).writeText("x") }

        assertNull(backups.useFolder(dir.path))
        assertEquals(setOf(dir.path), documents.kept)
        assertTrue(scheduler.scheduled)
        assertEquals(1, scheduler.runs, "the first backup runs at once")
        assertEquals("Backups", store.current.value.folderName)

        backups.runAutomatic(force = true)
        val first = autoName(now)
        assertEquals(1, entriesIn(File(dir, first)))
        assertEquals(
            (others + first + "mcas-2026-10-04-0300-auto.db" + "mcas-2026-10-03-0300-auto.db").sorted(),
            dir.list()!!.sorted(),
            "past the 14 days, the newest three stay; the leftover .partial is gone; other files stay",
        )
        assertEquals(BackupState(folder = dir.path, folderName = "Backups", lastSuccess = now, lastSuccessAutomatic = true, lastAutomatic = now), store.current.value)

        now += 19 * hour
        backups.runAutomatic()
        assertFalse(File(dir, autoName(now)).exists(), "younger than 20 hours")
        now += 2 * hour
        backups.setKeepDays(7)
        backups.runAutomatic()
        assertTrue(File(dir, autoName(now)).exists())
        assertEquals(now, store.current.value.lastAutomatic)
    }

    @Test
    fun `a folder that cannot rename gets the backup under its name`() = runTest {
        val backups = standalone().backups
        val dir = folder.newFolder("Cloud")
        documents.canRename = false
        backups.useFolder(dir.path)
        backups.runAutomatic(force = true)
        assertEquals(listOf(autoName(now)), dir.list()!!.toList())
        assertEquals(1, entriesIn(File(dir, autoName(now))))
    }

    @Test
    fun `failures are recorded with their reason until a backup succeeds, and leave no partial file`() = runTest {
        val backups = standalone().backups
        val dir = folder.newFolder("Backups")
        backups.useFolder(dir.path)

        documents.unreachable = true
        backups.runAutomatic(force = true)
        assertEquals(BackupFailure.FolderUnavailable, store.current.value.lastFailureReason)
        assertTrue(store.current.value.failing)
        assertTrue(store.current.value.overdue(now), "no backup yet")
        documents.unreachable = false

        documents.full = true
        now += hour
        backups.runAutomatic(force = true)
        assertEquals(BackupFailure.StorageFull, store.current.value.lastFailureReason)
        documents.full = false

        documents.damaging = true
        now += hour
        backups.runAutomatic(force = true)
        assertEquals(BackupFailure.WriteFailed, store.current.value.lastFailureReason)
        assertEquals(emptyList(), dir.list()!!.toList())
        documents.damaging = false

        now += hour
        backups.runAutomatic(force = true)
        assertFalse(store.current.value.failing)
        assertFalse(store.current.value.overdue(now))

        // The folder deleted in the file manager: choosing a folder again fixes it.
        dir.deleteRecursively()
        now += 21 * hour
        backups.runAutomatic()
        assertEquals(BackupFailure.FolderUnavailable, store.current.value.lastFailureReason)
        assertEquals(BackupFailure.FolderUnavailable, backups.useFolder(dir.path))
        dir.mkdirs()
        assertNull(backups.useFolder(dir.path))
        assertFalse(store.current.value.failing)
    }

    @Test
    fun `nothing runs without a folder or while paused`() = runTest {
        val backups = standalone().backups
        backups.runAutomatic(force = true)
        assertEquals(BackupState(), store.current.value)

        val dir = folder.newFolder("Backups")
        backups.useFolder(dir.path)
        backups.setAutomatic(false)
        assertFalse(scheduler.scheduled)
        backups.runAutomatic(force = true)
        assertEquals(emptyList(), dir.list()!!.toList())
        backups.setAutomatic(true)
        assertTrue(scheduler.scheduled)
    }

    @Test
    fun `the daily job is set up again at start only in standalone mode with a folder`() = runTest {
        val graph = standalone()
        graph.backups.ensureScheduled()
        assertFalse(scheduler.scheduled)
        store.update { it.copy(folder = folder.newFolder().path) }
        graph.backups.ensureScheduled()
        assertTrue(scheduler.scheduled)
    }

    @Test
    fun `leaving standalone mode deletes the data, keeps the backups and forgets the settings`() = runTest {
        val dataDir = folder.newFolder()
        val graph = standalone(dataDir)
        val dir = folder.newFolder("Backups")
        graph.backups.useFolder(dir.path)
        graph.backups.runAutomatic(force = true)

        assertNull(graph.backups.leave())
        assertEquals(SessionState.NotSetUp, graph.session.state.value)
        assertEquals(emptyList(), dataDir.list()!!.toList())
        assertEquals(listOf(autoName(now)), dir.list()!!.toList())
        assertEquals(BackupState(), store.current.value)
        assertEquals(emptySet(), documents.kept)
        assertFalse(scheduler.scheduled)
    }

    @Test
    fun `a chosen backup is checked from its document`() = runTest {
        val graph = standalone()
        val file = folder.newFile("mine.db")
        assertNull(graph.backups.saveTo(file.path))
        val check = assertIs<BackupCheck.Ready>(graph.backups.check(file.path))
        assertEquals(1, check.backup.summary.entries)
        graph.session.discard(check.backup)
        assertIs<BackupCheck.Failed>(graph.backups.check(File(folder.root, "missing.db").path))
    }

    @Test
    fun `a database that cannot be opened is saved as it is, a failed copy leaves no file`() = runTest {
        val dataDir = folder.newFolder()
        val noise = Random(5).nextBytes(4096)
        File(dataDir, LocalStore.DATABASE).writeBytes(noise)
        val graph = standaloneGraph(dataDir, appScope(), backupStore = store, documents = documents, scheduler = scheduler)
        graph.session.load()
        assertIs<SessionState.Unavailable>(graph.session.state.value)
        val target = folder.newFile(graph.backups.damagedName())
        assertEquals("mcas-damaged-2026-11-20-0730-manual.db", target.name)
        assertNull(graph.backups.saveDatabaseFile(target.path))
        assertContentEquals(noise, target.readBytes())

        val full = folder.newFile("full.db")
        documents.full = true
        assertTrue(graph.backups.saveDatabaseFile(full.path) != null)
        assertFalse(full.exists())
    }

    @Test
    fun `Today warns without a recent backup, but not while the first daily one is on its way`() {
        assertTrue(BackupState().overdue(now))
        assertFalse(BackupState(folder = "f").overdue(now))
        assertTrue(BackupState(folder = "f", automatic = false).overdue(now))
        assertTrue(BackupState(folder = "f", lastFailure = now).overdue(now))
        assertFalse(BackupState(lastSuccess = now - 71 * hour).overdue(now))
        assertTrue(BackupState(lastSuccess = now - 73 * hour).overdue(now))
    }
}
