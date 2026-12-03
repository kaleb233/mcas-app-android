package io.github.kaleb233.mcas.ui.profile

import com.mcas.core.Rules
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.FoodDto
import com.mcas.core.api.MedicationDefDto
import com.mcas.core.api.ProfileContactDto
import com.mcas.core.api.ProfileDiagnosisDto
import com.mcas.core.api.ProfileDoctorDto
import com.mcas.core.api.ProfileDto
import com.mcas.core.api.ProfileInput
import com.mcas.core.api.ProfileIntoleranceDto
import com.mcas.core.api.ProfileMedicationDto
import io.github.kaleb233.mcas.FakeApi
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The form's rules mirror the server's (`Rules.Profile`); nothing here suggests a diagnosis or a dose. */
class ProfileDraftsTest {
    private val today = LocalDate.of(2026, 11, 20)

    private val empty = ProfileInput(
        name = null, birthDate = null, bloodType = null, diagnoses = emptyList(), intolerances = emptyList(), emergencyMeds = emptyList(),
        contacts = emptyList(), doctors = emptyList(), emergencyPlan = null, emergencyPlanAuthor = null, emergencyPlanDate = null,
        anesthesiaNotes = null, notes = null, baseRev = 0,
    )

    private fun medication(id: String, name: String, kind: String?, active: Boolean = true, brand: String? = null, dose: Double? = 0.3) =
        MedicationDefDto(id, name, "mg", dose, 0, active, kind, true, brand, null, 1, 0, 0)

    private fun food(name: String, tolerance: String) =
        FoodDto(name.lowercase(), name, "OTHER", false, false, true, null, false, false, tolerance, null, 1, 0, 0)

    @Test
    fun `cleaning trims, drops rows left empty and keeps rows that were started`() {
        val cleaned = empty.copy(
            name = "  Alex Example ",
            bloodType = " ",
            diagnoses = listOf(ProfileDiagnosisDto("  ", "CONFIRMED", " "), ProfileDiagnosisDto(" ", "SUSPECTED", "2025")),
            emergencyMeds = listOf(ProfileMedicationDto("", " Adrenaline pen ", " ", " as in the plan ")),
            contacts = listOf(ProfileContactDto(" ", " ", " "), ProfileContactDto(" Sam ", " ", "+49 170 0000000 ")),
            doctors = listOf(ProfileDoctorDto("Dr. Example", " ", null, " ")),
            notes = "\n",
        ).cleaned()

        assertEquals("Alex Example", cleaned.name)
        assertEquals(null, cleaned.bloodType)
        assertEquals(listOf(ProfileDiagnosisDto("", "SUSPECTED", "2025")), cleaned.diagnoses, "a started row stays and is reported")
        assertEquals(listOf(ProfileMedicationDto(null, "Adrenaline pen", null, "as in the plan")), cleaned.emergencyMeds)
        assertEquals(listOf(ProfileContactDto("Sam", null, "+49 170 0000000")), cleaned.contacts)
        assertEquals(listOf(ProfileDoctorDto("Dr. Example", null, null, null)), cleaned.doctors)
        assertEquals(null, cleaned.notes)
    }

    @Test
    fun `started rows need their required fields`() {
        val issues = empty.copy(
            diagnoses = listOf(ProfileDiagnosisDto("MCAS", "SUSPECTED", null), ProfileDiagnosisDto("", "CONFIRMED", "2025")),
            emergencyMeds = listOf(ProfileMedicationDto(null, "", "0.3 mg", null)),
            intolerances = listOf(ProfileIntoleranceDto("", "DRUG", "hives", true)),
            contacts = listOf(ProfileContactDto("Sam", null, ""), ProfileContactDto("", "partner", "+49 1")),
            doctors = listOf(ProfileDoctorDto("", "Allergology", null, null)),
        ).cleaned().issues(today)

        assertEquals(
            setOf(
                ProfileIssue(ProfileField.DiagnosisText, FieldProblem.Missing, 1),
                ProfileIssue(ProfileField.MedicationName, FieldProblem.Missing, 0),
                ProfileIssue(ProfileField.Substance, FieldProblem.Missing, 0),
                ProfileIssue(ProfileField.ContactPhone, FieldProblem.Missing, 0),
                ProfileIssue(ProfileField.ContactName, FieldProblem.Missing, 1),
                ProfileIssue(ProfileField.DoctorName, FieldProblem.Missing, 0),
            ),
            issues,
        )
    }

