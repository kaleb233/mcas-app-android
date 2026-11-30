package io.github.kaleb233.mcas.ui

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.vector.ImageVector
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.Tone
import java.time.LocalDate
import java.time.LocalTime

// What the screens of phase 3c-2 show (history, reactions, emergency card); their designs were approved in 3b and
// get their data then. Client-mode screens of 3c-1 take their state from their view models.

/** The eight entry kinds of the journal with icon and colour family (as in the web app's timeline). */
enum class EntryKind(val icon: ImageVector, val tone: Tone, @StringRes val label: Int) {
    Drink(TablerIcons.Cup, Tone.Blue, R.string.kind_drink),
    Meal(TablerIcons.ToolsKitchen2, Tone.Orange, R.string.kind_meal),
    Medication(TablerIcons.Pill, Tone.Grape, R.string.kind_medication),
    Tag(TablerIcons.Tag, Tone.Teal, R.string.kind_tag),
    Night(TablerIcons.Zzz, Tone.Indigo, R.string.kind_night),
    Symptom(TablerIcons.Stethoscope, Tone.Pink, R.string.kind_symptom),
    Reaction(TablerIcons.AlertTriangle, Tone.Red, R.string.kind_reaction),

    // Cyan instead of the web's pink: in the quick-add grid it would sit next to two other reds/pinks.
    Vitals(TablerIcons.Heartbeat, Tone.Cyan, R.string.kind_vitals),
}

data class HistoryDay(val date: LocalDate, val energy: Int?, val reactions: Int)

data class HistoryState(
    val year: Int,
    val month: Int,
    val today: LocalDate,
    val days: Map<LocalDate, HistoryDay>,
    val selected: LocalDate,
    val selectedFluidsMl: Int,
    val selectedMeals: Int,
)

data class ReactionItem(
    val date: LocalDate,
    val start: LocalTime,
    val end: LocalTime?,
    val grade: Int,
    val organs: List<String>,
    /** Symptom label, organ system and severity 1–3. */
    val symptoms: List<Triple<String, String, Int>>,
    val medications: List<String>,
    val suspects: List<String>,
)

data class Diagnosis(val text: String, val suspected: Boolean, val since: String?)

data class EmergencyMedication(val name: String, val dose: String?, val instructions: String?)

enum class IntoleranceKind(@StringRes val label: Int) { Drug(R.string.card_kind_drug), Excipient(R.string.card_kind_excipient), Food(R.string.card_kind_food) }

data class Intolerance(val substance: String, val kind: IntoleranceKind, val severe: Boolean)

data class Person(val name: String, val role: String?, val phone: String?)

data class EmergencyProfile(
    val name: String,
    val birthDate: LocalDate,
    val bloodType: String?,
    val diagnoses: List<Diagnosis>,
    val medications: List<EmergencyMedication>,
    val intolerances: List<Intolerance>,
    val contacts: List<Person>,
    val doctors: List<Person>,
    val asOf: LocalDate,
)

