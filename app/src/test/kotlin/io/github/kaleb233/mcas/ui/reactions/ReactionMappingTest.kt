package io.github.kaleb233.mcas.ui.reactions

import androidx.test.core.app.ApplicationProvider
import com.mcas.core.Ids
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.DayTagDto
import com.mcas.core.api.EpisodeDto
import com.mcas.core.api.EpisodeSummaryDto
import com.mcas.core.api.FoodDto
import com.mcas.core.api.MealDto
import com.mcas.core.api.MedicationDefDto
import com.mcas.core.api.MedicationEntryDto
import com.mcas.core.api.StandingIntakeDto
import com.mcas.core.api.SymptomEntryDto
import com.mcas.core.api.TagDto
import com.mcas.core.api.TimelineDto
import io.github.kaleb233.mcas.FakeApi
import io.github.kaleb233.mcas.TestData
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.ui.EntryKind
import io.github.kaleb233.mcas.ui.standing.StandingTexts
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What the reaction screens show, from the server's summary and the timeline (texts in English). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-rGB")
class ReactionMappingTest {
    private val res = ApplicationProvider.getApplicationContext<android.content.Context>().resources
    private val hour = 3_600_000L
    private val start = TestData.NOW
    private val flush = Ids.symptomId("flush")
    private val dyspnea = Ids.symptomId("dyspnea")

    private val catalog: CatalogDto = FakeApi.CATALOG.copy(
        foods = listOf(
            FoodDto("tomato", "Tomato", "VEGETABLE", false, true, true, 2, false, false, "UNKNOWN", null, 1, 0, 0),
            FoodDto("rice", "Rice", "GRAIN", false, false, true, 0, false, false, "AVOID", null, 1, 0, 0),
        ),
        tags = listOf(
            TagDto("stress", "Stress", "TRIGGER", null, 0, true, null, 1, 0, 0),
            TagDto("itch", "Itchy", "SYMPTOM", null, 0, true, null, 1, 0, 0),
        ),
        medications = listOf(MedicationDefDto("cet", "Cetirizine", "mg", 10.0, 1, true, "H1", false, null, null, 1, 0, 0)),
    )

    private fun episode(grade: Int) = EpisodeDto("e1", "2026-11-20", start, start + hour, grade, listOf("tomato"), listOf("stress"), null, 3, 0, 0)

    private val timeline = TimelineDto(
        start - 24 * hour, start + 3 * hour,
        meals = listOf(MealDto("m1", "2026-11-20", start - 2 * hour - hour / 2, "LARGE", "LEFTOVER", null, listOf("tomato", "rice"), 1, 0, 0)),
        drinks = emptyList(),
        medications = listOf(MedicationEntryDto("x1", "2026-11-20", start + hour / 2, "cet", 10.0, null, 1, 0, 0)),
        dayTags = listOf(
            DayTagDto("t1", "2026-11-20", "stress", start - 5 * hour, null, 1, 0, 0),
            DayTagDto("t2", "2026-11-20", "itch", start - hour, null, 1, 0, 0),
            DayTagDto("t3", "2026-11-20", "stress", null, null, 1, 0, 0),
        ),
        nightEntries = emptyList(),
        symptoms = listOf(
            SymptomEntryDto("s1", "2026-11-20", start, false, flush, 1, null, "e1", null, 1, 0, 0),
            SymptomEntryDto("s2", "2026-11-20", start + hour / 4, true, flush, 3, null, "e1", null, 1, 0, 0),
            SymptomEntryDto("s3", "2026-11-20", start + hour / 2, false, dyspnea, 2, null, null, null, 1, 0, 0),
        ),
        episodes = emptyList(),
        dailyLogs = emptyList(),
        shiftedNightIds = emptyList(),
        vitals = emptyList(),
    )

    @Test
    fun `airways make a mild reaction one to discuss with a doctor, whatever the server says`() {
        val summary = EpisodeSummaryDto(episode(1), listOf("s3"), listOf(dyspnea), emptyList(), critical = false)
        val overview = reactionOverview(summary, catalog, TestData.ZONE, res, Locale.UK)
        assertEquals(listOf("RESPIRATORY"), overview.organs)
        assertTrue(overview.doctor)
    }

