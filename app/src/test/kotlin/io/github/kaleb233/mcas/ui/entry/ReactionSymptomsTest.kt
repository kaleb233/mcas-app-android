package io.github.kaleb233.mcas.ui.entry

import androidx.lifecycle.SavedStateHandle
import com.mcas.core.Ids
import com.mcas.core.api.Endpoints
import com.mcas.core.api.EpisodeInput
import com.mcas.core.api.SymptomEntryInput
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.MainDispatcherRule
import io.github.kaleb233.mcas.MemoryPairingStore
import io.github.kaleb233.mcas.ReactionFakes
import io.github.kaleb233.mcas.TestData
import io.github.kaleb233.mcas.appScope
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.create
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.local.InProcessServer
import io.github.kaleb233.mcas.syncGraph
import io.github.kaleb233.mcas.testServer
import io.github.kaleb233.mcas.ui.EntryKind
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What came with a reaction: its symptoms, with the reaction and its start filled in and the frequent ones first. */
@OptIn(ExperimentalCoroutinesApi::class)
class ReactionSymptomsTest {
    @get:Rule
    val main = MainDispatcherRule()

    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var server: InProcessServer
    private lateinit var phone: InProcessServer.DeviceApi
    private val fakes = ReactionFakes()
    private var now = TestData.NOW
    private val today = LocalDate.of(2026, 11, 20)
    private val flush = Ids.symptomId("flush")
    private val itching = Ids.symptomId("itching")

    @Before
    fun start() {
        server = testServer(folder.newFolder("server")) { now }
        phone = server.api()
    }

    @After
    fun stop() = server.close()

    private suspend fun TestScope.graph(): AppGraph =
        syncGraph(folder.root.resolve("unused"), phone, appScope(), MemoryPairingStore(TestData.PAIRING), { now }, reactions = fakes).also { it.session.load() }

    private fun TestScope.sheet(graph: AppGraph, reaction: String? = null, handle: SavedStateHandle = SavedStateHandle()) =
        EntryViewModel(graph, handle, EntryKind.Symptom, today, null, reaction).also { advanceUntilIdle() }

    private fun minutes(count: Int) = count * 60_000L

    @Test
    fun `the reaction and its start are filled in, and everything picked belongs to it`() = runTest {
        val graph = graph()
        val begun = assertNotNull(graph.reactions.begin())
        graph.reactions.grade(begun.id, 2)
        now += minutes(35)
        val vm = sheet(graph, begun.id)
        val draft = assertIs<SymptomDraft>(vm.state.value.draft)
        assertEquals(begun.id to begun.start, draft.episodeId to draft.time.timestamp(TestData.ZONE))
        assertTrue(vm.state.value.forReaction)
        vm.edit { (it as SymptomDraft).copy(picked = mapOf(flush to 2, itching to 1)) }
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.state.value.done)
        val symptoms = server.web.get(Endpoints.day, mapOf("date" to "2026-11-20")).symptoms
        assertEquals(mapOf(flush to 2, itching to 1), symptoms.associate { it.symptomDefId to it.severity })
        assertTrue(symptoms.all { it.episodeId == begun.id && it.timestamp == begun.start })
    }

    @Test
    fun `one that still waits goes into the journal first`() = runTest {
        val graph = graph()
        phone.down = Problem.Unreachable
        val begun = assertNotNull(graph.reactions.begin())
        graph.reactions.grade(begun.id, 1)
        phone.down = null
        val vm = sheet(graph, begun.id)
        assertEquals(begun.id, assertIs<SymptomDraft>(vm.state.value.draft).episodeId)
        assertEquals(begun.id, server.web.get(Endpoints.episodeList).single().episode.id)
    }

    @Test
    fun `without its reaction the sheet is the usual one`() = runTest {
        val graph = graph()
        val vm = sheet(graph, "gone")
        assertNull(assertIs<SymptomDraft>(vm.state.value.draft).episodeId)
        assertFalse(vm.state.value.forReaction)
        val restored = sheet(graph)
        assertNotNull(restored.state.value.draft)
    }

    @Test
    fun `symptoms of several reactions come first, the most frequent at the front`() = runTest {
        val dyspnea = Ids.symptomId("dyspnea")
        for ((ago, symptoms) in listOf(100 to listOf(dyspnea), 40 to listOf(flush, dyspnea), 20 to listOf(itching, flush), 3 to listOf(flush, itching))) {
            val at = now - ago * minutes(24 * 60)
            val date = today.minusDays(ago.toLong()).toString()
            val episode = server.web.create(Endpoints.episodes, EpisodeInput(date, at, at + minutes(60), grade = 1)).id
            for (symptom in symptoms) server.web.create(Endpoints.symptomEntries, SymptomEntryInput(date, at, symptomDefId = symptom, severity = 1, episodeId = episode))
        }
        val graph = graph()
        assertEquals(listOf(flush, itching), sheet(graph).state.value.often, "once is not often, and what is longer ago than three months does not count")
        // Without an answer to that the sheet opens all the same.
        phone.before = { if (it == Endpoints.episodeList) throw McasException(Problem.ConnectionLost) }
        val vm = sheet(graph)
        assertEquals(emptyList(), vm.state.value.often)
        assertNotNull(vm.state.value.draft)
        assertNull(vm.state.value.loadProblem)
    }
}
