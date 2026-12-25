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
    fun show(day: LocalDate, note: DayNote, until: Long)

    fun remove(day: LocalDate)

    fun removeAll()
}

/**
 * Asks for the energy of the day where it is missing, and then whether everything else was as usual (ADR 0024): in the
 * evening, and once more the next morning ([ReminderTimes]). Both answers are a tap in the notification. One
 * notification at a time; nothing is asked twice, whatever wakes the app up.
 */
class Reminder(
    private val session: Session,
    private val energy: DailyEnergy,
    private val evening: DailyEvening,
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
        if (asked == null || asked < due) {
            question(due.day)?.let { note ->
                // Not only changed but new, so that the phone draws attention to it – and only one at a time.
                notifier.removeAll()
                notifier.show(due.day, note, ReminderTimes.expires(due.day, now, zone()))
            }
        }
        store.update { it.copy(asked = due) }
    }

    /** What the person has not said about [day] yet; null when there is nothing left to ask. */
    private suspend fun question(day: LocalDate): DayNote? {
        val look = session.look(day)
        return if (energy.missing(day, look)) EnergyNote.Open else evening.question(day, look)?.let { EveningNote.Ask(null, it.meals) }
    }

    /** The person tapped a value in the notification; it then says what became of it and asks for the rest of the day. */
    suspend fun answer(tap: EnergyTap, at: Long = clock()) {
        val filled = saying(tap.day, EnergyNote.Sending(tap.level)) { energy.fill(tap.day, tap.level, tap.seen, at) }
        val note = when (filled) {
            Filled.Saved -> EnergyNote.Saved(tap.level)
            is Filled.Taken -> EnergyNote.Taken(filled.value)
            Filled.Waiting -> EnergyNote.Waiting(tap.level)
            is Filled.Failed -> EnergyNote.Failed
        }
        val next = when (filled) {
            is Filled.Failed -> null
            // No use in asking a server that has just not answered.
            Filled.Waiting -> evening.question(tap.day, Look.Unreachable)
            else -> saying(tap.day, note) { evening.question(tap.day, energy.justRead(tap.day) ?: session.look(tap.day)) }
        }
        show(tap.day, next?.let { EveningNote.Ask(note, it.meals) } ?: note)
        send()
    }

    /** The person said that everything else was as usual, which enters the usual meals named in the question. */
    suspend fun answer(yes: EveningYes, at: Long = clock()) {
        val filled = saying(yes.day, EveningNote.Sending) { evening.answer(yes.day, Ratings().elseAsUsual(), yes.meals.map { it.seen }, seen = Ratings(), at) }
        val note = when (filled) {
            Filled.Saved -> EveningNote.Saved(evening.entered(yes.day, yes.meals))
            is Filled.Taken -> EveningNote.Taken
            Filled.Waiting -> EveningNote.Waiting(yes.meals)
            is Filled.Failed -> EveningNote.Failed
        }
        show(yes.day, note)
        send()
    }

    /** Says [meanwhile] in the notification if [work] takes longer than a moment. */
    private suspend fun <T> saying(day: LocalDate, meanwhile: DayNote, work: suspend () -> T): T = coroutineScope {
        val slow = launch {
            delay(SLOW_MS)
            notifier.show(day, meanwhile, clock() + NOTE_MS)
        }
        work().also { slow.cancel() }
    }

    /** A question, and what went wrong, stay as long as they matter; anything else is read in a moment. */
    private fun show(day: LocalDate, note: DayNote) {
        val now = clock()
        notifier.show(day, note, if (note.stays) ReminderTimes.expires(day, now, zone()) else now + NOTE_MS)
    }

    /** With sync it goes to the server right away; otherwise it would wait until the app is opened (ADR 0022). */
    private suspend fun send() {
        (session.connection as? LocalConnection)?.sync?.engine?.now()?.join()
    }

    /** The person has answered for the day in the app, or looks at it there: nothing to ask any more. */
    fun settled(day: LocalDate) = notifier.remove(day)

    /** Nothing is set up any more: what waited has nowhere to go, and whose days these were is over. */
    suspend fun forget() {
        notifier.removeAll()
        val state = store.state.first()
        val kept = ReminderState(asked = state.asked)
        if (state != kept) store.update { kept }
    }

    private fun plan(setting: ReminderSetting) = alarm.set(ReminderTimes.next(clock(), setting.time, zone()))

    companion object {
        /** How long the notification says what became of an answer; time enough to put a slip right. */
        const val NOTE_MS = 30_000L

        /** A server that takes longer: the notification says that it is being saved. */
        const val SLOW_MS = 500L
    }
}
