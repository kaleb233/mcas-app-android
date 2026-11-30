package io.github.kaleb233.mcas

import com.mcas.core.Ids
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.Endpoint
import com.mcas.core.api.Endpoints
import com.mcas.core.api.InfoDto
import com.mcas.core.api.SymptomDefDto
import io.github.kaleb233.mcas.client.Answer
import io.github.kaleb233.mcas.client.LiveEvent
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.Pairing
import io.github.kaleb233.mcas.client.TrustMode
import io.github.kaleb233.mcas.data.AppSettings
import io.github.kaleb233.mcas.data.Connectivity
import io.github.kaleb233.mcas.data.PairingStore
import io.github.kaleb233.mcas.data.Session
import io.github.kaleb233.mcas.data.SettingsStore
import io.github.kaleb233.mcas.data.StoredPairing
import io.github.kaleb233.mcas.data.ThemeChoice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import java.time.LocalDateTime
import java.time.ZoneId

/** One call as the fake server saw it. */
data class Call(val endpoint: Endpoint<*, *>, val input: Any?, val path: Map<String, String>, val query: Map<String, String?>, val editedAt: Long?)

/**
 * A scripted server: each endpoint answers with what [on] registered (a value, an [Answer], or a thrown exception);
 * catalogue and info have defaults. Every call is recorded.
 */
class FakeApi : McasApi {
    val calls = mutableListOf<Call>()
    private val handlers = mutableMapOf<Endpoint<*, *>, (Call) -> Any?>()
    val events = MutableSharedFlow<LiveEvent>()
    var eventsFailure: Throwable? = null

    init {
        on(Endpoints.catalog) { CATALOG }
        on(Endpoints.info) { INFO }
    }

    fun on(endpoint: Endpoint<*, *>, answer: (Call) -> Any?) {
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

    val PAIRING = StoredPairing("https://mcas.example.org", TrustMode.System, "device-1", "not-a-token", "Pixel 9", "0.0.13", "Europe/Berlin", NOW)
}

/** A paired app around [api]; [load] must run before the session has its connection. */
fun testGraph(api: McasApi, scope: CoroutineScope, store: PairingStore = MemoryPairingStore(TestData.PAIRING), clock: () -> Long = { TestData.NOW }) = AppGraph(
    settings = FakeSettings(),
    session = Session(store, scope, connect = { api }, clock = clock, phoneZone = { TestData.ZONE.id }),
    connectivity = FakeConnectivity(),
    pairing = Pairing { _, _ -> api },
    appScope = scope,
    clock = clock,
    zone = { TestData.ZONE },
    appVersion = "test",
)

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
