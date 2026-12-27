package io.github.kaleb233.mcas

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.lifecycle.Lifecycle
import com.mcas.core.Ids
import com.mcas.core.PairingLink
import com.mcas.core.api.DrinkDto
import com.mcas.core.api.DrinkInput
import com.mcas.core.api.Endpoints
import com.mcas.core.api.EpisodeInput
import com.mcas.core.api.EpisodeSummaryDto
import com.mcas.core.api.FoodInput
import com.mcas.core.api.MealInput
import com.mcas.core.api.MedicationDefInput
import com.mcas.core.api.ScheduleInput
import com.mcas.core.api.ScheduleSuggestionDto
import com.mcas.core.api.TagInput
import com.mcas.core.api.TrialInput
import com.mcas.core.api.TrialStartInput
import com.mcas.core.api.UsualMealInput
import com.mcas.core.store.exec
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.create
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.client.update
import io.github.kaleb233.mcas.data.LocalConnection
import io.github.kaleb233.mcas.data.reminder.Ratings
import io.github.kaleb233.mcas.designsystem.theme.McasTheme
import io.github.kaleb233.mcas.local.InProcessServer
import io.github.kaleb233.mcas.ui.EntryKind
import io.github.kaleb233.mcas.ui.McasApp
import io.github.kaleb233.mcas.ui.Platform
import io.github.kaleb233.mcas.ui.formatDayHeader
import io.github.kaleb233.mcas.ui.screens.LanguageChoice
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowToast

/**
 * The app itself, operated as a person would: navigation, screens and view models on the phone's real SQLite, with a
 * server in the same process. Not in [MainActivity]: that holds the first frame back until the data is read, and
 * Robolectric waits for it in vain ([MainActivityTest] covers the start). Robolectric loads SQLite in a class loader
 * of its own, so this class runs in a JVM of its own (the Gradle task `appFlowTest`), never with the other tests.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "en-rGB-w412dp-h915dp-xhdpi")
class AppFlowTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var server: InProcessServer
    private lateinit var network: InProcessServer.DeviceApi
    private lateinit var graph: AppGraph
    private val reminders = ReminderFakes()
    private val reactions = ReactionFakes()

    /** The app was opened from outside: a notification, the app's icon, the window of a reaction. */
    private var opening by mutableStateOf<Opening?>(null)

    /** The camera has opened the link of a QR code. */
    private var link by mutableStateOf<PairingLink?>(null)

    private fun scan() {
        link = PairingLink("https://mcas.example.org", "ABCD-EFGH")
        Snapshot.sendApplyNotifications()
    }

    /** With [different], "no" was tapped. Written outside the app: once other tests have run in this JVM, nobody else passes it on. */
    private fun tapReminder(different: LocalDate? = null) = open(OpenToday(different))

    private fun open(from: Opening) {
        opening = from
        Snapshot.sendApplyNotifications()
    }

    /** The sample day goes on in real time: the app decides by itself when it syncs. */
    private val started = System.currentTimeMillis()
    private val today = Instant.ofEpochMilli(TestData.NOW).atZone(TestData.ZONE).toLocalDate().toString()

    private fun now(): Long = TestData.NOW + System.currentTimeMillis() - started + later

    /** So much time passes at once: a night, for example. */
    private var later = 0L

    @Before
    fun start() {
        server = testServer(folder.newFolder("server"), ::now)
        network = server.api()
        runBlocking { server.web.create(Endpoints.drinks, drink(250)) }
        graph = syncGraph(folder.root.resolve("phone"), network, scope, MemoryPairingStore(), clock = ::now, reminders = reminders, reactions = reactions)
        // As AppGraph.create does.
        graph.followMode()
        compose.activityRule.scenario.onActivity { graph.runWhileVisible(it.lifecycle) }
        scope.launch { graph.session.load() }
        val platform = Platform(openCamera = { true }, deviceName = "Pixel 9", language = { LanguageChoice.System }, setLanguage = null)
        compose.setContent {
            McasTheme { McasApp(graph, link, onLinkUsed = { link = null }, platform = platform, opening = opening, onOpened = { opening = null }) }
        }
    }

    @After
    fun stop() {
        scope.cancel()
        server.close()
    }

    private fun drink(volume: Int, baseRev: Long? = null) = DrinkInput(date = today, timestamp = TestData.NOW - 3_600_000, volumeMl = volume, baseRev = baseRev)

    private suspend fun McasApi.drinks(): List<DrinkDto> = get(Endpoints.day, path = mapOf("date" to today)).drinks.sortedBy { it.volumeMl }

    private fun volumes(api: McasApi): List<Int> = runBlocking { api.drinks().map { it.volumeMl } }

    /** Waits for the app; its clock moves on meanwhile, so what it does by itself happens. */
    private fun until(condition: () -> Boolean) = try {
        compose.waitUntil(TIMEOUT) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            condition()
        }
    } catch (e: ComposeTimeoutException) {
        val texts = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)).fetchSemanticsNodes()
            .joinToString(" | ") { node -> node.config[SemanticsProperties.Text].joinToString(" / ") }
        throw AssertionError("waited in vain, the screen shows: $texts\nsync: ${graph.sync?.engine?.state?.value}", e)
    }

    private fun waitFor(text: String, substring: Boolean = false, ignoreCase: Boolean = false): SemanticsNodeInteraction {
        until { compose.onAllNodesWithText(text, substring, ignoreCase).fetchSemanticsNodes().isNotEmpty() }
        return compose.onAllNodesWithText(text, substring, ignoreCase).onFirst()
    }

    /** The message about something lies over the end of the page for a while, and a tap there would hit it instead. */
    private fun messageGone(text: String) = until { compose.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty() }

    private fun tap(text: String) {
        waitFor(text)
        // Buttons further down a page are scrolled to; those of the navigation bar cannot be.
        val node = compose.onAllNodesWithText(text).onFirst()
        runCatching { node.performScrollTo() }
        node.performClick()
    }

    private fun type(field: Int, text: String) = compose.onAllNodes(hasSetTextAction())[field].performScrollTo().performTextInput(text)

    private fun pair() {
        waitFor("Connect to server")
        type(0, "mcas.example.org")
        type(1, "ABCD-EFGH")
        tap("Connect")
        tap("Pair")
    }

    private fun chooseSync() {
        tap("On this phone, synced with my server")
        compose.onNode(isSelectable() and hasText("On this phone, synced with my server", substring = true)).assertIsSelected()
        tap("Continue")
    }

    /** From the first start to Today with the server's data. */
    private fun setUpWithSync() {
        chooseSync()
        pair()
        waitFor("250 ml")
    }

    @Test
    fun `set up, work offline, settle a question, and end the sync`() {
        setUpWithSync()

        // Without a connection: a drink on the phone, and the same entry changed on both sides.
        network.down = Problem.Unreachable
        runBlocking {
            val api = graph.session.connection!!.api
            api.create(Endpoints.drinks, drink(100))
            api.drinks().last().let { mine -> api.update(Endpoints.drinks, mine.id, drink(300, mine.rev), now()) }
            server.web.drinks().single().let { theirs -> server.web.update(Endpoints.drinks, theirs.id, drink(200, theirs.rev), now()) }
        }
        network.down = null
        tap("More")
        tap("Sync")
        tap("Sync now")
        tap("Settle 1 entry")
        waitFor("Changed differently: Amount", substring = true)
        tap("Drink · 300 ml")
        tap("200 ml")
        tap("Apply")
        waitFor("Nothing to settle.")
        until { volumes(server.web) == listOf(100, 200) }
        assertEquals(listOf(100, 200), volumes(graph.session.connection!!.api))

        compose.onNodeWithContentDescription("Back").performClick()
        waitFor("In sync".uppercase())
        tap("Delete from this phone")
        tap("Really delete from this phone")
        // Client mode starts at Today, from the server.
        waitFor("200 ml")
        tap("More")
        waitFor("Keep the data on this phone, too")
        assertEquals(null, graph.sync)

        // And back again: the data comes along.
        tap("Keep the data on this phone, too")
        tap("Load data")
        waitFor("200 ml")
        until { graph.sync != null }
    }

    @Test
    fun `a restored server is joined, a revoked phone paired again`() {
        setUpWithSync()
        val backup = server.backup()
        runBlocking { graph.session.connection!!.api.create(Endpoints.drinks, drink(100)) }
        until { volumes(server.web) == listOf(100, 250) }
        server.restore(backup)
        tap("More")
        tap("Sync")
        tap("Sync now")
        waitFor("The server has different data")
        tap("Merge both")
        until { volumes(server.web) == listOf(100, 250) }
        waitFor("IN SYNC")

        network.down = Problem.Server(401, "device_revoked")
        tap("Sync now")
        waitFor("No longer paired")
        tap("Today")
        tap("Open sync")
        network.down = null
        tap("Pair again")
        pair()
        waitFor("IN SYNC")
        assertEquals(listOf(100, 250), volumes(graph.session.connection!!.api))
    }

    @Test
    fun `a journal of this phone alone is joined with the server, and goes on there after a while without it`() {
        tap("Only on this phone")
        tap("Continue")
        tap("Start afresh")
        tap("Later")
        until { graph.standalone }
        val alone = graph.session.connection!!.api
        runBlocking { alone.create(Endpoints.drinks, drink(100)) }

        tap("More")
        tap("Sync with a server")
        pair()
        // Paired, and nothing has happened: the person sees what will.
        waitFor("Both have entries on 1 day")
        assertTrue(graph.standalone)
        assertEquals(listOf(250), volumes(server.web))
        compose.onNodeWithContentDescription("Back").performClick()
        waitFor("Paired, but not started yet")
        tap("Sync with a server")
        tap("Join them now")
        // The page of the sync opens, which says how it goes. It belongs to "More", and a tap there leads back to its start.
        waitFor("IN SYNC")
        assertEquals(listOf(100, 250), volumes(server.web))
        assertEquals(listOf(100, 250), volumes(graph.session.connection!!.api))
        compose.onNode(isSelectable() and hasText("More")).assertIsSelected().performClick()
        waitFor("Emergency card")
        tap("Today")
        compose.onNode(isSelectable() and hasText("Today")).assertIsSelected()
        tap("More")
        tap("Sync")

        // Without the server for a while; then it goes on where both parted.
        tap("Disconnect")
        tap("Really disconnect?")
        until { graph.standalone }
        runBlocking { graph.session.connection!!.api.create(Endpoints.drinks, drink(30)) }
        tap("More")
        tap("Sync with a server")
        pair()
        waitFor("This server already knows the data from here")
        tap("Join them now")
        waitFor("IN SYNC")
        assertEquals(listOf(30, 100, 250), volumes(server.web))
    }

    @Test
    fun `a code scanned in the middle of something waits, and the way back leaves nothing behind`() {
        tap("Only on this phone")
        tap("Continue")
        tap("Start afresh")
        tap("Later")
        until { graph.standalone }
        // Whoever is typing something keeps it; what was scanned opens when they are done.
        tap("Drink")
        waitFor("Amount")
        scan()
        until { ShadowToast.getTextOfLatestToast() == "Pairing goes on once this form is closed." }
        waitFor("Amount")
        tap("Cancel")
        tap("Pair")
        waitFor("Join them now")
        compose.onNodeWithContentDescription("Back").performClick()
        waitFor("Drink")

        // From the form to the camera and back: the link fills the same form, so there is no empty one below it.
        tap("More")
        tap("Sync with a server")
        waitFor("Join them now")
        // Not after all: the page has nothing left to say.
        tap("Disconnect")
        tap("Really disconnect?")
        waitFor("Emergency card")
        assertTrue(graph.standalone)
        tap("Sync with a server")
        waitFor("Connect to server")
        scan()
        tap("Pair")
        waitFor("Join them now")
        compose.onNodeWithContentDescription("Back").performClick()
        waitFor("Emergency card")
        waitFor("Paired, but not started yet")

        // Everything deleted and set up anew with the server: that starts at Today like every setup.
        tap("Backups and data")
        waitFor("Delete all data")
        // The first is the title above the button.
        compose.onAllNodesWithText("Delete all data").onLast().performScrollTo().performClick()
        tap("Really delete all data")
        waitFor("How should the app work?")
        setUpWithSync()
        compose.onNode(isSelectable() and hasText("Today")).assertIsSelected()

        // Now it is paired: a code is of no use, and that is said over the form, too.
        tap("Drink")
        waitFor("Amount")
        scan()
        until { ShadowToast.getTextOfLatestToast().startsWith("The app is already paired") && link == null }
        tap("Cancel")
        waitFor("250 ml")
    }

    @Test
    fun `a check-in the server refused is put right on its day, from wherever the question was opened`() {
        setUpWithSync()
        network.down = Problem.Unreachable
        val day = LocalDate.parse(today).minusDays(1).toString()
        runBlocking {
            graph.session.connection!!.api.call(Endpoints.patchDailyLog, buildJsonObject { put("energyLevel", 1) }, mapOf("date" to day))
            // As the server's answer would leave it.
            (graph.session.connection as LocalConnection).database.write { sql ->
                sql.exec("INSERT INTO sync_issues (tbl, rowId, kind, fields, code, at) VALUES ('daily_logs', ?, 'rejected', '[]', 'validation', ?)", Ids.dailyLogId(day), now())
            }
        }
        for (from in listOf("Today", "More")) {
            if (from == "More") {
                tap("More")
                tap("Sync")
            }
            tap(if (from == "Today") "Settle" else "Settle 1 entry")
            compose.onAllNodes(hasText("Check-in", substring = true)).onFirst().performClick()
            tap("Edit")
            until { compose.onAllNodes(hasText("Thursday 19 November", substring = true)).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(isSelectable() and hasText("Today")).assertIsSelected()
            // Back to the day the app opens with.
            compose.onNodeWithContentDescription("Next day").performClick()
        }
    }

    @Test
    fun `a load that breaks off can be repeated, or left for later`() {
        network.before = { if (it === Endpoints.syncChanges) throw McasException(Problem.ConnectionLost) }
        chooseSync()
        pair()
        waitFor("Connection lost")
        tap("Try again")
        waitFor("Connection lost")
        tap("Work online for now")
        waitFor("250 ml")
        assertEquals(null, graph.sync)

        network.before = {}
        tap("More")
        tap("Keep the data on this phone, too")
        tap("Load data")
        until { graph.sync != null }
        waitFor("250 ml")
        tap("More")
        waitFor("IN SYNC")
    }

    @Test
    fun `the energy of the day, on Today and from the reminder`() {
        fun energy(api: McasApi) = runBlocking { api.get(Endpoints.day, path = mapOf("date" to today)).dailyLog?.energyLevel }
        fun shows(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        setUpWithSync()
        waitFor("Energy today?")
        tap("+2")
        waitFor("good")
        until { energy(server.web) == 2 }
        // A slip is put right in the same place.
        tap("+1")
        waitFor("okay")
        until { energy(server.web) == 1 }
        assertTrue(shows("Energy today?"))

        tap("More")
        tap("Ask for the energy")
        until { reminders.alarm.at != null }
        waitFor("21:00")
        tapReminder()
        // On Today the value is settled: the scale is back in the check-in.
        waitFor("250 ml")
        until { !shows("Energy today?") }
        assertTrue(shows("Energy"))
        assertNull(opening)

        // Nothing the person is typing is closed for the reminder.
        tap("Drink")
        waitFor("Container")
        tapReminder()
        until { opening == null }
        assertTrue(shows("Container"))
    }

    @Test
    fun `the charts mark a day in all of them and lead to it, also after a tap into one`() {
        fun day(ago: Long) = LocalDate.parse(today).minusDays(ago)
        runBlocking {
            for ((ago, energy) in mapOf(0L to -1, 1L to 2, 3L to 1)) {
                server.web.call(Endpoints.patchDailyLog, buildJsonObject { put("energyLevel", energy) }, path = mapOf("date" to day(ago).toString()))
            }
        }
        setUpWithSync()
        tap("History")
        tap("Charts")
        waitFor("entered on 3 of 28 days · Line: mean of 7 days")
        val card = compose.onNode(hasText("entered on 3 of 28 days", substring = true) and hasClickAction())
        fun marked(date: LocalDate) = waitFor(formatDayHeader(date, day(0), Locale.UK))

        // Read out, the subject offers its newest day; from there it goes on day by day.
        card.performSemanticsAction(SemanticsActions.OnClick)
        marked(day(0))
        compose.onNodeWithContentDescription("Previous day").performClick()
        marked(day(1))
        compose.onNodeWithContentDescription("Clear selection").performClick()
        until { compose.onAllNodesWithText("Open day").fetchSemanticsNodes().isEmpty() }

        // A finger on the chart below: at its right edge is today, a little further left the days before.
        card.performTouchInput { click(Offset(width - 2f, height + 60f)) }
        marked(day(0))
        card.performTouchInput { swipe(Offset(width - 2f, height + 60f), Offset(2f, height + 60f), 400) }
        marked(day(27))
        tap("Open day")
        compose.onNode(isSelectable() and hasText("Today")).assertIsSelected()
        marked(day(27))
        // The charts are as they were left.
        tap("History")
        waitFor("Open day")
        marked(day(27))
    }

    // ---- A reaction with one tap ------------------------------------------------------------

    private fun tapGrade(grade: String) {
        until { compose.onAllNodes(hasContentDescription(grade, substring = true)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasContentDescription(grade, substring = true)).performClick()
    }

    private fun reactions(): List<EpisodeSummaryDto> = runBlocking { server.web.get(Endpoints.episodeList) }

    @Test
    fun `a reaction from the tap over its symptoms to its end, all of it in the journal of the server`() {
        setUpWithSync()
        // What the tile does. The window was closed with "later".
        scope.launch { graph.reactions.begin() }
        until { compose.onAllNodesWithText("how severe?", substring = true).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(emptyList(), reactions())
        tapGrade("Grade 2")
        waitFor("Reaction since", substring = true)
        tap("What came with it?")
        waitFor("Part of reaction")
        tap("Flushing")
        tap("Itching")
        tap("Save 2 symptoms")
        tap("It’s over")
        until { compose.onAllNodesWithText("Reaction since", substring = true).fetchSemanticsNodes().isEmpty() }
        until { reactions().singleOrNull()?.episode?.endTime != null }
        val reaction = reactions().single()
        assertEquals(2 to 2, reaction.episode.grade to reaction.symptomDefIds.size)
        assertEquals(emptyList(), reactions.store.state.value)
    }

    @Test
    fun `one that was begun in the web app is ended here, and the notification leads to its symptoms`() {
        val begun = runBlocking { server.web.create(Endpoints.episodes, EpisodeInput(today, now() - 30 * 60_000, grade = 3)) }
        setUpWithSync()
        waitFor("Reaction since", substring = true)
        waitFor("Discuss with a doctor", ignoreCase = true)
        open(OpenSymptoms(begun.id, LocalDate.parse(today)))
        waitFor("Part of reaction")
        compose.onNodeWithContentDescription("Close").performClick()
        tap("It’s over")
        until { reactions().single().episode.endTime != null }
    }

    @Test
    fun `the app's icon leads to a new entry, but not away from one, unless the emergency card is needed`() {
        setUpWithSync()
        open(OpenEntry(EntryKind.Meal))
        waitFor("Meal · ", substring = true)
        open(OpenEntry(EntryKind.Drink))
        until { opening == null }
        waitFor("Meal · ", substring = true)
        open(OpenCard)
        until { compose.onAllNodesWithText("Emergency card", ignoreCase = true).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(0, compose.onAllNodesWithText("Meal · ", substring = true).fetchSemanticsNodes().size)
    }

    // ---- Everything as usual (ADR 0024) -----------------------------------------------------

    private suspend fun McasApi.today() = get(Endpoints.day, path = mapOf("date" to today))

    @Test
    fun `usual meals go in with one tap, and in the evening only what was different is said`() {
        runBlocking {
            val oats = server.web.create(Endpoints.foods, FoodInput("Oats")).id
            for ((name, time) in listOf("Breakfast" to "08:00", "Dinner" to "18:30")) server.web.create(Endpoints.usualMeals, UsualMealInput(name, time, listOf(oats)))
        }
        setUpWithSync()
        tap("Breakfast")
        waitFor("Breakfast entered")
        until { runBlocking { server.web.today() }.meals.size == 1 }
        tap("Change")
        waitFor("Meal · Edit entry")
        tap("Cancel")

        // Half past eight in the evening.
        later = 13 * 3_600_000L
        tap("History")
        tap("Today")
        waitFor("Everything else as usual?")
        waitFor("Yes enters: Dinner")
        tap("No")
        waitFor("What was different?")
        tap("more")
        tap("Save")
        waitFor("More thirst\u00a0· the rest as usual")
        until { runBlocking { server.web.today() }.let { it.meals.size == 2 && Ratings.of(it.dailyLog) == Ratings(1, 0, 0) } }

        // The next morning the reminder asks about yesterday: "no" goes straight to that day.
        later += 12 * 3_600_000L
        tapReminder(different = LocalDate.parse(today))
        waitFor("Night before")
        tap("worse")
        tap("Save")
        until { runBlocking { server.web.today() }.let { Ratings.of(it.dailyLog) == Ratings(1, 1, 0) } }
    }

    @Test
    fun `no in the reminder opens the form over any page, and a symptom from there belongs to the day of the form`() {
        runBlocking {
            val oats = server.web.create(Endpoints.foods, FoodInput("Oats")).id
            server.web.create(Endpoints.usualMeals, UsualMealInput("Breakfast", "08:00", listOf(oats)))
        }
        val yesterday = LocalDate.parse(today).minusDays(1)
        fun shows(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        setUpWithSync()
        waitFor("Breakfast")
        // A page of Today is open.
        tap("All")
        waitFor("Save a meal")
        tapReminder(different = yesterday)
        waitFor("Night before")
        // The last of the three questions.
        compose.onAllNodesWithText("more")[1].performScrollTo().performClick()
        tap("Log a symptom")
        until { compose.onAllNodes(hasText("Symptom · Thu 19 Nov", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        // The first one is that of the form below the sheet.
        compose.onAllNodesWithText("Cancel").onLast().performClick()
        until { compose.onAllNodes(hasText("Symptom · Thu 19 Nov", substring = true)).fetchSemanticsNodes().isEmpty() }
        // A tap beside the buttons leaves what was filled in.
        waitFor("What was different?")
        tapReminder()
        until { opening == null }
        assertTrue(shows("What was different?") && shows("Log a symptom"))
        tap("Save")
        until { runBlocking { server.web.get(Endpoints.day, path = mapOf("date" to "$yesterday")) }.let { Ratings.of(it.dailyLog) == Ratings(0, 0, 1) && it.meals.size == 1 } }
        // The same from another tab, where a page of Today was left open.
        tap("All")
        waitFor("Save a meal")
        tap("History")
        tapReminder(different = LocalDate.parse(today))
        waitFor("What was different?")
    }

    @Test
    fun `a meal of the journal becomes a usual one, which can be changed and deleted`() {
        runBlocking {
            val oats = server.web.create(Endpoints.foods, FoodInput("Oats")).id
            server.web.create(Endpoints.meals, MealInput(today, TestData.NOW - 3_600_000, foodIds = listOf(oats)))
        }
        fun usual() = runBlocking { server.web.get(Endpoints.catalog) }.usualMeals.map { it.name to it.time }
        setUpWithSync()
        tap("Oats")
        tap("Save as a usual meal")
        waitFor("Usual time")
        compose.onNode(hasSetTextAction() and hasText("e.g. breakfast")).performTextInput("Porridge")
        compose.onAllNodesWithText("Save").onLast().performClick()
        until { usual().map { it.first } == listOf("Porridge") }
        // The meal below is still open, and not saved with it.
        until { compose.onAllNodesWithText("Save as a usual meal").fetchSemanticsNodes().isEmpty() }
        waitFor("Meal · Edit entry")
        tap("Cancel")
        tap("More")
        tap("Usual meals")
        val (name, time) = usual().single()
        tap("$name · $time")
        tap("Delete")
        tap("Really delete?")
        waitFor("Nothing saved yet.")
        until { usual().isEmpty() }
        assertEquals(1, runBlocking { server.web.today() }.meals.size)
    }

    /** What counts of the regular medication today: the time and the dose, null if it was left out. */
    private fun intakes(api: McasApi) = runBlocking { api.get(Endpoints.day, path = mapOf("date" to today)).standing.map { it.time to it.dose } }

    /** From the first start to Today, everything on the server. */
    private fun setUpOnline() {
        tap("Connect to my server")
        tap("Continue")
        pair()
        waitFor("250 ml")
    }

    /**
     * The form comes from a suggestion here: Robolectric never settles while a text field is in a window as large as its
     * content, and the dialog that picks a medication is one.
     */
    @Test
    fun `a suggested medication is set up in the form and counts without an entry`() {
        val medication = runBlocking { server.web.create(Endpoints.medications, MedicationDefInput("Cetirizine", id = Ids.newId())).id }
        server.suggestions = listOf(ScheduleSuggestionDto(medication, "2026-08-03", null, 1, 10.0, 104, listOf("22:00")))
        setUpOnline()
        tap("More")
        tap("Regular medication")
        waitFor("Nothing set up yet.")
        tap("Adopt")
        waitFor("Since when")
        tap("Time")
        tap("OK")
        waitFor("08:00")
        server.suggestions = emptyList()
        tap("Save")
        waitFor("10 mg · 08:00, 22:00")
        until { compose.onAllNodesWithText("Adopt").fetchSemanticsNodes().isEmpty() }
        // Neither is due yet this morning; both will count.
        assertEquals(listOf<Pair<String, Double?>>("08:00" to 10.0, "22:00" to 10.0), intakes(server.web))

        // An empty form says what is missing.
        tap("Set up regular medication")
        tap("Save")
        waitFor("Choose a medication.")
        waitFor("At least one time, so it can count without entries.")
        tapReminder()
        until { opening == null }
        waitFor("Choose a medication.")
        tap("Cancel")
        tap("Today")
        waitFor("Cetirizine 10 mg")
    }

    @Test
    @Config(qualifiers = "en-rGB-w360dp-h640dp-xhdpi")
    fun `what keeps a long form from being saved comes into sight`() {
        val medication = runBlocking {
            server.web.create(Endpoints.medications, MedicationDefInput("Cetirizine", id = Ids.newId())).id.also {
                server.web.create(Endpoints.schedules, ScheduleInput(it, "2026-11-01", dose = 10.0, times = listOf("22:00"), countsFrom = TestData.NOW))
            }
        }
        server.suggestions = listOf(ScheduleSuggestionDto(medication, "2026-08-03", null, 1, 10.0, 104, listOf("22:00")))
        setUpOnline()
        tap("More")
        tap("Regular medication")
        fun saveFromTheEnd(expected: String) {
            waitFor("Since when")
            // The sheet as a whole carries all its texts; only the text itself can be out of sight.
            compose.onNodeWithText("Note", useUnmergedTree = true).performScrollTo()
            compose.onNodeWithText("Since when", useUnmergedTree = true).assertIsNotDisplayed()
            compose.onNodeWithText("Save").performClick()
            until { runCatching { compose.onNodeWithText(expected, useUnmergedTree = true).assertIsDisplayed() }.isSuccess }
            tap("Cancel")
        }
        // A field without a value, and what the server says to the whole.
        tap("Set up regular medication")
        saveFromTheEnd("Choose a medication.")
        tap("Adopt")
        saveFromTheEnd("Overlaps another phase of this medication.")
    }

    @Test
    fun `a regular medication is left out once, paused, taken again and deleted`() {
        runBlocking {
            val medication = server.web.create(Endpoints.medications, MedicationDefInput("Cetirizine", id = Ids.newId())).id
            server.web.create(
                Endpoints.schedules,
                ScheduleInput(medication, "2026-11-01", dose = 10.0, times = listOf("08:00", "22:00"), countsFrom = TestData.NOW - 3_600_000, id = Ids.newId()),
            )
        }
        setUpWithSync()
        tap("Cetirizine 10 mg")
        waitFor("What it says here counts. Only change what was different.")
        tap("left out")
        tap("Save")
        waitFor("Regular medication · left out")
        until { intakes(server.web) == listOf("08:00" to null, "22:00" to 10.0) }
        messageGone("Saved")

        // Paused right from the day, which then says so and leads to the switch.
        tap("Cetirizine 10 mg")
        tap("Pause …")
        tap("until further notice")
        tap("Pause")
        until { intakes(server.web).isEmpty() }
        waitFor("switched off, until further notice")
        messageGone("Saved")
        tap("Take again …")
        val switch = compose.onNodeWithContentDescription("Taking Cetirizine")
        until { runCatching { switch.assertIsOff() }.isSuccess }
        switch.performScrollTo().performClick()
        until { runCatching { switch.assertIsOn() }.isSuccess }
        until { intakes(server.web) == listOf("08:00" to null, "22:00" to 10.0) }

        // Set up by mistake: the phase goes, and with it what was noted.
        compose.onAllNodesWithText("10 mg · 08:00, 22:00").onLast().performScrollTo().performClick()
        tap("Delete")
        waitFor("Only for what was set up by mistake")
        tap("Really delete?")
        waitFor("This medication is no longer set up.")
        until { intakes(server.web).isEmpty() }
    }

    @Test
    fun `what counts with entries only is not missing in the day, and one tap changes that`() {
        runBlocking {
            val medication = server.web.create(Endpoints.medications, MedicationDefInput("Cetirizine", id = Ids.newId())).id
            server.web.create(Endpoints.schedules, ScheduleInput(medication, "2026-11-01", dose = 10.0, timesPerDay = 1, id = Ids.newId()))
        }
        setUpWithSync()
        waitFor("Counts only with an entry.")
        tap("Count without entries …")
        waitFor("Since when")
        tap("Time")
        tap("OK")
        tap("Save")
        until { intakes(server.web) == listOf("08:00" to 10.0) }
        waitFor("Regular medication · counts as taken by itself at 08:00")
        until { compose.onAllNodesWithText("Counts only with an entry.").fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun `what was planned counts when its time has come, while the page is open and when the person comes back`() {
        runBlocking {
            val medication = server.web.create(Endpoints.medications, MedicationDefInput("Cetirizine", id = Ids.newId())).id
            server.web.create(
                Endpoints.schedules,
                ScheduleInput(medication, "2026-11-01", dose = 10.0, times = listOf("08:00", "14:00", "22:00"), countsFrom = TestData.NOW - 3_600_000, id = Ids.newId()),
            )
        }
        setUpWithSync()
        fun later(time: String) = compose.onAllNodesWithText("Regular medication · counts as taken by itself at $time").fetchSemanticsNodes().size
        until { listOf("08:00", "14:00", "22:00").map(::later) == listOf(1, 1, 1) }
        // Half an hour with the page in front of them; nothing is loaded meanwhile.
        network.down = Problem.Unreachable
        later = 30 * 60_000L
        compose.mainClock.advanceTimeBy(60_000)
        until { listOf("08:00", "14:00", "22:00").map(::later) == listOf(0, 1, 1) }
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        later = 7 * 3_600_000L
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        until { listOf("08:00", "14:00", "22:00").map(::later) == listOf(0, 0, 1) }
    }

    @Test
    fun `a page left open overnight knows that a phase is over`() {
        runBlocking {
            val medication = server.web.create(Endpoints.medications, MedicationDefInput("Cetirizine", id = Ids.newId())).id
            server.web.create(Endpoints.schedules, ScheduleInput(medication, "2026-11-01", "2026-11-20", 10.0, times = listOf("22:00"), countsFrom = TestData.NOW))
        }
        setUpWithSync()
        tap("More")
        tap("Regular medication")
        tap("Cetirizine")
        waitFor("Change dose or times")

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        later = 24 * 3_600_000L
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        waitFor("Take again")
        assertTrue(compose.onAllNodesWithText("Change dose or times").fetchSemanticsNodes().isEmpty(), "there is nothing to change any more")
    }

    @Test
    fun `everything that deletes asks exactly once`() {
        runBlocking { server.web.create(Endpoints.tags, TagInput("Walk", id = Ids.newId())) }
        setUpOnline()
        tap("06:30")
        tap("Delete")
        tap("Really delete?")
        until { volumes(server.web).isEmpty() }

        tap("More")
        tap("Tags")
        tap("Walk")
        tap("Delete")
        tap("Really delete?")
        until { runBlocking { server.web.get(Endpoints.catalog) }.tags.none { it.name == "Walk" } }

        messageGone("Deleted")
        compose.onNodeWithContentDescription("Back").performClick()
        tap("Disconnect")
        tap("Really disconnect?")
        waitFor("How should the app work?")
        assertEquals(1, network.callsTo(Endpoints.unpair))
    }

    @Test
    fun `two plans for the same days are settled in the history of the medication`() {
        val medication = runBlocking { server.web.create(Endpoints.medications, MedicationDefInput("Cetirizine", id = Ids.newId())).id }
        fun plan(dose: Double) = ScheduleInput(medication, "2026-11-01", dose = dose, times = listOf("22:00"), countsFrom = TestData.NOW - 86_400_000, id = Ids.newId())
        setUpWithSync()
        network.down = Problem.Unreachable
        runBlocking {
            graph.session.connection!!.api.create(Endpoints.schedules, plan(5.0))
            server.web.create(Endpoints.schedules, plan(10.0))
        }
        network.down = null
        tap("More")
        tap("Sync")
        tap("Sync now")
        tap("Settle 1 entry")
        tap("Regular medication · Cetirizine")
        waitFor("Overlaps another phase of this medication.")
        tap("Edit")
        // Both are there; the one of this phone was never true.
        waitFor("10 mg · 22:00")
        tap("5 mg · 22:00")
        tap("Delete")
        tap("Really delete?")
        until { compose.onAllNodesWithText("5 mg · 22:00").fetchSemanticsNodes().isEmpty() }
        until { graph.sync!!.engine.state.value.let { it.issues.isEmpty() && it.pending == 0 } }
        for (api in listOf(server.web, graph.session.connection!!.api)) assertEquals(listOf<Pair<String, Double?>>("22:00" to 10.0), intakes(api))
    }

    // ---- Trials (ADR 0025) -------------------------------------------------------------------

    private fun trial(api: McasApi) = runBlocking { api.get(Endpoints.trialList) }.single().let { group -> group.trials.first() to group.state }

    /** So much time passes while nobody looks at the app. */
    private fun comeBackAfter(days: Int) {
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        later += days * 24 * 3_600_000L
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
    }

    @Test
    fun `a trial is started, left out for a day, ended early and judged`() {
        setUpWithSync()
        tap("More")
        tap("Trials")
        waitFor("No trial yet.", substring = true)
        tap("Start a trial")
        tap("Something in everyday life")
        // Without a word about what it is, nothing is started.
        tap("Start today")
        waitFor("Please say what it is about.")
        type(0, "Evening walk")
        tap("Start today")
        waitFor("Day 1 of 5 · Trial 1")
        until { runBlocking { server.web.get(Endpoints.trialList) }.isNotEmpty() }

        // It counts by itself; only a day without it has to be said.
        tap("Today")
        waitFor("counts as done")
        tap("Not today")
        waitFor("not done")
        until { trial(server.web).first.skippedDates == listOf(today) }
        comeBackAfter(days = 1)
        waitFor("TRIAL · DAY 2 OF 5")
        tap("End …")
        waitFor("Yesterday was the last day · Fri 20 Nov")
        tap("Today was the last day · Sat 21 Nov")
        until { trial(server.web).first.let { it.endDate == "2026-11-21" && it.endsAt != null } }
        waitFor("TRIAL · ENDED AT", substring = true)

        // Two weeks as usual, and Today says that there is something to look at.
        comeBackAfter(days = 17)
        tap("Look at it")
        waitFor("Your verdict")
        tap("better")
        until { trial(server.web).let { (trial, state) -> trial.verdict to state } == "BETTER" to "OVER" }
        // It never was, after all: with it goes its page.
        compose.onNodeWithContentDescription("Edit trial").performScrollTo().performClick()
        tap("Delete")
        waitFor("Only for trials that never took place")
        tap("Really delete?")
        until { runBlocking { server.web.get(Endpoints.trialList) }.isEmpty() }
        waitFor("Tuesday 8 December")
    }

    @Test
    fun `another dose stands beside the regular medication, and as usual is one tap`() {
        runBlocking {
            val medication = server.web.create(Endpoints.medications, MedicationDefInput("Cetirizine", id = Ids.newId())).id
            server.web.create(Endpoints.schedules, ScheduleInput(medication, "2026-11-01", dose = 10.0, times = listOf("22:00"), countsFrom = TestData.NOW - 19 * 86_400_000L, id = Ids.newId()))
            server.web.create(
                Endpoints.trials,
                TrialInput("DOSE", medicationDefId = medication, dose = 20.0, startDate = today, endDate = "2026-11-24", id = Ids.newId(), createdAt = TestData.NOW - 86_400_000, start = TrialStartInput()),
            )
        }
        setUpWithSync()
        waitFor("Cetirizine 20\u00a0mg")
        tap("As usual today")
        until { intakes(server.web) == listOf<Pair<String, Double?>>("22:00" to 10.0) }
        tap("The other dose after all")
        until { intakes(server.web) == listOf<Pair<String, Double?>>("22:00" to 20.0) }
        tap("More")
        tap("Regular medication")
        waitFor("On trial until Tue 24 Nov: 20\u00a0mg")
        tap("Cetirizine")
        tap("To the trial")
        waitFor("5 days from Fri 20 Nov")
        assertEquals(listOf(10.0), runBlocking { server.web.get(Endpoints.scheduleList) }.map { it.dose })
    }

    private fun waitFor(text: String, substring: Boolean) =
        until { compose.onAllNodesWithText(text, substring).fetchSemanticsNodes().isNotEmpty() }

    private companion object {
        const val TIMEOUT = 30_000L
    }
}
