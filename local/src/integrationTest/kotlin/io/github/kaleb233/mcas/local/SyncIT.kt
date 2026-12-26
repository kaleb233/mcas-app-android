package io.github.kaleb233.mcas.local

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.mcas.core.Ids
import com.mcas.core.api.DrinkDto
import com.mcas.core.api.DrinkInput
import com.mcas.core.api.Endpoint
import com.mcas.core.api.Endpoints
import com.mcas.core.api.ErrorCodes
import com.mcas.core.api.FoodInput
import com.mcas.core.api.IntakeExceptionInput
import com.mcas.core.api.MealInput
import com.mcas.core.api.MedicationDefInput
import com.mcas.core.api.ScheduleInput
import com.mcas.core.api.ScheduleStopInput
import com.mcas.core.sync.SyncAnswer
import com.mcas.core.sync.SyncSide
import io.github.kaleb233.mcas.client.Answer
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Pairing
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.RemoteApi
import io.github.kaleb233.mcas.client.TestServer
import io.github.kaleb233.mcas.client.TrustMode
import io.github.kaleb233.mcas.client.create
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.client.update
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.newSingleThreadContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Phones that keep their own database, a real server and the web app (phase 3e): everything the sync sends goes over
 * HTTP here. The rules themselves are core's contract ([SyncContractOnPhoneTest]); this is about the way there.
 */
@OptIn(DelicateCoroutinesApi::class, ExperimentalCoroutinesApi::class)
class SyncIT {
    @get:Rule
    val folder = TemporaryFolder()

    private val web = TestServer.web
    /** The phone is where its server is; the published image counts in UTC unless it is told otherwise. */
    private val zone = ZoneId.of(web.call(Endpoints.info, Unit).timeZone)

    /** The app's main thread. */
    private val main = newSingleThreadContext("main")
    private val scope = CoroutineScope(main + SupervisorJob())
    private val phones = mutableListOf<Phone>()

    @After
    fun close() {
        scope.cancel()
        phones.forEach { it.close() }
        main.close()
    }

    /** The connection of a phone: a test can take it away, or lose the answer to the next thing it sends. */
    private class Line(private val remote: McasApi) : McasApi by remote {
        var down = false
        var loseAnswer = false

        /** How many batches still get through before the connection breaks; null for all. */
        var batches: Int? = null

        override suspend fun <I, O> call(endpoint: Endpoint<I, O>, input: I, path: Map<String, String>, query: Map<String, String?>, editedAt: Long?): Answer<O> {
            if (down) throw McasException(Problem.Unreachable)
            if (endpoint === Endpoints.syncPush) batches?.let { left -> if (left == 0) throw McasException(Problem.ConnectionLost) else batches = left - 1 }
            val answer = remote.call(endpoint, input, path, query, editedAt)
            if (endpoint === Endpoints.syncPush && loseAnswer) {
                loseAnswer = false
                throw McasException(Problem.ConnectionLost)
            }
            return answer
        }
    }

    private inner class Phone(val deviceId: String, private val remote: RemoteApi, val store: LocalStore, val line: Line, val database: LocalDatabase) {
        val engine = SyncEngine(database, line, scope)
        val api = LocalApi(database, zone = { zone }, clash = engine.phone)
        val state get() = engine.state.value

        /** One complete sync, as the app does it after a change. */
        suspend fun sync(): SyncState {
            withContext(main) { engine.now() }.join()
            return state
        }

        fun close() {
            database.close()
            remote.close()
        }
    }

    private fun store() = LocalStore(folder.newFolder(), BundledSQLiteDriver())

    /** Pairs a phone and loads everything the server has, unless it has data of its own to [start] with. */
    private suspend fun phone(
        name: String,
        store: LocalStore = store(),
        start: suspend (server: McasApi) -> LocalDatabase = { store.adopt(ServerLoad(store, it).load()) },
    ): Phone {
        val paired = Pairing().run {
            check(TestServer.address, TrustMode.System, sync = true)
            pair(TestServer.address, TrustMode.System, web.pairingCode(), name, "test")
        }
        val remote = RemoteApi(paired.address, paired.token, paired.trust)
        val line = Line(remote)
        return Phone(paired.deviceId, remote, store, line, start(line)).also { phones += it }
    }

    /**
     * A day of its own for each test. In CI this suite also runs against the same server as the client's tests; their
     * days are in September and October.
     */
    private fun july(day: Int): LocalDate = LocalDate.of(2026, 7, day)

    private fun drink(day: LocalDate, volume: Int, comment: String? = null, id: String? = Ids.newId(), baseRev: Long? = null) =
        DrinkInput(date = "$day", timestamp = day.atTime(9, 30).atZone(zone).toInstant().toEpochMilli(), volumeMl = volume, comment = comment, id = id, baseRev = baseRev)

