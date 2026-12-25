package io.github.kaleb233.mcas

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mcas.core.Ids
import com.mcas.core.SeedCatalog
import com.mcas.core.api.DrinkInput
import com.mcas.core.api.Endpoints
import com.mcas.core.api.EpisodeInput
import com.mcas.core.api.ErrorCodes
import com.mcas.core.api.FoodInput
import com.mcas.core.api.IntakeExceptionInput
import com.mcas.core.api.MealInput
import com.mcas.core.api.MedicationDefInput
import com.mcas.core.api.ScheduleInput
import com.mcas.core.api.ScheduleStopInput
import com.mcas.core.store.Migrations
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.create
import io.github.kaleb233.mcas.client.delete
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.local.LocalApi
import io.github.kaleb233.mcas.local.LocalStore
import io.github.kaleb233.mcas.local.Refusal
import io.github.kaleb233.mcas.ui.profile.toInput
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Standalone mode on a real Android (the CI's emulator with the oldest Android the app supports): the bundled SQLite
 * loads from the APK, core's migrations come from its resources, and what the server's SQLite does (`json_each`,
 * UPSERT, `VACUUM INTO`) works here too. The JVM tests of `:local` run the same code on the computer's build of the
 * library; only this test runs it on Android. Names without spaces: Android 10 cannot load such method names.
 */
@RunWith(AndroidJUnit4::class)
class StandaloneDeviceTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val day = LocalDate.of(2026, 11, 19)
    private lateinit var dir: File

    private fun at(hour: Int): Long = day.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

    private fun store() = LocalStore(dir, BundledSQLiteDriver())

    private suspend fun McasApi.drinks(): List<Int> = get(Endpoints.day, path = mapOf("date" to day.toString())).drinks.map { it.volumeMl }

    private suspend fun McasApi.drink(volume: Int) =
        create(Endpoints.drinks, DrinkInput(date = day.toString(), timestamp = at(9), volumeMl = volume, id = Ids.newId()))

    @Before
    fun setUp() {
        dir = File(InstrumentationRegistry.getInstrumentation().targetContext.noBackupFilesDir, "device-test")
        dir.deleteRecursively()
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    @Test
    fun journalRunsOnThePhonesOwnDatabase(): Unit = runBlocking {
        val store = store()
        assertTrue(store.available(), "the bundled SQLite loads on this phone")
        store.create().use { db ->
            val api = LocalApi(db, zone = { zone })
            assertEquals(SeedCatalog.symptoms.size, api.get(Endpoints.catalog).symptoms.size, "the built-in symptoms")

            val input = DrinkInput(date = day.toString(), timestamp = at(9), volumeMl = 250, id = Ids.newId())
            val drink = api.create(Endpoints.drinks, input)
            assertEquals(drink, api.create(Endpoints.drinks, input), "a repeated create gives the stored row")

            // A food in a meal and one only suspected in a reaction: both in use (the suspects need json_each).
            val eaten = api.create(Endpoints.foods, FoodInput(name = "Rice", id = Ids.newId()))
            val suspected = api.create(Endpoints.foods, FoodInput(name = "Tomato", id = Ids.newId()))
            api.create(Endpoints.meals, MealInput(date = day.toString(), timestamp = at(12), foodIds = listOf(eaten.id), id = Ids.newId()))
            api.create(
                Endpoints.episodes,
                EpisodeInput(date = day.toString(), startTime = at(14), grade = 2, suspectedFoodIds = listOf(suspected.id), id = Ids.newId()),
            )
            for (food in listOf(eaten, suspected)) {
                val problem = assertFailsWith<McasException> { api.delete(Endpoints.foods, food.id, food.rev, System.currentTimeMillis()) }.problem
                assertEquals(ErrorCodes.IN_USE, assertIs<Problem.Server>(problem).code)
            }

            // The profile is a single row written with UPSERT.
            val profile = api.get(Endpoints.profile)
            val saved = api.call(Endpoints.saveProfile, profile.toInput().copy(name = "Alex Example"), editedAt = System.currentTimeMillis()).value
            assertEquals("Alex Example", saved.name)

            val detail = api.get(Endpoints.day, path = mapOf("date" to day.toString()))
            assertEquals(listOf(250), detail.drinks.map { it.volumeMl })
            assertEquals(listOf(listOf(eaten.id)), detail.meals.map { it.foodIds })
        }

        // Written for good: the next start opens the same data.
        store().open().use { db ->
            assertEquals(Migrations.LATEST, db.read { Migrations.version(it) })
            assertEquals(listOf(250), LocalApi(db, zone = { zone }).drinks())
        }
    }

    /** Phases with clock times, what follows from them for a day, and one switched off at noon. */
    @Test
    fun regularMedicationCountsWithoutEntries(): Unit = runBlocking {
        store().create().use { db ->
            val api = LocalApi(db, zone = { zone })
            suspend fun intakes(date: LocalDate) = api.get(Endpoints.day, path = mapOf("date" to date.toString())).standing.map { it.time to it.dose }
            val medication = api.create(Endpoints.medications, MedicationDefInput(name = "Cetirizine", id = Ids.newId()))
            val phase = api.create(
                Endpoints.schedules,
                ScheduleInput(medication.id, day.minusDays(3).toString(), dose = 10.0, times = listOf("22:00", "08:00"), countsFrom = at(0), id = Ids.newId()),
            )
            assertEquals(emptyList(), intakes(day.minusDays(1)))
            assertEquals(listOf<Pair<String, Double?>>("08:00" to 10.0, "22:00" to 10.0), intakes(day))

            api.call(Endpoints.saveIntakeException, IntakeExceptionInput(medication.id, day.toString(), "08:00", taken = false, baseRev = 0))
            api.call(Endpoints.stopMedication, ScheduleStopInput(phase.rev, at = at(12)), mapOf("id" to medication.id))
            assertEquals(listOf<Pair<String, Double?>>("08:00" to null), intakes(day))
            val problem = assertFailsWith<McasException> { api.delete(Endpoints.medications, medication.id, medication.rev, System.currentTimeMillis()) }.problem
            assertEquals(ErrorCodes.IN_USE, assertIs<Problem.Server>(problem).code)
        }
    }

    @Test
    fun backupsAreCheckedBeforeTheyReplaceTheData(): Unit = runBlocking {
        val store = store()
        store.create().use { db ->
            val api = LocalApi(db, zone = { zone })
            api.drink(250)

            // A backup as the app writes it: a consistent copy (VACUUM INTO), checked like a chosen file.
            val copy = store.backupCopy(db)
            val prepared = try {
                assertIs<LocalStore.RestoreCheck.Ready>(copy.inputStream().use { store.prepareRestore(it) }).prepared
            } finally {
                store.discardCopy(copy)
            }
            assertEquals(1, prepared.summary.entries)
            assertEquals(day.toString(), prepared.summary.newestDay)

            api.drink(500)
            store.restore(db, prepared)
            assertEquals(listOf(250), api.drinks(), "the backup's state")
            store.undoRestore(db)
            assertEquals(listOf(250, 500), api.drinks().sorted(), "the state before the restore is back")

            val noise = Random(7).nextBytes(16_384)
            assertEquals(Refusal.NotABackup, assertIs<LocalStore.RestoreCheck.Refused>(store.prepareRestore(noise.inputStream())).reason)
        }
    }
}
