package io.github.kaleb233.mcas.local

import androidx.sqlite.SQLiteDriver
import com.mcas.core.store.Migrations
import com.mcas.core.store.RowStore
import com.mcas.core.store.Seeds
import com.mcas.core.store.Sql
import com.mcas.core.store.query
import com.mcas.core.sync.PhoneSync
import io.github.kaleb233.mcas.client.LocalReason
import io.github.kaleb233.mcas.client.Problem
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap

/**
 * The files of the phone's own database in [dir] (ADR 0021): the app keeps its data on this phone if `mcas.db`
 * exists, and in step with a server if that database says so ([isSynced], ADR 0022). A new database is built or loaded
 * in `tmp/` and renamed into place, so a half-made one never counts; the state before the last restore stays in
 * `pre-restore.db`. Nothing here deletes data without the person asking for it. Every failure is a
 * [LocalStoreException] saying why.
 */
class LocalStore(
    val dir: File,
    private val driver: SQLiteDriver,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    val file: File get() = File(dir, DATABASE)

    /** The state before the last restore, before the server's data was loaded again or before the sync began, if there was one. */
    val previous: File get() = File(dir, PREVIOUS)

    private val tmp: File get() = File(dir, "tmp")

    /** A database that did not open and would have taken the place of an intact [previous]. */
    private val damaged: File get() = File(dir, "damaged.db")

    /** Copies for backups while they are written elsewhere; apart from `tmp/`, which a restore cleans up. */
    private val copies: File get() = File(dir, "copies")

    /** Those of [copies] that somebody still reads: the mode may change while a backup is on its way to a slow place. */
    private val inUse: MutableSet<String> = ConcurrentHashMap.newKeySet()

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

    /**
     * Whether the data of [db] is synced with a server. That stands in the database, so a lost pairing does not
     * quietly turn the phone into one that keeps its data to itself.
     */
    fun isSynced(db: LocalDatabase): Boolean = failing { notes(db).isActive() }

    /** Starts or ends the sync of [db]; what it knows of the server stays, so it can go on there later. */
    fun setSynced(db: LocalDatabase, synced: Boolean) = failing { notes(db).setActive(synced) }

    /**
     * The data of [db] is joined with a server's from now on (ADR 0022); the state before is kept as in [restore]. The
     * sync itself does the rest. With [anew], what the phone knows of a server no longer counts: this one has other data.
     */
    fun startSync(db: LocalDatabase, anew: Boolean) = failing {
        keep(db)
        val notes = notes(db)
        if (anew) notes.startOver()
        // Last: until then, the phone keeps its data to itself, and the person can start again.
        notes.setActive(true)
    }

    private fun notes(db: LocalDatabase) = PhoneSync(db.forSync, RowStore(clock)) { }

    /** A new database with the built-in rows, where there was none. */
    fun create(): LocalDatabase {
        check(!exists()) { "a database exists" }
        failing {
            val building = File(tmp, "new.db")
            try {
                tmp.mkdirs()
                discard(building)
                build(building, synced = false)
                moveIntoPlace(building)
            } catch (t: Throwable) {
                discard(building)
                throw t
            }
        }
        return open()
    }

    /**
     * A new database for a server's data. It stays in `tmp/`, apart from the current one, until everything is loaded
     * and it takes its place with [adopt] or [replace].
     */
    fun newForSync(): LocalDatabase = failing {
        tmp.mkdirs()
        val target = File(tmp, LOADING)
        discard(target)
        try {
            build(target, synced = true)
            LocalDatabase(driver, target).also { it.connect() }
        } catch (t: Throwable) {
            discard(target)
            throw t
        }
    }

    /** Throws a database of [newForSync] away. */
    fun discard(loading: LocalDatabase) {
        require(loading.file.name == LOADING) { "not a database being loaded" }
        loading.close()
        discard(loading.file)
    }

    /** Starts with the database [loaded] from the server. One that is there but does not open stays on the phone ([putAside]). */
    fun adopt(loaded: LocalDatabase): LocalDatabase {
        loaded.close()
        return startWith(loaded.file)
    }

    /** Replaces the data of [db] with what was [loaded] from the server; the current state is kept as in [restore]. */
    fun replace(db: LocalDatabase, loaded: LocalDatabase) {
        loaded.close()
        replaceWith(db, loaded.file)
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
                    // Restoring is for a phone on its own: a backup made while syncing starts without the server, too.
                    build(copy, synced = false)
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

    /** Starts with [prepared]: when setting up, or in place of a database that cannot be opened. That one stays on the phone ([putAside]). */
    fun openFrom(prepared: Prepared): LocalDatabase = startWith(prepared.file)

    private fun startWith(source: File): LocalDatabase {
        failing {
            if (!source.isFile) throw IOException("${source.name} is gone")
            if (exists()) putAside()
            moveIntoPlace(source)
        }
        return open()
    }

    /**
     * Makes room for another database. The one that is there stays on the phone as the previous state (with its journal), so
     * nothing is deleted without asking. Only if nobody can read it, but the previous state is intact, that one stays: it may
     * be all there is of what the person entered before the sync began.
     */
    private fun putAside() {
        // In doubt for the state from before: a read that fails once must not cost it. Too little space says nothing about either.
        val keep = isUsable(previous) { true } && !isUsable(file) { it == LocalReason.StorageFull }
        val target = if (keep) damaged else previous
        discard(target)
        rename(file, target)
        journal(file).takeIf { it.exists() }?.let { rename(it, journal(target)) }
    }

    /** Whether [file] can be read, if not by this version of the app, then by a newer one; [inDoubt] decides if looking at it fails. */
    private fun isUsable(file: File, inDoubt: (LocalReason) -> Boolean): Boolean = file.isFile && try {
        (Backups.check(driver, file) as? BackupVerdict.Refused)?.reason.let { it == null || it == Refusal.NewerApp }
    } catch (e: Exception) {
        inDoubt(LocalErrors.problemOf(e).reason)
    }

    /**
     * Replaces the data of [db] with [prepared]. The current state is kept as `pre-restore.db` first (replacing the
     * one kept before), then the file is swapped while no statement runs; [db] stays usable either way.
     */
    fun restore(db: LocalDatabase, prepared: Prepared) = replaceWith(db, prepared.file)

    private fun replaceWith(db: LocalDatabase, source: File) = failing {
        if (!source.isFile) throw IOException("${source.name} is gone")
        keep(db)
        db.reopenAfter { moveIntoPlace(source) }
    }

    /** Keeps the state of [db] as the previous one, in place of the one kept before. */
    private fun keep(db: LocalDatabase) {
        val copy = File(tmp, "pre-restore.db")
        tmp.mkdirs()
        discard(copy)
        db.copyTo(copy)
        becomePrevious(copy)
    }

    /** [source] is the previous state from now on. A journal left from the one before would be applied to it. */
    private fun becomePrevious(source: File) {
        journal(previous).delete()
        rename(source, previous)
    }

    /**
     * Brings back the state before the last restore. The state it replaces becomes the new `pre-restore.db`, so this
     * loses nothing and can be undone the same way. Between the swap and the last rename the replaced state exists only
     * in `tmp/`; [recover] finishes the step if the app stopped there. A previous state that does not open (it was
     * damaged) is refused and stays.
     */
    fun undoRestore(db: LocalDatabase) = failing {
        if (!previous.isFile) throw IOException("nothing to bring back")
        (Backups.check(driver, previous) as? BackupVerdict.Refused)?.let { refused ->
            val reason = if (refused.reason == Refusal.NewerApp) LocalReason.NewerApp else LocalReason.Damaged
            throw LocalStoreException(Problem.Local(reason, "previous state: ${refused.reason}"))
        }
        // It may be older than the app's last update, and from before the sync began or ended.
        build(previous, synced = isSynced(db))
        val replaced = File(tmp, REPLACED)
        tmp.mkdirs()
        discard(replaced)
        db.copyTo(replaced)
        db.reopenAfter { moveIntoPlace(previous) }
        becomePrevious(replaced)
    }

    /** Whether the previous state is that of a phone that kept its data to itself, not one that was in step with a server. */
    fun previousIsAlone(): Boolean = previous.isFile && try {
        LocalDatabase(driver, previous).use { db ->
            db.connect()
            !notes(db).isActive()
        }
    } catch (_: Exception) {
        // Damaged, or from before the app could sync: bringing it back says what is wrong with it.
        false
    }

    /**
     * A consistent copy of [db] for a backup (`VACUUM INTO`): a plain SQLite file in `copies/`, never the database
     * itself. The caller removes it with [discardCopy] once it is written; [open] and [delete] clean up what is left.
     */
    fun backupCopy(db: LocalDatabase): File = failing {
        copies.mkdirs()
        val copy = File.createTempFile("backup-", ".db", copies)
        inUse += copy.name
        // VACUUM INTO refuses a file that exists; the name stays this caller's own.
        copy.delete()
        try {
            db.copyTo(copy)
            copy
        } catch (t: Throwable) {
            discardCopy(copy)
            throw t
        }
    }

    fun discardCopy(copy: File) {
        require(copy.parentFile == copies) { "not a backup copy" }
        discard(copy)
        inUse -= copy.name
    }

    /** Removes standalone mode's files from this phone; backups elsewhere stay. Its database must be closed. */
    fun delete() = failing {
        tmp.deleteRecursively()
        copies.deleteRecursively()
        discard(previous)
        discard(damaged)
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
        if (replaced.isFile && !previous.exists() && !journal(replaced).exists()) becomePrevious(replaced)
        tmp.deleteRecursively()
        // Copies of a backup the app did not finish; one that is being written has begun before the mode changed.
        copies.listFiles()?.filter { it.name.removeSuffix("-journal") !in inUse }?.forEach { it.delete() }
    }

    /**
     * Brings [target] (new or a checked copy) to the current schema, adds the built-in rows and notes whether it is
     * synced; closes it again. One that is not knows no server: it holds what the person wanted back, and going on from what
     * was in step back then would undo it without a word.
     */
    private fun build(target: File, synced: Boolean) {
        val db = LocalDatabase(driver, target)
        try {
            db.connect()
            db.withConnection { sql: Sql -> Migrations.migrate(sql) }
            db.write { sql -> Seeds.ensure(sql, RowStore(clock)) }
            notes(db).run {
                setActive(synced)
                if (!synced) forget()
            }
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
        private const val LOADING = "loading.db"
    }
}
