package io.github.kaleb233.mcas.ui.profile

import com.mcas.core.Rules
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.ProfileContactDto
import com.mcas.core.api.ProfileDiagnosisDto
import com.mcas.core.api.ProfileDoctorDto
import com.mcas.core.api.ProfileDto
import com.mcas.core.api.ProfileInput
import com.mcas.core.api.ProfileIntoleranceDto
import com.mcas.core.api.ProfileMedicationDto
import java.time.LocalDate

/** A field of the profile form; [max] is its length limit from `Rules.Profile` (counted after trimming). */
enum class ProfileField(val max: Int) {
    Name(Rules.Profile.NAME_MAX),
    BirthDate(DATE_LENGTH),
    DiagnosisText(Rules.Profile.DIAGNOSIS_MAX),
    DiagnosisSince(Rules.Profile.SINCE_MAX),
    MedicationName(Rules.Profile.MEDICATION_MAX),
    Dose(Rules.Profile.DOSE_MAX),
    Instructions(Rules.Profile.INSTRUCTIONS_MAX),
    Plan(Rules.Profile.PLAN_MAX),
    PlanAuthor(Rules.Profile.PLAN_AUTHOR_MAX),
    PlanDate(DATE_LENGTH),
    Substance(Rules.Profile.SUBSTANCE_MAX),
    Reaction(Rules.Profile.REACTION_MAX),
    Anesthesia(Rules.Profile.ANESTHESIA_MAX),
    ContactName(Rules.Profile.PERSON_MAX),
    Relation(Rules.Profile.RELATION_MAX),
    ContactPhone(Rules.Profile.PHONE_MAX),
    DoctorName(Rules.Profile.PERSON_MAX),
    Specialty(Rules.Profile.SPECIALTY_MAX),
    DoctorPhone(Rules.Profile.PHONE_MAX),
    Address(Rules.Profile.ADDRESS_MAX),
    Notes(Rules.Profile.NOTES_MAX),
}

private const val DATE_LENGTH = 10

enum class FieldProblem {
    /** A row was started but its required field is empty. */
    Missing,
    TooLong,

    /** Before 1900 or in the future. */
    Date,
}

/** What is wrong with [field]; [index] is the row of a list, -1 for a single field. */
data class ProfileIssue(val field: ProfileField, val problem: FieldProblem, val index: Int = -1)

/** The form's starting point: what is stored, as an input with the stored rev as base. */
fun ProfileDto.toInput(): ProfileInput = ProfileInput(
    name = name,
    birthDate = birthDate,
    bloodType = bloodType,
    diagnoses = diagnoses,
    intolerances = intolerances,
    emergencyMeds = emergencyMeds,
    contacts = contacts,
    doctors = doctors,
    emergencyPlan = emergencyPlan,
    emergencyPlanAuthor = emergencyPlanAuthor,
    emergencyPlanDate = emergencyPlanDate,
    anesthesiaNotes = anesthesiaNotes,
    notes = notes,
    baseRev = rev,
)

private fun String?.orNull(): String? = this?.trim()?.takeIf { it.isNotEmpty() }

private fun allBlank(vararg values: String?) = values.all { it.isNullOrBlank() }

/**
 * Trims every text and drops rows left completely empty (as the web app's `cleanInput`). A row that was started stays,
 * even without its required field, and is reported by [issues] instead of being dropped silently.
 */
fun ProfileInput.cleaned(): ProfileInput = copy(
    name = name.orNull(),
    birthDate = birthDate.orNull(),
    bloodType = bloodType.orNull(),
    diagnoses = diagnoses.filterNot { allBlank(it.text, it.since) }.map { it.copy(text = it.text.trim(), since = it.since.orNull()) },
    intolerances = intolerances.filterNot { allBlank(it.substance, it.reaction) }
        .map { it.copy(substance = it.substance.trim(), reaction = it.reaction.orNull()) },
    emergencyMeds = emergencyMeds.filterNot { allBlank(it.name, it.dose, it.instructions) }.map {
        it.copy(medicationDefId = it.medicationDefId?.takeIf(String::isNotBlank), name = it.name.trim(), dose = it.dose.orNull(), instructions = it.instructions.orNull())
    },
    contacts = contacts.filterNot { allBlank(it.name, it.relation, it.phone) }
        .map { ProfileContactDto(it.name.trim(), it.relation.orNull(), it.phone.trim()) },
    doctors = doctors.filterNot { allBlank(it.name, it.specialty, it.phone, it.address) }
        .map { ProfileDoctorDto(it.name.trim(), it.specialty.orNull(), it.phone.orNull(), it.address.orNull()) },
    emergencyPlan = emergencyPlan.orNull(),
    emergencyPlanAuthor = emergencyPlanAuthor.orNull(),
    emergencyPlanDate = emergencyPlanDate.orNull(),
    anesthesiaNotes = anesthesiaNotes.orNull(),
    notes = notes.orNull(),
)

