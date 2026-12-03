package io.github.kaleb233.mcas.local

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import com.mcas.core.store.Cursor
import com.mcas.core.store.Sql

/**
 * core's [Sql] over a connection of androidx.sqlite: the bundled SQLite on the phone, its JVM build in tests. It reads
 * like the server's JDBC: columns count from 1, labels match ignoring case, number getters give 0 for NULL.
 *
 * Only the driver interfaces are used. They are the same classes on Android and on the JVM; androidx.sqlite's
 * exception and helper functions are not, so this module never names them (see [LocalErrors]).
 */
internal class SqliteSql(private val connection: SQLiteConnection) : Sql {
    override fun <T> select(sql: String, args: List<Any?>, map: (Cursor) -> T): List<T> =
        connection.prepare(sql).use { statement ->
            statement.bindAll(args)
            val cursor = StatementCursor(statement)
            val rows = ArrayList<T>()
            while (statement.step()) rows += map(cursor)
            rows
        }

    override fun update(sql: String, args: List<Any?>): Int {
        val before = number("SELECT total_changes()")
        connection.prepare(sql).use { statement ->
            statement.bindAll(args)
            while (statement.step()) Unit
        }
        // changes() still holds the count of the last INSERT, UPDATE or DELETE after a statement that changed no row
        // (CREATE, PRAGMA): like JDBC, such a statement reports 0.
        return if (number("SELECT total_changes()") == before) 0 else number("SELECT changes()").toInt()
    }

    private fun number(sql: String): Long = connection.prepare(sql).use { statement ->
        statement.step()
        statement.getLong(0)
    }
}

private fun SQLiteStatement.bindAll(args: List<Any?>) {
    args.forEachIndexed { index, raw ->
        val position = index + 1
        when (val value = Sql.bindable(raw)) {
            null -> bindNull(position)
            is String -> bindText(position, value)
            is Long -> bindLong(position, value)
            is Double -> bindDouble(position, value)
            is ByteArray -> bindBlob(position, value)
            else -> error("not bindable: ${value.javaClass.name}")
        }
    }
}

/** The current row of [statement]; androidx.sqlite counts columns from 0, core from 1. */
private class StatementCursor(private val statement: SQLiteStatement) : Cursor {
    private var lastWasNull = false

    override val columnCount: Int get() = statement.getColumnCount()

    override fun columnLabel(index: Int): String = statement.getColumnName(index - 1)

    override fun indexOf(label: String): Int {
        for (i in 0 until statement.getColumnCount()) {
            if (statement.getColumnName(i).equals(label, ignoreCase = true)) return i + 1
        }
        throw IllegalArgumentException("no column $label")
    }

    private fun isNull(index: Int): Boolean = statement.isNull(index - 1).also { lastWasNull = it }

    override fun getString(index: Int): String? = if (isNull(index)) null else statement.getText(index - 1)

    override fun getLong(index: Int): Long = if (isNull(index)) 0L else statement.getLong(index - 1)

    override fun getInt(index: Int): Int = if (isNull(index)) 0 else statement.getLong(index - 1).toInt()

    override fun getDouble(index: Int): Double = if (isNull(index)) 0.0 else statement.getDouble(index - 1)

    override fun getBytes(index: Int): ByteArray? = if (isNull(index)) null else statement.getBlob(index - 1)

    override fun wasNull(): Boolean = lastWasNull

    override fun value(index: Int): Any? {
        val column = index - 1
        val value: Any? = when (statement.getColumnType(column)) {
            TYPE_INTEGER -> statement.getLong(column)
            TYPE_FLOAT -> statement.getDouble(column)
            TYPE_TEXT -> statement.getText(column)
            TYPE_BLOB -> statement.getBlob(column)
            else -> null
        }
        lastWasNull = value == null
        return value
    }

    private companion object {
        // SQLite's storage classes (sqlite3_column_type), as androidx.sqlite reports them.
        const val TYPE_INTEGER = 1
        const val TYPE_FLOAT = 2
        const val TYPE_TEXT = 3
        const val TYPE_BLOB = 4
    }
}
