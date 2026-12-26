package io.github.kaleb233.mcas

import android.Manifest
import android.content.ComponentName
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import com.mcas.core.api.Endpoints
import com.mcas.core.api.EpisodeDto
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.data.SessionState
import io.github.kaleb233.mcas.data.reaction.QuickReaction
import io.github.kaleb233.mcas.ui.gradeLabel
import io.github.kaleb233.mcas.ui.reaction.ReactionTile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.regex.Pattern
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A reaction with one tap as a person meets it, on a real Android: the tile that the system draws and starts, the window it opens, also
 * over the lock screen, and the notification in the shade that ends it. The app is the installed one, in standalone mode.
 */
@RunWith(AndroidJUnit4::class)
class ReactionDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as McasApplication
    private val screen = Screen(instrumentation, "reaction")
    private val tile = ComponentName(app, ReactionTile::class.java).flattenToString()
    private var pin = false

    private fun <T> onMain(work: suspend () -> T): T = runBlocking { withContext(Dispatchers.Main) { work() } }

    private val api: McasApi get() = app.graph.session.connection!!.api

    private fun kept(): List<QuickReaction> = onMain { app.graph.reactions.kept.first() }

    /** The journal's reaction, as soon as it says what is asked of it. */
    private fun entered(what: String, says: (EpisodeDto) -> Boolean): EpisodeDto {
        val found = runBlocking {
            withTimeoutOrNull(Screen.TIMEOUT) {
                var episode: EpisodeDto? = null
                while (episode == null) {
                    episode = api.get(Endpoints.episodeList).map { it.episode }.singleOrNull(says)
                    if (episode == null) delay(200)
                }
                episode
            }
        }
        return assertNotNull(found, "$what: the journal has ${runBlocking { api.get(Endpoints.episodeList) }}, the phone keeps ${kept()}")
    }

    /** A text that begins with that of [id]; what follows is a time. */
    private fun beginning(id: Int): BySelector = By.text(Pattern.compile(Pattern.quote(app.getString(id, "").trim()) + ".*"))

    private fun grade(grade: Int): BySelector = By.desc(Pattern.compile(Pattern.quote(app.getString(gradeLabel(grade))) + ".*"))

    @Before
    fun setUp() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(app.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        onMain {
            app.graph.session.state.first { it != SessionState.Loading }
            assertNull(app.graph.session.startStandalone())
        }
        screen.shell("cmd statusbar add-tile $tile")
    }

    @After
    fun tearDown() {
        if (pin) {
            screen.shell("locksettings clear --old $PIN")
            screen.wakeUp()
            screen.shell("wm dismiss-keyguard")
        }
        screen.shell("cmd statusbar remove-tile $tile")
        screen.shell("cmd statusbar collapse")
        onMain {
            app.graph.session.deleteLocal()
            app.graph.reactions.forget()
        }
        screen.home()
    }

    /** What a finger on the tile does, wherever it lies among the others. */
    private fun tapTile() = screen.shell("cmd statusbar click-tile $tile")

    @Test
    fun oneTapOnTheTileOneOnTheGradeAndOneWhenItIsOver() {
        val tapped = System.currentTimeMillis()
        tapTile()
        screen.shown(beginning(R.string.quick_since))
        val begun = kept().single()
        assertTrue(abs(begun.start - tapped) < 30_000, "began $tapped, kept ${begun.start}")
        assertNull(begun.grade)
        screen.shown(grade(2)).click()
        assertEquals(begun.start, entered("after the grade") { it.grade == 2 }.startTime)
        assertTrue(screen.gone(grade(2)), "the window stays")

        screen.shell("cmd statusbar expand-notifications")
        screen.shown(beginning(R.string.quick_since))
        val over = By.text(Pattern.compile("(?i)" + Pattern.quote(app.getString(R.string.quick_over))))
        if (screen.find(over, 2_000) == null) screen.find(By.res("android", "expand_button"), 2_000)?.click()
        screen.shown(over).click()
        screen.shown(By.text(app.getString(R.string.quick_over_saved)))
        val episode = entered("after it was over") { it.endTime != null }
        assertEquals(2 to begun.start, episode.grade to episode.startTime)
        assertEquals(emptyList(), kept())
    }

    /** On a locked phone the start is kept in any case; from Android 14 on, the window shows over the lock screen. */
    @Test
    fun onALockedPhoneTheTapIsNotLost() {
        screen.shell("locksettings set-pin $PIN")
        pin = true
        screen.sleep()
        Thread.sleep(1_000)
        screen.wakeUp()
        tapTile()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            screen.shown(grade(1)).click()
            assertEquals(1, entered("over the lock screen") { it.grade == 1 }.grade)
        } else {
            val kept = runBlocking { withTimeoutOrNull(Screen.TIMEOUT) { while (kept().isEmpty()) delay(200); kept().single() } }
            assertNull(assertNotNull(kept, "the tap is lost").grade)
        }
    }

    private companion object {
        const val PIN = "1234"
    }
}
