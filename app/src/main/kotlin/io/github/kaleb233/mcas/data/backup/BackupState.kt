package io.github.kaleb233.mcas.data.backup

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.kaleb233.mcas.local.Backups
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Why a backup failed: shown for the last automatic run and right after one made by hand. */
enum class BackupFailure {
    /** The folder is gone, or the app may no longer write there (choosing it again fixes that). */
    FolderUnavailable,

    /** No space left, on the phone or where the backup goes. */
    StorageFull,

    /** Writing or reading back failed, or the data on the phone could not be copied. */
    WriteFailed,
}

/**
 * Settings and outcome of standalone mode's backups. No health data: a folder, times and reasons, kept in DataStore
 * like the other settings (outside Android's backups).
 */
data class BackupState(
    /** The folder for daily backups: a tree URI of the Storage Access Framework, if chosen. */
    val folder: String? = null,
    /** The folder's name as the person sees it. */
    val folderName: String? = null,
    /** Daily backups into [folder]; the person can pause them. */
    val automatic: Boolean = true,
    /** How long automatic backups are kept (one of [Backups.RETENTION_DAYS]). */
    val keepDays: Int = Backups.DEFAULT_RETENTION_DAYS,
    /** The last successful backup, by hand or automatic (epoch ms). */
    val lastSuccess: Long? = null,
    val lastSuccessAutomatic: Boolean = false,
    /** The last successful automatic backup: the daily job skips while it is younger than 20 hours. */
    val lastAutomatic: Long? = null,
    /** The last automatic run that failed, and why. */
    val lastFailure: Long? = null,
    val lastFailureReason: BackupFailure? = null,
) {
    /** Daily backups are set up and on. */
    val scheduled: Boolean get() = folder != null && automatic

    /** The last automatic run failed, and none succeeded since. */
    val failing: Boolean get() = lastFailure != null && (lastAutomatic == null || lastFailure > lastAutomatic)

    /**
     * Today warns: the last successful backup is older than 72 hours, or there is none – unless daily backups were
     * just set up and their first run has neither succeeded nor failed yet.
     */
    fun overdue(now: Long): Boolean = when (lastSuccess) {
        null -> !scheduled || lastFailure != null
        else -> now - lastSuccess > WARN_AFTER_MS
    }

    companion object {
        const val WARN_AFTER_MS = 72 * 60 * 60 * 1000L
    }
}

interface BackupStore {
    val state: Flow<BackupState>

    suspend fun update(change: (BackupState) -> BackupState)
}

private val Context.backupStore: DataStore<Preferences> by preferencesDataStore(name = "backups")

class DataStoreBackupStore(context: Context) : BackupStore {
    private val store = context.applicationContext.backupStore
    private val folder = stringPreferencesKey("folder")
    private val folderName = stringPreferencesKey("folderName")
    private val automatic = booleanPreferencesKey("automatic")
    private val keepDays = intPreferencesKey("keepDays")
    private val lastSuccess = longPreferencesKey("lastSuccess")
    private val lastSuccessAutomatic = booleanPreferencesKey("lastSuccessAutomatic")
    private val lastAutomatic = longPreferencesKey("lastAutomatic")
    private val lastFailure = longPreferencesKey("lastFailure")
    private val lastFailureReason = stringPreferencesKey("lastFailureReason")

    override val state: Flow<BackupState> = store.data.map(::read)

    override suspend fun update(change: (BackupState) -> BackupState) {
        store.edit { prefs -> write(prefs, change(read(prefs))) }
    }

    private fun read(prefs: Preferences) = BackupState(
        folder = prefs[folder],
        folderName = prefs[folderName],
        automatic = prefs[automatic] ?: true,
        keepDays = prefs[keepDays]?.takeIf { it in Backups.RETENTION_DAYS } ?: Backups.DEFAULT_RETENTION_DAYS,
        lastSuccess = prefs[lastSuccess],
        lastSuccessAutomatic = prefs[lastSuccessAutomatic] ?: false,
        lastAutomatic = prefs[lastAutomatic],
        lastFailure = prefs[lastFailure],
        lastFailureReason = BackupFailure.entries.firstOrNull { it.name == prefs[lastFailureReason] },
    )

    private fun write(prefs: MutablePreferences, state: BackupState) {
        prefs.put(folder, state.folder)
        prefs.put(folderName, state.folderName)
        prefs[automatic] = state.automatic
        prefs[keepDays] = state.keepDays
        prefs.put(lastSuccess, state.lastSuccess)
        prefs[lastSuccessAutomatic] = state.lastSuccessAutomatic
        prefs.put(lastAutomatic, state.lastAutomatic)
        prefs.put(lastFailure, state.lastFailure)
        prefs.put(lastFailureReason, state.lastFailureReason?.name)
    }

    private fun <T> MutablePreferences.put(key: Preferences.Key<T>, value: T?) {
        if (value == null) remove(key) else set(key, value)
    }
}
