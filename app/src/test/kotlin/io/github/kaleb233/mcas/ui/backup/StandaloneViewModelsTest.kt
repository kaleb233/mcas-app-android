package io.github.kaleb233.mcas.ui.backup

import androidx.lifecycle.SavedStateHandle
import com.mcas.core.Ids
import com.mcas.core.api.DrinkInput
import com.mcas.core.api.Endpoints
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.FakeApi
import io.github.kaleb233.mcas.FakeScheduler
import io.github.kaleb233.mcas.FileDocuments
import io.github.kaleb233.mcas.MainDispatcherRule
import io.github.kaleb233.mcas.MemoryBackupStore
import io.github.kaleb233.mcas.TestData
import io.github.kaleb233.mcas.appScope
import io.github.kaleb233.mcas.client.LocalReason
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.create
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.data.LocalConnection
import io.github.kaleb233.mcas.data.SessionState
import io.github.kaleb233.mcas.local.LocalStore
import io.github.kaleb233.mcas.local.Refusal
import io.github.kaleb233.mcas.standaloneGraph
import io.github.kaleb233.mcas.testGraph
import io.github.kaleb233.mcas.ui.EntryKind
import io.github.kaleb233.mcas.ui.entry.DrinkDraft
import io.github.kaleb233.mcas.ui.entry.EntryViewModel
import io.github.kaleb233.mcas.ui.today.BackupDue
import io.github.kaleb233.mcas.ui.today.TodayViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The screens of standalone mode on real SQLite: setup, the page "Data on this phone", data that cannot be opened. */
@OptIn(ExperimentalCoroutinesApi::class)
class StandaloneViewModelsTest {
    @get:Rule
    val main = MainDispatcherRule()

    @get:Rule
    val folder = TemporaryFolder()

    private val store = MemoryBackupStore()
    private val documents = FileDocuments()
    private val scheduler = FakeScheduler()

    private fun TestScope.graph(dir: File = folder.newFolder()) =
        standaloneGraph(dir, appScope(), backupStore = store, documents = documents, scheduler = scheduler)

    private fun drink(day: String, volume: Int) = DrinkInput(
        date = day,
        timestamp = LocalDate.parse(day).atTime(9, 0).atZone(TestData.ZONE).toInstant().toEpochMilli(),
        volumeMl = volume,
        id = Ids.newId(),
    )

    private suspend fun AppGraph.drinksOn(day: String) =
        session.connection!!.api.get(Endpoints.day, path = mapOf("date" to day)).drinks.map { it.volumeMl }

    /** A backup by hand of a standalone journal with one drink of [volume] ml on 19.11. */
    private suspend fun TestScope.backupWithDrink(volume: Int): File {
        val source = graph()
        source.session.load()
        source.session.startStandalone()
        source.session.connection!!.api.create(Endpoints.drinks, drink("2026-11-19", volume))
        val file = File(folder.newFolder(), "mcas-2026-11-19-2000-manual.db").apply { createNewFile() }
        assertNull(source.backups.saveTo(file.path))
        source.session.connection!!.close()
        return file
    }

    @Test
    fun `setup starts a new journal and sets up daily backups in the chosen folder`() = runTest {
        val graph = graph()
        graph.session.load()
        val vm = StandaloneSetupViewModel(graph)
        vm.startNew()
        assertEquals(StandaloneStep.Folder, vm.state.value.step)
        assertTrue(vm.back())
        assertEquals(StandaloneStep.Start, vm.state.value.step)
        vm.startNew()

        val backups = folder.newFolder("Backups")
        vm.start(backups.path)
        advanceUntilIdle()
        assertIs<LocalConnection>(graph.session.connection)
        assertEquals(backups.path, store.current.value.folder)
        assertTrue(scheduler.scheduled)
        assertEquals(1, scheduler.runs, "the first backup runs at once")
    }

    @Test
    fun `setup checks a chosen backup, shows what it holds and starts with it`() = runTest {
        val backup = backupWithDrink(volume = 330)
        val graph = graph()
        graph.session.load()
        val vm = StandaloneSetupViewModel(graph)

        val noise = folder.newFile("photo.jpg").apply { writeBytes(Random(2).nextBytes(2048)) }
        vm.check(noise.path)
        advanceUntilIdle()
        assertEquals(RestoreStep.Refused(Refusal.NotABackup), vm.state.value.restore)

        vm.check(backup.path)
        advanceUntilIdle()
        val confirm = assertIs<RestoreStep.Confirm>(vm.state.value.restore)
        assertEquals(1, confirm.summary.entries)
        assertEquals("2026-11-19", confirm.summary.newestDay)
        vm.useBackup()
        assertEquals(StandaloneStep.Folder, vm.state.value.step)

        vm.start(folder = null)
        advanceUntilIdle()
        assertEquals(listOf(330), graph.drinksOn("2026-11-19"))
        assertNull(store.current.value.folder, "later: no folder yet")
        assertEquals(0, scheduler.runs)
    }

