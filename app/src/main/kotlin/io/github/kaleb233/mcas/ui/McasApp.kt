package io.github.kaleb233.mcas.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.dialog
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.mcas.core.PairingLink
import com.mcas.core.api.McasJson
import com.mcas.core.api.ScheduleSuggestionDto
import com.mcas.core.sync.SyncIssue
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.Notice
import io.github.kaleb233.mcas.OpenCard
import io.github.kaleb233.mcas.OpenEntry
import io.github.kaleb233.mcas.OpenSymptoms
import io.github.kaleb233.mcas.OpenToday
import io.github.kaleb233.mcas.Opening
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.data.Connection
import io.github.kaleb233.mcas.data.Fetch
import io.github.kaleb233.mcas.data.LocalConnection
import io.github.kaleb233.mcas.data.RemoteConnection
import io.github.kaleb233.mcas.data.SessionState
import io.github.kaleb233.mcas.designsystem.component.McasSnackbar
import io.github.kaleb233.mcas.designsystem.component.Notice as NoticeView
import io.github.kaleb233.mcas.designsystem.component.PrimaryButton
import io.github.kaleb233.mcas.designsystem.component.takesTaps
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.Spacing
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.ui.backup.DataViewModel
import io.github.kaleb233.mcas.ui.backup.StandaloneSetupViewModel
import io.github.kaleb233.mcas.ui.backup.StandaloneStep
import io.github.kaleb233.mcas.ui.backup.UnavailableViewModel
import io.github.kaleb233.mcas.ui.card.EmergencyCardViewModel
import io.github.kaleb233.mcas.ui.catalog.CatalogItemViewModel
import io.github.kaleb233.mcas.ui.catalog.CatalogSheet
import io.github.kaleb233.mcas.ui.catalog.CatalogSheetActions
import io.github.kaleb233.mcas.ui.catalog.CatalogType
import io.github.kaleb233.mcas.ui.catalog.CatalogViewModel
import io.github.kaleb233.mcas.ui.catalog.ItemDraft
import io.github.kaleb233.mcas.ui.catalog.UsualMealItemDraft
import io.github.kaleb233.mcas.ui.entry.EntryActions
import io.github.kaleb233.mcas.ui.entry.EntrySheet
import io.github.kaleb233.mcas.ui.entry.EntryViewModel
import io.github.kaleb233.mcas.ui.history.CurvesViewModel
import io.github.kaleb233.mcas.ui.history.HistoryView
import io.github.kaleb233.mcas.ui.history.HistoryViewModel
import io.github.kaleb233.mcas.ui.more.MoreViewModel
import io.github.kaleb233.mcas.ui.profile.ProfileViewModel
import io.github.kaleb233.mcas.ui.reactions.ReactionViewModel
import io.github.kaleb233.mcas.ui.reactions.ReactionsViewModel
import io.github.kaleb233.mcas.ui.screens.AppMode
import io.github.kaleb233.mcas.ui.screens.CardActions
import io.github.kaleb233.mcas.ui.screens.CatalogActions
import io.github.kaleb233.mcas.ui.screens.CatalogScreen
import io.github.kaleb233.mcas.ui.screens.CurvesActions
import io.github.kaleb233.mcas.ui.screens.DataActions
import io.github.kaleb233.mcas.ui.screens.DataScreen
import io.github.kaleb233.mcas.ui.screens.EmergencyCardScreen
import io.github.kaleb233.mcas.ui.screens.EveningActions
import io.github.kaleb233.mcas.ui.screens.HistoryActions
import io.github.kaleb233.mcas.ui.screens.HistoryScreen
import io.github.kaleb233.mcas.ui.screens.JoinActions
import io.github.kaleb233.mcas.ui.screens.JoinScreen
import io.github.kaleb233.mcas.ui.screens.LanguageChoice
import io.github.kaleb233.mcas.ui.screens.LicensesScreen
import io.github.kaleb233.mcas.ui.screens.LoadActions
import io.github.kaleb233.mcas.ui.screens.LoadScreen
import io.github.kaleb233.mcas.ui.screens.MoreActions
import io.github.kaleb233.mcas.ui.screens.MoreScreen
import io.github.kaleb233.mcas.ui.screens.PairActions
import io.github.kaleb233.mcas.ui.screens.PairScreen
import io.github.kaleb233.mcas.ui.screens.ProfileActions
import io.github.kaleb233.mcas.ui.screens.ProfileScreen
import io.github.kaleb233.mcas.ui.screens.ReactionActions
import io.github.kaleb233.mcas.ui.screens.ReactionScreen
import io.github.kaleb233.mcas.ui.screens.ReactionTodayActions
import io.github.kaleb233.mcas.ui.screens.ReactionsActions
import io.github.kaleb233.mcas.ui.screens.ReactionsScreen
import io.github.kaleb233.mcas.ui.screens.SettleActions
import io.github.kaleb233.mcas.ui.screens.SettleItemActions
import io.github.kaleb233.mcas.ui.screens.SettleItemScreen
import io.github.kaleb233.mcas.ui.screens.SettleScreen
import io.github.kaleb233.mcas.ui.screens.SetupModeScreen
import io.github.kaleb233.mcas.ui.screens.StandaloneSetupActions
import io.github.kaleb233.mcas.ui.screens.StandaloneSetupScreen
import io.github.kaleb233.mcas.ui.screens.StandingActions
import io.github.kaleb233.mcas.ui.screens.StandingItemScreen
import io.github.kaleb233.mcas.ui.screens.StandingScreen
import io.github.kaleb233.mcas.ui.screens.SyncActions
import io.github.kaleb233.mcas.ui.screens.SyncScreen
import io.github.kaleb233.mcas.ui.screens.SyncStartScreen
import io.github.kaleb233.mcas.ui.screens.TodayActions
import io.github.kaleb233.mcas.ui.screens.TodayScreen
import io.github.kaleb233.mcas.ui.screens.TrialActions
import io.github.kaleb233.mcas.ui.screens.TrialScreen
import io.github.kaleb233.mcas.ui.screens.TrialsActions
import io.github.kaleb233.mcas.ui.screens.TrialsScreen
import io.github.kaleb233.mcas.ui.screens.UnavailableActions
import io.github.kaleb233.mcas.ui.screens.UnavailableScreen
import io.github.kaleb233.mcas.ui.screens.UsualMealsActions
import io.github.kaleb233.mcas.ui.screens.UsualMealsScreen
import io.github.kaleb233.mcas.ui.setup.PairViewModel
import io.github.kaleb233.mcas.ui.standing.IntakeActions
import io.github.kaleb233.mcas.ui.standing.IntakeSheet
import io.github.kaleb233.mcas.ui.standing.IntakeViewModel
import io.github.kaleb233.mcas.ui.standing.PauseActions
import io.github.kaleb233.mcas.ui.standing.PauseSheet
import io.github.kaleb233.mcas.ui.standing.PauseViewModel
import io.github.kaleb233.mcas.ui.standing.PhaseActions
import io.github.kaleb233.mcas.ui.standing.PhaseMode
import io.github.kaleb233.mcas.ui.standing.PhaseSheet
import io.github.kaleb233.mcas.ui.standing.PhaseViewModel
import io.github.kaleb233.mcas.ui.standing.StandingViewModel
import io.github.kaleb233.mcas.ui.sync.JoinViewModel
import io.github.kaleb233.mcas.ui.sync.LoadViewModel
import io.github.kaleb233.mcas.ui.sync.SettleItemViewModel
import io.github.kaleb233.mcas.ui.sync.SettleViewModel
import io.github.kaleb233.mcas.ui.sync.SyncInfo
import io.github.kaleb233.mcas.ui.sync.SyncViewModel
import io.github.kaleb233.mcas.ui.today.TodayViewModel
import io.github.kaleb233.mcas.ui.trials.TrialEditActions
import io.github.kaleb233.mcas.ui.trials.TrialEditSheet
import io.github.kaleb233.mcas.ui.trials.TrialEditViewModel
import io.github.kaleb233.mcas.ui.trials.TrialEndSheet
import io.github.kaleb233.mcas.ui.trials.TrialStartActions
import io.github.kaleb233.mcas.ui.trials.TrialStartSheet
import io.github.kaleb233.mcas.ui.trials.TrialStartViewModel
import io.github.kaleb233.mcas.ui.trials.TrialViewModel
import io.github.kaleb233.mcas.ui.trials.TrialsViewModel
import java.time.LocalDate
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable
object SetupModeRoute

