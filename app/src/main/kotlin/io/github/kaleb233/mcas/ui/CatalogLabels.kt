package io.github.kaleb233.mcas.ui

import android.content.res.Resources
import io.github.kaleb233.mcas.R
import com.mcas.core.api.SymptomDefDto

/** A symptom's name: the person's own, or the localised name of a built-in one. */
fun symptomName(def: SymptomDefDto?, res: Resources): String =
    def?.name ?: def?.seedKey?.let(SYMPTOM_LABELS::get)?.let(res::getString) ?: "?"

fun tagCategoryLabel(category: String): Int = when (category) {
    "TRIGGER" -> R.string.tag_category_trigger
    "ACTIVITY" -> R.string.tag_category_activity
    "SYMPTOM" -> R.string.tag_category_symptom
    "ENVIRONMENT" -> R.string.tag_category_environment
    else -> R.string.tag_category_other
}

fun foodCategoryLabel(category: String): Int = when (category) {
    "MEAT" -> R.string.food_category_meat
    "FISH" -> R.string.food_category_fish
    "DAIRY" -> R.string.food_category_dairy
    "GRAIN" -> R.string.food_category_grain
    "VEGETABLE" -> R.string.food_category_vegetable
    "FRUIT" -> R.string.food_category_fruit
    "SWEET" -> R.string.food_category_sweet
    else -> R.string.food_category_other
}

fun mealSizeLabel(size: String): Int = when (size) {
    "SNACK" -> R.string.meal_size_snack
    "SMALL" -> R.string.meal_size_small
    else -> R.string.meal_size_large
}

fun preparationLabel(preparation: String?): Int = when (preparation) {
    "FRESH" -> R.string.meal_prep_fresh
    "LEFTOVER" -> R.string.meal_prep_leftover
    "PROCESSED" -> R.string.meal_prep_processed
    "EATING_OUT" -> R.string.meal_prep_eating_out
    else -> R.string.meal_prep_none
}

fun positionLabel(position: String): Int = when (position) {
    "SUPINE" -> R.string.vitals_position_supine
    "STANDING" -> R.string.vitals_position_standing
    else -> R.string.vitals_position_sitting
}

fun positionInlineLabel(position: String): Int = when (position) {
    "SUPINE" -> R.string.vitals_position_supine_inline
    "STANDING" -> R.string.vitals_position_standing_inline
    else -> R.string.vitals_position_sitting_inline
}

fun toleranceLabel(tolerance: String): Int = when (tolerance) {
    "SAFE" -> R.string.tolerance_safe
    "DOSE_DEPENDENT" -> R.string.tolerance_dose_dependent
    "AVOID" -> R.string.tolerance_avoid
    "TESTING" -> R.string.tolerance_testing
    else -> R.string.tolerance_unknown
}

fun medicationKindLabel(kind: String?): Int = when (kind) {
    null -> R.string.medication_kind_none
    "H1" -> R.string.medication_kind_h1
    "H2" -> R.string.medication_kind_h2
    "STABILIZER" -> R.string.medication_kind_stabilizer
    "LEUKOTRIENE" -> R.string.medication_kind_leukotriene
    "EMERGENCY" -> R.string.medication_kind_emergency
    "SUPPLEMENT" -> R.string.medication_kind_supplement
    else -> R.string.medication_kind_other
}

/** Field names in conflict reports (`X-Mcas-Conflicts`) as the sheet labels them. */
fun conflictFieldLabel(field: String): Int? = when (field) {
    "timestamp", "startTime", "wakeTime", "time" -> R.string.entry_time
    "thirst" -> R.string.evening_thirst
    "nightRating" -> R.string.evening_night_before
    "complaints" -> R.string.evening_complaints
    "endTime" -> R.string.reaction_end
    "volumeMl", "drinkVolumeMl" -> R.string.drink_volume
    "containerId" -> R.string.drink_container
    "isNight" -> R.string.drink_is_night
    "comment" -> R.string.entry_note
    "foodIds" -> R.string.meal_foods
    "size" -> R.string.meal_size
    "preparation" -> R.string.meal_preparation
    "medicationDefId" -> R.string.kind_medication
    "dose" -> R.string.medication_dose
    "tagId" -> R.string.kind_tag
    "symptomDefId" -> R.string.kind_symptom
    "severity" -> R.string.symptom_severity
    "timeApprox" -> R.string.symptom_time_approx
    "durationMin" -> R.string.symptom_duration
    "episodeId" -> R.string.symptom_episode
    "grade" -> R.string.reaction_grade
    "suspectedFoodIds", "suspectedTagIds" -> R.string.reaction_suspects
    "position" -> R.string.vitals_position
    "heartRate" -> R.string.vitals_heart_rate
    "systolic" -> R.string.vitals_systolic
    "diastolic" -> R.string.vitals_diastolic
    "spo2" -> R.string.vitals_spo2
    "name" -> R.string.catalog_name
    "category" -> R.string.catalog_category
    "isActive" -> R.string.catalog_active
    "tolerance" -> R.string.food_tolerance
    "notes" -> R.string.food_notes
    "histamineLevel" -> R.string.food_histamine_level
    "isHistamineRich" -> R.string.food_histamine_rich
    "isLiberator" -> R.string.food_liberator
    "isDaoBlocker" -> R.string.food_dao_blocker
    "isProteinRich" -> R.string.food_protein_rich
    "unit" -> R.string.medication_unit
    "defaultDose" -> R.string.medication_default_dose
    "kind" -> R.string.medication_kind
    "asNeeded" -> R.string.medication_as_needed
    "brand" -> R.string.medication_brand
    "excipients" -> R.string.medication_excipients
    "organSystem" -> R.string.symptom_organ_system
    "taken" -> R.string.field_intake
    "title" -> R.string.trial_what
    "startDate" -> R.string.trial_from
    "endDate" -> R.string.trial_last_day
    "amount" -> R.string.trial_how_much
    "skippedDates" -> R.string.field_skipped_days
    "verdict" -> R.string.trial_verdict
    else -> null
}

/** Names of the profile's fields in a conflict notice ("also changed elsewhere: …"). */
fun profileConflictLabel(field: String): Int? = when (field) {
    "name" -> R.string.profile_name
    "birthDate" -> R.string.profile_birth_date
    "bloodType" -> R.string.profile_blood_type
    "diagnoses" -> R.string.profile_diagnoses
    "intolerances" -> R.string.profile_intolerances
    "emergencyMeds" -> R.string.profile_emergency_meds
    "contacts" -> R.string.profile_contacts
    "doctors" -> R.string.profile_doctors
    "emergencyPlan" -> R.string.profile_plan
    "emergencyPlanAuthor" -> R.string.profile_plan_author
    "emergencyPlanDate" -> R.string.profile_plan_date
    "anesthesiaNotes" -> R.string.profile_anesthesia
    "notes" -> R.string.profile_notes
    else -> null
}
