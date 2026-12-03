package io.github.kaleb233.mcas.local

import androidx.sqlite.SQLiteDriver
import com.mcas.core.store.Migrations
import com.mcas.core.store.Sql
import com.mcas.core.store.Tables
import com.mcas.core.store.exec
import com.mcas.core.store.longOrNull
import com.mcas.core.store.query
import com.mcas.core.store.queryOne
import io.github.kaleb233.mcas.client.LocalReason
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.time.LocalDateTime

/** A backup's file name: when it was made (phone time) and whether by hand or by the daily job. */
data class BackupName(val time: LocalDateTime, val automatic: Boolean)

/** What a backup holds, shown before it replaces anything. */
data class BackupSummary(
    /** Journal rows that are not deleted. */
    val entries: Int,
    /** The newest day with an entry (ISO date), if any. */
    val newestDay: String?,
    /** When the data last changed (epoch ms), if ever. */
    val lastChange: Long?,
)

/** The outcome of [Backups.check]. */
sealed interface BackupVerdict {
    data class Usable(val version: Int, val summary: BackupSummary) : BackupVerdict

    data class Refused(val reason: Refusal) : BackupVerdict
}

enum class Refusal {
    /** Not an SQLite file of this app: another file, an empty one, a server database. */
    NotABackup,

    /** Written by a newer version of the app. */
    NewerApp,

    /** The file is damaged (cut off, overwritten). */
    Damaged,

    /** Rows refer to rows that are missing. */
    BrokenReferences,

    /** Tables, indexes or triggers differ from what this app creates: changed by another program. */
    UnknownSchema,
}

/**
 * Backups of standalone mode (ADR 0021): a plain SQLite file made with `VACUUM INTO`, named
 * `mcas-YYYY-MM-DD-HHMM-manual.db` or `…-auto.db`. A chosen file is only used after [check].
 */
