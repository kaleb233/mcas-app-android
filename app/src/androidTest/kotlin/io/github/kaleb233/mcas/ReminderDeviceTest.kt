package io.github.kaleb233.mcas

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.mcas.core.api.Endpoints
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.data.ReminderSetting
import io.github.kaleb233.mcas.data.SessionState
import io.github.kaleb233.mcas.data.reminder.DataStoreReminderStore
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
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * The reminder as a person meets it, on a real Android: the notification in the shade with its scale, drawn by the system
 * and not by the app, and a tap on it that saves the value on this phone without opening the app. The app is the installed
 * one, in standalone mode. The pictures of the shade are kept with the test's results.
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

    private suspend fun energy(): Int? =
        app.graph.session.connection!!.api.get(Endpoints.day, path = mapOf("date" to day.toString())).dailyLog?.energyLevel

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
        val found = device.wait(Until.findObject(By.text(text)), TIMEOUT)
        picture(if (found == null) "missing" else "shade-${pictures++}")
        return assertNotNull(found, "“$text” is not in the notification shade")
    }

    private fun picture(name: String) {
        val folder = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir") ?: return
        device.takeScreenshot(File(folder, "android-${Build.VERSION.SDK_INT}-$name.png"))
    }

    private var pictures = 1

    @Test
    fun aTapInTheShadeSavesTheValue() {
        assertNull(runBlocking { energy() })
        // The alarm's broadcast; when it comes is up to Android.
        app.sendBroadcast(Intent(app, ReminderReceiver::class.java))
        device.executeShellCommand("cmd statusbar expand-notifications")
        shown(app.getString(if (day == LocalDate.now()) R.string.energy_today else R.string.energy_yesterday))

        shown("+1").click()
        shown(app.getString(R.string.reminder_saved, "+1 · " + app.getString(R.string.energy_p1)))
        assertEquals(1, runBlocking { energy() })

        // A slip is put right on the same scale.
        shown("−2").click()
        shown(app.getString(R.string.reminder_saved, "−2 · " + app.getString(R.string.energy_m2)))
        assertEquals(-2, runBlocking { energy() })

        // Answered in the app, it goes.
        app.graph.reminder.settled(day)
        val gone = runBlocking { withTimeoutOrNull(TIMEOUT) { while (notifications.activeNotifications.isNotEmpty()) delay(100) } }
        assertNotNull(gone, "the notification stays")
    }

    private companion object {
        const val TIMEOUT = 20_000L
    }
}
