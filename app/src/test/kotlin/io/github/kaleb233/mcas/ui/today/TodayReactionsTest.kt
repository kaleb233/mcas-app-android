package io.github.kaleb233.mcas.ui.today

import androidx.lifecycle.SavedStateHandle
import com.mcas.core.api.Endpoints
import com.mcas.core.api.EpisodeDto
import com.mcas.core.api.EpisodeInput
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.MainDispatcherRule
import io.github.kaleb233.mcas.MemoryPairingStore
import io.github.kaleb233.mcas.Notice
import io.github.kaleb233.mcas.ReactionFakes
import io.github.kaleb233.mcas.TestData
import io.github.kaleb233.mcas.appScope
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.create
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.local.InProcessServer
import io.github.kaleb233.mcas.syncGraph
import io.github.kaleb233.mcas.testServer
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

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

    private suspend fun TestScope.today(): Pair<AppGraph, TodayViewModel> {
        val graph = syncGraph(folder.root.resolve("unused"), phone, appScope(), MemoryPairingStore(TestData.PAIRING), { now }, reactions = fakes)
        graph.session.load()
        graph.appScope.launch { graph.notices.collect { notices += it } }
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
