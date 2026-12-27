package io.github.kaleb233.mcas.data.reminder
import com.mcas.core.Ids

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import com.mcas.core.api.DayDetailDto
import com.mcas.core.api.DayUsualMealDto
import com.mcas.core.api.Endpoints
import com.mcas.core.api.EveningDto
import com.mcas.core.api.EveningInput
import com.mcas.core.api.MealDto
import com.mcas.core.api.SeenUsualMealInput
import com.mcas.core.api.UsualMealDto
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.FakeApi
import io.github.kaleb233.mcas.FakeSettings
import io.github.kaleb233.mcas.MainActivity
import io.github.kaleb233.mcas.McasApplication
import io.github.kaleb233.mcas.MemoryReminderStore
import io.github.kaleb233.mcas.OpenToday
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.ReminderFakes
import io.github.kaleb233.mcas.TestData
import io.github.kaleb233.mcas.data.ReminderSetting
import io.github.kaleb233.mcas.designsystem.theme.EnergyColors
import io.github.kaleb233.mcas.designsystem.theme.contrastText
import io.github.kaleb233.mcas.testGraph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The reminder on Android itself: alarms, receivers, the notification and what a tap on it does. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-rGB")
class ReminderAndroidTest {
    private val app = ApplicationProvider.getApplicationContext<McasApplication>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val alarms = app.getSystemService(AlarmManager::class.java)
    private val notifications = app.getSystemService(NotificationManager::class.java)
    private val day = LocalDate.of(2026, 11, 20)

    /** Half past seven in the evening. */
    private var now = TestData.NOW + 12 * 3_600_000L

    /** Robolectric starts the real app, which is not set up and clears its notifications – also those of the test. */
    @Before
    fun stopTheRealApp() = app.graph.appScope.cancel()

    @After
    fun stop() = scope.cancel()

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun shown(date: LocalDate = day): Notification? = shadowOf(notifications).getNotification(date.toString(), 1)

    private fun restarts(): Int = app.packageManager.getComponentEnabledSetting(ComponentName(app, ReminderRestartReceiver::class.java))

    /** The app with a server that knows no energy; alarm and notification are Android's. */
    private fun install(api: FakeApi): AppGraph {
        val fakes = ReminderFakes(MemoryReminderStore())
        val settings = FakeSettings()
        val base = testGraph(api, scope, clock = { now }, settings = settings, reminders = fakes)
        val reminder = Reminder(
            base.session, base.energy, base.evening, settings, fakes.store, AndroidReminderAlarm(app), AndroidReminderNotifier(app, { now }, { TestData.ZONE }), { now }, { TestData.ZONE },
        )
        val graph = AppGraph(settings, base.session, base.connectivity, base.pairing, base.backups, base.energy, base.evening, reminder, base.reactions, scope, { now }, { TestData.ZONE }, "test")
        app.graph = graph
        scope.launch { graph.session.load() }
        idle()
        return graph
    }

    private fun server() = FakeApi().apply {
        on(Endpoints.day) { call ->
            DayDetailDto(
                call.path.getValue("date"), null, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(),
                emptyList(), emptyList(), emptyList(),
            )
        }
        on(Endpoints.patchDailyLog) { call ->
            TestData.dailyLog(call.path.getValue("date"), energy = 1)
        }
    }

    /** The notification's content as Android puts it on the screen. */
    private fun view(notification: Notification, big: Boolean): View {
        val views = if (big) notification.bigContentView else notification.contentView
        return assertNotNull(views).apply(app, FrameLayout(app))
    }

    @Test
    fun `the alarm comes whether the phone is awake or asleep, and again after a restart`() {
        val alarm = AndroidReminderAlarm(app)
        alarm.set(5_000)
        val (awake, asleep) = shadowOf(alarms).scheduledAlarms.sortedBy { it.isAllowWhileIdle }
        for (one in listOf(awake, asleep)) {
            assertEquals(AlarmManager.RTC_WAKEUP, one.type)
            assertEquals(5_000, one.triggerAtMs)
        }
        assertEquals(AndroidReminderAlarm.WINDOW_MS, awake.windowLengthMs)
        assertTrue(asleep.isAllowWhileIdle)
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_ENABLED, restarts())

