package io.github.kaleb233.mcas.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.mcas.core.Rules
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalTime

enum class ThemeChoice { System, Light, Dark }

/** The daily question for the energy: off until the person switches it on, by default at nine in the evening. */
data class ReminderSetting(val on: Boolean = false, val time: LocalTime = LocalTime.of(21, 0))

/** Settings of this phone that are not part of the pairing (no health data). */
data class AppSettings(
    val theme: ThemeChoice = ThemeChoice.System,
    /** The body position of the last vital sign measurement, preset for the next one (as in the web app). */
    val vitalPosition: String = Rules.VITAL_POSITIONS.first(),
    val reminder: ReminderSetting = ReminderSetting(),
)

interface SettingsStore {
    val settings: Flow<AppSettings>

    suspend fun setTheme(theme: ThemeChoice)

    suspend fun setVitalPosition(position: String)

    /** Only stores it; [io.github.kaleb233.mcas.data.reminder.Reminder.set] also sets the alarm. */
    suspend fun setReminder(reminder: ReminderSetting)
}

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class DataStoreSettings(context: Context) : SettingsStore {
    private val store = context.applicationContext.dataStore
    private val themeKey = stringPreferencesKey("theme")
    private val positionKey = stringPreferencesKey("vitalPosition")
    private val reminderKey = booleanPreferencesKey("reminder")
    private val reminderTimeKey = intPreferencesKey("reminderMinute")

    override val settings: Flow<AppSettings> = store.data.map { prefs ->
        AppSettings(
            theme = ThemeChoice.entries.firstOrNull { it.name == prefs[themeKey] } ?: ThemeChoice.System,
            vitalPosition = prefs[positionKey]?.takeIf { it in Rules.VITAL_POSITIONS } ?: Rules.VITAL_POSITIONS.first(),
            reminder = ReminderSetting().let { default ->
                ReminderSetting(prefs[reminderKey] ?: default.on, prefs[reminderTimeKey]?.let { LocalTime.of(it / 60, it % 60) } ?: default.time)
            },
        )
    }

    override suspend fun setTheme(theme: ThemeChoice) {
        store.edit { it[themeKey] = theme.name }
    }

    override suspend fun setVitalPosition(position: String) {
        store.edit { it[positionKey] = position }
    }

    override suspend fun setReminder(reminder: ReminderSetting) {
        store.edit {
            it[reminderKey] = reminder.on
            it[reminderTimeKey] = reminder.time.hour * 60 + reminder.time.minute
        }
    }
}
