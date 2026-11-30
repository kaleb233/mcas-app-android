package io.github.kaleb233.mcas.ui.reactions

import androidx.lifecycle.SavedStateHandle
import com.mcas.core.api.EpisodeDto
import com.mcas.core.api.EpisodeInput
import com.mcas.core.api.EpisodeSummaryDto
import com.mcas.core.api.Endpoints
import com.mcas.core.api.TimelineDto
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.FakeApi
import io.github.kaleb233.mcas.MainDispatcherRule
import io.github.kaleb233.mcas.Notice
import io.github.kaleb233.mcas.TestData
import io.github.kaleb233.mcas.appScope
import io.github.kaleb233.mcas.client.Answer
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.testGraph
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ReactionViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val api = FakeApi()
    private val notices = mutableListOf<Notice>()
    private val date = LocalDate.of(2026, 11, 20)
    private val hour = 3_600_000L
    private val start = TestData.NOW - 2 * hour

    private var episode = EpisodeDto("episode-1", date.toString(), start, start + hour, 2, listOf("tomato"), emptyList(), "after lunch", 7, 0, 0)

    private fun summary(critical: Boolean = false) = EpisodeSummaryDto(episode, emptyList(), emptyList(), emptyList(), critical)

    private fun timeline(call: io.github.kaleb233.mcas.Call) = TimelineDto(
        call.query.getValue("from")!!.toLong(), call.query.getValue("to")!!.toLong(),
        emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(),
    )

    private suspend fun TestScope.graph(): AppGraph {
        val graph = testGraph(api, appScope())
        graph.session.load()
        graph.appScope.launch { graph.notices.collect { notices += it } }
        return graph
    }

    private suspend fun TestScope.open(handle: SavedStateHandle = SavedStateHandle()): ReactionViewModel {
        api.on(Endpoints.episodeList) { listOf(summary()) }
        api.on(Endpoints.timeline) { timeline(it) }
        return ReactionViewModel(graph(), handle, episode.id, date).also { advanceUntilIdle() }
    }

    @Test
    fun `the list asks for the chosen range`() = runTest {
        api.on(Endpoints.episodeList) { emptyList<EpisodeSummaryDto>() }
        val vm = ReactionsViewModel(graph(), SavedStateHandle())
        advanceUntilIdle()
        assertEquals(mapOf("from" to "2025-11-20", "to" to "2026-11-20"), api.callsTo(Endpoints.episodeList).last().query, "one year by default")
        vm.setRange(ReactionRange.Days90)
        advanceUntilIdle()
        assertEquals("2026-08-22", api.callsTo(Endpoints.episodeList).last().query["from"])
        vm.setRange(ReactionRange.All)
        advanceUntilIdle()
        assertEquals("2000-01-01", api.callsTo(Endpoints.episodeList).last().query["from"])
        assertEquals(emptyList(), vm.state.value.items)
    }

    @Test
    fun `the history runs from the chosen hours before the start until two hours after the end`() = runTest {
        val vm = open()
        val reaction = api.callsTo(Endpoints.episodeList).single().query
        assertEquals(mapOf("from" to "2026-11-19", "to" to "2026-11-21"), reaction, "a day on either side: editing may move the start")
        val first = api.callsTo(Endpoints.timeline).single().query
        assertEquals((start - 24 * hour).toString(), first["from"])
        assertEquals((start + hour + 2 * hour).toString(), first["to"])
        vm.setHours(72)
        advanceUntilIdle()
        assertEquals((start - 72 * hour).toString(), api.callsTo(Endpoints.timeline).last().query["from"])
        assertEquals(72, vm.state.value.hours)
    }

    @Test
    fun `an open reaction counts six hours, and the window never exceeds what the server answers`() {
        val open = episode.copy(endTime = null)
        assertEquals(start - 24 * hour to start + 8 * hour, ReactionViewModel.window(open, 24))
        val long = episode.copy(endTime = start + 30 * 24 * hour)
        val (from, to) = ReactionViewModel.window(long, 72)
        assertEquals(15 * 24 * hour, to - from)
    }

    @Test
    fun `marking a suspect saves the reaction with its rev, merged with changes made elsewhere`() = runTest {
        api.on(Endpoints.episodes.update) { call ->
            val input = call.input as EpisodeInput
            Answer(episode.copy(suspectedFoodIds = input.suspectedFoodIds, comment = "changed on the web", rev = 9), listOf("comment"))
        }
        val vm = open()
        vm.toggleFood("rice")
        advanceUntilIdle()

        val call = api.callsTo(Endpoints.episodes.update).single()
        val input = call.input as EpisodeInput
        assertEquals(mapOf("id" to "episode-1"), call.path)
        assertEquals(7L, input.baseRev)
        assertEquals(listOf("tomato", "rice"), input.suspectedFoodIds)
        assertEquals("after lunch", input.comment, "the other fields as loaded; the server keeps newer ones")
        assertEquals(TestData.NOW, call.editedAt)
        val state = vm.state.value
        assertEquals(9L, state.summary?.episode?.rev)
        assertNull(state.pending)
        assertEquals(listOf<Notice>(Notice.Saved(listOf("comment"))), notices, "only a change made elsewhere is worth a message")

        vm.toggleFood("tomato")
        advanceUntilIdle()
        val second = api.callsTo(Endpoints.episodes.update).last().input as EpisodeInput
        assertEquals(9L, second.baseRev, "the next change builds on the saved one")
        assertEquals(listOf("rice"), second.suspectedFoodIds)
    }

    @Test
    fun `after a lost answer only the same change goes out again, also after the app was stopped`() = runTest {
        val outcomes = ArrayDeque<Any>(listOf(McasException(Problem.Timeout(outcomeUnknown = true))))
        api.on(Endpoints.episodes.update) { call ->
            outcomes.removeFirstOrNull() ?: episode.copy(suspectedTagIds = (call.input as EpisodeInput).suspectedTagIds, rev = 8)
        }
        val handle = SavedStateHandle()
        val vm = open(handle)
        vm.toggleTag("stress")
        advanceUntilIdle()
        assertTrue(vm.state.value.unknown)
        assertEquals(Suspects(listOf("tomato"), listOf("stress")), vm.state.value.suspects, "shows what is being sent")
        vm.toggleFood("rice")
        assertEquals(1, api.callsTo(Endpoints.episodes.update).size, "locked while the outcome is unknown")

        val restored = open(SavedStateHandle(handle.keys().associateWith { handle.get<Any>(it) }))
        assertTrue(restored.state.value.unknown)
        assertEquals(Suspects(listOf("tomato"), listOf("stress")), restored.state.value.suspects)
        restored.sendAgain()
        advanceUntilIdle()
        val (first, second) = api.callsTo(Endpoints.episodes.update).map { it.input as EpisodeInput }
        assertEquals(first, second)
        assertFalse(restored.state.value.unknown)
        assertEquals(listOf("stress"), restored.state.value.summary?.episode?.suspectedTagIds)
    }

    @Test
    fun `a refused change shows why and the stored suspects again`() = runTest {
        api.on(Endpoints.episodes.update) { McasException(Problem.Server(400, "validation", "suspectedFoodIds")) }
        val vm = open()
        vm.toggleFood("rice")
        advanceUntilIdle()
        assertEquals(Problem.Server(400, "validation", "suspectedFoodIds"), vm.state.value.saveProblem)
        assertEquals(Suspects(listOf("tomato"), emptyList()), vm.state.value.suspects)
        assertFalse(vm.state.value.locked)
    }

    @Test
    fun `a reaction deleted elsewhere is gone`() = runTest {
        api.on(Endpoints.episodes.update) { McasException(Problem.Server(409, "deleted")) }
        val vm = open()
        vm.toggleFood("rice")
        advanceUntilIdle()
        assertTrue(vm.state.value.gone)
        assertEquals(listOf<Notice>(Notice.GoneMeanwhile), notices)

        api.on(Endpoints.episodeList) { emptyList<EpisodeSummaryDto>() }
        val reloaded = ReactionViewModel(graph(), SavedStateHandle(), episode.id, date)
        advanceUntilIdle()
        assertTrue(reloaded.state.value.gone)
    }
}
