package io.github.kaleb233.mcas

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.mcas.core.Ids
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.DailyLogDto
import com.mcas.core.api.DaySummaryDto
import com.mcas.core.api.Endpoint
import com.mcas.core.api.Endpoints
import com.mcas.core.api.EpisodeSummaryDto
import com.mcas.core.api.InfoDto
import com.mcas.core.api.SymptomDefDto
import com.mcas.core.api.TrialGroupDto
import io.github.kaleb233.mcas.client.Answer
import io.github.kaleb233.mcas.client.LiveEvent
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.Pairing
import io.github.kaleb233.mcas.client.TrustMode
import io.github.kaleb233.mcas.data.AppSettings
import io.github.kaleb233.mcas.data.Connectivity
import io.github.kaleb233.mcas.data.LocalConnection
import io.github.kaleb233.mcas.data.PairingStore
import io.github.kaleb233.mcas.data.ReminderSetting
import io.github.kaleb233.mcas.data.RemoteConnection
import io.github.kaleb233.mcas.data.Session
import io.github.kaleb233.mcas.data.SettingsStore
import io.github.kaleb233.mcas.data.StoredPairing
import io.github.kaleb233.mcas.data.ThemeChoice
import io.github.kaleb233.mcas.data.backup.BackupScheduler
import io.github.kaleb233.mcas.data.backup.BackupService
import io.github.kaleb233.mcas.data.backup.BackupStore
import io.github.kaleb233.mcas.data.backup.Documents
import io.github.kaleb233.mcas.data.reminder.Ratings
import io.github.kaleb233.mcas.local.InProcessServer
import io.github.kaleb233.mcas.local.LocalStore
import java.io.File
import java.nio.file.Files
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description

/** One call as the fake server saw it. */
data class Call(val endpoint: Endpoint<*, *>, val input: Any?, val path: Map<String, String>, val query: Map<String, String?>, val editedAt: Long?)

/**
 * A scripted server: each endpoint answers with what [on] registered (a value, an [Answer], or a thrown exception);
 * catalogue and info have defaults. Every call is recorded.
 */
class FakeApi : McasApi {
    val calls = mutableListOf<Call>()
    private val handlers = mutableMapOf<Endpoint<*, *>, suspend (Call) -> Any?>()
    val events = MutableSharedFlow<LiveEvent>()
    var eventsFailure: Throwable? = null

    init {
        on(Endpoints.catalog) { CATALOG }
        on(Endpoints.info) { INFO }
        on(Endpoints.days) { emptyList<DaySummaryDto>() }
        on(Endpoints.trialList) { emptyList<TrialGroupDto>() }
        on(Endpoints.episodeList) { emptyList<EpisodeSummaryDto>() }
    }

    fun on(endpoint: Endpoint<*, *>, answer: suspend (Call) -> Any?) {
        handlers[endpoint] = answer
    }

    fun callsTo(endpoint: Endpoint<*, *>) = calls.filter { it.endpoint === endpoint }

    @Suppress("UNCHECKED_CAST")
    override suspend fun <I, O> call(endpoint: Endpoint<I, O>, input: I, path: Map<String, String>, query: Map<String, String?>, editedAt: Long?): Answer<O> {
        val call = Call(endpoint, input, path, query, editedAt)
        calls += call
        val handler = handlers[endpoint] ?: error("no answer for $endpoint")
        return when (val result = handler(call)) {
            is Throwable -> throw result
            is Answer<*> -> result as Answer<O>
            else -> Answer(result as O)
        }
    }

    override fun events(): Flow<LiveEvent> = eventsFailure?.let { failure -> kotlinx.coroutines.flow.flow { throw failure } } ?: events

    companion object {
        val INFO = InfoDto("MCAS Tracker", "0.0.13", "7", "Europe/Berlin", false, 1_795_650_000_000, 26_214_400, apiVersion = 1, apiRevision = 2)
        val CATALOG = CatalogDto(
            containers = emptyList(),
            foods = emptyList(),
            tags = emptyList(),
            medications = emptyList(),
            symptoms = listOf("flush", "itching", "dyspnea").mapIndexed { index, key ->
                SymptomDefDto(Ids.symptomId(key), key, null, if (key == "dyspnea") "RESPIRATORY" else "SKIN", index, true, 1, 0, 0)
            },
            labTests = emptyList(),
        )
    }
}

