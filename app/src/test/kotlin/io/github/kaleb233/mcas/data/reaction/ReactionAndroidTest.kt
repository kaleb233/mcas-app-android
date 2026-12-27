package io.github.kaleb233.mcas.data.reaction

import android.app.Notification
import android.app.NotificationManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ShortcutManager
import android.os.Looper
import android.service.quicksettings.Tile
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.mcas.core.api.Endpoints
import com.mcas.core.api.EpisodeDto
import com.mcas.core.api.EpisodeInput
import com.mcas.core.api.EpisodeSummaryDto
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.FakeApi
import io.github.kaleb233.mcas.FakeRetry
import io.github.kaleb233.mcas.MainActivity
import io.github.kaleb233.mcas.McasApplication
import io.github.kaleb233.mcas.MemoryReactionStore
import io.github.kaleb233.mcas.OpenCard
import io.github.kaleb233.mcas.OpenEntry
import io.github.kaleb233.mcas.OpenSymptoms
import io.github.kaleb233.mcas.OpenToday
import io.github.kaleb233.mcas.Opening
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.TestData
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.data.RowSave
import io.github.kaleb233.mcas.testGraph
import io.github.kaleb233.mcas.ui.EntryKind
import io.github.kaleb233.mcas.ui.reaction.QuickReactionActivity
import io.github.kaleb233.mcas.ui.reaction.ReactionTile
import io.github.kaleb233.mcas.ui.reaction.ReactionWidget
import io.github.kaleb233.mcas.ui.reaction.Shortcuts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A reaction with one tap on Android itself: tile, button, the app's icon, the notification and what a tap on it does. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-rGB")
class ReactionAndroidTest {
    private val app = ApplicationProvider.getApplicationContext<McasApplication>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val notifications = app.getSystemService(NotificationManager::class.java)
    private val store = MemoryReactionStore()
    private var now = System.currentTimeMillis()

    /** Robolectric starts the real app, which is not set up and clears its notifications – also those of the test. */
    @Before
    fun stopTheRealApp() = app.graph.appScope.cancel()

    @After
    fun stop() = scope.cancel()

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun shown(id: String): Notification? = shadowOf(notifications).getNotification(id, AndroidReactionNotifier.ID)

    private fun Notification.title() = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()

    private fun Notification.text() = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()

    private val stored = mutableListOf<EpisodeDto>()

    /** A server that keeps reactions. */
    private val api = FakeApi().apply {
        on(Endpoints.episodes.create) { call ->
            val input = call.input as EpisodeInput
            EpisodeDto(input.id!!, input.date, input.startTime, input.endTime, input.grade, emptyList(), emptyList(), null, 1, 0, 0).also { stored += it }
        }
        on(Endpoints.episodes.update) { call ->
            val input = call.input as EpisodeInput
            stored.single().copy(endTime = input.endTime, grade = input.grade, rev = 2).also { stored[0] = it }
        }
        on(Endpoints.episodeList) { stored.map { EpisodeSummaryDto(it, emptyList(), emptyList(), emptyList()) } }
    }

    /** The app with that server; notifications are Android's. */
    private fun install(): AppGraph {
        val base = testGraph(api, scope, clock = { now })
        val reactions = QuickReactions(base.session, store, FakeRetry(), AndroidReactionNotifier(app, { now }, { TestData.ZONE }), { now }, { TestData.ZONE })
        val graph = AppGraph(
            base.settings, base.session, base.connectivity, base.pairing, base.backups, base.energy, base.evening, base.reminder, reactions, scope, { now }, { TestData.ZONE }, "test",
        )
        app.graph = graph
        scope.launch { graph.session.load() }
        idle()
        return graph
    }

    /** Up to Android 13, where the tile starts the window itself; from 14 on the system does ([io.github.kaleb233.mcas.ReactionDeviceTest]). */
    @Test
    @Config(sdk = [33])
    fun `the tile keeps the moment of the tap and opens the window about it`() {
        install()
        val tile = Robolectric.buildService(ReactionTile::class.java).create().get()
        tile.onStartListening()
        assertEquals(listOf("Reaction", "Tap: now", Tile.STATE_INACTIVE), tile.qsTile.let { listOf(it.label, it.subtitle, it.state) })
        tile.onClick()
        idle()
        val kept = store.state.value.single()
        assertTrue(abs(System.currentTimeMillis() - kept.start) < 60_000)
        assertNull(kept.grade)
        val window = shadowOf(app).nextStartedActivity
        assertEquals(QuickReactionActivity::class.java.name, assertNotNull(window).component?.className)
        assertEquals(kept.tappedAt, window.getLongExtra("at", 0))
        assertEquals("How severe? Tap to enter it", assertNotNull(shown(kept.id)).text())
        // Once more by mistake: still the same one.
        tile.onClick()
        idle()
        assertEquals(listOf(kept.id), store.state.value.map { it.id })
    }

