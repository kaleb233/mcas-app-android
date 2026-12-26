package io.github.kaleb233.mcas.ui.reaction

import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.text.format.DateFormat
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.kaleb233.mcas.McasApplication
import io.github.kaleb233.mcas.OpenCard
import io.github.kaleb233.mcas.OpenSymptoms
import io.github.kaleb233.mcas.OpenToday
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.designsystem.theme.McasTheme
import io.github.kaleb233.mcas.isDark
import io.github.kaleb233.mcas.openApp
import io.github.kaleb233.mcas.ui.LocalClock24
import io.github.kaleb233.mcas.ui.formatTime
import io.github.kaleb233.mcas.ui.screens.QuickActions
import io.github.kaleb233.mcas.ui.screens.QuickReactionScreen
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.Instant
import java.time.LocalDate

/**
 * The small window after one tap ([ReactionTile], [ReactionWidget], the app's icon) and behind the question in the notification. Android
 * shows it over the lock screen where it can; from there, everything that leads into the app asks to unlock the phone first.
 */
class QuickReactionActivity : ComponentActivity() {
    /** What the person tapped, taken once: turning the phone is no other tap. */
    private val tap = MutableStateFlow<Tap?>(null)

    private var locked by mutableStateOf(false)

    private val graph get() = (application as McasApplication).graph
    private val vm: QuickReactionViewModel by viewModels { viewModelFactory { initializer { QuickReactionViewModel(graph, createSavedStateHandle()) } } }

    private val keyguard: KeyguardManager get() = getSystemService(KeyguardManager::class.java)

    private data class Tap(val at: Long, val id: String?)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // As in the app itself: no picture of it in the task switcher.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) setRecentsScreenshotEnabled(false)
        if (savedInstanceState == null) take(intent) else if (savedInstanceState.containsKey(AT)) tap.value = Tap(savedInstanceState.getLong(AT), savedInstanceState.getString(ID))
        setContent {
            val settings by graph.settings.settings.collectAsState(initial = null)
            val next by tap.collectAsState()
            LaunchedEffect(next) {
                next?.let { if (it.id != null) vm.open(it.id) else vm.tapped(it.at) }
                tap.value = null
            }
            val data by vm.state.collectAsState()
            LaunchedEffect(data.end) { data.end?.let(::close) }
            BackHandler { close(QuickEnd.Closed) }
            CompositionLocalProvider(LocalClock24 provides DateFormat.is24HourFormat(this)) {
                McasTheme(darkTheme = isDark(settings?.theme)) {
                    QuickReactionScreen(
                        data,
                        Modifier.statusBarsPadding().navigationBarsPadding(),
                        locked = locked,
                        zone = graph.zone(),
                        now = graph.clock(),
                        actions = QuickActions(
                            beganEarlier = vm::beganEarlier,
                            grade = vm::grade,
                            gradeAgain = vm::gradeAgain,
                            over = vm::over,
                            another = vm::another,
                            mistake = vm::mistake,
                            later = { close(QuickEnd.Closed) },
                            dial = ::dial,
                            openCard = { unlocked { openApp(this, OpenCard).send() } },
                            openSymptoms = { data.reaction?.let { reaction -> unlocked { openApp(this, OpenSymptoms(reaction.id, LocalDate.parse(reaction.day), data.tappedAt)).send() } } },
                            openApp = { unlocked { openApp(this, OpenToday()).send() } },
                            retry = vm::retry,
                        ),
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        locked = keyguard.isDeviceLocked
        // Another tap brings something new.
        if (tap.value == null) vm.seen(locked)
    }

    /** With the screen off nobody has to find here later what was asked or said, and nothing lies over the lock screen; an emergency stays. */
    override fun onStop() {
        super.onStop()
        if (isChangingConfigurations || isFinishing) return
        if (getSystemService(PowerManager::class.java).isInteractive || vm.state.value.emergency) vm.left() else finishAndRemoveTask()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        take(intent)
    }

    /** The phone may be turned before anything has looked at the tap. */
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        tap.value?.let {
            outState.putLong(AT, it.at)
            outState.putString(ID, it.id)
        }
    }

    private fun take(intent: Intent) {
        tap.value = Tap(intent.getLongExtra(AT, 0).takeIf { it > 0 } ?: System.currentTimeMillis(), intent.data?.takeIf { it.scheme == SCHEME }?.schemeSpecificPart)
    }

    /** Says what the phone has kept, if the person said something: the window itself is gone then. */
    private fun close(end: QuickEnd) {
        when {
            end == QuickEnd.Closed -> null
            // Not when it began: that is nothing for a locked phone.
            locked && vm.state.value.old -> getString(R.string.quick_kept_locked)
            else -> said(end)
        }?.let { Toast.makeText(applicationContext, it, Toast.LENGTH_LONG).show() }
        finishAndRemoveTask()
    }

    private fun said(end: QuickEnd): String? = when (end) {
        QuickEnd.Closed -> null
        is QuickEnd.Graded -> getString(R.string.quick_kept, time(end.reaction.start))
        is QuickEnd.Over -> end.reaction.end?.let { getString(R.string.quick_kept_over, time(it)) }
    }

    private fun time(at: Long): String =
        formatTime(Instant.ofEpochMilli(at).atZone(graph.zone()).toLocalTime(), DateFormat.is24HourFormat(this), resources.configuration.locales[0])

    /** Opens the phone app with the number filled in; calling stays the person's tap (no permission needed). */
    private fun dial(number: String) = unlocked(leave = false) {
        try {
            startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)))
        } catch (e: ActivityNotFoundException) {
            // A tablet without telephony: the number stays visible in the window.
        }
    }

    /** Goes on when the phone is unlocked, which Android asks for; its lock screen also has the way to an emergency call. */
    private fun unlocked(leave: Boolean = true, open: () -> Unit) {
        fun go() {
            open()
            if (leave) finishAndRemoveTask()
        }
        if (!keyguard.isKeyguardLocked) return go()
        keyguard.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() = go()
        })
    }

    companion object {
        private const val AT = "at"
        private const val ID = "id"
        private const val SCHEME = "mcas-reaction"

        /** The person tapped [at] this time; without it, when the window opens. */
        fun tapped(context: Context, at: Long? = null): Intent =
            Intent(context, QuickReactionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).apply { if (at != null) putExtra(AT, at) }

        /** Asks about the reaction [id]. */
        fun about(context: Context, id: String): Intent =
            Intent(context, QuickReactionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).setData(Uri.fromParts(SCHEME, id, null))
    }
}
