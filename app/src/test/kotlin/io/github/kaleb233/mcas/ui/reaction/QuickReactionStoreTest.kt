package io.github.kaleb233.mcas.ui.reaction

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.mcas.core.api.Endpoints
import com.mcas.core.api.EpisodeDto
import com.mcas.core.api.EpisodeInput
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.FakeApi
import io.github.kaleb233.mcas.FakeReactionNotifier
import io.github.kaleb233.mcas.FakeRetry
import io.github.kaleb233.mcas.TestData
import io.github.kaleb233.mcas.data.reaction.DataStoreReactionStore
import io.github.kaleb233.mcas.data.reaction.QuickReactions
import io.github.kaleb233.mcas.testGraph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Collections
import java.util.concurrent.Executors
import kotlin.test.assertEquals

/** The window with the store and the threads of a phone: news from the store never comes behind what the person has just said. */
@OptIn(ExperimentalCoroutinesApi::class)
class QuickReactionStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private var now = TestData.NOW
    private val api = FakeApi().apply {
        on(Endpoints.episodes.create) { call ->
            val input = call.input as EpisodeInput
            EpisodeDto(input.id!!, input.date, input.startTime, input.endTime, input.grade, emptyList(), emptyList(), null, 1, 0, 0)
        }
    }

    @Test
    fun `what is told is always about the grade the person said`() {
        val executor = Executors.newSingleThreadExecutor()
        Dispatchers.setMain(executor.asCoroutineDispatcher())
        val jobs = SupervisorJob()
        val scope = CoroutineScope(jobs + Dispatchers.Main.immediate)
        val wrong = Collections.synchronizedList(mutableListOf<String>())
        runBlocking {
            try {
                val base = testGraph(api, scope, clock = { now })
                val store = DataStoreReactionStore(PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + jobs)) { File(folder.root, "reactions.preferences_pb") })
                val reactions = QuickReactions(base.session, store, FakeRetry(), FakeReactionNotifier(), { now }, { TestData.ZONE })
                val graph = AppGraph(
                    base.settings, base.session, base.connectivity, base.pairing, base.backups, base.energy, base.evening, base.reminder, reactions, scope, { now }, { TestData.ZONE }, "test",
                )
                withContext(Dispatchers.Main) { graph.session.load() }
                repeat(50) { round ->
                    now += 7 * 3_600_000L
                    val vm = withContext(Dispatchers.Main) { QuickReactionViewModel(graph, SavedStateHandle()) }
                    val watch = launch(Dispatchers.Unconfined) { vm.state.collect { if (it.told && it.reaction?.grade != 4) wrong += "round $round: $it" } }
                    withContext(Dispatchers.Main) { vm.tapped(now) }
                    withTimeout(10_000) { vm.state.first { it.reaction != null } }
                    withContext(Dispatchers.Main) { vm.grade(4) }
                    withTimeout(10_000) { vm.state.first { it.told } }
                    watch.cancel()
                    vm.viewModelScope.coroutineContext.job.cancelAndJoin()
                }
            } finally {
                jobs.cancelAndJoin()
                Dispatchers.resetMain()
                executor.shutdown()
            }
        }
        assertEquals(emptyList(), wrong)
    }
}
