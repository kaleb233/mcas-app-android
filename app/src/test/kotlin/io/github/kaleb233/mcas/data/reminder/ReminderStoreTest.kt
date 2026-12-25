package io.github.kaleb233.mcas.data.reminder

import com.mcas.core.api.SeenUsualMealInput
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

/** What the reminder keeps on the phone, written and read back by the next process. */
class ReminderStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val file by lazy { File(folder.root, "reminder.preferences_pb") }

    /** One process of the app after the other. */
    private fun <T> process(work: suspend (ReminderStore) -> T): T = runBlocking {
        val job = Job()
        try {
            work(DataStoreReminderStore(PreferenceDataStoreFactory.create(EMPTY_IF_DAMAGED, scope = CoroutineScope(Dispatchers.IO + job)) { file }))
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test
    fun `everything is read back as it was written`() {
        val day = LocalDate.of(2026, 11, 20)
        val full = ReminderState(
            Question(day, again = true),
            listOf(EnergyAnswer("2026-11-20", -2, listOf(1, 2), 1_795_000_000_000), EnergyAnswer("2026-11-19", null, emptyList(), 5)),
            day.minusDays(1),
            listOf(EveningAnswer("2026-11-20", Ratings(0, 1, -1), listOf(SeenUsualMealInput("a", 3), SeenUsualMealInput("b")), listOf(Ratings(), Ratings(0, 0, 0)), 7)),
            listOf(KnownMeal("a", "Frühstück", "08:00", 3), KnownMeal("b", "Abendessen", "18:30", 12)),
            serverRevision = 5,
        )
        assertEquals(ReminderState(), process { it.state.first() })
        process { store -> store.update { full } }
        assertEquals(full, process { it.state.first() })
        process { store -> store.update { ReminderState() } }
        assertEquals(ReminderState(), process { it.state.first() })
    }

    @Test
    fun `a damaged file starts empty instead of stopping the app`() {
        file.writeText("not a store")
        assertEquals(ReminderState(), process { it.state.first() })
        process { store -> store.update { it.copy(filled = LocalDate.of(2026, 11, 20)) } }
        assertEquals(LocalDate.of(2026, 11, 20), process { it.state.first() }.filled)
    }
}