/**
 * What the server would refuse, checked with the shared `Rules.Profile` on a [cleaned] input: required fields of
 * started rows, lengths, and dates from 1900 until [today]. Status, kind and blood type come from fixed choices.
 */
fun ProfileInput.issues(today: LocalDate): Set<ProfileIssue> = buildSet {
    fun text(value: String?, field: ProfileField, index: Int = -1, required: Boolean = false) {
        when {
            value.isNullOrEmpty() -> if (required) add(ProfileIssue(field, FieldProblem.Missing, index))
            value.length > field.max -> add(ProfileIssue(field, FieldProblem.TooLong, index))
        }
    }

    fun date(value: String?, field: ProfileField) {
        if (value == null) return
        val date = runCatching { LocalDate.parse(value) }.getOrNull()
        if (date == null || date.isAfter(today) || value < Rules.Profile.EARLIEST_DATE) add(ProfileIssue(field, FieldProblem.Date))
    }

    text(name, ProfileField.Name)
    date(birthDate, ProfileField.BirthDate)
    diagnoses.forEachIndexed { i, it ->
        text(it.text, ProfileField.DiagnosisText, i, required = true)
        text(it.since, ProfileField.DiagnosisSince, i)
    }
    emergencyMeds.forEachIndexed { i, it ->
        text(it.name, ProfileField.MedicationName, i, required = true)
        text(it.dose, ProfileField.Dose, i)
        text(it.instructions, ProfileField.Instructions, i)
    }
    text(emergencyPlan, ProfileField.Plan)
    text(emergencyPlanAuthor, ProfileField.PlanAuthor)
    date(emergencyPlanDate, ProfileField.PlanDate)
    intolerances.forEachIndexed { i, it ->
        text(it.substance, ProfileField.Substance, i, required = true)
        text(it.reaction, ProfileField.Reaction, i)
    }
    text(anesthesiaNotes, ProfileField.Anesthesia)
    contacts.forEachIndexed { i, it ->
        text(it.name, ProfileField.ContactName, i, required = true)
        text(it.relation, ProfileField.Relation, i)
        text(it.phone, ProfileField.ContactPhone, i, required = true)
    }
    doctors.forEachIndexed { i, it ->
        text(it.name, ProfileField.DoctorName, i, required = true)
        text(it.specialty, ProfileField.Specialty, i)
        text(it.phone, ProfileField.DoctorPhone, i)
        text(it.address, ProfileField.Address, i)
    }
    text(notes, ProfileField.Notes)
}

/** Whether [draft] differs from what is stored (the base rev aside), compared after cleaning both. */
fun changed(stored: ProfileDto, draft: ProfileInput): Boolean = stored.toInput().cleaned().copy(baseRev = 0) != draft.cleaned().copy(baseRev = 0)

/**
 * Emergency medication of the catalogue not listed yet, as the web app takes it over: name (and brand) only, never the
 * catalogue's default dose (ADR 0015) – the dose is what the person copies from the plan of their doctor.
 */
fun emergencyMedsFromCatalog(catalog: CatalogDto, existing: List<ProfileMedicationDto>): List<ProfileMedicationDto> {
    val known = existing.mapNotNull { it.medicationDefId }.toSet()
    return catalog.medications
        .filter { it.kind == "EMERGENCY" && it.isActive && it.id !in known }
        .map { ProfileMedicationDto(medicationDefId = it.id, name = it.brand?.let { brand -> "${it.name} ($brand)" } ?: it.name, dose = null, instructions = null) }
}

/** Foods the person marked "avoid", not listed yet: food intolerances, never marked severe (the person decides). */
fun intolerancesFromFoods(catalog: CatalogDto, existing: List<ProfileIntoleranceDto>): List<ProfileIntoleranceDto> {
    val known = existing.map { it.substance.trim().lowercase() }.toSet()
    return catalog.foods
        .filter { it.tolerance == "AVOID" && it.name.trim().lowercase() !in known }
        .map { ProfileIntoleranceDto(substance = it.name, kind = "FOOD", reaction = null, severe = false) }
}

/** New rows: a diagnosis is confirmed, an intolerance a drug, until the person picks otherwise. */
val NEW_DIAGNOSIS = ProfileDiagnosisDto(text = "", status = "CONFIRMED", since = null)
val NEW_INTOLERANCE = ProfileIntoleranceDto(substance = "", kind = "DRUG", reaction = null, severe = false)
val NEW_MEDICATION = ProfileMedicationDto(medicationDefId = null, name = "", dose = null, instructions = null)
val NEW_CONTACT = ProfileContactDto(name = "", relation = null, phone = "")
val NEW_DOCTOR = ProfileDoctorDto(name = "", specialty = null, phone = null, address = null)
