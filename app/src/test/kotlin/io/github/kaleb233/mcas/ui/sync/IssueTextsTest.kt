package io.github.kaleb233.mcas.ui.sync

import androidx.test.core.app.ApplicationProvider
import com.mcas.core.Ids
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.ContainerDto
import com.mcas.core.api.EpisodeDto
import com.mcas.core.api.FoodDto
import com.mcas.core.api.MedicationDefDto
import com.mcas.core.api.TagDto
import com.mcas.core.store.Row
import com.mcas.core.sync.SyncContent
import com.mcas.core.sync.SyncIssue
import com.mcas.core.sync.SyncQuestion
import com.mcas.core.sync.SyncTables
import io.github.kaleb233.mcas.FakeApi
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.TestData
import kotlinx.serialization.json.Json
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The questions of the sync in words: every field of every table that syncs has a label and reads like on its sheet. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-rGB")
class IssueTextsTest {
    private val res = ApplicationProvider.getApplicationContext<android.content.Context>().resources
    private val flush = Ids.symptomId("flush")
    private val hour = 3_600_000L

    private val catalog: CatalogDto = FakeApi.CATALOG.copy(
        containers = listOf(ContainerDto("glass", "Glass", 250, 0, true, 1, 0, 0)),
        foods = listOf(FoodDto("rice", "Rice", "GRAIN", false, false, true, 0, false, false, "SAFE", null, 1, 0, 0), FoodDto("egg", "Egg", "OTHER", true, false, true, null, false, false, "UNKNOWN", null, 1, 0, 0)),
        tags = listOf(TagDto("stress", "Stress", "TRIGGER", null, 0, true, null, 1, 0, 0)),
        medications = listOf(MedicationDefDto("cet", "Cetirizine", "mg", 10.0, 0, true, "H1", false, null, null, 1, 0, 0)),
    )
    private val episode = EpisodeDto("episode", "2026-11-20", TestData.NOW - hour, null, 2, emptyList(), emptyList(), null, 1, 0, 0)
    private val texts = IssueTexts(res, catalog, TestData.ZONE, Locale.UK, episodes = listOf(episode))

