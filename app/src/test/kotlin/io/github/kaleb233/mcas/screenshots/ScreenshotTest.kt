package io.github.kaleb233.mcas.screenshots

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import com.github.takahirom.roborazzi.captureRoboImage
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
import io.github.kaleb233.mcas.ui.screens.AppMode
import io.github.kaleb233.mcas.ui.screens.DrinkSheet
import io.github.kaleb233.mcas.ui.screens.EmergencyCardScreen
import io.github.kaleb233.mcas.ui.screens.HistoryScreen
import io.github.kaleb233.mcas.ui.screens.MoreScreen
import io.github.kaleb233.mcas.ui.screens.PairScreen
import io.github.kaleb233.mcas.ui.screens.ReactionSheet
import io.github.kaleb233.mcas.ui.screens.ReactionsScreen
import io.github.kaleb233.mcas.ui.screens.SetupModeScreen
import io.github.kaleb233.mcas.ui.screens.SymptomSheet
import io.github.kaleb233.mcas.ui.screens.TodayScreen
import org.junit.Test
import kotlin.math.roundToInt
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Every screen of the design review in the whole matrix (ADR 0019). Reference images live in
 * `src/test/screenshots/<screen>/<variant>.png`; `recordRoborazziDebug` writes them, `verifyRoborazziDebug` compares.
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
        if (variant.language != "de" || variant.size != PhoneSize.Small) return
        capture("catalog_$name/${variant.name}", variant.qualifiers((heightDp * variant.fontScale).roundToInt())) { content() }
    }

    @Test fun setupMode() = shot("setup_mode", long = true) { _, scroll -> SetupModeScreen(AppMode.Client, scroll = scroll) }

    @Test fun pairing() = shot("pairing", long = true) { samples, scroll -> PairScreen(samples.pair(), scroll = scroll) }

    @Test fun today() = shot("today", long = true) { samples, scroll ->
        AppScaffold(Destination.Today, {}) { TodayScreen(samples.today(), scroll = scroll) }
    }

    @Test fun todayEmptyOffline() = shot("today_empty_offline") { samples, scroll ->
        AppScaffold(Destination.Today, {}) { TodayScreen(samples.today(offline = true, empty = true), scroll = scroll) }
    }

    @Test fun drinkSheet() = shot("sheet_drink") { samples, _ ->
        OverlayFrame({ AppScaffold(Destination.Today, {}) { TodayScreen(samples.today()) } }) { DrinkSheet(samples.drink()) }
    }

    @Test fun symptomSheet() = shot("sheet_symptom") { samples, _ ->
        OverlayFrame({ AppScaffold(Destination.Today, {}) { TodayScreen(samples.today()) } }) { SymptomSheet(samples.symptoms()) }
    }

    @Test fun reactionSheet() = shot("sheet_reaction") { samples, _ ->
        OverlayFrame({ AppScaffold(Destination.Today, {}) { TodayScreen(samples.today()) } }) { ReactionSheet(samples.reactionDraft()) }
    }

    @Test fun history() = shot("history", long = true) { samples, scroll ->
        AppScaffold(Destination.History, {}) { HistoryScreen(samples.history(), scroll = scroll) }
    }

    @Test fun reactions() = shot("reactions", long = true) { samples, scroll ->
        AppScaffold(Destination.Reactions, {}) { ReactionsScreen(samples.reactions(), scroll = scroll) }
    }

    @Test fun emergencyCard() = shot("emergency_card", long = true) { samples, scroll -> EmergencyCardScreen(samples.profile(), scroll = scroll) }

    @Test fun more() = shot("more", long = true) { samples, scroll ->
        AppScaffold(Destination.More, {}) { MoreScreen(samples.more(), scroll = scroll) }
    }

    @Test fun catalogColors() = catalog("colors", 900) { CatalogColors() }

    @Test fun catalogTypography() = catalog("typography", 600) { CatalogTypography() }

    @Test fun catalogControls() = catalog("controls", 990) { CatalogControls() }

    @Test fun catalogFeedback() = catalog("feedback", 930) { CatalogFeedback() }

    @Test fun catalogStructure() = catalog("structure", 1080) { CatalogStructure() }
}
