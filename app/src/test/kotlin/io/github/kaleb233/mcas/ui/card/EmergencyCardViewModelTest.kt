package io.github.kaleb233.mcas.ui.card

import com.mcas.core.api.Endpoints
import com.mcas.core.api.ProfileDto
import com.mcas.core.api.ProfileIntoleranceDto
import com.mcas.core.api.ScheduleDto
import io.github.kaleb233.mcas.FakeApi
import io.github.kaleb233.mcas.MainDispatcherRule
import io.github.kaleb233.mcas.appScope
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.testGraph
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
class EmergencyCardViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val api = FakeApi()

    private fun profile(rev: Long) = ProfileDto(
        "Alex Example", "1990-03-12", null, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(),
        null, null, null, null, null, rev, if (rev == 0L) null else 1,
    )

    private fun phase(id: String, start: String, end: String?) = ScheduleDto(id, "med-1", start, end, 10.0, 1, null, null, 1, 0, 0)

    @Test
    fun `the card loads profile and the therapy phases running today, nothing else`() = runTest {
        api.on(Endpoints.profile) { profile(rev = 3) }
        api.on(Endpoints.scheduleList) {
            listOf(phase("ended", "2026-01-01", "2026-11-19"), phase("running", "2026-11-01", null), phase("last-day", "2026-10-01", "2026-11-20"), phase("later", "2026-11-21", null))
        }
        val graph = testGraph(api, appScope()).also { it.session.load() }
        val vm = EmergencyCardViewModel(graph)
        advanceUntilIdle()
        val state = vm.state.value
        assertEquals("Alex Example", state.profile?.name)
        assertEquals(listOf("running", "last-day"), state.phases.map { it.id })
        assertFalse(state.empty)
        assertFalse(state.loading)
    }

    @Test
    fun `a profile never saved is empty, and without the server there is no card`() = runTest {
        var fail = false
        api.on(Endpoints.profile) { if (fail) McasException(Problem.Unreachable) else profile(rev = 0) }
        api.on(Endpoints.scheduleList) { emptyList<ScheduleDto>() }
        val graph = testGraph(api, appScope()).also { it.session.load() }
        val vm = EmergencyCardViewModel(graph)
        advanceUntilIdle()
        assertTrue(vm.state.value.empty)

        fail = true
        val offline = EmergencyCardViewModel(graph)
        advanceUntilIdle()
        assertNull(offline.state.value.profile)
        assertEquals(Problem.Unreachable, offline.state.value.problem)
    }

    @Test
    fun `intolerances in the web app's order - drugs and excipients first, severe ones first, foods last`() {
        val sorted = EmergencyCardViewModel.sortIntolerances(
            listOf(
                ProfileIntoleranceDto("Tomato", "FOOD", null, true),
                ProfileIntoleranceDto("Latex", "OTHER", null, false),
                ProfileIntoleranceDto("Tartrazine", "EXCIPIENT", null, false),
                ProfileIntoleranceDto("Aspirin", "DRUG", null, true),
            ),
        )
        assertEquals(listOf("Aspirin", "Tartrazine", "Latex", "Tomato"), sorted.map { it.substance })
    }

    @Test
    fun `phases on their first and last day count`() {
        val day = LocalDate.of(2026, 11, 20)
        val phases = listOf(phase("a", "2026-11-20", "2026-11-20"), phase("b", "2026-11-21", "2026-12-01"))
        assertEquals(listOf("a"), EmergencyCardViewModel.runningPhases(phases, day).map { it.id })
    }

    @Test
    fun `a medication switched off today is not on the card any more`() {
        val off = phase("a", "2026-11-01", "2026-11-20").copy(countsUntil = 5, paused = true)
        assertEquals(emptyList(), EmergencyCardViewModel.runningPhases(listOf(off), LocalDate.of(2026, 11, 20)))
    }
}
