package io.github.kaleb233.mcas.local

import com.mcas.core.api.DrinkInput
import com.mcas.core.api.Endpoints
import com.mcas.core.api.FoodInput
import com.mcas.core.service.WriteContext
import com.mcas.core.store.query
import io.github.kaleb233.mcas.client.LocalReason
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.create
import io.github.kaleb233.mcas.client.get
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.Instant
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LocalApiTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var db: LocalDatabase

    @Before
    fun open() {
        db = LocalStore(folder.newFolder(), driver).create()
    }

    @After
    fun close() = db.close()

    @Test
    fun `writes are recorded as the phone's own and announced after the commit`(): Unit = runBlocking {
        val api = LocalApi(db)
        val committed = async(start = CoroutineStart.UNDISPATCHED) { db.committed.first() }
        val food = api.create(Endpoints.foods, FoodInput(name = "Reis"))
        assertEquals(Commit(setOf("food_items"), bySync = false), committed.await())
        val sources = db.read { sql -> sql.query("SELECT source FROM change_log WHERE rowId = ?", food.id) { it.getString(1) } }
        assertEquals(listOf(WriteContext.LOCAL), sources)
    }

    @Test
    fun `endpoints of the server alone are not answered, wrong parameters are a mistake in the app`(): Unit = runBlocking {
        val api = LocalApi(db)
        assertFalse(Endpoints.thisDevice in api.endpoints)
        assertFailsWith<IllegalArgumentException> { api.get(Endpoints.thisDevice) }
        assertFailsWith<IllegalArgumentException> { api.get(Endpoints.day) }
        assertFailsWith<IllegalArgumentException> { api.get(Endpoints.catalog, query = mapOf("from" to "2026-11-20")) }
        assertNull(withTimeoutOrNull(100) { api.events().first() }, "no live events on the phone")
    }

    @Test
    fun `days follow the phone's time zone at every call`(): Unit = runBlocking {
        var zone: ZoneId = ZoneId.of("Europe/Berlin")
        // 23:30 UTC: already the next day in Berlin, still the same day in Los Angeles.
        val api = LocalApi(db, clock = { Instant.parse("2026-11-20T23:30:00Z").toEpochMilli() }, zone = { zone })
        // A quarter of an hour after midnight in Berlin.
        api.create(Endpoints.drinks, DrinkInput(date = "2026-11-21", timestamp = Instant.parse("2026-11-20T23:15:00Z").toEpochMilli(), volumeMl = 200))
        assertEquals(listOf("2026-11-21"), api.get(Endpoints.days).map { it.date })
        zone = ZoneId.of("America/Los_Angeles")
        assertEquals(emptyList(), api.get(Endpoints.days))
    }

    @Test
    fun `a failing database is the phone's problem, never an unknown outcome`(): Unit = runBlocking {
        val api = LocalApi(db)
        db.close()
        val problem = assertFailsWith<McasException> { api.get(Endpoints.catalog) }.problem
        assertTrue(problem is Problem.Local && problem.reason == LocalReason.Failed, "$problem")
        assertFalse(problem.outcomeUnknown)
        db = LocalStore(folder.newFolder(), driver).create()
    }
}