class FakeSettings : SettingsStore {
    val state = MutableStateFlow(AppSettings())
    override val settings: Flow<AppSettings> = state

    override suspend fun setTheme(theme: ThemeChoice) {
        state.value = state.value.copy(theme = theme)
    }

    override suspend fun setVitalPosition(position: String) {
        state.value = state.value.copy(vitalPosition = position)
    }

    override suspend fun setReminder(reminder: ReminderSetting) {
        state.value = state.value.copy(reminder = reminder)
    }
}

class FakeConnectivity(online: Boolean = true) : Connectivity {
    override val online: StateFlow<Boolean> = MutableStateFlow(online)
}

class MemoryPairingStore(var stored: StoredPairing? = null) : PairingStore {
    override suspend fun load() = stored

    override suspend fun save(pairing: StoredPairing) {
        stored = pairing
    }

    override suspend fun clear() {
        stored = null
    }
}

object TestData {
    val ZONE: ZoneId = ZoneId.of("Europe/Berlin")

    /** 20.11.2026, 07:30 in Berlin: a morning, so a night entry is about the night that just ended. */
    val NOW: Long = LocalDateTime.of(2026, 11, 20, 7, 30, 15).atZone(ZONE).toInstant().toEpochMilli()

    /** A check-in with nothing but its energy and how the day compared with usual ones. */
    fun dailyLog(date: String, energy: Int? = null, ratings: Ratings = Ratings(), rev: Long = 1) = DailyLogDto(
        Ids.dailyLogId(date), date, weightMorningKg = null, weightEveningKg = null, energyLevel = energy, sleepStartTime = null, firstDrinkTime = null, urinVolumeMl = null,
        urinSG = null, comment = null, symptomFree = null, thirst = ratings.thirst, nightRating = ratings.night, complaints = ratings.complaints,
        rev = rev, createdAt = 0, updatedAt = 0,
    )

    val PAIRING = StoredPairing("https://mcas.example.org", TrustMode.System, "device-1", "not-a-token", "Pixel 9", "0.0.13", "Europe/Berlin", NOW)
}

/**
 * Real SQLite in the app's unit tests: the bundled driver's library for the computer running them comes from the JVM
 * build of the same version (see app/build.gradle.kts).
 */
val testDriver: SQLiteDriver = BundledSQLiteDriver()

/**
 * Standalone mode's folder for tests that never use it (no database is made there). Without SQLite: a test on
 * Robolectric would load its library in a class loader of its own, and the JVM then refuses it to all other tests.
 */
fun unusedLocalStore(): LocalStore = LocalStore(
    Files.createTempDirectory("mcas-unused").toFile().apply { deleteOnExit() },
    object : SQLiteDriver {
        override fun open(fileName: String): SQLiteConnection = error("this test has no database")
    },
)

/**
 * A paired app around [api]; [Session.load] must run before the session has its connection. Work the app does off
 * the main thread runs at once in tests.
 */
fun testGraph(
    api: McasApi,
    scope: CoroutineScope,
    store: PairingStore = MemoryPairingStore(TestData.PAIRING),
    clock: () -> Long = { TestData.NOW },
    local: LocalStore = unusedLocalStore(),
    backupStore: BackupStore = MemoryBackupStore(),
    documents: Documents = FileDocuments(),
    scheduler: BackupScheduler = FakeScheduler(),
    settings: SettingsStore = FakeSettings(),
    reminders: ReminderFakes = ReminderFakes(),
    reactions: ReactionFakes = ReactionFakes(),
): AppGraph {
    val session = Session(store, local, scope, connect = { api }, clock = clock, phoneZone = { TestData.ZONE }, io = Dispatchers.Unconfined)
    val energy = reminders.energy(session, clock)
    val evening = reminders.evening(session, clock)
    return AppGraph(
        settings = settings,
        session = session,
        connectivity = FakeConnectivity(),
        pairing = Pairing { _, _ -> api },
        backups = BackupService(session, backupStore, documents, scheduler, clock, { TestData.ZONE }, Dispatchers.Unconfined),
        energy = energy,
        evening = evening,
        reminder = reminders.reminder(session, energy, evening, settings, clock),
        reactions = reactions.reactions(session, clock),
        appScope = scope,
        clock = clock,
        zone = { TestData.ZONE },
        appVersion = "test",
    )
}

