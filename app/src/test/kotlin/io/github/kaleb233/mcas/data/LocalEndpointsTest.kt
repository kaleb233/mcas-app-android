package io.github.kaleb233.mcas.data

import com.mcas.core.api.Crud
import com.mcas.core.api.Endpoint
import com.mcas.core.api.Endpoints
import io.github.kaleb233.mcas.local.LocalApi
import io.github.kaleb233.mcas.local.LocalStore
import io.github.kaleb233.mcas.testDriver
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Standalone mode answers every call the app makes on the phone itself: each `Endpoints.x` in the app's sources is
 * one that LocalApi answers – except the calls only client mode makes (server status, unpairing, and suggestions, which
 * need the server's analysis).
 */
class LocalEndpointsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val clientModeOnly = setOf("info", "unpair", "scheduleSuggestions")

    private fun endpointsOf(name: String): List<Endpoint<*, *>> =
        when (val value = Endpoints::class.java.getMethod("get" + name.replaceFirstChar { it.uppercase() }).invoke(Endpoints)) {
            is Endpoint<*, *> -> listOf(value)
            is Crud<*, *> -> listOf(value.create, value.update, value.delete)
            else -> error("Endpoints.$name is neither an endpoint nor a group of them")
        }

    @Test
    fun `every endpoint the app calls is answered by the phone's own database`() {
        val called = File("src/main/kotlin").walkTopDown().filter { it.extension == "kt" }
            .flatMap { file -> Regex("""\bEndpoints\.(\w+)""").findAll(file.readText()).map { it.groupValues[1] } }
            .toSortedSet()
        assertTrue("day" in called && "saveProfile" in called, "the scan finds the app's calls: $called")

        LocalStore(folder.newFolder(), testDriver).create().use { db ->
            val answered = LocalApi(db).endpoints
            val missing = (called - clientModeOnly).filter { name -> endpointsOf(name).any { it !in answered } }
            assertEquals(emptyList(), missing, "called by the app, but not answered on the phone")
            val answeredAnyway = clientModeOnly.filter { name -> endpointsOf(name).any { it in answered } }
            assertEquals(emptyList(), answeredAnyway, "no longer client mode's own")
        }
    }
}
