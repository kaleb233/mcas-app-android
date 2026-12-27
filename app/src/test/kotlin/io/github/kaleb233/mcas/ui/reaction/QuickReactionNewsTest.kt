package io.github.kaleb233.mcas.ui.reaction

import androidx.lifecycle.SavedStateHandle
import com.mcas.core.api.Endpoints
import com.mcas.core.api.EpisodeDto
import com.mcas.core.api.EpisodeInput
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.MainDispatcherRule
import io.github.kaleb233.mcas.MemoryPairingStore
import io.github.kaleb233.mcas.ReactionFakes
import io.github.kaleb233.mcas.TestData
import io.github.kaleb233.mcas.appScope
import io.github.kaleb233.mcas.client.LiveEvent
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.create
import io.github.kaleb233.mcas.client.delete
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.client.update
import io.github.kaleb233.mcas.data.reaction.QuickReaction
import io.github.kaleb233.mcas.local.InProcessServer
import io.github.kaleb233.mcas.standaloneGraph
import io.github.kaleb233.mcas.syncGraph
import io.github.kaleb233.mcas.testServer
import io.github.kaleb233.mcas.ui.EntryKind
import io.github.kaleb233.mcas.ui.entry.EntryTime
import io.github.kaleb233.mcas.ui.entry.EntryViewModel
import io.github.kaleb233.mcas.ui.entry.ReactionDraft
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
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

/** While the window asks, the phone hears that the reaction the tap was taken for was over by then, or that another one was going on. */
@OptIn(ExperimentalCoroutinesApi::class)
class QuickReactionNewsTest {
    @get:Rule
    val main = MainDispatcherRule()

    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var server: InProcessServer
    private lateinit var phone: InProcessServer.DeviceApi
    private val fakes = ReactionFakes()
    private var now = TestData.NOW

    @Before
    fun start() {
        server = testServer(folder.newFolder("server")) { now }
        phone = server.api()
    }

    @After
    fun stop() = server.close()

    private fun minutes(count: Int) = count * 60_000L

    private suspend fun McasApi.episodes(): List<EpisodeDto> = get(Endpoints.episodeList).map { it.episode }.sortedBy { it.startTime }

    private suspend fun endOnTheWeb() = server.web.episodes().last().let {
        server.web.update(Endpoints.episodes, it.id, EpisodeInput(it.date, it.startTime, now, it.grade, baseRev = it.rev), now)
    }

    private suspend fun TestScope.client(): AppGraph = syncGraph(folder.root.resolve("unused"), phone, appScope(), MemoryPairingStore(TestData.PAIRING), { now }, reactions = fakes).also {
        it.followMode()
        it.session.load()
        advanceUntilIdle()
    }

    private fun TestScope.window(graph: AppGraph) = QuickReactionViewModel(graph, SavedStateHandle()).also { runCurrent() }

    private suspend fun AppGraph.first(): QuickReaction = assertNotNull(reactions.begin()).also { reactions.grade(it.id, 2) }

    /** Taps 80 minutes after the first one began, and says grade 4 before the server has answered. */
    private suspend fun TestScope.emergency(meanwhile: suspend () -> Unit): List<EpisodeDto> {
        val graph = client()
        val first = graph.first()
        now += minutes(20)
        meanwhile()
        now += minutes(60)
        val answer = CompletableDeferred<Unit>()
        phone.before = { if (it == Endpoints.episodeList) answer.await() }
        val vm = window(graph)
        vm.tapped(now)
        runCurrent()
        assertEquals(first.id to true, vm.state.value.let { it.reaction?.id to it.wentOn })
        vm.grade(4)
        runCurrent()
        assertTrue(vm.state.value.told, "it does not wait for the server")
        answer.complete(Unit)
        advanceUntilIdle()
        val state = vm.state.value
        assertTrue(state.told)
        assertNull(state.end, "the window with 112 never closes by itself")
        assertEquals(now to 4, state.reaction?.let { it.start to it.grade })
        // A slip is put right in the new one.
        vm.gradeAgain()
        vm.grade(3)
        advanceUntilIdle()
        graph.session.connection?.close()
        return server.web.episodes()
    }