    @Test
    fun `the data page saves a backup, restores it after confirmation, brings back the state before and deletes all`() = runTest {
        val graph = graph()
        graph.session.load()
        graph.session.startStandalone()
        val api = graph.session.connection!!.api
        api.create(Endpoints.drinks, drink("2026-11-19", 200))
        val vm = DataViewModel(graph)
        advanceUntilIdle()
        assertEquals("mcas-2026-11-20-0730-manual.db", vm.manualName())

        val file = File(folder.newFolder(), vm.manualName()).apply { createNewFile() }
        vm.save(file.path)
        advanceUntilIdle()
        assertTrue(vm.state.value.saved)
        assertEquals(TestData.NOW, vm.state.value.backup.lastSuccess)

        api.create(Endpoints.drinks, drink("2026-11-20", 500))
        vm.check(file.path)
        advanceUntilIdle()
        assertEquals(1, assertIs<RestoreStep.Confirm>(vm.state.value.restore).summary.entries)
        assertEquals(listOf(500), graph.drinksOn("2026-11-20"), "nothing changes before the confirmation")

        vm.restore()
        advanceUntilIdle()
        assertTrue(vm.state.value.restored)
        assertTrue(vm.state.value.hasPrevious)
        assertEquals(emptyList(), graph.drinksOn("2026-11-20"))

        vm.undo()
        advanceUntilIdle()
        assertTrue(vm.state.value.undone)
        assertEquals(listOf(500), graph.drinksOn("2026-11-20"))

        vm.deleteAll()
        advanceUntilIdle()
        assertEquals(SessionState.NotSetUp, graph.session.state.value)
    }

    @Test
    fun `data that cannot be opened can be kept as a file, replaced by a backup or deleted`() = runTest {
        val backup = backupWithDrink(volume = 250)
        val noise = Random(4).nextBytes(8192)
        val dir = folder.newFolder()
        File(dir, LocalStore.DATABASE).writeBytes(noise)
        val graph = graph(dir)
        graph.session.load()
        val problem = assertIs<SessionState.Unavailable>(graph.session.state.value).problem
        assertEquals(LocalReason.Damaged, problem.reason)
        val vm = UnavailableViewModel(graph, problem)

        val kept = File(folder.newFolder(), vm.damagedName()).apply { createNewFile() }
        vm.saveFile(kept.path)
        advanceUntilIdle()
        assertTrue(vm.state.value.saved)
        assertContentEquals(noise, kept.readBytes())

        vm.check(backup.path)
        advanceUntilIdle()
        assertIs<RestoreStep.Confirm>(vm.state.value.restore)
        vm.start()
        advanceUntilIdle()
        assertEquals(listOf(250), graph.drinksOn("2026-11-19"))
        assertContentEquals(noise, File(dir, LocalStore.PREVIOUS).readBytes(), "the damaged file stays as the previous state")

        val other = folder.newFolder()
        File(other, LocalStore.DATABASE).writeBytes(noise)
        val second = graph(other)
        second.session.load()
        val delete = UnavailableViewModel(second, (second.session.state.value as SessionState.Unavailable).problem)
        delete.delete()
        advanceUntilIdle()
        assertEquals(SessionState.NotSetUp, second.session.state.value)
    }

    @Test
    fun `Today warns in standalone mode until there is a backup, and entries go into the phone's database`() = runTest {
        val graph = graph()
        graph.session.load()
        graph.session.startStandalone()
        val today = TodayViewModel(graph, SavedStateHandle())
        advanceUntilIdle()
        assertEquals(BackupDue(lastSuccess = null), today.state.value.backupDue)

        val sheet = EntryViewModel(graph, SavedStateHandle(), EntryKind.Drink, LocalDate.of(2026, 11, 20), null)
        advanceUntilIdle()
        sheet.edit { (it as DrinkDraft).copy(volume = "300") }
        sheet.save()
        advanceUntilIdle()
        assertTrue(sheet.state.value.done)
        assertEquals(listOf(300), today.state.value.day!!.drinks.map { it.volumeMl })

        val file = folder.newFile("backup.db")
        graph.backups.saveTo(file.path)
        advanceUntilIdle()
        assertNull(today.state.value.backupDue)
    }

    @Test
    fun `client mode never warns about backups`() = runTest {
        val api = FakeApi().apply { on(Endpoints.day) { McasException(Problem.Unreachable) } }
        val graph = testGraph(api, appScope(), backupStore = store)
        graph.session.load()
        val today = TodayViewModel(graph, SavedStateHandle())
        advanceUntilIdle()
        assertNull(today.state.value.backupDue)
    }
}
