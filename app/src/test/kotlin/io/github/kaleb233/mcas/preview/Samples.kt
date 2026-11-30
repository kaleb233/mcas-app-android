package io.github.kaleb233.mcas.preview

import android.content.res.Resources
import com.mcas.core.Ids
import com.mcas.core.SeedCatalog
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.ContainerDto
import com.mcas.core.api.DailyLogDto
import com.mcas.core.api.DayDetailDto
import com.mcas.core.api.DayTagDto
import com.mcas.core.api.DrinkDto
import com.mcas.core.api.EpisodeDto
import com.mcas.core.api.FoodDto
import com.mcas.core.api.InfoDto
import com.mcas.core.api.MealDto
import com.mcas.core.api.MedicationDefDto
import com.mcas.core.api.MedicationEntryDto
import com.mcas.core.api.NightEntryDto
import com.mcas.core.api.SymptomDefDto
import com.mcas.core.api.SymptomEntryDto
import com.mcas.core.api.TagDto
import com.mcas.core.api.VitalDto
import io.github.kaleb233.mcas.client.LiveState
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.ServerAddress
import io.github.kaleb233.mcas.client.TrustMode
import io.github.kaleb233.mcas.data.AppSettings
import io.github.kaleb233.mcas.data.ServerStatus
import io.github.kaleb233.mcas.data.StoredPairing
import io.github.kaleb233.mcas.ui.Diagnosis
import io.github.kaleb233.mcas.ui.EmergencyMedication
import io.github.kaleb233.mcas.ui.EmergencyProfile
import io.github.kaleb233.mcas.ui.EntryKind
import io.github.kaleb233.mcas.ui.HistoryDay
import io.github.kaleb233.mcas.ui.HistoryState
import io.github.kaleb233.mcas.ui.Intolerance
import io.github.kaleb233.mcas.ui.IntoleranceKind
import io.github.kaleb233.mcas.ui.Person
import io.github.kaleb233.mcas.ui.ReactionItem
import io.github.kaleb233.mcas.ui.SYMPTOM_LABELS
import io.github.kaleb233.mcas.ui.entry.DrinkDraft
import io.github.kaleb233.mcas.ui.entry.EntryTime
import io.github.kaleb233.mcas.ui.entry.EntryUiState
import io.github.kaleb233.mcas.ui.entry.Issue
import io.github.kaleb233.mcas.ui.entry.MealDraft
import io.github.kaleb233.mcas.ui.entry.MedicationDraft
import io.github.kaleb233.mcas.ui.entry.NightDraft
import io.github.kaleb233.mcas.ui.entry.ReactionDraft
import io.github.kaleb233.mcas.ui.entry.SuspectOption
import io.github.kaleb233.mcas.ui.entry.SymptomDraft
import io.github.kaleb233.mcas.ui.entry.TagDraft
import io.github.kaleb233.mcas.ui.entry.VitalDraft
import io.github.kaleb233.mcas.ui.more.MoreData
import io.github.kaleb233.mcas.ui.setup.PairForm
import io.github.kaleb233.mcas.ui.setup.PairUiState
import io.github.kaleb233.mcas.ui.today.TodayData
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * Synthetic data for the screenshot tests: catalogue and day as the server would send them, so the screens run
 * through the same mapping as in the app. Nothing here comes from real records; what a person types in themselves
 * (foods, names) follows the UI language.
 */
class Samples(private val res: Resources) {
    private val de = res.configuration.locales[0].language == "de"

    private fun t(id: Int, vararg args: Any): String = res.getString(id, *args)

    private fun pick(german: String, english: String) = if (de) german else english

    private fun at(time: String, date: LocalDate = TODAY): Long = date.atTime(LocalTime.parse(time)).atZone(ZONE).toInstant().toEpochMilli()

    private fun id(name: String) = Ids.uuidV5(Ids.SEED_NAMESPACE, "sample:$name").toString()

    private val created = at("06:00")

