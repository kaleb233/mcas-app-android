package io.github.kaleb233.mcas

import android.Manifest
import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ShortcutManager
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
 * over the lock screen, the notification in the shade that ends it, and what the app's icon offers. The app is the installed one, in
 * standalone mode.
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
        screen.shell("cmd statusbar remove-tile $tile")
        screen.shell("cmd statusbar collapse")
        if (pin) {
            // With the window still over the lock screen, Android would ask for the PIN on the way out; and it forgets a removed one only when it locks again.
            screen.back()
            screen.shell("locksettings clear --old $PIN")
            screen.sleep()
            Thread.sleep(1_000)
            screen.wakeUp()
            screen.shell("wm dismiss-keyguard")
        }
        onMain {
            app.graph.session.deleteLocal()
            app.graph.reactions.forget()
        }
        screen.home()
    }

    /**
     * A finger on the tile, which lies in front of the others. Android hands a tap on only while the quick settings are open, and on a
     * locked phone it has to be a real one. They may still be moving; a second tap is about the same reaction.
     */
    private fun tapTile() {
        val label = By.pkg("com.android.systemui").desc(Pattern.compile(Pattern.quote(app.getString(R.string.quick_tile)) + ".*"))
        repeat(3) {
            screen.shell("cmd statusbar expand-settings")
            screen.settle()
            screen.shown(label, "the tile").click()
            if (runBlocking { withTimeoutOrNull(5_000) { while (kept().isEmpty()) delay(100) } } != null) return
        }
        error("the tile was tapped three times, and nothing is kept")
    }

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
        val over = By.text(Pattern.compile("(?i)" + Pattern.quote(app.getString(R.string.quick_over))))
        if (screen.find(over, 2_000) == null) screen.unfold(beginning(R.string.quick_since))
        screen.shown(over).click()
        screen.shown(By.text(app.getString(R.string.quick_over_saved)))
        val episode = entered("after it was over") { it.endTime != null }
        assertEquals(2 to begun.start, episode.grade to episode.startTime)
        assertEquals(emptyList(), kept())
    }

    /** The window shows over the lock screen, and tells there only what the person has just said. */
    @Test
    fun onALockedPhoneTheTapIsNotLost() {
        screen.shell("locksettings set-pin $PIN")
        pin = true
        screen.sleep()
        Thread.sleep(1_000)
        screen.wakeUp()
        tapTile()
        assertTrue(app.getSystemService(KeyguardManager::class.java).isDeviceLocked)
        screen.shown(grade(1)).click()
        val begun = entered("over the lock screen") { it.grade == 1 }.startTime
        assertTrue(screen.gone(grade(1)), "the window stays")
        // Once more: about the same one, but since when is nobody's business.
        tapTile()
        screen.shown(By.text(app.getString(R.string.quick_goes_on)))
        assertNull(screen.find(beginning(R.string.quick_since), 1_000))
        screen.shown(grade(2)).click()
        assertEquals(begun, entered("on a second tap") { it.grade == 2 }.startTime)
    }

    /** What a long press on the app's icon offers leads to where it says, in this very build. */
    @Test
    fun theIconOffersWaysThatOpen() {
        fun open(intent: Intent) = app.startActivity(Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        open(Intent(app, MainActivity::class.java))
        screen.shown(By.text(app.getString(R.string.nav_today)))
        val offered = app.getSystemService(ShortcutManager::class.java).dynamicShortcuts.associate { it.id to it.intent!! }
        assertEquals(setOf("reaction", "drink", "meal"), offered.keys)
        for ((id, title) in listOf("drink" to R.string.kind_drink, "meal" to R.string.kind_meal)) {
            open(offered.getValue(id))
            // With the day: the title of the sheet, not the button of the same name on the page below it.
            val sheet = By.text(Pattern.compile(Pattern.quote(app.getString(title)) + " · .+"))
            screen.shown(sheet, id)
            screen.back()
            assertTrue(screen.gone(sheet), "$id stays open")
        }
        open(offered.getValue("reaction"))
        screen.shown(beginning(R.string.quick_since))
        screen.shown(By.text(app.getString(R.string.quick_mistake))).click()
        assertTrue(screen.gone(By.text(app.getString(R.string.quick_mistake))))
        assertEquals(emptyList(), kept())
    }

    private companion object {
        const val PIN = "1234"
    }
}
