package io.github.kaleb233.mcas.preview

import android.content.res.Resources
import com.mcas.core.Ids
import com.mcas.core.SeedCatalog
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.ContainerDto
import com.mcas.core.api.DailyLogDto
import com.mcas.core.api.DayDetailDto
import com.mcas.core.api.DaySummaryDto
import com.mcas.core.api.DayTagDto
import com.mcas.core.api.DayUsualMealDto
import com.mcas.core.api.DrinkDto
import com.mcas.core.api.EpisodeDto
import com.mcas.core.api.EpisodeSummaryDto
import com.mcas.core.api.ErrorCodes
import com.mcas.core.api.FoodDto
import com.mcas.core.api.InfoDto
import com.mcas.core.api.MealDto
import com.mcas.core.api.MedicationDefDto
import com.mcas.core.api.MedicationEntryDto
import com.mcas.core.api.NightEntryDto
import com.mcas.core.api.ProfileContactDto
import com.mcas.core.api.ProfileDiagnosisDto
import com.mcas.core.api.ProfileDoctorDto
import com.mcas.core.api.ProfileDto
import com.mcas.core.api.ProfileIntoleranceDto
import com.mcas.core.api.ProfileMedicationDto
import com.mcas.core.api.ScheduleDto
import com.mcas.core.api.ScheduleSuggestionDto
import com.mcas.core.api.StandingIntakeDto
import com.mcas.core.api.SymptomDefDto
import com.mcas.core.api.SymptomEntryDto
import com.mcas.core.api.TagDto
import com.mcas.core.api.TimelineDto
import com.mcas.core.api.TrialDayDto
import com.mcas.core.api.UsualMealDto
import com.mcas.core.api.VitalDto
import com.mcas.core.store.Row
import com.mcas.core.sync.SyncContent
import com.mcas.core.sync.SyncIssue
import com.mcas.core.sync.SyncQuestion
import com.mcas.core.sync.SyncSide
import com.mcas.core.sync.SyncTables
import io.github.kaleb233.mcas.client.LiveState
import io.github.kaleb233.mcas.client.LocalReason
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.ServerAddress
import io.github.kaleb233.mcas.client.TrustMode
import io.github.kaleb233.mcas.data.AppSettings
import io.github.kaleb233.mcas.data.ReminderSetting
import io.github.kaleb233.mcas.data.ServerStatus
import io.github.kaleb233.mcas.data.StoredPairing
import io.github.kaleb233.mcas.data.backup.BackupFailure
import io.github.kaleb233.mcas.data.backup.BackupState
import io.github.kaleb233.mcas.data.reminder.Filled
import io.github.kaleb233.mcas.data.reminder.KnownMeal
import io.github.kaleb233.mcas.data.reminder.Ratings
import io.github.kaleb233.mcas.local.BackupSummary
import io.github.kaleb233.mcas.local.HeldDays
import io.github.kaleb233.mcas.local.JoinPreview
import io.github.kaleb233.mcas.local.LoadProgress
import io.github.kaleb233.mcas.local.Refusal
import io.github.kaleb233.mcas.local.SyncState
import io.github.kaleb233.mcas.ui.EntryKind
import io.github.kaleb233.mcas.ui.backup.DataPageState
import io.github.kaleb233.mcas.ui.backup.RestoreStep
import io.github.kaleb233.mcas.ui.backup.StandaloneSetupState
import io.github.kaleb233.mcas.ui.backup.StandaloneStep
import io.github.kaleb233.mcas.ui.backup.UnavailableState
import io.github.kaleb233.mcas.ui.card.CardData
import io.github.kaleb233.mcas.ui.catalog.CatalogItemState
import io.github.kaleb233.mcas.ui.catalog.CatalogListState
import io.github.kaleb233.mcas.ui.catalog.CatalogType
import io.github.kaleb233.mcas.ui.catalog.TagItemDraft
import io.github.kaleb233.mcas.ui.catalog.toDraft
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
import io.github.kaleb233.mcas.ui.history.HistoryData
import io.github.kaleb233.mcas.ui.more.MoreData
import io.github.kaleb233.mcas.ui.profile.ProfileEditorState
import io.github.kaleb233.mcas.ui.profile.cleaned
import io.github.kaleb233.mcas.ui.profile.issues
import io.github.kaleb233.mcas.ui.profile.toInput
import io.github.kaleb233.mcas.ui.reactions.ReactionData
import io.github.kaleb233.mcas.ui.reactions.ReactionsData
import io.github.kaleb233.mcas.ui.setup.PairForm
import io.github.kaleb233.mcas.ui.setup.PairUiState
import io.github.kaleb233.mcas.ui.standing.IntakeChoice
import io.github.kaleb233.mcas.ui.standing.IntakeDraft
import io.github.kaleb233.mcas.ui.standing.IntakeUiState
import io.github.kaleb233.mcas.ui.standing.PauseUiState
import io.github.kaleb233.mcas.ui.standing.PhaseDraft
import io.github.kaleb233.mcas.ui.standing.PhaseMode
import io.github.kaleb233.mcas.ui.standing.PhaseUiState
import io.github.kaleb233.mcas.ui.standing.RegularMedication
import io.github.kaleb233.mcas.ui.standing.StandingData
import io.github.kaleb233.mcas.ui.standing.SwitchState
import io.github.kaleb233.mcas.ui.standing.issues
import io.github.kaleb233.mcas.ui.standing.regularMedications
import io.github.kaleb233.mcas.ui.standing.toChangeDraft
import io.github.kaleb233.mcas.ui.standing.toDraft
import io.github.kaleb233.mcas.ui.sync.JoinPageState
import io.github.kaleb233.mcas.ui.sync.LoadPageState
import io.github.kaleb233.mcas.ui.sync.SettleItemState
import io.github.kaleb233.mcas.ui.sync.SettleState
import io.github.kaleb233.mcas.ui.sync.SyncInfo
import io.github.kaleb233.mcas.ui.sync.SyncNotice
import io.github.kaleb233.mcas.ui.sync.SyncPageState
import io.github.kaleb233.mcas.ui.today.BackupDue
import io.github.kaleb233.mcas.ui.today.EnergyDay
import io.github.kaleb233.mcas.ui.today.EveningDay
import io.github.kaleb233.mcas.ui.today.EveningForm
import io.github.kaleb233.mcas.ui.today.TodayData
import io.github.kaleb233.mcas.ui.trials.current
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive

