package io.github.kaleb233.mcas.local

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import com.mcas.core.store.ChangeRecorder
import com.mcas.core.store.Sql
import com.mcas.core.store.SqlDatabase
import com.mcas.core.store.exec
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.io.File
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** One committed write: the [tables] it changed, and whether the sync made it instead of a screen of the app. */
data class Commit(val tables: Set<String>, val bySync: Boolean)

/**
 * The phone's own database (ADR 0021, with sync ADR 0022): one connection, used by one caller at a time. Journal mode
 * DELETE keeps everything in one file that can be copied and swapped; foreign keys are on and every commit is synced.
 * [write] runs its block in a `BEGIN IMMEDIATE` transaction like the server: a failure in the block or at the commit
 * rolls it back. Callers on the main thread switch to an IO dispatcher first ([LocalApi] does).
 */
class LocalDatabase internal constructor(private val driver: SQLiteDriver, val file: File) : SqlDatabase, ChangeRecorder, AutoCloseable {
    private val lock = ReentrantLock()
    private var connection: SQLiteConnection? = null
    private val written = LinkedHashSet<String>()

    private val _committed = MutableSharedFlow<Commit>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Each committed write that changed rows (the catalogue reloads after its own changes, as with the server's events). */
    val committed: SharedFlow<Commit> = _committed.asSharedFlow()

    /** The same database for the sync: its writes are [Commit.bySync]. */
    val forSync: SqlDatabase = object : SqlDatabase {
        override fun <T> read(block: (Sql) -> T): T = this@LocalDatabase.read(block)

        override fun <T> write(block: (Sql) -> T): T = write(bySync = true, block)
    }

    internal fun connect() = lock.withLock {
        check(connection == null) { "already connected" }
        connection = open()
    }

    private fun open(): SQLiteConnection {
        val opened = driver.open(file.path)
        try {
            val sql = SqliteSql(opened)
            sql.exec("PRAGMA journal_mode = DELETE")
            sql.exec("PRAGMA foreign_keys = ON")
            sql.exec("PRAGMA synchronous = FULL")
        } catch (t: Throwable) {
            runCatching { opened.close() }
            throw t
        }
        return opened
    }

    private fun current(): SQLiteConnection = connection ?: throw IllegalStateException("the database is closed")

    override fun <T> read(block: (Sql) -> T): T = lock.withLock { block(SqliteSql(current())) }

    override fun <T> write(block: (Sql) -> T): T = write(bySync = false, block)

    private fun <T> write(bySync: Boolean, block: (Sql) -> T): T = lock.withLock {
        val sql = SqliteSql(current())
        sql.exec("BEGIN IMMEDIATE")
        try {
            val result = block(sql)
            sql.exec("COMMIT")
            val tables = written.toSet()
            written.clear()
            if (tables.isNotEmpty()) _committed.tryEmit(Commit(tables, bySync))
            result
        } catch (t: Throwable) {
            written.clear()
            runCatching { sql.exec("ROLLBACK") }
            throw t
        }
    }

    /** Runs [block], which may use several transactions, without anyone else reading or writing in between. */
    internal fun <T> alone(block: () -> T): T = lock.withLock(block)

    /** Statements outside a transaction, e.g. the schema runner, which starts one per script itself. */
    internal fun <T> withConnection(block: (Sql) -> T): T = lock.withLock { block(SqliteSql(current())) }

    /** Called by core's RowStore for every row it writes, inside [write]. */
    override fun record(table: String, rev: Long, source: String) {
        written += table
    }

    /** A consistent copy of the whole database in [target], which must not exist yet (`VACUUM INTO`). */
    fun copyTo(target: File) = lock.withLock {
        require(!target.exists()) { "$target exists" }
        target.parentFile?.mkdirs()
        SqliteSql(current()).exec("VACUUM INTO ?", target.path)
    }

    /**
     * Closes the connection, runs [change] on the files (no statement runs meanwhile) and opens [file] again – also
     * when [change] fails, so the database stays usable.
     */
    internal fun <T> reopenAfter(change: () -> T): T = lock.withLock {
        current().close()
        connection = null
        try {
            change()
        } finally {
            connection = open()
        }
    }

    override fun close() = lock.withLock {
        connection?.close()
        connection = null
    }
}