    private suspend fun McasApi.drinks(day: LocalDate): List<DrinkDto> = get(Endpoints.day, path = mapOf("date" to "$day")).drinks.sortedBy { it.volumeMl }

    private fun webDrinks(day: LocalDate): List<DrinkDto> = web.call(Endpoints.day, Unit, mapOf("date" to "$day")).drinks.sortedBy { it.volumeMl }

    private fun DrinkDto.with(volume: Int) = DrinkInput(date = date, timestamp = timestamp, volumeMl = volume, comment = comment, baseRev = rev)

    @Test
    fun `two phones and the web end up with the same`(): Unit = runBlocking {
        val day = july(1)
        val food = web.call(Endpoints.foods.create, FoodInput(name = "Quinoa"))
        val first = phone("first")
        val second = phone("second")
        assertTrue(first.api.get(Endpoints.catalog).foods.any { it.id == food.id }, "loaded at once")

        // Both without a connection, the web app at the same time.
        listOf(first, second).forEach { it.line.down = true }
        first.api.create(Endpoints.drinks, drink(day, 100))
        first.api.create(Endpoints.meals, MealInput(date = "$day", timestamp = drink(day, 1).timestamp, foodIds = listOf(food.id), id = Ids.newId()))
        second.api.create(Endpoints.drinks, drink(day, 200))
        web.call(Endpoints.drinks.create, drink(day, 300))
        assertEquals(Problem.Unreachable, first.sync().problem)
        assertEquals(2, first.state.pending)

        listOf(first, second).forEach { it.line.down = false }
        assertNull(first.sync().problem)
        assertNull(second.sync().problem)
        assertNull(first.sync().problem)
        for (drinks in listOf(first.api.drinks(day), second.api.drinks(day), webDrinks(day))) assertEquals(listOf(100, 200, 300), drinks.map { it.volumeMl })
        val meal = second.api.get(Endpoints.day, path = mapOf("date" to "$day")).meals.single()
        assertEquals(listOf(food.id), meal.foodIds)
        assertEquals(0 to 0, first.state.pending to first.state.issues.size)

        val devices = web.call(Endpoints.deviceList, Unit).associateBy { it.id }
        assertTrue(devices.getValue(first.deviceId).lastSyncAt != null, "the web app shows when a phone last synced")
        assertTrue(web.call(Endpoints.backupList, Unit).any { it.name.endsWith("-pre-sync.db") }, "a backup before the first change of a phone")
    }

    @Test
    fun `a lost answer and a connection that breaks while sending leave no duplicates`(): Unit = runBlocking {
        val day = july(2)
        val phone = phone("offline")
        phone.api.create(Endpoints.drinks, drink(day, 5_000))
        phone.line.loseAnswer = true
        assertEquals(Problem.ConnectionLost, phone.sync().problem)
        assertEquals(listOf(5_000), webDrinks(day).map { it.volumeMl }, "the server has it, the phone does not know")

        // Changed before the phone could hear about it, and many more: three batches, the connection breaks after one.
        phone.line.down = true
        val drink = phone.api.drinks(day).single()
        phone.api.update(Endpoints.drinks, drink.id, drink.with(4_999), System.currentTimeMillis())
        for (volume in 1..450) phone.api.create(Endpoints.drinks, drink(day, volume))
        phone.line.batches = 1
        phone.line.down = false
        assertEquals(Problem.ConnectionLost, phone.sync().problem)
        assertEquals(251, phone.state.pending)
        phone.line.batches = null
        assertNull(phone.sync().problem)
        assertEquals((1..450).toList() + 4_999, webDrinks(day).map { it.volumeMl })
        assertEquals(0 to 0, phone.state.pending to phone.state.issues.size)
    }

