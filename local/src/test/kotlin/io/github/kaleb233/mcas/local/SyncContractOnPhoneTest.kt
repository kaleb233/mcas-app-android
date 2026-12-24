package io.github.kaleb233.mcas.local

import com.mcas.core.contract.SyncContract
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import kotlin.test.assertEquals

/**
 * Core's contract of the sync (ADR 0022) on the phone's SQLite, the way the server runs it on JDBC: every case, and a
 * few random histories of each kind. The server plays many more of them.
 */
@RunWith(Parameterized::class)
class SyncContractOnPhoneTest(@Suppress("unused") private val name: String, private val check: (List<LocalDatabase>) -> Unit) {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `the sync keeps its contract on the phone's database`() {
        val databases = List(SyncContract.DATABASES) { bareDatabase(folder.root.resolve("$it.db")) }
        try {
            check(databases)
        } finally {
            databases.forEach { it.close() }
        }
    }

    companion object {
        private const val HISTORIES = 10
        private const val SEED = 20_261_224L

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): List<Array<Any>> {
            val cases = SyncContract.cases.map { case -> case.name to { databases: List<LocalDatabase> -> case.check(databases) } }
            val histories = SyncContract.histories.map { history ->
                "histories: ${history.name}" to { databases: List<LocalDatabase> ->
                    assertEquals(emptyList(), SyncContract.play(databases, history, SEED, HISTORIES).failures)
                }
            }
            return (cases + histories).map { (name, check) -> arrayOf(name, check) }
        }
    }
}
