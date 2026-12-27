package io.github.kaleb233.mcas.ui.today

import androidx.lifecycle.SavedStateHandle
import com.mcas.core.Ids
import com.mcas.core.api.Endpoints
import com.mcas.core.api.EpisodeDto
import com.mcas.core.api.EpisodeInput
import com.mcas.core.api.SymptomEntryInput
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.MainDispatcherRule
import io.github.kaleb233.mcas.MemoryPairingStore
import io.github.kaleb233.mcas.Notice
import io.github.kaleb233.mcas.ReactionFakes
import io.github.kaleb233.mcas.TestData
import io.github.kaleb233.mcas.appScope
import io.github.kaleb233.mcas.client.LocalReason
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.create
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.data.RowSave
import io.github.kaleb233.mcas.data.reaction.Kept
import io.github.kaleb233.mcas.data.reaction.QuickReaction
import io.github.kaleb233.mcas.local.InProcessServer
import io.github.kaleb233.mcas.syncGraph
import io.github.kaleb233.mcas.testServer
import io.github.kaleb233.mcas.ui.EntryKind
import io.github.kaleb233.mcas.ui.entry.EntryTime
import io.github.kaleb233.mcas.ui.entry.EntryViewModel
import io.github.kaleb233.mcas.ui.entry.ReactionDraft
import java.io.IOException
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Reactions that are open are the first thing on Today: those of the tap and those begun elsewhere. */
@OptIn(ExperimentalCoroutinesApi::class)
class TodayReactionsTest {
    @get:Rule
    val main = MainDispatcherRule()

    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var server: InProcessServer
    private lateinit var phone: InProcessServer.DeviceApi
    private val fakes = ReactionFakes()
    private var now = TestData.NOW
    private val notices = mutableListOf<Notice>()

    @Before
    fun start() {
        server = testServer(folder.newFolder("server")) { now }
        phone = server.api()
    }

    @After
    fun stop() = server.close()

    private suspend fun TestScope.today(scope: CoroutineScope = appScope()): Pair<AppGraph, TodayViewModel> {
        val graph = syncGraph(folder.root.resolve("unused"), phone, scope, MemoryPairingStore(TestData.PAIRING), { now }, reactions = fakes)
        graph.followMode()
        graph.session.load()
        graph.appScope.launch { graph.notices.collect { notices += it } }
        // As soon as the app is visible.
        graph.lookAtReactions()
        return graph to TodayViewModel(graph, SavedStateHandle()).also { advanceUntilIdle() }
    }

    private suspend fun McasApi.episodes(): List<EpisodeDto> = get(Endpoints.episodeList).map { it.episode }

    private fun minutes(count: Int) = count * 60_000L

    @Test
    fun `one that goes on is there until it is over, wherever it was begun`() = runTest {
        val web = server.web.create(Endpoints.episodes, EpisodeInput("2026-11-20", now - minutes(45), grade = 2))
        server.web.create(Endpoints.episodes, EpisodeInput("2026-11-19", now - minutes(30 * 60), grade = 2))
        val (graph, vm) = today()
        val shown = vm.state.value.reactions.single()
        assertEquals(web.id to 2, shown.id to shown.grade)
        assertEquals(emptyMap(), fakes.notifier.shown, "no notification for what was begun elsewhere")
        now += minutes(5)
        vm.overReaction(shown)
        advanceUntilIdle()
        assertEquals(emptyList(), vm.state.value.reactions)
        assertEquals(now, server.web.episodes().single { it.id == web.id }.endTime)
        assertIs<Notice.Saved>(notices.last())
        graph.session.connection?.close()
    }

    @Test
    fun `a tap is asked about here as well, also on the days after it`() = runTest {
        val (graph, vm) = today()
        val begun = assertNotNull(graph.reactions.begin())
        advanceUntilIdle()
        assertEquals(begun, vm.state.value.reactions.single())
        now += minutes(48 * 60)
        vm.shown()
        advanceUntilIdle()
        assertEquals(LocalDate.of(2026, 11, 22), vm.state.value.today)
        vm.gradeReaction(vm.state.value.reactions.single(), 3)
        advanceUntilIdle()
        assertEquals(emptyList(), vm.state.value.reactions, "two days later nobody asks whether it is over")
        assertEquals(begun.start to 3, server.web.episodes().single().let { it.startTime to it.grade })
        val slip = assertNotNull(graph.reactions.begin())
        vm.discardReaction(slip)
        advanceUntilIdle()
        assertEquals(emptyList(), vm.state.value.reactions)
        graph.session.connection?.close()
    }