    @Test
    fun `the button on the home screen opens the window, with the time of its own tap`() {
        val manager = AppWidgetManager.getInstance(app)
        val id = shadowOf(manager).createWidget(ReactionWidget::class.java, R.layout.reaction_widget)
        val view = shadowOf(manager).getViewFor(id)
        view.findViewById<android.view.View>(android.R.id.background).performClick()
        val opened = assertNotNull(shadowOf(app).nextStartedActivity)
        assertEquals(QuickReactionActivity::class.java.name, opened.component?.className)
        assertEquals(0, opened.getLongExtra("at", 0), "the window takes the time when it opens")
        val offered = app.packageManager.queryBroadcastReceivers(Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE), 0).map { it.activityInfo.name }
        assertEquals(listOf(ReactionWidget::class.java.name), offered)
    }

    @Test
    fun `the app's icon leads to a reaction, a drink and a meal of this very build`() {
        Shortcuts.set(app)
        val found = app.getSystemService(ShortcutManager::class.java).dynamicShortcuts.sortedBy { it.rank }
        assertEquals(listOf("Reaction now", "Drink", "Meal"), found.map { "${it.shortLabel}" })
        val intents = found.map { assertNotNull(it.intent) }
        for (intent in intents) {
            assertEquals(app.packageName, intent.component?.packageName)
            assertNotNull(intent.action, "Android takes none without it")
            assertNotNull(app.packageManager.resolveActivity(intent, 0), "$intent")
        }
        assertEquals(QuickReactionActivity::class.java.name, intents.first().component?.className)
        assertEquals(listOf(OpenEntry(EntryKind.Drink), OpenEntry(EntryKind.Meal)), intents.drop(1).map { Opening.of(it) })
    }

    @Test
    fun `only while a reaction goes on, the app starts with the phone to say so again`() {
        val graph = install()
        val receiver = ComponentName(app, ReactionRestartReceiver::class.java)
        fun waits() = app.packageManager.getComponentEnabledSetting(receiver) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        assertFalse(waits())
        scope.launch { graph.reactions.begin() }
        idle()
        assertTrue(waits())
        val id = store.state.value.single().id
        notifications.cancelAll()
        ReactionRestartReceiver().onReceive(app, Intent("something.else"))
        idle()
        assertNull(shown(id))
        for (action in listOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED)) {
            notifications.cancelAll()
            ReactionRestartReceiver().onReceive(app, Intent(action))
            idle()
            assertNotNull(shown(id), action)
        }
        val asked = app.packageManager.queryBroadcastReceivers(Intent(Intent.ACTION_MY_PACKAGE_REPLACED), 0).map { it.activityInfo.name }
        assertTrue(ReactionRestartReceiver::class.java.name in asked, "$asked")
        scope.launch { graph.reactions.discard(id) }
        idle()
        assertFalse(waits())
    }

    @Test
    fun `while it goes on, one tap in the notification says that it is over`() {
        val graph = install()
        scope.launch { graph.reactions.grade(graph.reactions.begin()!!.id, 2) }
        idle()
        val id = store.state.value.single().id
        val going = assertNotNull(shown(id))
        assertEquals("Grade 2 – moderate", going.text())
        assertTrue(going.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertEquals(listOf("It’s over", "What came with it?"), going.actions.map { it.title.toString() })
        going.contentIntent.send()
        assertEquals(OpenToday(), Opening.of(shadowOf(app).nextStartedActivity))
        going.actions[1].actionIntent.send()
        val day = LocalDate.parse(store.state.value.single().day)
        assertEquals(OpenSymptoms(id, day), Opening.of(shadowOf(app).nextStartedActivity))
        // Another tap, of which nobody knows yet whether it is about this one.
        now += 60_000
        val tapped = now
        scope.launch { graph.reactions.begin() }
        idle()
        assertNotNull(shown(id)).actions[1].actionIntent.send()
        assertEquals(OpenSymptoms(id, day, tapped), Opening.of(shadowOf(app).nextStartedActivity))

        now += 40 * 60_000
        going.actions[0].actionIntent.send()
        idle()
        assertNotNull(stored.single().endTime)
        val over = assertNotNull(shown(id))
        assertEquals("The end is in your journal.", over.text())
        assertNull(over.actions)
        assertEquals(
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, app.packageManager.getComponentEnabledSetting(ComponentName(app, ReactionRestartReceiver::class.java)),
            "nothing goes on that would have to be said again after a restart",
        )
        assertEquals(emptyList(), store.state.value)
    }

    @Test
    fun `the notification says when it still waits, and nothing about health on the lock screen`() {
        api.on(Endpoints.episodes.create) { McasException(Problem.Unreachable) }
        val graph = install()
        scope.launch { graph.reactions.grade(graph.reactions.begin()!!.id, 3) }
        idle()
        val id = store.state.value.single().id
        assertNotNull(shown(id)).actions[0].actionIntent.send()
        idle()
        val over = assertNotNull(shown(id))
        assertEquals("Will be saved as soon as the server can be reached.", over.text())
        for (notification in listOf(over, ReactionNotification.build(app, store.state.value.single(), TestData.ZONE, 1_000))) {
            assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility)
            assertEquals("Daily entry" to null, notification.publicVersion.let { it.title() to it.text() })
            assertNull(notification.publicVersion.actions)
        }
        // The reminder clears its own notifications, not this one.
        graph.reminder.settled(LocalDate.now())
        scope.launch { graph.reminder.forget() }
        idle()
        assertNotNull(shown(id))
    }

    @Test
    fun `the title says when it began, on the clock of the phone`() {
        fun reaction(hour: Int, minute: Int) = LocalDate.of(2026, 11, 20).atTime(hour, minute).atZone(TestData.ZONE).toInstant().toEpochMilli()
            .let { QuickReaction(it, it, "2026-11-20", row = RowSave("main", "a", it)) }
        android.provider.Settings.System.putString(app.contentResolver, android.provider.Settings.System.TIME_12_24, "24")
        assertEquals("Reaction since 14:32", ReactionNotification.build(app, reaction(14, 32), TestData.ZONE, 1_000).title())
        android.provider.Settings.System.putString(app.contentResolver, android.provider.Settings.System.TIME_12_24, "12")
        assertEquals("Reaction since 2:32 pm", ReactionNotification.build(app, reaction(14, 32), TestData.ZONE, 1_000).title()?.lowercase()?.replaceFirstChar { it.uppercase() })
    }

    @Test
    fun `every way in from outside is told apart`() {
        val day = LocalDate.of(2026, 11, 20)
        for (opening in listOf(OpenToday(), OpenToday(day), OpenSymptoms("a-b", day), OpenSymptoms("a-b", day, 1_795_156_215_000), OpenEntry(EntryKind.Meal), OpenCard)) {
            assertEquals(opening, Opening.of(opening.putInto(Intent(app, MainActivity::class.java))))
        }
        assertNull(Opening.of(Intent(Intent.ACTION_MAIN)))
        assertNull(Opening.of(Intent(OpenEntry.ACTION).setData(android.net.Uri.parse("mcas-entry:Nothing"))))
        assertNull(Opening.of(Intent(OpenSymptoms.ACTION)))
        // Any app can send this.
        for (odd in listOf("mcas-symptoms://nonsense/x", "mcas-symptoms:x", "mcas-symptoms://2026-11-20")) assertNull(Opening.of(Intent(OpenSymptoms.ACTION).setData(android.net.Uri.parse(odd))), odd)
    }

    @Test
    fun `the button on the home screen says what it does`() {
        val views = android.widget.RemoteViews(app.packageName, R.layout.reaction_widget).apply(app as Context, FrameLayout(app))
        val texts = mutableListOf<String>()
        fun walk(view: android.view.View) {
            if (view is TextView) texts += view.text.toString()
            if (view is android.view.ViewGroup) for (i in 0 until view.childCount) walk(view.getChildAt(i))
        }
        walk(views)
        assertEquals(listOf("Reaction now"), texts)
    }
}
