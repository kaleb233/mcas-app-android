package io.github.kaleb233.mcas

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.mcas.core.api.DayDetailDto
import com.mcas.core.api.Endpoints
import com.mcas.core.api.FoodInput
import com.mcas.core.api.UsualMealInput
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.create
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.data.ReminderSetting
import io.github.kaleb233.mcas.data.SessionState
import io.github.kaleb233.mcas.data.reminder.DataStoreReminderStore
import io.github.kaleb233.mcas.data.reminder.Ratings
import io.github.kaleb233.mcas.data.reminder.ReminderReceiver
import io.github.kaleb233.mcas.data.reminder.ReminderState
import io.github.kaleb233.mcas.data.reminder.ReminderTimes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.regex.Pattern
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * The reminder as a person meets it, on a real Android: the notification in the shade with its scale and the question after
 * it, drawn by the system and not by the app, and taps on it that save the answers on this phone without opening the app.
 * The app is the installed one, in standalone mode. The pictures of the shade are kept with the test's results.
 */
@RunWith(AndroidJUnit4::class)
class ReminderDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as McasApplication
    private val device = UiDevice.getInstance(instrumentation)
    private val notifications = app.getSystemService(NotificationManager::class.java)
    private val store = DataStoreReminderStore(app)
    private val zone = ZoneId.systemDefault()

    /** Its time has just come. */
    private val time = LocalTime.now().minusMinutes(1)
    private lateinit var day: LocalDate

    private fun onMain(work: suspend () -> Unit) = runBlocking { withContext(Dispatchers.Main) { work() } }

    private val api: McasApi get() = app.graph.session.connection!!.api

    private fun saved(): DayDetailDto = runBlocking { api.get(Endpoints.day, path = mapOf("date" to day.toString())) }

    /** "Everything else as usual?", about today or, in the first hours, about yesterday. */
    private val question: String get() = app.getString(if (day == LocalDate.now()) R.string.evening_question else R.string.evening_question_yesterday)

    @Before
    fun setUp() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(app.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        day = ReminderTimes.due(System.currentTimeMillis(), time, zone).day
        onMain {
            app.graph.session.state.first { it != SessionState.Loading }
            assertNull(app.graph.session.startStandalone())
            app.graph.reminder.set(ReminderSetting(on = true, time = time))
            // Switched on, it waits for the next question; here this one is still to come.
            store.update { ReminderState() }
        }
    }

    @After
    fun tearDown() {
        device.executeShellCommand("cmd statusbar collapse")
        onMain {
            app.graph.reminder.set(ReminderSetting(on = false))
            app.graph.session.deleteLocal()
        }
    }

    /** Waits for something the system shows; what was on the screen instead is kept as a picture. */
    private fun shown(text: String): UiObject2 {
        // The question stands below what became of the answer before, in one text.
        val wanted = By.text(Pattern.compile("(.*\\n)?" + Pattern.quote(text)))
        val deadline = SystemClock.uptimeMillis() + TIMEOUT
        var found = device.findObject(wanted)
        while (found == null && SystemClock.uptimeMillis() < deadline) {
            closeMessage()
            found = device.wait(Until.findObject(wanted), 1_000)
        }
        picture(if (found == null) "missing-${pictures++}" else "shade-${pictures++}")
        return assertNotNull(found, "“$text” is not on the screen")
    }

    /** “… isn't responding”: an emulator that has just started says so of its own launcher, on top of the app. Not “Wait”, then it comes back. */
    private fun closeMessage() {
        val close = device.findObject(By.res("android", "aerr_close")) ?: return
        picture("message-${pictures++}")
        close.click()
    }

    private fun picture(name: String) {
        val folder = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir") ?: return
        device.takeScreenshot(File(folder, "android-${Build.VERSION.SDK_INT}-$name.png"))
    }

    private var pictures = 1

    /** The alarm's broadcast; when it comes is up to Android. */
    private fun remind() {
        app.sendBroadcast(Intent(app, ReminderReceiver::class.java))
        device.executeShellCommand("cmd statusbar expand-notifications")
    }

    private fun assertGone() {
        val gone = runBlocking { withTimeoutOrNull(TIMEOUT) { while (notifications.activeNotifications.isNotEmpty()) delay(100) } }
        assertNotNull(gone, "the notification stays")
    }

    @Test
    fun twoTapsInTheShadeSaveTheDay() {
        runBlocking {
            val oats = api.create(Endpoints.foods, FoodInput("Oats")).id
            api.create(Endpoints.usualMeals, UsualMealInput("Breakfast", "00:00", listOf(oats)))
        }
        remind()
        shown(app.getString(if (day == LocalDate.now()) R.string.energy_today else R.string.energy_yesterday))
        shown("+1").click()
        shown(question)
        assertEquals(1, saved().dailyLog?.energyLevel)
        assertEquals(Ratings(), Ratings.of(saved().dailyLog), "nothing is assumed")

        shown(app.getString(R.string.evening_yes)).click()
        shown(app.getString(R.string.evening_saved))
        assertEquals(Ratings(0, 0, 0), Ratings.of(saved().dailyLog))
        assertEquals(1, saved().meals.size)

        // Answered in the app, it goes.
        app.graph.reminder.settled(day)
        assertGone()
    }

    @Test
    fun noInTheShadeOpensTheAppToSayWhatWasDifferent() {
        runBlocking { app.graph.energy.fill(day, 1, seen = null) }
        remind()
        shown(question)
        shown(app.getString(R.string.evening_no)).click()
        shown(app.getString(R.string.evening_form_title))
        assertEquals(Ratings(), Ratings.of(saved().dailyLog))
        assertGone()
        device.pressHome()
    }

    private companion object {
        const val TIMEOUT = 20_000L
    }
}
