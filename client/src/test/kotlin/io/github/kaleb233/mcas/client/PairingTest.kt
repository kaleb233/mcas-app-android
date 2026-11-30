package io.github.kaleb233.mcas.client

import com.mcas.core.api.InfoDto
import com.mcas.core.api.McasJson
import com.mcas.core.api.PairInput
import com.mcas.core.api.PairResultDto
import com.mcas.core.api.UserDto
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class PairingTest {
    private val address = ServerAddress(https = false, host = "192.168.1.20", port = 8420)
    private val requests = mutableListOf<HttpRequestData>()
    private fun info(revision: Int = 2, needsSetup: Boolean = false) =
        InfoDto("MCAS", "0.0.13", "7", "Europe/Berlin", needsSetup, 1, 1, apiVersion = 1, apiRevision = revision)

    private fun pairing(body: String, status: HttpStatusCode = HttpStatusCode.OK) = Pairing { address, trust ->
        RemoteApi(address, null, trust, engine = MockEngine { request -> requests += request; respond(body, status, headersOf(HttpHeaders.ContentType, "application/json")) })
    }

    @Test
    fun `an older server or one without account is refused before the code is spent`() = runTest {
        val old = assertFailsWith<McasException> { pairing(McasJson.encodeToString(InfoDto.serializer(), info(revision = 1))).check(address, TrustMode.System) }
        assertEquals(Problem.Incompatible(1, 1, "0.0.13"), old.problem)
        val fresh = assertFailsWith<McasException> { pairing(McasJson.encodeToString(InfoDto.serializer(), info(needsSetup = true))).check(address, TrustMode.System) }
        assertEquals(Problem.NeedsSetup, fresh.problem)
        assertEquals(info(), pairing(McasJson.encodeToString(InfoDto.serializer(), info())).check(address, TrustMode.System))
    }

    @Test
    fun `pairing sends the normalised code and no token`() = runTest {
        val result = PairResultDto("dev-1", "mcas_secret", UserDto("user-1", "tester"), info())
        val paired = pairing(McasJson.encodeToString(PairResultDto.serializer(), result), HttpStatusCode.Created)
            .pair(address, TrustMode.AcceptAny, " abcd-efgh ", " Pixel 9 ", "0.1.7")
        assertEquals(Paired(address, TrustMode.AcceptAny, "dev-1", "mcas_secret", info()), paired)
        val request = requests.single()
        assertEquals("http://192.168.1.20:8420/api/devices/pair", request.url.toString())
        assertNull(request.headers[HttpHeaders.Authorization])
        val sent = McasJson.decodeFromString(PairInput.serializer(), (request.body as TextContent).text)
        assertEquals(PairInput("ABCDEFGH", "Pixel 9", "android", "0.1.7"), sent)
    }
}
