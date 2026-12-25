package io.github.kaleb233.mcas.ui.standing

import androidx.test.core.app.ApplicationProvider
import com.mcas.core.api.MedicationDefDto
import com.mcas.core.api.ScheduleDto
import com.mcas.core.api.StandingIntakeDto
import io.github.kaleb233.mcas.FakeApi
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale
import kotlin.test.assertEquals

/** Doses, times and rhythms in words (texts in English). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-rGB")
class StandingTextsTest {
    private val res = ApplicationProvider.getApplicationContext<android.content.Context>().resources
    private val catalog = FakeApi.CATALOG.copy(medications = listOf(MedicationDefDto("cet", "Cetirizine", "mg", 10.0, 1, true, "H1", false, null, null, 1, 0, 0)))

    private fun phase(times: List<String> = emptyList(), perDay: Int? = times.size.takeIf { it > 0 }, everyDays: Int = 1) =
        ScheduleDto("p1", "cet", "2026-11-01", null, 10.0, perDay, 7, null, 1, 0, 0, times, everyDays)

    @Test
    fun `a plan reads the same on a phone with a twelve-hour clock`() {
        assertEquals("10 mg · 08:00, 22:00", StandingTexts(res, Locale.UK).plan(phase(listOf("08:00", "22:00")), "mg"))
        assertEquals("10 mg · 10:00 pm · weekly", StandingTexts(res, Locale.UK, is24 = false).plan(phase(listOf("22:00"), everyDays = 7), "mg").replace('\u202f', ' '))
        assertEquals("10 mg · every 28 days", StandingTexts(res, Locale.UK).plan(phase(everyDays = 28), "mg"))
    }

    /** For the emergency card: nothing that is known may be missing there. */
    @Test
    fun `how often, with and without intakes per day`() {
        val texts = StandingTexts(res, Locale.UK)
        assertEquals(listOf("2× daily", "1×, every 2 days", "every 28 days", null), listOf(phase(perDay = 2), phase(perDay = 1, everyDays = 2), phase(everyDays = 28), phase()).map(texts::often))
    }

    /** The dose was changed the evening before a reaction: that is what the person looks for. */
    @Test
    fun `the summary names every dose that was planned`() {
        fun intake(at: Long, dose: Double, taken: Boolean = true) = StandingIntakeDto("cet", "p$dose", "2026-11-20", "08:00", at, taken, dose.takeIf { taken }, dose, "08:00", 0)
        val texts = StandingTexts(res, Locale.UK)
        assertEquals("Cetirizine 10 mg (once), Cetirizine 20 mg (2 times) · all as planned", texts.summary(listOf(intake(3, 20.0), intake(1, 10.0), intake(2, 20.0)), catalog))
        assertEquals("Cetirizine 10 mg (once), Cetirizine 20 mg (1 of 2)", texts.summary(listOf(intake(1, 10.0), intake(2, 20.0), intake(3, 20.0, taken = false)), catalog))
    }
}