    fun catalog(): CatalogDto = CatalogDto(
        containers = listOf(
            ContainerDto(id("glass"), pick("Glas", "Glass"), 250, 1, true, 1, created, created),
            ContainerDto(id("bottle"), pick("Flasche", "Bottle"), 500, 2, true, 1, created, created),
            ContainerDto(id("cup"), pick("Tasse", "Cup"), 200, 3, true, 1, created, created),
        ),
        foods = listOf(
            food("rice", pick("Reis", "Rice"), "GRAIN"),
            food("chicken", pick("Hähnchen", "Chicken"), "MEAT"),
            food("courgette", pick("Zucchini", "Courgette"), "VEGETABLE"),
            food("oats", pick("Haferflocken", "Oats"), "GRAIN"),
            food("blueberries", pick("Heidelbeeren", "Blueberries"), "FRUIT"),
            food("tomato", pick("Tomate", "Tomato"), "VEGETABLE", histamine = true),
            food("parmesan", "Parmesan", "DAIRY", histamine = true),
        ),
        tags = listOf(
            tag("stress", "Stress", "TRIGGER"),
            tag("walk", pick("Spaziergang", "Walk"), "ACTIVITY"),
            tag("heat", pick("Hitze", "Heat"), "ENVIRONMENT"),
        ),
        medications = listOf(
            MedicationDefDto(id("cetirizine"), pick("Cetirizin", "Cetirizine"), "mg", 10.0, 1, true, "H1", false, null, null, 1, created, created),
            MedicationDefDto(id("famotidine"), pick("Famotidin", "Famotidine"), "mg", 20.0, 2, true, "H2", false, null, null, 1, created, created),
        ),
        symptoms = SeedCatalog.symptoms.map { seed ->
            SymptomDefDto(Ids.symptomId(seed.key), seed.key, null, seed.organSystem, seed.sortOrder, true, 1, created, created)
        },
        labTests = emptyList(),
    )

    private fun food(key: String, name: String, category: String, histamine: Boolean = false) =
        FoodDto(id(key), name, category, false, histamine, true, null, false, false, "UNKNOWN", null, 1, created, created)

    private fun tag(key: String, name: String, category: String) = TagDto(id(key), name, category, null, 0, true, null, 1, created, created)

