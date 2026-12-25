package io.github.kaleb233.mcas.data.reminder

import io.github.kaleb233.mcas.data.LocalConnection
import io.github.kaleb233.mcas.data.ReminderSetting
import io.github.kaleb233.mcas.data.Session
import io.github.kaleb233.mcas.data.SettingsStore
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.ZoneId

/** Starts [Reminder.check] at a time; Android's alarms on the phone, a fake in tests. */
interface ReminderAlarm {
    /** At [at] (epoch ms), in place of the one before. */
    fun set(at: Long)

    fun cancel()
}

/** The notification on the phone; a fake in tests. */
interface ReminderNotifier {
    /** Whether Android shows the app's notifications (the person allowed them and has not switched this one off). */
    val allowed: Boolean

    /** The notification about [day], in place of what it said before; gone by itself [until] then (epoch ms). */
    fun show(day: LocalDate, note: EnergyNote, until: Long)

    fun remove(day: LocalDate)

    fun removeAll()
}

/**
 * Asks for the energy of the day where it is missing: in the evening, and once more the next morning ([ReminderTimes]).
 * The answer is a tap on the scale in the notification. One notification at a time; nothing is asked twice, whatever
 * wakes the app up.
 */
class Reminder(
    private val session: Session,
    private val energy: DailyEnergy,
    private val settings: SettingsStore,
    private val store: ReminderStore,
    private val alarm: ReminderAlarm,
    private val notifier: ReminderNotifier,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    private val working = Mutex()

    /** Whether the phone shows the reminder at all. */
    val allowed: Boolean get() = notifier.allowed

    /** Switches the reminder on or off or moves it; it starts with the next question, not with one whose time is over. */
    suspend fun set(setting: ReminderSetting) = working.withLock {
        settings.setReminder(setting)
        store.update { it.copy(asked = ReminderTimes.due(clock(), setting.time, zone())) }
        if (setting.on) {
            plan(setting)
        } else {
            alarm.cancel()
            notifier.removeAll()
        }
    }

    /** The app was started: its alarm is set again, in case Android lost it (stopped by the person, new version). */
    suspend fun start() = working.withLock {
        val setting = settings.settings.first().reminder
        if (setting.on) plan(setting)
    }

    /** The alarm; also after the phone was restarted or its clock or time zone changed. */
    suspend fun check() = working.withLock {
        val setting = settings.settings.first().reminder
        if (!setting.on) return
        // First of all, so the next question comes whatever happens to this one.
        plan(setting)
        val now = clock()
        val due = ReminderTimes.due(now, setting.time, zone())
        val asked = store.state.first().asked
        if (asked == due) return
        // Later than what is due: the clock was set back. Then the order goes on from here.
        if ((asked == null || asked < due) && energy.missing(due.day)) {
            // Not only changed but new, so that the phone draws attention to it – and only one at a time.
            notifier.removeAll()
            notifier.show(due.day, EnergyNote.Open, ReminderTimes.expires(due.day, now, zone()))
        }
        store.update { it.copy(asked = due) }
    }

    /** The person tapped a value in the notification; it then says what became of it. */
    suspend fun answer(tap: EnergyTap, at: Long = clock()): Unit = coroutineScope {
        val slow = launch {
            delay(SLOW_MS)
            notifier.show(tap.day, EnergyNote.Sending(tap.level), at + NOTE_MS)
        }
        val filled = energy.fill(tap.day, tap.level, tap.seen, at)
        slow.cancel()
        val note = when (filled) {
            Filled.Saved -> EnergyNote.Saved(tap.level)
            is Filled.Taken -> EnergyNote.Taken(filled.level)
            Filled.Waiting -> EnergyNote.Waiting(tap.level)
            is Filled.Failed -> EnergyNote.Failed
        }
        val now = clock()
        notifier.show(tap.day, note, if (note == EnergyNote.Failed) ReminderTimes.expires(tap.day, now, zone()) else now + NOTE_MS)
        // With sync it goes to the server right away; otherwise it would wait until the app is opened (ADR 0022).
        (session.connection as? LocalConnection)?.sync?.engine?.now()?.join()
    }

    /** The day has a value, or the person looks at it in the app: nothing to ask any more. */
    fun settled(day: LocalDate) = notifier.remove(day)

    /** Nothing is set up any more. */
    fun forget() = notifier.removeAll()

    private fun plan(setting: ReminderSetting) = alarm.set(ReminderTimes.next(clock(), setting.time, zone()))

    companion object {
        /** How long the notification says what became of an answer; time enough to put a slip right. */
        const val NOTE_MS = 30_000L

        /** A server that takes longer: the notification says that it is being saved. */
        const val SLOW_MS = 500L
    }
}
