package io.github.kaleb233.mcas.data

import com.mcas.core.api.Endpoints
import io.github.kaleb233.mcas.FakeApi
import io.github.kaleb233.mcas.appScope
import io.github.kaleb233.mcas.MemoryPairingStore
import io.github.kaleb233.mcas.TestData
import io.github.kaleb233.mcas.client.LiveEvent
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.get
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class SessionTest {
    private val api = FakeApi()
    private val store = MemoryPairingStore(TestData.PAIRING)

    private fun session(scope: kotlinx.coroutines.CoroutineScope) =
        Session(store, scope, connect = { api }, clock = { TestData.NOW }, phoneZone = { "Europe/Berlin" })

    @Test
    fun `a revoked token is reported, never silently forgotten`() = runTest {
        val session = session(appScope())
        session.load()
        api.on(Endpoints.thisDevice) { McasException(Problem.Server(401, "device_revoked")) }
        assertFailsWith<McasException> { session.connection!!.api.get(Endpoints.thisDevice) }
        assertEquals(Problem.Server(401, "device_revoked"), session.invalid.value)
        assertIs<SessionState.Paired>(session.state.value)
        assertNotNull(store.stored)

        session.forget()
        assertEquals(SessionState.Unpaired, session.state.value)
        assertNull(store.stored)
    }

    @Test
    fun `disconnecting needs the server unless the person says otherwise`() = runTest {
        val session = session(appScope())
        session.load()
        api.on(Endpoints.unpair) { McasException(Problem.Unreachable) }
        assertEquals(Problem.Unreachable, session.disconnect())
        assertNotNull(store.stored)
        assertNull(session.disconnect(force = true))
        assertNull(store.stored)

        // Already disconnected in the web app: nothing to do at the server.
        store.stored = TestData.PAIRING
        session.load()
        api.on(Endpoints.unpair) { McasException(Problem.Server(401, "device_revoked")) }
        assertNull(session.disconnect())
        assertEquals(SessionState.Unpaired, session.state.value)
    }

    @Test
    fun `changes of this device are not reloaded, others and reconnects are`() = runTest {
        val session = session(appScope())
        session.load()
        val connection = session.connection!!
        val updates = mutableListOf<Update>()
        appScope().launch { connection.updates.collect { updates += it } }
        connection.live.start()
        advanceUntilIdle()
        api.events.emit(LiveEvent.Ready(5))
        api.events.emit(LiveEvent.Change(6, listOf("drink_entries"), listOf("device:device-1")))
        api.events.emit(LiveEvent.Change(7, listOf("meal_entries", "food_items"), listOf("web")))
        api.events.emit(LiveEvent.Ready(9))
        api.events.emit(LiveEvent.Reset)
        advanceUntilIdle()
        assertEquals(listOf(Update.Tables(setOf("meal_entries", "food_items")), Update.All, Update.All), updates)
        connection.live.stop()
    }

    @Test
    fun `clock and zone of the server are compared with the phone`() = runTest {
        val session = session(appScope())
        session.load()
        advanceUntilIdle()
        val status = session.connection!!.status.value!!
        assertEquals(FakeApi.INFO.serverTime - TestData.NOW, status.clockSkewMs)
        assertEquals(true, status.clockOff)
        assertEquals(false, status.zoneDiffers)
    }
}