    /** A row of every table with every field filled in. */
    private val filled: Map<String, Row> = mapOf(
        "containers" to mapOf("name" to "Glass", "volumeMl" to 250L, "sortOrder" to 3L, "isActive" to true),
        "food_items" to mapOf(
            "name" to "Rice", "isProteinRich" to true, "isHistamineRich" to false, "category" to "GRAIN", "isActive" to false, "histamineLevel" to 2L,
            "isLiberator" to true, "isDaoBlocker" to false, "tolerance" to "DOSE_DEPENDENT", "notes" to "Basmati",
        ),
        "symptom_defs" to mapOf("seedKey" to "flush", "name" to null, "organSystem" to "SKIN", "sortOrder" to 1L, "isActive" to true),
        "tags" to mapOf("category" to "SYMPTOM", "symptomDefId" to flush, "name" to "Stress", "color" to "#ff0000", "sortOrder" to 1L, "isActive" to true),
        "medication_defs" to mapOf(
            "unit" to "mg", "defaultDose" to 2.5, "brand" to "Example", "excipients" to "Lactose", "name" to "Cetirizine", "sortOrder" to 1L, "isActive" to true,
            "kind" to "H1", "asNeeded" to true,
        ),
        "daily_logs" to mapOf(
            "date" to "2026-11-20", "weightMorningKg" to 70.5, "weightEveningKg" to 71.0, "energyLevel" to -2L, "sleepStartTime" to TestData.NOW, "firstDrinkTime" to TestData.NOW,
            "urinVolumeMl" to 1500L, "urinSG" to 1.015, "comment" to "Slept well", "symptomFree" to true, "thirst" to 1L, "nightRating" to -1L, "complaints" to 0L,
        ),
        "usual_meals" to mapOf("name" to "Breakfast", "time" to "08:00", "foodIds" to listOf("rice", "egg"), "size" to "SMALL", "preparation" to "FRESH"),
        "drink_entries" to mapOf("timestamp" to TestData.NOW, "date" to "2026-11-20", "isNight" to true, "volumeMl" to 250L, "containerId" to "glass", "comment" to "Tea"),
        "meal_entries" to mapOf(
            "timestamp" to TestData.NOW, "date" to "2026-11-20", "size" to "LARGE", "comment" to "Lunch", "preparation" to "LEFTOVER", "foodIds" to listOf("rice", "egg"),
        ),
        "day_tags" to mapOf("timestamp" to TestData.NOW, "date" to "2026-11-20", "tagId" to "stress", "comment" to "Work"),
        "medication_entries" to mapOf("timestamp" to TestData.NOW, "date" to "2026-11-20", "medicationDefId" to "cet", "dose" to 10.0, "comment" to "Evening"),
        "night_entries" to mapOf("wakeTime" to TestData.NOW, "date" to "2026-11-19", "drinkVolumeMl" to 100L, "comment" to "Thirsty"),
        "episodes" to mapOf(
            "startTime" to TestData.NOW, "endTime" to TestData.NOW + hour, "date" to "2026-11-20", "grade" to 2L, "suspectedFoodIds" to listOf("egg"),
            "suspectedTagIds" to listOf("stress"), "comment" to "After lunch",
        ),
        "symptom_entries" to mapOf(
            "timestamp" to TestData.NOW, "date" to "2026-11-20", "timeApprox" to true, "symptomDefId" to flush, "severity" to 3L, "durationMin" to 30L,
            "episodeId" to "episode", "comment" to "Face",
        ),
        "medication_schedules" to mapOf(
            "medicationDefId" to "cet", "startDate" to "2026-11-01", "endDate" to "2026-11-18", "countsFrom" to TestData.NOW, "countsUntil" to TestData.NOW, "paused" to true,
            "dose" to 10.0, "times" to Json.parseToJsonElement("""["08:00","22:00"]"""), "timesPerDay" to 2L, "everyDays" to 2L, "rampUpDays" to 14L, "comment" to "Trial",
        ),
        "intake_exceptions" to mapOf("medicationDefId" to "cet", "date" to "2026-11-20", "time" to "22:00", "taken" to true, "dose" to 5.0),
        "trials" to mapOf(
            "kind" to "MEDICATION", "foodItemId" to null, "medicationDefId" to "cet", "title" to null, "dose" to 10.0, "times" to Json.parseToJsonElement("""["08:00"]"""), "everyDays" to 2L,
            "startDate" to "2026-11-10", "endDate" to "2026-11-14", "beginsAt" to TestData.NOW, "endsAt" to TestData.NOW + hour, "amount" to "1 portion", "time" to "12:30", "skippedDates" to listOf("2026-11-12"), "verdict" to "UNCLEAR",
            "safetyConfirmedAt" to TestData.NOW, "safetyConfirmedFor" to listOf("e1:3"), "held" to true, "comment" to "With water",
        ),
        "vital_entries" to mapOf(
            "timestamp" to TestData.NOW, "date" to "2026-11-20", "heartRate" to 88L, "systolic" to 120L, "diastolic" to 80L, "spo2" to 98L, "position" to "SITTING", "comment" to "Rested",
        ),
        "profile" to mapOf(
            "emergencyPlan" to "Lie down", "emergencyPlanAuthor" to "Dr Example", "emergencyPlanDate" to "2026-10-01", "name" to "Alex Example", "birthDate" to "1990-05-04",
            "bloodType" to "A+",
            "diagnoses" to Json.parseToJsonElement("""[{"text":"MCAS","status":"CONFIRMED","since":"2024"},{"text":"Asthma","status":"SUSPECTED","since":null}]"""),
            "intolerances" to Json.parseToJsonElement("""[{"substance":"Ibuprofen","kind":"DRUG","reaction":"Hives","severe":true}]"""),
            "emergencyMeds" to Json.parseToJsonElement("""[{"medicationDefId":null,"name":"Epinephrine","dose":"0.3 mg","instructions":"Thigh"}]"""),
            "contacts" to Json.parseToJsonElement("""[{"name":"Sam Example","relation":"partner","phone":"+49 30 0000000"}]"""),
            "doctors" to Json.parseToJsonElement("""[{"name":"Dr Example","specialty":"Allergology","phone":null,"address":null}]"""),
            "anesthesiaNotes" to "Premedication", "notes" to "None",
        ),
    )