    @Test
    fun `the server's cluster flag counts too, and grade 3 always`() {
        val skinOnly = EpisodeSummaryDto(episode(2), listOf("s1"), listOf(flush), emptyList(), critical = true)
        assertTrue(reactionOverview(skinOnly, catalog, TestData.ZONE, res, Locale.UK).doctor)
        val severe = EpisodeSummaryDto(episode(3), emptyList(), emptyList(), emptyList(), critical = false)
        assertTrue(reactionOverview(severe, catalog, TestData.ZONE, res, Locale.UK).doctor)
        val mild = EpisodeSummaryDto(episode(2), listOf("s1"), listOf(flush), emptyList(), critical = false)
        assertFalse(reactionOverview(mild, catalog, TestData.ZONE, res, Locale.UK).doctor)
    }

    @Test
    fun `the detail knows severities and medication from the timeline, the list only the kinds`() {
        val summary = EpisodeSummaryDto(episode(2), listOf("s1", "s2"), listOf(flush), listOf("x1"))
        val list = reactionOverview(summary, catalog, TestData.ZONE, res, Locale.UK)
        assertEquals(listOf(ReactionSymptom("Flushing", "SKIN", null)), list.symptoms)
        assertEquals(emptyList(), list.medications)
        val detail = reactionOverview(summary, catalog, TestData.ZONE, res, Locale.UK, timeline)
        assertEquals(listOf(ReactionSymptom("Flushing", "SKIN", 3)), detail.symptoms, "the strongest entry of each symptom")
        assertEquals(listOf("Cetirizine 10 mg"), detail.medications)
        assertEquals(listOf("Tomato", "Stress"), detail.suspects)
        assertEquals(listOf("Rice"), reactionOverview(summary, catalog, TestData.ZONE, res, Locale.UK, suspects = Suspects(listOf("rice"), emptyList())).suspects)
    }

    @Test
    fun `the history is newest first, foods and timed tags can be marked, symptom tags cannot`() {
        val rows = reactionHistory(timeline, catalog, start, TestData.ZONE, res, Locale.UK)
        assertEquals(rows.sortedByDescending { it.at }, rows)
        val meal = rows.single { it.kind == EntryKind.Meal }
        assertEquals(listOf("Tomato", "Rice"), meal.chips.map { it.name })
        assertEquals(listOf("high histamine"), meal.chips[0].flags)
        assertEquals(listOf("avoid"), meal.chips[1].flags)
        assertEquals("leftovers", meal.note)
        assertEquals(150 * 60_000L, meal.beforeMs)
        val tags = rows.filter { it.kind == EntryKind.Tag }
        assertEquals(2, tags.size, "a tag without time is not part of the history")
        assertEquals(listOf("stress"), tags.flatMap { it.chips }.map { it.id })
        assertEquals("Itchy", tags.single { it.chips.isEmpty() }.text)
        val symptoms = rows.filter { it.kind == EntryKind.Symptom }
        assertEquals("Time approximate", symptoms.single { it.text!!.startsWith("Flushing · severe") }.note)
        assertTrue(symptoms.all { it.beforeMs <= 0 })
    }

    @Test
    fun `of the regular medication only what went differently is an entry of its own`() {
        fun intake(time: String, at: Long, taken: Boolean = true, dose: Double? = 10.0) = StandingIntakeDto("cet", "p1", "2026-11-20", time, at, taken, dose, 10.0, time, 0)
        val intakes = listOf(
            intake("22:00", start - 9 * hour), intake("04:00", start - 3 * hour, taken = false, dose = null), intake("05:00", start - 2 * hour, dose = 5.0),
        )
        val rows = reactionHistory(timeline.copy(standing = intakes), catalog, start, TestData.ZONE, res, Locale.UK)
        assertEquals(
            listOf("Cetirizine 10 mg" to null, "Cetirizine 5 mg instead of 10 mg" to Tone.Orange, "Cetirizine left out" to Tone.Orange),
            rows.filter { it.kind == EntryKind.Medication }.map { it.text to it.tone.takeIf { tone -> tone == Tone.Orange } },
        )
        assertEquals("Cetirizine 10 mg (2 of 3)", StandingTexts(res, Locale.UK).summary(intakes, catalog))
    }

    @Test
    fun `hours before as in the web app`() {
        assertEquals("2.5", hoursText(150 * 60_000L, Locale.UK))
        assertEquals("2", hoursText(2 * hour, Locale.UK))
        assertEquals("2,5", hoursText(150 * 60_000L, Locale.GERMANY))
        assertEquals("13", hoursText(13 * hour + 20 * 60_000L, Locale.UK))
    }
}
