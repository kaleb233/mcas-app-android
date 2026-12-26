package io.github.kaleb233.mcas

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.mcas.core.PairingLink
import io.github.kaleb233.mcas.data.AppSettings
import io.github.kaleb233.mcas.data.PairingStore
import io.github.kaleb233.mcas.data.SettingsStore
import io.github.kaleb233.mcas.data.StoredPairing
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The app shows nothing until settings and data are read – and then it does, whichever of the two comes last. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MainActivityTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val settingsRead = CompletableDeferred<Unit>()
    private val dataRead = CompletableDeferred<Unit>()
    private lateinit var activity: MainActivity

    @Before
    fun start() {
        val graph = testGraph(
            FakeApi(),
            scope,
            store = object : PairingStore by MemoryPairingStore() {
                override suspend fun load(): StoredPairing? {
                    dataRead.await()
                    return null
                }
            },
            settings = object : SettingsStore by FakeSettings() {
                override val settings: Flow<AppSettings> = flow {
                    settingsRead.await()
                    emit(AppSettings())
                }
            },
        )
        ApplicationProvider.getApplicationContext<McasApplication>().graph = graph
        scope.launch { graph.session.load() }
        activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    }

    @After
    fun stop() = scope.cancel()

    @Test
    fun `the first frame waits for the data`() {
        settingsRead.complete(Unit)
        assertFalse(draws())
        dataRead.complete(Unit)
        assertTrue(draws())
    }

    @Test
    fun `the first frame waits for the settings`() {
        dataRead.complete(Unit)
        assertFalse(draws())
        settingsRead.complete(Unit)
        assertTrue(draws())
    }

    @Test
    fun `a link that waits for an open form is still there when the phone is turned`() {
        val link = PairingLink("https://mcas.example.org", "ABCDEFGH").toUri()
        // Nobody has taken it yet: the data is still being read.
        val controller = Robolectric.buildActivity(MainActivity::class.java, Intent(Intent.ACTION_VIEW, Uri.parse(link))).create()
        assertNull(controller.get().intent.data, "used only once")
        val saved = Bundle().also(controller::saveInstanceState)
        assertEquals(link, saved.getString("link"))
        val turned = Robolectric.buildActivity(MainActivity::class.java).create(saved)
        assertEquals(link, Bundle().also(turned::saveInstanceState).getString("link"))
        // Compose has one dispatcher for all tests of this JVM: what is left waiting here would keep it from ever running again.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        controller.destroy()
        turned.destroy()
    }

    /** Asks as Android does before each frame: a listener may hold it back. */
    private fun draws(): Boolean {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        return !activity.window.decorView.viewTreeObserver.dispatchOnPreDraw()
    }
}