    @Test
    fun `the card stays when midnight passes, and is there on the next day`() = runTest {
        now = LocalDateTime.of(2026, 11, 20, 23, 50).atZone(TestData.ZONE).toInstant().toEpochMilli()
        val (graph, vm) = today()
        assertNotNull(graph.reactions.begin())
        now += minutes(20)
        advanceUntilIdle()
        vm.gradeReaction(vm.state.value.reactions.single(), 2)
        advanceUntilIdle()
        assertEquals(LocalDate.of(2026, 11, 20) to true, vm.state.value.let { it.date to it.followsToday })
        vm.shown()
        advanceUntilIdle()
        assertEquals(LocalDate.of(2026, 11, 21) to true, vm.state.value.let { it.date to it.followsToday })
        assertEquals(1, vm.state.value.reactions.size)
        vm.previousDay()
        advanceUntilIdle()
        assertFalse(vm.state.value.followsToday)
        vm.shown()
        advanceUntilIdle()
        assertEquals(LocalDate.of(2026, 11, 20), vm.state.value.date, "a day the person went to stays")
        graph.session.connection?.close()
    }

    @Test
    fun `an end entered in the app's own sheet is known everywhere, whatever day this page shows`() = runTest {
        val (graph, vm) = today()
        val begun = assertNotNull(graph.reactions.begin())
        graph.reactions.grade(begun.id, 2)
        vm.previousDay()
        advanceUntilIdle()
        now += minutes(30)
        val sheet = EntryViewModel(graph, SavedStateHandle(), EntryKind.Reaction, LocalDate.of(2026, 11, 20), begun.id).also { advanceUntilIdle() }
        sheet.edit { (it as ReactionDraft).copy(end = EntryTime.of(now, TestData.ZONE)) }
        sheet.save()
        advanceUntilIdle()
        assertEquals(emptyList<Any>() to emptyMap<String, Any>(), fakes.store.state.value to fakes.notifier.shown)
        graph.session.connection?.close()
    }

    @Test
    fun `airways and circulation are a matter for a doctor with any grade`() = runTest {
        val at = now - minutes(30)
        val episode = server.web.create(Endpoints.episodes, EpisodeInput("2026-11-20", at, grade = 1))
        server.web.create(Endpoints.symptomEntries, SymptomEntryInput("2026-11-20", at, symptomDefId = Ids.symptomId("dyspnea"), severity = 3, episodeId = episode.id))
        val (graph, vm) = today()
        assertEquals(1 to true, vm.state.value.reactions.single().let { it.grade to it.critical })
        graph.session.connection?.close()
    }

    @Test
    fun `the notification stays when the page was loading while the grade was saved`() = runTest {
        val graph = syncGraph(folder.root.resolve("unused"), phone, appScope(), MemoryPairingStore(TestData.PAIRING), { now }, reactions = fakes)
        graph.followMode()
        val begun = QuickReaction(now, now, "2026-11-20", row = RowSave("main", createdAt = now))
        fakes.store.update { listOf(begun) }
        val answer = CompletableDeferred<Unit>()
        phone.after = {
            if (it == Endpoints.episodeList) {
                phone.after = {}
                answer.await()
            }
        }
        graph.session.load()
        graph.appScope.launch { graph.lookAtReactions() }
        val vm = TodayViewModel(graph, SavedStateHandle()).also { advanceUntilIdle() }
        // The server has read its list, the answer is on the way. The person says the grade in the window.
        val kept = async { graph.reactions.grade(begun.id, 2) }
        runCurrent()
        answer.complete(Unit)
        assertEquals(Kept.Saved, kept.await())
        advanceUntilIdle()
        assertEquals(setOf(begun.id), fakes.notifier.shown.keys)
        assertEquals(listOf(begun.id to 2), vm.state.value.reactions.map { it.id to it.grade })
        graph.session.connection?.close()
    }

    /** Android stops the app in the background, and opens it the next day as it was. */
    @Test
    fun `the page is about today again the next morning, with the reaction on it`() = runTest {
        val handle = SavedStateHandle()
        val (graph) = today()
        val evening = TodayViewModel(graph, handle).also { advanceUntilIdle() }
        evening.previousDay()
        evening.nextDay()
        advanceUntilIdle()
        now += minutes(15 * 60)
        graph.reactions.grade(assertNotNull(graph.reactions.begin()).id, 2)
        now += minutes(9 * 60)
        fun restored(from: SavedStateHandle) = SavedStateHandle(from.keys().associateWith { from.get<Any>(it) })
        val next = restored(handle)
        val morning = TodayViewModel(graph, next).also { advanceUntilIdle() }
        assertEquals(LocalDate.of(2026, 11, 21) to true, morning.state.value.let { it.date to it.followsToday })
        assertEquals(1, morning.state.value.reactions.size)
        // A day the person went to is there again.
        morning.previousDay()
        val chosen = TodayViewModel(graph, restored(next)).also { advanceUntilIdle() }
        assertEquals(LocalDate.of(2026, 11, 20) to false, chosen.state.value.let { it.date to it.followsToday })
        graph.session.connection?.close()
    }

