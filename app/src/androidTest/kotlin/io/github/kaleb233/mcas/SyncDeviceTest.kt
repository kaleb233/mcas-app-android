package io.github.kaleb233.mcas

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mcas.core.api.DrinkInput
import com.mcas.core.api.Endpoints
import com.mcas.core.contract.SyncContract
import com.mcas.core.sync.SyncAnswer
import com.mcas.core.sync.SyncSide
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.create
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.client.update
import io.github.kaleb233.mcas.local.Decision
import io.github.kaleb233.mcas.local.InProcessServer
import io.github.kaleb233.mcas.local.JoinPreview
import io.github.kaleb233.mcas.local.LocalApi
import io.github.kaleb233.mcas.local.LocalStore
import io.github.kaleb233.mcas.local.ServerLoad
import io.github.kaleb233.mcas.local.SyncEngine
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The sync on a real Android (the CI's emulator with the oldest Android the app supports), both sides on databases of
 * the bundled SQLite. Names without spaces: Android 10 cannot load such method names.
 */
@RunWith(AndroidJUnit4::class)
class SyncDeviceTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val day = "2026-11-19"
    private lateinit var dir: File

    @Before
    fun setUp() {
        dir = File(InstrumentationRegistry.getInstrumentation().targetContext.noBackupFilesDir, "sync-test")
        dir.deleteRecursively()
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    /** Every case of core's contract, and a few random histories of each kind. */
    @Test
    fun syncKeepsItsContractOnAndroid() {
        val databases = List(SyncContract.DATABASES) { LocalStore(File(dir, "$it"), BundledSQLiteDriver()).create() }
        try {
            val failures = SyncContract.cases.mapNotNull { case -> runCatching { case.check(databases) }.exceptionOrNull()?.let { "${case.name}: $it" } } +
                SyncContract.histories.flatMap { SyncContract.play(databases, it, seed = 1_000, runs = 2).failures }
            assertEquals(emptyList(), failures)
        } finally {
            databases.forEach { it.close() }
        }
    }

    /** A phone that kept its data to itself: both sides are shown, joined, and the state before is kept. */
    @Test
    fun aPhoneWithDataOfItsOwnJoins(): Unit = runBlocking {
        val now = System.currentTimeMillis()
        fun drink(volume: Int) = DrinkInput(date = day, timestamp = now - 86_400_000, volumeMl = volume)
        suspend fun McasApi.drinks() = get(Endpoints.day, path = mapOf("date" to day)).drinks.map { it.volumeMl }.sorted()

        InProcessServer(File(dir, "server"), BundledSQLiteDriver(), System::currentTimeMillis, zone).use { server ->
            server.web.create(Endpoints.drinks, drink(100))
            val store = LocalStore(File(dir, "phone"), BundledSQLiteDriver())
            store.create().use { database ->
                val phone = LocalApi(database, zone = { zone })
                phone.create(Endpoints.drinks, drink(200))
                val preview = JoinPreview.load(database, phone, server.api(), LocalDate.parse(day))
                assertEquals(Triple(1, 1, 1), Triple(preview.phone.count, preview.server.count, preview.both))
                store.startSync(database, anew = !preview.known)
                val engine = SyncEngine(database, server.api(), this)
                try {
                    engine.now().join()
                    assertEquals(null, engine.state.value.problem)
                    for (side in listOf(phone, server.web)) assertEquals(listOf(100, 200), side.drinks())
                    assertEquals(true, store.previousIsAlone())
                } finally {
                    engine.pause()
                    coroutineContext[kotlinx.coroutines.Job]!!.children.forEach { it.cancel() }
                }
            }
        }
    }

    /** What the app does: load everything, go on without a connection, sync, answer a question. */
    @Test
    fun phoneAndServerEndUpWithTheSame(): Unit = runBlocking {
        val now = System.currentTimeMillis()
        fun drink(volume: Int, baseRev: Long? = null) = DrinkInput(date = day, timestamp = now - 86_400_000, volumeMl = volume, baseRev = baseRev)
        suspend fun McasApi.drinks() = get(Endpoints.day, path = mapOf("date" to day)).drinks.sortedBy { it.volumeMl }

        InProcessServer(File(dir, "server"), BundledSQLiteDriver(), System::currentTimeMillis, zone).use { server ->
            server.web.create(Endpoints.drinks, drink(100))
            val network = server.api()
            val store = LocalStore(File(dir, "phone"), BundledSQLiteDriver())
            store.adopt(ServerLoad(store, network).load()).use { database ->
                val engine = SyncEngine(database, network, this)
                val phone = LocalApi(database, zone = { zone }, clash = engine.phone)
                try {
                    network.down = Problem.Unreachable
                    phone.create(Endpoints.drinks, drink(200))
                    phone.drinks().first().let { phone.update(Endpoints.drinks, it.id, drink(110, it.rev), System.currentTimeMillis()) }
                    server.web.drinks().single().let { server.web.update(Endpoints.drinks, it.id, drink(120, it.rev), System.currentTimeMillis()) }
                    engine.now().join()
                    assertEquals(Problem.Unreachable, engine.state.value.problem)

                    network.down = null
                    engine.now().join()
                    val issue = engine.state.value.issues.single()
                    assertEquals(Decision.Done, engine.answer(issue, SyncAnswer.Fields(issue.fields.associateWith { SyncSide.PHONE })))
                    engine.now().join()
                    assertEquals(emptyList(), engine.state.value.issues)
                    for (side in listOf(phone, server.web)) assertEquals(listOf(110, 200), side.drinks().map { it.volumeMl })
                } finally {
                    engine.pause()
                    coroutineContext[kotlinx.coroutines.Job]!!.children.forEach { it.cancel() }
                }
            }
        }
    }
}