    @Test
    fun `a phone that kept its data to itself joins, and goes on where both parted after a while alone`(): Unit = runBlocking {
        val day = july(20)
        val name = "Hafer ${Ids.newId().take(8)}"
        val oats = web.call(Endpoints.foods.create, FoodInput(name = name, notes = "Web"))
        web.call(Endpoints.drinks.create, drink(day, 5_000))
        val store = store()
        val database = store.create()
        val alone = LocalApi(database, zone = { zone })
        val mine = alone.create(Endpoints.foods, FoodInput(name = name.uppercase(), id = Ids.newId()))
        alone.create(Endpoints.meals, MealInput(date = "$day", timestamp = drink(day, 1).timestamp, foodIds = listOf(mine.id), id = Ids.newId()))
        for (volume in 1..450) alone.create(Endpoints.drinks, drink(day, volume))

        /** As the app does it: the person sees both sides, then it starts. */
        suspend fun join(sees: (JoinPreview) -> Unit) = phone("joins", store) { server ->
            val preview = JoinPreview.load(database, alone, server, day)
            sees(preview)
            store.startSync(database, anew = !preview.known)
            database
        }

        val phone = join { assertEquals(JoinPreview(HeldDays(1, day, day), it.server, both = 1, known = false), it) }
        phone.line.batches = 1
        assertEquals(Problem.ConnectionLost, phone.sync().problem)
        assertTrue(phone.state.pending > 0, "some are still here only")
        phone.line.loseAnswer = true
        phone.line.batches = null
        assertEquals(Problem.ConnectionLost, phone.sync().problem)
        assertNull(phone.sync().problem)
        assertEquals(0 to 0, phone.state.pending to phone.state.issues.size)
        for (drinks in listOf(phone.api.drinks(day), webDrinks(day))) assertEquals((1..450).toList() + 5_000, drinks.map { it.volumeMl })
        for (meals in listOf(phone.api.get(Endpoints.day, path = mapOf("date" to "$day")), web.call(Endpoints.day, Unit, mapOf("date" to "$day"))).map { it.meals }) {
            assertEquals(listOf(oats.id), meals.single().foodIds, "one food of the same name")
        }

        // Disconnected; both go on by themselves, and it is paired anew.
        store.setSynced(database, false)
        val changed = alone.drinks(day).first()
        alone.update(Endpoints.drinks, changed.id, changed.with(4_000), System.currentTimeMillis())
        webDrinks(day)[1].let { web.call(Endpoints.drinks.update, it.with(4_500), mapOf("id" to it.id)) }
        val again = join { assertTrue(it.known, "the server still has what came from here") }
        assertNull(again.sync().problem)
        assertEquals(0 to 0, again.state.pending to again.state.issues.size)
        for (drinks in listOf(alone.drinks(day), webDrinks(day))) assertEquals((3..450).toList() + listOf(4_000, 4_500, 5_000), drinks.map { it.volumeMl })
    }

    @Test
    fun `the same drink changed on both sides is asked, the answer reaches the web`(): Unit = runBlocking {
        val day = july(3)
        web.call(Endpoints.drinks.create, drink(day, 100))
        val phone = phone("asked")
        val onWeb = webDrinks(day).single()
        web.call(Endpoints.drinks.update, onWeb.with(200), mapOf("id" to onWeb.id))
        phone.api.update(Endpoints.drinks, onWeb.id, phone.api.drinks(day).single().with(300), System.currentTimeMillis())
        val issue = phone.sync().issues.single()
        assertEquals(setOf("volumeMl") to "web", issue.fields to issue.serverUpdatedBy)
        assertEquals(200, webDrinks(day).single().volumeMl)

        assertEquals(Decision.Done, withContext(main) { phone.engine.answer(issue, SyncAnswer.Fields(mapOf("volumeMl" to SyncSide.PHONE))) })
        phone.sync()
        assertEquals(300, webDrinks(day).single().volumeMl)
        assertEquals(emptyList(), phone.state.issues)
    }

    private fun at(day: LocalDate, hour: Int): Long = day.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

    private fun regular(medication: String, from: LocalDate, to: LocalDate? = null, dose: Double = 10.0) =
        ScheduleInput(medication, "$from", to?.toString(), dose, times = listOf("08:00", "22:00"), countsFrom = at(from, 0), id = Ids.newId())

    /** What counts of [medication] on [day]: the time and the dose, null if it was left out. */
    private suspend fun McasApi.intakes(medication: String, day: LocalDate) =
        get(Endpoints.day, path = mapOf("date" to "$day")).standing.filter { it.medicationDefId == medication }.map { it.time to it.dose }

    private fun webIntakes(medication: String, day: LocalDate) =
        web.call(Endpoints.day, Unit, mapOf("date" to "$day")).standing.filter { it.medicationDefId == medication }.map { it.time to it.dose }

    @Test
    fun `a regular medication set up without a connection, changed on both sides`(): Unit = runBlocking {
        val day = july(6)
        val phone = phone("regular")
        phone.line.down = true
        val medication = phone.api.create(Endpoints.medications, MedicationDefInput("Regular ${Ids.newId().take(8)}", id = Ids.newId())).id
        phone.api.create(Endpoints.schedules, regular(medication, day))
        phone.api.call(Endpoints.saveIntakeException, IntakeExceptionInput(medication, "$day", "08:00", taken = false, baseRev = 0))
        phone.sync()
        phone.line.down = false
        assertNull(phone.sync().problem)
        assertEquals(listOf("08:00" to null, "22:00" to 10.0), webIntakes(medication, day))

        // Paused in the web app for two days, while the phone notes another dose on the day before.
        val path = mapOf("id" to medication)
        val rev = web.call(Endpoints.scheduleList, Unit).filter { it.medicationDefId == medication }.maxOf { it.rev }
        web.call(Endpoints.stopMedication, ScheduleStopInput(rev, resumeOn = "${day.plusDays(4)}", at = at(day.plusDays(2), 12)), path)
        phone.api.call(Endpoints.saveIntakeException, IntakeExceptionInput(medication, "${day.plusDays(1)}", "22:00", taken = true, dose = 5.0, baseRev = 0))
        assertNull(phone.sync().problem)
        assertEquals(emptyList(), phone.state.issues)
        val expected = listOf(
            listOf("08:00" to null, "22:00" to 10.0), listOf("08:00" to 10.0, "22:00" to 5.0), listOf("08:00" to 10.0), emptyList(), listOf("08:00" to 10.0, "22:00" to 10.0),
        )
        assertEquals(expected, (0L..4L).map { phone.api.intakes(medication, day.plusDays(it)) })
        assertEquals(expected, (0L..4L).map { webIntakes(medication, day.plusDays(it)) })
    }