/** Pairing, with address and code from a link; [sync] keeps the data on this phone as well. */
@Serializable
data class PairRoute(val url: String? = null, val code: String? = null, val sync: Boolean = false)

/** Setting up standalone mode: new or from a backup, then the folder for daily backups. */
@Serializable
object StandaloneSetupRoute

/** Standalone mode's data cannot be opened. */
@Serializable
object UnavailableRoute

/** "Data on this phone": backups, and in standalone mode restoring and deleting. */
@Serializable
object DataRoute

/** The server's data is being loaded onto this phone. */
@Serializable
object LoadRoute

/** From client mode: keep the data on this phone, too. */
@Serializable
object SyncStartRoute

/** From standalone mode: what is on this phone and on the server, before both are joined. */
@Serializable
object JoinRoute

@Serializable
object SyncRoute

/** The questions of the sync, and one of them. */
@Serializable
object SettleRoute

@Serializable
data class SettleItemRoute(val table: String, val id: String)

@Serializable
object TodayRoute

@Serializable
object MoreRoute

@Serializable
object LicensesRoute

@Serializable
object HistoryRoute

@Serializable
object ReactionsRoute

/** One reaction; [date] is its day (the list endpoint is asked for the days around it). */
@Serializable
data class ReactionRoute(val id: String, val date: String)

@Serializable
data class CatalogRoute(val type: String)

/** One catalogue entry: a new one of [type] that starts with [preset] (a draft as JSON), or the entry [id] to edit. */
@Serializable
data class CatalogItemRoute(val type: String, val id: String? = null, val preset: String? = null)

/** What the person eats much the same most days. */
@Serializable
object UsualMealsRoute

@Serializable
object EmergencyCardRoute

/** The profile behind the card: a page over the tabs (a long form, saved or discarded as a whole). */
@Serializable
object ProfileRoute

/** The regular medication: all of it, and one medication with its phases. */
@Serializable
object StandingRoute

@Serializable
data class StandingItemRoute(val medicationId: String)

/** What was different about the planned intakes of a medication on [date]. */
@Serializable
data class IntakeRoute(val medicationId: String, val date: String)

/** Pausing a medication or ending it; [open]: until further notice, asked because planned phases go with it. */
@Serializable
data class PauseRoute(val medicationId: String, val end: Boolean = false, val open: Boolean = false)

/** The form of a phase in one of its modes; [suggestion] as JSON, [count] as in [PhaseViewModel]. */
@Serializable
data class PhaseRoute(val mode: String, val phaseId: String? = null, val suggestion: String? = null, val count: Boolean = false)

/** Trials: all of them, and one thing that is tried with every trial of it. */
@Serializable
object TrialsRoute

@Serializable
data class TrialRoute(val trialId: String)

/** Starting a trial: of something new, or the trial [again] once more. */
@Serializable
data class TrialStartRoute(val again: String? = null)

/** Correcting a trial, or ending it. */
@Serializable
data class TrialEditRoute(val trialId: String, val ending: Boolean = false)

/** One entry sheet: a new entry of [kind] on [date], or the entry [id] to edit. */
@Serializable
data class EntryRoute(
    val kind: String,
    val date: String,
    val id: String? = null,
    /** The reaction new symptoms came with, or the one that the [tap] at that time turns out to be about. */
    val reaction: String? = null,
    val tap: Long? = null,
)

/** Platform features the screens use, passed in from the activity. */
class Platform(
    val openCamera: () -> Boolean,
    val deviceName: String,
    val language: () -> LanguageChoice,
    /** Null before Android 13: the app follows the phone's language. */
    val setLanguage: ((LanguageChoice) -> Unit)?,
    /** Opens the phone app with a number (emergency card); never calls by itself. */
    val dial: (String) -> Unit = {},
    val openNotificationSettings: () -> Unit = {},
    /** Offers the tile for the quick settings; null before Android 13, which lets nobody but the person put it there. */
    val addReactionTile: (() -> Unit)? = null,
    /** Offers the button for the home screen; null if it takes none. */
    val addReactionButton: (() -> Unit)? = null,
)

/**
 * Setup while neither paired nor standalone, the journal once one of them is ready (ADR 0016), and the pages for data
 * that is being loaded onto this phone or cannot be opened. [opening]: where the app was opened from outside.
 */
@Composable
fun McasApp(
    graph: AppGraph,
    link: PairingLink?,
    onLinkUsed: () -> Unit,
    platform: Platform,
    opening: Opening? = null,
    onOpened: () -> Unit = {},
) {
    val session by graph.session.state.collectAsStateWithLifecycle()
    var last by rememberSaveable { mutableStateOf<AppMode?>(null) }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
        when (session) {
            SessionState.Loading -> Unit
            SessionState.NotSetUp -> {
                // What is set up next is not the continuation of what was here before.
                LaunchedEffect(Unit) { last = null }
                SetupFlow(graph, link, onLinkUsed, platform)
            }
            // Another mode starts at Today again: its pages are not those of the one before.
            is SessionState.Ready -> modeOf((session as SessionState.Ready).connection).let { mode ->
                key(mode) {
                    // Just joined: the person sees how it goes on.
                    val joined = remember { last == AppMode.Standalone && mode == AppMode.Sync }
                    LaunchedEffect(Unit) { last = mode }
                    MainFlow(graph, link, onLinkUsed, platform, opening, onOpened, openSync = joined)
                }
            }
            is SessionState.Fetching -> LoadFlow(graph, (session as SessionState.Fetching).fetch, onLinkUsed)
            is SessionState.Unavailable -> UnavailableFlow(graph, session as SessionState.Unavailable, onLinkUsed)
        }
    }
}

