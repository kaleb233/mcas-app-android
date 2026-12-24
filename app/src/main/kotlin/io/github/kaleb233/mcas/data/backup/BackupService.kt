package io.github.kaleb233.mcas.data.backup

import io.github.kaleb233.mcas.client.LocalReason
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.data.BackupCheck
import io.github.kaleb233.mcas.data.LocalConnection
import io.github.kaleb233.mcas.data.Session
import io.github.kaleb233.mcas.data.SessionState
import io.github.kaleb233.mcas.local.Backups
import io.github.kaleb233.mcas.local.LocalStoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Backups of the data on this phone (ADR 0021): plain SQLite files without a password. By hand into a file the person
 * creates anywhere; daily into a folder they chose once, where automatic backups past the chosen period are deleted
 * (the newest three always stay; backups by hand and other files are never touched). A backup counts only after it
 * was read back unchanged. Runs one at a time; the files' work is off the main thread.
 */
class BackupService(
    private val session: Session,
    private val store: BackupStore,
    private val documents: Documents,
    private val scheduler: BackupScheduler,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    val state: Flow<BackupState> = store.state

    private val running = Mutex()

    /** The name the system's dialog suggests for a backup by hand. */
    fun manualName(): String = Backups.fileName(localNow(), automatic = false)

    /** The name suggested for a copy of a database that cannot be opened. */
    fun damagedName(): String = "mcas-damaged-" + Backups.fileName(localNow(), automatic = false).removePrefix("mcas-")

    /** A backup by hand into [document], a new file the person created. Null when it is saved and read back unchanged. */
    suspend fun saveTo(document: String): BackupFailure? = running.withLock {
        val now = clock()
        val failure = try {
            // Null when the data is not on this phone: nothing to save.
            session.withBackupCopy { copy -> withContext(io) { writeChecked(document, copy, hashOf(copy)) } }
                .let { written -> if (written == null) BackupFailure.WriteFailed else null }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            reasonOf(e)
        }
        if (failure != null) {
            // Never leave a half-written backup behind that looks like a good one.
            withContext(NonCancellable + io) { documents.delete(document) }
            return@withLock failure
        }
        store.update { it.copy(lastSuccess = now, lastSuccessAutomatic = false) }
        null
    }

    /**
     * The daily backup into the chosen folder. Skipped in client mode, without a folder, while paused, and while the
     * last automatic backup is younger than 20 hours – unless [force] (right after choosing a folder).
     * Writes `<name>.partial`, reads it back, renames it; then deletes automatic backups past the period. Records the
     * outcome for the status in "More" and the warning on Today.
     */
    suspend fun runAutomatic(force: Boolean = false) {
        running.withLock {
            // The job may start the app's process: wait until the session knows its mode.
            session.state.first { it != SessionState.Loading }
            if (session.connection !is LocalConnection) return
            val settings = store.state.first()
            val folder = settings.folder ?: return
            if (!settings.automatic) return
            val now = clock()
            if (!force && settings.lastAutomatic?.let { now - it < MIN_INTERVAL_MS } == true) return
            val failure = try {
                session.withBackupCopy { copy -> withContext(io) { writeInto(documents.folder(folder), copy, now, settings.keepDays) } } ?: return
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                reasonOf(e)
            }
            // The data was deleted meanwhile (the settings are reset): nothing to record.
            if (session.connection !is LocalConnection) return
            store.update {
                if (failure == null) {
                    it.copy(lastSuccess = now, lastSuccessAutomatic = true, lastAutomatic = now)
                } else {
                    it.copy(lastFailure = now, lastFailureReason = failure)
                }
            }
        }
    }

    /**
     * The folder the person chose for daily backups: its permission is kept across restarts, the daily job set up and
     * one backup made at once. Choosing the same folder again restores a lost permission.
     */
    suspend fun useFolder(folder: String): BackupFailure? {
        val name = try {
            withContext(io) {
                documents.keep(folder)
                documents.folder(folder).displayName()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return BackupFailure.FolderUnavailable
        }
        val before = store.state.first().folder
        store.update { it.copy(folder = folder, folderName = name, automatic = true, lastFailure = null, lastFailureReason = null) }
        if (before != null && before != folder) withContext(io) { documents.release(before) }
        scheduler.schedule()
        scheduler.runNow()
        return null
    }

    /** Pauses or resumes daily backups (the folder stays chosen). */
    suspend fun setAutomatic(on: Boolean) {
        store.update { it.copy(automatic = on) }
        // A new daily job runs its first backup soon; the 20-hour rule skips it after a recent one.
        if (on && store.state.first().folder != null) scheduler.schedule() else scheduler.cancel()
    }

    suspend fun setKeepDays(days: Int) {
        require(days in Backups.RETENTION_DAYS) { "keep $days days" }
        store.update { it.copy(keepDays = days) }
    }

    /** Makes sure the daily job exists (after an app update or a force stop) – only with data on this phone and a folder. */
    suspend fun ensureScheduled() {
        if (session.connection is LocalConnection && store.state.first().scheduled) scheduler.schedule()
    }

    /** Checks a backup the person chose; see [Session.checkBackup]. */
    suspend fun check(document: String): BackupCheck {
        val input = try {
            withContext(io) { documents.input(document) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return BackupCheck.Failed(Problem.Local(LocalReason.Failed, e.message))
        }
        return session.checkBackup(input)
    }

    /** Copies a database that cannot be opened into [document] as it is (to keep it or get help). */
    suspend fun saveDatabaseFile(document: String): Problem.Local? {
        val problem = try {
            session.copyDatabaseFile(withContext(io) { documents.output(document) })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Problem.Local(LocalReason.Failed, e.message)
        }
        if (problem != null) withContext(NonCancellable + io) { documents.delete(document) }
        return problem
    }

    /**
     * Deletes the data on this phone and forgets the backup settings: back to the setup, or with sync to working
     * online ([Session.onlineOnly]). Backups in the folder and elsewhere stay. Waits for a backup that is running.
     */
    suspend fun leave(delete: suspend () -> Problem.Local? = session::deleteLocal): Problem.Local? = running.withLock {
        delete()?.let { return@withLock it }
        scheduler.cancel()
        val folder = store.state.first().folder
        store.update { BackupState() }
        if (folder != null) withContext(io) { documents.release(folder) }
        null
    }

    private fun writeInto(folder: BackupFolder, copy: File, now: Long, keepDays: Int) {
        val time = LocalDateTime.ofInstant(Instant.ofEpochMilli(now), zone())
        val name = Backups.fileName(time, automatic = true)
        val files = folder.files()
        // This minute's backup exists already.
        if (name in files) return
        // Left over from a run that was stopped while writing (only the app's own names).
        for ((file, document) in files) {
            if (file.endsWith(PARTIAL) && Backups.parse(file.removeSuffix(PARTIAL))?.automatic == true) documents.delete(document)
        }
        val hash = hashOf(copy)
        val partial = folder.create(name + PARTIAL)
        try {
            writeChecked(partial, copy, hash)
        } catch (t: Throwable) {
            documents.delete(partial)
            throw t
        }
        if (folder.rename(partial, name) == null) {
            // A folder that cannot rename: the backup is written under its name and read back once more.
            val final = folder.create(name)
            try {
                writeChecked(final, copy, hash)
            } catch (t: Throwable) {
                documents.delete(final)
                throw t
            }
            documents.delete(partial)
        }
        // Only after a successful run; a file that cannot be deleted stays for the next one.
        for (old in Backups.toDelete(files.keys + name, time, keepDays)) files[old]?.let(documents::delete)
    }

    /** Writes [copy] into [document] and reads it back: a backup counts only when its bytes arrived unchanged. */
    private fun writeChecked(document: String, copy: File, hash: String) {
        documents.output(document).use { output -> copy.inputStream().use { it.copyTo(output) } }
        if (Backups.sha256(documents.input(document)) != hash) throw IOException("the backup differs from the data")
    }

    private fun hashOf(file: File): String = Backups.sha256(file.inputStream())

    private fun localNow(): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(clock()), zone())

    private fun reasonOf(error: Exception): BackupFailure = when {
        error is LocalStoreException -> if (error.problem.reason == LocalReason.StorageFull) BackupFailure.StorageFull else BackupFailure.WriteFailed
        storageFull(error) -> BackupFailure.StorageFull
        error is SecurityException || error is FileNotFoundException || error is IllegalArgumentException -> BackupFailure.FolderUnavailable
        else -> BackupFailure.WriteFailed
    }

    /** ENOSPC, on the phone or where the folder's files are cached. */
    private fun storageFull(error: Throwable): Boolean = generateSequence(error) { it.cause }.take(8).any {
        it is IOException && it.message.orEmpty().let { m -> "ENOSPC" in m || "No space left" in m }
    }

    companion object {
        /** The daily job skips while the last automatic backup is younger than this. */
        const val MIN_INTERVAL_MS = 20 * 60 * 60 * 1000L
        const val PARTIAL = ".partial"
    }
}
