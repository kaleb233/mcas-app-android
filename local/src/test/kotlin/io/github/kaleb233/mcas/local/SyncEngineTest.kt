package io.github.kaleb233.mcas.local

import com.mcas.core.api.API_REVISION
import com.mcas.core.api.DrinkDto
import com.mcas.core.api.DrinkInput
import com.mcas.core.api.Endpoints
import com.mcas.core.api.EpisodeInput
import com.mcas.core.api.EveningInput
import com.mcas.core.api.FoodInput
import com.mcas.core.api.MealInput
import com.mcas.core.api.MedicationDefInput
import com.mcas.core.api.ScheduleInput
import com.mcas.core.api.TrialInput
import com.mcas.core.api.TrialStartInput
import com.mcas.core.store.Migrations
import com.mcas.core.store.Sql
import com.mcas.core.store.exec
import com.mcas.core.store.query
import com.mcas.core.store.string
import com.mcas.core.sync.SyncAnswer
import com.mcas.core.sync.SyncQuestion
import com.mcas.core.sync.SyncSide
import com.mcas.core.sync.SyncTables
import io.github.kaleb233.mcas.client.LocalReason
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.create
import io.github.kaleb233.mcas.client.delete
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.client.update
import java.io.File
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** When the sync runs, what it tells the screens, and how it gets over failures – with a server in the same process. */
@OptIn(ExperimentalCoroutinesApi::class)
class SyncEngineTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val day = "2026-11-19"

    /** A phone that has loaded the server's data; its app is in use until [close]. */
    private inner class Phone(test: TestScope, val server: InProcessServer, val database: LocalDatabase, paired: Boolean = true) {
        val scope = CoroutineScope(StandardTestDispatcher(test.testScheduler) + SupervisorJob())
        val network = server.api()
        val engine = SyncEngine(database, network.takeIf { paired }, scope, { test.now() }, Dispatchers.Unconfined, { berlin }, retryMs = listOf(30_000, 60_000))
        val api = LocalApi(database, { test.now() }, { berlin }, Dispatchers.Unconfined, clash = engine.phone)
        val state get() = engine.state.value

        fun close() {
            scope.cancel()
            database.close()
        }
    }

    private fun TestScope.now(): Long = START + testScheduler.currentTime

    private fun syncing(fill: suspend (McasApi) -> Unit = {}, test: suspend TestScope.(Phone) -> Unit) = runTest {
        InProcessServer(folder.newFolder("server"), driver, { now() }, berlin).use { server ->
            fill(server.web)
            val store = LocalStore(folder.newFolder("phone"), driver) { now() }
            val phone = Phone(this, server, store.adopt(ServerLoad(store, server.api(), { now() }, Dispatchers.Unconfined).load()))
            try {
                phone.engine.start()
                advanceUntilIdle()
                test(phone)
            } finally {
                phone.close()
            }
        }
    }

    private suspend fun McasApi.drinks(): List<DrinkDto> = get(Endpoints.day, path = mapOf("date" to day)).drinks

    private suspend fun McasApi.change(drink: DrinkDto, volume: Int, editedAt: Long = START) = update(
        Endpoints.drinks, drink.id, DrinkInput(date = drink.date, timestamp = drink.timestamp, volumeMl = volume, comment = drink.comment, baseRev = drink.rev), editedAt,
    )

    @Test
    fun `what is saved goes out a second later, several changes together`() = syncing { phone ->
        val runs = phone.network.callsTo(Endpoints.syncPush)
        phone.api.create(Endpoints.drinks, drink(day, 100))
        phone.api.create(Endpoints.drinks, drink(day, 200))
        runCurrent()
        assertEquals(emptyList(), phone.server.web.drinks(), "not yet")
        advanceTimeBy(SyncEngine.BUNDLE_MS + 1)
        assertEquals(listOf(100, 200), phone.server.web.drinks().map { it.volumeMl }.sorted())
        assertEquals(runs + 1, phone.network.callsTo(Endpoints.syncPush), "one message")
        assertEquals(0, phone.state.pending)
        assertEquals(now() - 1, phone.state.lastSuccess)
    }

    @Test
    fun `news of the server arrive and are told apart from what the app wrote`() = syncing { phone ->
        val commits = mutableListOf<Commit>()
        phone.scope.launch { phone.database.committed.collect { commits += it } }
        advanceUntilIdle()
        phone.server.web.create(Endpoints.drinks, drink(day, 300))
        phone.engine.soon()
        advanceUntilIdle()
        assertEquals(listOf(300), phone.api.drinks().map { it.volumeMl })
        assertEquals(listOf(Commit(setOf("drink_entries"), bySync = true)), commits)
        assertEquals(1, phone.network.callsTo(Endpoints.syncChanges) - 1, "taking it over does not start another run")
    }

    @Test
    fun `the server may know a row as soon as it was on its way there, also without an answer`() = syncing({ it.create(Endpoints.drinks, drink(day, 50)) }) { phone ->
        assertTrue(phone.engine.mayKnow("drink_entries", phone.api.drinks().single().id), "it came from there")
        val here = phone.api.create(Endpoints.drinks, drink(day, 100))
        assertFalse(phone.engine.mayKnow("drink_entries", here.id))
        phone.network.after = { if (it === Endpoints.syncPush) throw McasException(Problem.ConnectionLost) }
        advanceTimeBy(SyncEngine.BUNDLE_MS + 1)
        assertEquals(2, phone.server.web.drinks().size)
        assertTrue(phone.engine.mayKnow("drink_entries", here.id))
        phone.database.close()
        assertTrue(phone.engine.mayKnow("drink_entries", "x"), "whoever cannot look has to assume it")
    }

    @Test
    fun `a row is in step as long as nothing of it is on its way`() = syncing({ it.create(Endpoints.drinks, drink(day, 50)) }) { phone ->
        val entry = phone.api.drinks().single()
        assertTrue(phone.engine.inStep("drink_entries", entry.id))
        phone.network.after = { if (it === Endpoints.syncPush) throw McasException(Problem.ConnectionLost) }
        phone.api.update(Endpoints.drinks, entry.id, drink(day, 70).copy(baseRev = entry.rev), entry.updatedAt + 1)
        assertFalse(phone.engine.inStep("drink_entries", entry.id))
        advanceTimeBy(SyncEngine.BUNDLE_MS + 1)
        assertEquals(listOf(70), phone.server.web.drinks().map { it.volumeMl })
        assertFalse(phone.engine.inStep("drink_entries", entry.id), "it is there, but the phone has not heard so")
        phone.network.after = {}
        phone.engine.now().join()
        assertTrue(phone.engine.inStep("drink_entries", entry.id))
        assertFalse(phone.engine.inStep("drink_entries", "x"))
        phone.database.close()
        assertFalse(phone.engine.inStep("drink_entries", entry.id), "whoever cannot look must not rely on it")
    }

    @Test
    fun `a change during a run is not forgotten`() = syncing { phone ->
        val gate = CompletableDeferred<Unit>()
        phone.network.before = { if (it === Endpoints.syncPush) gate.await() }
        phone.api.create(Endpoints.drinks, drink(day, 100))
        advanceTimeBy(SyncEngine.BUNDLE_MS + 1)
        assertTrue(phone.state.running)
        phone.api.create(Endpoints.drinks, drink(day, 200))
        advanceTimeBy(SyncEngine.BUNDLE_MS + 1)
        gate.complete(Unit)
        advanceUntilIdle()
        assertFalse(phone.state.running)
        assertEquals(listOf(100, 200), phone.server.web.drinks().map { it.volumeMl }.sorted())
    }

    @Test
    fun `without the server everything is kept and sent once it answers again`() = syncing { phone ->
        phone.network.down = Problem.Unreachable
        val saved = now()
        phone.api.create(Endpoints.drinks, drink(day, 100))
        advanceTimeBy(5_000)
        assertEquals(Problem.Unreachable, phone.state.problem)
        assertEquals(1 to saved, phone.state.pending to phone.state.pendingSince, "it says what waits, and since when")

        // By itself with growing pauses …
        val calls = phone.network.callsTo(Endpoints.syncChanges)
        advanceTimeBy(30_000)
        assertEquals(calls + 1, phone.network.callsTo(Endpoints.syncChanges))
        advanceTimeBy(30_000)
        assertEquals(calls + 1, phone.network.callsTo(Endpoints.syncChanges), "the second pause is longer")
        advanceTimeBy(30_000)
        assertEquals(calls + 2, phone.network.callsTo(Endpoints.syncChanges))

        // … or at once when the network is back.
        phone.network.down = null
        phone.engine.now()
        runCurrent()
        assertNull(phone.state.problem)
        assertEquals(listOf(100), phone.server.web.drinks().map { it.volumeMl })
    }

    @Test
    fun `a trial planned here waits as soon as the phone hears of a severe reaction`() = syncing({ it.create(Endpoints.foods, FoodInput("Oats")) }) { phone ->
        val oats = phone.api.get(Endpoints.catalog).foods.single().id
        val today = LocalDate.parse(day)
        suspend fun states() = listOf(phone.api, phone.server.web).map { side -> side.get(Endpoints.trialList).map { it.state } }
        phone.network.down = Problem.Unreachable
        phone.api.create(Endpoints.trials, TrialInput("FOOD", oats, startDate = "${today.plusDays(3)}", endDate = "${today.plusDays(5)}", start = TrialStartInput()))
        phone.server.web.create(Endpoints.episodes, EpisodeInput(day, now() - 3_600_000, grade = 4, suspectedFoodIds = listOf(oats)))
        advanceTimeBy(SyncEngine.BUNDLE_MS + 1)
        assertEquals(listOf(listOf("PLANNED"), emptyList()), states())

        // The connection breaks after the news have come, before the plan has gone out.
        phone.network.down = null
        phone.network.before = { if (it === Endpoints.syncPush) throw McasException(Problem.ConnectionLost) }
        phone.engine.now()
        runCurrent()
        assertEquals(Problem.ConnectionLost, phone.state.problem)
        assertEquals(listOf(listOf("HELD"), emptyList()), states())
        phone.network.before = {}
        phone.engine.now()
        runCurrent()
        assertEquals(listOf(listOf("HELD"), listOf("HELD")), states())
        assertEquals(emptyList(), phone.state.issues)
    }

    @Test
    fun `leaving the app sends what waits and then stays quiet`() = syncing { phone ->
        phone.api.create(Endpoints.drinks, drink(day, 100))
        runCurrent()
        phone.engine.stop()
        runCurrent()
        assertEquals(listOf(100), phone.server.web.drinks().map { it.volumeMl }, "without waiting for the second")

        // Nothing to send: nothing happens.
        val calls = phone.network.calls.size
        phone.engine.stop()
        advanceUntilIdle()
        assertEquals(calls, phone.network.calls.size)

        // The last attempt fails: no retry while the app is not in use.
        phone.network.down = Problem.HostNotFound
        phone.api.create(Endpoints.drinks, drink(day, 200))
        phone.engine.stop()
        advanceUntilIdle()
        val failed = phone.network.calls.size
        advanceTimeBy(3_600_000)
        assertEquals(failed, phone.network.calls.size)
        assertEquals(1, phone.state.pending)
    }

    @Test
    fun `nothing runs while the data is replaced, then it goes on by itself`() = syncing { phone ->
        phone.engine.pause()
        val calls = phone.network.calls.size
        phone.api.create(Endpoints.drinks, drink(day, 100))
        phone.engine.soon()
        phone.engine.now().join()
        phone.engine.retry()
        advanceTimeBy(3_600_000)
        assertEquals(calls, phone.network.calls.size, "a run would mix the old data with the new")

        phone.network.down = Problem.Unreachable
        phone.engine.resume(other = false)
        runCurrent()
        assertEquals(1, phone.state.pending)
        phone.network.down = null
        advanceTimeBy(30_001)
        assertEquals(listOf(100), phone.server.web.drinks().map { it.volumeMl }, "the app is still in use, so it tries again")

        // Not in use: what changed is shown, nothing is sent.
        phone.engine.stop()
        phone.engine.pause()
        phone.api.create(Endpoints.drinks, drink(day, 200))
        runCurrent()
        val quiet = phone.network.calls.size
        phone.engine.resume(other = true)
        advanceUntilIdle()
        assertEquals(quiet to 1, phone.network.calls.size to phone.state.pending)
    }

    @Test
    fun `a lost answer leaves neither a duplicate nor a question`() = syncing { phone ->
        phone.network.after = { endpoint ->
            if (endpoint === Endpoints.syncPush) {
                phone.network.after = {}
                throw McasException(Problem.ConnectionLost)
            }
        }
        phone.api.create(Endpoints.drinks, drink(day, 100))
        advanceTimeBy(SyncEngine.BUNDLE_MS + 1)
        assertEquals(Problem.ConnectionLost, phone.state.problem)
        phone.engine.now()
        runCurrent()
        assertEquals(listOf(100), phone.server.web.drinks().map { it.volumeMl })
        assertEquals(0 to 0, phone.state.pending to phone.state.issues.size)
    }

    @Test
    fun `the same field changed on both sides is a question, its answer goes out`() = syncing({ it.create(Endpoints.drinks, drink(day, 100)) }) { phone ->
        phone.server.web.change(phone.server.web.drinks().single(), 200)
        phone.api.change(phone.api.drinks().single(), 300)
        advanceUntilIdle()
        val issue = phone.state.issues.single()
        assertNull(issue.question)
        assertEquals(setOf("volumeMl"), issue.fields)
        assertEquals("web", issue.serverUpdatedBy)
        assertEquals(300 to 200, phone.api.drinks().single().volumeMl to phone.server.web.drinks().single().volumeMl, "each side keeps its value")
        assertEquals(0, phone.state.pending, "what waits for an answer does not count as waiting to be sent")

        assertEquals(Decision.Done, phone.engine.answer(issue, SyncAnswer.Fields(mapOf("volumeMl" to SyncSide.PHONE))))
        advanceUntilIdle()
        assertEquals(emptyList(), phone.state.issues)
        assertEquals(300, phone.server.web.drinks().single().volumeMl)
    }

    @Test
    fun `an edit on top of the server's news asks instead of deciding`() = syncing({ it.create(Endpoints.drinks, drink(day, 100)) }) { phone ->
        // The sheet is open while the server's change arrives, then it is saved.
        val open = phone.api.drinks().single()
        phone.server.web.change(phone.server.web.drinks().single(), 200)
        phone.engine.now()
        advanceUntilIdle()
        val answer = phone.api.change(open, 300, editedAt = now())
        assertEquals(listOf("volumeMl"), answer.conflicts)
        advanceUntilIdle()
        assertEquals(setOf("volumeMl"), phone.state.issues.single().fields)

        assertEquals(Decision.Done, phone.engine.answerAll(phone.state.issues, SyncSide.SERVER))
        advanceUntilIdle()
        assertEquals(200 to 200, phone.api.drinks().single().volumeMl to phone.server.web.drinks().single().volumeMl)
        assertEquals(emptyList(), phone.state.issues)
    }

    @Test
    fun `an answer never counts for something the person has not seen`() = syncing({ it.create(Endpoints.drinks, drink(day, 100)) }) { phone ->
        phone.server.web.change(phone.server.web.drinks().single(), 200)
        phone.api.change(phone.api.drinks().single(), 300)
        advanceUntilIdle()
        val saw = phone.state.issues
        assertEquals(200, saw.single().server!!.fields["volumeMl"].let { (it as Number).toInt() })

        // The server has another value by now, and a run has just taken it over – it still has something to send.
        phone.server.web.change(phone.server.web.drinks().single(), 250)
        val gate = CompletableDeferred<Unit>()
        phone.network.before = { if (it === Endpoints.syncPush) gate.await() }
        phone.api.create(Endpoints.drinks, drink(day, 50))
        advanceTimeBy(SyncEngine.BUNDLE_MS + 1)
        val phoneWins = SyncAnswer.Fields(mapOf("volumeMl" to SyncSide.PHONE))
        assertEquals(Decision.Outdated, phone.engine.answer(saw.single(), phoneWins))
        assertEquals(Decision.Outdated, phone.engine.answerAll(saw, SyncSide.PHONE))
        assertTrue(phone.state.running, "the run goes on")
        val now = phone.state.issues.single()
        assertFalse(now.sameAs(saw.single()))
        assertEquals(250, (now.server!!.fields["volumeMl"] as Number).toInt(), "the screen shows what is new")
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf(50, 250), phone.server.web.drinks().map { it.volumeMl }.sorted(), "nothing was decided")

        assertEquals(Decision.Done, phone.engine.answer(now, phoneWins))
        advanceUntilIdle()
        assertEquals(listOf(50, 300), phone.server.web.drinks().map { it.volumeMl }.sorted())
        assertEquals(Decision.Outdated, phone.engine.answer(now, phoneWins), "it is settled already")
    }

    @Test
    fun `a replaced server stops the sync until the person joins both`() = syncing({ it.create(Endpoints.drinks, drink(day, 100)) }) { phone ->
        val backup = phone.server.backup()
        phone.api.create(Endpoints.drinks, drink(day, 200))
        advanceUntilIdle()
        phone.server.restore(backup)
        assertEquals(listOf(100), phone.server.web.drinks().map { it.volumeMl })

        phone.engine.now()
        advanceUntilIdle()
        assertTrue(assertIs<Problem.Server>(phone.state.problem).dataReplaced)
        val calls = phone.network.calls.size
        phone.api.create(Endpoints.drinks, drink(day, 300))
        advanceTimeBy(3_600_000)
        assertEquals(calls, phone.network.calls.size, "nothing goes on by itself")
        assertEquals(1, phone.state.pending, "but it is known what waits")

        assertEquals(Decision.Done, phone.engine.startOver())
        advanceUntilIdle()
        assertNull(phone.state.problem)
        assertEquals(listOf(100, 200, 300), phone.server.web.drinks().map { it.volumeMl }.sorted(), "what the server had lost comes back")
        assertEquals(emptyList(), phone.state.issues)
    }

    @Test
    fun `a revoked pairing and an old server wait for the person`() = syncing { phone ->
        phone.network.down = Problem.Server(401, "device_revoked")
        phone.api.create(Endpoints.drinks, drink(day, 100))
        advanceUntilIdle()
        assertTrue(assertIs<Problem.Server>(phone.state.problem).pairingInvalid)
        val calls = phone.network.calls.size
        phone.api.create(Endpoints.drinks, drink(day, 200))
        advanceTimeBy(3_600_000)
        assertEquals(calls to 2, phone.network.calls.size to phone.state.pending)

        // An older server version was installed again, or the app was updated first: the reason is the server's version, not
        // a missing page or a table it does not know.
        phone.network.down = null
        for (revision in 2..5) {
            phone.server.revision = revision
            phone.engine.start()
            advanceUntilIdle()
            assertEquals(Problem.Incompatible(1, revision, "0.0.0", needed = 6), phone.state.problem)
        }
        phone.server.revision = API_REVISION
        phone.engine.start()
        advanceUntilIdle()
        assertNull(phone.state.problem)
        assertEquals(2, phone.server.web.drinks().size)
    }

    @Test
    fun `without a pairing the phone goes on and knows what waits`() = runTest {
        InProcessServer(folder.newFolder("server"), driver, { now() }, berlin).use { server ->
            val store = LocalStore(folder.newFolder("phone"), driver) { now() }
            val phone = Phone(this, server, store.adopt(ServerLoad(store, server.api(), { now() }, Dispatchers.Unconfined).load()), paired = false)
            phone.engine.start()
            phone.api.create(Endpoints.drinks, drink(day, 100))
            advanceUntilIdle()
            assertEquals(1, phone.state.pending)
            assertEquals(emptyList(), phone.network.calls)
            phone.close()
        }
    }

    @Test
    fun `what the server refuses is shown with its reason, the rest goes on`() = syncing { phone ->
        // A category this server's rules do not know, as if the app were newer.
        val food = phone.api.create(Endpoints.foods, FoodInput(name = "Nori"))
        phone.database.write { it.exec("UPDATE food_items SET category = 'ALGAE' WHERE id = ?", food.id) }
        phone.api.create(Endpoints.drinks, drink(day, 200))
        advanceUntilIdle()
        val issue = phone.state.issues.single()
        assertEquals(SyncQuestion.REJECTED to food.id, issue.question to issue.id)
        assertEquals("validation", issue.code)
        assertEquals(listOf(200), phone.server.web.drinks().map { it.volumeMl })

        // Put right, it goes out by itself.
        phone.api.update(Endpoints.foods, food.id, FoodInput(name = "Nori", category = "OTHER", baseRev = food.rev), now())
        advanceUntilIdle()
        assertEquals(emptyList(), phone.state.issues)
        assertEquals(listOf("Nori"), phone.server.web.get(Endpoints.catalog).foods.map { it.name })
    }

    @Test
    fun `deleted here and still used on the server is asked`() = syncing({ web ->
        val food = web.create(Endpoints.foods, FoodInput(name = "Reis"))
        web.create(Endpoints.meals, MealInput(date = "2026-11-19", timestamp = START - 86_400_000, foodIds = listOf(food.id)))
    }) { phone ->
        phone.network.down = Problem.Unreachable
        val meal = phone.api.get(Endpoints.day, path = mapOf("date" to day)).meals.single()
        phone.api.delete(Endpoints.meals, meal.id, meal.rev, now())
        val food = phone.api.get(Endpoints.catalog).foods.single()
        phone.api.delete(Endpoints.foods, food.id, food.rev, now())
        phone.server.web.create(Endpoints.meals, MealInput(date = day, timestamp = START - 500, foodIds = listOf(food.id)))
        phone.network.down = null
        phone.engine.now()
        advanceUntilIdle()
        assertEquals(SyncQuestion.IN_USE, phone.state.issues.single().question)
        assertEquals(Decision.Done, phone.engine.answer(phone.state.issues.single(), SyncAnswer.Archive))
        advanceUntilIdle()
        assertFalse(phone.server.web.get(Endpoints.catalog).foods.single().isActive)
    }

    @Test
    fun `closing the connection during a run is quiet`() = syncing { phone ->
        val gate = CompletableDeferred<Unit>()
        phone.network.before = { gate.await() }
        phone.engine.now()
        runCurrent()
        phone.close()
        gate.complete(Unit)
        advanceUntilIdle()
        assertTrue(phone.state.running, "nobody updates a state nobody watches")
    }

    @Test
    fun `a failing database is named as the phone's problem`() = syncing { phone ->
        phone.server.web.create(Endpoints.drinks, drink(day, 100))
        phone.database.close()
        phone.engine.now()
        advanceTimeBy(1_000)
        assertEquals(LocalReason.Failed, assertIs<Problem.Local>(phone.state.problem).reason)
    }

    /** Turns the database in [file] into the one the app before trials (schema 10) would have left: it knew nothing of them. */
    private fun makeOlder(file: File) = raw(file) { sql ->
        sql.exec("DROP TABLE trials")
        sql.exec("ALTER TABLE food_challenges DROP COLUMN safetyConfirmedFor")
        for (table in listOf("change_log", "sync_rows")) sql.exec("DELETE FROM $table WHERE tbl = 'trials'")
        sql.exec("UPDATE sync_state SET value = ? WHERE key = 'loaded'", "10:" + SyncTables.all.map { it.name }.filter { it != "trials" }.joinToString(","))
        sql.exec("PRAGMA user_version = 10")
        fun schema(db: Sql) = db.query("SELECT name, sql FROM sqlite_master WHERE sql IS NOT NULL ORDER BY name") { it.string(1) to it.string(2) }.toMap()
        val before = raw(File(folder.newFolder(), "schema10.db")) { Migrations.migrate(it, 10); schema(it) }
        assertEquals(before, schema(sql), "this is what the old app had")
    }

    @Test
    fun `an app that keeps more than the one before it loads that once, and what waited goes out`() = runTest {
        InProcessServer(folder.newFolder("server"), driver, { now() }, berlin).use { server ->
            suspend fun McasApi.log() = get(Endpoints.day, path = mapOf("date" to day)).dailyLog!!.let { listOf(it.energyLevel, it.thirst, it.nightRating, it.complaints) }
            suspend fun McasApi.taken() = get(Endpoints.day, path = mapOf("date" to day)).standing.map { it.dose }
            // Another dose, started in the web app while the phone still had the old app.
            val medication = server.web.create(Endpoints.medications, MedicationDefInput("Famotidine", "mg")).id
            server.web.create(Endpoints.schedules, ScheduleInput(medication, "2026-11-01", dose = 20.0, times = listOf("08:00"), countsFrom = START - 10 * 86_400_000L))
            val trial = server.web.create(
                Endpoints.trials, TrialInput("DOSE", medicationDefId = medication, dose = 40.0, startDate = "2026-11-18", endDate = "2026-11-22", createdAt = START - 5 * 86_400_000L, start = TrialStartInput()),
            )
            server.web.call(Endpoints.evening, EveningInput(0, -1, 1), mapOf("date" to day))
            val store = LocalStore(folder.newFolder("phone"), driver) { now() }
            store.adopt(ServerLoad(store, server.api(), { now() }, Dispatchers.Unconfined).load()).use {
                LocalApi(it, { now() }, { berlin }, Dispatchers.Unconfined).create(Endpoints.drinks, drink(day, 200))
            }
            makeOlder(store.file)
            // The last thing the old app did, without the server.
            raw(store.file) { sql ->
                sql.exec("INSERT INTO change_log (tbl, rowId, op, snapshot, source, at) SELECT 'daily_logs', id, 'upsert', '{}', 'local', ? FROM daily_logs", now())
                sql.exec("UPDATE daily_logs SET energyLevel = 2, rev = (SELECT MAX(rev) FROM change_log)")
            }

            val phone = Phone(this, server, store.open())
            try {
                assertTrue(store.isSynced(phone.database))
                assertEquals(listOf<Double?>(20.0), phone.api.taken(), "the old app knew nothing of it")
                phone.engine.start()
                advanceUntilIdle()
                for (api in listOf(phone.api, server.web)) {
                    assertEquals(listOf(2, 0, -1, 1), api.log(), "one value changed, the others stay")
                    assertEquals(listOf(trial.id), api.get(Endpoints.trialList).map { it.trialId })
                    assertEquals(listOf<Double?>(40.0), api.taken())
                }
                assertEquals(listOf(200), server.web.drinks().map { it.volumeMl })
                assertEquals(0 to 0, phone.state.pending to phone.state.issues.size)
                assertTrue(phone.engine.phone.begin().since > 0, "from the beginning only once")
            } finally {
                phone.close()
            }
        }
    }

    private companion object {
        const val START = 1_795_132_800_000L // 2026-11-20T00:00:00Z
    }
}
