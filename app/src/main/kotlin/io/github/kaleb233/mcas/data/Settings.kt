package io.github.kaleb233.mcas.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.mcas.core.Rules
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class ThemeChoice { System, Light, Dark }

/** Settings of this phone that are not part of the pairing (no health data). */
data class AppSettings(
    val theme: ThemeChoice = ThemeChoice.System,
    /** The body position of the last vital sign measurement, preset for the next one (as in the web app). */
    val vitalPosition: String = Rules.VITAL_POSITIONS.first(),
)

interface SettingsStore {
    val settings: Flow<AppSettings>

    suspend fun setTheme(theme: ThemeChoice)

    suspend fun setVitalPosition(position: String)
}

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class DataStoreSettings(context: Context) : SettingsStore {
    private val store = context.applicationContext.dataStore
    private val themeKey = stringPreferencesKey("theme")
    private val positionKey = stringPreferencesKey("vitalPosition")

    override val settings: Flow<AppSettings> = store.data.map { prefs ->
        AppSettings(
            theme = ThemeChoice.entries.firstOrNull { it.name == prefs[themeKey] } ?: ThemeChoice.System,
            vitalPosition = prefs[positionKey]?.takeIf { it in Rules.VITAL_POSITIONS } ?: Rules.VITAL_POSITIONS.first(),
        )
    }

    override suspend fun setTheme(theme: ThemeChoice) {
        store.edit { it[themeKey] = theme.name }
    }

    override suspend fun setVitalPosition(position: String) {
        store.edit { it[positionKey] = position }
    }
}