    private fun table(name: String) = SyncTables.byName(name)!!

    private fun value(name: String, group: String, vararg changes: Pair<String, Any?>) = texts.value(table(name), group, filled.getValue(name) + changes)

    private fun issue(name: String, question: SyncQuestion? = null, fields: Set<String> = emptySet(), phoneDeleted: Boolean = false, serverDeleted: Boolean = false) = SyncIssue(
        table(name), "id", question, fields, null, null, SyncContent(filled.getValue(name), phoneDeleted), TestData.NOW, SyncContent(filled.getValue(name), serverDeleted), TestData.NOW, "web",
    )

    @Test
    fun `every field has a label and a value in words`() {
        val order = res.getString(R.string.field_order)
        val empty = res.getString(R.string.settle_empty_value)
        for (table in SyncTables.all) {
            val row = filled.getValue(table.name)
            assertEquals(table.fields.toSet(), row.keys, "${table.name}: a new field needs a text here")
            for (group in table.groups.keys) {
                val label = texts.label(table, group)
                assertEquals(group == "sortOrder", label == order, "${table.name}.$group has no label")
                val value = texts.value(table, group, row)
                if (group != "seedKey") assertFalse(Regex("[A-Z]{3,}_?[A-Z]*").containsMatchIn(value.replace("MCAS", "")), "${table.name}.$group: $value")
                assertFalse(value == empty, "${table.name}.$group is filled in")
                // Nothing entered, or a field an older server does not know.
                assertTrue(texts.value(table, group, emptyMap()).isNotBlank(), "${table.name}.$group")
            }
        }
    }

    @Test
    fun `values that belong together are shown together`() {
        assertEquals("250 ml · Glass", value("drink_entries", "volumeMl"))
        assertEquals("Fri 20 Nov, 07:30 · Night", value("drink_entries", "timestamp"))
        assertEquals("250 ml", value("drink_entries", "volumeMl", "containerId" to null))
        assertEquals("Cetirizine 10\u00a0mg · 08:00 · every 2 days", value("trials", "kind"))
        assertEquals("Cetirizine 10\u00a0mg · 08:00", value("trials", "kind", "everyDays" to 1L))
        assertEquals("10 Nov 2026 – 14 Nov 2026 · started at 07:30 · ended at 08:30", value("trials", "startDate"))
        assertEquals("10 Nov 2026 – 14 Nov 2026", value("trials", "startDate", "beginsAt" to null, "endsAt" to null))
        assertEquals("1 portion at 12:30", value("trials", "amount"))
        assertEquals("Cetirizine · 10 mg", value("medication_entries", "medicationDefId"))
        assertEquals("Flushing · severe · 30 min", value("symptom_entries", "symptomDefId"))
        assertEquals("Fri 20 Nov, 06:30", value("symptom_entries", "episodeId"))
        assertEquals("a reaction", value("symptom_entries", "episodeId", "episodeId" to "unknown"))
        assertEquals("Pulse 88 · BP 120/80 · SpO₂ 98 % · sitting", value("vital_entries", "heartRate"))
        assertEquals("Rice, Egg", value("meal_entries", "foodIds"))
        assertEquals("08:00" to "Rice, Egg", value("usual_meals", "time") to value("usual_meals", "foodIds"))
        assertEquals(listOf("more", "better", "as usual"), listOf("thirst", "nightRating", "complaints").map { value("daily_logs", it) })
        assertEquals("Fri 20 Nov, 07:30 – 08:30", value("episodes", "startTime"))
        assertEquals("Fri 20 Nov, 07:30 – Sat 21 Nov, 07:30", value("episodes", "startTime", "endTime" to TestData.NOW + 24 * hour))
        assertEquals("Fri 20 Nov, 07:30 – ongoing", value("episodes", "startTime", "endTime" to null))
        assertEquals("2.5 mg", value("medication_defs", "unit"))
        assertEquals("mg", value("medication_defs", "unit", "defaultDose" to null))
        assertEquals("Symptom · Flushing", value("tags", "category"))
        assertEquals("Flushing", value("symptom_defs", "name"))
        assertEquals("archived", value("food_items", "isActive"))
        assertEquals("Fri 20 Nov · without a time", value("day_tags", "timestamp", "timestamp" to null))
        assertEquals("MCAS · confirmed · 2024\nAsthma · suspected", value("profile", "diagnoses"))
        assertEquals("Ibuprofen · Severe · Hives", value("profile", "intolerances"))
        assertEquals("Lie down\nby Dr Example\n1 Oct 2026", value("profile", "emergencyPlan"))
        assertEquals("empty", value("drink_entries", "comment", "comment" to null))
        assertEquals("1 Nov 2026 – 18 Nov 2026 · switched off", value("medication_schedules", "startDate"))
        assertEquals("from 1 Nov 2026", value("medication_schedules", "startDate", "endDate" to null, "paused" to false, "countsUntil" to 0L))
        assertEquals("10 mg · 08:00, 22:00 · every 2 days", value("medication_schedules", "dose"))
        assertEquals("5 mg", value("intake_exceptions", "taken"))
        assertEquals("left out", value("intake_exceptions", "taken", "taken" to false, "dose" to null))
        assertEquals("as planned", value("intake_exceptions", "taken", "dose" to null))
    }

