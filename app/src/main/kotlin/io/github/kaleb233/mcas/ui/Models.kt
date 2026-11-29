package io.github.kaleb233.mcas.ui

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.vector.ImageVector
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.Tone
import java.time.LocalDate
import java.time.LocalTime

// What the screens show. Phase 3b fills these from synthetic samples; from 3c on the view models build them from
// the server's DTOs (core).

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

data class TimelineItem(
    val time: LocalTime,
    val kind: EntryKind,
    val title: String,
    val details: String? = null,
    val tone: Tone = kind.tone,
)

data class TodayState(
    val date: LocalDate,
    /** The current day (header leaves out the year within the current year; "next day" stops here). */
    val today: LocalDate,
    val energy: Int?,
    val symptomFree: Boolean,
    val weightMorningKg: Double?,
    val sleepStart: LocalTime?,
    val fluidsMl: Int,
    val meals: Int,
    val wakes: Int,
    val timeline: List<TimelineItem>,
    val offline: Boolean = false,
)

data class ContainerChoice(val name: String, val volumeMl: Int)

data class DrinkState(val containers: List<ContainerChoice>, val selected: Int?, val volumeMl: String, val time: LocalTime, val note: String)

/** One symptom chip: catalogue key (seed) or own name, organ system and the chosen severity (0 = not picked). */
data class SymptomChoice(val seedKey: String?, val name: String?, val organSystem: String, val severity: Int)

data class SymptomState(val choices: List<SymptomChoice>, val onset: LocalTime, val approximate: Boolean)

data class SuspectChoice(val label: String, val hoursBefore: Int, val tone: Tone, val selected: Boolean, val flag: String? = null)

data class ReactionDraftState(val start: LocalTime, val grade: Int, val suspects: List<SuspectChoice>)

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

data class CatalogCounts(val foods: Int, val medications: Int, val tags: Int, val containers: Int, val symptoms: Int)

data class MoreState(
    val serverUrl: String,
    val certificateChecked: Boolean,
    val deviceName: String,
    val version: String,
    val catalogs: CatalogCounts,
)

data class PairState(
    val https: Boolean,
    val address: String,
    val code: String,
    val deviceName: String,
    val skipCertificateCheck: Boolean,
)