    @Test
    fun `lengths are those of Rules Profile, counted after trimming`() {
        val exact = empty.copy(
            name = " " + "x".repeat(Rules.Profile.NAME_MAX) + " ",
            emergencyPlan = "p".repeat(Rules.Profile.PLAN_MAX),
            contacts = listOf(ProfileContactDto("n".repeat(Rules.Profile.PERSON_MAX), "r".repeat(Rules.Profile.RELATION_MAX), "1".repeat(Rules.Profile.PHONE_MAX))),
        ).cleaned()
        assertEquals(emptySet(), exact.issues(today))

        val over = exact.copy(
            name = "x".repeat(Rules.Profile.NAME_MAX + 1),
            emergencyPlan = "p".repeat(Rules.Profile.PLAN_MAX + 1),
            contacts = listOf(ProfileContactDto("Sam", "r".repeat(Rules.Profile.RELATION_MAX + 1), "1")),
            notes = "n".repeat(Rules.Profile.NOTES_MAX + 1),
        )
        assertEquals(
            setOf(
                ProfileIssue(ProfileField.Name, FieldProblem.TooLong),
                ProfileIssue(ProfileField.Plan, FieldProblem.TooLong),
                ProfileIssue(ProfileField.Relation, FieldProblem.TooLong, 0),
                ProfileIssue(ProfileField.Notes, FieldProblem.TooLong),
            ),
            over.issues(today),
        )
        assertEquals(Rules.Profile.NOTES_MAX, ProfileField.Notes.max)
    }

    @Test
    fun `dates run from 1900 until today`() {
        assertEquals(emptySet(), empty.copy(birthDate = Rules.Profile.EARLIEST_DATE, emergencyPlanDate = today.toString()).issues(today))
        assertEquals(
            setOf(ProfileIssue(ProfileField.BirthDate, FieldProblem.Date), ProfileIssue(ProfileField.PlanDate, FieldProblem.Date)),
            empty.copy(birthDate = "1899-12-31", emergencyPlanDate = today.plusDays(1).toString()).issues(today),
        )
        assertEquals(setOf(ProfileIssue(ProfileField.BirthDate, FieldProblem.Date)), empty.copy(birthDate = "12.04.1990").issues(today))
    }

    @Test
    fun `a change is what differs after cleaning, the base aside`() {
        val stored = ProfileDto(
            "Alex", null, "A+", emptyList(), emptyList(), emptyList(), listOf(ProfileContactDto("Sam", null, "+49 1")), emptyList(),
            null, null, null, null, null, 7, 1,
        )
        val draft = stored.toInput()
        assertEquals(7, draft.baseRev)
        assertFalse(changed(stored, draft))
        assertFalse(changed(stored, draft.copy(name = " Alex ", notes = " ", baseRev = 0)))
        assertTrue(changed(stored, draft.copy(bloodType = null)))
        assertTrue(changed(stored, draft.copy(contacts = draft.contacts + ProfileContactDto("Kim", null, ""))))
    }

    @Test
    fun `the catalogue lends active emergency medication by name, never a dose`() {
        val catalog = FakeApi.CATALOG.copy(
            medications = listOf(
                medication("adrenaline", "Adrenaline", "EMERGENCY", brand = "Pen"),
                medication("old", "Old pen", "EMERGENCY", active = false),
                medication("cetirizine", "Cetirizine", "H1"),
                medication("linked", "Prednisolone", "EMERGENCY"),
            ),
        )
        val existing = listOf(ProfileMedicationDto("linked", "Prednisolone", "50 mg", null))
        assertEquals(
            listOf(ProfileMedicationDto("adrenaline", "Adrenaline (Pen)", dose = null, instructions = null)),
            emergencyMedsFromCatalog(catalog, existing),
        )
    }

    @Test
    fun `foods marked avoid become food intolerances, not marked severe`() {
        val catalog: CatalogDto = FakeApi.CATALOG.copy(
            foods = listOf(food("Parmesan", "AVOID"), food("Red wine", "AVOID"), food("Rice", "SAFE"), food("Peanuts", "TESTING")),
        )
        val existing = listOf(ProfileIntoleranceDto(" red WINE ", "FOOD", "flush", true))
        assertEquals(listOf(ProfileIntoleranceDto("Parmesan", "FOOD", null, severe = false)), intolerancesFromFoods(catalog, existing))
    }
}
