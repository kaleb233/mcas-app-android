package io.github.kaleb233.mcas.ui.reaction

import androidx.lifecycle.SavedStateHandle
import com.mcas.core.api.Endpoints
import com.mcas.core.api.EpisodeDto
import com.mcas.core.api.EpisodeInput
import com.mcas.core.api.EpisodeSummaryDto
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.FakeApi
import io.github.kaleb233.mcas.MainDispatcherRule
import io.github.kaleb233.mcas.MemoryPairingStore
import io.github.kaleb233.mcas.ReactionFakes
import io.github.kaleb233.mcas.TestData
import io.github.kaleb233.mcas.appScope
import io.github.kaleb233.mcas.client.LocalReason
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.testGraph
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The window after the tap: it keeps what the person says and never makes them wait. */
@OptIn(ExperimentalCoroutinesApi::class)
class QuickReactionViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val fakes = ReactionFakes()
    private var now = TestData.NOW
    private val stored = mutableMapOf<String, EpisodeDto>()
    private val api = FakeApi().apply {
        on(Endpoints.episodes.create) { call ->
            val input = call.input as EpisodeInput
            EpisodeDto(input.id!!, input.date, input.startTime, input.endTime, input.grade, emptyList(), emptyList(), null, 1, 0, 0).also { stored[it.id] = it }
        }
        on(Endpoints.episodes.update) { call ->
            val input = call.input as EpisodeInput
            stored.getValue(call.path.getValue("id")).copy(endTime = input.endTime, grade = input.grade, rev = 2).also { stored[it.id] = it }
        }
        on(Endpoints.episodeList) { stored.values.map { EpisodeSummaryDto(it, emptyList(), emptyList(), emptyList()) } }
    }

    private suspend fun TestScope.graph(store: MemoryPairingStore = MemoryPairingStore(TestData.PAIRING)): AppGraph =
        testGraph(api, appScope(), store, clock = { now }, reactions = fakes).also { it.session.load() }

    private fun TestScope.window(graph: AppGraph, handle: SavedStateHandle = SavedStateHandle()) = QuickReactionViewModel(graph, handle).also { advanceUntilIdle() }

    private val kept get() = fakes.store.state.value

    @Test
    fun `one tap and one more for the grade, then the window is gone`() = runTest {
        val vm = window(graph())
        vm.tapped(now)
        advanceUntilIdle()
        assertEquals(kept.single(), vm.state.value.reaction)
        assertFalse(vm.state.value.wentOn)
        vm.beganEarlier(15)
        advanceUntilIdle()
        assertEquals(now - 15 * 60_000, vm.state.value.reaction?.start)
        vm.grade(2)
        advanceUntilIdle()
        assertEquals(now - 15 * 60_000, assertIs<QuickEnd.Graded>(vm.state.value.end).reaction.start)
        assertEquals(2, stored.values.single().grade)
    }

    @Test
    fun `the window never waits for the server`() = runTest {
        api.on(Endpoints.episodes.create) { awaitCancellation() }
        val vm = window(graph())
        vm.tapped(now)
        runCurrent()
        vm.grade(1)
        runCurrent()
        assertIs<QuickEnd.Graded>(vm.state.value.end)
        assertEquals(1, kept.single().grade)
        assertTrue(fakes.retry.scheduled > 0)
    }

    @Test
    fun `a severe one stays to say what matters, and a slip can be put right`() = runTest {
        val vm = window(graph())
        vm.tapped(now)
        advanceUntilIdle()
        vm.grade(4)
        advanceUntilIdle()
        assertTrue(vm.state.value.told)
        assertNull(vm.state.value.end)
        assertEquals(4, stored.values.single().grade)
        vm.gradeAgain()
        assertFalse(vm.state.value.told)
        vm.grade(3)
        advanceUntilIdle()
        assertTrue(vm.state.value.told, "discuss with a doctor")
        vm.gradeAgain()
        vm.grade(2)
        advanceUntilIdle()
        assertIs<QuickEnd.Graded>(vm.state.value.end)
        assertEquals(2, stored.values.single().grade)
    }

    @Test
    fun `a tap while a reaction goes on is about that one, or on request about another`() = runTest {
        val graph = graph()
        val first = window(graph)
        first.tapped(now)
        advanceUntilIdle()
        first.grade(2)
        advanceUntilIdle()
        val id = kept.single().id
        now += 60_000
        val slip = window(graph)
        slip.tapped(now)
        advanceUntilIdle()
        assertEquals(id to false, slip.state.value.let { it.reaction?.id to it.canBeAnother })
        assertTrue(slip.state.value.wentOn)
        now += 40 * 60_000
        val later = window(graph)
        later.tapped(now)
        advanceUntilIdle()
        assertTrue(later.state.value.canBeAnother)
        val tapped = now
        // The person takes a moment to think.
        now += 30_000
        // The button may get two quick taps.
        later.another()
        later.another()
        advanceUntilIdle()
        assertEquals(tapped to false, later.state.value.let { it.reaction?.start to it.wentOn })
        assertEquals(2, kept.size)
        val over = window(graph)
        over.open(id)
        advanceUntilIdle()
        over.over()
        advanceUntilIdle()
        assertEquals(now, assertIs<QuickEnd.Over>(over.state.value.end).reaction.end)
        assertEquals(now, stored.getValue(id).endTime)
    }

    @Test
    fun `a mistake leaves nothing, and what is gone needs no window`() = runTest {
        val graph = graph()
        val vm = window(graph)
        vm.tapped(now)
        advanceUntilIdle()
        val id = kept.single().id
        val notified = window(graph)
        notified.open(id)
        advanceUntilIdle()
        vm.mistake()
        advanceUntilIdle()
        assertEquals(QuickEnd.Closed to QuickEnd.Closed, vm.state.value.end to notified.state.value.end)
        assertEquals(emptyList(), kept)
        val late = window(graph)
        late.open(id)
        advanceUntilIdle()
        assertEquals(QuickEnd.Closed, late.state.value.end)
    }

    @Test
    fun `turned or stopped by Android, the window is about the same tap`() = runTest {
        val graph = graph()
        val handle = SavedStateHandle()
        val vm = window(graph, handle)
        vm.tapped(now)
        advanceUntilIdle()
        vm.grade(4)
        advanceUntilIdle()
        val restored = window(graph, SavedStateHandle(handle.keys().associateWith { handle.get<Any>(it) }))
        assertEquals(kept.single().id to true, restored.state.value.let { it.reaction?.id to it.told })
    }

    @Test
    fun `seen again on a locked phone it says nothing any more, only the way to help stays for a while`() = runTest {
        val graph = graph()
        suspend fun left(grade: Int, minutes: Int, locked: Boolean): QuickData {
            val vm = window(graph)
            now += 7 * 3_600_000L
            vm.tapped(now)
            advanceUntilIdle()
            vm.grade(grade)
            advanceUntilIdle()
            vm.seen(locked)
            assertEquals(true to null, vm.state.value.let { it.told to it.end }, "it was not left")
            vm.left()
            now += minutes * 60_000L
            vm.seen(locked)
            assertTrue(vm.state.value.old)
            return vm.state.value
        }
        assertEquals(true to null, left(4, 9, locked = true).let { it.told to it.end })
        assertEquals(false to QuickEnd.Closed, left(4, 11, locked = true).let { it.told to it.end })
        assertEquals(false to QuickEnd.Closed, left(3, 1, locked = true).let { it.told to it.end })
        assertEquals(true to null, left(3, 60, locked = false).let { it.told to it.end })
    }

    /** The screen went off while it showed the way to help, and much later the next tap opens the same window. */
    @Test
    fun `a new tap is not over because the window was left before`() = runTest {
        val vm = window(graph())
        vm.tapped(now)
        advanceUntilIdle()
        vm.grade(4)
        advanceUntilIdle()
        vm.left()
        now += 7 * 3_600_000L
        vm.tapped(now)
        advanceUntilIdle()
        assertFalse(vm.state.value.old)
        vm.grade(4)
        advanceUntilIdle()
        // The phone is turned, or comes back from the call.
        vm.seen(locked = true)
        assertTrue(vm.state.value.emergency)
        assertNull(vm.state.value.end)
    }

    @Test
    fun `without a journal it says so and keeps nothing`() = runTest {
        val vm = window(graph(MemoryPairingStore()))
        vm.tapped(now)
        advanceUntilIdle()
        assertTrue(vm.state.value.noJournal)
        assertEquals(emptyList(), kept)
    }

    @Test
    fun `what the phone cannot keep is said, never taken for kept`() = runTest {
        fakes.store.failure = IOException("write failed: ENOSPC (No space left on device)")
        val vm = window(graph())
        vm.tapped(now)
        advanceUntilIdle()
        assertEquals(LocalReason.StorageFull, assertIs<Problem.Local>(assertNotNull(vm.state.value.problem)).reason)
        assertNull(vm.state.value.end)
        fakes.store.failure = null
        vm.tapped(now)
        advanceUntilIdle()
        assertNull(vm.state.value.problem)
        fakes.store.failure = IOException("write failed: ENOSPC (No space left on device)")
        vm.grade(2)
        advanceUntilIdle()
        assertNotNull(vm.state.value.problem)
        assertNull(vm.state.value.end)
    }
}
