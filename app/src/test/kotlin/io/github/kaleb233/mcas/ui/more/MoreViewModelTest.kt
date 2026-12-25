package io.github.kaleb233.mcas.ui.more

import io.github.kaleb233.mcas.FakeApi
import io.github.kaleb233.mcas.MainDispatcherRule
import io.github.kaleb233.mcas.ReminderFakes
import io.github.kaleb233.mcas.TestData
import io.github.kaleb233.mcas.appScope
import io.github.kaleb233.mcas.data.ReminderSetting
import io.github.kaleb233.mcas.testGraph
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class MoreViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val fakes = ReminderFakes()

    @Test
    fun `the reminder can be switched on, moved and switched off`() = runTest {
        val vm = MoreViewModel(testGraph(FakeApi(), appScope(), reminders = fakes).also { it.session.load() })
        advanceUntilIdle()
        assertEquals(ReminderSetting(on = false, time = LocalTime.of(21, 0)), vm.state.value.settings.reminder)
        val late = ReminderSetting(on = true, time = LocalTime.of(22, 15))
        vm.setReminder(late)
        advanceUntilIdle()
        assertEquals(late, vm.state.value.settings.reminder)
        // Half past seven in the morning: first comes the question for yesterday at nine.
        assertEquals(LocalDate.of(2026, 11, 20).atTime(9, 0).atZone(TestData.ZONE).toInstant().toEpochMilli(), fakes.alarm.at)
        vm.setReminder(late.copy(on = false))
        advanceUntilIdle()
        assertNull(fakes.alarm.at)
        assertEquals(LocalTime.of(22, 15), vm.state.value.settings.reminder.time, "the time stays for the next time")
    }

    @Test
    fun `says when the phone keeps the reminder back, and notices when it no longer does`() = runTest {
        fakes.notifier.allowed = false
        val vm = MoreViewModel(testGraph(FakeApi(), appScope(), reminders = fakes).also { it.session.load() })
        vm.shown()
        assertTrue(vm.state.value.reminderBlocked)
        fakes.notifier.allowed = true
        vm.shown()
        assertFalse(vm.state.value.reminderBlocked)
    }
}