    fun day(empty: Boolean = false): DayDetailDto {
        val date = TODAY.toString()
        if (empty) return DayDetailDto(date, null, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
        return DayDetailDto(
            date = date,
            dailyLog = DailyLogDto(
                Ids.dailyLogId(date), date, 64.2, null, 1, at("23:15"), null, null, 1.015, null, null, 4, created, created,
            ),
            drinks = listOf(
                DrinkDto(id("d1"), date, at("10:00"), id("glass"), 250, false, null, 1, created, created),
                DrinkDto(id("d2"), date, at("12:20"), id("bottle"), 500, false, null, 1, created, created),
            ),
            meals = listOf(
                MealDto(id("m1"), date, at("07:31"), "SMALL", "FRESH", null, listOf(id("oats"), id("blueberries")), 1, created, created),
                MealDto(id("m2"), date, at("12:15"), "LARGE", "FRESH", null, listOf(id("rice"), id("chicken"), id("courgette")), 1, created, created),
            ),
            medications = listOf(
                MedicationEntryDto(id("x1"), date, at("07:05"), id("cetirizine"), 10.0, null, 1, created, created),
                MedicationEntryDto(id("x2"), date, at("14:40"), id("cetirizine"), 10.0, null, 1, created, created),
            ),
            dayTags = listOf(DayTagDto(id("t1"), date, id("walk"), null, null, 1, created, created)),
            nightEntries = listOf(NightEntryDto(id("n1"), date, at("03:53", TODAY.plusDays(1)), 150, null, 1, created, created)),
            symptoms = listOf(SymptomEntryDto(id("s1"), date, at("14:30"), true, Ids.symptomId("flush"), 3, null, id("e1"), null, 1, created, created)),
            episodes = listOf(EpisodeDto(id("e1"), date, at("14:30"), null, 3, listOf(id("tomato")), emptyList(), null, 1, created, created)),
            labResults = emptyList(),
            attachments = emptyList(),
            vitals = listOf(VitalDto(id("v1"), date, at("08:10"), "SITTING", 74, 118, 76, 98, null, 1, created, created)),
            standTests = emptyList(),
        )
    }

    fun today(offline: Boolean = false, empty: Boolean = false, problem: Problem? = null, loading: Boolean = false): TodayData = TodayData(
        date = TODAY,
        today = TODAY,
        day = if (loading) null else day(empty),
        catalog = catalog(),
        loading = loading,
        problem = problem,
        online = !offline,
        live = if (offline) LiveState.Waiting(Problem.Unreachable, 5_000) else LiveState.Live,
    )

    private fun time(text: String) = EntryTime(TODAY.toString(), text)

    /** A sheet with typical content; [editing] shows delete, [problem] and [unknown] the failure states. */
    fun entry(kind: EntryKind, editing: Boolean = false, problem: Problem? = null, unknown: Boolean = false, issues: Set<Issue> = emptySet()): EntryUiState {
        val draft = when (kind) {
            EntryKind.Drink -> DrinkDraft(time("14:45"), id("glass"), "250")
            EntryKind.Meal -> MealDraft(time("12:15"), listOf(id("rice"), id("chicken"), id("courgette")), "LARGE", "FRESH")
            EntryKind.Medication -> MedicationDraft(time("07:05"), id("cetirizine"), "10")
            EntryKind.Tag -> TagDraft(time("15:00"), listOf(id("stress"), id("heat")))
            EntryKind.Night -> NightDraft(TODAY.minusDays(1).toString(), "03:10", "150")
            EntryKind.Symptom -> SymptomDraft(
                time("14:30"),
                mapOf(Ids.symptomId("flush") to 3, Ids.symptomId("itching") to 1, Ids.symptomId("dyspnea") to 2, Ids.symptomId("nausea") to 1),
                approximate = true,
            )
            EntryKind.Reaction -> ReactionDraft(time("14:30"), null, 3, listOf(id("tomato"), id("parmesan")))
            EntryKind.Vitals -> VitalDraft(time("08:10"), "SITTING", "74", "118", "76", "98")
        }
        return EntryUiState(
            kind = kind,
            date = TODAY,
            today = TODAY,
            editing = editing,
            draft = draft,
            catalog = catalog(),
            problem = problem,
            unknown = unknown,
            issues = issues,
            suspects = if (kind == EntryKind.Reaction) {
                listOf(
                    SuspectOption(id("tomato"), true, 2), SuspectOption(id("parmesan"), true, 2), SuspectOption(id("rice"), true, 2),
                    SuspectOption(id("stress"), false, 5),
                )
            } else {
                emptyList()
            },
            episodes = if (kind == EntryKind.Symptom) day().episodes else emptyList(),
            confirmingDelete = false,
        )
    }

    fun pair(problem: Problem? = null, confirm: Boolean = false): PairUiState {
        val form = PairForm(https = true, address = "192.168.1.20:8420", code = "ABCD-EFGH", deviceName = "Pixel 9", skipCertificateCheck = true)
        val address = ServerAddress.parse(form.address, form.https)
        return PairUiState(
            form = form,
            problem = problem,
            confirm = if (confirm) info() else null,
            confirmAddress = if (confirm) address else null,
        )
    }

    private fun info() = InfoDto("MCAS Tracker", "0.0.13", "7", "Europe/Berlin", false, at("14:50"), 26_214_400, apiVersion = 1, apiRevision = 2)

    fun more(live: LiveState = LiveState.Live, problem: Problem? = null, clockOff: Boolean = false): MoreData = MoreData(
        pairing = StoredPairing(
            "https://mcas.example.org", TrustMode.System, id("device"), "not-a-token", "Pixel 9", "0.0.13", "Europe/Berlin", created,
        ),
        live = live,
        status = ServerStatus(info(), if (clockOff) 7 * 60_000L else 400, "Europe/Berlin"),
        settings = AppSettings(),
        disconnectProblem = problem,
    )

    // ---- Designs of phase 3c-2 (approved in 3b), still from plain sample states ------------------

    private fun sym(key: String, severity: Int): Triple<String, String, Int> =
        Triple(t(SYMPTOM_LABELS.getValue(key)), SeedCatalog.symptoms.first { it.key == key }.organSystem, severity)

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

    companion object {
        /** The fixed "today" of all samples (same day as the server's test data). */
        val TODAY: LocalDate = LocalDate.of(2026, 11, 20)

        /** Sample times are local times of this zone, whatever zone the test machine runs in. */
        val ZONE: ZoneId = ZoneId.of("Europe/Berlin")
    }
}