private fun modeOf(connection: Connection): AppMode = when (connection) {
    is RemoteConnection -> AppMode.Client
    is LocalConnection -> if (connection.sync == null) AppMode.Standalone else AppMode.Sync
}

@Composable
private fun SetupFlow(graph: AppGraph, link: PairingLink?, onLinkUsed: () -> Unit, platform: Platform) {
    val nav = rememberNavController()
    var mode by rememberSaveable { mutableStateOf(AppMode.Client) }
    LaunchedEffect(link) {
        if (link != null) {
            // The camera opens the link while the person is on the pairing page: the mode they chose before counts, and it is the same page.
            nav.navigate(PairRoute(link.serverUrl, link.code, sync = mode == AppMode.Sync)) { popUpTo<PairRoute> { inclusive = true } }
            onLinkUsed()
        }
    }
    NavHost(nav, startDestination = SetupModeRoute) {
        composable<SetupModeRoute> {
            val available by produceState(true) { value = graph.session.standaloneAvailable() }
            SetupModeScreen(
                mode,
                standaloneAvailable = available,
                onSelect = { mode = it },
                onContinue = {
                    if (mode == AppMode.Standalone && available) nav.navigate(StandaloneSetupRoute) else nav.navigate(PairRoute(sync = mode == AppMode.Sync && available))
                },
            )
        }
        composable<StandaloneSetupRoute> {
            val vm: StandaloneSetupViewModel = viewModel { StandaloneSetupViewModel(graph) }
            val state by vm.state.collectAsStateWithLifecycle()
            val chooseBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { vm.check(it.toString()) } }
            val chooseFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> uri?.let { vm.start(it.toString()) } }
            BackHandler(enabled = state.step == StandaloneStep.Folder) { vm.back() }
            StandaloneSetupScreen(
                state,
                Modifier.navigationBarsPadding(),
                zone = graph.zone(),
                actions = StandaloneSetupActions(
                    back = { if (!vm.back()) nav.popBackStack() },
                    startNew = vm::startNew,
                    chooseBackup = { chooseBackup.tryLaunch(DOCUMENTS) },
                    useBackup = vm::useBackup,
                    cancelRestore = vm::cancelRestore,
                    chooseFolder = { chooseFolder.tryLaunch(null) },
                    later = { vm.start(null) },
                ),
            )
        }
        composable<PairRoute> { entry -> PairPage(graph, entry.toRoute<PairRoute>(), platform, Modifier, onBack = { nav.popBackStack() }) }
    }
}

/** The pairing form: when setting up, and again for a synced phone that lost its pairing. */
@Composable
private fun PairPage(graph: AppGraph, route: PairRoute, platform: Platform, modifier: Modifier, onBack: () -> Unit, onDone: () -> Unit = {}) {
    val vm: PairViewModel = viewModel { PairViewModel(graph, createSavedStateHandle(), platform.deviceName, route.sync) }
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(route) {
        // A link arrives once; it fills the form and checks the address, the person confirms.
        if (route.url != null && route.code != null) vm.useLink(PairingLink(route.url, route.code))
    }
    LaunchedEffect(state.done) { if (state.done) onDone() }
    var cameraMissing by remember { mutableStateOf(false) }
    Column(modifier) {
        if (cameraMissing) NoticeView(stringResource(R.string.pair_no_camera), Tone.Yellow, TablerIcons.AlertCircle, Modifier.padding(Spacing.md))
        PairScreen(
            state,
            actions = PairActions(
                edit = vm::edit,
                openCamera = { cameraMissing = !platform.openCamera() },
                check = vm::check,
                pair = vm::pair,
                back = { if (state.confirm != null) vm.back() else onBack() },
                change = vm::back,
            ),
        )
    }
}

/** The server's data on its way to this phone; the app goes on as before once it is here or the person gives up. */
@Composable
private fun LoadFlow(graph: AppGraph, fetch: Fetch, onLinkUsed: () -> Unit) {
    LaunchedEffect(Unit) { onLinkUsed() }
    val nav = rememberNavController()
    NavHost(nav, startDestination = LoadRoute) {
        composable<LoadRoute> {
            val vm: LoadViewModel = viewModel { LoadViewModel(graph, fetch) }
            val state by vm.state.collectAsStateWithLifecycle()
            // Loads while the page is visible, and goes on by itself when the person comes back to it.
            LifecycleStartEffect(Unit) {
                vm.load()
                onStopOrDispose {}
            }
            BackHandler(onBack = vm::cancel)
            LoadScreen(state, Modifier.navigationBarsPadding(), actions = LoadActions(retry = vm::load, cancel = vm::cancel))
        }
    }
}

