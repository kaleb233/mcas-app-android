package io.github.kaleb233.mcas.ui.reaction

import android.app.KeyguardManager
import android.content.Intent
import android.os.Looper
import android.os.PowerManager
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.mcas.core.api.Endpoints
import com.mcas.core.api.EpisodeDto
import com.mcas.core.api.EpisodeInput
import com.mcas.core.api.EpisodeSummaryDto
import io.github.kaleb233.mcas.FakeApi
import io.github.kaleb233.mcas.McasApplication
import io.github.kaleb233.mcas.OpenCard
import io.github.kaleb233.mcas.OpenSymptoms
import io.github.kaleb233.mcas.Opening
import io.github.kaleb233.mcas.ReactionFakes
import io.github.kaleb233.mcas.TestData
import io.github.kaleb233.mcas.testGraph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowToast
import java.time.Duration
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The window as the person meets it: two taps and it is gone, on a locked phone as well. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "en-rGB-w412dp-h915dp-xhdpi")
class QuickReactionActivityTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<McasApplication>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val keyguard = app.getSystemService(KeyguardManager::class.java)
    private val fakes = ReactionFakes()
    private var now = TestData.NOW
    private val api = FakeApi().apply {
        val stored = mutableMapOf<String, EpisodeDto>()
        on(Endpoints.episodes.create) { call ->
            val input = call.input as EpisodeInput
            EpisodeDto(input.id!!, input.date, input.startTime, input.endTime, input.grade, emptyList(), emptyList(), null, 1, 0, 0).also { stored[it.id] = it }
        }
        on(Endpoints.episodes.update) { call ->
            val input = call.input as EpisodeInput
            stored.getValue(call.path.getValue("id")).copy(endTime = input.endTime, grade = input.grade, rev = 2).also { stored[it.id] = it }
        }
        on(Endpoints.episodeList) { stored.values.map { EpisodeSummaryDto(it, emptyList(), emptyList(), emptyList()) } }
    }
    private var scenario: ActivityScenario<QuickReactionActivity>? = null
    private lateinit var window: QuickReactionActivity

    @Before
    fun start() {
        app.graph.appScope.cancel()
        val graph = testGraph(api, scope, clock = { now }, reactions = fakes)
        app.graph = graph
        scope.launch { graph.session.load() }
        shadowOf(Looper.getMainLooper()).idle()
        android.provider.Settings.System.putString(app.contentResolver, android.provider.Settings.System.TIME_12_24, "24")
    }

    @After
    fun stop() {
        scenario?.close()
        // Compose has one dispatcher for all tests of this JVM: what is left waiting here would keep it from ever running again.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        scope.cancel()
    }

    private fun open(intent: Intent) {
        scenario?.close()
        scenario = ActivityScenario.launch<QuickReactionActivity>(intent).onActivity { window = it }
    }

    private fun grade(grade: String) = compose.onNode(hasContentDescription(grade, substring = true))

    private val closed get() = window.isFinishing

    private fun until(condition: () -> Boolean) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
        condition()
    }

    private val kept get() = fakes.store.state.value

    @Test
    fun `two taps and it is kept`() {
        open(QuickReactionActivity.tapped(app, now))
        compose.onNodeWithText("Reaction since 07:30").assertExists()
        compose.onNodeWithText("30 min").performClick()
        compose.onNodeWithText("Reaction since 07:00").assertExists()
        grade("Grade 2").performClick()
        until { closed }
        assertEquals(listOf(now - 30 * 60_000 to 2), kept.map { it.start to it.grade })
        assertEquals("Kept: reaction since 07:00", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `an emergency leads to the phone and to the card`() {
        open(QuickReactionActivity.tapped(app, now))
        grade("Grade 4").performClick()
        compose.onNodeWithText("Dial 112").performClick()
        val dialled = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_DIAL to "tel:112", dialled.action to dialled.dataString)
        assertTrue(!closed, "back from the call, the card is still one tap away")
        compose.onNodeWithText("Emergency card").performClick()
        until { closed }
        assertEquals(OpenCard, Opening.of(shadowOf(app).nextStartedActivity))
    }

    private fun lock() {
        shadowOf(keyguard).setIsDeviceLocked(true)
        shadowOf(keyguard).setKeyguardLocked(true)
    }

    private fun count(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().size

    @Test
    fun `on a locked phone it tells nobody about the reaction that goes on, and what leads into the app waits for the lock`() {
        scope.launch { app.graph.reactions.grade(app.graph.reactions.begin()!!.id, 2) }
        val id = kept.single().id
        now += 40 * 60_000
        val tapped = now
        lock()
        open(QuickReactionActivity.tapped(app, now))
        compose.onNodeWithText("A reaction is going on already").assertExists()
        assertEquals(0, count("07:30"))
        grade("Grade 2").assertIsNotSelected()
        grade("Grade 3").performClick()
        assertEquals(1 to 0, count("Grade 3") to count("07:30"), "what was said just now, but not since when")
        compose.onNodeWithText("What came with it?").performClick()
        assertNull(shadowOf(app).nextStartedActivity)
        shadowOf(keyguard).setKeyguardLocked(false)
        until { closed }
        assertEquals(OpenSymptoms(id, LocalDate.of(2026, 11, 20), tapped), Opening.of(shadowOf(app).nextStartedActivity))
    }

    @Test
    fun `on a locked phone neither the question in the notification nor the short message says when it began`() {
        ShadowToast.reset()
        scope.launch { app.graph.reactions.begin() }
        val id = kept.single().id
        now += 40 * 60_000
        lock()
        open(QuickReactionActivity.about(app, id))
        compose.onNodeWithText("A reaction is going on already").assertExists()
        assertEquals(0 to 0, count("07:") to count("That was a mistake"))
        grade("Grade 2").performClick()
        until { closed }
        assertEquals("Kept", ShadowToast.getTextOfLatestToast())
    }

    /** Whoever left it with Home, or whose screen went off, finds it again with the next tap at the latest. */
    @Test
    fun `with the screen off the window goes, except for the way to help`() {
        val power = shadowOf(app.getSystemService(PowerManager::class.java))
        for ((grade, stays) in listOf("Grade 3" to false, "Grade 4" to true)) {
            now += 7 * 3_600_000L
            power.setIsInteractive(true)
            open(QuickReactionActivity.tapped(app, now))
            grade(grade).performClick()
            compose.waitForIdle()
            power.setIsInteractive(false)
            scenario!!.moveToState(Lifecycle.State.CREATED)
            assertEquals(stays, !closed, grade)
        }
        lock()
        now += 5 * 60_000
        scenario!!.moveToState(Lifecycle.State.RESUMED)
        compose.onNodeWithText("Dial 112").assertExists()
        compose.onNodeWithText("A reaction is going on already").assertExists()
        scenario!!.moveToState(Lifecycle.State.CREATED)
        now += 3 * 3_600_000L
        scenario!!.moveToState(Lifecycle.State.RESUMED)
        until { closed }
        assertEquals(0, count("Dial 112"))
    }

    @Test
    fun `unlocked, a second tap shows the grade and offers the end or another reaction`() {
        scope.launch { app.graph.reactions.grade(app.graph.reactions.begin()!!.id, 2) }
        now += 40 * 60_000
        open(QuickReactionActivity.tapped(app, now))
        compose.onNodeWithText("Reaction since 07:30").assertExists()
        grade("Grade 2").assertIsSelected()
        compose.onNodeWithText("New reaction at 08:10").performClick()
        compose.onNodeWithText("Reaction since 08:10").assertExists()
        compose.onNodeWithText("That was a mistake").performClick()
        until { closed }
        assertEquals(1, kept.size)
        open(QuickReactionActivity.about(app, kept.single().id))
        compose.onNodeWithText("It’s over").performClick()
        until { closed }
        assertEquals("Kept: over at 08:10", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `turned, it is still the same tap, and later closes it without a word`() {
        ShadowToast.reset()
        open(QuickReactionActivity.tapped(app, now))
        compose.onNodeWithText("Reaction since 07:30").assertExists()
        now += 5 * 60_000
        scenario!!.recreate().onActivity { window = it }
        compose.onNodeWithText("Reaction since 07:30").assertExists()
        assertEquals(1, kept.size)
        compose.onNodeWithText("Later").performClick()
        until { closed }
        assertNull(kept.single().grade)
        assertNull(ShadowToast.getTextOfLatestToast())
    }
}
