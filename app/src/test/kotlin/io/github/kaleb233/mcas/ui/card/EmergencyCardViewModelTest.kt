package io.github.kaleb233.mcas.ui.card

import com.mcas.core.api.Endpoints
import com.mcas.core.api.ProfileDto
import com.mcas.core.api.ProfileIntoleranceDto
import com.mcas.core.api.ScheduleDto
import io.github.kaleb233.mcas.FakeApi
import io.github.kaleb233.mcas.MainDispatcherRule
import io.github.kaleb233.mcas.Notice
import io.github.kaleb233.mcas.TestData
import io.github.kaleb233.mcas.appScope
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.testGraph
import io.github.kaleb233.mcas.ui.trials.TestTrials
import io.github.kaleb233.mcas.ui.trials.TrialKind
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Rule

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
        assertEquals(emptyList(), state.tried)
        assertFalse(state.empty)
        assertFalse(state.loading)
    }

    /** What is really taken matters on this card, whatever the plan says. */
    @Test
    fun `a medication that is tried is on the card, and only an old server may know nothing of it`() = runTest {
        api.on(Endpoints.profile) { profile(rev = 3) }
        api.on(Endpoints.scheduleList) { listOf(phase("running", "2026-11-01", null)) }
        val dose = TestTrials.trial(TrialKind.Dose, "med-1", "2026-11-19", "2026-11-22", dose = 40.0)
        api.on(Endpoints.trialList) { listOf(TestTrials.group(dose, state = "RUNNING"), TestTrials.group(TestTrials.trial(TrialKind.Food, "oats", "2026-11-19", "2026-11-22"), state = "RUNNING")) }
        val graph = testGraph(api, appScope()).also { it.session.load() }
        val vm = EmergencyCardViewModel(graph)
        advanceUntilIdle()
        assertEquals(listOf(dose), vm.state.value.tried)

        api.on(Endpoints.trialList) { McasException(Problem.Server(404, "not_found")) }
        val old = EmergencyCardViewModel(graph)
        advanceUntilIdle()
        assertEquals("Alex Example" to emptyList(), old.state.value.let { it.profile?.name to it.tried })

        for (problem in listOf(Problem.Timeout(false), Problem.NotMcas(502))) {
            // A server that has trials and does not get to answer: a proxy may do so in its place.
            api.on(Endpoints.info) { FakeApi.INFO.copy(apiRevision = 6) }
            api.on(Endpoints.trialList) { McasException(problem) }
            val broken = EmergencyCardViewModel(graph)
            advanceUntilIdle()
            assertNull(broken.state.value.profile, "no card rather than one that leaves it out")
            assertEquals<Problem?>(problem, broken.state.value.problem)
        }
    }

    @Test
    fun `whoever comes back to it sees what is taken now`() = runTest {
        api.on(Endpoints.profile) { profile(rev = 3) }
        api.on(Endpoints.scheduleList) { listOf(phase("running", "2026-11-01", null)) }
        val dose = TestTrials.trial(TrialKind.Dose, "med-1", "2026-11-19", "2026-11-22", dose = 40.0)
        api.on(Endpoints.trialList) { listOf(TestTrials.group(dose, state = "RUNNING")) }
        var now = TestData.NOW
        val graph = testGraph(api, appScope(), clock = { now }).also { it.session.load() }
        val vm = EmergencyCardViewModel(graph)
        advanceUntilIdle()
        // It has ended by itself, so nobody reports a change.
        now += 5 * 86_400_000L
        api.on(Endpoints.trialList) { listOf(TestTrials.group(dose, state = "WAITING")) }
        vm.shown()
        advanceUntilIdle()
        assertEquals(LocalDate.of(2026, 11, 25) to emptyList(), vm.state.value.let { it.today to it.tried })
        // The next days the server cannot be reached: nothing is said about today that was true of another day.
        val left = TestTrials.trial(TrialKind.Omit, "med-1", "2026-11-24", "2026-11-26", skipped = listOf("2026-11-25"))
        api.on(Endpoints.trialList) { listOf(TestTrials.group(left, state = "RUNNING")) }
        vm.shown()
        advanceUntilIdle()
        assertEquals(listOf(left), vm.state.value.tried)
        api.on(Endpoints.profile) { McasException(Problem.Unreachable) }
        now += 86_400_000L
        vm.shown()
        advanceUntilIdle()
        assertEquals(LocalDate.of(2026, 11, 26) to listOf(left), vm.state.value.let { it.today to it.tried })
        now += 86_400_000L
        vm.shown()
        advanceUntilIdle()
        assertEquals(emptyList(), vm.state.value.tried, "over by now")

        // The first try failed; coming back is another one.
        val late = EmergencyCardViewModel(graph).also { advanceUntilIdle() }
        assertEquals(null to Problem.Unreachable, late.state.value.let { it.profile to it.problem })
        api.on(Endpoints.profile) { profile(rev = 3) }
        late.shown()
        advanceUntilIdle()
        assertEquals("Alex Example" to null, late.state.value.let { it.profile?.name to it.problem })
        // Ended on the page of the trial, while the card lies below it.
        val profiles = api.callsTo(Endpoints.profile).size
        graph.notify(Notice.Saved())
        advanceUntilIdle()
        assertEquals(profiles + 2, api.callsTo(Endpoints.profile).size, "both cards of this test")
    }

    @Test
    fun `without the names of the medications there is no card`() = runTest {
        api.on(Endpoints.catalog) { McasException(Problem.Timeout(false)) }
        api.on(Endpoints.profile) { profile(rev = 3) }
        api.on(Endpoints.scheduleList) { listOf(phase("running", "2026-11-01", null)) }
        val graph = testGraph(api, appScope()).also { it.session.load() }
        val vm = EmergencyCardViewModel(graph).also { advanceUntilIdle() }
        assertEquals(null to Problem.Timeout(false), vm.state.value.let { it.profile to it.problem })
        api.on(Endpoints.catalog) { FakeApi.CATALOG }
        vm.shown()
        advanceUntilIdle()
        assertEquals(listOf<Any?>("Alex Example", FakeApi.CATALOG, null), vm.state.value.let { listOf(it.profile?.name, it.catalog, it.problem) })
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