    @Test
    fun `with 112 it stays when the one before was over`() = runTest {
        val (before, after) = emergency { endOnTheWeb() }
        assertEquals(Triple(TestData.NOW, TestData.NOW + minutes(20), 2), Triple(before.startTime, before.endTime, before.grade))
        assertEquals(Triple(now, null, 3), Triple(after.startTime, after.endTime, after.grade))
    }

    @Test
    fun `with 112 it stays when the one before was deleted`() = runTest {
        val journal = emergency { server.web.episodes().single().let { server.web.delete(Endpoints.episodes, it.id, it.rev, now) } }
        assertEquals(now to 3, journal.single().let { it.startTime to it.grade })
    }

    @Test
    fun `while it asks, it goes on to ask about the tap`() = runTest {
        val graph = client()
        val first = graph.first()
        now += minutes(20)
        endOnTheWeb()
        now += minutes(60)
        val vm = window(graph)
        vm.tapped(now)
        advanceUntilIdle()
        val state = vm.state.value
        assertNull(state.end)
        assertEquals(Triple(now, null, false), state.reaction?.let { Triple(it.start, it.grade, state.wentOn) })
        assertFalse(state.old, "nothing from before")
        vm.beganEarlier(15)
        vm.grade(1)
        advanceUntilIdle()
        assertEquals(listOf(first.start to 2, now - minutes(15) to 1), server.web.episodes().map { it.startTime to it.grade })
        graph.session.connection?.close()
    }

    private suspend fun beginOnTheWeb(grade: Int) = server.web.create(Endpoints.episodes, EpisodeInput("2026-11-20", now, grade = grade))

    /** One begun here is over in the web app, and the next one has begun there: the tap is taken for the first, but it is about the second. */
    @Test
    fun `it goes on to ask about one that began in the web app meanwhile`() = runTest {
        val graph = client()
        val first = graph.first()
        now += minutes(20)
        val end = now
        endOnTheWeb()
        now += minutes(40)
        val second = beginOnTheWeb(1)
        now += minutes(20)
        val vm = window(graph)
        vm.tapped(now)
        advanceUntilIdle()
        assertEquals(Triple(second.id, 1, true), vm.state.value.let { Triple(it.reaction?.id, it.reaction?.grade, it.wentOn) })
        assertTrue(vm.state.value.old, "nothing for a locked phone")
        vm.grade(3)
        advanceUntilIdle()
        now += minutes(30)
        vm.over()
        advanceUntilIdle()
        assertEquals(
            listOf(Triple(first.start, end, 2), Triple(second.startTime, now, 3)),
            server.web.episodes().map { Triple(it.startTime, it.endTime, it.grade) },
        )
        assertEquals(emptyList(), fakes.store.state.value)
        graph.session.connection?.close()
    }

    /** The phone knew of none, so the tap began one. */
    @Test
    fun `a new one becomes the one that was going on, unless the person means another`() = runTest {
        val graph = client()
        val web = beginOnTheWeb(1)
        now += minutes(30)
        val tapped = now
        val vm = window(graph)
        vm.tapped(now)
        runCurrent()
        assertEquals(now to false, vm.state.value.let { it.reaction?.start to it.wentOn })
        assertEquals(1, fakes.notifier.shown.size)
        // The app looks as soon as it is visible.
        graph.lookAtReactions()
        advanceUntilIdle()
        assertEquals(web.id to true, vm.state.value.let { it.reaction?.id to it.canBeAnother })
        assertEquals(0, fakes.notifier.shown.size)
        vm.grade(2)
        advanceUntilIdle()
        assertEquals(listOf(web.startTime to 2), server.web.episodes().map { it.startTime to it.grade })

        now += minutes(20)
        val again = window(graph)
        again.tapped(now)
        advanceUntilIdle()
        again.another()
        graph.lookAtReactions()
        advanceUntilIdle()
        assertEquals(now to false, again.state.value.let { it.reaction?.start to it.wentOn })
        again.grade(3)
        advanceUntilIdle()
        assertEquals(listOf(web.startTime to 2, tapped + minutes(20) to 3), server.web.episodes().map { it.startTime to it.grade })
        graph.session.connection?.close()
    }

