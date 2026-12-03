package io.github.kaleb233.mcas.screenshots

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalResources
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.kaleb233.mcas.client.LiveState
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.designsystem.catalog.CatalogColors
import io.github.kaleb233.mcas.designsystem.catalog.CatalogControls
import io.github.kaleb233.mcas.designsystem.catalog.CatalogFeedback
import io.github.kaleb233.mcas.designsystem.catalog.CatalogStructure
import io.github.kaleb233.mcas.designsystem.catalog.CatalogTypography
import io.github.kaleb233.mcas.designsystem.component.OverlayFrame
import io.github.kaleb233.mcas.designsystem.theme.McasTheme
import io.github.kaleb233.mcas.preview.Samples
import io.github.kaleb233.mcas.ui.AppScaffold
import io.github.kaleb233.mcas.ui.Destination
import io.github.kaleb233.mcas.ui.EntryKind
import io.github.kaleb233.mcas.ui.entry.EntryActions
import io.github.kaleb233.mcas.ui.entry.EntrySheet
import io.github.kaleb233.mcas.ui.entry.EntryUiState
import io.github.kaleb233.mcas.ui.entry.Issue
import io.github.kaleb233.mcas.ui.screens.AppMode
import io.github.kaleb233.mcas.ui.catalog.CatalogItemState
import io.github.kaleb233.mcas.ui.catalog.CatalogSheet
import io.github.kaleb233.mcas.ui.catalog.CatalogSheetActions
import io.github.kaleb233.mcas.ui.catalog.CatalogType
import io.github.kaleb233.mcas.ui.screens.CatalogScreen
import io.github.kaleb233.mcas.ui.screens.EmergencyCardScreen
import io.github.kaleb233.mcas.ui.screens.HistoryScreen
import io.github.kaleb233.mcas.ui.screens.LicensesScreen
import io.github.kaleb233.mcas.ui.screens.MoreActions
import io.github.kaleb233.mcas.ui.screens.MoreScreen
import io.github.kaleb233.mcas.ui.screens.PairScreen
import io.github.kaleb233.mcas.ui.screens.DiscardDialog
import io.github.kaleb233.mcas.ui.screens.ProfileActions
import io.github.kaleb233.mcas.ui.screens.ProfileScreen
import io.github.kaleb233.mcas.ui.screens.ReactionScreen
import io.github.kaleb233.mcas.ui.screens.ReactionsScreen
import io.github.kaleb233.mcas.ui.screens.SetupModeScreen
import io.github.kaleb233.mcas.ui.screens.TodayScreen
import org.junit.Test
import kotlin.math.roundToInt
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

    /** A whole long page in one picture, for the review (two variants are enough). */
    private fun full(name: String, heightDp: Int, content: @Composable (Samples) -> Unit) {
        if (variant.name != "light_de_small" && variant.name != "dark_en_small") return
        capture("${name}_full/${variant.name}", variant.qualifiers(heightDp)) { content(it) }
    }

    @Composable
    private fun Today(samples: Samples) = AppScaffold(Destination.Today, {}) {
        TodayScreen(samples.today(), zone = Samples.ZONE)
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
        AppScaffold(Destination.Today, {}) { TodayScreen(samples.today(), scroll = scroll, zone = Samples.ZONE) }
    }

    @Test fun todayFull() = full("today", 1900) { samples ->
        AppScaffold(Destination.Today, {}) { TodayScreen(samples.today(), zone = Samples.ZONE) }
    }

    @Test fun todayEmptyOffline() = shot("today_empty_offline") { samples, scroll ->
        AppScaffold(Destination.Today, {}) {
            TodayScreen(samples.today(offline = true, empty = true), scroll = scroll, zone = Samples.ZONE)
        }
    }

    @Test fun todayUnreachable() = shot("today_unreachable") { samples, scroll ->
        AppScaffold(Destination.Today, {}) {
            TodayScreen(samples.today(problem = Problem.HostNotFound, loading = true), scroll = scroll, zone = Samples.ZONE)
        }
    }

    @Test fun drinkSheet() = sheet("sheet_drink") { it.entry(EntryKind.Drink) }

    @Test fun drinkSheetEdit() = sheet("sheet_drink_edit") { it.entry(EntryKind.Drink, editing = true) }

    @Test fun drinkSheetUnknown() = sheet("sheet_drink_unknown") { it.entry(EntryKind.Drink, unknown = true, problem = Problem.Timeout(true)) }

    @Test fun mealSheet() = sheet("sheet_meal") { it.entry(EntryKind.Meal) }

    @Test fun medicationSheet() = sheet("sheet_medication") { it.entry(EntryKind.Medication) }

    @Test fun tagSheet() = sheet("sheet_tag") { it.entry(EntryKind.Tag) }

    @Test fun nightSheet() = sheet("sheet_night") { it.entry(EntryKind.Night) }

    @Test fun symptomSheet() = sheet("sheet_symptom") { it.entry(EntryKind.Symptom) }

    @Test fun reactionSheet() = sheet("sheet_reaction") { it.entry(EntryKind.Reaction) }

    @Test fun vitalsSheet() = sheet("sheet_vitals") { it.entry(EntryKind.Vitals, issues = setOf(Issue.BloodPressurePair)) }

    @Test fun history() = shot("history", long = true) { samples, scroll ->
        AppScaffold(Destination.History, {}) { HistoryScreen(samples.history(), scroll = scroll) }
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
            MoreScreen(samples.more(), scroll = scroll, appVersion = "0.1.2", actions = MoreActions(setLanguage = {}))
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

    @Test fun catalogColors() = catalog("colors", 900) { CatalogColors() }

    @Test fun catalogTypography() = catalog("typography", 600) { CatalogTypography() }

    @Test fun catalogControls() = catalog("controls", 990) { CatalogControls() }

    @Test fun catalogFeedback() = catalog("feedback", 930) { CatalogFeedback() }

    @Test fun catalogStructure() = catalog("structure", 1080) { CatalogStructure() }
}