    /** Android has started it for the tile, a job or the reminder: only what the person has tapped or said goes out. */
    @Test
    fun `as long as nobody looks at the app, it asks the server for nothing`() = runTest {
        val graph = syncGraph(folder.root.resolve("unused"), phone, appScope(), MemoryPairingStore(TestData.PAIRING), { now }, reactions = fakes)
        graph.followMode()
        graph.session.load()
        advanceUntilIdle()
        assertEquals(emptyList(), phone.calls.filter { it == Endpoints.episodeList })
        graph.reactions.say(assertNotNull(graph.reactions.begin()).id, 2)
        assertTrue(graph.deliver())
        assertEquals(1, server.web.episodes().size)
        assertEquals(emptyList(), phone.calls.filter { it == Endpoints.episodeList })
        graph.session.connection?.close()
    }

    /** The mode is changed while a request is on its way: its answer never comes, but what follows the journal goes on. */
    @Test
    fun `a request that is cut off does not end the looking`() = runTest {
        val (graph, vm) = today()
        phone.before = { throw CancellationException("the client was closed") }
        assertFalse(graph.lookAtReactions())
        graph.notify(Notice.Look)
        advanceUntilIdle()
        phone.before = {}
        val web = server.web.create(Endpoints.episodes, EpisodeInput("2026-11-20", now, grade = 2))
        graph.notify(Notice.Look)
        advanceUntilIdle()
        assertEquals(listOf(web.id), vm.state.value.reactions.map { it.id })
        graph.session.connection?.close()
    }

    /** In the app nothing catches what this scope does not: it would stop. */
    @Test
    fun `a full storage is said and does not stop the app`() = runTest {
        val uncaught = mutableListOf<Throwable>()
        val (graph, vm) = today(CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob() + CoroutineExceptionHandler { _, e -> uncaught += e }))
        val begun = assertNotNull(graph.reactions.begin())
        advanceUntilIdle()
        fakes.store.failure = IOException("write failed: ENOSPC (No space left on device)")
        for (act in listOf<() -> Unit>({ vm.gradeReaction(begun, 2) }, { vm.overReaction(begun) }, { vm.discardReaction(begun) })) {
            notices.clear()
            act()
            advanceUntilIdle()
            assertEquals(LocalReason.StorageFull, assertIs<Problem.Local>(assertIs<Notice.Failed>(notices.single()).problem).reason)
        }
        vm.refresh()
        server.web.create(Endpoints.episodes, EpisodeInput("2026-11-20", now - minutes(5), grade = 1))
        assertFalse(graph.lookAtReactions())
        graph.pairAgain()
        advanceUntilIdle()
        assertEquals(emptyList(), uncaught)
    }

    @Test
    fun `what the journal does not have yet stays, with the reason if it refuses`() = runTest {
        val (graph, vm) = today()
        val begun = assertNotNull(graph.reactions.begin())
        advanceUntilIdle()
        phone.down = Problem.Unreachable
        vm.gradeReaction(begun, 2)
        advanceUntilIdle()
        assertTrue(vm.state.value.reactions.single().waits)
        now += minutes(20)
        vm.overReaction(vm.state.value.reactions.single())
        advanceUntilIdle()
        assertEquals(now, vm.state.value.reactions.single().end, "over, but still to be saved")
        phone.down = null
        phone.before = { if (it == Endpoints.episodes.create) throw McasException(Problem.Server(400, "validation", "no")) }
        assertTrue(graph.deliver())
        advanceUntilIdle()
        assertIs<Problem.Server>(vm.state.value.reactionProblems[begun.id])
        phone.before = {}
        assertTrue(graph.deliver())
        advanceUntilIdle()
        assertEquals(emptyList<Any>() to emptyMap<String, Problem?>(), vm.state.value.let { it.reactions to it.reactionProblems })
        assertEquals(now, server.web.episodes().single().endTime)
        graph.session.connection?.close()
    }
}
