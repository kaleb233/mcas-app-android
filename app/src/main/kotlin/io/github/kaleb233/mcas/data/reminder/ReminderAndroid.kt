package io.github.kaleb233.mcas.data.reminder

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.McasApplication
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/**
 * Android's alarm clock without the permission for exact alarms: one alarm that comes within ten minutes while the phone
 * is awake, and one that also comes while it sleeps, if later. The first of them asks and sets both for the next time.
 */
class AndroidReminderAlarm(private val context: Context) : ReminderAlarm {
    private val alarms = context.getSystemService(AlarmManager::class.java)

    override fun set(at: Long) {
        alarms.setWindow(AlarmManager.RTC_WAKEUP, at, WINDOW_MS, intent(AWAKE))
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent(ASLEEP))
        restarts(true)
    }

    override fun cancel() {
        alarms.cancel(intent(AWAKE))
        alarms.cancel(intent(ASLEEP))
        restarts(false)
    }

    private fun intent(request: Int): PendingIntent = PendingIntent.getBroadcast(
        context, request, Intent(context, ReminderReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Without the reminder, Android need not start the app when the phone starts. */
    private fun restarts(on: Boolean) = context.packageManager.setComponentEnabledSetting(
        ComponentName(context, ReminderRestartReceiver::class.java),
        if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
        PackageManager.DONT_KILL_APP,
    )

    companion object {
        /** The shortest window Android grants. */
        const val WINDOW_MS = 10 * 60_000L
        private const val AWAKE = 1
        private const val ASLEEP = 2
    }
}

class AndroidReminderNotifier(
    private val context: Context,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) : ReminderNotifier {
    private val manager = context.getSystemService(NotificationManager::class.java)

    override val allowed: Boolean
        get() = manager.areNotificationsEnabled() && manager.getNotificationChannel(ReminderNotification.CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE

    override fun show(day: LocalDate, note: DayNote, until: Long) {
        val now = clock()
        val today = Instant.ofEpochMilli(now).atZone(zone()).toLocalDate()
        ReminderNotification.createChannel(context)
        manager.notify(day.toString(), ID, ReminderNotification.build(context, day, today, note, (until - now).coerceAtLeast(1)))
    }

    override fun remove(day: LocalDate) = manager.cancel(day.toString(), ID)

    /** Not those of a reaction (AndroidReactionNotifier). */
    override fun removeAll() = manager.activeNotifications.filter { it.id == ID }.forEach { manager.cancel(it.tag, ID) }

    private companion object {
        const val ID = 1
    }
}

/** The alarm, and a tap on the scale or on "yes" in the notification. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val tap = EnergyTap.of(intent.data)
        val yes = EveningYes.of(intent)
        inBackground(context) { graph ->
            when {
                tap != null -> graph.reminder.answer(tap)
                yes != null -> graph.reminder.answer(yes)
                else -> graph.reminder.check()
            }
        }
    }
}

/**
 * The phone was started, or its clock or time zone changed: alarms do not survive the one and come at the wrong time after
 * the other. Switched on together with the reminder ([AndroidReminderAlarm]).
 */
class ReminderRestartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action in ACTIONS) inBackground(context) { it.reminder.check() }
    }

    private companion object {
        val ACTIONS = setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED)
    }
}

/** Android keeps the app running until the work is done, but no longer than about ten seconds. */
internal fun BroadcastReceiver.inBackground(context: Context, work: suspend (AppGraph) -> Unit) {
    val graph = (context.applicationContext as McasApplication).graph
    val running: BroadcastReceiver.PendingResult? = goAsync()
    graph.appScope.launch {
        try {
            withTimeoutOrNull(BACKGROUND_MS) { work(graph) }
        } catch (e: IOException) {
            // Storage full: nobody looks at the app to be told. The next alarm is set already.
        } finally {
            running?.finish()
        }
    }
}

private const val BACKGROUND_MS = 9_000L

/** Saves what waits as soon as there is a network, then with growing pauses until the server answers. */
class WorkManagerEnergyRetry(private val context: Context) : AnswerRetry {
    override fun schedule() {
        val request = OneTimeWorkRequestBuilder<EnergyWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(NAME, ExistingWorkPolicy.REPLACE, request)
    }

    companion object {
        const val NAME = "energy"
    }
}

/** One attempt to deliver what waits; named when only the energy did, and Android keeps the names of waiting work. */
class EnergyWorker(context: Context, params: WorkerParameters, private val deliver: suspend () -> Boolean) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = if (deliver()) Result.success() else Result.retry()
}