    @Test
    fun `an entry is told by its kind, its content and its time`() {
        fun head(issue: SyncIssue) = texts.head(issue).let { listOf(it.kind, it.title, it.time) }
        assertEquals(listOf("Drink", "250 ml · Glass", "Fri 20 Nov, 07:30"), head(issue("drink_entries")))
        assertEquals(listOf("Night", null, "Fri 20 Nov, 07:30"), head(issue("night_entries")))
        assertEquals(listOf("Foods", "Rice", null), head(issue("food_items")))
        assertEquals(listOf("Usual meals", "Breakfast", null), head(issue("usual_meals")))
        assertEquals(listOf("Check-in", null, "Fri 20 Nov"), head(issue("daily_logs")))
        assertEquals(listOf("Profile", null, null), head(issue("profile")))
        assertEquals(listOf("Regular medication", "Cetirizine", "1 Nov 2026 – 18 Nov 2026 · switched off"), head(issue("medication_schedules")))
        assertEquals(listOf("Regular medication", "Cetirizine", "Fri 20 Nov, 22:00"), head(issue("intake_exceptions")))
    }

    @Test
    fun `two plans for the same days say what to do`() {
        fun refused(code: String) = SyncIssue(
            table("medication_schedules"), "id", SyncQuestion.REJECTED, emptySet(), code, "overlaps the phase from 2026-11-01",
            SyncContent(filled.getValue("medication_schedules"), false), TestData.NOW, null, null, null,
        )
        assertEquals("Overlaps another phase of this medication.", texts.reason(refused("schedule_overlap")))
        assertTrue("change where one of them begins or ends" in texts.explanation(refused("schedule_overlap")))
        assertEquals(res.getString(R.string.settle_rejected_text), texts.explanation(refused("validation")))
    }

    @Test
    fun `what happened and who did it`() {
        assertEquals("Changed differently: Amount, Note", texts.summary(issue("drink_entries", fields = linkedSetOf("volumeMl", "comment"))))
        for (question in SyncQuestion.entries) assertTrue(texts.summary(issue("drink_entries", question)).isNotBlank())
        assertEquals("changed: Fri 20 Nov, 07:30, web app", texts.changed(TestData.NOW, "web"))
        assertEquals("deleted: Fri 20 Nov, 07:30, another device", texts.changed(TestData.NOW, "device:x", deleted = true, own = "device:y"))
        assertEquals("changed: Fri 20 Nov, 07:30, this phone", texts.changed(TestData.NOW, "device:y", own = "device:y"))
        assertEquals("changed: Fri 20 Nov, 07:30", texts.changed(TestData.NOW, null))
    }

    @Test
    fun `an overview leaves out what says nothing`() {
        val food = SyncContent(
            filled.getValue("food_items") + mapOf("isHistamineRich" to false, "isActive" to true, "tolerance" to "UNKNOWN", "notes" to null, "histamineLevel" to null), false,
        )
        assertEquals(listOf("Name", "high protein", "Category", "Liberator"), texts.lines(table("food_items"), food).map { it.label })
        assertEquals(listOf("Date and time", "Amount", "Note"), texts.lines(table("drink_entries"), SyncContent(filled.getValue("drink_entries"), false)).map { it.label })
    }
}
