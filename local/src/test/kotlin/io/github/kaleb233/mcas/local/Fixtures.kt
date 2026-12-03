package io.github.kaleb233.mcas.local

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.mcas.core.Ids
import com.mcas.core.api.DrinkInput
import com.mcas.core.store.Sql
import com.mcas.core.store.queryOne
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

/** The bundled SQLite in its JVM build: the same library and version the app ships for Android. */
val driver = BundledSQLiteDriver()

val berlin: ZoneId = ZoneId.of("Europe/Berlin")

/** A database migrated to the latest schema without any rows (core's contract starts from that). */
fun bareDatabase(file: File): LocalDatabase = LocalDatabase(driver, file).apply {
    connect()
    withConnection { com.mcas.core.store.Migrations.migrate(it) }
}

/** Runs [block] on a raw connection to [file], outside of everything the app does when it opens a database. */
fun <T> raw(file: File, block: (Sql) -> T): T = driver.open(file.path).use { block(SqliteSql(it)) }

fun drink(day: String, volume: Int = 250, comment: String? = null, createdAt: Long? = null) = DrinkInput(
    date = day,
    timestamp = LocalDate.parse(day).atTime(9, 30).atZone(berlin).toInstant().toEpochMilli(),
    volumeMl = volume,
    comment = comment,
    id = Ids.newId(),
    createdAt = createdAt,
)

fun Sql.count(sql: String, vararg args: Any?): Int = queryOne(sql, *args) { it.getInt(1) } ?: 0
