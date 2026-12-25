package io.github.kaleb233.mcas.data.reminder

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.mcas.core.api.McasJson
import com.mcas.core.api.SeenUsualMealInput
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import java.time.LocalDate

/** An energy value the person gave that is not saved yet. */
@Serializable
data class EnergyAnswer(
    override val day: String,
    /** Null: the person took the value back. */
    val level: Int?,
    /** What it may replace: values the person saw there. Any other came from elsewhere and stays. */
    val over: List<Int>,
    /** When they gave it (epoch ms). */
    val at: Long,
) : DayAnswer

/** An evening answer that is not saved yet. */
@Serializable
data class EveningAnswer(
    override val day: String,
    val ratings: Ratings,
    /** The usual meals they had, as they saw them. */
    val meals: List<SeenUsualMealInput>,
    /** What it may replace: answers the person saw there. */
    val over: List<Ratings>,
    val at: Long,
) : DayAnswer

data class ReminderState(
    /** The question that had its turn last, whether or not the reminder had to ask it. */
    val asked: Question? = null,
    /** At most one per day; empty except while the server cannot be reached. */
    val waiting: List<EnergyAnswer> = emptyList(),
    /** The latest day known to have a value: Today can tell without asking whether its scale belongs on top. */
    val filled: LocalDate? = null,
    /** Like [waiting], for the evening answers. */
    val evenings: List<EveningAnswer> = emptyList(),
    /** The person's usual meals as last seen, by time: what "as usual" means while the server cannot be reached. */
    val usualMeals: List<KnownMeal> = emptyList(),
    /** The revision of the paired server's API as last heard. */
    val serverRevision: Int? = null,
    /** Like [filled]: the latest day known to have an evening answer. */
    val answered: LocalDate? = null,
)

interface ReminderStore {
    val state: Flow<ReminderState>

    suspend fun update(change: (ReminderState) -> ReminderState)
}

/** A damaged file starts empty: at worst a question comes twice, but the app starts. */
internal val EMPTY_IF_DAMAGED = ReplaceFileCorruptionHandler { emptyPreferences() }

private val Context.reminderStore: DataStore<Preferences> by preferencesDataStore(name = "reminder", corruptionHandler = EMPTY_IF_DAMAGED)

class DataStoreReminderStore internal constructor(private val store: DataStore<Preferences>) : ReminderStore {
    constructor(context: Context) : this(context.applicationContext.reminderStore)

    private val askedDay = stringPreferencesKey("askedDay")
    private val askedAgain = booleanPreferencesKey("askedAgain")
    private val waiting = stringPreferencesKey("waiting")
    private val filled = stringPreferencesKey("filled")
    private val evenings = stringPreferencesKey("evenings")
    private val usualMeals = stringPreferencesKey("usualMeals")
    private val serverRevision = intPreferencesKey("serverRevision")
    private val answered = stringPreferencesKey("answered")

    override val state: Flow<ReminderState> = store.data.map(::read)

    override suspend fun update(change: (ReminderState) -> ReminderState) {
        store.edit { prefs -> write(prefs, change(read(prefs))) }
    }

    private fun read(prefs: Preferences) = ReminderState(
        asked = prefs[askedDay]?.let { Question(LocalDate.parse(it), prefs[askedAgain] ?: false) },
        waiting = prefs[waiting]?.let { McasJson.decodeFromString<List<EnergyAnswer>>(it) }.orEmpty(),
        filled = prefs[filled]?.let(LocalDate::parse),
        evenings = prefs[evenings]?.let { McasJson.decodeFromString<List<EveningAnswer>>(it) }.orEmpty(),
        usualMeals = prefs[usualMeals]?.let { McasJson.decodeFromString<List<KnownMeal>>(it) }.orEmpty(),
        serverRevision = prefs[serverRevision],
        answered = prefs[answered]?.let(LocalDate::parse),
    )

    private fun write(prefs: MutablePreferences, state: ReminderState) {
        prefs.put(askedDay, state.asked?.day?.toString())
        prefs.put(askedAgain, state.asked?.again)
        prefs.put(waiting, state.waiting.takeIf { it.isNotEmpty() }?.let { McasJson.encodeToString(it) })
        prefs.put(filled, state.filled?.toString())
        prefs.put(evenings, state.evenings.takeIf { it.isNotEmpty() }?.let { McasJson.encodeToString(it) })
        prefs.put(usualMeals, state.usualMeals.takeIf { it.isNotEmpty() }?.let { McasJson.encodeToString(it) })
        prefs.put(serverRevision, state.serverRevision)
        prefs.put(answered, state.answered?.toString())
    }

    private fun <T> MutablePreferences.put(key: Preferences.Key<T>, value: T?) {
        if (value == null) remove(key) else set(key, value)
    }
}