/**
 * The app in standalone mode with its database in [dir] (real SQLite) and no network: [Session.startStandalone]
 * makes a new database, [Session.load] opens one.
 */
fun standaloneGraph(
    dir: File,
    scope: CoroutineScope,
    clock: () -> Long = { TestData.NOW },
    backupStore: BackupStore = MemoryBackupStore(),
    documents: Documents = FileDocuments(),
    scheduler: BackupScheduler = FakeScheduler(),
    reminders: ReminderFakes = ReminderFakes(),
    reactions: ReactionFakes = ReactionFakes(),
): AppGraph {
    val session = Session(
        MemoryPairingStore(),
        LocalStore(dir, testDriver, clock),
        scope,
        connect = { error("standalone mode has no server") },
        clock = clock,
        phoneZone = { TestData.ZONE },
        io = Dispatchers.Unconfined,
    )
    val settings = FakeSettings()
    val energy = reminders.energy(session, clock)
    val evening = reminders.evening(session, clock)
    return AppGraph(
        settings = settings,
        session = session,
        connectivity = FakeConnectivity(online = false),
        pairing = Pairing { _, _ -> error("standalone mode has no server") },
        backups = BackupService(session, backupStore, documents, scheduler, clock, { TestData.ZONE }, Dispatchers.Unconfined),
        energy = energy,
        evening = evening,
        reminder = reminders.reminder(session, energy, evening, settings, clock),
        reactions = reactions.reactions(session, clock),
        appScope = scope,
        clock = clock,
        zone = { TestData.ZONE },
        appVersion = "test",
    )
}

/** A server for the sync's tests: real SQLite in [dir], in the same process. */
fun testServer(dir: File, clock: () -> Long = { TestData.NOW }) = InProcessServer(dir, testDriver, clock, TestData.ZONE)

/**
 * The app with a server it can sync with, reached through [api]; the phone's database is real SQLite in [dir]. What
 * mode it is in follows from [store] and [dir] once [Session.load] has run.
 */
fun syncGraph(
    dir: File,
    api: McasApi,
    scope: CoroutineScope,
    store: PairingStore = MemoryPairingStore(TestData.PAIRING),
    clock: () -> Long = { TestData.NOW },
    backupStore: BackupStore = MemoryBackupStore(),
    scheduler: BackupScheduler = FakeScheduler(),
    online: Boolean = true,
    reminders: ReminderFakes = ReminderFakes(),
    reactions: ReactionFakes = ReactionFakes(),
): AppGraph {
    val session = Session(store, LocalStore(dir, testDriver, clock), scope, connect = { api }, clock = clock, phoneZone = { TestData.ZONE }, io = Dispatchers.Unconfined)
    val settings = FakeSettings()
    val energy = reminders.energy(session, clock)
    val evening = reminders.evening(session, clock)
    return AppGraph(
        settings = settings,
        session = session,
        connectivity = FakeConnectivity(online),
        pairing = Pairing { _, _ -> api },
        backups = BackupService(session, backupStore, FileDocuments(), scheduler, clock, { TestData.ZONE }, Dispatchers.Unconfined),
        energy = energy,
        evening = evening,
        reminder = reminders.reminder(session, energy, evening, settings, clock),
        reactions = reactions.reactions(session, clock),
        appScope = scope,
        clock = clock,
        zone = { TestData.ZONE },
        appVersion = "test",
    )
}

/** The paired server's connection (client-mode tests). */
val Session.remote: RemoteConnection get() = connection as RemoteConnection

/** The phone's database connection (standalone tests). */
val Session.local: LocalConnection get() = connection as LocalConnection

/**
 * The app's long-lived scope in tests: on the test scheduler, but not a child of the test (its collectors never end)
 * and not the background scope, whose work `advanceUntilIdle` would skip.
 */
fun TestScope.appScope(): CoroutineScope = CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob())

/** View models run on Dispatchers.Main; tests replace it. */
@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(val dispatcher: TestDispatcher = UnconfinedTestDispatcher()) : TestWatcher() {
    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)

    override fun finished(description: Description) = Dispatchers.resetMain()
}
