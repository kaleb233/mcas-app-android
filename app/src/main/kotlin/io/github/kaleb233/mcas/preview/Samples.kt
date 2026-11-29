package io.github.kaleb233.mcas.preview

import android.content.res.Resources
import com.mcas.core.SeedCatalog
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.designsystem.theme.DomainTones
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.ui.CatalogCounts
import io.github.kaleb233.mcas.ui.ContainerChoice
import io.github.kaleb233.mcas.ui.Diagnosis
import io.github.kaleb233.mcas.ui.DrinkState
import io.github.kaleb233.mcas.ui.EmergencyMedication
import io.github.kaleb233.mcas.ui.EmergencyProfile
import io.github.kaleb233.mcas.ui.EntryKind
import io.github.kaleb233.mcas.ui.HistoryDay
import io.github.kaleb233.mcas.ui.HistoryState
import io.github.kaleb233.mcas.ui.Intolerance
import io.github.kaleb233.mcas.ui.IntoleranceKind
import io.github.kaleb233.mcas.ui.MoreState
import io.github.kaleb233.mcas.ui.PairState
import io.github.kaleb233.mcas.ui.Person
import io.github.kaleb233.mcas.ui.ReactionDraftState
import io.github.kaleb233.mcas.ui.ReactionItem
import io.github.kaleb233.mcas.ui.SYMPTOM_LABELS
import io.github.kaleb233.mcas.ui.SuspectChoice
import io.github.kaleb233.mcas.ui.SymptomChoice
import io.github.kaleb233.mcas.ui.SymptomState
import io.github.kaleb233.mcas.ui.TimelineItem
import io.github.kaleb233.mcas.ui.TodayState
import io.github.kaleb233.mcas.ui.gradeLabel
import io.github.kaleb233.mcas.ui.severityLabel
import java.time.LocalDate
import java.time.LocalTime

/**
 * Synthetic data for the design review (phase 3b): the screenshot tests and the preview APK show these. Nothing here
 * comes from real records. What a person would type in themselves (foods, names) follows the UI language.
 */
class Samples(private val res: Resources) {
    private val de = res.configuration.locales[0].language == "de"

    private fun t(id: Int, vararg args: Any): String = res.getString(id, *args)

    private fun symptom(key: String, severity: Int): String = "${t(SYMPTOM_LABELS.getValue(key))} · ${t(severityLabel(severity))}"

    private fun pick(german: String, english: String) = if (de) german else english

    /** A seeded symptom with its organ system, as a reaction card lists it. */
    private fun sym(key: String, severity: Int): Triple<String, String, Int> =
        Triple(t(SYMPTOM_LABELS.getValue(key)), SeedCatalog.symptoms.first { it.key == key }.organSystem, severity)

    fun today(offline: Boolean = false, empty: Boolean = false): TodayState = TodayState(
        date = TODAY,
        today = TODAY,
        energy = if (empty) null else 1,
        symptomFree = false,
        weightMorningKg = if (empty) null else 64.2,
        sleepStart = if (empty) null else LocalTime.of(23, 15),
        fluidsMl = if (empty) 0 else 900,
        meals = if (empty) 0 else 2,
        wakes = if (empty) 0 else 1,
        offline = offline,
        timeline = if (empty) emptyList() else listOf(
            TimelineItem(LocalTime.of(3, 53), EntryKind.Night, "${t(R.string.timeline_woke_up)} · 150 ml"),
            TimelineItem(LocalTime.of(7, 5), EntryKind.Medication, "Cetirizin 10 mg"),
            TimelineItem(LocalTime.of(7, 31), EntryKind.Meal, pick("Haferflocken, Heidelbeeren", "Oats, blueberries"), pick("Klein · frisch", "Small · fresh")),
            TimelineItem(LocalTime.of(10, 0), EntryKind.Drink, pick("Glas · 250 ml", "Glass · 250 ml")),
            TimelineItem(LocalTime.of(12, 15), EntryKind.Meal, pick("Reis, Hähnchen, Zucchini", "Rice, chicken, courgette"), pick("Groß · frisch", "Large · fresh")),
            TimelineItem(LocalTime.of(12, 20), EntryKind.Drink, pick("Flasche · 500 ml", "Bottle · 500 ml")),
            TimelineItem(LocalTime.of(14, 30), EntryKind.Symptom, symptom("flush", 3), t(R.string.timeline_approx), DomainTones.organ("SKIN")),
            TimelineItem(LocalTime.of(14, 30), EntryKind.Reaction, "${t(gradeLabel(3))} · ${t(R.string.reaction_ongoing)}", tone = DomainTones.grade(3)),
            TimelineItem(LocalTime.of(14, 40), EntryKind.Medication, "Cetirizin 10 mg"),
        ),
    )

    fun drink(): DrinkState = DrinkState(
        containers = listOf(
            ContainerChoice(pick("Glas", "Glass"), 250),
            ContainerChoice(pick("Flasche", "Bottle"), 500),
            ContainerChoice(pick("Tasse", "Cup"), 200),
            ContainerChoice(pick("Becher", "Mug"), 300),
        ),
        selected = 0,
        volumeMl = "250",
        time = LocalTime.of(14, 45),
        note = "",
    )

