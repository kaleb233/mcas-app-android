package io.github.kaleb233.mcas.local

import com.mcas.core.contract.ContractCase
import com.mcas.core.contract.CoreContract
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Core's contract (ADR 0021) on the phone's SQLite: the bundled library behind [SqliteSql] and the schema of core's
 * own runner. The server runs the same cases on JDBC and Flyway; the client scenario must answer and store byte for
 * byte as it recorded there.
 */
@RunWith(Parameterized::class)
class CoreContractOnPhoneTest(private val case: ContractCase) {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `core keeps its contract on the phone's database`() {
        bareDatabase(folder.root.resolve("contract.db")).use { case.check(it) }
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): List<Array<Any>> = CoreContract.all.map { arrayOf<Any>(it) }
    }
}
