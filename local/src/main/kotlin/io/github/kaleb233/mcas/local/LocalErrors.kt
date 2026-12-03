package io.github.kaleb233.mcas.local

import com.mcas.core.store.SchemaException
import io.github.kaleb233.mcas.client.LocalReason
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import java.io.IOException

/**
 * What a failure of the phone's database means for the person. The bundled SQLite reports errors as exceptions with
 * the message "Error code: <n>, message: …" – a different exception class on Android and on the JVM, so the code is
 * read from the message.
 */
object LocalErrors {
    private val CODE = Regex("""Error code: (\d+)""")

    // Primary result codes of SQLite (the low byte of an extended code).
    private const val SQLITE_CORRUPT = 11
    private const val SQLITE_FULL = 13
    private const val SQLITE_NOTADB = 26

    /** The SQLite result code in [error] or one of its causes, or null. */
    fun sqliteCode(error: Throwable): Int? = generateSequence(error) { it.cause }.take(8).firstNotNullOfOrNull { e ->
        e.message?.let { CODE.find(it) }?.groupValues?.get(1)?.toIntOrNull()
    }

    fun problemOf(error: Throwable): Problem.Local {
        (error as? McasException)?.problem?.let { if (it is Problem.Local) return it }
        (error as? LocalStoreException)?.let { return it.problem }
        if (error is SchemaException.Newer) return Problem.Local(LocalReason.NewerApp, error.message)
        if (error is SchemaException) return Problem.Local(LocalReason.Damaged, error.message)
        val reason = when (sqliteCode(error)?.and(0xff)) {
            SQLITE_FULL -> LocalReason.StorageFull
            SQLITE_CORRUPT, SQLITE_NOTADB -> LocalReason.Damaged
            else -> if (isStorageFull(error)) LocalReason.StorageFull else LocalReason.Failed
        }
        return Problem.Local(reason, error.message)
    }

    /** A file operation that failed for lack of space (ENOSPC). */
    private fun isStorageFull(error: Throwable): Boolean = generateSequence(error) { it.cause }.take(8).any {
        it is IOException && it.message.orEmpty().let { m -> "ENOSPC" in m || "No space left" in m }
    }
}

/** The phone's database or its files failed (opening, creating, a backup or a restore); [problem] says why. */
class LocalStoreException(val problem: Problem.Local, cause: Throwable? = null) : Exception(problem.toString(), cause)
