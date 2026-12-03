package io.github.kaleb233.mcas.ui

import android.content.ActivityNotFoundException
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.produceState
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import io.github.kaleb233.mcas.ui.card.EmergencyCardViewModel
import io.github.kaleb233.mcas.ui.catalog.CatalogItemViewModel
import io.github.kaleb233.mcas.ui.catalog.CatalogSheet
import io.github.kaleb233.mcas.ui.catalog.CatalogSheetActions
import io.github.kaleb233.mcas.ui.catalog.CatalogType
import io.github.kaleb233.mcas.ui.catalog.CatalogViewModel
import io.github.kaleb233.mcas.ui.history.HistoryViewModel
import io.github.kaleb233.mcas.ui.reactions.ReactionViewModel
import io.github.kaleb233.mcas.ui.reactions.ReactionsViewModel
import io.github.kaleb233.mcas.ui.screens.CardActions
import io.github.kaleb233.mcas.ui.screens.CatalogActions
import io.github.kaleb233.mcas.ui.screens.CatalogScreen
import io.github.kaleb233.mcas.ui.screens.EmergencyCardScreen
import io.github.kaleb233.mcas.ui.screens.ProfileActions
import io.github.kaleb233.mcas.ui.screens.ProfileScreen
import io.github.kaleb233.mcas.ui.profile.ProfileViewModel
import io.github.kaleb233.mcas.ui.screens.HistoryActions
import io.github.kaleb233.mcas.ui.screens.HistoryScreen
import io.github.kaleb233.mcas.ui.screens.ReactionActions
import io.github.kaleb233.mcas.ui.screens.ReactionScreen
import io.github.kaleb233.mcas.ui.screens.ReactionsActions
import io.github.kaleb233.mcas.ui.screens.ReactionsScreen
import com.mcas.core.PairingLink
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.Notice
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.data.SessionState
import io.github.kaleb233.mcas.ui.backup.DataViewModel
import io.github.kaleb233.mcas.ui.backup.StandaloneSetupViewModel
import io.github.kaleb233.mcas.ui.backup.StandaloneStep
import io.github.kaleb233.mcas.ui.backup.UnavailableViewModel
import io.github.kaleb233.mcas.ui.screens.DataActions
import io.github.kaleb233.mcas.ui.screens.DataScreen
import io.github.kaleb233.mcas.ui.screens.StandaloneSetupActions
import io.github.kaleb233.mcas.ui.screens.StandaloneSetupScreen
import io.github.kaleb233.mcas.ui.screens.UnavailableActions
import io.github.kaleb233.mcas.ui.screens.UnavailableScreen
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

/** Setting up standalone mode: new or from a backup, then the folder for daily backups. */
@Serializable
object StandaloneSetupRoute

/** Standalone mode's data cannot be opened. */
@Serializable
object UnavailableRoute

/** "Data on this phone": backups, restoring, deleting (standalone mode). */
@Serializable
object DataRoute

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

/** One catalogue entry: a new one of [type], or the entry [id] to edit. */
@Serializable
data class CatalogItemRoute(val type: String, val id: String? = null)

@Serializable
object EmergencyCardRoute

/** The profile behind the card: a page over the tabs (a long form, saved or discarded as a whole). */
@Serializable
object ProfileRoute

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
    /** Opens the phone app with a number (emergency card); never calls by itself. */
    val dial: (String) -> Unit = {},
)

/**
 * Setup while neither paired nor standalone, the journal once one of them is ready (ADR 0016), and the page for
 * standalone data that cannot be opened.
 */
