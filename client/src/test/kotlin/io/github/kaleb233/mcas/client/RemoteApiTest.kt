package io.github.kaleb233.mcas.client

import com.mcas.core.api.DrinkDto
import com.mcas.core.api.DrinkInput
import com.mcas.core.api.Endpoints
import com.mcas.core.api.McasJson
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RemoteApiTest {
    private val address = ServerAddress(https = true, host = "mcas.example.org")
    private val requests = mutableListOf<HttpRequestData>()
    private val drink = DrinkDto("3f1c2a7e-0b4d-4c55-9f0e-6a1b2c3d4e5f", "2026-11-20", 1_795_600_000_000, null, 250, false, null, 7, 1_795_600_000_000, 1_795_600_000_000)
    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

    private fun api(token: String? = "mcas_token", handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) =
        RemoteApi(address, token, engine = MockEngine { request -> requests += request; handler(request) }, clock = { 1_795_700_000_000 })

    private fun MockRequestHandleScope.json(text: String, status: HttpStatusCode = HttpStatusCode.OK) = respond(text, status, jsonHeaders)

    private fun HttpRequestData.text() = (body as TextContent).text

    @Test
    fun `a create sends the CSRF header, the token and every field`() = runTest {
        val api = api { json(McasJson.encodeToString(DrinkDto.serializer(), drink), HttpStatusCode.Created) }
        val input = DrinkInput("2026-11-20", 1_795_600_000_000, volumeMl = 250, id = drink.id, createdAt = 1_795_600_000_000)

        assertEquals(drink, api.create(Endpoints.drinks, input))
        val request = requests.single()
        assertEquals("POST", request.method.value)
        assertEquals("https://mcas.example.org/api/drinks", request.url.toString())
        assertEquals("mcas", request.headers["X-Requested-With"])
        assertEquals("Bearer mcas_token", request.headers[HttpHeaders.Authorization])
        assertNull(request.headers["X-Mcas-Merge"], "creates never merge")
        assertTrue("\"comment\":null" in request.text(), "nulls are sent like the web app does")
        assertEquals(input, McasJson.decodeFromString(DrinkInput.serializer(), request.text()))
    }

    @Test
    fun `changes merge and carry the edit time and the phone clock`() = runTest {
        val api = api { request ->
            if (request.method.value == "DELETE") respond("", HttpStatusCode.NoContent) else json(McasJson.encodeToString(DrinkDto.serializer(), drink))
        }
        api.update(Endpoints.drinks, drink.id, DrinkInput("2026-11-20", drink.timestamp, volumeMl = 300, baseRev = 7), editedAt = 1_795_650_000_000)
        api.delete(Endpoints.drinks, drink.id, baseRev = 8, editedAt = 1_795_660_000_000)

        val (put, delete) = requests
        assertEquals("https://mcas.example.org/api/drinks/${drink.id}", put.url.toString())
        assertEquals("fields", put.headers["X-Mcas-Merge"])
        assertEquals("1795650000000", put.headers["X-Mcas-Edited-At"])
        assertEquals("1795700000000", put.headers["X-Mcas-Client-Time"])
        assertEquals("https://mcas.example.org/api/drinks/${drink.id}?baseRev=8", delete.url.toString())
        assertEquals("fields", delete.headers["X-Mcas-Merge"])
        assertEquals("1795660000000", delete.headers["X-Mcas-Edited-At"])
    }

    @Test
    fun `parameters are encoded and checked against the endpoint`() = runTest {
        val api = api { request ->
            if (request.url.encodedPath == "/api/days") json("[]")
            else json("""{"date":"2026-11-20","dailyLog":null,"drinks":[],"meals":[],"medications":[],"dayTags":[],"nightEntries":[],"symptoms":[],"episodes":[],"labResults":[],"attachments":[],"vitals":[],"standTests":[]}""")
        }
        api.get(Endpoints.day, path = mapOf("date" to "2026-11-20"))
        api.get(Endpoints.days, query = mapOf("from" to "2026-11-01", "to" to null))
        assertEquals("https://mcas.example.org/api/days/2026-11-20", requests[0].url.toString())
        assertEquals("https://mcas.example.org/api/days?from=2026-11-01", requests[1].url.toString())

        assertFailsWith<IllegalArgumentException> { api.get(Endpoints.day) }
        assertFailsWith<IllegalArgumentException> { api.get(Endpoints.days, query = mapOf("month" to "11")) }
        assertFailsWith<IllegalArgumentException> { api.get(Endpoints.timeline, query = mapOf("from" to "1")) }
        assertEquals(2, requests.size, "invalid calls never reach the server")
    }

    @Test
    fun `a check-in patch sends JSON null to clear a field`() = runTest {
        val api = api { json("""{"id":"x","date":"2026-11-20","weightMorningKg":null,"weightEveningKg":null,"energyLevel":null,"sleepStartTime":null,"firstDrinkTime":null,"urinVolumeMl":null,"urinSG":null,"comment":null,"symptomFree":null,"rev":3,"createdAt":1,"updatedAt":2}""") }
        val patch = JsonObject(mapOf("symptomFree" to kotlinx.serialization.json.JsonNull, "energyLevel" to JsonPrimitive(2)))
        api.call(Endpoints.patchDailyLog, patch, path = mapOf("date" to "2026-11-20"), editedAt = 5)
        assertEquals("""{"symptomFree":null,"energyLevel":2}""", requests.single().text())
        assertEquals("fields", requests.single().headers["X-Mcas-Merge"])
    }

    @Test
    fun `errors of the server become problems`() = runTest {
        val answers = ArrayDeque(
            listOf(
                Triple(HttpStatusCode.Conflict, """{"error":"stale","message":"changed"}""", jsonHeaders),
                Triple(HttpStatusCode.Unauthorized, """{"error":"device_revoked"}""", jsonHeaders),
                Triple(HttpStatusCode.BadGateway, "<html><body>Bad Gateway</body></html>", headersOf(HttpHeaders.ContentType, "text/html")),
                Triple(HttpStatusCode.OK, "<html>Router login</html>", headersOf(HttpHeaders.ContentType, "text/html")),
                Triple(HttpStatusCode.InternalServerError, """{"error":"internal"}""", jsonHeaders),
            ),
        )
        val api = api { val (status, text, headers) = answers.removeFirst(); respond(text, status, headers) }
        suspend fun problem() = assertFailsWith<McasException> { api.get(Endpoints.info) }.problem

        assertEquals(Problem.Server(409, "stale", "changed"), problem())
        assertTrue((problem() as Problem.Server).pairingInvalid)
        assertEquals(Problem.NotMcas(502), problem())
        assertEquals(Problem.NotMcas(200), problem())
        val internal = problem()
        assertEquals(Problem.Server(500, "internal"), internal)
        assertTrue(internal.outcomeUnknown)
    }

    @Test
    fun `redirects are reported, never followed`() = runTest {
        val plain = RemoteApi(
            ServerAddress(https = false, host = "nas.local", port = 8420), "mcas_token",
            engine = MockEngine { request -> requests += request; respond("", HttpStatusCode.MovedPermanently, headersOf(HttpHeaders.Location, "https://nas.local/api/info")) },
        )
        assertEquals(Problem.Redirected("https://nas.local/api/info", toHttps = true), assertFailsWith<McasException> { plain.get(Endpoints.info) }.problem)
        assertEquals(1, requests.size)
    }

    @Test
    fun `conflicts and unknown fields of a newer server are read`() = runTest {
        val newer = McasJson.encodeToString(DrinkDto.serializer(), drink).dropLast(1) + ""","addedLater":true}"""
        val api = api { respond(newer, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType to listOf("application/json"), "X-Mcas-Conflicts" to listOf("volumeMl, comment"))) }
        val answer = api.update(Endpoints.drinks, drink.id, DrinkInput("2026-11-20", drink.timestamp, volumeMl = 300, baseRev = 6), editedAt = 1)
        assertEquals(drink, answer.value)
        assertEquals(listOf("volumeMl", "comment"), answer.conflicts)
    }

    @Test
    fun `the pairing client sends no token`() = runTest {
        val api = api(token = null) { json("""{"name":"MCAS","version":"0.0.13","schemaVersion":"7","timeZone":"Europe/Berlin","needsSetup":false,"serverTime":1,"maxFileBytes":1,"apiVersion":1,"apiRevision":2}""") }
        api.get(Endpoints.info)
        assertNull(requests.single().headers[HttpHeaders.Authorization])
        assertEquals("mcas", requests.single().headers["X-Requested-With"])
    }
}
