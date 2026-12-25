package io.github.kaleb233.mcas

import io.github.kaleb233.mcas.data.Session
import io.github.kaleb233.mcas.data.SettingsStore
import io.github.kaleb233.mcas.data.reminder.DailyEnergy
import io.github.kaleb233.mcas.data.reminder.EnergyNote
import io.github.kaleb233.mcas.data.reminder.EnergyRetry
import io.github.kaleb233.mcas.data.reminder.Reminder
import io.github.kaleb233.mcas.data.reminder.ReminderAlarm
import io.github.kaleb233.mcas.data.reminder.ReminderNotifier
import io.github.kaleb233.mcas.data.reminder.ReminderState
import io.github.kaleb233.mcas.data.reminder.ReminderStore
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.IOException
import java.time.LocalDate

class MemoryReminderStore(state: ReminderState = ReminderState()) : ReminderStore {
    override val state = MutableStateFlow(state)

    /** Writing fails with it. */
    var failure: IOException? = null

    override suspend fun update(change: (ReminderState) -> ReminderState) {
        failure?.let { throw it }
        state.value = change(state.value)
    }
}

class FakeAlarm : ReminderAlarm {
    /** When it goes off; null: not set. */
    var at: Long? = null

    override fun set(at: Long) {
        this.at = at
    }

    override fun cancel() {
        at = null
    }
}

/** What the notifications say, one per day, and every one that was shown. */
class FakeNotifier : ReminderNotifier {
    override var allowed = true
    val shown = linkedMapOf<LocalDate, EnergyNote>()
    val history = mutableListOf<Pair<LocalDate, EnergyNote>>()
    var until: Long? = null

    override fun show(day: LocalDate, note: EnergyNote, until: Long) {
        shown[day] = note
        history += day to note
        this.until = until
    }

    override fun remove(day: LocalDate) {
        shown -= day
    }

    override fun removeAll() = shown.clear()
}

class FakeEnergyRetry : EnergyRetry {
    var scheduled = 0

    override fun schedule() {
        scheduled++
    }
}

/** Everything the daily energy and its reminder need from Android, replaced. */
class ReminderFakes(
    val store: MemoryReminderStore = MemoryReminderStore(),
    val alarm: FakeAlarm = FakeAlarm(),
    val notifier: FakeNotifier = FakeNotifier(),
    val retry: FakeEnergyRetry = FakeEnergyRetry(),
) {
    fun energy(session: Session, clock: () -> Long) = DailyEnergy(session, store, retry, clock)

    fun reminder(session: Session, energy: DailyEnergy, settings: SettingsStore, clock: () -> Long) =
        Reminder(session, energy, settings, store, alarm, notifier, clock, { TestData.ZONE })
}