    fun symptoms(): SymptomState {
        val picked = mapOf("flush" to 3, "itching" to 1, "dyspnea" to 2, "nausea" to 1)
        return SymptomState(
            choices = SeedCatalog.symptoms.sortedBy { it.sortOrder }.sortedBy { ORGANS.indexOf(it.organSystem) }
                .map { SymptomChoice(it.key, null, it.organSystem, picked[it.key] ?: 0) },
            onset = LocalTime.of(14, 30),
            approximate = true,
        )
    }

    fun reactionDraft(grade: Int = 3): ReactionDraftState = ReactionDraftState(
        start = LocalTime.of(14, 30),
        grade = grade,
        suspects = listOf(
            SuspectChoice(pick("Tomate", "Tomato"), 2, Tone.Orange, selected = true, flag = t(R.string.reaction_flag_histamine)),
            SuspectChoice("Parmesan", 2, Tone.Orange, selected = true, flag = t(R.string.reaction_flag_histamine)),
            SuspectChoice(pick("Reis", "Rice"), 2, Tone.Orange, selected = false),
            SuspectChoice(pick("Linsensuppe", "Lentil soup"), 19, Tone.Orange, selected = false, flag = t(R.string.reaction_flag_leftover)),
            SuspectChoice("Stress", 5, DomainTones.tagCategory("TRIGGER"), selected = false),
        ),
    )

    fun history(): HistoryState {
        val energies = listOf(1, 0, -1, 2, 1, null, 0, 1, -2, 1, 2, 2, 0, -1, 1, null, 2, 1, 0, 1)
        val reactionDays = setOf(3, 9, 14, 20)
        val days = energies.mapIndexed { index, energy ->
            val date = LocalDate.of(2026, 11, index + 1)
            date to HistoryDay(date, energy, if (index + 1 in reactionDays) 1 else 0)
        }.toMap()
        return HistoryState(2026, 11, TODAY, days, selected = TODAY, selectedFluidsMl = 900, selectedMeals = 2)
    }

    fun reactions(): List<ReactionItem> = listOf(
        ReactionItem(
            TODAY, LocalTime.of(14, 30), null, 3, listOf("SKIN", "RESPIRATORY"),
            listOf(sym("flush", 3), sym("dyspnea", 2)),
            listOf("Cetirizin 10 mg"), listOf(pick("Tomate", "Tomato"), "Parmesan"),
        ),
        ReactionItem(
            LocalDate.of(2026, 11, 14), LocalTime.of(19, 10), LocalTime.of(21, 0), 2, listOf("GI"),
            listOf(sym("abdominal_pain", 2), sym("nausea", 1)),
            emptyList(), listOf(pick("Rotwein", "Red wine")),
        ),
        ReactionItem(
            LocalDate.of(2026, 11, 9), LocalTime.of(8, 20), LocalTime.of(9, 5), 1, listOf("SKIN"),
            listOf(sym("itching", 1)), emptyList(), emptyList(),
        ),
        ReactionItem(
            LocalDate.of(2026, 11, 3), LocalTime.of(12, 45), LocalTime.of(13, 30), 2, listOf("CARDIO"),
            listOf(sym("tachycardia", 2), sym("dizziness", 1)),
            emptyList(), emptyList(),
        ),
    )

    /** Entered by the (fictional) person; the doses are their own text, as the profile only stores what they type. */
    fun profile(): EmergencyProfile = EmergencyProfile(
        name = pick("Alex Beispiel", "Alex Example"),
        birthDate = LocalDate.of(1990, 3, 12),
        bloodType = "A+",
        diagnoses = listOf(Diagnosis(pick("Mastzellaktivierungssyndrom (MCAS)", "Mast cell activation syndrome (MCAS)"), suspected = false, since = "2025")),
        medications = listOf(
            EmergencyMedication(
                pick("Adrenalin-Autoinjektor", "Adrenaline auto-injector"),
                pick("laut Notfallplan", "as per emergency plan"),
                pick("Nach dem schriftlichen Notfallplan von Dr. Muster", "Following Dr. Muster's written emergency plan"),
            ),
        ),
        intolerances = listOf(
            Intolerance(pick("Acetylsalicylsäure", "Acetylsalicylic acid"), IntoleranceKind.Drug, severe = true),
            Intolerance(pick("Tartrazin (E 102)", "Tartrazine (E 102)"), IntoleranceKind.Excipient, severe = false),
            Intolerance(pick("Histaminreiche Lebensmittel", "High-histamine foods"), IntoleranceKind.Food, severe = false),
        ),
        contacts = listOf(Person(pick("Sam Beispiel", "Sam Example"), pick("Partner/in", "Partner"), "+49 30 0000000")),
        doctors = listOf(Person("Dr. med. A. Muster", pick("Allergologie", "Allergology"), "+49 30 0000001")),
        asOf = TODAY,
    )

    fun more(): MoreState = MoreState(
        serverUrl = "https://mcas.example.org",
        certificateChecked = true,
        deviceName = "Pixel 9",
        version = "0.1.1",
        catalogs = CatalogCounts(foods = 48, medications = 6, tags = 17, containers = 4, symptoms = SeedCatalog.symptoms.size),
    )

    fun pair(): PairState = PairState(https = true, address = "192.168.1.20:8420", code = "", deviceName = "Pixel 9", skipCertificateCheck = true)

    companion object {
        /** The fixed "today" of all samples (same day as the server's test data). */
        val TODAY: LocalDate = LocalDate.of(2026, 11, 20)
        private val ORGANS = com.mcas.core.Rules.ORGAN_SYSTEMS
    }
}
