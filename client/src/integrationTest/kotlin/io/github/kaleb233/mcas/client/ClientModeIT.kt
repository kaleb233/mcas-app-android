package io.github.kaleb233.mcas.client

import com.mcas.core.Ids
import com.mcas.core.api.DeviceDto
import com.mcas.core.api.DrinkDto
import com.mcas.core.api.DrinkInput
import com.mcas.core.api.Endpoints
import com.mcas.core.api.ErrorCodes
import com.mcas.core.api.ProfileContactDto
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Client mode against a real server (phase 3c): pairing, lost answers, live events and disconnecting. What every
 * [McasApi] keeps – safe writes, merging, check-in, deletes, the profile – is the shared [ApiContract]
 * ([RemoteApiContractIT] here, against the phone's own database in `:local`).
 */
class ClientModeIT {
    private val server = TestServer.address
    private val web = TestServer.web
    private val zone = ZoneId.of("Europe/Berlin")

    /** A drink on its own day, so tests do not see each other's rows. */
    private fun drink(day: LocalDate, volume: Int = 250, comment: String? = null, id: String = Ids.newId(), baseRev: Long? = null) = DrinkInput(
        date = day.toString(),
        timestamp = day.atTime(9, 30).atZone(zone).toInstant().toEpochMilli(),
        volumeMl = volume,
        comment = comment,
        id = id,
        createdAt = if (baseRev == null) System.currentTimeMillis() - 60_000 else null,
        baseRev = baseRev,
    )

    private suspend fun pairDevice(name: String = "Integration test"): Paired {
        val pairing = Pairing()
        val info = pairing.check(server, TrustMode.System)
        assertTrue(info.apiRevision >= Compatibility.MIN_REVISION)
        // Typed the way a person might: lower case with a dash.
        return pairing.pair(server, TrustMode.System, web.pairingCode().lowercase().chunked(4).joinToString("-"), name, "test")
    }

    private fun Paired.api(at: ServerAddress = address) = RemoteApi(at, token, trust)

    private suspend fun drinksOn(api: McasApi, day: LocalDate): List<DrinkDto> = api.get(Endpoints.day, path = mapOf("date" to day.toString())).drinks

    @Test
    fun `pairing with the one-time code gives a token that works until the device is disconnected`(): Unit = runBlocking {
        val phone = pairDevice("Pixel test").api()
        val me: DeviceDto = phone.get(Endpoints.thisDevice)
        assertEquals("Pixel test", me.name)
        assertEquals("android", me.platform)

        web.call(Endpoints.revokeDevice, Unit, path = mapOf("id" to me.id))
        val problem = assertFailsWith<McasException> { phone.get(Endpoints.thisDevice) }.problem
        assertTrue(problem is Problem.Server && problem.pairingInvalid, "$problem")
        val stream = assertFailsWith<McasException> { phone.events().collect() }.problem
        assertEquals(ErrorCodes.DEVICE_REVOKED, (stream as Problem.Server).code)
    }

    @Test
    fun `a spent code and a wrong code are refused`(): Unit = runBlocking {
        val code = web.pairingCode()
        Pairing().pair(server, TrustMode.System, code, "first", "test")
        val again = assertFailsWith<McasException> { Pairing().pair(server, TrustMode.System, code, "second", "test") }.problem
        assertEquals(ErrorCodes.INVALID_CODE, (again as Problem.Server).code)
    }

    @Test
    fun `after a lost answer the same data is sent again without a duplicate`(): Unit = runBlocking {
        val paired = pairDevice()
        val phone = paired.api()
        val day = LocalDate.of(2026, 10, 2)
        val input = drink(day)
        LosingProxy(server).use { proxy ->
            // The same device through a connection that drops every answer.
            val viaProxy = paired.api(at = proxy.address)
            val lost = assertFailsWith<McasException> { viaProxy.create(Endpoints.drinks, input) }.problem
            assertTrue(lost.outcomeUnknown, "$lost")
        }
        val saved = phone.create(Endpoints.drinks, input)
        assertEquals(listOf(saved), drinksOn(phone, day))
    }

    @Test
    fun `a profile save whose answer was lost is sent again without a conflict`(): Unit = runBlocking {
        val paired = pairDevice()
        val phone = paired.api()
        val current = phone.get(Endpoints.profile)
        val again = current.asInput().copy(contacts = listOf(ProfileContactDto("Sam Example", "partner", "+49 30 0000000")))
        val editedAt = System.currentTimeMillis()
        LosingProxy(server).use { proxy ->
            val lost = assertFailsWith<McasException> { paired.api(at = proxy.address).call(Endpoints.saveProfile, again, editedAt = editedAt) }.problem
            assertTrue(lost.outcomeUnknown, "$lost")
        }
        val resent = phone.call(Endpoints.saveProfile, again, editedAt = editedAt)
        assertEquals(emptyList(), resent.conflicts)
        assertEquals(again.contacts, resent.value.contacts)
    }

    @Test
    fun `live events report changes from the web, also after a long quiet time`(): Unit = runBlocking {
        val phone = pairDevice().api()
        val ready = CompletableDeferred<Long>()
        val change = async {
            withTimeout(90_000) {
                phone.events()
                    .onEach { if (it is LiveEvent.Ready) ready.complete(it.rev) }
                    .first { it is LiveEvent.Change }
            }
        }
        val startRev = withTimeout(15_000) { ready.await() }
        // Longer than OkHttp's default read timeout and than one server ping interval (25 s).
        Thread.sleep(32_000)
        val day = LocalDate.of(2026, 10, 6)
        web.call(Endpoints.drinks.create, drink(day))
        val event = change.await() as LiveEvent.Change
        assertTrue(event.rev > startRev)
        assertTrue("drink_entries" in event.tables, "${event.tables}")
        assertEquals(listOf("web"), event.sources)
    }
}