    @Test
    fun `two plans for the same days are asked, correcting one of them settles it`(): Unit = runBlocking {
        val day = july(14)
        val medication = web.call(Endpoints.medications.create, MedicationDefInput("Twice ${Ids.newId().take(8)}")).id
        val phone = phone("twice")
        web.call(Endpoints.schedules.create, regular(medication, day, day.plusDays(1)))
        val mine = phone.api.create(Endpoints.schedules, regular(medication, day, dose = 20.0))
        val issue = phone.sync().issues.single()
        assertEquals("medication_schedules" to ErrorCodes.SCHEDULE_OVERLAP, issue.table.name to issue.code)
        assertEquals(10.0, webIntakes(medication, day).first().second)

        // The phone shows both; its own begins after the other one.
        val current = phone.api.get(Endpoints.scheduleList).single { it.id == mine.id }
        phone.api.update(Endpoints.schedules, mine.id, regular(medication, day.plusDays(2), dose = 20.0).copy(id = null, baseRev = current.rev), System.currentTimeMillis())
        assertNull(phone.sync().problem)
        assertEquals(emptyList(), phone.state.issues)
        for (intakes in listOf((0L..2L).map { phone.api.intakes(medication, day.plusDays(it)) }, (0L..2L).map { webIntakes(medication, day.plusDays(it)) })) {
            assertEquals(listOf<Double?>(10.0, 10.0, 20.0), intakes.map { it.last().second })
        }
    }

    @Test
    fun `after a restored backup the phone waits, then either side can win`(): Unit = runBlocking {
        val day = july(4)
        web.call(Endpoints.drinks.create, drink(day, 100))
        val joins = phone("joins")
        val follows = phone("follows")
        val backup = web.call(Endpoints.createBackup, Unit)
        joins.api.create(Endpoints.drinks, drink(day, 200))
        assertNull(joins.sync().problem)
        assertNull(follows.sync().problem)
        assertEquals(listOf(100, 200), follows.api.drinks(day).map { it.volumeMl })

        web.call(Endpoints.restoreBackup, Unit, mapOf("name" to backup.name))
        assertEquals(listOf(100), webDrinks(day).map { it.volumeMl })
        for (phone in listOf(joins, follows)) {
            val problem = phone.sync().problem
            assertTrue(problem is Problem.Server && problem.dataReplaced, "$problem")
            assertEquals(listOf(100, 200), phone.api.drinks(day).map { it.volumeMl }, "nothing changes by itself")
        }

        // One takes the server's state; what it had stays as the previous state.
        follows.store.replace(follows.database, ServerLoad(follows.store, follows.line).load())
        assertNull(follows.sync().problem)
        assertEquals(listOf(100), follows.api.drinks(day).map { it.volumeMl })
        assertTrue(follows.store.previous.isFile)

        // The other joins both: what the server lost comes back, for everyone.
        assertEquals(Decision.Done, withContext(main) { joins.engine.startOver() })
        assertNull(joins.sync().problem)
        assertEquals(listOf(100, 200), webDrinks(day).map { it.volumeMl })
        assertNull(follows.sync().problem)
        assertEquals(listOf(100, 200), follows.api.drinks(day).map { it.volumeMl })
    }

    @Test
    fun `a phone disconnected in the web app keeps its data and says so`(): Unit = runBlocking {
        val day = july(5)
        val phone = phone("revoked")
        phone.api.create(Endpoints.drinks, drink(day, 100))
        web.call(Endpoints.revokeDevice, Unit, mapOf("id" to phone.deviceId))
        val problem = phone.sync().problem
        assertTrue(problem is Problem.Server && problem.pairingInvalid, "$problem")
        assertEquals(listOf(100), phone.api.drinks(day).map { it.volumeMl })
        assertEquals(1, phone.state.pending)
        assertEquals(emptyList(), webDrinks(day))
    }
}