@Composable
fun McasApp(graph: AppGraph, link: PairingLink?, onLinkUsed: () -> Unit, platform: Platform) {
    val session by graph.session.state.collectAsStateWithLifecycle()
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
        when (session) {
            SessionState.Loading -> Unit
            SessionState.NotSetUp -> SetupFlow(graph, link, onLinkUsed, platform)
            is SessionState.Ready -> MainFlow(graph, link, onLinkUsed, platform)
            is SessionState.Unavailable -> UnavailableFlow(graph, (session as SessionState.Unavailable).problem, onLinkUsed)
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
            var mode by rememberSaveable { mutableStateOf(AppMode.Client) }
            val available by produceState(true) { value = graph.session.standaloneAvailable() }
            SetupModeScreen(
                mode,
                standaloneAvailable = available,
                onSelect = { mode = it },
                onContinue = { if (mode == AppMode.Standalone && available) nav.navigate(StandaloneSetupRoute) else nav.navigate(PairRoute()) },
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
                is Notice.ProfileSaved -> conflictText(res, R.string.profile_saved, notice.conflicts, ::profileConflictLabel)
                Notice.GoneMeanwhile -> res.getString(R.string.error_deleted)
                is Notice.Failed -> res.getString(R.string.notice_not_saved, problemText(notice.problem, res).title)
            }
            snackbar.showSnackbar(text)
        }
    }
    LaunchedEffect(link) {
        if (link != null) {
            onLinkUsed()
            // Never pairs by itself: in client mode the app is paired already, standalone mode has no server yet.
            snackbar.showSnackbar(res.getString(if (graph.standalone) R.string.pair_standalone else R.string.pair_already_paired))
        }
    }
    // The tab stays marked while a screen of it is open (a reaction, a catalogue, the card from Today).
    var tab by rememberSaveable { mutableStateOf(Destination.Today) }
    val back by nav.currentBackStackEntryAsState()
    LaunchedEffect(back) { back?.destination?.let(::tabOf)?.let { tab = it } }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            invalid?.let {
                // Never silently: the token stays until the person decides to pair again (ADR 0017).
                Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.md, vertical = Spacing.xs)) {
                    NoticeView(stringResource(R.string.pairing_invalid_title), Tone.Red, TablerIcons.PlugConnectedX, text = stringResource(R.string.pairing_invalid_text))
                    PrimaryButton(stringResource(R.string.pairing_invalid_action), { scope.launch { graph.session.forget() } }, Modifier.fillMaxWidth().padding(top = Spacing.xs))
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
                                openCard = { nav.navigate(EmergencyCardRoute) },
                                openBackups = { nav.navigate(DataRoute) },
                            ),
                        )
                    }
                    composable<HistoryRoute> {
                        val vm: HistoryViewModel = viewModel { HistoryViewModel(graph, createSavedStateHandle()) }
                        val data by vm.state.collectAsStateWithLifecycle()
                        // The Today tab's view model: "open day" switches it to that day.
                        val todayEntry = remember(it) { nav.getBackStackEntry<TodayRoute>() }
                        val today: TodayViewModel = viewModel(todayEntry) { TodayViewModel(graph, createSavedStateHandle()) }
                        LaunchedEffect(Unit) { vm.shown() }
                        HistoryScreen(
                            data,
                            actions = HistoryActions(
                                previousMonth = vm::previousMonth,
                                nextMonth = vm::nextMonth,
                                select = vm::select,
                                openDay = { date ->
                                    today.setDate(date)
                                    navigateTo(nav, Destination.Today)
                                },
                                retry = vm::refresh,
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
                        MoreScreen(
                            data,
                            appVersion = graph.appVersion,
                            language = platform.language(),
                            zone = graph.zone(),
                            actions = MoreActions(
                                openCard = { nav.navigate(EmergencyCardRoute) },
                                openProfile = { nav.navigate(ProfileRoute) },
                                openCatalog = { type -> nav.navigate(CatalogRoute(type.name)) },
                                setTheme = vm::setTheme,
                                setLanguage = platform.setLanguage,
                                disconnect = vm::disconnect,
                                retryLive = { vm.retryLive() },
                                openLicenses = { nav.navigate(LicensesRoute) },
                                openData = { nav.navigate(DataRoute) },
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
                    composable<EmergencyCardRoute> {
                        val vm: EmergencyCardViewModel = viewModel { EmergencyCardViewModel(graph) }
                        val data by vm.state.collectAsStateWithLifecycle()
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
                    dialog<CatalogItemRoute>(dialogProperties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) { entry ->
                        val route = entry.toRoute<CatalogItemRoute>()
                        val vm: CatalogItemViewModel = viewModel { CatalogItemViewModel(graph, createSavedStateHandle(), CatalogType.valueOf(route.type), route.id) }
                        val state by vm.state.collectAsStateWithLifecycle()
                        LaunchedEffect(state.done) { if (state.done) nav.popBackStack() }
                        EntryDialog {
                            CatalogSheet(
                                state,
                                CatalogSheetActions(edit = vm::edit, save = vm::save, delete = vm::delete, archive = vm::archive, close = vm::close),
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

/** Standalone mode's data cannot be opened: the person decides what happens (never deleted by itself). */
@Composable
private fun UnavailableFlow(graph: AppGraph, problem: Problem.Local, onLinkUsed: () -> Unit) {
    // A pairing link has nothing to do here; it is not kept for later either.
    LaunchedEffect(Unit) { onLinkUsed() }
    val nav = rememberNavController()
    NavHost(nav, startDestination = UnavailableRoute) {
        composable<UnavailableRoute> {
            val vm: UnavailableViewModel = viewModel { UnavailableViewModel(graph, problem) }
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

/** The tab a screen belongs to when it is the tab's own start screen; null for screens opened from a tab. */
private fun tabOf(destination: NavDestination): Destination? = when {
    destination.hasRoute<TodayRoute>() -> Destination.Today
    destination.hasRoute<HistoryRoute>() -> Destination.History
    destination.hasRoute<ReactionsRoute>() -> Destination.Reactions
    destination.hasRoute<MoreRoute>() -> Destination.More
    else -> null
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

/** A whole page over the tabs and above the keyboard (the profile). */
@Composable
private fun PageDialog(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).imePadding().navigationBarsPadding().statusBarsPadding()) { content() }
}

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

private fun conflictText(
    res: android.content.res.Resources,
    base: Int,
    conflicts: List<String>,
    label: (String) -> Int? = ::conflictFieldLabel,
): String {
    val fields = conflicts.mapNotNull { field ->
        if (field == com.mcas.core.api.Protocol.DELETED_AFTER_CHANGE) res.getString(R.string.notice_deleted_after_change) else label(field)?.let(res::getString)
    }.distinct()
    return if (fields.isEmpty()) res.getString(base) else res.getString(base) + " · " + res.getString(R.string.notice_conflicts, fields.joinToString(", "))
}