@Composable
private fun MainFlow(
    graph: AppGraph,
    link: PairingLink?,
    onLinkUsed: () -> Unit,
    platform: Platform,
    opening: Opening?,
    onOpened: () -> Unit,
    /** Starts on the page "Sync" instead of Today. */
    openSync: Boolean = false,
) {
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val res = LocalResources.current
    val context = LocalContext.current
    val invalid by graph.session.invalid.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        graph.notices.collect { notice ->
            // With sync, a conflict is not decided yet: it waits as a question.
            val synced = graph.sync != null
            val text = when (notice) {
                is Notice.Saved -> conflictText(res, R.string.notice_saved, notice.conflicts, synced)
                is Notice.Deleted -> conflictText(res, R.string.notice_deleted, notice.conflicts, synced)
                is Notice.ProfileSaved -> conflictText(res, R.string.profile_saved, notice.conflicts, synced, ::profileConflictLabel)
                is Notice.MealEntered -> res.getString(R.string.usual_meal_saved, notice.name)
                Notice.GoneMeanwhile -> res.getString(R.string.error_deleted)
                is Notice.Failed -> problemText(notice.problem, res).title.let { why ->
                    if (notice.problem.outcomeUnknown) res.getString(R.string.save_unknown_title) + ": " + why else res.getString(R.string.notice_not_saved, why)
                }
                Notice.Look -> return@collect
            }
            val action = if (notice is Notice.MealEntered) res.getString(R.string.evening_change) else null
            val answer = snackbar.showSnackbar(text, action, duration = SnackbarDuration.Short)
            if (notice is Notice.MealEntered && answer == SnackbarResult.ActionPerformed) nav.navigate(EntryRoute(EntryKind.Meal.name, notice.date.toString(), notice.id))
        }
    }
    LaunchedEffect(link) {
        if (link != null) {
            fun pairs(): Boolean = graph.standalone || graph.sync?.let { SyncInfo(it.link?.pairing, it.engine.state.value).unpaired } == true
            val form = nav.currentDestination?.let(::isForm) == true
            // A message of the app itself would lie behind the form.
            if (form) Toast.makeText(context, if (pairs()) R.string.pair_link_waits else R.string.pair_already_paired, Toast.LENGTH_LONG).show()
            if (pairs()) {
                // Not over something the person is typing, it would be gone: the link waits until they are done with that.
                nav.currentBackStackEntryFlow.first { !isForm(it.destination) }
                // The page from which they opened the camera is the same one.
                nav.navigate(PairRoute(link.serverUrl, link.code)) { popUpTo<PairRoute> { inclusive = true } }
            } else if (!form) {
                scope.launch { snackbar.showSnackbar(res.getString(R.string.pair_already_paired)) }
            }
            onLinkUsed()
        }
    }
    LaunchedEffect(Unit) {
        if (openSync && nav.currentDestination?.hasRoute<TodayRoute>() == true) {
            navigateTo(nav, Destination.More)
            nav.navigate(SyncRoute)
        }
    }
    var toToday by remember { mutableStateOf<OpenToday?>(null) }
    LaunchedEffect(opening) {
        if (opening == null) return@LaunchedEffect
        onOpened()
        // Not away from something the person is typing, unless they need the emergency card.
        if (opening != OpenCard && nav.currentDestination?.let(::isForm) == true) return@LaunchedEffect
        if (opening is OpenToday) toToday = opening
        if (nav.currentDestination?.hasRoute<TodayRoute>() != true) {
            navigateTo(nav, Destination.Today)
            // A page of Today that is open, now or when the person was there last, would cover it.
            nav.popBackStack(TodayRoute, inclusive = false)
        }
        when (opening) {
            is OpenToday -> Unit
            is OpenSymptoms -> nav.navigate(EntryRoute(EntryKind.Symptom.name, opening.day.toString(), reaction = opening.id, tap = opening.tap))
            is OpenEntry -> nav.navigate(EntryRoute(opening.kind.name, graph.today().toString()))
            OpenCard -> nav.navigate(EmergencyCardRoute)
        }
    }
    // The tab stays marked while a screen of it is open (a reaction, a catalogue, the card from Today).
    val back by nav.currentBackStackEntryAsState()
    val tab = remember(back) { if (back == null) Destination.Today else tabOf(nav) }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            invalid?.let {
                // Never silently: the token stays until the person decides to pair again (ADR 0017).
                Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.md, vertical = Spacing.xs)) {
                    NoticeView(stringResource(R.string.pairing_invalid_title), Tone.Red, TablerIcons.PlugConnectedX, text = stringResource(R.string.pairing_invalid_text))
                    PrimaryButton(stringResource(R.string.pairing_invalid_action), { scope.launch { graph.pairAgain() } }, Modifier.fillMaxWidth().padding(top = Spacing.xs))
                }
            }
            AppScaffold(
                tab,
                { destination ->
                    // The tab shown again: back to its start screen (from a reaction to the list, from the card to Today).
                    if (destination == tab) nav.popBackStack(rootOf(destination), inclusive = false) else navigateTo(nav, destination)
                },
                Modifier.weight(1f),
            ) {
                NavHost(nav, startDestination = TodayRoute) {
                    composable<TodayRoute> {
                        val vm: TodayViewModel = viewModel { TodayViewModel(graph, createSavedStateHandle()) }
                        val data by vm.state.collectAsStateWithLifecycle()
                        LifecycleStartEffect(Unit) {
                            vm.shown()
                            onStopOrDispose {}
                        }
                        LaunchedEffect(toToday) {
                            toToday?.let { open -> vm.remindedOf(open.different) }
                            toToday = null
                        }
                        TodayScreen(
                            data,
                            zone = graph.zone(),
                            now = rememberNow(graph.clock),
                            actions = TodayActions(
                                previousDay = vm::previousDay,
                                nextDay = vm::nextDay,
                                pickDate = vm::setDate,
                                add = { kind, date -> nav.navigate(EntryRoute(kind.name, date.toString())) },
                                open = { kind, id -> nav.navigate(EntryRoute(kind.name, data.date.toString(), id)) },
                                checkIn = vm::setCheckIn,
                                fillEnergy = vm::fillEnergy,
                                evening = EveningActions(
                                    asUsual = vm::answerAsUsual,
                                    open = vm::openEvening,
                                    edit = vm::editEvening,
                                    save = vm::saveEvening,
                                    clear = vm::clearEvening,
                                    close = vm::closeEvening,
                                ),
                                enterMeal = vm::enterMeal,
                                openUsualMeals = { nav.navigate(UsualMealsRoute) },
                                retry = vm::refresh,
                                openCard = { nav.navigate(EmergencyCardRoute) },
                                openIntakes = { id -> nav.navigate(IntakeRoute(id, data.date.toString())) },
                                openMedication = { id -> nav.navigate(StandingItemRoute(id)) },
                                countMedication = { phase -> nav.navigate(PhaseRoute(PhaseMode.Edit.name, phase.id, count = true)) },
                                reaction = ReactionTodayActions(
                                    grade = vm::gradeReaction,
                                    over = vm::overReaction,
                                    mistake = vm::discardReaction,
                                    symptoms = { nav.navigate(EntryRoute(EntryKind.Symptom.name, it.day, reaction = it.id, tap = it.doubtful)) },
                                    edit = { nav.navigate(EntryRoute(EntryKind.Reaction.name, it.day, it.id)) },
                                    dial = platform.dial,
                                ),
                                openTrial = { id -> nav.navigate(TrialRoute(id)) },
                                setTrialDay = vm::setTrialDay,
                                endTrial = { id -> nav.navigate(TrialEditRoute(id, ending = true)) },
                                openBackups = { nav.navigate(DataRoute) },
                                openSync = { nav.navigate(SyncRoute) },
                                openSettle = { nav.navigate(SettleRoute) },
                            ),
                        )
                    }
                    composable<HistoryRoute> {
                        val vm: HistoryViewModel = viewModel { HistoryViewModel(graph, createSavedStateHandle()) }
                        val data by vm.state.collectAsStateWithLifecycle()
                        // The Today tab's view model: "open day" switches it to that day.
                        val todayEntry = remember(it) { nav.getBackStackEntry<TodayRoute>() }
                        val today: TodayViewModel = viewModel(todayEntry) { TodayViewModel(graph, createSavedStateHandle()) }
                        val curves = if (data.view == HistoryView.Curves) viewModel { CurvesViewModel(graph, createSavedStateHandle()) } else null
                        // Also when the person comes back to the app, maybe on the next day.
                        LifecycleStartEffect(curves) {
                            vm.shown()
                            curves?.shown()
                            onStopOrDispose {}
                        }
                        val openDay = { date: LocalDate ->
                            today.setDate(date)
                            navigateTo(nav, Destination.Today)
                        }
                        HistoryScreen(
                            data,
                            curves = curves?.state?.collectAsStateWithLifecycle()?.value,
                            actions = HistoryActions(
                                previousMonth = vm::previousMonth,
                                nextMonth = vm::nextMonth,
                                select = vm::select,
                                openDay = openDay,
                                retry = { curves?.refresh() ?: vm.refresh() },
                                setView = vm::setView,
                                curves = curves?.let { CurvesActions(it::setRange, it::earlier, it::later, it::select, it::zoom, openDay, it::refresh) } ?: CurvesActions(),
                            ),
                        )
                    }
                    composable<ReactionsRoute> {
                        val vm: ReactionsViewModel = viewModel { ReactionsViewModel(graph, createSavedStateHandle()) }
                        val data by vm.state.collectAsStateWithLifecycle()
                        LaunchedEffect(Unit) { vm.shown() }
                        ReactionsScreen(
                            data,
                            zone = graph.zone(),
                            actions = ReactionsActions(
                                setRange = vm::setRange,
                                open = { item -> nav.navigate(ReactionRoute(item.episode.id, item.episode.date)) },
                                add = { nav.navigate(EntryRoute(EntryKind.Reaction.name, graph.today().toString())) },
                                retry = vm::refresh,
                            ),
                        )
                    }
                    composable<ReactionRoute> { entry ->
                        val route = entry.toRoute<ReactionRoute>()
                        val vm: ReactionViewModel = viewModel { ReactionViewModel(graph, createSavedStateHandle(), route.id, LocalDate.parse(route.date)) }
                        val data by vm.state.collectAsStateWithLifecycle()
                        LaunchedEffect(Unit) { vm.shown() }
                        // Deleted here or elsewhere: back to the list (the sheet or a notice has said so).
                        LaunchedEffect(data.gone) { if (data.gone) nav.popBackStack() }
                        ReactionScreen(
                            data,
                            zone = graph.zone(),
                            actions = ReactionActions(
                                back = { nav.popBackStack() },
                                edit = { data.summary?.episode?.let { nav.navigate(EntryRoute(EntryKind.Reaction.name, it.date, it.id)) } },
                                setHours = vm::setHours,
                                toggleFood = vm::toggleFood,
                                toggleTag = vm::toggleTag,
                                sendAgain = vm::sendAgain,
                                retry = vm::refresh,
                            ),
                        )
                    }
                    composable<MoreRoute> {
                        val vm: MoreViewModel = viewModel { MoreViewModel(graph) }
                        val data by vm.state.collectAsStateWithLifecycle()
                        LifecycleStartEffect(Unit) {
                            vm.shown()
                            onStopOrDispose {}
                        }
                        val askToNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.shown() }
                        MoreScreen(
                            data,
                            appVersion = graph.appVersion,
                            language = platform.language(),
                            zone = graph.zone(),
                            actions = MoreActions(
                                openCard = { nav.navigate(EmergencyCardRoute) },
                                openProfile = { nav.navigate(ProfileRoute) },
                                openStanding = { nav.navigate(StandingRoute) },
                                openTrials = { nav.navigate(TrialsRoute) },
                                openCatalog = { type -> nav.navigate(CatalogRoute(type.name)) },
                                openUsualMeals = { nav.navigate(UsualMealsRoute) },
                                setTheme = vm::setTheme,
                                setLanguage = platform.setLanguage,
                                disconnect = vm::disconnect,
                                retryLive = { vm.retryLive() },
                                openLicenses = { nav.navigate(LicensesRoute) },
                                openData = { nav.navigate(DataRoute) },
                                startSync = { nav.navigate(SyncStartRoute) },
                                openJoin = { if (data.joins == null) nav.navigate(PairRoute()) else nav.navigate(JoinRoute) },
                                openSync = { nav.navigate(SyncRoute) },
                                openSettle = { nav.navigate(SettleRoute) },
                                setReminder = { reminder ->
                                    // Asked when it is needed and not before; without the permission the page says so.
                                    val switchedOn = reminder.on && !data.settings.reminder.on
                                    if (switchedOn && data.reminderBlocked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        askToNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                    vm.setReminder(reminder)
                                },
                                openNotificationSettings = platform.openNotificationSettings,
                                addReactionTile = platform.addReactionTile,
                                addReactionButton = platform.addReactionButton,
                                allowNotifications = {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !data.askedToNotify) {
                                        vm.askedToNotify()
                                        askToNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        // Android asks no more once the person has said no: only its settings are left.
                                        platform.openNotificationSettings()
                                    }
                                },
                            ),
                        )
                    }
                    composable<SyncStartRoute> {
                        val available by produceState(true) { value = graph.session.standaloneAvailable() }
                        SyncStartScreen(
                            available = available,
                            onBack = { nav.popBackStack() },
                            onStart = { graph.appScope.launch { graph.session.keepOnPhone() } },
                        )
                    }
                    composable<SyncRoute> {
                        val vm: SyncViewModel = viewModel { SyncViewModel(graph) }
                        val state by vm.state.collectAsStateWithLifecycle()
                        SyncScreen(
                            state,
                            now = graph.clock(),
                            zone = graph.zone(),
                            actions = SyncActions(
                                back = { nav.popBackStack() },
                                syncNow = vm::syncNow,
                                settle = { nav.navigate(SettleRoute) },
                                pairAgain = { nav.navigate(PairRoute()) },
                                join = vm::join,
                                takeServer = vm::takeServer,
                                onlineOnly = vm::onlineOnly,
                                leaveServer = vm::leaveServer,
                            ),
                        )
                    }
                    composable<PairRoute> { entry ->
                        PairPage(
                            graph, entry.toRoute<PairRoute>(), platform, Modifier,
                            onBack = { nav.popBackStack() },
                            onDone = {
                                // Paired anew from that page: it is there already.
                                if (!graph.standalone || nav.previousBackStackEntry?.destination?.hasRoute<JoinRoute>() == true) {
                                    nav.popBackStack()
                                } else {
                                    nav.navigate(JoinRoute) { popUpTo<PairRoute> { inclusive = true } }
                                }
                            },
                        )
                    }
                    composable<JoinRoute> {
                        val vm: JoinViewModel = viewModel { JoinViewModel(graph) }
                        val state by vm.state.collectAsStateWithLifecycle()
                        LifecycleStartEffect(Unit) {
                            vm.load()
                            onStopOrDispose {}
                        }
                        LaunchedEffect(state.over) { if (state.over) nav.popBackStack<JoinRoute>(inclusive = true) }
                        JoinScreen(
                            state,
                            actions = JoinActions(
                                back = { nav.popBackStack() },
                                retry = vm::load,
                                start = vm::start,
                                pairAgain = { nav.navigate(PairRoute()) },
                                drop = vm::drop,
                            ),
                        )
                    }
                    composable<SettleRoute> {
                        val vm: SettleViewModel = viewModel { SettleViewModel(graph) }
                        val state by vm.state.collectAsStateWithLifecycle()
                        SettleScreen(
                            state,
                            zone = graph.zone(),
                            actions = SettleActions(
                                back = { nav.popBackStack() },
                                open = { issue -> nav.navigate(SettleItemRoute(issue.table.name, issue.id)) },
                                choose = vm::choose,
                                confirm = vm::confirm,
                            ),
                        )
                    }
                    composable<SettleItemRoute> { entry ->
                        val route = entry.toRoute<SettleItemRoute>()
                        val vm: SettleItemViewModel = viewModel { SettleItemViewModel(graph, route.table, route.id) }
                        val state by vm.state.collectAsStateWithLifecycle()
                        // The Today tab's view model: a refused check-in is put right on its day.
                        val todayEntry = remember(entry) { nav.getBackStackEntry<TodayRoute>() }
                        val today: TodayViewModel = viewModel(todayEntry) { TodayViewModel(graph, createSavedStateHandle()) }
                        LaunchedEffect(state.done) { if (state.done) nav.popBackStack<SettleItemRoute>(inclusive = true) }
                        SettleItemScreen(
                            state,
                            zone = graph.zone(),
                            actions = SettleItemActions(
                                back = { nav.popBackStack() },
                                choose = vm::choose,
                                apply = vm::apply,
                                answer = vm::answer,
                                edit = { issue ->
                                    val sheet = sheetOf(issue)
                                    if (sheet != null) {
                                        nav.navigate(sheet)
                                    } else {
                                        today.setDate(LocalDate.parse(issue.phone.fields.getValue("date") as String))
                                        navigateTo(nav, Destination.Today)
                                        // Opened from there, this very question would lie over the day.
                                        nav.popBackStack(TodayRoute, inclusive = false)
                                    }
                                },
                            ),
                        )
                    }
                    composable<DataRoute> {
                        val vm: DataViewModel = viewModel { DataViewModel(graph) }
                        val state by vm.state.collectAsStateWithLifecycle()
                        val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(BACKUP_TYPE)) { uri -> uri?.let { vm.save(it.toString()) } }
                        val chooseFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> uri?.let { vm.useFolder(it.toString()) } }
                        val chooseBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { vm.check(it.toString()) } }
                        DataScreen(
                            state,
                            zone = graph.zone(),
                            actions = DataActions(
                                back = { nav.popBackStack() },
                                save = { save.tryLaunch(vm.manualName()) },
                                chooseFolder = { chooseFolder.tryLaunch(null) },
                                setAutomatic = vm::setAutomatic,
                                setKeepDays = vm::setKeepDays,
                                chooseBackup = { chooseBackup.tryLaunch(DOCUMENTS) },
                                restore = vm::restore,
                                cancelRestore = vm::cancelRestore,
                                undo = vm::undo,
                                deleteAll = vm::deleteAll,
                            ),
                        )
                    }
                    composable<CatalogRoute> { entry ->
                        val type = CatalogType.valueOf(entry.toRoute<CatalogRoute>().type)
                        val vm: CatalogViewModel = viewModel { CatalogViewModel(graph, createSavedStateHandle(), type) }
                        val state by vm.state.collectAsStateWithLifecycle()
                        CatalogScreen(
                            state,
                            actions = CatalogActions(
                                back = { nav.popBackStack() },
                                add = { nav.navigate(CatalogItemRoute(type.name)) },
                                open = { id -> nav.navigate(CatalogItemRoute(type.name, id)) },
                                setQuery = vm::setQuery,
                                setShowArchived = vm::setShowArchived,
                                retry = vm::refresh,
                            ),
                        )
                    }
                    composable<UsualMealsRoute> {
                        val vm: CatalogViewModel = viewModel { CatalogViewModel(graph, createSavedStateHandle(), CatalogType.UsualMeals) }
                        val state by vm.state.collectAsStateWithLifecycle()
                        val possible by graph.evening.possible.collectAsStateWithLifecycle(initialValue = true)
                        UsualMealsScreen(
                            state,
                            possible = possible,
                            actions = UsualMealsActions(
                                back = { nav.popBackStack() },
                                add = { nav.navigate(CatalogItemRoute(CatalogType.UsualMeals.name)) },
                                open = { id -> nav.navigate(CatalogItemRoute(CatalogType.UsualMeals.name, id)) },
                                retry = vm::refresh,
                            ),
                        )
                    }
                    composable<StandingRoute> { StandingPage(graph, nav, medicationId = null) }
                    composable<StandingItemRoute> { entry -> StandingPage(graph, nav, entry.toRoute<StandingItemRoute>().medicationId) }
                    composable<TrialsRoute> {
                        val vm: TrialsViewModel = viewModel { TrialsViewModel(graph) }
                        val data by vm.state.collectAsStateWithLifecycle()
                        // Also after the page of a trial, and the next morning: another day has passed then.
                        LifecycleResumeEffect(Unit) {
                            vm.shown()
                            onPauseOrDispose {}
                        }
                        TrialsScreen(
                            data,
                            actions = TrialsActions(
                                back = { nav.popBackStack() },
                                start = { nav.navigate(TrialStartRoute()) },
                                open = { id -> nav.navigate(TrialRoute(id)) },
                                retry = vm::refresh,
                            ),
                        )
                    }
                    composable<TrialRoute> { entry ->
                        val route = entry.toRoute<TrialRoute>()
                        val vm: TrialViewModel = viewModel { TrialViewModel(graph, createSavedStateHandle(), route.trialId) }
                        val data by vm.state.collectAsStateWithLifecycle()
                        LifecycleResumeEffect(Unit) {
                            vm.shown()
                            onPauseOrDispose {}
                        }
                        // Deleted here or elsewhere: back to where the person came from, with what may lie over this page. Below another page it waits.
                        LaunchedEffect(data.gone) {
                            if (data.gone) {
                                vm.closing()
                                nav.popBackStack<TrialRoute>(inclusive = true)
                            }
                        }
                        TrialScreen(
                            data,
                            actions = TrialActions(
                                back = { nav.popBackStack() },
                                setDay = vm::setDay,
                                end = { nav.navigate(TrialEditRoute(it.id, ending = true)) },
                                drop = vm::drop,
                                setVerdict = vm::setVerdict,
                                apply = vm::apply,
                                again = { nav.navigate(TrialStartRoute(again = it.id)) },
                                edit = { nav.navigate(TrialEditRoute(it.id)) },
                                retry = vm::refresh,
                            ),
                        )
                    }
                    composable<EmergencyCardRoute> {
                        val vm: EmergencyCardViewModel = viewModel { EmergencyCardViewModel(graph) }
                        val data by vm.state.collectAsStateWithLifecycle()
                        LifecycleResumeEffect(Unit) {
                            vm.shown()
                            onPauseOrDispose {}
                        }
                        EmergencyCardScreen(
                            data,
                            zone = graph.zone(),
                            actions = CardActions(back = { nav.popBackStack() }, edit = { nav.navigate(ProfileRoute) }, dial = platform.dial, retry = vm::refresh),
                        )
                    }
                    dialog<ProfileRoute>(
                        // Back asks before unsaved changes are lost, so the dialog itself never closes on back.
                        dialogProperties = DialogProperties(
                            usePlatformDefaultWidth = false,
                            decorFitsSystemWindows = false,
                            dismissOnBackPress = false,
                            dismissOnClickOutside = false,
                        ),
                    ) {
                        val vm: ProfileViewModel = viewModel { ProfileViewModel(graph, createSavedStateHandle()) }
                        val state by vm.state.collectAsStateWithLifecycle()
                        LaunchedEffect(state.done) { if (state.done) nav.popBackStack() }
                        BackHandler(onBack = vm::back)
                        PageDialog {
                            ProfileScreen(
                                state,
                                actions = ProfileActions(
                                    back = vm::back,
                                    edit = vm::edit,
                                    takeOverMedications = vm::takeOverMedications,
                                    takeOverFoods = vm::takeOverFoods,
                                    save = vm::save,
                                    discard = vm::discard,
                                    keepEditing = vm::keepEditing,
                                    retry = vm::retry,
                                ),
                            )
                        }
                    }
                    composable<LicensesRoute> { LicensesScreen(onBack = { nav.popBackStack() }) }
                    dialog<EntryRoute>(dialogProperties = SHEET) { entry ->
                        val route = entry.toRoute<EntryRoute>()
                        val vm: EntryViewModel = viewModel {
                            EntryViewModel(graph, createSavedStateHandle(), EntryKind.valueOf(route.kind), LocalDate.parse(route.date), route.id, route.reaction, route.tap)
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
                                    remember = { meal ->
                                        val preset: ItemDraft = UsualMealItemDraft("", meal.time.time, meal.foodIds, meal.size, meal.preparation)
                                        nav.navigate(CatalogItemRoute(CatalogType.UsualMeals.name, preset = McasJson.encodeToString(ItemDraft.serializer(), preset)))
                                    },
                                ),
                                zone = graph.zone(),
                            )
                        }
                    }
                    dialog<IntakeRoute>(dialogProperties = SHEET) { entry ->
                        val route = entry.toRoute<IntakeRoute>()
                        val vm: IntakeViewModel = viewModel { IntakeViewModel(graph, createSavedStateHandle(), route.medicationId, LocalDate.parse(route.date)) }
                        val state by vm.state.collectAsStateWithLifecycle()
                        LaunchedEffect(state.done) { if (state.done) nav.popBackStack() }
                        val pause = { nav.navigate(PauseRoute(route.medicationId)) { popUpTo<IntakeRoute> { inclusive = true } } }
                        EntryDialog { IntakeSheet(state, IntakeActions(edit = vm::edit, save = vm::save, close = vm::close, pause = pause)) }
                    }
                    dialog<PauseRoute>(dialogProperties = SHEET) { entry ->
                        val route = entry.toRoute<PauseRoute>()
                        val vm: PauseViewModel = viewModel { PauseViewModel(graph, createSavedStateHandle(), route.medicationId, route.end, route.open) }
                        val state by vm.state.collectAsStateWithLifecycle()
                        LaunchedEffect(state.done) { if (state.done) nav.popBackStack() }
                        EntryDialog { PauseSheet(state, PauseActions(setOpen = vm::setOpen, setDay = vm::setDay, save = vm::save, close = vm::close)) }
                    }
                    dialog<PhaseRoute>(dialogProperties = SHEET) { entry ->
                        val route = entry.toRoute<PhaseRoute>()
                        val vm: PhaseViewModel = viewModel {
                            PhaseViewModel(
                                graph, createSavedStateHandle(), PhaseMode.valueOf(route.mode), route.phaseId,
                                route.suggestion?.let { McasJson.decodeFromString(ScheduleSuggestionDto.serializer(), it) }, route.count,
                            )
                        }
                        val state by vm.state.collectAsStateWithLifecycle()
                        LaunchedEffect(state.done) { if (state.done) nav.popBackStack() }
                        EntryDialog {
                            PhaseSheet(
                                state,
                                PhaseActions(
                                    edit = vm::edit, pickMedication = vm::pickMedication, createMedication = vm::createMedication,
                                    save = vm::save, delete = vm::delete, close = vm::close,
                                ),
                            )
                        }
                    }
                    dialog<TrialStartRoute>(dialogProperties = SHEET) { entry ->
                        val route = entry.toRoute<TrialStartRoute>()
                        val portion = stringResource(R.string.trial_portion)
                        val vm: TrialStartViewModel = viewModel { TrialStartViewModel(graph, createSavedStateHandle(), portion, route.again) }
                        val state by vm.state.collectAsStateWithLifecycle()
                        LifecycleResumeEffect(Unit) {
                            vm.shown()
                            onPauseOrDispose {}
                        }
                        LaunchedEffect(state.done) { if (state.done) nav.popBackStack<TrialStartRoute>(inclusive = true) }
                        EntryDialog {
                            TrialStartSheet(
                                state,
                                TrialStartActions(
                                    choose = vm::choose, otherKind = vm::otherKind, edit = vm::edit, create = vm::create,
                                    openStanding = { nav.navigate(StandingRoute) }, openMedication = { id -> nav.navigate(CatalogItemRoute(CatalogType.Medications.name, id)) },
                                    retry = vm::retry, save = vm::save, close = vm::close,
                                ),
                            )
                        }
                    }
                    dialog<TrialEditRoute>(dialogProperties = SHEET) { entry ->
                        val route = entry.toRoute<TrialEditRoute>()
                        val vm: TrialEditViewModel = viewModel { TrialEditViewModel(graph, createSavedStateHandle(), route.trialId) }
                        val state by vm.state.collectAsStateWithLifecycle()
                        LifecycleResumeEffect(Unit) {
                            vm.shown()
                            onPauseOrDispose {}
                        }
                        // The page below may be gone with it already.
                        LaunchedEffect(state.done) { if (state.done) nav.popBackStack<TrialEditRoute>(inclusive = true) }
                        val actions = TrialEditActions(
                            edit = vm::edit, begin = vm::begin, end = vm::end, save = vm::save, sendAgain = vm::sendAgain, delete = vm::delete, retry = vm::retry, close = vm::close,
                        )
                        EntryDialog { if (route.ending) TrialEndSheet(state, actions) else TrialEditSheet(state, actions) }
                    }
                    dialog<CatalogItemRoute>(dialogProperties = SHEET) { entry ->
                        val route = entry.toRoute<CatalogItemRoute>()
                        val vm: CatalogItemViewModel = viewModel {
                            val preset = route.preset?.let { McasJson.decodeFromString(ItemDraft.serializer(), it) }
                            CatalogItemViewModel(graph, createSavedStateHandle(), CatalogType.valueOf(route.type), route.id, preset)
                        }
                        val state by vm.state.collectAsStateWithLifecycle()
                        LaunchedEffect(state.done) { if (state.done) nav.popBackStack() }
                        EntryDialog {
                            CatalogSheet(
                                state,
                                CatalogSheetActions(
                                    edit = vm::edit, save = vm::save, delete = vm::delete, archive = vm::archive, close = vm::close, createFood = vm::createFood,
                                ),
                            )
                        }
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 88.dp, start = Spacing.md, end = Spacing.md)) { data ->
            McasSnackbar(data.visuals.message, action = data.visuals.actionLabel, onAction = data::performAction)
        }
    }
}

