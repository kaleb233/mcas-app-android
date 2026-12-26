package io.github.kaleb233.mcas.screenshots

import android.app.Notification
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.widget.FrameLayout
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.github.takahirom.roborazzi.captureRoboImage
import com.mcas.core.sync.SyncSide
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.client.LiveState
import io.github.kaleb233.mcas.client.LocalReason
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.data.reminder.DayNote
import io.github.kaleb233.mcas.data.reminder.EnergyNote
import io.github.kaleb233.mcas.data.reminder.EveningNote
import io.github.kaleb233.mcas.data.reminder.ReminderNotification
import io.github.kaleb233.mcas.designsystem.catalog.CatalogColors
import io.github.kaleb233.mcas.designsystem.catalog.CatalogControls
import io.github.kaleb233.mcas.designsystem.catalog.CatalogFeedback
import io.github.kaleb233.mcas.designsystem.catalog.CatalogStructure
import io.github.kaleb233.mcas.designsystem.catalog.CatalogTypography
import io.github.kaleb233.mcas.designsystem.component.GradeTiles
import io.github.kaleb233.mcas.designsystem.component.McasCard
import io.github.kaleb233.mcas.designsystem.component.OverlayFrame
import io.github.kaleb233.mcas.designsystem.theme.McasTheme
import io.github.kaleb233.mcas.designsystem.theme.Spacing
import io.github.kaleb233.mcas.preview.Samples
import io.github.kaleb233.mcas.preview.TrialSamples
import io.github.kaleb233.mcas.preview.curves
import io.github.kaleb233.mcas.preview.quick
import io.github.kaleb233.mcas.preview.trials
import io.github.kaleb233.mcas.ui.AppScaffold
import io.github.kaleb233.mcas.ui.Destination
import io.github.kaleb233.mcas.ui.EntryKind
import io.github.kaleb233.mcas.ui.backup.RestoreStep
import io.github.kaleb233.mcas.ui.catalog.CatalogItemState
import io.github.kaleb233.mcas.ui.catalog.CatalogSheet
import io.github.kaleb233.mcas.ui.catalog.CatalogSheetActions
import io.github.kaleb233.mcas.ui.catalog.CatalogType
import io.github.kaleb233.mcas.ui.entry.EntryActions
import io.github.kaleb233.mcas.ui.entry.EntrySheet
import io.github.kaleb233.mcas.ui.entry.EntryUiState
import io.github.kaleb233.mcas.ui.entry.Issue
import io.github.kaleb233.mcas.ui.entry.MealDraft
import io.github.kaleb233.mcas.ui.history.CurveRange
import io.github.kaleb233.mcas.ui.history.CurvesData
import io.github.kaleb233.mcas.ui.reaction.QuickData
import io.github.kaleb233.mcas.ui.screens.AppMode
import io.github.kaleb233.mcas.ui.screens.CatalogScreen
import io.github.kaleb233.mcas.ui.screens.DataScreen
import io.github.kaleb233.mcas.ui.screens.DiscardDialog
import io.github.kaleb233.mcas.ui.screens.EmergencyCardScreen
import io.github.kaleb233.mcas.ui.screens.HistoryScreen
import io.github.kaleb233.mcas.ui.screens.JoinScreen
import io.github.kaleb233.mcas.ui.screens.LicensesScreen
import io.github.kaleb233.mcas.ui.screens.LoadScreen
import io.github.kaleb233.mcas.ui.screens.MoreActions
import io.github.kaleb233.mcas.ui.screens.MoreScreen
import io.github.kaleb233.mcas.ui.screens.PairScreen
import io.github.kaleb233.mcas.ui.screens.ProfileActions
import io.github.kaleb233.mcas.ui.screens.ProfileScreen
import io.github.kaleb233.mcas.ui.screens.QuickReactionScreen
import io.github.kaleb233.mcas.ui.screens.ReactionScreen
import io.github.kaleb233.mcas.ui.screens.ReactionsScreen
import io.github.kaleb233.mcas.ui.screens.SettleItemScreen
import io.github.kaleb233.mcas.ui.screens.SettleScreen
import io.github.kaleb233.mcas.ui.screens.SetupModeScreen
import io.github.kaleb233.mcas.ui.screens.StandaloneSetupScreen
import io.github.kaleb233.mcas.ui.screens.StandingItemScreen
import io.github.kaleb233.mcas.ui.screens.StandingScreen
import io.github.kaleb233.mcas.ui.screens.SyncScreen
import io.github.kaleb233.mcas.ui.screens.SyncStartScreen
import io.github.kaleb233.mcas.ui.screens.TodayScreen
import io.github.kaleb233.mcas.ui.screens.TrialScreen
import io.github.kaleb233.mcas.ui.screens.TrialsScreen
import io.github.kaleb233.mcas.ui.screens.UnavailableScreen
import io.github.kaleb233.mcas.ui.screens.UsualMealsScreen
import io.github.kaleb233.mcas.ui.screens.gradeOptions
import io.github.kaleb233.mcas.ui.standing.IntakeActions
import io.github.kaleb233.mcas.ui.standing.IntakeSheet
import io.github.kaleb233.mcas.ui.standing.PauseActions
import io.github.kaleb233.mcas.ui.standing.PauseSheet
import io.github.kaleb233.mcas.ui.standing.PhaseActions
import io.github.kaleb233.mcas.ui.standing.PhaseMode
import io.github.kaleb233.mcas.ui.standing.PhaseSheet
import io.github.kaleb233.mcas.ui.standing.SwitchState
import io.github.kaleb233.mcas.ui.trials.TrialData
import io.github.kaleb233.mcas.ui.trials.TrialEditActions
import io.github.kaleb233.mcas.ui.trials.TrialEditSheet
import io.github.kaleb233.mcas.ui.trials.TrialEndSheet
import io.github.kaleb233.mcas.ui.trials.TrialStartActions
import io.github.kaleb233.mcas.ui.trials.TrialStartSheet
import io.github.kaleb233.mcas.ui.trials.TrialsData
import java.time.LocalDate
import kotlin.math.roundToInt
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Every screen in the whole matrix (ADR 0019). Reference images live in `src/test/screenshots/<screen>/<variant>.png`;
 * `recordRoborazziDebug` writes them, `verifyRoborazziDebug` compares.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class ScreenshotTest(private val variant: Variant) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun variants(): List<Array<Any>> = Variant.matrix.map { arrayOf(it) }
    }

    private fun shot(name: String, long: Boolean = false, content: @Composable (Samples, ScrollState) -> Unit) {
        capture("$name/${variant.name}", variant.qualifiers()) { samples -> content(samples, rememberScrollState()) }
        if (long && variant.name in Variant.scrolledToEnd) {
            capture("$name/${variant.name}_end", variant.qualifiers()) { samples -> content(samples, ScrollState(Int.MAX_VALUE)) }
        }
    }

    private fun capture(path: String, qualifiers: String, content: @Composable (Samples) -> Unit) {
        RuntimeEnvironment.setQualifiers(qualifiers)
        RuntimeEnvironment.setFontScale(variant.fontScale)
        captureRoboImage("src/test/screenshots/$path.png") {
            McasTheme { content(Samples(LocalResources.current)) }
        }
    }

    /** The catalogue's sample texts are fixed German: one language, small phone, the page's full length. */
    private fun catalog(name: String, heightDp: Int, content: @Composable () -> Unit) {
        if (variant.language != "de" || variant.size != PhoneSize.Small || variant.fontScale > 1.5f) return
        capture("catalog_$name/${variant.name}", variant.qualifiers((heightDp * variant.fontScale).roundToInt())) { content() }
    }

    /**
     * A whole long page in one picture, for the review (two variants are enough). [largestDp]: its height with the largest
     * font, for pages with something in the middle that no other picture shows.
     */
    private fun full(name: String, heightDp: Int, largestDp: Int? = null, content: @Composable (Samples) -> Unit) {
        val height = when (variant.name) {
            "light_de_small", "dark_en_small" -> heightDp
            "light_de_small_font200" -> largestDp
            else -> null
        } ?: return
        capture("${name}_full/${variant.name}", variant.qualifiers(height)) { content(it) }
    }

    /** The small phone on its side, for what may come up while it lies there. */
    private fun landscape(name: String, content: @Composable (Samples) -> Unit) {
        if (variant.name !in setOf("light_de_small", "dark_en_small")) return
        capture("${name}_landscape/${variant.name}", variant.qualifiers(PhoneSize.Small.widthDp, PhoneSize.Small.heightDp)) { content(it) }
    }

    @Composable
    private fun Today(samples: Samples) = AppScaffold(Destination.Today, {}) {
        TodayScreen(samples.today(), zone = Samples.ZONE, now = samples.now)
    }

    private fun sheet(name: String, state: (Samples) -> EntryUiState) = shot(name) { samples, _ ->
        OverlayFrame({ Today(samples) }) { EntrySheet(state(samples), EntryActions(), zone = Samples.ZONE) }
    }

    @Test fun setupMode() = shot("setup_mode", long = true) { _, scroll -> SetupModeScreen(AppMode.Client, scroll = scroll) }

    @Test fun pairing() = shot("pairing", long = true) { samples, scroll -> PairScreen(samples.pair(), scroll = scroll) }

    @Test fun pairingProblem() = shot("pairing_problem", long = true) { samples, scroll ->
        PairScreen(samples.pair(problem = Problem.CertificateUntrusted), scroll = scroll)
    }

    @Test fun pairingConfirm() = shot("pairing_confirm") { samples, scroll -> PairScreen(samples.pair(confirm = true), scroll = scroll) }

    @Test fun today() = shot("today", long = true) { samples, scroll ->
        AppScaffold(Destination.Today, {}) { TodayScreen(samples.today(), scroll = scroll, zone = Samples.ZONE, now = samples.now) }
    }

    @Test fun todayFull() = full("today", 1900, largestDp = 4000) { samples ->
        AppScaffold(Destination.Today, {}) { TodayScreen(samples.today(), zone = Samples.ZONE, now = samples.now) }
    }

    /** What the timeline cannot tell by itself: something was switched off, something else counts with entries only. */
    @Test fun todayMedication() = full("today_medication", 2100, largestDp = 4600) { samples ->
        AppScaffold(Destination.Today, {}) { TodayScreen(samples.today().copy(medications = samples.medicationsToday(), catalog = samples.standing().catalog), zone = Samples.ZONE, now = samples.now) }
    }

    @Test fun todayEmptyOffline() = shot("today_empty_offline") { samples, scroll ->
        AppScaffold(Destination.Today, {}) {
            TodayScreen(samples.today(offline = true, empty = true), scroll = scroll, zone = Samples.ZONE, now = samples.now)
        }
    }

    @Test fun todayUnreachable() = shot("today_unreachable") { samples, scroll ->
        AppScaffold(Destination.Today, {}) {
            TodayScreen(samples.today(problem = Problem.HostNotFound, loading = true), scroll = scroll, zone = Samples.ZONE, now = samples.now)
        }
    }

    // ---- The energy of every day ----------------------------------------------------------------

    @Test fun todayEnergy() = shot("today_energy") { samples, scroll ->
        AppScaffold(Destination.Today, {}) { TodayScreen(samples.today(energy = Samples.Energy.Asked), scroll = scroll, zone = Samples.ZONE, now = samples.now) }
    }

    /** Without the scale in the check-in below. */
    @Test fun todayEnergyAnswered() = full("today_energy_answered", 1500) { samples ->
        AppScaffold(Destination.Today, {}) { TodayScreen(samples.today(energy = Samples.Energy.Answered), zone = Samples.ZONE, now = samples.now) }
    }

    @Test fun todayEnergyNight() = full("today_energy_night", 640) { samples ->
        AppScaffold(Destination.Today, {}) { TodayScreen(samples.today(energy = Samples.Energy.Night), zone = Samples.ZONE, now = samples.now) }
    }

    // ---- Everything else as usual? (phase 3f-5) ---------------------------------------------------

    private val Samples.evening get() = now + 6 * 3_600_000L

    @Test fun todayEvening() = shot("today_evening") { samples, scroll ->
        AppScaffold(Destination.Today, {}) { TodayScreen(samples.today(evening = Samples.Evening.Asked), scroll = scroll, zone = Samples.ZONE, now = samples.evening) }
    }

    @Test fun todayEveningBoth() = full("today_evening_both", 900) { samples ->
        AppScaffold(Destination.Today, {}) {
            TodayScreen(samples.today(energy = Samples.Energy.Asked, evening = Samples.Evening.Asked), zone = Samples.ZONE, now = samples.evening)
        }
    }

    @Test fun todayEveningForm() = shot("today_evening_form") { samples, scroll ->
        AppScaffold(Destination.Today, {}) { TodayScreen(samples.today(evening = Samples.Evening.Form), scroll = scroll, zone = Samples.ZONE, now = samples.evening) }
    }

    /** The whole form with the largest font as well. */
    @Test fun todayEveningFormFull() = full("today_evening_form", 1000, largestDp = 1900) { samples ->
        AppScaffold(Destination.Today, {}) { TodayScreen(samples.today(evening = Samples.Evening.Form), zone = Samples.ZONE, now = samples.evening) }
    }

    @Test fun todayEveningAnswered() = full("today_evening_answered", 1000) { samples ->
        AppScaffold(Destination.Today, {}) { TodayScreen(samples.today(evening = Samples.Evening.Answered), zone = Samples.ZONE, now = samples.evening) }
    }

    @Test fun todayEveningCheckIn() = full("today_evening_checkin", 1000) { samples ->
        AppScaffold(Destination.Today, {}) { TodayScreen(samples.today(evening = Samples.Evening.CheckIn), zone = Samples.ZONE, now = samples.evening) }
    }

    @Test fun todayEveningCheckInForm() = full("today_evening_checkin_form", 1500) { samples ->
        AppScaffold(Destination.Today, {}) { TodayScreen(samples.today(evening = Samples.Evening.CheckInForm), zone = Samples.ZONE, now = samples.evening) }
    }

    /** The second question in the notification, folded up and unfolded, and what the answer enters. */
    @Test fun reminderEvening() = capture("reminder_evening/${variant.name}", variant.qualifiers(860)) { samples ->
        val meals = samples.knownMeals()
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant).padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Shade(notification(EveningNote.Ask(EnergyNote.Saved(1), meals)), unfolded = false)
            Shade(notification(EveningNote.Ask(EnergyNote.Taken(-1), meals)), unfolded = false)
            Shade(notification(EveningNote.Ask(EnergyNote.Saved(1), meals)), unfolded = true)
            Shade(notification(EveningNote.Saved(meals)), unfolded = true)
            Shade(notification(EveningNote.Taken), unfolded = true)
        }
    }

    @Test fun usualMeals() = shot("usual_meals", long = true) { samples, scroll ->
        AppScaffold(Destination.More, {}) { UsualMealsScreen(samples.usualMeals(), scroll = scroll) }
    }

    @Test fun usualMealsEmpty() = full("usual_meals_empty", 640) { samples -> AppScaffold(Destination.More, {}) { UsualMealsScreen(samples.usualMeals(empty = true)) } }

    @Test fun usualMealsOldServer() = full("usual_meals_old_server", 640) { samples ->
        AppScaffold(Destination.More, {}) { UsualMealsScreen(samples.usualMeals(empty = true), possible = false) }
    }

    @Test fun usualMealItem() = shot("item_usual_meal") { samples, _ ->
        OverlayFrame({ AppScaffold(Destination.More, {}) { UsualMealsScreen(samples.usualMeals()) } }) { CatalogSheet(samples.catalogItem(CatalogType.UsualMeals), CatalogSheetActions()) }
    }

    @Test fun moreReminderBlocked() = full("more_reminder_blocked", 1700) { samples ->
        AppScaffold(Destination.More, {}) { MoreScreen(samples.moreStandalone(blocked = true), appVersion = "0.1.2", zone = Samples.ZONE) }
    }

    /**
     * The reminder in the frame Android itself draws around it: folded up, unfolded, answered, and where the phone hides
     * private content on the lock screen.
     */
    @Test fun reminder() = capture("reminder/${variant.name}", variant.qualifiers(640)) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant).padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Shade(notification(EnergyNote.Open), unfolded = false)
            Shade(notification(EnergyNote.Open), unfolded = true)
            Shade(notification(EnergyNote.Saved(1)), unfolded = true)
            Shade(notification(EnergyNote.Open).publicVersion, unfolded = false)
        }
    }

    @Composable
    private fun notification(note: DayNote) = ReminderNotification.build(LocalContext.current, Samples.TODAY, Samples.TODAY, note, 60_000)

    @Composable
    private fun Shade(notification: Notification, unfolded: Boolean) = Surface(Modifier.fillMaxWidth(), RoundedCornerShape(24.dp), MaterialTheme.colorScheme.surface) {
        AndroidView({ context ->
            val system = ContextThemeWrapper(context, android.R.style.Theme_DeviceDefault_DayNight)
            val builder = Notification.Builder.recoverBuilder(system, notification)
            val views = if (unfolded) builder.createBigContentView() else builder.createContentView()
            FrameLayout(system).apply { addView(views.apply(system, this)) }
        })
    }

    @Test fun drinkSheet() = sheet("sheet_drink") { it.entry(EntryKind.Drink) }

    @Test fun drinkSheetEdit() = sheet("sheet_drink_edit") { it.entry(EntryKind.Drink, editing = true) }

    @Test fun drinkSheetUnknown() = sheet("sheet_drink_unknown") { it.entry(EntryKind.Drink, unknown = true, problem = Problem.Timeout(true)) }

    @Test fun mealSheet() = sheet("sheet_meal") { it.entry(EntryKind.Meal) }

    /** From here a meal of the journal becomes a usual one. */
    @Test fun mealSheetEdit() = full("sheet_meal_edit", 900) { samples ->
        // Without the vegetables it is no usual meal yet.
        val state = samples.entry(EntryKind.Meal, editing = true).let { it.copy(draft = (it.draft as MealDraft).run { copy(foodIds = foodIds.dropLast(1)) }) }
        OverlayFrame({ Today(samples) }) { EntrySheet(state, EntryActions(), zone = Samples.ZONE) }
    }

    @Test fun medicationSheet() = sheet("sheet_medication") { it.entry(EntryKind.Medication) }

    @Test fun tagSheet() = sheet("sheet_tag") { it.entry(EntryKind.Tag) }

    @Test fun nightSheet() = sheet("sheet_night") { it.entry(EntryKind.Night) }

    @Test fun symptomSheet() = sheet("sheet_symptom") { it.entry(EntryKind.Symptom) }

    @Test fun reactionSheet() = sheet("sheet_reaction") { it.entry(EntryKind.Reaction) }

    @Test fun vitalsSheet() = sheet("sheet_vitals") { it.entry(EntryKind.Vitals, issues = setOf(Issue.BloodPressurePair)) }

    @Test fun history() = shot("history", long = true) { samples, scroll ->
        AppScaffold(Destination.History, {}) { HistoryScreen(samples.history(), scroll = scroll) }
    }

    @Composable
    private fun Charts(samples: Samples, curves: CurvesData, scroll: ScrollState = rememberScrollState()) =
        AppScaffold(Destination.History, {}) { HistoryScreen(samples.curves.history.copy(online = curves.online), curves = curves, curvesScroll = scroll) }

    @Test fun curves() = shot("curves", long = true) { samples, scroll -> Charts(samples, samples.curves.data(CurveRange.Weeks), scroll) }

    /** What someone sees who only answers the evening question; a day of the trial is marked. */
    @Test fun curvesDay() = shot("curves_day") { samples, _ -> Charts(samples, samples.curves.data(CurveRange.Weeks, select = LocalDate.of(2026, 10, 26), all = false)) }

    @Test fun curvesWhole() = full("curves", 2_950, 4_700) { Charts(it, it.curves.data(CurveRange.Weeks)) }

    @Test fun curvesMonths() = full("curves_months", 2_950) { Charts(it, it.curves.data(CurveRange.Months, select = LocalDate.of(2026, 11, 12))) }

    @Test fun curvesYear() = full("curves_year", 2_950) { Charts(it, it.curves.data(CurveRange.Year, select = LocalDate.of(2026, 10, 26))) }

    /** Held sideways, the marked day stands beside the charts instead of covering them. */
    @Test fun curvesWide() = capture("curves_wide/${variant.name}", variant.qualifiers().replace(Regex("w(\\d+)dp-h(\\d+)dp"), "w$2dp-h$1dp")) { samples ->
        Charts(samples, samples.curves.data(CurveRange.Weeks, select = LocalDate.of(2026, 10, 26)))
    }

    @Test fun curvesEmpty() = full("curves_empty", 640) { Charts(it, it.curves.empty()) }

    @Test fun curvesBegun() = full("curves_begun", 640) { Charts(it, it.curves.begun()) }

    @Test fun curvesUnreachable() = full("curves_unreachable", 640) { Charts(it, it.curves.unreachable()) }

    @Test fun curvesFailed() = full("curves_failed", 640) { Charts(it, it.curves.failed()) }

    // ---- A reaction with one tap ------------------------------------------------------------

    /** The window lies over whatever was on the screen, here a plain lock screen. */
    @Composable
    private fun Window(samples: Samples, data: QuickData, locked: Boolean = false, now: Long = samples.quick.tap + 20_000) = Box(Modifier.fillMaxSize().background(Color(0xFF47685E))) {
        QuickReactionScreen(data, locked = locked, zone = Samples.ZONE, now = now)
    }

    @Test fun quick() = shot("quick") { samples, _ -> Window(samples, samples.quick.ask()) }

    @Test fun quickFull() = full("quick", 800, 1_500) { Window(it, it.quick.ask()) }

    @Test fun quickLater() = full("quick_later", 800) { Window(it, it.quick.askEarlier(), now = it.quick.tap + 600_000) }

    @Test fun quickGoesOn() = full("quick_goes_on", 800, 1_500) { Window(it, it.quick.goesOn(2)) }

    @Test fun quickGoesOnLocked() = full("quick_goes_on_locked", 800) { Window(it, it.quick.goesOn(3), locked = true) }

    @Test fun quickAskedAgain() = full("quick_asked_again", 800, 1_600) { Window(it, it.quick.goesOn(null)) }

    @Test fun quickAskedAgainLocked() = full("quick_asked_again_locked", 800) { Window(it, it.quick.goesOn(null), locked = true) }

    @Test fun quickEmergency() = shot("quick_emergency") { samples, _ -> Window(samples, samples.quick.told(4)) }

    @Test fun quickEmergencyLocked() = full("quick_emergency_locked", 700, 1_200) { Window(it, it.quick.told(4).copy(old = true), locked = true) }

    @Test fun quickSevere() = full("quick_severe", 700, 1_500) { Window(it, it.quick.told(3)) }

    @Test fun quickLandscape() = landscape("quick") { Window(it, it.quick.ask()) }

    @Test fun quickGoesOnLandscape() = landscape("quick_goes_on") { Window(it, it.quick.goesOn(2)) }

    @Test fun quickEmergencyLandscape() = landscape("quick_emergency") { Window(it, it.quick.told(4)) }

    @Test fun quickSevereLocked() = full("quick_severe_locked", 700) { Window(it, it.quick.told(3).copy(old = true), locked = true) }

    @Test fun quickNoJournal() = full("quick_no_journal", 640) { Window(it, it.quick.noJournal()) }

    @Test fun quickStorageFull() = full("quick_storage_full", 640) { Window(it, it.quick.full()) }

    @Test fun todayReaction() = shot("today_reaction") { samples, scroll ->
        AppScaffold(Destination.Today, {}) { TodayScreen(samples.quick.todayGoesOn(2), scroll = scroll, zone = Samples.ZONE, now = samples.now) }
    }

    @Test fun todayReactionAsked() = full("today_reaction_asked", 800, 1_500) { samples ->
        AppScaffold(Destination.Today, {}) { TodayScreen(samples.quick.todayAsked(), zone = Samples.ZONE, now = samples.now) }
    }

    @Test fun todayReactionEmergency() = full("today_reaction_emergency", 800, 1_500) { samples ->
        AppScaffold(Destination.Today, {}) { TodayScreen(samples.quick.todayGoesOn(4), zone = Samples.ZONE, now = samples.now) }
    }

    /** Mild, but with short breath. */
    @Test fun todayReactionCritical() = full("today_reaction_critical", 700) { samples ->
        AppScaffold(Destination.Today, {}) { TodayScreen(samples.quick.todayGoesOn(1, critical = true), zone = Samples.ZONE, now = samples.now) }
    }

    /** In one row as long as every word fits, whatever the font. */
    @Test fun gradeTiles() = full("grade_tiles", 780) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            for (font in listOf(1f, 1.15f, 1.3f, 1.6f)) CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, font)) {
                McasCard { GradeTiles(gradeOptions(), {}) }
            }
        }
    }

    @Test fun todayReactionUnsaved() = full("today_reaction_unsaved", 900) { samples ->
        AppScaffold(Destination.Today, {}) { TodayScreen(samples.quick.todayUnsaved(), zone = Samples.ZONE, now = samples.now) }
    }

    @Test fun reactionSymptomSheet() = sheet("sheet_reaction_symptoms") { it.quick.symptoms() }

    /** As a launcher draws it, in the smallest size and a larger one. */
    @Test fun quickWidget() = full("quick_widget", 260, 260) {
        Column(Modifier.fillMaxSize().background(Color(0xFF8FA8A0)).padding(24.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
            for ((width, height) in listOf(120 to 56, 250 to 80)) {
                AndroidView({ context -> LayoutInflater.from(context).inflate(R.layout.reaction_widget, FrameLayout(context), false) }, Modifier.size(width.dp, height.dp))
            }
        }
    }

    @Test fun reactions() = shot("reactions", long = true) { samples, scroll ->
        AppScaffold(Destination.Reactions, {}) { ReactionsScreen(samples.reactions(), scroll = scroll, zone = Samples.ZONE) }
    }

    @Test fun reaction() = shot("reaction", long = true) { samples, scroll ->
        AppScaffold(Destination.Reactions, {}) { ReactionScreen(samples.reaction(), scroll = scroll, zone = Samples.ZONE) }
    }

    @Test fun reactionFull() = full("reaction", 2300) { samples ->
        AppScaffold(Destination.Reactions, {}) { ReactionScreen(samples.reaction(), zone = Samples.ZONE) }
    }

    @Test fun emergencyCard() = shot("emergency_card", long = true) { samples, scroll ->
        AppScaffold(Destination.More, {}) { EmergencyCardScreen(samples.card(), scroll = scroll, zone = Samples.ZONE) }
    }

    @Test fun emergencyCardFull() = full("emergency_card", 2100) { samples ->
        AppScaffold(Destination.More, {}) { EmergencyCardScreen(samples.card(), zone = Samples.ZONE) }
    }

    @Test fun emergencyCardEmpty() = shot("emergency_card_empty") { samples, scroll ->
        AppScaffold(Destination.Today, {}) { EmergencyCardScreen(samples.card(empty = true), scroll = scroll, zone = Samples.ZONE) }
    }

    @Test fun emergencyCardOffline() = full("emergency_card_offline", 640) { samples ->
        AppScaffold(Destination.More, {}) { EmergencyCardScreen(samples.cardOffline(), zone = Samples.ZONE) }
    }

    @Test fun profile() = shot("profile", long = true) { samples, scroll -> ProfileScreen(samples.profile(), scroll = scroll) }

    @Test fun profileFull() = full("profile", 5150) { samples -> ProfileScreen(samples.profile()) }

    @Test fun profileEmpty() = shot("profile_empty", long = true) { samples, scroll -> ProfileScreen(samples.profile(empty = true), scroll = scroll) }

    @Test fun profileIssues() = shot("profile_issues", long = true) { samples, scroll -> ProfileScreen(samples.profile(issues = true), scroll = scroll) }

    @Test fun profileUnknown() = shot("profile_unknown") { samples, scroll -> ProfileScreen(samples.profile(unknown = true), scroll = scroll) }

    @Test fun profileDiscard() = shot("profile_discard") { samples, _ ->
        OverlayFrame({ ProfileScreen(samples.profile()) }, alignment = Alignment.Center) { DiscardDialog(unknown = false, actions = ProfileActions()) }
    }

    @Test fun foods() = shot("list_foods", long = true) { samples, scroll ->
        AppScaffold(Destination.More, {}) { CatalogScreen(samples.catalogList(CatalogType.Foods, showArchived = true), scroll = scroll) }
    }

    @Test fun symptoms() = shot("list_symptoms", long = true) { samples, scroll ->
        AppScaffold(Destination.More, {}) { CatalogScreen(samples.catalogList(CatalogType.Symptoms), scroll = scroll) }
    }

    private fun item(name: String, state: (Samples) -> CatalogItemState) = shot(name) { samples, _ ->
        OverlayFrame({ AppScaffold(Destination.More, {}) { CatalogScreen(samples.catalogList(state(samples).type)) } }) {
            CatalogSheet(state(samples), CatalogSheetActions())
        }
    }

    @Test fun foodItem() = item("item_food") { it.catalogItem(CatalogType.Foods) }

    @Test fun medicationItem() = item("item_medication") { it.catalogItem(CatalogType.Medications, inUse = true) }

    @Test fun tagItem() = item("item_tag") { it.catalogItem(CatalogType.Tags) }

    @Test fun more() = shot("more", long = true) { samples, scroll ->
        AppScaffold(Destination.More, {}) {
            MoreScreen(samples.more(), scroll = scroll, appVersion = "0.1.2", actions = MoreActions(setLanguage = {}, addReactionTile = {}, addReactionButton = {}))
        }
    }

    /** The section of the one-tap reaction, on a phone that does not show the app's notifications. */
    @Test fun moreReaction() = full("more_reaction", 1_900, 3_900) { samples ->
        AppScaffold(Destination.More, {}) {
            MoreScreen(samples.more().copy(reactionBlocked = true), appVersion = "0.1.2", actions = MoreActions(setLanguage = {}, addReactionTile = {}, addReactionButton = {}))
        }
    }

    @Test fun moreProblems() = shot("more_problems", long = true) { samples, scroll ->
        AppScaffold(Destination.More, {}) {
            MoreScreen(
                samples.more(live = LiveState.Waiting(Problem.Unreachable, 5_000), problem = Problem.Unreachable, clockOff = true),
                scroll = scroll, appVersion = "0.1.2",
            )
        }
    }

    @Test fun licenses() = shot("licenses") { _, _ -> LicensesScreen(onBack = {}) }

    // ---- Standalone mode and its backups (phase 3d) -----------------------------------------------

    @Test fun setupModeUnavailable() = shot("setup_mode_unavailable") { _, scroll ->
        SetupModeScreen(AppMode.Client, standaloneAvailable = false, scroll = scroll)
    }

    @Test fun standaloneSetup() = shot("standalone_setup", long = true) { samples, scroll -> StandaloneSetupScreen(samples.standaloneSetup(), scroll = scroll, zone = Samples.ZONE) }

    @Test fun standaloneSetupConfirm() = shot("standalone_setup_confirm", long = true) { samples, scroll ->
        StandaloneSetupScreen(samples.standaloneSetup(restore = RestoreStep.Confirm(samples.backupSummary)), scroll = scroll, zone = Samples.ZONE)
    }

    @Test fun standaloneSetupRefused() = shot("standalone_setup_refused", long = true) { samples, scroll ->
        StandaloneSetupScreen(samples.standaloneSetup(restore = Samples.REFUSED), scroll = scroll, zone = Samples.ZONE)
    }

    @Test fun standaloneFolder() = shot("standalone_folder", long = true) { samples, scroll ->
        StandaloneSetupScreen(samples.standaloneSetup(folder = true), scroll = scroll, zone = Samples.ZONE)
    }

    @Test fun data() = shot("data", long = true) { samples, scroll -> DataScreen(samples.data(), scroll = scroll, zone = Samples.ZONE) }

    @Test fun dataFull() = full("data", 1250) { samples -> DataScreen(samples.data(), zone = Samples.ZONE) }

    @Test fun dataNoFolder() = shot("data_no_folder") { samples, scroll ->
        DataScreen(samples.data(Samples.Backup.None), scroll = scroll, zone = Samples.ZONE)
    }

    @Test fun dataFailing() = shot("data_failing") { samples, scroll ->
        DataScreen(samples.data(Samples.Backup.Failing), scroll = scroll, zone = Samples.ZONE)
    }

    @Test fun dataRestoreFull() = full("data_restore", 1450) { samples ->
        DataScreen(samples.data(restore = RestoreStep.Confirm(samples.backupSummary)), zone = Samples.ZONE)
    }

    @Test fun dataRestoredFull() = full("data_restored", 1400) { samples -> DataScreen(samples.data(restored = true), zone = Samples.ZONE) }

    @Test fun unavailable() = shot("unavailable", long = true) { samples, scroll ->
        UnavailableScreen(samples.unavailable(), scroll = scroll, zone = Samples.ZONE)
    }

    @Test fun unavailableNewer() = shot("unavailable_newer") { samples, scroll ->
        UnavailableScreen(samples.unavailable(LocalReason.NewerApp), scroll = scroll, zone = Samples.ZONE)
    }

    @Test fun moreStandalone() = shot("more_standalone", long = true) { samples, scroll ->
        AppScaffold(Destination.More, {}) {
            MoreScreen(samples.moreStandalone(), scroll = scroll, appVersion = "0.1.2", zone = Samples.ZONE, actions = MoreActions(setLanguage = {}))
        }
    }

    @Test fun moreStandaloneOff() = shot("more_standalone_off") { samples, scroll ->
        AppScaffold(Destination.More, {}) { MoreScreen(samples.moreStandalone(Samples.Backup.None), scroll = scroll, zone = Samples.ZONE) }
    }

    @Test fun moreStandaloneFailing() = shot("more_standalone_failing") { samples, scroll ->
        AppScaffold(Destination.More, {}) { MoreScreen(samples.moreStandalone(Samples.Backup.Failing), scroll = scroll, zone = Samples.ZONE) }
    }

    @Test fun todayBackupNone() = shot("today_backup_none") { samples, scroll ->
        AppScaffold(Destination.Today, {}) { TodayScreen(samples.today(backupDue = true), scroll = scroll, zone = Samples.ZONE, now = samples.now) }
    }

    @Test fun todayBackupOld() = shot("today_backup_old") { samples, scroll ->
        AppScaffold(Destination.Today, {}) {
            TodayScreen(samples.today(backupDue = true, lastBackup = samples.backup(Samples.Backup.Failing).lastSuccess), scroll = scroll, zone = Samples.ZONE, now = samples.now)
        }
    }

    // ---- With sync (phase 3e) ---------------------------------------------------------------------

    @Test fun pairingConfirmSync() = shot("pairing_confirm_sync", long = true) { samples, scroll -> PairScreen(samples.pair(confirm = true, sync = true), scroll = scroll) }

    @Test fun pairingConfirmJoin() = shot("pairing_confirm_join", long = true) { samples, scroll -> PairScreen(samples.pair(confirm = true, joins = true), scroll = scroll) }

    @Composable
    private fun Join(samples: Samples, kind: Samples.Join, scroll: ScrollState = rememberScrollState()) = AppScaffold(Destination.More, {}) { JoinScreen(samples.join(kind), scroll = scroll) }

    @Test fun join() = shot("join", long = true) { samples, scroll -> Join(samples, Samples.Join.Both, scroll) }

    @Test fun joinFull() = full("join", 1250, largestDp = 2900) { samples -> Join(samples, Samples.Join.Both) }

    @Test fun joinEmptyFull() = full("join_empty", 1100) { samples -> Join(samples, Samples.Join.Empty) }

    @Test fun joinKnownFull() = full("join_known", 1200) { samples -> Join(samples, Samples.Join.Known) }

    @Test fun joinSameFull() = full("join_same", 1200) { samples -> Join(samples, Samples.Join.Same) }

    @Test fun joinFailedFull() = full("join_failed", 1200) { samples -> Join(samples, Samples.Join.Failed) }

    @Test fun joinNoSpaceFull() = full("join_no_space", 1450) { samples -> Join(samples, Samples.Join.Full) }

    @Test fun joinRevokedFull() = full("join_revoked", 1200) { samples -> Join(samples, Samples.Join.Revoked) }

    @Test fun moreStandalonePaired() = shot("more_standalone_paired") { samples, scroll ->
        AppScaffold(Destination.More, {}) { MoreScreen(samples.moreStandalone(paired = true), scroll = scroll, appVersion = "0.1.0", zone = Samples.ZONE) }
    }

    @Test fun syncFirstFull() = full("sync_first", 1150) { samples -> Sync(samples, Samples.Sync.First) }

    @Test fun syncStart() = shot("sync_start", long = true) { _, scroll -> AppScaffold(Destination.More, {}) { SyncStartScreen(scroll = scroll) } }

    @Test fun syncLoad() = shot("sync_load") { samples, scroll -> LoadScreen(samples.load(), scroll = scroll) }

    @Test fun syncLoadProblem() = shot("sync_load_problem", long = true) { samples, scroll ->
        LoadScreen(samples.load(problem = Problem.ConnectionLost, replaces = true), scroll = scroll)
    }

    @Test fun moreSync() = shot("more_sync", long = true) { samples, scroll ->
        AppScaffold(Destination.More, {}) { MoreScreen(samples.moreSync(), scroll = scroll, appVersion = "0.1.2", zone = Samples.ZONE) }
    }

    @Test fun moreSyncQuestions() = shot("more_sync_questions") { samples, scroll ->
        AppScaffold(Destination.More, {}) { MoreScreen(samples.moreSync(Samples.Sync.Questions), scroll = scroll, zone = Samples.ZONE) }
    }

    @Composable
    private fun Sync(samples: Samples, kind: Samples.Sync, scroll: ScrollState = rememberScrollState(), leaveProblem: Problem? = null) =
        AppScaffold(Destination.More, {}) { SyncScreen(samples.syncPage(kind, leaveProblem), now = samples.now, scroll = scroll, zone = Samples.ZONE) }

    @Test fun sync() = shot("sync", long = true) { samples, scroll -> Sync(samples, Samples.Sync.Ok, scroll) }

    @Test fun syncReplaced() = shot("sync_replaced", long = true) { samples, scroll -> Sync(samples, Samples.Sync.Replaced, scroll) }

    @Test fun syncQuestionsFull() = full("sync_questions", 1050) { samples -> Sync(samples, Samples.Sync.Questions) }

    @Test fun syncWaitingFull() = full("sync_waiting", 1150) { samples -> Sync(samples, Samples.Sync.Waiting) }

    @Test fun syncUnpairedFull() = full("sync_unpaired", 800) { samples -> Sync(samples, Samples.Sync.Unpaired) }

    @Test fun syncLeaveProblemFull() = full("sync_leave_problem", 1150) { samples -> Sync(samples, Samples.Sync.Ok, leaveProblem = Problem.Unreachable) }

    @Test fun settle() = shot("settle", long = true) { samples, scroll ->
        AppScaffold(Destination.More, {}) { SettleScreen(samples.settle(), scroll = scroll, zone = Samples.ZONE) }
    }

    @Test fun settleAllFull() = full("settle_all", 950) { samples ->
        AppScaffold(Destination.More, {}) { SettleScreen(samples.settle(confirming = SyncSide.SERVER), zone = Samples.ZONE) }
    }

    @Test fun settleFields() = shot("settle_fields", long = true) { samples, scroll ->
        AppScaffold(Destination.More, {}) {
            SettleItemScreen(samples.settleItem(samples.issueFields, mapOf("volumeMl" to SyncSide.PHONE)), scroll = scroll, zone = Samples.ZONE)
        }
    }

    @Test fun settleDeleted() = shot("settle_deleted", long = true) { samples, scroll ->
        AppScaffold(Destination.More, {}) { SettleItemScreen(samples.settleItem(samples.issueDeleted), scroll = scroll, zone = Samples.ZONE) }
    }

    @Test fun settleChangedFull() = full("settle_changed", 860) { samples ->
        AppScaffold(Destination.More, {}) { SettleItemScreen(samples.settleItem(samples.issueFields).copy(changed = true), zone = Samples.ZONE) }
    }

    @Test fun settleInUseFull() = full("settle_in_use", 850) { samples ->
        AppScaffold(Destination.More, {}) { SettleItemScreen(samples.settleItem(samples.issueInUse), zone = Samples.ZONE) }
    }

    @Test fun settleRejectedFull() = full("settle_rejected", 700) { samples ->
        AppScaffold(Destination.More, {}) { SettleItemScreen(samples.settleItem(samples.issueRejected), zone = Samples.ZONE) }
    }

    @Test fun settleEmptyFull() = full("settle_empty", 500) { samples ->
        AppScaffold(Destination.More, {}) { SettleScreen(samples.settle().copy(issues = emptyList()), zone = Samples.ZONE) }
    }

    @Test fun todaySyncQuestions() = shot("today_sync_questions") { samples, scroll ->
        AppScaffold(Destination.Today, {}) { TodayScreen(samples.today(sync = Samples.Sync.Questions), scroll = scroll, zone = Samples.ZONE, now = samples.now) }
    }

    @Test fun todaySyncWaiting() = shot("today_sync_waiting") { samples, scroll ->
        AppScaffold(Destination.Today, {}) { TodayScreen(samples.today(sync = Samples.Sync.Waiting), scroll = scroll, zone = Samples.ZONE, now = samples.now) }
    }

    @Test fun todaySyncUnpairedFull() = full("today_sync_unpaired", 640) { samples ->
        AppScaffold(Destination.Today, {}) { TodayScreen(samples.today(sync = Samples.Sync.Unpaired), zone = Samples.ZONE, now = samples.now) }
    }

    @Test fun todaySyncReplacedFull() = full("today_sync_replaced", 640) { samples ->
        AppScaffold(Destination.Today, {}) { TodayScreen(samples.today(sync = Samples.Sync.Replaced), zone = Samples.ZONE, now = samples.now) }
    }

    @Test fun dataSyncFull() = full("data_sync", 1250) { samples -> DataScreen(samples.data(synced = true), zone = Samples.ZONE) }

    @Test fun dataJoinedFull() = full("data_joined", 1250) { samples -> DataScreen(samples.data(synced = true, joined = true), zone = Samples.ZONE) }

    @Test fun unavailableSyncFull() = full("unavailable_sync", 950) { samples -> UnavailableScreen(samples.unavailable(synced = true), zone = Samples.ZONE) }

    // ---- Regular medication ---------------------------------------------------------------------

    @Test fun standing() = shot("standing", long = true) { samples, scroll ->
        AppScaffold(Destination.More, {}) { StandingScreen(samples.standing(), scroll = scroll) }
    }

    @Test fun standingFull() = full("standing", 1500, largestDp = 3100) { samples ->
        AppScaffold(Destination.More, {}) { StandingScreen(samples.standing(suggestions = true, switch = SwitchState(unknown = true))) }
    }

    @Test fun standingEmpty() = full("standing_empty", 640) { samples -> AppScaffold(Destination.More, {}) { StandingScreen(samples.standing(empty = true)) } }

    @Test fun standingOldServer() = full("standing_old_server", 640) { samples ->
        AppScaffold(Destination.More, {}) { StandingScreen(samples.standing(problem = Problem.Incompatible(1, 3, "0.0.18", needed = 4))) }
    }

    @Test fun standingItem() = shot("standing_item", long = true) { samples, scroll ->
        AppScaffold(Destination.More, {}) { StandingItemScreen(samples.standing(), samples.standingMedication, scroll = scroll) }
    }

    /** A sheet over the page it was opened from: that of a medication, or the list. */
    private fun overStanding(name: String, medication: (Samples) -> String? = { it.standingMedication }, sheet: @Composable (Samples) -> Unit) = shot(name) { samples, _ ->
        val behind = @Composable {
            AppScaffold(Destination.More, {}) {
                medication(samples)?.let { StandingItemScreen(samples.standing(), it) } ?: StandingScreen(samples.standing())
            }
        }
        OverlayFrame(behind) { sheet(samples) }
    }

    @Test fun phaseNewSheet() = overStanding("sheet_phase_new", { null }) { PhaseSheet(it.phaseForm(PhaseMode.New), PhaseActions()) }

    @Test fun phaseChangeSheet() = overStanding("sheet_phase_change") { PhaseSheet(it.phaseForm(PhaseMode.Change), PhaseActions()) }

    @Test fun phaseEditSheet() = overStanding("sheet_phase_edit") { PhaseSheet(it.phaseForm(PhaseMode.Edit), PhaseActions()) }

    /** The whole form in one picture. */
    @Test fun phaseNewFull() = full("sheet_phase_new", 1250, largestDp = 2200) { PhaseSheet(it.phaseForm(PhaseMode.New), PhaseActions()) }

    @Test fun phaseIssuesFull() = full("sheet_phase_issues", 1150) { PhaseSheet(it.phaseForm(PhaseMode.New, issues = true), PhaseActions()) }

    @Test fun phaseUncountedFull() = full("sheet_phase_uncounted", 1250) { PhaseSheet(it.phaseForm(PhaseMode.Edit, counts = false), PhaseActions()) }

    @Test fun phaseOverFull() = full("sheet_phase_over", 640) { samples ->
        OverlayFrame({ AppScaffold(Destination.More, {}) { StandingItemScreen(samples.standing(), samples.standingMedication) } }) {
            PhaseSheet(samples.phaseForm(PhaseMode.Change, over = true), PhaseActions())
        }
    }

    @Test fun pauseLastDayFull() = full("sheet_pause_last_day", 640) { samples ->
        OverlayFrame({ AppScaffold(Destination.More, {}) { StandingItemScreen(samples.standing(), samples.pause().medication!!.medicationId) } }) {
            PauseSheet(samples.pause(last = true), PauseActions())
        }
    }

    @Test fun pauseSheet() = overStanding("sheet_pause", { it.pause().medication!!.medicationId }) { PauseSheet(it.pause(), PauseActions()) }

    @Test fun endSheet() = overStanding("sheet_end") { PauseSheet(it.pause(ending = true), PauseActions()) }

    @Test fun intakeSheet() = shot("sheet_intake") { samples, _ ->
        OverlayFrame({ Today(samples) }) { IntakeSheet(samples.intakes(), IntakeActions()) }
    }

    @Test fun intakeOutdatedFull() = full("sheet_intake_outdated", 640) { samples ->
        OverlayFrame({ Today(samples) }) { IntakeSheet(samples.intakes(outdated = true), IntakeActions()) }
    }

    @Test fun sheetIntakePause() = full("sheet_intake_pause", 760, largestDp = 1300) { samples ->
        OverlayFrame({ Today(samples) }) { IntakeSheet(samples.intakesAsPlanned(), IntakeActions()) }
    }

    @Test fun medicationCountedSheet() = sheet("sheet_medication_counted") { it.entry(EntryKind.Medication, counted = true) }

    @Test fun settleIntakeFull() = full("settle_intake", 640) { samples ->
        AppScaffold(Destination.More, {}) { SettleItemScreen(samples.settleItem(samples.issueIntake), zone = Samples.ZONE) }
    }

    @Test fun settleOverlapFull() = full("settle_overlap", 640) { samples ->
        AppScaffold(Destination.More, {}) { SettleItemScreen(samples.settleItem(samples.issueOverlap), zone = Samples.ZONE) }
    }

    @Test fun catalogColors() = catalog("colors", 900) { CatalogColors() }

    @Test fun catalogTypography() = catalog("typography", 600) { CatalogTypography() }

    @Test fun catalogControls() = catalog("controls", 990) { CatalogControls() }

    @Test fun catalogFeedback() = catalog("feedback", 930) { CatalogFeedback() }

    @Test fun catalogStructure() = catalog("structure", 1080) { CatalogStructure() }

    // ---- Trials (phase 3f-7) -----------------------------------------------------------------------

    private fun trialList(name: String, heightDp: Int, data: (Samples) -> TrialsData) =
        full(name, heightDp) { samples -> AppScaffold(Destination.More, {}) { TrialsScreen(data(samples)) } }

    private fun trialPage(name: String, heightDp: Int, largestDp: Int? = null, data: (Samples) -> TrialData) =
        full(name, heightDp, largestDp) { samples -> AppScaffold(Destination.More, {}) { TrialScreen(data(samples)) } }

    @Test fun trials() = shot("trials", long = true) { samples, scroll -> AppScaffold(Destination.More, {}) { TrialsScreen(samples.trials.list(), scroll = scroll) } }

    @Test fun trialsWaiting() = trialList("trials_waiting", 640) { it.trials.listWaiting() }

    @Test fun trialsEmpty() = trialList("trials_empty", 640) { it.trials.list(empty = true) }

    @Test fun trialsOldServer() = trialList("trials_old_server", 640) { it.trials.list(problem = Problem.Incompatible(1, 5, "0.0.21", needed = 6)) }

    @Test fun trial() = shot("trial", long = true) { samples, scroll -> AppScaffold(Destination.More, {}) { TrialScreen(samples.trials.worse(), scroll = scroll) } }

    @Test fun trialFull() = trialPage("trial", 1000, largestDp = 2450) { it.trials.worse("NOT_TOLERATED") }

    @Test fun trialRepeated() = trialPage("trial_repeated", 2000) { it.trials.repeated() }

    @Test fun trialRunning() = trialPage("trial_running", 800) { it.trials.runningDetail() }

    @Test fun trialCritical() = trialPage("trial_critical", 1000, largestDp = 2300) { it.trials.runningDetail(critical = true) }

    @Test fun trialWaiting() = trialPage("trial_waiting", 860) { it.trials.waiting() }

    @Test fun trialEarly() = trialPage("trial_early", 1000) { it.trials.early() }

    @Test fun trialPlanned() = trialPage("trial_planned", 640) { it.trials.planned() }

    @Test fun trialHeld() = trialPage("trial_held", 1100, largestDp = 2700) { it.trials.heldDetail() }

    @Test fun trialHeldBeside() = trialPage("trial_held_beside", 1300, largestDp = 2900) { it.trials.heldBesideDetail() }

    @Test fun trialEnergyOnly() = trialPage("trial_energy_only", 900) { it.trials.energyOnlyDetail() }

    @Test fun trialNotComparable() = trialPage("trial_not_comparable", 860) { it.trials.notComparable() }

    @Test fun todayTrial() = shot("today_trial") { samples, scroll ->
        AppScaffold(Destination.Today, {}) { TodayScreen(samples.trials.today(), scroll = scroll, zone = Samples.ZONE, now = samples.now) }
    }

    @Test fun todayTrialEnergy() = full("today_trial_energy", 900) { samples ->
        AppScaffold(Destination.Today, {}) { TodayScreen(samples.trials.today(energy = Samples.Energy.Asked, ready = true), zone = Samples.ZONE, now = samples.now) }
    }

    @Test fun todayTrialWithout() = full("today_trial_without", 700, largestDp = 1200) { samples ->
        AppScaffold(Destination.Today, {}) { TodayScreen(samples.trials.today(without = true, critical = true, ready = true), zone = Samples.ZONE, now = samples.now) }
    }

    @Test fun todayTrialUnknown() = full("today_trial_unknown", 700) { samples ->
        AppScaffold(Destination.Today, {}) { TodayScreen(samples.trials.todayUnknown(), zone = Samples.ZONE, now = samples.now) }
    }

    @Test fun todayTrialHeld() = full("today_trial_held", 700, largestDp = 1200) { samples ->
        AppScaffold(Destination.Today, {}) { TodayScreen(samples.trials.todayHeld(), zone = Samples.ZONE, now = samples.now) }
    }

    @Test fun todayTrialEnded() = full("today_trial_ended", 700, largestDp = 1200) { samples ->
        AppScaffold(Destination.Today, {}) { TodayScreen(samples.trials.todayEnded(), zone = Samples.ZONE, now = samples.now) }
    }

    @Test fun standingTrial() = full("standing_trial", 900) { samples -> AppScaffold(Destination.More, {}) { StandingScreen(samples.trials.standing()) } }

    @Test fun standingTrialNew() = full("standing_trial_new", 1000) { samples -> AppScaffold(Destination.More, {}) { StandingScreen(samples.trials.standing(new = true)) } }

    @Test fun standingItemTrial() = full("standing_item_trial", 760) { samples ->
        AppScaffold(Destination.More, {}) { StandingItemScreen(samples.trials.standing(), samples.trials.medicationTried) }
    }

    @Test fun cardTrial() = full("card_trial", 1200) { samples -> AppScaffold(Destination.More, {}) { EmergencyCardScreen(samples.trials.card(), zone = Samples.ZONE) } }

    private fun trialSheet(name: String, content: @Composable (TrialSamples) -> Unit) = shot(name) { samples, _ ->
        OverlayFrame({ AppScaffold(Destination.More, {}) { TrialsScreen(samples.trials.list()) } }) { content(samples.trials) }
    }

    private fun trialForm(name: String, heightDp: Int, largestDp: Int? = null, content: @Composable (TrialSamples) -> Unit) = full(name, heightDp, largestDp) { samples ->
        OverlayFrame({ AppScaffold(Destination.More, {}) { TrialsScreen(samples.trials.list()) } }) { content(samples.trials) }
    }

    @Test fun trialKindsSheet() = trialSheet("sheet_trial_kinds") { TrialStartSheet(it.kinds(), TrialStartActions()) }

    @Test fun trialFoodSheet() = trialSheet("sheet_trial_food") { TrialStartSheet(it.startFood(), TrialStartActions()) }

    @Test fun trialFoodForm() = trialForm("sheet_trial_food", 1000, largestDp = 1900) { TrialStartSheet(it.startFood(), TrialStartActions()) }

    @Test fun trialMedicationForm() = trialForm("sheet_trial_medication", 1200) { TrialStartSheet(it.startMedication(), TrialStartActions()) }

    @Test fun trialLateForm() = trialForm("sheet_trial_late", 1400) { TrialStartSheet(it.startLate(), TrialStartActions()) }

    @Test fun trialRegularForm() = trialForm("sheet_trial_regular", 1200) { TrialStartSheet(it.startRegular(), TrialStartActions()) }

    @Test fun trialDoseForm() = trialForm("sheet_trial_dose", 1300) { TrialStartSheet(it.startDose(), TrialStartActions()) }

    @Test fun trialAfterReactionForm() = trialForm("sheet_trial_reaction", 1400, largestDp = 3000) { TrialStartSheet(it.startAfterReaction(), TrialStartActions()) }

    @Test fun trialPastForm() = trialForm("sheet_trial_past", 1100, largestDp = 2400) { TrialStartSheet(it.startPast(), TrialStartActions()) }

    @Test fun trialWithoutForm() = trialForm("sheet_trial_none", 800) { TrialStartSheet(it.startWithout(), TrialStartActions()) }

    @Test fun trialUnknownForm() = trialForm("sheet_trial_unknown", 900) { TrialStartSheet(it.startUnknown(), TrialStartActions()) }

    @Test fun trialEndSheet() = trialSheet("sheet_trial_end") { TrialEndSheet(it.ending(), TrialEditActions()) }

    @Test fun trialEndDoseSheet() = trialSheet("sheet_trial_end_dose") { TrialEndSheet(it.endingDose(), TrialEditActions()) }

    @Test fun trialAskingForm() = trialForm("sheet_trial_edit_asking", 1200, largestDp = 2600) { TrialEditSheet(it.editingAsking(), TrialEditActions()) }

    @Test fun trialEditSheet() = trialSheet("sheet_trial_edit") { TrialEditSheet(it.editing(), TrialEditActions()) }

    @Test fun trialEditLateForm() = trialForm("sheet_trial_edit_late", 900) { TrialEditSheet(it.editingLate(), TrialEditActions()) }

    @Test fun trialDeleteForm() = trialForm("sheet_trial_delete", 900) { TrialEditSheet(it.editing(deleting = true), TrialEditActions()) }

    @Test fun trialEditDoseForm() = trialForm("sheet_trial_edit_dose", 900) { TrialEditSheet(it.editingDose(), TrialEditActions()) }

    @Test fun trialDeleteDoseForm() = trialForm("sheet_trial_delete_dose", 1000) { TrialEditSheet(it.editingDose(deleting = true), TrialEditActions()) }

    @Test fun settleTrial() = full("settle_trial", 760) { samples ->
        AppScaffold(Destination.More, {}) { SettleItemScreen(samples.settleItem(samples.trials.issue).copy(catalog = samples.trials.catalog()), zone = Samples.ZONE) }
    }

    @Test fun settleTrialDeleted() = full("settle_trial_deleted", 760) { samples ->
        AppScaffold(Destination.More, {}) { SettleItemScreen(samples.settleItem(samples.trials.issueDeleted).copy(catalog = samples.trials.catalog()), zone = Samples.ZONE) }
    }
}