/**
 * Synthetic data for the screenshot tests: catalogue and day as the server would send them, so the screens run
 * through the same mapping as in the app. Nothing here comes from real records; what a person types in themselves
 * (foods, names) follows the UI language.
 */
class Samples(private val res: Resources) {
    private val de = res.configuration.locales[0].language == "de"

    internal fun pick(german: String, english: String) = if (de) german else english

    internal fun at(time: String, date: LocalDate = TODAY): Long = date.atTime(LocalTime.parse(time)).atZone(ZONE).toInstant().toEpochMilli()

    internal fun id(name: String) = Ids.uuidV5(Ids.SEED_NAMESPACE, "sample:$name").toString()

    internal val created = at("06:00")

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
            food("tomato", pick("Tomate", "Tomato"), "VEGETABLE", histamine = true, level = 2, tolerance = "DOSE_DEPENDENT"),
            food("parmesan", "Parmesan", "DAIRY", histamine = true, level = 3, tolerance = "AVOID", liberator = false),
            food("wine", pick("Rotwein", "Red wine"), "OTHER", histamine = true, level = 3, tolerance = "AVOID", liberator = true),
            food("peanuts", pick("Erdnüsse", "Peanuts"), "OTHER", tolerance = "AVOID", active = false),
        ),
        tags = listOf(
            tag("stress", "Stress", "TRIGGER"),
            tag("walk", pick("Spaziergang", "Walk"), "ACTIVITY"),
            tag("heat", pick("Hitze", "Heat"), "ENVIRONMENT"),
            tag("itchy", pick("Juckreiz (alt)", "Itchy (old)"), "SYMPTOM", symptom = Ids.symptomId("itching")),
        ),
        medications = listOf(
            MedicationDefDto(id("cetirizine"), pick("Cetirizin", "Cetirizine"), "mg", 10.0, 1, true, "H1", false, null, pick("Lactose-Monohydrat", "lactose monohydrate"), 1, created, created),
            MedicationDefDto(id("famotidine"), pick("Famotidin", "Famotidine"), "mg", 20.0, 2, true, "H2", false, null, null, 1, created, created),
            MedicationDefDto(id("cromoglicate"), pick("Cromoglicinsäure", "Sodium cromoglicate"), "mg", 200.0, 3, true, "STABILIZER", false, null, null, 1, created, created),
            MedicationDefDto(
                id("adrenaline"), pick("Adrenalin-Autoinjektor", "Adrenaline auto-injector"), "mg", 0.3, 4, true, "EMERGENCY", true, null,
                pick("Natriummetabisulfit", "sodium metabisulfite"), 1, created, created,
            ),
        ),
        symptoms = SeedCatalog.symptoms.map { seed ->
            SymptomDefDto(Ids.symptomId(seed.key), seed.key, null, seed.organSystem, seed.sortOrder, true, 1, created, created)
        },
        labTests = emptyList(),
        usualMeals = listOf(
            UsualMealDto(id("breakfast"), pick("Frühstück", "Breakfast"), "08:00", listOf(id("oats"), id("blueberries")), "SMALL", "FRESH", 1, created, created),
            UsualMealDto(id("dinner"), pick("Abendessen", "Dinner"), "18:30", listOf(id("rice"), id("courgette"), id("chicken")), "LARGE", null, 1, created, created),
        ),
    )

    internal fun food(
        key: String,
        name: String,
        category: String,
        histamine: Boolean = false,
        level: Int? = null,
        tolerance: String = "UNKNOWN",
        liberator: Boolean = false,
        active: Boolean = true,
    ) = FoodDto(id(key), name, category, false, histamine, active, level, liberator, false, tolerance, null, 1, created, created)

    private fun tag(key: String, name: String, category: String, symptom: String? = null) =
        TagDto(id(key), name, category, null, 0, true, symptom, 1, created, created)

    fun day(empty: Boolean = false): DayDetailDto {
        val date = TODAY.toString()
        if (empty) return DayDetailDto(date, null, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
        return DayDetailDto(
            date = date,
            dailyLog = DailyLogDto(
                Ids.dailyLogId(date), date, 64.2, null, 1, at("23:15"), null, null, 1.015, null, null, rev = 4, createdAt = created, updatedAt = created,
            ),
            drinks = listOf(
                DrinkDto(id("d1"), date, at("10:00"), id("glass"), 250, false, null, 1, created, created),
                DrinkDto(id("d2"), date, at("12:20"), id("bottle"), 500, false, null, 1, created, created),
            ),
            meals = listOf(
                MealDto(id("m1"), date, at("07:31"), "SMALL", "FRESH", null, listOf(id("oats"), id("blueberries")), 1, created, created),
                MealDto(id("m2"), date, at("12:15"), "LARGE", "FRESH", null, listOf(id("rice"), id("chicken"), id("courgette")), 1, created, created),
            ),
            medications = listOf(MedicationEntryDto(id("x2"), date, at("14:40"), id("cetirizine"), 10.0, null, 1, created, created)),
            dayTags = listOf(DayTagDto(id("t1"), date, id("walk"), null, null, 1, created, created)),
            nightEntries = listOf(NightEntryDto(id("n1"), date, at("03:53", TODAY.plusDays(1)), 150, null, 1, created, created)),
            symptoms = listOf(SymptomEntryDto(id("s1"), date, at("14:30"), true, Ids.symptomId("flush"), 3, null, id("e1"), null, 1, created, created)),
            episodes = listOf(EpisodeDto(id("e1"), date, at("14:30"), null, 3, listOf(id("tomato")), emptyList(), null, 1, created, created)),
            labResults = emptyList(),
            attachments = emptyList(),
            vitals = listOf(VitalDto(id("v1"), date, at("08:10"), "SITTING", 74, 118, 76, 98, null, 1, created, created)),
            standTests = emptyList(),
            standing = listOf(
                intake("cromoglicate", "08:00", 200.0), intake("famotidine", "08:00", 20.0, dose = 10.0), intake("cromoglicate", "12:00", 200.0, taken = false),
                intake("cromoglicate", "18:00", 200.0), intake("cromoglicate", "22:00", 200.0), intake("cetirizine", "22:00", 10.0),
            ),
            usualMeals = catalog().usualMeals.map { DayUsualMealDto(it, id("m1").takeIf { _ -> it.time == "08:00" }) },
        )
    }

    /** A planned intake of the regular medication: as planned, left out, or with another [dose]. */
    private fun intake(medication: String, time: String, planned: Double, taken: Boolean = true, dose: Double = planned, date: LocalDate = TODAY) = StandingIntakeDto(
        id(medication), id("phase-$medication"), date.toString(), time, at(time, date), taken, dose.takeIf { taken }, planned, time, rev = if (taken && dose == planned) 0 else 7,
    )

    /** [backupDue]: standalone mode without a recent backup ([lastBackup] null: none yet). [energy] and [evening]: the card on top. */
    fun today(
        offline: Boolean = false,
        empty: Boolean = false,
        problem: Problem? = null,
        loading: Boolean = false,
        backupDue: Boolean = false,
        lastBackup: Long? = null,
        sync: Sync? = null,
        energy: Energy? = null,
        evening: Evening? = null,
    ): TodayData = TodayData(
        date = TODAY,
        today = TODAY,
        day = if (loading) null else day(empty).let { if (energy == null) it else it.copy(dailyLog = it.dailyLog?.copy(energyLevel = null)) },
        catalog = catalog(),
        loading = loading,
        problem = problem,
        online = !offline,
        live = if (offline) LiveState.Waiting(Problem.Unreachable, 5_000) else LiveState.Live,
        backupDue = if (backupDue) BackupDue(lastBackup) else null,
        syncNotice = sync?.let { SyncNotice.of(sync(it), now) },
        energyDays = when (energy) {
            null -> emptyList()
            Energy.Asked -> listOf(EnergyDay(TODAY), EnergyDay(TODAY.minusDays(1)))
            Energy.Night -> listOf(EnergyDay(TODAY.minusDays(1)))
            Energy.Answered -> listOf(
                EnergyDay(TODAY, 1),
                EnergyDay(TODAY.minusDays(1), 2, filled = Filled.Waiting),
                EnergyDay(TODAY.minusDays(2), -1, filled = Filled.Taken(-1)),
                EnergyDay(TODAY.minusDays(3), filled = Filled.Failed(Problem.Server(401, ErrorCodes.DEVICE_REVOKED))),
            )
        },
        eveningPossible = true,
        evenings = when (evening) {
            null, Evening.CheckIn, Evening.CheckInForm -> emptyList()
            Evening.Asked -> listOf(EveningDay(TODAY, knownMeals().takeLast(1)), EveningDay(TODAY.minusDays(1), knownMeals()))
            Evening.Form -> listOf(EveningDay(TODAY), EveningDay(TODAY.minusDays(1), knownMeals()))
            Evening.Answered -> listOf(
                EveningDay(TODAY, answer = Ratings(1, 1, 0)),
                EveningDay(TODAY.minusDays(1), answer = Ratings(0, 0, 0), filled = Filled.Waiting),
                EveningDay(TODAY.minusDays(2), answer = Ratings(0, -1, 1), filled = Filled.Taken(Ratings(0, -1, 1))),
                EveningDay(TODAY.minusDays(3), filled = Filled.Failed(Problem.Server(401, ErrorCodes.DEVICE_REVOKED))),
            )
        },
        eveningForm = when (evening) {
            Evening.Form -> EveningForm(TODAY, Ratings(), Ratings(1, 1, 0), knownMeals(), setOf(id("breakfast")), changed = true)
            Evening.CheckInForm -> EveningForm(TODAY, Ratings(0, 0, 1), Ratings(0, 0, 1), knownMeals().takeLast(1), emptySet(), inCheckIn = true)
            else -> null
        },
    ).let { data ->
        // Answered in the check-in without a connection.
        if (evening == Evening.CheckIn) data.copy(checkInEvening = EveningDay(TODAY, answer = Ratings(1, 0, 1), filled = Filled.Waiting, inCheckIn = true)) else data
    }

    /** The moment the pictures are taken. */
    val now: Long get() = at("14:50")

    private fun time(text: String) = EntryTime(TODAY.toString(), text)

    /** A sheet with typical content; [editing] shows delete, [problem] and [unknown] the failure states. */
    fun entry(
        kind: EntryKind,
        editing: Boolean = false,
        problem: Problem? = null,
        unknown: Boolean = false,
        issues: Set<Issue> = emptySet(),
        /** A medication that counts by itself at about this time. */
        counted: Boolean = false,
    ): EntryUiState {
        val draft = when (kind) {
            EntryKind.Drink -> DrinkDraft(time("14:45"), id("glass"), "250")
            EntryKind.Meal -> MealDraft(time("12:15"), listOf(id("rice"), id("chicken"), id("courgette")), "LARGE", "FRESH")
            EntryKind.Medication -> if (counted) MedicationDraft(time("08:40"), id("famotidine"), "20") else MedicationDraft(time("07:05"), id("cetirizine"), "10")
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
            standing = if (kind == EntryKind.Medication) day().standing else emptyList(),
            now = now,
            confirmingDelete = false,
            usualMeals = true,
        )
    }

    fun pair(problem: Problem? = null, confirm: Boolean = false, sync: Boolean = false, joins: Boolean = false): PairUiState {
        val form = PairForm(https = true, address = "192.168.1.20:8420", code = "ABCD-EFGH", deviceName = "Pixel 9", skipCertificateCheck = true)
        val address = ServerAddress.parse(form.address, form.https)
        return PairUiState(
            form = form,
            problem = problem,
            confirm = if (confirm) info() else null,
            confirmAddress = if (confirm) address else null,
            sync = sync,
            joins = joins,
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
        catalog = catalog(),
    )

    // ---- History, reactions, catalogues, emergency card (phase 3c-2) ------------------------------

    private fun summary(date: LocalDate, energy: Int?, reactions: Int, fluids: Int = 1_800, meals: Int = 3, symptomFree: Boolean? = null, evening: Ratings = Ratings()) = DaySummaryDto(
        date.toString(),
        if (energy == null && symptomFree == null) {
            null
        } else {
            DailyLogDto(Ids.dailyLogId(date.toString()), date.toString(), null, null, energy, null, null, null, null, null, symptomFree, evening.thirst, evening.night, evening.complaints, rev = 1, createdAt = created, updatedAt = created)
        },
        fluids - 300, 300, meals, emptyList(), emptyList(), emptyList(), 1, 0, reactions, null, emptyList(),
    )

    fun history(): HistoryData {
        val energies = listOf(1, 0, -1, 2, 1, null, 0, 1, -2, 1, 2, 2, 0, -1, 1, null, 2, 1, 0, 1)
        val reactionDays = setOf(3, 9, 14, 20)
        val days = energies.mapIndexed { index, energy ->
            val date = LocalDate.of(2026, 11, index + 1)
            val reactions = if (index + 1 in reactionDays) 1 else 0
            date to if (date == TODAY) summary(date, energy, reactions, fluids = 900, meals = 2, evening = Ratings(1, 0, 1)).copy(skippedMedicationIds = listOf(id("cromoglicate"))) else summary(date, energy, reactions, symptomFree = (reactions == 0).takeIf { energy != null })
        }.toMap()
        return HistoryData(YearMonth.of(2026, 11), TODAY, TODAY, days, loaded = YearMonth.of(2026, 11), loading = false, catalog = catalog())
    }

    private fun episode(key: String, date: LocalDate, start: String, end: String?, grade: Int, foods: List<String> = emptyList(), tags: List<String> = emptyList()) =
        EpisodeDto(id(key), date.toString(), at(start, date), end?.let { at(it, date) }, grade, foods.map(::id), tags.map(::id), null, 3, created, created)

    private val reactionToday = EpisodeSummaryDto(
        episode("e1", TODAY, "14:30", null, 3, foods = listOf("tomato", "parmesan")),
        listOf(id("s1"), id("s2")), listOf(Ids.symptomId("flush"), Ids.symptomId("dyspnea")), listOf(id("x2")), critical = true,
    )

    fun reactions(): ReactionsData = ReactionsData(
        today = TODAY,
        items = listOf(
            reactionToday,
            EpisodeSummaryDto(
                episode("e2", LocalDate.of(2026, 11, 14), "19:10", "21:00", 2, foods = listOf("wine")),
                emptyList(), listOf(Ids.symptomId("abdominal_pain"), Ids.symptomId("nausea")), emptyList(),
            ),
            EpisodeSummaryDto(episode("e3", LocalDate.of(2026, 11, 9), "08:20", "09:05", 1), emptyList(), listOf(Ids.symptomId("itching")), emptyList()),
            EpisodeSummaryDto(
                episode("e4", LocalDate.of(2026, 11, 3), "12:45", "13:30", 2, tags = listOf("stress")),
                emptyList(), listOf(Ids.symptomId("tachycardia"), Ids.symptomId("dizziness")), emptyList(),
            ),
        ),
        catalog = catalog(),
        loading = false,
    )

    /** The reaction of today with the 24 hours before: meals with suspects, a stress tag, medication, symptoms. */
    fun reaction(): ReactionData {
        val yesterday = TODAY.minusDays(1)
        val date = TODAY.toString()
        val timeline = TimelineDto(
            at("14:30", yesterday), at("22:30"),
            meals = listOf(
                MealDto(id("m0"), yesterday.toString(), at("19:20", yesterday), "LARGE", "FRESH", null, listOf(id("rice"), id("courgette")), 1, created, created),
                MealDto(id("m1"), date, at("07:31"), "SMALL", "FRESH", null, listOf(id("oats"), id("blueberries")), 1, created, created),
                MealDto(id("m2"), date, at("12:15"), "LARGE", "LEFTOVER", null, listOf(id("tomato"), id("parmesan"), id("rice")), 1, created, created),
            ),
            drinks = emptyList(),
            medications = listOf(MedicationEntryDto(id("x2"), date, at("14:40"), id("cetirizine"), 10.0, null, 1, created, created)),
            dayTags = listOf(DayTagDto(id("t2"), date, id("stress"), at("13:50"), null, 1, created, created)),
            nightEntries = listOf(NightEntryDto(id("n0"), yesterday.toString(), at("03:53"), 150, null, 1, created, created)),
            symptoms = listOf(
                SymptomEntryDto(id("s1"), date, at("14:30"), true, Ids.symptomId("flush"), 3, null, id("e1"), null, 1, created, created),
                SymptomEntryDto(id("s2"), date, at("14:35"), false, Ids.symptomId("dyspnea"), 2, null, id("e1"), null, 1, created, created),
            ),
            episodes = listOf(reactionToday.episode),
            dailyLogs = emptyList(),
            shiftedNightIds = emptyList(),
            vitals = listOf(VitalDto(id("v1"), date, at("08:10"), "SITTING", 74, 118, 76, 98, null, 1, created, created)),
            standing = listOf(
                intake("cromoglicate", "18:00", 200.0, date = yesterday), intake("cromoglicate", "22:00", 200.0, date = yesterday), intake("cetirizine", "22:00", 10.0, date = yesterday),
                intake("cromoglicate", "08:00", 200.0), intake("famotidine", "08:00", 20.0, dose = 10.0), intake("cromoglicate", "12:00", 200.0, taken = false),
            ),
        )
        // Oats were being tried since the day before; today they are among the meals.
        val tried = trials.running.current
        val trialDays = listOf(TrialDayDto(tried, yesterday.toString(), 1, 2, 5, true, timestamp = at("17:00", yesterday)), TrialDayDto(tried, date, 1, 3, 5, true, timestamp = null))
        return ReactionData(
            reactionToday.episode.id, TODAY, TODAY, reactionToday, timeline.copy(trials = trialDays), catalog = catalog(), loading = false,
        )
    }

    fun catalogList(type: CatalogType, showArchived: Boolean = false) = CatalogListState(type, catalog(), showArchived = showArchived)

    fun usualMeals(empty: Boolean = false) = CatalogListState(CatalogType.UsualMeals, catalog().let { if (empty) it.copy(usualMeals = emptyList()) else it })

    fun knownMeals(): List<KnownMeal> = catalog().usualMeals.map(KnownMeal::of)

    /** A catalogue sheet: an existing entry (or, for tags, a new symptom tag); [inUse] after a refused delete. */
    fun catalogItem(type: CatalogType, inUse: Boolean = false): CatalogItemState {
        val catalog = catalog()
        val draft = when (type) {
            CatalogType.Foods -> catalog.foods.first { it.id == id("tomato") }.toDraft().copy(notes = pick("Kleine Mengen gehen meist.", "Small amounts are usually fine."))
            CatalogType.Medications -> catalog.medications.first { it.id == id("cetirizine") }.toDraft()
            CatalogType.Tags -> TagItemDraft(pick("Juckreiz", "Itch"), "SYMPTOM", Ids.symptomId("itching"))
            CatalogType.Containers -> catalog.containers.first().toDraft()
            CatalogType.Symptoms -> catalog.symptoms.first { it.seedKey == "flush" }.toDraft()
            CatalogType.UsualMeals -> catalog.usualMeals.first().toDraft()
        }
        return CatalogItemState(type, editing = type != CatalogType.Tags, draft = draft, catalog = catalog, inUse = inUse)
    }

    /** Entered by the (fictional) person; the doses are their own text, as the profile only stores what they type. */
    /** The first try failed: nothing of the card is kept on the phone. */
    fun cardOffline() = CardData(TODAY, loading = false, problem = Problem.Unreachable)

    fun card(empty: Boolean = false): CardData {
        if (empty) {
            return CardData(
                TODAY,
                ProfileDto(null, null, null, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), null, null, null, null, null, 0, null),
                catalog = catalog(), loading = false,
            )
        }
        val profile = ProfileDto(
            name = pick("Alex Beispiel", "Alex Example"),
            birthDate = "1990-03-12",
            bloodType = "A+",
            diagnoses = listOf(
                ProfileDiagnosisDto(pick("Mastzellaktivierungssyndrom (MCAS)", "Mast cell activation syndrome (MCAS)"), "CONFIRMED", "2025"),
                ProfileDiagnosisDto(pick("Histaminintoleranz", "Histamine intolerance"), "SUSPECTED", null),
            ),
            intolerances = listOf(
                ProfileIntoleranceDto(pick("Histaminreiche Lebensmittel", "High-histamine foods"), "FOOD", null, false),
                ProfileIntoleranceDto(pick("Tartrazin (E 102)", "Tartrazine (E 102)"), "EXCIPIENT", null, false),
                ProfileIntoleranceDto(pick("Acetylsalicylsäure", "Acetylsalicylic acid"), "DRUG", pick("Atemnot, Quaddeln", "Shortness of breath, hives"), true),
            ),
            emergencyMeds = listOf(
                ProfileMedicationDto(
                    id("adrenaline"), pick("Adrenalin-Autoinjektor", "Adrenaline auto-injector"), pick("laut Notfallplan", "as per emergency plan"),
                    pick("In den Oberschenkel, dann 112 anrufen", "Into the thigh, then call 112"),
                ),
            ),
            contacts = listOf(ProfileContactDto(pick("Sam Beispiel", "Sam Example"), pick("Partner/in", "Partner"), "+49 30 0000000")),
            doctors = listOf(ProfileDoctorDto("Dr. med. A. Muster", pick("Allergologie", "Allergology"), "+49 30 0000001", pick("Musterstraße 1, Berlin", "1 Example Street, Berlin"))),
            emergencyPlan = pick(
                "Bei Atemnot oder Kreislaufproblemen: Adrenalin, hinlegen (Beine hoch), 112.",
                "With shortness of breath or circulation problems: adrenaline, lie down (legs up), 112.",
            ),
            emergencyPlanAuthor = "Dr. med. A. Muster",
            emergencyPlanDate = "2026-09-01",
            anesthesiaNotes = null,
            notes = null,
            rev = 4,
            updatedAt = at("09:00"),
        )
        val phases = listOf(
            ScheduleDto(id("p1"), id("cetirizine"), "2026-06-01", null, 10.0, 2, 14, null, 1, created, created),
            ScheduleDto(id("p2"), id("cromoglicate"), "2026-10-15", null, 200.0, 4, 28, null, 1, created, created),
        )
        return CardData(TODAY, profile, phases, catalog = catalog(), loading = false)
    }

    // ---- Regular medication (phase 3f) -------------------------------------------------------------

    private fun phase(
        medication: String, start: String, end: String?, dose: Double, vararg times: String, counts: Boolean = true, off: Boolean = false, comment: String? = null, perDay: Int? = null,
    ) = ScheduleDto(
        id("$medication-$start"), id(medication), start, end, dose, perDay ?: times.size, 0, comment, 1, created, created, times.toList(), 1,
        countsFrom = if (counts) created else 0, countsUntil = if (off) created else 0, paused = off,
    )

    /** One that runs and will have another dose for a while, one that is taken often, one that is off for some days, one that is over. */
    private val phases = listOf(
        phase("cetirizine", "2026-03-02", "2026-07-23", 5.0, "22:00", counts = false, comment = pick("erste Packung", "first box")),
        phase("cetirizine", "2026-07-24", "2026-11-30", 10.0, "22:00"),
        phase("cetirizine", "2026-12-01", "2026-12-14", 20.0, "22:00"),
        phase("cetirizine", "2026-12-15", null, 10.0, "22:00"),
        phase("cromoglicate", "2026-09-22", null, 200.0, "08:00", "12:00", "18:00", "22:00"),
        phase("famotidine", "2026-07-24", "2026-11-18", 20.0, "08:00", "20:00", off = true),
        phase("famotidine", "2026-11-27", null, 20.0, "08:00", "20:00"),
        phase("vitamin-c", "2026-08-10", "2026-10-18", 500.0, counts = false, perDay = 1),
    )

    /** [suggestions]: what a paired server found; [switch] is what became of switching off the first medication. */
    fun standing(empty: Boolean = false, suggestions: Boolean = false, switch: SwitchState? = null, problem: Problem? = null) = StandingData(
        TODAY,
        when {
            problem != null -> null
            empty -> emptyList()
            else -> phases
        },
        catalog().let { catalog ->
            val more = listOf("vitamin-c" to pick("Vitamin C", "Vitamin C"), "magnesium" to "Magnesium").map { (key, name) ->
                MedicationDefDto(id(key), name, "mg", null, 5, true, "SUPPLEMENT", false, null, null, 1, created, created)
            }
            catalog.copy(medications = catalog.medications + more)
        },
        suggestions = if (suggestions) listOf(ScheduleSuggestionDto(id("magnesium"), "2026-08-01", null, 1, 300.0, 104, listOf("21:30"))) else emptyList(),
        loading = false,
        problem = problem,
        switches = if (switch == null) emptyMap() else mapOf(id("cetirizine") to switch),
    )

    /** Where the regular medication stands today, for what the day itself does not say: one switched off this morning, one that counts with entries only. */
    fun medicationsToday(): List<RegularMedication> = regularMedications(
        listOf(
            phase("famotidine", "2026-07-24", "2026-11-20", 20.0, "08:00", "20:00").copy(countsUntil = at("09:30")),
            phase("famotidine", "2026-11-27", null, 20.0, "08:00", "20:00"),
            phase("vitamin-c", "2026-08-10", null, 500.0, counts = false, perDay = 1),
        ),
        TODAY,
    ) { it }

    /** The page of the medication that will have another dose for a while. */
    val standingMedication: String get() = id("cetirizine")

    /** The planned intakes of one medication: one left out, one with another dose. */
    fun intakes(outdated: Boolean = false) = IntakeUiState(
        id("cromoglicate"), TODAY, TODAY,
        day().standing.filter { it.medicationDefId == id("cromoglicate") }.map(IntakeDraft::of).map { if (it.intake.time == "18:00") it.copy(choice = IntakeChoice.Other, dose = "100") else it },
        catalog(), outdated = outdated, running = true,
    )

    /** Nothing was different, so it can be paused from here. */
    fun intakesAsPlanned() = intakes().let { state -> state.copy(intakes = state.intakes?.map { IntakeDraft.of(it.intake.copy(taken = true, dose = it.intake.plannedDose)) }) }

    /**
     * Pausing the one that is taken often until a day, or [ending] the one with planned phases, which go with it. On the
     * [last] day of all it cannot come back by itself.
     */
    fun pause(ending: Boolean = false, last: Boolean = false): PauseUiState {
        val medication = standing().medications.first { it.medicationId == id(if (ending) "cetirizine" else "cromoglicate") }
        return PauseUiState(ending, TODAY, if (last) medication.copy(phase = medication.phase.copy(endDate = TODAY.toString())) else medication, catalog(), open = last)
    }

    /**
     * The form for a new medication, a change of the running phase, or its correction (about to be deleted). [counts] off:
     * what the phase has counted so far would be gone. [over]: nothing is taken any more that could be changed.
     */
    fun phaseForm(mode: PhaseMode, issues: Boolean = false, counts: Boolean = true, over: Boolean = false): PhaseUiState {
        val running = phases[1]
        val draft = when (mode) {
            PhaseMode.New -> PhaseDraft("2026-09-22", null, id("cromoglicate"), "200", listOf("08:00", "12:00", "18:00", "22:00"), rampUp = "28")
            PhaseMode.Edit -> running.toDraft()
            PhaseMode.Change -> running.toChangeDraft(TODAY).copy(dose = "20", end = "2026-12-04")
        }
        val shown = if (issues) draft.copy(medicationId = null, dose = "viel", times = emptyList()) else draft.copy(counts = counts)
        return PhaseUiState(
            mode, TODAY, shown.takeUnless { over }, running.takeIf { mode != PhaseMode.New }, catalog(),
            issues = if (issues) shown.issues(counting = true) else emptySet(), confirmingDelete = mode == PhaseMode.Edit && counts, over = over,
        )
    }

    /** A planned intake: left out here, another dose on the server. */
    val issueIntake: SyncIssue
        get() {
            val intake = mapOf("medicationDefId" to id("cromoglicate"), "date" to "2026-11-20", "time" to "12:00")
            return issue("intake_exceptions", "intake", intake + mapOf("taken" to false, "dose" to null), server = intake + mapOf("taken" to true, "dose" to 100.0), fields = setOf("taken"))
        }

    /** A phase the server refused, because it has planned the same days already. */
    val issueOverlap: SyncIssue
        get() = issue(
            "medication_schedules", "overlap",
            mapOf(
                "medicationDefId" to id("cetirizine"), "startDate" to "2026-11-20", "endDate" to null, "countsFrom" to created, "countsUntil" to 0L, "paused" to false,
                "dose" to 10.0, "times" to JsonArray(listOf(JsonPrimitive("22:00"))), "timesPerDay" to 1L, "everyDays" to 1L, "rampUpDays" to 7L, "comment" to null,
            ),
            server = null, question = SyncQuestion.REJECTED, code = ErrorCodes.SCHEDULE_OVERLAP,
        )

    /**
     * The profile page with the card's profile; the catalogue has one more emergency medication to take over. [empty] is
     * a first profile, [issues] a save stopped by marked fields, [unknown] a save that got no answer.
     */
    fun profile(empty: Boolean = false, issues: Boolean = false, unknown: Boolean = false): ProfileEditorState {
        val stored = card(empty).profile!!
        var draft = stored.toInput()
        if (issues) {
            draft = draft.copy(
                birthDate = "2029-03-12",
                contacts = draft.contacts + ProfileContactDto(pick("Kim Beispiel", "Kim Example"), pick("Schwester", "Sister"), ""),
            )
        }
        if (unknown) draft = draft.copy(notes = pick("Bitte latexfrei behandeln.", "Please treat latex-free."))
        val catalog = catalog().let { catalog ->
            val prednisolone = MedicationDefDto(
                id("prednisolone"), pick("Prednisolon", "Prednisolone"), "mg", 50.0, 5, true, "EMERGENCY", true, null, null, 1, created, created,
            )
            catalog.copy(medications = catalog.medications + prednisolone)
        }
        return ProfileEditorState(
            TODAY, draft, stored, catalog, loading = false, unknown = unknown,
            issues = if (issues) draft.cleaned().issues(TODAY) else emptySet(),
        )
    }

    // ---- Standalone mode and its backups (phase 3d) -----------------------------------------------

    /**
     * Backups as they stand: [Backup.Daily] into a folder (the last one this night), [Backup.None] after "later" at the
     * setup, [Backup.Failing] when the folder cannot be reached since this night (the last backup three days ago).
     */
    fun backup(kind: Backup = Backup.Daily): BackupState = when (kind) {
        Backup.None -> BackupState()
        Backup.Daily -> BackupState(
            folder = FOLDER, folderName = "MCAS-Backups", lastSuccess = at("03:12"), lastSuccessAutomatic = true, lastAutomatic = at("03:12"),
        )
        Backup.Failing -> BackupState(
            folder = FOLDER,
            folderName = "MCAS-Backups",
            lastSuccess = at("03:08", TODAY.minusDays(3)),
            lastSuccessAutomatic = true,
            lastAutomatic = at("03:08", TODAY.minusDays(3)),
            lastFailure = at("03:10"),
            lastFailureReason = BackupFailure.FolderUnavailable,
        )
    }

    /** What a checked backup holds (the summary before restoring). */
    val backupSummary: BackupSummary get() = BackupSummary(entries = 1_284, newestDay = TODAY.minusDays(1).toString(), lastChange = at("21:40", TODAY.minusDays(1)))

    fun moreStandalone(backup: Backup = Backup.Daily, reminder: ReminderSetting = ReminderSetting(on = true), blocked: Boolean = false, paired: Boolean = false): MoreData = MoreData(
        standalone = true, joins = pairing.takeIf { paired }, settings = AppSettings(reminder = reminder), catalog = catalog(), backup = backup(backup), reminderBlocked = blocked,
    )

    /** [joined]: the state before is that of a phone which kept its data to itself. */
    fun data(backup: Backup = Backup.Daily, restore: RestoreStep? = null, restored: Boolean = false, synced: Boolean = false, joined: Boolean = false): DataPageState =
        DataPageState(backup(backup), synced, hasPrevious = restored || synced, previousAlone = joined, restore = restore, restored = restored)

    fun standaloneSetup(folder: Boolean = false, restore: RestoreStep? = null): StandaloneSetupState =
        StandaloneSetupState(step = if (folder) StandaloneStep.Folder else StandaloneStep.Start, restore = restore)

    fun unavailable(reason: LocalReason = LocalReason.Damaged, synced: Boolean = false): UnavailableState = UnavailableState(Problem.Local(reason), synced)

    // ---- With sync (phase 3e) ---------------------------------------------------------------------

    private val pairing get() = more().pairing!!.copy(baseUrl = "https://mcas.example.org", trust = TrustMode.System)

    internal fun issue(
        table: String,
        key: String,
        phone: Row,
        server: Row? = phone,
        question: SyncQuestion? = null,
        fields: Set<String> = emptySet(),
        phoneDeleted: Boolean = false,
        serverDeleted: Boolean = false,
        code: String? = null,
        message: String? = null,
    ) = SyncIssue(
        SyncTables.byName(table)!!, id(key), question, fields, code, message, SyncContent(phone, phoneDeleted), at("14:05"),
        server?.let { SyncContent(it, serverDeleted) }, at("13:40"), "web",
    )

    /** A drink with another amount and another note on each side. */
    val issueFields: SyncIssue
        get() {
            val phone = mapOf(
                "timestamp" to at("10:15"), "date" to TODAY.toString(), "isNight" to false, "volumeMl" to 500L, "containerId" to id("bottle"),
                "comment" to pick("Kräutertee", "Herbal tea"),
            )
            val server = phone + mapOf("volumeMl" to 250L, "containerId" to id("glass"), "comment" to pick("Kräutertee, nur halb getrunken", "Herbal tea, only drank half"))
            return issue("drink_entries", "drink", phone, server, fields = setOf("volumeMl", "comment"))
        }

    /** A meal changed here and deleted on the server. */
    val issueDeleted: SyncIssue
        get() {
            val meal = mapOf(
                "timestamp" to at("12:30"), "date" to TODAY.toString(), "size" to "LARGE", "preparation" to "FRESH", "foodIds" to listOf(id("rice"), id("chicken")),
                "comment" to pick("In Ruhe gegessen", "Eaten without rushing"),
            )
            return issue("meal_entries", "meal", meal, question = SyncQuestion.DELETED_ON_SERVER, serverDeleted = true)
        }

    /** A food deleted here that a meal on the server still uses. */
    val issueInUse: SyncIssue
        get() {
            val food = mapOf(
                "name" to pick("Hähnchen", "Chicken"), "isProteinRich" to true, "isHistamineRich" to false, "category" to "MEAT", "isActive" to true, "histamineLevel" to 1L,
                "isLiberator" to false, "isDaoBlocker" to false, "tolerance" to "SAFE", "notes" to null,
            )
            return issue("food_items", "chicken", food, question = SyncQuestion.IN_USE, phoneDeleted = true)
        }

    /** A tag the server did not take. */
    val issueRejected: SyncIssue
        get() = issue(
            "tags", "stress", mapOf("category" to "TRIGGER", "symptomDefId" to null, "name" to pick("Baustelle nebenan", "Building site next door"), "color" to null, "sortOrder" to 4L, "isActive" to true),
            server = null, question = SyncQuestion.REJECTED, code = "validation", message = "category",
        )

    private val issues get() = listOf(issueFields, issueDeleted, issueInUse, issueRejected)

    fun sync(kind: Sync = Sync.Ok): SyncInfo {
        val state = SyncState(known = true, lastSuccess = at("14:46"))
        return when (kind) {
            Sync.Ok -> SyncInfo(pairing, state)
            Sync.Waiting -> SyncInfo(
                pairing.copy(pairedAt = at("10:00", TODAY.minusDays(30))), state.copy(lastSuccess = at("18:20", TODAY.minusDays(4)), pending = 7, pendingSince = at("19:05", TODAY.minusDays(4)), problem = Problem.Unreachable),
            )
            Sync.Questions -> SyncInfo(pairing, state.copy(issues = issues))
            Sync.Replaced -> SyncInfo(pairing, state.copy(pending = 2, pendingSince = at("13:10"), problem = Problem.Server(409, "epoch_changed")))
            Sync.Unpaired -> SyncInfo(null, state.copy(pending = 3, pendingSince = at("11:30")))
            Sync.First -> SyncInfo(pairing, SyncState(known = true, running = true, toLoad = 704, pending = 312, pendingSince = at("08:10", TODAY.minusDays(42))))
        }
    }

    /** The page before this phone's data is joined with the server's. */
    fun join(kind: Join = Join.Both): JoinPageState {
        val mine = HeldDays(42, TODAY.minusDays(42), TODAY)
        val theirs = HeldDays(118, TODAY.minusDays(123), TODAY.minusDays(1))
        return when (kind) {
            Join.Both -> JoinPageState(pairing, JoinPreview(mine, theirs, both = 38, known = false))
            Join.Empty -> JoinPageState(pairing, JoinPreview(mine, HeldDays(0, null, null), both = 0, known = false))
            Join.Known -> JoinPageState(pairing, JoinPreview(mine.copy(count = 131, first = theirs.first), theirs, both = 118, known = true))
            Join.Same -> JoinPageState(pairing, JoinPreview(mine, theirs, both = 41, known = false, same = true))
            Join.Failed -> JoinPageState(pairing, problem = Problem.Unreachable)
            Join.Full -> JoinPageState(pairing, JoinPreview(mine, theirs, both = 38, known = false), startProblem = Problem.Local(LocalReason.StorageFull))
            Join.Revoked -> JoinPageState(pairing, problem = Problem.Server(401, "device_revoked"), endProblem = null)
        }
    }

    fun moreSync(kind: Sync = Sync.Ok): MoreData = MoreData(sync = sync(kind), settings = AppSettings(), catalog = catalog(), backup = backup(Backup.None))

    fun syncPage(kind: Sync = Sync.Ok, leaveProblem: Problem? = null): SyncPageState {
        val info = sync(kind)
        return SyncPageState(info, status = more().status?.takeIf { kind == Sync.Ok || kind == Sync.Questions }, leaveProblem = leaveProblem)
    }

    fun settle(confirming: SyncSide? = null) = SettleState(issues, catalog(), confirming = confirming)

    fun settleItem(issue: SyncIssue, choices: Map<String, SyncSide> = emptyMap()) = SettleItemState(issue, catalog(), own = "device:sample", choices = choices)

    fun load(problem: Problem? = null, replaces: Boolean = false) = LoadPageState(LoadProgress(1_500, 4_287), problem, replaces)

    enum class Sync { Ok, Waiting, Questions, Replaced, Unpaired, First }

    enum class Join { Both, Empty, Known, Same, Failed, Full, Revoked }

    enum class Backup { None, Daily, Failing }

    /** What the card on top of Today asks: today and yesterday, at night only yesterday; or what became of the answers. */
    enum class Energy { Asked, Night, Answered }

    /** The evening question on top: asked, "What was different?", and what became of the answers; or the check-in with an answer, and its form. */
    enum class Evening { Asked, Form, Answered, CheckIn, CheckInForm }

    companion object {
        /** The fixed "today" of all samples (same day as the server's test data). */
        val TODAY: LocalDate = LocalDate.of(2026, 11, 20)

        /** Sample times are local times of this zone, whatever zone the test machine runs in. */
        val ZONE: ZoneId = ZoneId.of("Europe/Berlin")

        /** A folder the person chose for daily backups (a document tree; only its name shows). */
        private const val FOLDER = "content://com.android.externalstorage.documents/tree/primary%3AMCAS-Backups"

        val REFUSED = RestoreStep.Refused(Refusal.NotABackup)
    }
}