/** The regular medication, or one medication of it with its phases ([medicationId]). */
@Composable
private fun StandingPage(graph: AppGraph, nav: NavHostController, medicationId: String?) {
    val vm: StandingViewModel = viewModel { StandingViewModel(graph, createSavedStateHandle()) }
    val data by vm.state.collectAsStateWithLifecycle()
    // Also after a sheet, and the next morning: a phase may be over by then.
    LifecycleResumeEffect(Unit) {
        vm.shown()
        onPauseOrDispose {}
    }
    val actions = StandingActions(
        openTrial = { id -> nav.navigate(TrialRoute(id)) },
        back = { nav.popBackStack() },
        add = { nav.navigate(PhaseRoute(PhaseMode.New.name)) },
        adopt = { nav.navigate(PhaseRoute(PhaseMode.New.name, suggestion = McasJson.encodeToString(ScheduleSuggestionDto.serializer(), it))) },
        open = { nav.navigate(StandingItemRoute(it)) },
        switch = vm::switch,
        sendAgain = vm::sendAgain,
        pause = { id, open -> nav.navigate(PauseRoute(id, open = open)) },
        end = { nav.navigate(PauseRoute(it, end = true)) },
        change = { nav.navigate(PhaseRoute(PhaseMode.Change.name, it.id)) },
        edit = { phase, count -> nav.navigate(PhaseRoute(PhaseMode.Edit.name, phase.id, count = count)) },
        retry = vm::refresh,
    )
    if (medicationId == null) StandingScreen(data, actions = actions) else StandingItemScreen(data, medicationId, actions = actions)
}

