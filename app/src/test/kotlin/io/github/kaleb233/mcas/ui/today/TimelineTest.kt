package io.github.kaleb233.mcas.ui.today

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.mcas.core.api.DayDetailDto
import com.mcas.core.api.DrinkDto
import com.mcas.core.api.MedicationDefDto
import com.mcas.core.api.StandingIntakeDto
import io.github.kaleb233.mcas.FakeApi
import io.github.kaleb233.mcas.TestData
import io.github.kaleb233.mcas.designsystem.theme.Tone
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale
import kotlin.test.assertEquals

/** What the day shows of the regular medication, which counts without an entry (texts in English). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-rGB")
class TimelineTest {
    private val res = ApplicationProvider.getApplicationContext<Context>().resources
    private val catalog = FakeApi.CATALOG.copy(medications = listOf(MedicationDefDto("cet", "Cetirizine", "mg", 10.0, 1, true, "H1", false, null, null, 1, 0, 0)))

    private fun at(time: String) = LocalDate.of(2026, 11, 20).atTime(LocalTime.parse(time)).atZone(TestData.ZONE).toInstant().toEpochMilli()

    private fun intake(time: String, taken: Boolean = true, dose: Double = 10.0) =
        StandingIntakeDto("cet", "p1", "2026-11-20", time, at(time), taken, dose.takeIf { taken }, 10.0, time, 0)

    private fun day(vararg intakes: StandingIntakeDto) = DayDetailDto(
        "2026-11-20", null, listOf(DrinkDto("d1", "2026-11-20", at("09:00"), null, 250, false, null, 1, 0, 0)), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(),
        emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), intakes.toList(),
    )

    private fun rows(vararg intakes: StandingIntakeDto) = timeline(day(*intakes), catalog, TestData.ZONE, res, Locale.UK, now = at("12:00"))

    @Test
    fun `each intake stands at its time, in grey until then`() {
        assertEquals(
            listOf(
                listOf("08:00", "Cetirizine 10 mg", "Regular medication · counts as taken", Tone.Grape, false, "cet"),
                listOf("09:00", "250 ml", null, Tone.Blue, false, null),
                listOf("22:00", "Cetirizine 10 mg", "Regular medication · counts as taken by itself at 22:00", Tone.Gray, true, "cet"),
            ),
            rows(intake("22:00"), intake("08:00")).map { listOf(it.at.toLocalTime().toString(), it.title, it.details, it.tone, it.later, it.medicationId) },
        )
    }

    @Test
    fun `what was different says so, before its time as well`() {
        assertEquals(
            listOf(
                listOf("Cetirizine 10 mg", "Regular medication · left out", Tone.Orange),
                listOf("Cetirizine 5 mg", "Regular medication · 5 mg instead of 10 mg", Tone.Orange),
                listOf("Cetirizine 10 mg", "Regular medication · left out", Tone.Orange),
            ),
            rows(intake("08:00", taken = false), intake("11:00", dose = 5.0), intake("22:00", taken = false)).filter { it.medicationId != null }.map { listOf(it.title, it.details, it.tone) },
        )
    }
}
