package io.github.kaleb233.mcas.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.dialog
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.mcas.core.PairingLink
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.Notice
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.data.SessionState
import io.github.kaleb233.mcas.designsystem.component.McasSnackbar
import io.github.kaleb233.mcas.designsystem.component.Notice as NoticeView
import io.github.kaleb233.mcas.designsystem.component.PrimaryButton
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.Spacing
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.ui.entry.EntryActions
import io.github.kaleb233.mcas.ui.entry.EntrySheet
import io.github.kaleb233.mcas.ui.entry.EntryViewModel
import io.github.kaleb233.mcas.ui.more.MoreViewModel
import io.github.kaleb233.mcas.ui.screens.AppMode
import io.github.kaleb233.mcas.ui.screens.LanguageChoice
import io.github.kaleb233.mcas.ui.screens.LicensesScreen
import io.github.kaleb233.mcas.ui.screens.MoreActions
import io.github.kaleb233.mcas.ui.screens.MoreScreen
import io.github.kaleb233.mcas.ui.screens.PairActions
import io.github.kaleb233.mcas.ui.screens.PairScreen
import io.github.kaleb233.mcas.ui.screens.SetupModeScreen
import io.github.kaleb233.mcas.ui.screens.TodayActions
import io.github.kaleb233.mcas.ui.screens.TodayScreen
import io.github.kaleb233.mcas.ui.setup.PairViewModel
import io.github.kaleb233.mcas.ui.today.TodayViewModel
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.time.LocalDate

@Serializable
object SetupModeRoute

@Serializable
data class PairRoute(val url: String? = null, val code: String? = null)

@Serializable
object TodayRoute

@Serializable
object MoreRoute

@Serializable
object LicensesRoute

/** One entry sheet: a new entry of [kind] on [date], or the entry [id] to edit. */
@Serializable
data class EntryRoute(val kind: String, val date: String, val id: String? = null)

/** Platform features the screens use, passed in from the activity. */
class Platform(
    val openCamera: () -> Boolean,
    val deviceName: String,
    val language: () -> LanguageChoice,
    /** Null before Android 13: the app follows the phone's language. */
    val setLanguage: ((LanguageChoice) -> Unit)?,
)

/** Setup while unpaired, the journal once paired (ADR 0016: client mode). */
@Composable
fun McasApp(graph: AppGraph, link: PairingLink?, onLinkUsed: () -> Unit, platform: Platform) {
    val session by graph.session.state.collectAsStateWithLifecycle()
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
        when (session) {
            SessionState.Loading -> Unit
            SessionState.Unpaired -> SetupFlow(graph, link, onLinkUsed, platform)
            is SessionState.Paired -> MainFlow(graph, link, onLinkUsed, platform)
        }
    }
}

@Composable
private fun SetupFlow(graph: AppGraph, link: PairingLink?, onLinkUsed: () -> Unit, platform: Platform) {
    val nav = rememberNavController()
    LaunchedEffect(link) {
        if (link != null) {
            nav.navigate(PairRoute(link.serverUrl, link.code))
            onLinkUsed()
        }
    }
    NavHost(nav, startDestination = SetupModeRoute) {
        composable<SetupModeRoute> {
            SetupModeScreen(AppMode.Client, onContinue = { nav.navigate(PairRoute()) })
        }
        composable<PairRoute> { entry ->
            val route = entry.toRoute<PairRoute>()
            val vm: PairViewModel = viewModel { PairViewModel(graph, createSavedStateHandle(), platform.deviceName) }
            val state by vm.state.collectAsStateWithLifecycle()
            LaunchedEffect(route) {
                // A link arrives once; it fills the form and checks the address, the person confirms.
                if (route.url != null && route.code != null) vm.useLink(PairingLink(route.url, route.code))
            }
            var cameraMissing by remember { mutableStateOf(false) }
            Column {
                if (cameraMissing) NoticeView(stringResource(R.string.pair_no_camera), Tone.Yellow, TablerIcons.AlertCircle, Modifier.padding(Spacing.md))
                PairScreen(
                    state,
                    actions = PairActions(
                        edit = vm::edit,
                        openCamera = { cameraMissing = !platform.openCamera() },
                        check = vm::check,
                        pair = vm::pair,
                        back = { if (state.confirm != null) vm.back() else nav.popBackStack() },
                        change = vm::back,
                    ),
                )
            }
        }
    }
}

