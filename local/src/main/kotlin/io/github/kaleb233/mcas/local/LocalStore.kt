package io.github.kaleb233.mcas.local

import androidx.sqlite.SQLiteDriver
import com.mcas.core.store.Migrations
import com.mcas.core.store.RowStore
import com.mcas.core.store.Seeds
import com.mcas.core.store.Sql
import com.mcas.core.store.query
import io.github.kaleb233.mcas.client.LocalReason
import io.github.kaleb233.mcas.client.Problem
import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * Standalone mode's files in [dir] (ADR 0021). Standalone mode means: `mcas.db` exists. A new database is built in
 * `tmp/` and renamed into place, so a half-made one never counts; the state before the last restore stays in
 * `pre-restore.db`. Nothing here deletes data without the person asking for it. Every failure is a
 * [LocalStoreException] saying why.
 */
class LocalStore(
    val dir: File,
    private val driver: SQLiteDriver,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    val file: File get() = File(dir, DATABASE)

    /** The state before the last restore, if there was one. */
    val previous: File get() = File(dir, PREVIOUS)

    private val tmp: File get() = File(dir, "tmp")

    /** Copies for backups while they are written elsewhere; apart from `tmp/`, which a restore cleans up. */
    private val copies: File get() = File(dir, "copies")

    fun exists(): Boolean = file.isFile

    /** Whether the bundled SQLite runs on this phone (its native library loads). */
    fun available(): Boolean = try {
        driver.open(":memory:").use { connection -> SqliteSql(connection).query("SELECT sqlite_version()") { it.getString(1) } }
        true
    } catch (t: Throwable) {
        // UnsatisfiedLinkError for a processor the app has no library for.
        if (t is VirtualMachineError) throw t
        false
    }

    /**
     * Opens the database: checks that it is this app's and not damaged, brings an older one to the current schema and
     * adds built-in rows that are missing. Never deletes or repairs anything.
     */
    fun open(): LocalDatabase = failing {
        recover()
        if (!exists()) throw LocalStoreException(Problem.Local(LocalReason.Failed, "no database"))
        val db = LocalDatabase(driver, file)
        try {
            db.connect()
            db.withConnection { sql ->
                val version = Migrations.check(sql)
                // Only ever renamed into place after it was built, so an empty file means it was lost or overwritten.
                if (version == 0) throw LocalStoreException(Problem.Local(LocalReason.Damaged, "empty database"))
                val check = sql.query("PRAGMA quick_check") { it.getString(1) }
                if (check != listOf("ok")) throw LocalStoreException(Problem.Local(LocalReason.Damaged, check.take(3).joinToString()))
                if (version < Migrations.LATEST) Migrations.migrate(sql)
            }
            db.write { sql -> Seeds.ensure(sql, RowStore(clock, db)) }
            db
        } catch (t: Throwable) {
            runCatching { db.close() }
            throw t
        }
    }

    /** A new database with the built-in rows, where there was none. */
    fun create(): LocalDatabase {
        check(!exists()) { "a database exists" }
        failing {
            val building = File(tmp, "new.db")
            try {
                tmp.mkdirs()
                discard(building)
                build(building)
                moveIntoPlace(building)
            } catch (t: Throwable) {
                discard(building)
                throw t
            }
        }
        return open()
    }

    /** A backup waiting in `tmp/` for [restore] or [openFrom]: checked and already on the current schema. */
    class Prepared internal constructor(internal val file: File, val version: Int, val summary: BackupSummary)

    /** Either the [Prepared] backup or why it was refused. */
    sealed interface RestoreCheck {
        data class Ready(val prepared: Prepared) : RestoreCheck

        data class Refused(val reason: Refusal) : RestoreCheck
    }

    /**
     * Copies [source] privately and checks it ([Backups.check]). A usable copy is brought to the current schema and
     * waits for [restore] or [openFrom] (or [discard]); nothing else changes. Each check has its own copy, so an older
     * [Prepared] never stands for another file. Lack of space or a failing storage is an exception, a file that cannot
     * be used is [RestoreCheck.Refused].
     */
    fun prepareRestore(source: InputStream): RestoreCheck = failing {
        tmp.mkdirs()
        val copy = File.createTempFile("restore-", ".db", tmp)
        try {
            source.use { input -> copy.outputStream().use { input.copyTo(it) } }
            when (val verdict = Backups.check(driver, copy)) {
                is BackupVerdict.Refused -> {
                    discard(copy)
                    RestoreCheck.Refused(verdict.reason)
                }
                is BackupVerdict.Usable -> {
                    build(copy)
                    RestoreCheck.Ready(Prepared(copy, verdict.version, verdict.summary))
                }
            }
        } catch (t: Throwable) {
            discard(copy)
            throw t
        }
    }

    /** Removes a checked backup that will not be used. */
    fun discard(prepared: Prepared) = discard(prepared.file)

    /**
     * Starts with [prepared]: when setting up, or in place of a database that cannot be opened. That one stays on the
     * phone as the previous state (with its journal), so even a damaged file is never deleted without asking.
     */
    fun openFrom(prepared: Prepared): LocalDatabase {
        failing {
            if (!prepared.file.isFile) throw IOException("the checked backup is gone")
            if (exists()) {
                discard(previous)
                rename(file, previous)
                journal(file).takeIf { it.exists() }?.let { rename(it, journal(previous)) }
            }
            moveIntoPlace(prepared.file)
        }
        return open()
    }

    /**
     * Replaces the data of [db] with [prepared]. The current state is kept as `pre-restore.db` first (replacing the
     * one kept before), then the file is swapped while no statement runs; [db] stays usable either way.
     */
    fun restore(db: LocalDatabase, prepared: Prepared) = failing {
        if (!prepared.file.isFile) throw IOException("the checked backup is gone")
        val copy = File(tmp, "pre-restore.db")
        tmp.mkdirs()
        discard(copy)
        db.copyTo(copy)
        rename(copy, previous)
        db.reopenAfter { moveIntoPlace(prepared.file) }
    }

    /**
     * Brings back the state before the last restore. The state it replaces becomes the new `pre-restore.db`, so this
     * loses nothing and can be undone the same way. Between the swap and the last rename the replaced state exists only
     * in `tmp/`; [recover] finishes the step if the app stopped there.
     */
    fun undoRestore(db: LocalDatabase) = failing {
        if (!previous.isFile) throw IOException("nothing to bring back")
        val replaced = File(tmp, REPLACED)
        tmp.mkdirs()
        discard(replaced)
        db.copyTo(replaced)
        db.reopenAfter { moveIntoPlace(previous) }
        rename(replaced, previous)
    }

    /**
     * A consistent copy of [db] for a backup (`VACUUM INTO`): a plain SQLite file in `copies/`, never the database
     * itself. The caller removes it with [discardCopy] once it is written; [open] and [delete] clean up what is left.
     */
    fun backupCopy(db: LocalDatabase): File = failing {
        copies.mkdirs()
        val copy = File.createTempFile("backup-", ".db", copies)
        // VACUUM INTO refuses a file that exists; the name stays this caller's own.
        copy.delete()
        try {
            db.copyTo(copy)
            copy
        } catch (t: Throwable) {
            discard(copy)
            throw t
        }
    }

    fun discardCopy(copy: File) {
        require(copy.parentFile == copies) { "not a backup copy" }
        discard(copy)
    }

    /** Removes standalone mode's files from this phone; backups elsewhere stay. Its database must be closed. */
    fun delete() = failing {
        tmp.deleteRecursively()
        copies.deleteRecursively()
        discard(previous)
        // The database last: until it is gone, the app still counts as set up.
        journal(file).delete()
        if (file.exists() && !file.delete()) throw IOException("cannot delete ${file.name}")
    }

    /**
     * Cleans up after a restore or setup the app did not finish (it was stopped). Everything in `tmp/` is a copy of
     * something that still exists – except the state replaced by [undoRestore] when the app stopped before its last
     * step; that one becomes `pre-restore.db` as intended.
     */
    private fun recover() {
        val replaced = File(tmp, REPLACED)
        if (replaced.isFile && !previous.exists() && !journal(replaced).exists()) rename(replaced, previous)
        tmp.deleteRecursively()
        // Copies of a backup the app did not finish (only open() calls this, before any backup can run).
        copies.deleteRecursively()
    }

    /** Brings [target] (new or a checked copy) to the current schema and adds the built-in rows; closes it again. */
    private fun build(target: File) {
        val db = LocalDatabase(driver, target)
        try {
            db.connect()
            db.withConnection { sql: Sql -> Migrations.migrate(sql) }
            db.write { sql -> Seeds.ensure(sql, RowStore(clock)) }
        } finally {
            db.close()
        }
    }

    /** Puts [source] in the place of the database (atomically: rename replaces the old file). */
    private fun moveIntoPlace(source: File) {
        // A journal left next to the database would be applied to the new file.
        if (journal(file).exists()) throw IOException("the database has an unfinished transaction")
        dir.mkdirs()
        rename(source, file)
    }

    private fun rename(from: File, to: File) {
        if (!from.renameTo(to)) throw IOException("cannot move ${from.name} to ${to.name}")
    }

    private fun discard(file: File) {
        file.delete()
        journal(file).delete()
    }

    private fun journal(file: File) = File(file.path + "-journal")

    /**
     * Runs [block]; any other failure becomes a [LocalStoreException] with what it means for the person – also a
     * native SQLite library that does not load on this phone.
     */
    private inline fun <T> failing(block: () -> T): T = try {
        block()
    } catch (e: LocalStoreException) {
        throw e
    } catch (e: Exception) {
        throw LocalStoreException(LocalErrors.problemOf(e), e)
    } catch (e: LinkageError) {
        throw LocalStoreException(Problem.Local(LocalReason.Failed, "SQLite not available: ${e.message}"), e)
    }

    companion object {
        const val DATABASE = "mcas.db"
        const val PREVIOUS = "pre-restore.db"
        private const val REPLACED = "replaced.db"
    }
}