/** The data on this phone cannot be opened: the person decides what happens (never deleted by itself). */
@Composable
private fun UnavailableFlow(graph: AppGraph, unavailable: SessionState.Unavailable, onLinkUsed: () -> Unit) {
    // A pairing link has nothing to do here; it is not kept for later either.
    LaunchedEffect(Unit) { onLinkUsed() }
    val nav = rememberNavController()
    NavHost(nav, startDestination = UnavailableRoute) {
        composable<UnavailableRoute> {
            val vm: UnavailableViewModel = viewModel { UnavailableViewModel(graph, unavailable.problem, synced = unavailable.pairing != null) }
            val state by vm.state.collectAsStateWithLifecycle()
            val chooseBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { vm.check(it.toString()) } }
            val saveFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(BACKUP_TYPE)) { uri -> uri?.let { vm.saveFile(it.toString()) } }
            UnavailableScreen(
                state,
                Modifier.navigationBarsPadding(),
                zone = graph.zone(),
                actions = UnavailableActions(
                    retry = vm::retry,
                    chooseBackup = { chooseBackup.tryLaunch(DOCUMENTS) },
                    start = vm::start,
                    cancelRestore = vm::cancelRestore,
                    saveFile = { saveFile.tryLaunch(vm.damagedName()) },
                    delete = vm::delete,
                    fetchAgain = vm::fetchAgain,
                ),
            )
        }
    }
}

