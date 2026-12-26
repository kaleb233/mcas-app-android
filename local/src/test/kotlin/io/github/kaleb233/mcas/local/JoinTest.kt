package io.github.kaleb233.mcas.local

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.SQLiteException
import com.mcas.core.Ids
import com.mcas.core.SeedCatalog
import com.mcas.core.api.DrinkInput
import com.mcas.core.api.Endpoint
import com.mcas.core.api.Endpoints
import com.mcas.core.api.EpisodeInput
import com.mcas.core.api.FoodInput
import com.mcas.core.api.MealInput
import com.mcas.core.api.MedicationDefInput
import com.mcas.core.api.ProfileInput
import com.mcas.core.api.ScheduleInput
import com.mcas.core.api.SymptomEntryInput
import com.mcas.core.api.TrialInput
import com.mcas.core.api.TrialStartInput
import com.mcas.core.api.UsualMealInput
import com.mcas.core.store.RowStore
import com.mcas.core.store.Sql
import com.mcas.core.store.query
import com.mcas.core.store.string
import com.mcas.core.sync.PhoneSync
import com.mcas.core.sync.SyncQuestion
import com.mcas.core.sync.SyncSide
import com.mcas.core.sync.SyncTables
import io.github.kaleb233.mcas.client.LocalReason
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.create
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.client.update
import java.io.File
import java.time.LocalDate
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A storage with a broken part, just where these [files] lie. */
private class UnreadableDriver(private vararg val files: File) : SQLiteDriver by driver {
    override fun open(fileName: String): SQLiteConnection =
        if (files.any { it.path == fileName }) throw SQLiteException("Error code: 10, message: disk I/O error") else driver.open(fileName)
}

/**
 * A phone that kept its data to itself joins a server that has data of its own (phase 3e-3): what the person sees
 * before, what both have afterwards, and that it can be cut off after every single message.
 */
class JoinTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val now = 1_795_132_800_000L // 2026-11-20T00:00:00Z
    private val today = LocalDate.of(2026, 11, 20)
    private val scopes = mutableListOf<CoroutineScope>()

    @After
    fun close() = scopes.forEach { it.cancel() }

    private fun server(name: String = "server") = InProcessServer(folder.newFolder(name), driver, { now }, berlin)

    /** The phone's files in [dir]; every [open] is a new start of the app. */
    private inner class Phone(val dir: File) {
        val store = LocalStore(dir, driver) { now }
        lateinit var database: LocalDatabase

        val api: McasApi get() = LocalApi(database, { now }, { berlin }, Dispatchers.Unconfined)

        fun open() = apply { database = if (store.exists()) store.open() else store.create() }

        /** One sync as the app does it, by an engine that knows nothing of the one before. */
        suspend fun sync(network: McasApi): SyncState {
            val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob()).also { scopes += it }
            val engine = SyncEngine(database, network, scope, { now }, Dispatchers.Unconfined, { berlin })
            engine.now().join()
            return engine.state.value.also { scope.cancel() }
        }

        fun answerAll(side: SyncSide) = PhoneSync(database.forSync, RowStore({ now }, database)) { }.answerAll(side)

        suspend fun preview(network: McasApi) = JoinPreview.load(database, api, network, today, { now }, Dispatchers.Unconfined)
    }

    private fun phone(name: String = "phone") = Phone(folder.newFolder(name)).open()

    private fun at(day: String, hour: Int): Long = LocalDate.parse(day).atTime(hour, 0).atZone(berlin).toInstant().toEpochMilli()

    /** Ten days of entries, each with some [drinks], as someone makes them who starts on the phone alone; ids are fixed, so runs can be compared. */
    private suspend fun fillPhone(api: McasApi, drinks: Int = 1) {
        val rice = api.create(Endpoints.foods, FoodInput(name = "Reis", tolerance = "SAFE", id = id("p-rice")))
        val quinoa = api.create(Endpoints.foods, FoodInput(name = "Quinoa", id = id("p-quinoa")))
        val medication = api.create(Endpoints.medications, MedicationDefInput(name = "cetirizin ", unit = "mg", defaultDose = 10.0, id = id("p-med")))
        api.create(Endpoints.schedules, ScheduleInput(medicationDefId = medication.id, startDate = "2026-11-10", dose = 10.0, times = listOf("08:00"), id = id("p-phase")))
        api.create(Endpoints.usualMeals, UsualMealInput(name = "Frühstück", time = "08:00", foodIds = listOf(rice.id), id = id("p-usual")))
        for (index in 10..19) {
            val day = "2026-11-$index"
            for (n in 0 until drinks) api.create(Endpoints.drinks, DrinkInput(date = day, timestamp = at(day, 9) + n * 60_000, volumeMl = 200 + index, id = id("p-drink-$index-$n")))
            api.create(Endpoints.meals, MealInput(date = day, timestamp = at(day, 12), foodIds = listOf(rice.id, quinoa.id), id = id("p-meal-$index")))
            api.checkIn(day, energy = 2)
        }
        val episode = api.create(Endpoints.episodes, EpisodeInput(date = "2026-11-15", startTime = at("2026-11-15", 14), grade = 2, suspectedFoodIds = listOf(quinoa.id), id = id("p-episode")))
        api.create(
            Endpoints.symptomEntries,
            SymptomEntryInput(symptomDefId = Ids.symptomId(SeedCatalog.symptoms.first().key), date = "2026-11-15", timestamp = at("2026-11-15", 14), severity = 2, episodeId = episode.id, id = id("p-symptom")),
        )
        api.create(
            Endpoints.trials,
            TrialInput("FOOD", foodItemId = quinoa.id, startDate = "2026-11-12", endDate = "2026-11-14", id = id("p-trial"), start = TrialStartInput()),
        )
        api.call(Endpoints.saveProfile, profile(bloodType = "0+", notes = "Handy"))
    }

    /** Months of entries on the server, some of them on the same days. */
    private suspend fun fillServer(api: McasApi) {
        val rice = api.create(Endpoints.foods, FoodInput(name = "reis", notes = "Web", id = id("s-rice")))
        val medication = api.create(Endpoints.medications, MedicationDefInput(name = "Cetirizin", unit = "mg", defaultDose = 10.0, id = id("s-med")))
        api.create(Endpoints.schedules, ScheduleInput(medicationDefId = medication.id, startDate = "2026-09-01", endDate = "2026-10-31", dose = 5.0, times = listOf("08:00"), id = id("s-phase")))
        for (index in 1..30) {
            val day = LocalDate.of(2026, 10, 17).plusDays(index.toLong()).toString()
            api.create(Endpoints.drinks, DrinkInput(date = day, timestamp = at(day, 10), volumeMl = 300 + index, id = id("s-drink-$index")))
            api.create(Endpoints.meals, MealInput(date = day, timestamp = at(day, 18), foodIds = listOf(rice.id), id = id("s-meal-$index")))
            api.checkIn(day, energy = if (index % 2 == 0) 2 else 1, weight = 60.0)
        }
        api.call(Endpoints.saveProfile, profile(name = "Erika Muster", notes = "Web"))
    }

    private fun id(name: String): String = UUID.nameUUIDFromBytes(name.toByteArray()).toString()

    private suspend fun McasApi.checkIn(day: String, energy: Int, weight: Double? = null) = call(
        Endpoints.patchDailyLog,
        buildJsonObject {
            put("energyLevel", energy)
            weight?.let { put("weightMorningKg", it) }
        },
        mapOf("date" to day),
    )

    private fun profile(name: String? = null, bloodType: String? = null, notes: String? = null) = ProfileInput(
        name, birthDate = null, bloodType, diagnoses = emptyList(), intolerances = emptyList(), emergencyMeds = emptyList(), contacts = emptyList(),
        doctors = emptyList(), emergencyPlan = null, emergencyPlanAuthor = null, emergencyPlanDate = null, anesthesiaNotes = null, notes, baseRev = 0,
    )

    /** What a side has: every live row of every synced table with its content, without the bookkeeping of its own. */
    private fun contentOf(sql: Sql): Map<String, List<String>> = SyncTables.all.associate { table ->
        val columns = table.fields.filter { it != "foodIds" || table.name == "usual_meals" }
        table.name to sql.query("SELECT id, ${columns.joinToString()} FROM ${table.name} WHERE deleted = 0 ORDER BY id") { row ->
            (1..columns.size + 1).joinToString("|") { row.getString(it).toString() }
        }
    } + ("meal_food_cross_ref" to sql.query("SELECT mealEntryId, foodItemId FROM meal_food_cross_ref ORDER BY 1, 2") { "${it.string(1)}|${it.string(2)}" })

    private fun assertInStep(phone: Phone, server: InProcessServer, message: String = "") {
        val (here, there) = phone.database.read(::contentOf) to server.read(::contentOf)
        for (table in here.keys) assertEquals(there[table], here[table], "$message $table")
    }

    @Test
    fun `the person sees what is on both sides before anything happens`(): Unit = runBlocking {
        server().use { server ->
            fillServer(server.web)
            val phone = phone()
            fillPhone(phone.api)
            val before = server.read(::contentOf) to phone.database.read(::contentOf)
            val preview = phone.preview(server.api())
            assertEquals(HeldDays(10, LocalDate.of(2026, 11, 10), LocalDate.of(2026, 11, 19)), preview.phone)
            assertEquals(HeldDays(30, LocalDate.of(2026, 10, 18), LocalDate.of(2026, 11, 16)), preview.server)
            assertEquals(Triple(7, false, false), Triple(preview.both, preview.known, preview.same))
            assertEquals(before, server.read(::contentOf) to phone.database.read(::contentOf), "only looked at")
            assertFalse(phone.store.isSynced(phone.database))

            val empty = phone("empty")
            assertEquals(HeldDays(0, null, null), empty.preview(server.api()).phone)
        }
    }

    @Test
    fun `both have the same afterwards, and what contradicts is asked`(): Unit = runBlocking {
        server().use { server ->
            fillServer(server.web)
            val phone = phone()
            fillPhone(phone.api)
            val alone = phone.database.read(::contentOf)
            phone.store.startSync(phone.database, anew = true)
            assertTrue(phone.store.isSynced(phone.database))
            val state = phone.sync(server.api())
            assertNull(state.problem)
            assertEquals(0, state.pending)

            // On every other day of those both have, they disagree about the energy; the profile's notes differ.
            assertEquals(mapOf("daily_logs" to 3, "profile" to 1), state.issues.groupingBy { it.table.name }.eachCount())
            phone.answerAll(SyncSide.PHONE)
            assertEquals(emptyList(), phone.sync(server.api()).issues)
            assertInStep(phone, server)

            val catalog = server.web.get(Endpoints.catalog)
            assertEquals(listOf("Quinoa", "reis"), catalog.foods.map { it.name }.sorted(), "one of each name, spelled as on the server")
            assertEquals("SAFE" to "Web", catalog.foods.single { it.name == "reis" }.let { it.tolerance to it.notes }, "with what both knew about it")
            assertEquals(listOf("Cetirizin"), catalog.medications.map { it.name })
            assertEquals(listOf(id("s-rice")), catalog.usualMeals.single().foodIds)
            assertEquals(setOf(id("p-phase"), id("s-phase")), server.web.get(Endpoints.scheduleList).map { it.id }.toSet())
            val both = server.web.get(Endpoints.day, path = mapOf("date" to "2026-11-15"))
            assertEquals(listOf(215, 329), both.drinks.map { it.volumeMl }.sorted(), "everything of both stays")
            assertEquals(setOf(setOf(id("s-rice"), id("p-quinoa")), setOf(id("s-rice"))), both.meals.map { it.foodIds.toSet() }.toSet())
            assertEquals(listOf(id("p-episode")), both.episodes.map { it.id })
            assertEquals(listOf("Erika Muster", "0+", "Handy"), server.web.get(Endpoints.profile).let { listOf(it.name, it.bloodType, it.notes) })

            // The state before is kept, and comes back once the phone is on its own again.
            assertTrue(phone.store.previousIsAlone())
            phone.store.setSynced(phone.database, false)
            phone.store.undoRestore(phone.database)
            assertEquals(alone, phone.database.read(::contentOf))
            assertFalse(phone.store.isSynced(phone.database))
        }
    }

    @Test
    fun `cut off after every single message, the next start goes on without doubles`(): Unit = runBlocking {
        val filledServer = server().use { server ->
            fillServer(server.web)
            server.backup()
        }
        // More than one message takes.
        val filledPhone = phone().run {
            fillPhone(api, drinks = 20)
            database.close()
            store.file.readBytes()
        }

        /** Joins, losing the connection at the message [cut]: before it arrives, or its answer on the way back. */
        suspend fun join(cut: Int?, answer: Boolean, name: String): Pair<Map<String, List<String>>, Int> = server("server-$name").use { server ->
            server.restore(filledServer)
            server.pageSize = 60
            val phone = Phone(folder.newFolder("phone-$name"))
            phone.store.file.writeBytes(filledPhone)
            phone.open()
            phone.store.startSync(phone.database, anew = true)
            val network = server.api()
            var messages = 0
            val lose: suspend (Endpoint<*, *>) -> Unit = { endpoint ->
                if (endpoint === Endpoints.syncChanges || endpoint === Endpoints.syncPush) {
                    if (++messages == cut) throw McasException(Problem.ConnectionLost)
                }
            }
            if (answer) network.after = lose else network.before = lose
            val first = phone.sync(network)
            assertEquals(if (cut != null && cut <= messages && messages == cut) Problem.ConnectionLost else null, first.problem, name)
            // The app was stopped there; the next start opens the database and syncs again.
            phone.database.close()
            phone.open()
            assertTrue(phone.store.isSynced(phone.database))
            network.before = {}
            network.after = {}
            assertNull(phone.sync(network).problem, name)
            phone.answerAll(SyncSide.PHONE)
            assertEquals(emptyList(), phone.sync(network).issues, name)
            assertInStep(phone, server, name)
            phone.database.close()
            server.read(::contentOf) to messages
        }

        val (whole, messages) = join(null, answer = false, "whole")
        assertTrue(messages >= 7, "several pages and several batches: $messages")
        for (cut in 1..messages) {
            assertEquals(whole, join(cut, answer = false, "before-$cut").first, "lost message $cut")
            assertEquals(whole, join(cut, answer = true, "after-$cut").first, "lost answer $cut")
        }
    }

    @Test
    fun `the same server again goes on where both parted`(): Unit = runBlocking {
        server().use { server ->
            fillServer(server.web)
            val phone = phone()
            fillPhone(phone.api)
            phone.store.startSync(phone.database, anew = true)
            phone.sync(server.api())
            phone.answerAll(SyncSide.PHONE)
            phone.sync(server.api())

            // Without the server for a while; both go on, also with the same entry.
            phone.store.setSynced(phone.database, false)
            val drink = phone.api.get(Endpoints.day, path = mapOf("date" to "2026-11-19")).drinks.single()
            phone.api.update(Endpoints.drinks, drink.id, DrinkInput(date = drink.date, timestamp = drink.timestamp, volumeMl = 1, baseRev = drink.rev), now)
            phone.api.create(Endpoints.drinks, drink("2026-11-20", 2))
            server.web.create(Endpoints.drinks, drink("2026-11-20", 3))

            // Paired again, as another device to the server.
            val network = server.api("device-2")
            val preview = phone.preview(network)
            assertTrue(preview.known)
            phone.store.startSync(phone.database, anew = !preview.known)
            val calls = network.calls.size
            val state = phone.sync(network)
            assertEquals(emptyList(), state.issues)
            assertNull(state.problem)
            assertTrue(network.calls.size - calls <= 5, "only what is new travels: ${network.calls.drop(calls)}")
            assertInStep(phone, server)
            assertEquals(listOf(2, 3), server.web.get(Endpoints.day, path = mapOf("date" to "2026-11-20")).drinks.map { it.volumeMl }.sorted())
            assertEquals(listOf(1), server.web.get(Endpoints.day, path = mapOf("date" to "2026-11-19")).drinks.map { it.volumeMl })
        }
    }

    @Test
    fun `what the person has brought back does not go again without a word`(): Unit = runBlocking {
        server().use { server ->
            val phone = phone()
            val (gone, changed) = listOf(1, 2).map { phone.api.create(Endpoints.drinks, drink("2026-11-19", it)) }
            phone.store.startSync(phone.database, anew = true)
            phone.sync(server.api())
            // The daily backup while both are in step; after it one entry is deleted and one put right.
            val backup = File(folder.root, "backup.db").also { file -> phone.store.backupCopy(phone.database).let { it.copyTo(file); phone.store.discardCopy(it) } }
            phone.api.call(Endpoints.drinks.delete, Unit, mapOf("id" to gone.id), mapOf("baseRev" to "${gone.rev}"))
            val current = phone.api.get(Endpoints.day, path = mapOf("date" to "2026-11-19")).drinks.single()
            phone.api.update(Endpoints.drinks, changed.id, DrinkInput(date = current.date, timestamp = current.timestamp, volumeMl = 9, baseRev = current.rev), now)
            assertEquals(0, phone.sync(server.api()).pending)

            // Without the server the person wants the older state back, and later the server again.
            phone.store.setSynced(phone.database, false)
            val prepared = assertIs<LocalStore.RestoreCheck.Ready>(phone.store.prepareRestore(backup.inputStream())).prepared
            phone.store.restore(phone.database, prepared)
            val preview = phone.preview(server.api("device-2"))
            assertEquals(false to true, preview.known to preview.same, "nothing goes on from back then, but the entries are the same")
            phone.store.startSync(phone.database, anew = !preview.known)
            val state = phone.sync(server.api("device-2"))
            assertNull(state.problem)
            assertEquals(mapOf(gone.id to SyncQuestion.DELETED_ON_SERVER, changed.id to null), state.issues.associate { it.id to it.question })
            assertEquals(listOf(1, 2), phone.api.get(Endpoints.day, path = mapOf("date" to "2026-11-19")).drinks.map { it.volumeMl }.sorted())
            phone.answerAll(SyncSide.PHONE)
            assertEquals(emptyList(), phone.sync(server.api("device-2")).issues)
            assertInStep(phone, server)
        }
    }

    @Test
    fun `the state from before is not given up for a file nobody can read`(): Unit = runBlocking {
        server().use { server ->
            fillServer(server.web)
            val phone = phone()
            fillPhone(phone.api)
            val alone = phone.database.read(::contentOf)
            phone.store.startSync(phone.database, anew = true)
            phone.database.close()
            // Damaged before the first sync came through: the phone's own entries are only in the state from before.
            phone.store.file.writeBytes(ByteArray(8_192) { 1 })
            assertEquals(LocalReason.Damaged, assertFailsWith<LocalStoreException> { phone.store.open() }.problem.reason)
            phone.database = phone.store.adopt(ServerLoad(phone.store, server.api(), { now }, Dispatchers.Unconfined).load())
            assertInStep(phone, server)
            assertTrue(phone.store.previousIsAlone())
            phone.store.setSynced(phone.database, false)
            phone.store.undoRestore(phone.database)
            assertEquals(alone, phone.database.read(::contentOf))

            // The same if the storage itself cannot be read: that is no reason to give up the state from before, nor to refuse the way out,
            // not even if that state cannot be looked at just then.
            for (unreadable in listOf(listOf(phone.store.file), listOf(phone.store.file, phone.store.previous))) {
                phone.store.startSync(phone.database, anew = true)
                phone.database.close()
                val failing = LocalStore(phone.dir, UnreadableDriver(*unreadable.toTypedArray())) { now }
                assertEquals(LocalReason.Failed, assertFailsWith<LocalStoreException> { failing.open() }.problem.reason)
                val loaded = ServerLoad(failing, server.api(), { now }, Dispatchers.Unconfined).load()
                runCatching { failing.adopt(loaded) }
                assertTrue(phone.store.previousIsAlone(), "$unreadable")
                phone.database = phone.store.open()
                assertInStep(phone, server)
                phone.store.setSynced(phone.database, false)
                phone.store.undoRestore(phone.database)
                assertEquals(alone, phone.database.read(::contentOf))
            }

            // Without anything better, the file nobody can read is what is kept.
            phone.database.close()
            phone.store.file.writeBytes(ByteArray(8_192) { 2 })
            phone.store.previous.writeBytes(ByteArray(8_192) { 1 })
            phone.database = phone.store.adopt(ServerLoad(phone.store, server.api(), { now }, Dispatchers.Unconfined).load())
            assertEquals(2, phone.store.previous.readBytes().first().toInt())
        }
    }

    @Test
    fun `a backup on its way outlives the change, and an old journal spoils nothing`(): Unit = runBlocking {
        val phone = phone()
        fillPhone(phone.api)
        val copy = phone.store.backupCopy(phone.database)
        val left = File(copy.parentFile, "backup-0.db").apply { writeText("of a backup the app did not finish") }
        // Left behind by a state that was put aside with it.
        File(phone.store.previous.path + "-journal").writeBytes(ByteArray(1_024) { 7 })
        phone.store.startSync(phone.database, anew = true)
        phone.database.close()
        phone.open()
        assertEquals(true to false, copy.isFile to left.exists())
        assertTrue(phone.store.previousIsAlone())
        assertFalse(File(phone.store.previous.path + "-journal").exists())
        phone.store.discardCopy(copy)
        assertFalse(copy.exists())
    }

    @Test
    fun `another server gets everything, also what came from the first`(): Unit = runBlocking {
        server("first").use { first ->
            fillServer(first.web)
            val phone = phone()
            fillPhone(phone.api)
            phone.store.startSync(phone.database, anew = true)
            phone.sync(first.api())
            phone.answerAll(SyncSide.PHONE)
            phone.sync(first.api())
            phone.store.setSynced(phone.database, false)

            server("second").use { second ->
                second.web.create(Endpoints.foods, FoodInput(name = "Reis", id = id("other-rice")))
                second.web.create(Endpoints.drinks, drink("2026-11-19", 5))
                val preview = phone.preview(second.api())
                assertFalse(preview.known)
                assertEquals(1 to 1, preview.server.count to preview.both)
                phone.store.startSync(phone.database, anew = true)
                val state = phone.sync(second.api())
                assertNull(state.problem)
                assertEquals(emptyList(), state.issues)
                assertInStep(phone, second)
                assertEquals(listOf("Quinoa", "Reis"), second.web.get(Endpoints.catalog).foods.map { it.name }.sorted())
                assertEquals(HeldDays(33, LocalDate.of(2026, 10, 18), LocalDate.of(2026, 11, 19)), phone.preview(second.api()).server)
            }
        }
    }

    @Test
    fun `a server that is too old or gone says so, and nothing is noted`(): Unit = runBlocking {
        server().use { server ->
            val phone = phone()
            server.revision = 5
            val problem = assertFailsWith<McasException> { phone.preview(server.api()) }.problem
            assertEquals(6, assertIs<Problem.Incompatible>(problem).needed)
            val network = server.api().apply { down = Problem.Unreachable }
            assertEquals(Problem.Unreachable, assertFailsWith<McasException> { phone.preview(network) }.problem)
            assertFalse(phone.store.isSynced(phone.database))
            assertFalse(phone.store.previous.exists())
            // Joined meanwhile: the database this look was for is closed.
            phone.database.close()
            assertIs<Problem.Local>(assertFailsWith<McasException> { phone.preview(server.apply { revision = 6 }.api()) }.problem)
        }
    }
}
