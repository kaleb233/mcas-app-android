package io.github.kaleb233.mcas.preview

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import io.github.kaleb233.mcas.designsystem.catalog.CatalogColors
import io.github.kaleb233.mcas.designsystem.catalog.CatalogControls
import io.github.kaleb233.mcas.designsystem.catalog.CatalogFeedback
import io.github.kaleb233.mcas.designsystem.catalog.CatalogStructure
import io.github.kaleb233.mcas.designsystem.catalog.CatalogTypography
import io.github.kaleb233.mcas.designsystem.component.McasTopBar
import io.github.kaleb233.mcas.ui.AppScaffold
import io.github.kaleb233.mcas.ui.Destination
import io.github.kaleb233.mcas.ui.EntryKind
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

private enum class Route { Setup, Pair, Main, Card, Catalog }

/**
 * The design preview of phase 3b: every screen with synthetic data, clickable, without a server. Phase 3c replaces it
 * with the real client.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DesignPreviewApp() {
    val configuration = LocalConfiguration.current
    val resources = LocalResources.current
    val samples = remember(configuration) { Samples(resources) }
    var route by rememberSaveable { mutableStateOf(Route.Setup) }
    var tab by rememberSaveable { mutableStateOf(Destination.Today) }
    var mode by rememberSaveable { mutableStateOf(AppMode.Client) }
    var sheet by remember { mutableStateOf<EntryKind?>(null) }

    BackHandler(route != Route.Setup) {
        route = when (route) {
            Route.Pair -> Route.Setup
            else -> Route.Main
        }
    }
    when (route) {
        Route.Setup -> SetupModeScreen(mode, Modifier.navigationBarsPadding(), onSelect = { mode = it }, onContinue = { route = Route.Pair })
        Route.Pair -> PairScreen(samples.pair(), Modifier.navigationBarsPadding(), onBack = { route = Route.Setup }, onPair = { route = Route.Main })
        Route.Card -> EmergencyCardScreen(samples.profile(), Modifier.navigationBarsPadding(), onBack = { route = Route.Main })
        Route.Catalog -> CatalogPager { route = Route.Main }
        Route.Main -> AppScaffold(tab, { tab = it }) {
            when (tab) {
                Destination.Today -> TodayScreen(samples.today(), onQuickAdd = { sheet = it }, onEmergencyCard = { route = Route.Card })
                Destination.History -> HistoryScreen(samples.history())
                Destination.Reactions -> ReactionsScreen(samples.reactions())
                Destination.More -> MoreScreen(
                    samples.more(),
                    onEmergencyCard = { route = Route.Card },
                    onOpen = { if (it == "licenses") route = Route.Catalog },
                )
            }
        }
    }
    sheet?.let { kind ->
        ModalBottomSheet(
            onDismissRequest = { sheet = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            dragHandle = null,
            shape = RectangleShape,
            containerColor = Color.Transparent,
            tonalElevation = androidx.compose.ui.unit.Dp.Hairline,
        ) {
            val close = { sheet = null }
            when (kind) {
                EntryKind.Symptom -> SymptomSheet(samples.symptoms(), onClose = close)
                EntryKind.Reaction -> ReactionSheet(samples.reactionDraft(), onClose = close)
                else -> DrinkSheet(samples.drink(), onClose = close)
            }
        }
    }
}

/** The component catalogue, one page per topic (reached from "Licences" in the preview, a developer shortcut). */
@Composable
private fun CatalogPager(onBack: () -> Unit) {
    val pages: List<@Composable () -> Unit> = listOf({ CatalogColors() }, { CatalogTypography() }, { CatalogControls() }, { CatalogFeedback() }, { CatalogStructure() })
    val pager = rememberPagerState { pages.size }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        McasTopBar("Design-System ${pager.currentPage + 1}/${pages.size}", onBack = onBack)
        HorizontalPager(pager, Modifier.weight(1f)) { pages[it]() }
    }
}
