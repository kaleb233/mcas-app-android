package io.github.kaleb233.mcas

import android.app.Instrumentation
import android.os.Build
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.io.File
import kotlin.test.assertNotNull

/** What a person sees on a real Android, drawn by the system or by the app. Pictures of it are kept with the results of the [test]. */
class Screen(instrumentation: Instrumentation, private val test: String) {
    private val device = UiDevice.getInstance(instrumentation)
    private var pictures = 1

    fun shell(command: String): String = device.executeShellCommand(command)

    /** Waits for something to show; what was on the screen instead is kept as a picture. */
    fun shown(what: BySelector, name: String = "$what"): UiObject2 {
        val found = find(what)
        picture(if (found == null) "missing" else "shown")
        return assertNotNull(found, "“$name” is not on the screen")
    }

    /** Like [shown], for something that may just as well not come. */
    fun find(what: BySelector, timeout: Long = TIMEOUT): UiObject2? {
        val deadline = SystemClock.uptimeMillis() + timeout
        var found = device.findObject(what)
        while (found == null && SystemClock.uptimeMillis() < deadline) {
            closeMessage()
            found = device.wait(Until.findObject(what), 1_000)
        }
        return found
    }

    /** Until nothing moves any more: what is being unfolded is found before it has its place. */
    fun settle() {
        device.waitForIdle(5_000)
        SystemClock.sleep(1_000)
    }

    /** Unfolds the notification with [title]: its own arrow, for others in the shade have one as well. */
    fun unfold(title: BySelector) {
        settle()
        var row: UiObject2? = shown(title)
        while (row != null) {
            row.findObject(By.res("android", "expand_button"))?.let { return it.click() }
            row = row.parent
        }
    }

    fun gone(what: BySelector): Boolean = device.wait(Until.gone(what), TIMEOUT)

    /** “… isn't responding”: an emulator that has just started says so of its own launcher, on top of the app. Not “Wait”, then it comes back. */
    private fun closeMessage() {
        val close = device.findObject(By.res("android", "aerr_close")) ?: return
        picture("message")
        close.click()
    }

    private fun picture(name: String) {
        val folder = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir") ?: return
        device.takeScreenshot(File(folder, "android-${Build.VERSION.SDK_INT}-$test-$name-${pictures++}.png"))
    }

    fun home() = device.pressHome()

    fun sleep() = device.sleep()

    fun wakeUp() = device.wakeUp()

    fun back() = device.pressBack()

    companion object {
        /** Longer on an emulator without hardware support: `-e timeoutMs 90000`. */
        val TIMEOUT: Long = InstrumentationRegistry.getArguments().getString("timeoutMs")?.toLong() ?: 20_000L
    }
}
