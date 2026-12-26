package io.github.kaleb233.mcas.data.reaction

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.mcas.core.api.McasJson
import io.github.kaleb233.mcas.data.reminder.EMPTY_IF_DAMAGED
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.reactionStore: DataStore<Preferences> by preferencesDataStore(name = "reaction", corruptionHandler = EMPTY_IF_DAMAGED)

class DataStoreReactionStore internal constructor(private val store: DataStore<Preferences>) : ReactionStore {
    constructor(context: Context) : this(context.applicationContext.reactionStore)

    override val state: Flow<List<QuickReaction>> = store.data.map(::read)

    override suspend fun update(change: (List<QuickReaction>) -> List<QuickReaction>) {
        store.edit { prefs ->
            val kept = change(read(prefs))
            if (kept.isEmpty()) prefs.remove(KEPT) else prefs[KEPT] = McasJson.encodeToString(kept)
        }
    }

    private fun read(prefs: Preferences): List<QuickReaction> = prefs[KEPT]?.let { McasJson.decodeFromString<List<QuickReaction>>(it) }.orEmpty()

    private companion object {
        val KEPT = stringPreferencesKey("kept")
    }
}