        alarm.set(9_000)
        assertEquals(listOf(9_000L, 9_000L), shadowOf(alarms).scheduledAlarms.map { it.triggerAtMs }, "in place of the ones before")
        alarm.cancel()
        assertEquals(emptyList(), shadowOf(alarms).scheduledAlarms)
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, restarts(), "nothing starts the app any more")
    }

    @Test
    fun `alarm, question, tap, saved`() {
        val api = server()
        val graph = install(api)
        scope.launch { graph.reminder.set(ReminderSetting(on = true)) }
        idle()
        now = shadowOf(alarms).scheduledAlarms.first().triggerAtMs
        shadowOf(alarms).scheduledAlarms.first().operation!!.send()
        idle()
        val question = assertNotNull(shown())
        assertEquals("Energy today?", view(question, big = true).findViewById<TextView>(R.id.reminder_title).text)

        view(question, big = false).findViewById<View>(R.id.energy_m2).performClick()
        idle()
        assertEquals(JsonObject(mapOf("energyLevel" to JsonPrimitive(-2))), api.callsTo(Endpoints.patchDailyLog).single().input)
        val answer = view(assertNotNull(shown()), big = true)
        assertEquals("Saved: −2 · bad", answer.findViewById<TextView>(R.id.reminder_title).text)
        assertNotNull(answer.findViewById<View>(R.id.energy_m2).background, "marked")
        assertNull(answer.findViewById<View>(R.id.energy_p1).background)
    }

    @Test
    fun `after a restart of the phone the alarm is back, and a missed question comes`() {
        val graph = install(server())
        scope.launch { graph.reminder.set(ReminderSetting(on = true)) }
        idle()
        alarms.cancelAll()
        now += 2 * 3_600_000L
        ReminderRestartReceiver().onReceive(app, Intent("something.else"))
        idle()
        assertEquals(emptyList(), shadowOf(alarms).scheduledAlarms)
        ReminderRestartReceiver().onReceive(app, Intent(Intent.ACTION_BOOT_COMPLETED))
        idle()
        assertEquals(2, shadowOf(alarms).scheduledAlarms.size)
        assertNotNull(shown())
    }

    @Test
    fun `beside the scale it opens the app on Today`() {
        val notification = ReminderNotification.build(app, day, day, EnergyNote.Open, 1_000)
        notification.contentIntent.send()
        val opened = shadowOf(app).nextStartedActivity
        assertEquals(MainActivity::class.java.name, opened.component?.className)
        assertEquals(OpenToday(), OpenToday.of(opened))
    }

    @Test
    fun `the lock screen says nothing about health`() {
        val notification = ReminderNotification.build(app, day, day, EnergyNote.Saved(-3), 1_000)
        assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility)
        val public = notification.publicVersion
        assertEquals("Daily entry", public.extras.getCharSequence(Notification.EXTRA_TITLE))
        assertNull(public.extras.getCharSequence(Notification.EXTRA_TEXT))
        assertNull(public.contentView)
        assertNull(public.bigContentView)
    }

    @Test
    fun `the texts name the day and what became of the answer`() {
        fun title(note: DayNote, today: LocalDate = day) = ReminderNotification.build(app, day, today, note, 1_000).extras.getCharSequence(Notification.EXTRA_TITLE)
        assertEquals("Energy today?", title(EnergyNote.Open))
        assertEquals("Energy yesterday?", title(EnergyNote.Open, today = day.plusDays(1)))
        assertEquals("Saving +1 · okay …", title(EnergyNote.Sending(1)))
        assertEquals("Already entered: 0 · neutral", title(EnergyNote.Taken(0)))
        assertEquals("Will be sent later: −1 · poor", title(EnergyNote.Waiting(-1)))
        assertEquals("Not saved – please open the app", title(EnergyNote.Failed))
    }

    private val breakfast = UsualMealDto("m1", "Porridge", "08:00", listOf("f1"), "LARGE", null, 1, 0, 0)

    @Test
    fun `energy, then everything else as usual, both without opening the app`() {
        val api = server()
        var energy: Int? = null
        api.on(Endpoints.day) { call ->
            DayDetailDto(
                call.path.getValue("date"), energy?.let { TestData.dailyLog(call.path.getValue("date"), it) }, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(),
                emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), usualMeals = listOf(DayUsualMealDto(breakfast, null)),
            )
        }
        api.on(Endpoints.patchDailyLog) { call -> TestData.dailyLog(call.path.getValue("date"), energy = 1).also { energy = 1 } }
        api.on(Endpoints.evening) { call ->
            val entry = MealDto(Ids.usualMealEntryId("m1", call.path.getValue("date")), call.path.getValue("date"), 0, "LARGE", null, null, listOf("f1"), 3, 0, 0)
            EveningDto(TestData.dailyLog(call.path.getValue("date"), 1, Ratings(0, 0, 0), rev = 2), listOf(entry))
        }
        val graph = install(api)
        scope.launch {
            graph.evening.serverIs(5)
            graph.reminder.set(ReminderSetting(on = true))
        }
        idle()
        now = shadowOf(alarms).scheduledAlarms.first().triggerAtMs
        shadowOf(alarms).scheduledAlarms.first().operation!!.send()
        idle()
        view(assertNotNull(shown()), big = false).findViewById<View>(R.id.energy_p1).performClick()
        idle()

        val question = assertNotNull(shown())
        val large = view(question, big = true)
        assertEquals("Saved: +1 · okay\nEverything else as usual?", large.findViewById<TextView>(R.id.reminder_title).text)
        assertEquals("Yes enters: Porridge", large.findViewById<TextView>(R.id.reminder_enters).text)
        val small = view(question, big = false)
        assertEquals("Everything else as usual?", small.findViewById<TextView>(R.id.reminder_title).text)
        small.findViewById<View>(R.id.evening_yes).performClick()
        idle()
        assertEquals(EveningInput(0, 0, 0, listOf(SeenUsualMealInput("m1", 1)), baseRev = 1), api.callsTo(Endpoints.evening).single().input)
        val answer = assertNotNull(shown())
        assertEquals("Saved: everything as usual", answer.extras.getCharSequence(Notification.EXTRA_TITLE))
        assertEquals("Porridge is in the journal.", answer.extras.getCharSequence(Notification.EXTRA_TEXT))
    }

    @Test
    fun `folded up it still says that the tapped energy was not saved, or not yet`() {
        fun small(energy: EnergyNote?, today: LocalDate = day) =
            view(ReminderNotification.build(app, day, today, EveningNote.Ask(energy, emptyList()), 1_000), big = false).findViewById<TextView>(R.id.reminder_title).text.toString()
        assertEquals("Already entered: −1. Everything else as usual?", small(EnergyNote.Taken(-1)))
        assertEquals("Will be sent later: +2. Yesterday everything else as usual?", small(EnergyNote.Waiting(2), today = day.plusDays(1)))
        assertEquals("Everything else as usual?", small(EnergyNote.Saved(1)))
        assertEquals("Everything else as usual?", small(null))
    }

    @Test
    fun `no opens the app to say what was different on that day`() {
        val note = EveningNote.Ask(EnergyNote.Saved(1), emptyList())
        val notification = ReminderNotification.build(app, day, day.plusDays(1), note, 1_000)
        val large = view(notification, big = true)
        assertEquals("Saved: +1 · okay\nYesterday everything else as usual?", large.findViewById<TextView>(R.id.reminder_title).text)
        assertEquals(View.GONE, large.findViewById<View>(R.id.reminder_enters).visibility)
        for (view in listOf(large, view(notification, big = false))) {
            view.findViewById<View>(R.id.evening_no).performClick()
            val opened = shadowOf(app).nextStartedActivity
            assertEquals(MainActivity::class.java.name, opened.component?.className)
            assertEquals(OpenToday(different = day), OpenToday.of(opened))
        }
    }

    @Test
    fun `yes carries its day and the meals it named`() {
        for (yes in listOf(EveningYes(day, emptyList()), EveningYes(day, listOf(KnownMeal.of(breakfast), KnownMeal("m2", "Tea & toast", "18:30", 9))))) {
            assertEquals(yes, EveningYes.of(yes.putInto(Intent(app, ReminderReceiver::class.java))))
        }
        assertNull(EveningYes.of(Intent().setData(EnergyTap(day, 1, null).toUri())))
        assertNull(EnergyTap.of(EveningYes(day, emptyList()).putInto(Intent()).data))
        assertNull(OpenToday.of(Intent(Intent.ACTION_MAIN)))
    }

    @Test
    fun `a tap carries its day, the value and what was marked`() {
        for (tap in listOf(EnergyTap(day, -3, null), EnergyTap(day, 0, 0), EnergyTap(day, 3, -2))) assertEquals(tap, EnergyTap.of(tap.toUri()))
        assertNull(EnergyTap.of(null))
        assertNull(EnergyTap.of(android.net.Uri.parse("mcas://pair?v=1")))
    }

    @Test
    fun `every value can be read out`() {
        val view = view(ReminderNotification.build(app, day, day, EnergyNote.Open, 1_000), big = false)
        assertEquals("−3 · very bad", view.findViewById<View>(R.id.energy_m3).contentDescription)
        assertEquals("+3 · very good", view.findViewById<View>(R.id.energy_p3).contentDescription)
    }

    @Test
    fun `the scale has the colours of the app, light and dark`() {
        val fields = listOf(R.color.energy_m3, R.color.energy_m2, R.color.energy_m1, R.color.energy_0, R.color.energy_p1, R.color.energy_p2, R.color.energy_p3)
        for (dark in listOf(false, true)) {
            RuntimeEnvironment.setQualifiers(if (dark) "+night" else "+notnight")
            for ((color, level) in fields.zip(ReminderNotification.LEVELS)) {
                val expected = EnergyColors.of(level, dark)
                assertEquals(expected.toArgb(), app.getColor(color), "$level, dark: $dark")
                val text = if (level == -3 || level == 3) R.color.on_energy_strong else R.color.on_energy
                assertEquals(contrastText(expected).toArgb(), app.getColor(text), "text on $level, dark: $dark")
            }
        }
    }

    @Test
    fun `the phone says whether it shows notifications`() {
        val notifier = AndroidReminderNotifier(app)
        ReminderNotification.createChannel(app)
        assertTrue(notifier.allowed)
        shadowOf(notifications).setNotificationsEnabled(false)
        assertFalse(notifier.allowed)
    }

    @Test
    fun `what waits is tried again as soon as there is a network, until it is saved`() {
        val results = ArrayDeque(listOf(false, true))
        var runs = 0
        val factory = object : WorkerFactory() {
            override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters): ListenableWorker =
                EnergyWorker(appContext, workerParameters) {
                    runs++
                    results.removeFirst()
                }
        }
        WorkManagerTestInitHelper.initializeTestWorkManager(app, Configuration.Builder().setWorkerFactory(factory).setExecutor(SynchronousExecutor()).build())
        val retry = WorkManagerEnergyRetry(app)
        retry.schedule()
        retry.schedule()
        fun job(): WorkInfo = WorkManager.getInstance(app).getWorkInfosForUniqueWork(WorkManagerEnergyRetry.NAME).get().single()
        assertEquals(NetworkType.CONNECTED, job().constraints.requiredNetworkType)
        assertEquals(0, runs, "no network")
        val driver = WorkManagerTestInitHelper.getTestDriver(app)!!
        driver.setAllConstraintsMet(job().id)
        assertEquals(1, runs)
        assertEquals(WorkInfo.State.ENQUEUED, job().state, "still not saved: once more")
        driver.setAllConstraintsMet(job().id)
        driver.setInitialDelayMet(job().id)
        assertEquals(2, runs)
        assertEquals(WorkInfo.State.SUCCEEDED, job().state)
    }
}
