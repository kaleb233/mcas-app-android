package io.github.kaleb233.mcas.data.reaction

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import io.github.kaleb233.mcas.data.RowSave
import io.github.kaleb233.mcas.data.RowState
import io.github.kaleb233.mcas.data.reminder.EMPTY_IF_DAMAGED
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** What the phone keeps of a reaction, written and read back by the next process. */
class ReactionStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val file by lazy { File(folder.root, "reaction.preferences_pb") }

    /** One process of the app after the other. */
    private fun <T> process(work: suspend (ReactionStore) -> T): T = runBlocking {
        val job = Job()
        try {
            work(DataStoreReactionStore(PreferenceDataStoreFactory.create(EMPTY_IF_DAMAGED, scope = CoroutineScope(Dispatchers.IO + job)) { file }))
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test
    fun `everything is read back as it was written`() {
        val asked = QuickReaction(1_795_156_215_000, 1_795_156_215_000, "2026-11-20", row = RowSave("main", "a", 1_795_156_215_000))
        val said = QuickReaction(
            5, 3, "2026-11-19", grade = 3, end = 9, row = RowSave("main", "b", 5, RowState.Unknown, """{"grade":2}""", 6), replaces = listOf(2, 1), endOpen = true, saidAt = 9, tapped = false,
        )
        assertEquals(emptyList(), process { it.state.first() })
        process { store -> store.update { listOf(asked) } }
        process { store -> store.update { it + said } }
        assertEquals(listOf(asked, said), process { it.state.first() })
        process { store -> store.update { emptyList() } }
        assertEquals(emptyList(), process { it.state.first() })
    }

    @Test
    fun `a damaged file starts empty instead of stopping the app`() {
        file.writeText("not a store")
        assertEquals(emptyList(), process { it.state.first() })
    }
}