/** Backups are plain SQLite files; this type keeps the name as it is (no extension added). */
private const val BACKUP_TYPE = "application/octet-stream"

/** Backups come with many types (octet-stream, x-sqlite3, …): any file may be chosen, the checks decide. */
private val DOCUMENTS = arrayOf("*/*")

/** Phones without the system's file dialog (rare): nothing opens. */
private fun <I> ActivityResultLauncher<I>.tryLaunch(input: I) {
    try {
        launch(input)
    } catch (e: ActivityNotFoundException) {
        // No document UI on this device.
    }
}

/** The tab whose start screen lies below what is shown. Today lies below all others, and nothing else than one of them. */
private fun tabOf(nav: NavHostController): Destination = Destination.entries.firstOrNull { it != Destination.Today && nav.holds(rootOf(it)) } ?: Destination.Today

private fun NavHostController.holds(route: Any): Boolean = try {
    getBackStackEntry(route)
    true
} catch (_: IllegalArgumentException) {
    false
}

/** Sheets draw their own window, up to the edges of the screen. */
private val SHEET = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)

/** Sheets and pages with fields that would be lost with them. */
private fun isForm(destination: NavDestination): Boolean =
    destination.hasRoute<EntryRoute>() || destination.hasRoute<CatalogItemRoute>() || destination.hasRoute<ProfileRoute>() ||
        destination.hasRoute<PhaseRoute>() || destination.hasRoute<PauseRoute>() || destination.hasRoute<IntakeRoute>() ||
        destination.hasRoute<TrialStartRoute>() || destination.hasRoute<TrialEditRoute>()

