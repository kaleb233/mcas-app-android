package io.github.kaleb233.mcas.ui

import android.content.res.Resources
import androidx.annotation.StringRes
import io.github.kaleb233.mcas.R

/** Localized names of the seeded symptoms (core `SeedCatalog.symptoms`); a renamed symptom shows its own name. */
val SYMPTOM_LABELS: Map<String, Int> = mapOf(
    "flush" to R.string.symptom_flush,
    "itching" to R.string.symptom_itching,
    "hives" to R.string.symptom_hives,
    "angioedema" to R.string.symptom_angioedema,
    "rash" to R.string.symptom_rash,
    "dermatographism" to R.string.symptom_dermatographism,
    "abdominal_pain" to R.string.symptom_abdominal_pain,
    "diarrhea" to R.string.symptom_diarrhea,
    "nausea" to R.string.symptom_nausea,
    "bloating" to R.string.symptom_bloating,
    "reflux" to R.string.symptom_reflux,
    "vomiting" to R.string.symptom_vomiting,
    "tachycardia" to R.string.symptom_tachycardia,
    "palpitations" to R.string.symptom_palpitations,
    "dizziness" to R.string.symptom_dizziness,
    "presyncope" to R.string.symptom_presyncope,
    "nasal_congestion" to R.string.symptom_nasal_congestion,
    "runny_nose" to R.string.symptom_runny_nose,
    "throat_tightness" to R.string.symptom_throat_tightness,
    "dyspnea" to R.string.symptom_dyspnea,
    "wheezing" to R.string.symptom_wheezing,
    "headache" to R.string.symptom_headache,
    "brain_fog" to R.string.symptom_brain_fog,
    "fatigue" to R.string.symptom_fatigue,
    "anxiety" to R.string.symptom_anxiety,
    "insomnia" to R.string.symptom_insomnia,
    "tingling" to R.string.symptom_tingling,
    "joint_pain" to R.string.symptom_joint_pain,
    "muscle_pain" to R.string.symptom_muscle_pain,
    "bone_pain" to R.string.symptom_bone_pain,
    "temperature" to R.string.symptom_temperature,
    "eye_itching" to R.string.symptom_eye_itching,
    "malaise" to R.string.symptom_malaise,
)

@StringRes
fun organLabel(system: String): Int = when (system) {
    "SKIN" -> R.string.organ_skin
    "GI" -> R.string.organ_gi
    "CARDIO" -> R.string.organ_cardio
    "RESPIRATORY" -> R.string.organ_respiratory
    "NEURO" -> R.string.organ_neuro
    "MUSCULOSKELETAL" -> R.string.organ_musculoskeletal
    "GENERAL" -> R.string.organ_general
    else -> R.string.organ_other
}

@StringRes
fun gradeLabel(grade: Int): Int = when (grade) {
    1 -> R.string.grade_1
    2 -> R.string.grade_2
    3 -> R.string.grade_3
    else -> R.string.grade_4
}

@StringRes
fun gradeHint(grade: Int): Int = when (grade) {
    1 -> R.string.grade_hint_1
    2 -> R.string.grade_hint_2
    3 -> R.string.grade_hint_3
    else -> R.string.grade_hint_4
}

/** The grade in one word, where its number stands beside it. */
@StringRes
fun gradeWord(grade: Int): Int = when (grade) {
    1 -> R.string.grade_word_1
    2 -> R.string.grade_word_2
    3 -> R.string.grade_word_3
    else -> R.string.grade_word_4
}

@StringRes
fun severityLabel(severity: Int): Int = when (severity) {
    1 -> R.string.severity_1
    2 -> R.string.severity_2
    else -> R.string.severity_3
}

@StringRes
fun energyLabel(level: Int): Int = when (level) {
    -3 -> R.string.energy_m3
    -2 -> R.string.energy_m2
    -1 -> R.string.energy_m1
    0 -> R.string.energy_0
    1 -> R.string.energy_p1
    2 -> R.string.energy_p2
    else -> R.string.energy_p3
}

/** "+1 · okay": a value of the energy scale in words, with a real minus sign. */
fun energyText(res: Resources, level: Int): String = "${energyNumber(level)} · ${res.getString(energyLabel(level))}"

/** "+1", "−2" */
fun energyNumber(level: Int): String = if (level > 0) "+$level" else "$level".replace('-', '−')