object Backups {
    private val NAME = Regex("""mcas-(\d{4})-(\d{2})-(\d{2})-(\d{2})(\d{2})-(manual|auto)\.db""")
    private val MAGIC = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)

    /** The tables whose rows count as entries in a summary. */
    private val JOURNAL = listOf(
        Tables.drinkEntries, Tables.mealEntries, Tables.medicationEntries, Tables.dayTags, Tables.nightEntries,
        Tables.symptomEntries, Tables.episodes, Tables.vitalEntries, Tables.dailyLogs,
    )

    /** How long automatic backups are kept (days); the person picks one. */
    val RETENTION_DAYS = listOf(7, 14, 30)
    const val DEFAULT_RETENTION_DAYS = 14

    /** The newest automatic backups always stay, however old. */
    const val KEEP_NEWEST = 3

    fun fileName(time: LocalDateTime, automatic: Boolean): String =
        "mcas-%04d-%02d-%02d-%02d%02d-%s.db".format(
            java.util.Locale.ROOT, time.year, time.monthValue, time.dayOfMonth, time.hour, time.minute, if (automatic) "auto" else "manual",
        )

    fun parse(name: String): BackupName? {
        val match = NAME.matchEntire(name) ?: return null
        val (year, month, day, hour, minute, kind) = match.destructured
        val time = runCatching { LocalDateTime.of(year.toInt(), month.toInt(), day.toInt(), hour.toInt(), minute.toInt()) }.getOrNull()
            ?: return null
        return BackupName(time, automatic = kind == "auto")
    }

    /**
     * The automatic backups among [names] to delete after a successful run: older than [keepDays] days, except the
     * [keepNewest] newest. Backups made by hand and files of other names are never chosen.
     */
    fun toDelete(names: Collection<String>, now: LocalDateTime, keepDays: Int, keepNewest: Int = KEEP_NEWEST): List<String> {
        val limit = now.minusDays(keepDays.toLong())
        return names.mapNotNull { name -> parse(name)?.takeIf { it.automatic }?.let { name to it.time } }
            .sortedByDescending { it.second }
            .drop(keepNewest)
            .filter { it.second.isBefore(limit) }
            .map { it.first }
    }

    /** SHA-256 of everything [input] holds, as lower-case hex. */
    fun sha256(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        input.use {
            while (true) {
                val read = it.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(java.util.Locale.ROOT, it.toInt() and 0xff) }
    }

    /**
     * Checks [file] before it may replace anything: SQLite header with this app's id, a version this app knows, the
     * file's integrity, its foreign keys, and exactly the schema a new database of that version has (which refuses
     * server databases and files another program changed, e.g. with an extra trigger). Opens [file] read and write –
     * only ever call it on a private copy.
     */
    fun check(driver: SQLiteDriver, file: File): BackupVerdict {
        val header = header(file) ?: return BackupVerdict.Refused(Refusal.NotABackup)
        if (header.applicationId != Migrations.APPLICATION_ID || header.version == 0) return BackupVerdict.Refused(Refusal.NotABackup)
        if (header.version > Migrations.LATEST) return BackupVerdict.Refused(Refusal.NewerApp)
        return try {
            driver.open(file.path).use { connection ->
                val sql = SqliteSql(connection)
                sql.exec("PRAGMA query_only = 1")
                when {
                    sql.query("PRAGMA integrity_check") { it.getString(1) } != listOf("ok") -> BackupVerdict.Refused(Refusal.Damaged)
                    sql.queryOne("PRAGMA foreign_key_check") { it.getString(1) } != null -> BackupVerdict.Refused(Refusal.BrokenReferences)
                    Migrations.version(sql) != header.version -> BackupVerdict.Refused(Refusal.Damaged)
                    schema(sql) != reference(driver, header.version) -> BackupVerdict.Refused(Refusal.UnknownSchema)
                    else -> BackupVerdict.Usable(header.version, summary(sql))
                }
            }
        } catch (e: Exception) {
            // A file SQLite cannot read is damaged; lack of space or a failing storage is not the file's fault.
            val problem = LocalErrors.problemOf(e)
            if (problem.reason == LocalReason.Damaged) BackupVerdict.Refused(Refusal.Damaged) else throw LocalStoreException(problem, e)
        }
    }

    /** What the database behind [sql] holds (of any version: tables it does not have yet count as empty). */
    fun summary(sql: Sql): BackupSummary {
        val present = sql.query("SELECT name FROM sqlite_master WHERE type = 'table'") { it.getString(1) }.toSet()
        var entries = 0
        var newest: String? = null
        for (table in JOURNAL) {
            if (table.name !in present) continue
            entries += sql.queryOne("SELECT COUNT(*) FROM ${table.name} WHERE deleted = 0") { it.getInt(1) } ?: 0
            val day = sql.queryOne("SELECT MAX(date) FROM ${table.name} WHERE deleted = 0") { it.getString(1) }
            if (day != null && (newest == null || day > newest)) newest = day
        }
        val lastChange = sql.queryOne("SELECT MAX(at) FROM change_log") { it.longOrNull(1) }
        return BackupSummary(entries, newest, lastChange)
    }

    private class Header(val version: Int, val applicationId: Int)

    /** user_version and application_id from the 100-byte SQLite header, or null for anything else. */
    private fun header(file: File): Header? {
        val bytes = ByteArray(100)
        var read = 0
        file.inputStream().use { input ->
            while (read < bytes.size) {
                val n = input.read(bytes, read, bytes.size - read)
                if (n < 0) break
                read += n
            }
        }
        if (read < bytes.size || !bytes.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) return null
        return Header(version = bytes.int(60), applicationId = bytes.int(68))
    }

    private fun ByteArray.int(offset: Int): Int =
        (this[offset].toInt() and 0xff shl 24) or (this[offset + 1].toInt() and 0xff shl 16) or
            (this[offset + 2].toInt() and 0xff shl 8) or (this[offset + 3].toInt() and 0xff)

    /** Tables, indexes and triggers with their SQL (whitespace folded, so a newer SQLite's spacing does not matter). */
    internal fun schema(sql: Sql): List<String> =
        sql.query("SELECT type, name, tbl_name, sql FROM sqlite_master ORDER BY type, name") { c ->
            (1..4).joinToString(" | ") { c.getString(it).orEmpty().replace(WHITESPACE, " ").trim() }
        }

    /** The schema of a new database of [version], built in memory. */
    private fun reference(driver: SQLiteDriver, version: Int): List<String> =
        driver.open(":memory:").use { connection ->
            val sql = SqliteSql(connection)
            Migrations.migrate(sql, version)
            schema(sql)
        }

    private val WHITESPACE = Regex("""\s+""")
}