/** The sheet over a dimmed screen, above the keyboard; a tap outside does not close it (typed data would be lost). */
@Composable
private fun EntryDialog(content: @Composable () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f)).imePadding().navigationBarsPadding().statusBarsPadding().padding(top = 32.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Box(Modifier.takesTaps()) { content() }
    }
}

/** A whole page over the tabs and above the keyboard (the profile). */
@Composable
private fun PageDialog(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).imePadding().navigationBarsPadding().statusBarsPadding()) { content() }
}

/** The time while the page is visible, a new one with every minute: what is due by then says so without anybody touching the page. */
@Composable
private fun rememberNow(clock: () -> Long): Long {
    var now by remember { mutableLongStateOf(clock()) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = clock()
                delay(MINUTE_MS - now % MINUTE_MS)
            }
        }
    }
    return now
}

private const val MINUTE_MS = 60_000L

private fun rootOf(destination: Destination): Any = when (destination) {
    Destination.Today -> TodayRoute
    Destination.History -> HistoryRoute
    Destination.Reactions -> ReactionsRoute
    Destination.More -> MoreRoute
}

private fun navigateTo(nav: NavHostController, destination: Destination) {
    nav.navigate(rootOf(destination)) {
        popUpTo(TodayRoute) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/** The sheet or page of the entry behind a question; null for a check-in or a planned intake, which is edited on its day. */
private fun sheetOf(issue: SyncIssue): Any? {
    val table = issue.table.name
    // All its phases: one of them has to make room for the other.
    if (table == "medication_schedules") return StandingItemRoute(issue.phone.fields.getValue("medicationDefId") as String)
    if (table == "trials") return TrialRoute(issue.id)
    CatalogType.entries.firstOrNull { it.table == table }?.let { return CatalogItemRoute(it.name, issue.id) }
    if (table == "profile") return ProfileRoute
    val kind = EntryKind.entries.firstOrNull { it.table == table } ?: return null
    return EntryRoute(kind.name, issue.phone.fields.getValue("date") as String, issue.id)
}

private fun conflictText(
    res: android.content.res.Resources,
    base: Int,
    conflicts: List<String>,
    synced: Boolean,
    label: (String) -> Int? = ::conflictFieldLabel,
): String {
    val fields = conflicts.mapNotNull { field ->
        if (field == com.mcas.core.api.Protocol.DELETED_AFTER_CHANGE) res.getString(R.string.notice_deleted_after_change) else label(field)?.let(res::getString)
    }.distinct()
    if (fields.isEmpty()) return res.getString(base)
    return res.getString(base) + " · " + res.getString(if (synced) R.string.notice_conflicts_sync else R.string.notice_conflicts, fields.joinToString(", "))
}