    @Test
    fun `what the person has said about a new one stays with it`() = runTest {
        val graph = client()
        val web = beginOnTheWeb(1)
        now += minutes(30)
        for (say in listOf<(QuickReactionViewModel) -> Unit>({ it.beganEarlier(15) }, { it.left() })) {
            now += minutes(1)
            val vm = window(graph)
            vm.tapped(now)
            runCurrent()
            say(vm)
            runCurrent()
            graph.lookAtReactions()
            advanceUntilIdle()
            assertEquals(setOf(web.startTime, now), fakes.store.state.value.map { it.tappedAt }.toSet())
            val reaction = assertNotNull(vm.state.value.reaction)
            assertEquals(now, reaction.tappedAt, "they have said when it began, or do not see what the window makes of it")
            // The next round knows nothing of either.
            graph.reactions.discard(reaction.id)
            graph.reactions.deleted(web.id)
        }
        graph.session.connection?.close()
    }

    @Test
    fun `with sync, a new one becomes the one that was going on as well`() = runTest {
        val graph = syncGraph(folder.newFolder("phone"), phone, appScope(), MemoryPairingStore(TestData.PAIRING.copy(sync = true)), { now }, reactions = fakes)
        graph.followMode()
        graph.session.load()
        graph.session.fetch()
        advanceTimeBy(5_000)
        val connection = assertNotNull(graph.session.connection)
        val web = beginOnTheWeb(1)
        now += minutes(30)
        val vm = window(graph)
        vm.tapped(now)
        runCurrent()
        assertEquals(now, vm.state.value.reaction?.start)
        connection.start()
        advanceTimeBy(5_000)
        assertEquals(web.id, vm.state.value.reaction?.id)
        vm.grade(3)
        advanceTimeBy(5_000)
        assertEquals(listOf(Triple(web.startTime, null, 3)), server.web.episodes().map { Triple(it.startTime, it.endTime, it.grade) })
        connection.close()
    }

    @Test
    fun `left with 112 on the screen, it tells a locked phone no more when the tap gets its own reaction`() = runTest {
        val graph = client()
        graph.first()
        now += minutes(20)
        endOnTheWeb()
        now += minutes(60)
        phone.down = Problem.Unreachable
        val vm = window(graph)
        vm.tapped(now)
        advanceUntilIdle()
        vm.grade(4)
        advanceUntilIdle()
        vm.left()
        phone.down = null
        graph.lookAtReactions()
        advanceUntilIdle()
        assertEquals(now, vm.state.value.reaction?.start)
        now += minutes(5)
        vm.seen(locked = true)
        assertTrue(vm.state.value.emergency && vm.state.value.old)
        graph.session.connection?.close()
    }

    /** Whoever deletes a reaction means all they have tapped and said about it, whether the server can be reached or not. */
    @Test
    fun `deleted in its sheet, it does not come back with the last tap`() = runTest {
        val graph = syncGraph(folder.newFolder("phone"), phone, appScope(), MemoryPairingStore(TestData.PAIRING.copy(sync = true)), { now }, reactions = fakes)
        graph.followMode()
        graph.session.load()
        graph.session.fetch()
        advanceTimeBy(5_000)
        val first = graph.first()
        assertNotNull(graph.sync).engine.now().join()
        phone.down = Problem.Unreachable
        now += minutes(30)
        graph.reactions.begin()
        graph.reactions.grade(first.id, 3)
        assertEquals(1, fakes.store.state.value.single().again.size)
        val sheet = EntryViewModel(graph, SavedStateHandle(), EntryKind.Reaction, LocalDate.of(2026, 11, 20), first.id)
        advanceTimeBy(2_000)
        sheet.delete()
        sheet.delete()
        advanceTimeBy(5_000)
        assertTrue(sheet.state.value.done)
        assertEquals(emptyList(), fakes.store.state.value)
        assertEquals(emptyList(), assertNotNull(graph.session.connection).api.episodes())
        assertEquals(emptyMap(), fakes.notifier.shown)
        graph.session.connection?.close()
    }