@Composable
private fun MainFlow(graph: AppGraph, link: PairingLink?, onLinkUsed: () -> Unit, platform: Platform) {
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val res = LocalResources.current
    val invalid by graph.session.invalid.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        graph.notices.collect { notice ->
            val text = when (notice) {
                is Notice.Saved -> conflictText(res, R.string.notice_saved, notice.conflicts)
                is Notice.Deleted -> conflictText(res, R.string.notice_deleted, notice.conflicts)
                Notice.GoneMeanwhile -> res.getString(R.string.error_deleted)
                is Notice.Failed -> res.getString(R.string.notice_not_saved, problemText(notice.problem, res).title)
            }
            snackbar.showSnackbar(text)
        }
    }
    LaunchedEffect(link) {
        if (link != null) {
            snackbar.showSnackbar(res.getString(R.string.pair_already_paired))
            onLinkUsed()
        }
    }
    val back by nav.currentBackStackEntryAsState()
    val selected = when {
        back?.destination?.route?.contains("MoreRoute") == true -> Destination.More
        else -> Destination.Today
    }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            invalid?.let {
                // Never silently: the token stays until the person decides to pair again (ADR 0017).
                Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.md, vertical = Spacing.xs)) {
                    NoticeView(stringResource(R.string.pairing_invalid_title), Tone.Red, TablerIcons.PlugConnectedX, text = stringResource(R.string.pairing_invalid_text))
                    PrimaryButton(stringResource(R.string.pairing_invalid_action), { scope.launch { graph.session.forget() } }, Modifier.fillMaxWidth().padding(top = Spacing.xs))
                }
            }
            AppScaffold(selected, { destination -> navigateTo(nav, destination) }, Modifier.weight(1f), destinations = ACTIVE_DESTINATIONS) {
                NavHost(nav, startDestination = TodayRoute) {
                    composable<TodayRoute> {
                        val vm: TodayViewModel = viewModel { TodayViewModel(graph, createSavedStateHandle()) }
                        val data by vm.state.collectAsStateWithLifecycle()
                        TodayScreen(
                            data,
                            zone = graph.zone(),
                            actions = TodayActions(
                                previousDay = vm::previousDay,
                                nextDay = vm::nextDay,
                                pickDate = vm::setDate,
                                add = { kind -> nav.navigate(EntryRoute(kind.name, data.date.toString())) },
                                open = { kind, id -> nav.navigate(EntryRoute(kind.name, data.date.toString(), id)) },
                                checkIn = vm::setCheckIn,
                                retry = vm::refresh,
                            ),
                        )
                    }
                    composable<MoreRoute> {
                        val vm: MoreViewModel = viewModel { MoreViewModel(graph) }
                        val data by vm.state.collectAsStateWithLifecycle()
                        MoreScreen(
                            data,
                            appVersion = graph.appVersion,
                            language = platform.language(),
                            actions = MoreActions(
                                setTheme = vm::setTheme,
                                setLanguage = platform.setLanguage,
                                disconnect = vm::disconnect,
                                retryLive = { vm.retryLive() },
                                openLicenses = { nav.navigate(LicensesRoute) },
                            ),
                        )
                    }
                    composable<LicensesRoute> { LicensesScreen(onBack = { nav.popBackStack() }) }
                    dialog<EntryRoute>(dialogProperties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) { entry ->
                        val route = entry.toRoute<EntryRoute>()
                        val vm: EntryViewModel = viewModel {
                            EntryViewModel(graph, createSavedStateHandle(), EntryKind.valueOf(route.kind), LocalDate.parse(route.date), route.id)
                        }
                        val state by vm.state.collectAsStateWithLifecycle()
                        LaunchedEffect(state.done) { if (state.done) nav.popBackStack() }
                        EntryDialog {
                            EntrySheet(
                                state,
                                EntryActions(
                                    edit = vm::edit,
                                    save = vm::save,
                                    delete = vm::delete,
                                    cancelDelete = vm::cancelDelete,
                                    close = vm::close,
                                    createFood = vm::createFood,
                                    createTag = vm::createTag,
                                    createMedication = vm::createMedication,
                                ),
                                zone = graph.zone(),
                            )
                        }
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 88.dp, start = Spacing.md, end = Spacing.md)) { data ->
            McasSnackbar(data.visuals.message)
        }
    }
}

/** The sheet over a dimmed screen, above the keyboard; a tap outside does not close it (typed data would be lost). */
@Composable
private fun EntryDialog(content: @Composable () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f)).imePadding().navigationBarsPadding().statusBarsPadding().padding(top = 32.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Box(Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}) { content() }
    }
}

private fun navigateTo(nav: NavHostController, destination: Destination) {
    val route: Any = when (destination) {
        Destination.More -> MoreRoute
        else -> TodayRoute
    }
    nav.navigate(route) {
        popUpTo(TodayRoute) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

private fun conflictText(res: android.content.res.Resources, base: Int, conflicts: List<String>): String {
    val fields = conflicts.mapNotNull { field ->
        if (field == com.mcas.core.api.Protocol.DELETED_AFTER_CHANGE) res.getString(R.string.notice_deleted_after_change) else conflictFieldLabel(field)?.let(res::getString)
    }.distinct()
    return if (fields.isEmpty()) res.getString(base) else res.getString(base) + " · " + res.getString(R.string.notice_conflicts, fields.joinToString(", "))
}
