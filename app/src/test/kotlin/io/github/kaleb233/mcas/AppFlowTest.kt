package io.github.kaleb233.mcas

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.mcas.core.api.DrinkDto
import com.mcas.core.api.DrinkInput
import com.mcas.core.api.Endpoints
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.create
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.client.update
import io.github.kaleb233.mcas.designsystem.theme.McasTheme
import io.github.kaleb233.mcas.local.InProcessServer
import io.github.kaleb233.mcas.ui.McasApp
import io.github.kaleb233.mcas.ui.Platform
import io.github.kaleb233.mcas.ui.screens.LanguageChoice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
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
import java.time.Duration
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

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

    /** The reminder's notification was tapped beside its scale. */
    private var openToday by mutableStateOf(false)

    /** The sample day goes on in real time: the app decides by itself when it syncs. */
    private val started = System.currentTimeMillis()
    private val today = Instant.ofEpochMilli(TestData.NOW).atZone(TestData.ZONE).toLocalDate().toString()

    private fun now(): Long = TestData.NOW + System.currentTimeMillis() - started

    @Before
    fun start() {
        server = testServer(folder.newFolder("server"), ::now)
        network = server.api()
        runBlocking { server.web.create(Endpoints.drinks, drink(250)) }
        graph = syncGraph(folder.root.resolve("phone"), network, scope, MemoryPairingStore(), clock = ::now, reminders = reminders)
        compose.activityRule.scenario.onActivity { graph.runWhileVisible(it.lifecycle) }
        scope.launch { graph.session.load() }
        val platform = Platform(openCamera = { true }, deviceName = "Pixel 9", language = { LanguageChoice.System }, setLanguage = null)
        compose.setContent {
            McasTheme { McasApp(graph, link = null, onLinkUsed = {}, platform = platform, openToday = openToday, onTodayOpened = { openToday = false }) }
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

    private fun waitFor(text: String): SemanticsNodeInteraction {
        until { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        return compose.onAllNodesWithText(text).onFirst()
    }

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
        openToday = true
        // On Today the value is settled: the scale is back in the check-in.
        waitFor("250 ml")
        until { !shows("Energy today?") }
        assertTrue(shows("Energy"))
        assertFalse(openToday)

        // Nothing the person is typing is closed for the reminder.
        tap("Drink")
        waitFor("Container")
        openToday = true
        until { !openToday }
        assertTrue(shows("Container"))
    }

    private fun waitFor(text: String, substring: Boolean) =
        until { compose.onAllNodesWithText(text, substring).fetchSemanticsNodes().isNotEmpty() }

    private companion object {
        const val TIMEOUT = 30_000L
    }
}