    @Test
    fun `opened from the notification, it closes when that reaction is over`() = runTest {
        val graph = client()
        val connection = assertNotNull(graph.session.connection)
        val first = graph.first()
        val vm = window(graph)
        vm.open(first.id)
        connection.start()
        runCurrent()
        phone.live.emit(LiveEvent.Ready(server.web.episodes().single().rev))
        advanceTimeBy(1_000)
        assertNull(vm.state.value.end)
        now += minutes(20)
        endOnTheWeb()
        phone.live.emit(LiveEvent.Ready(server.web.episodes().single().rev))
        advanceTimeBy(1_000)
        assertEquals(QuickEnd.Closed, vm.state.value.end)
        assertEquals(emptyMap(), fakes.notifier.shown)
        connection.close()
    }

    /** With the phone's own journal in step with the server; the end comes with the sync that the open window starts. */
    @Test
    fun `with sync as well`() = runTest {
        val graph = syncGraph(folder.newFolder("phone"), phone, appScope(), MemoryPairingStore(TestData.PAIRING.copy(sync = true)), { now }, reactions = fakes)
        graph.followMode()
        graph.session.load()
        graph.session.fetch()
        advanceTimeBy(5_000)
        val connection = assertNotNull(graph.session.connection)
        connection.start()
        advanceTimeBy(3_000)
        graph.first()
        advanceTimeBy(5_000)
        connection.stop()
        advanceTimeBy(3_000)
        now += minutes(20)
        endOnTheWeb()
        now += minutes(60)
        val vm = window(graph)
        vm.tapped(now)
        connection.start()
        advanceTimeBy(5_000)
        assertNull(vm.state.value.end)
        assertEquals(now, vm.state.value.reaction?.start)
        vm.grade(4)
        advanceTimeBy(5_000)
        assertNull(vm.state.value.end)
        assertEquals(listOf(2, 4), server.web.episodes().map { it.grade })
        assertEquals(now, server.web.episodes().last().startTime)
        connection.close()
    }

    /** Without any server: the end was entered in the app's own sheet. */
    @Test
    fun `standalone as well`() = runTest {
        val graph = standaloneGraph(folder.root.resolve("alone"), appScope(), { now }, reactions = fakes)
        graph.followMode()
        graph.session.load()
        graph.session.startStandalone()
        advanceUntilIdle()
        val first = graph.first()
        now += minutes(20)
        val sheet = EntryViewModel(graph, SavedStateHandle(), EntryKind.Reaction, LocalDate.of(2026, 11, 20), first.id).also { advanceUntilIdle() }
        sheet.edit { (it as ReactionDraft).copy(end = EntryTime.of(now, TestData.ZONE)) }
        sheet.save()
        advanceUntilIdle()
        assertEquals(emptyMap(), fakes.notifier.shown, "the notification does not ask any more")
        now += minutes(60)
        val vm = window(graph)
        vm.tapped(now)
        advanceUntilIdle()
        assertFalse(vm.state.value.wentOn)
        vm.grade(4)
        advanceUntilIdle()
        assertNull(vm.state.value.end)
        assertEquals(listOf(TestData.NOW + minutes(20), null), assertNotNull(graph.session.connection).api.episodes().map { it.endTime })
    }
}
