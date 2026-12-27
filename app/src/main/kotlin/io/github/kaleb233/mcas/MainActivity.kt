package io.github.kaleb233.mcas

import android.app.LocaleManager
import android.app.StatusBarManager
import android.appwidget.AppWidgetManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.LocaleList
import android.provider.MediaStore
import android.provider.Settings
import android.text.format.DateFormat
import android.view.View
import android.view.ViewTreeObserver
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.RequiresApi
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.mcas.core.PairingLink
import io.github.kaleb233.mcas.data.SessionState
import io.github.kaleb233.mcas.data.ThemeChoice
import io.github.kaleb233.mcas.designsystem.theme.McasTheme
import io.github.kaleb233.mcas.ui.LocalClock24
import io.github.kaleb233.mcas.ui.McasApp
import io.github.kaleb233.mcas.ui.Platform
import io.github.kaleb233.mcas.ui.reaction.ReactionTile
import io.github.kaleb233.mcas.ui.reaction.ReactionWidget
import io.github.kaleb233.mcas.ui.reaction.Shortcuts
import io.github.kaleb233.mcas.ui.screens.LanguageChoice
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    /** A pairing link waiting to be shown; taken once, never again from the recent-apps list. */
    private val link = MutableStateFlow<PairingLink?>(null)

    /** Where the app was opened from outside: the reminder, a reaction, the app's icon. */
    private val opening = MutableStateFlow<Opening?>(null)

    @Volatile
    private var ready = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Health data: no screenshot of the app in the task switcher (Android 13 and later).
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) setRecentsScreenshotEnabled(false)
        if (savedInstanceState == null) take(intent) else link.value = savedInstanceState.getString(LINK)?.let(PairingLink::parse)
        val graph = (application as McasApplication).graph
        // Both speak the app's language, which may have changed.
        ReactionWidget.refresh(this)
        Shortcuts.set(this)

        // The first frame waits until settings and data are read, so the setup never flashes up for an app in use.
        val content = findViewById<View>(android.R.id.content)
        content.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (!ready) return false
                content.viewTreeObserver.removeOnPreDrawListener(this)
                return true
            }
        })

        val platform = Platform(
            openCamera = ::openCamera,
            deviceName = Build.MODEL.orEmpty().ifBlank { "Android" },
            language = ::currentLanguage,
            setLanguage = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) ::setLanguage else null,
            dial = ::dial,
            openNotificationSettings = ::openNotificationSettings,
            addReactionTile = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) ::addReactionTile else null,
            addReactionButton = if (AppWidgetManager.getInstance(this)?.isRequestPinAppWidgetSupported == true) ::addReactionButton else null,
        )
        setContent {
            val settings by graph.settings.settings.collectAsState(initial = null)
            val session by graph.session.state.collectAsState()
            val pending by link.collectAsState()
            val open by opening.collectAsState()
            // Read here, not in the effect: only what the composition itself reads runs it again when it changes.
            val loaded = settings != null && session != SessionState.Loading
            SideEffect { ready = loaded }
            CompositionLocalProvider(LocalClock24 provides DateFormat.is24HourFormat(this)) {
                McasTheme(darkTheme = isDark(settings?.theme)) {
                    McasApp(graph, pending, onLinkUsed = { link.value = null }, platform = platform, opening = open, onOpened = { opening.value = null })
                }
            }
        }
    }

    /** A link may wait for an open form for a while; turning the phone is no reason to forget it. */
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        link.value?.let { outState.putString(LINK, it.toUri()) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        take(intent)
    }

    private fun take(intent: Intent?) {
        if (intent == null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        Opening.of(intent)?.let {
            opening.value = it
            return
        }
        val data = intent.dataString ?: return
        PairingLink.parse(data)?.let { link.value = it }
        // Consumed: a recreated activity must not show the link again.
        intent.data = null
        setIntent(intent)
    }

    /** The camera app scans the web app's QR code and opens the `mcas://pair` link here. */
    private fun openCamera(): Boolean = try {
        startActivity(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
        true
    } catch (e: ActivityNotFoundException) {
        false
    }

    /** Opens the phone app with the number filled in; calling stays the person's tap (no permission needed). */
    private fun dial(number: String) {
        try {
            startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)))
        } catch (e: ActivityNotFoundException) {
            // A tablet without telephony: the number stays visible on the card.
        }
    }

    /** Android asks the person whether they want the tile, and knows if it is there already. */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun addReactionTile() {
        getSystemService(StatusBarManager::class.java).requestAddTileService(
            ComponentName(this, ReactionTile::class.java), getString(R.string.quick_tile), Icon.createWithResource(this, R.drawable.ic_reaction), mainExecutor,
        ) { result ->
            // Then Android asks nothing, and the person would wait in vain.
            if (result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED) Toast.makeText(this, R.string.quick_tile_there, Toast.LENGTH_LONG).show()
        }
    }

    /** The home screen asks the person where to put the button. */
    private fun addReactionButton() {
        AppWidgetManager.getInstance(this).requestPinAppWidget(ComponentName(this, ReactionWidget::class.java), null, null)
    }

    /** The system's page with the notifications of this app. */
    private fun openNotificationSettings() {
        try {
            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        } catch (e: ActivityNotFoundException) {
            // Every phone has this page; without it, the person finds the switch in the settings themselves.
        }
    }

    private fun currentLanguage(): LanguageChoice {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return LanguageChoice.System
        val locales = getSystemService(LocaleManager::class.java).applicationLocales
        val tag = if (locales.isEmpty) null else locales[0].language
        return LanguageChoice.entries.firstOrNull { it.tag == tag } ?: LanguageChoice.System
    }

    private fun setLanguage(choice: LanguageChoice) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        getSystemService(LocaleManager::class.java).applicationLocales =
            choice.tag?.let { LocaleList.forLanguageTags(it) } ?: LocaleList.getEmptyLocaleList()
    }

    private companion object {
        const val LINK = "link"
    }
}

/** Whether the app is dark: as the person chose in the app, otherwise like the phone. */
@Composable
internal fun isDark(choice: ThemeChoice?): Boolean = when (choice) {
    ThemeChoice.Light -> false
    ThemeChoice.Dark -> true
    else -> isSystemInDarkTheme()
}
