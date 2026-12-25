package io.github.kaleb233.mcas.data

import com.mcas.core.api.DrinkDto
import com.mcas.core.api.DrinkInput
import com.mcas.core.api.Endpoints
import com.mcas.core.api.McasJson
import io.github.kaleb233.mcas.FakeApi
import io.github.kaleb233.mcas.TestData
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.file.Files
import javax.crypto.KeyGenerator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull

class WritesAndStoreTest {
    private val input = DrinkInput("2026-11-20", TestData.NOW, volumeMl = 250, id = "3f1c2a7e-0b4d-4c55-9f0e-6a1b2c3d4e5f", createdAt = TestData.NOW)
    private val dto = DrinkDto(input.id!!, input.date, input.timestamp, null, 250, false, null, 1, TestData.NOW, TestData.NOW)

    @Test
    fun `a row is marked unknown before it is sent and resent exactly after a lost answer`() = runTest {
        val api = FakeApi()
        val outcomes = ArrayDeque<Any>(listOf(McasException(Problem.ConnectionLost), dto))
        api.on(Endpoints.drinks.create) { outcomes.removeFirst() }
        val states = mutableListOf<RowSave>()
        var row = RowSave("main", input.id!!, TestData.NOW)
        var fresh = input

        val first = sendRow(api, row, Endpoints.drinks.create, DrinkInput.serializer(), { fresh }, { states += it; row = it })
        assertIs<RowResult.Unknown>(first)
        assertEquals(RowState.Unknown, states.first().state, "stored before the request left")
        assertEquals(McasJson.encodeToString(DrinkInput.serializer(), input), row.sentJson)

        // Even if the form changed meanwhile, the unknown row goes out as it was.
        fresh = input.copy(volumeMl = 999)
        val second = sendRow(api, row, Endpoints.drinks.create, DrinkInput.serializer(), { fresh }, { states += it; row = it })
        assertIs<RowResult.Saved<DrinkDto>>(second)
        assertEquals(listOf(input, input), api.callsTo(Endpoints.drinks.create).map { it.input })
        assertEquals(RowState.Done, row.state)
        assertNull(row.sentJson)
    }

    @Test
    fun `whether a row arrived only the server can say`() = runTest {
        val api = FakeApi()
        var row = RowSave("main", input.id!!, TestData.NOW)
        suspend fun send(problem: Problem): RowResult<DrinkDto> {
            api.on(Endpoints.drinks.create) { McasException(problem) }
            return sendRow(api, row, Endpoints.drinks.create, DrinkInput.serializer(), { input }, { row = it })
        }
        assertIs<RowResult.Failed>(send(Problem.Unreachable), "it did not leave the phone")
        assertEquals(RowState.Pending, row.state)
        assertIs<RowResult.Unknown>(send(Problem.ConnectionLost))
        for (problem in listOf(Problem.Unreachable, Problem.HostNotFound, Problem.NotMcas(404))) {
            assertIs<RowResult.Unknown>(send(problem), "nothing new about the attempt before")
            assertEquals(RowState.Unknown, row.state)
        }
        assertIs<RowResult.Failed>(send(Problem.Server(400, "validation")))
        assertEquals(RowState.Pending, row.state)
    }

    @Test
    fun `a clear refusal frees the row, a row deleted meanwhile is done`() = runTest {
        val api = FakeApi()
        api.on(Endpoints.drinks.create) { McasException(Problem.Server(400, "validation", "volumeMl")) }
        var row = RowSave("main", input.id!!, TestData.NOW)
        assertIs<RowResult.Failed>(sendRow(api, row, Endpoints.drinks.create, DrinkInput.serializer(), { input }, { row = it }))
        assertEquals(RowState.Pending, row.state)

        api.on(Endpoints.drinks.update) { McasException(Problem.Server(409, "deleted")) }
        assertEquals(RowResult.Gone, sendRow(api, row, Endpoints.drinks.update, DrinkInput.serializer(), { input }, { row = it }, path = mapOf("id" to dto.id)))
        assertEquals(RowState.Done, row.state)
    }

    @Test
    fun `a repeated change that is stale has arrived if the row says so`() = runTest {
        val api = FakeApi()
        val sent = input.copy(volumeMl = 300, baseRev = 3)
        var stored: DrinkDto? = dto.copy(volumeMl = 300)
        var row = RowSave("main", dto.id, TestData.NOW, editedAt = TestData.NOW)
        suspend fun send() = sendRow(
            api, row, Endpoints.drinks.update, DrinkInput.serializer(), { sent }, { row = it }, mapOf("id" to dto.id),
            arrived = { asked -> stored?.takeIf { it.volumeMl == asked.volumeMl } },
        )
        api.on(Endpoints.drinks.update) { McasException(Problem.Server(409, "stale")) }
        assertIs<RowResult.Failed>(send(), "the first attempt: somebody else was faster, whatever the row says")
        api.on(Endpoints.drinks.update) { McasException(Problem.ConnectionLost) }
        assertIs<RowResult.Unknown>(send())

        api.on(Endpoints.drinks.update) { McasException(Problem.Server(409, "stale")) }
        assertEquals(300, assertIs<RowResult.Saved<DrinkDto>>(send()).answer.value.volumeMl)
        assertEquals(RowState.Done, row.state)

        // Somebody else changed it after all, or it cannot be looked up: then nobody knows yet.
        row = row.copy(state = RowState.Unknown, sentJson = McasJson.encodeToString(DrinkInput.serializer(), sent))
        stored = dto.copy(volumeMl = 111)
        assertIs<RowResult.Failed>(send())
        assertEquals(RowState.Pending, row.state)
        row = row.copy(state = RowState.Unknown, sentJson = McasJson.encodeToString(DrinkInput.serializer(), sent))
        val unsure = sendRow(
            api, row, Endpoints.drinks.update, DrinkInput.serializer(), { sent }, { row = it }, mapOf("id" to dto.id), arrived = { throw McasException(Problem.Unreachable) },
        )
        assertIs<RowResult.Unknown>(unsure)
        assertEquals(RowState.Unknown, row.state)
    }

    private fun softwareKey() = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    @Test
    fun `the pairing is stored encrypted and bound to its address`() = runTest {
        val dir = Files.createTempDirectory("pairing").toFile()
        val file = File(dir, "pairing.bin")
        val key = softwareKey()
        val store = EncryptedPairingStore(file) { key }
        store.save(TestData.PAIRING)
        assertFalse(String(file.readBytes(), Charsets.ISO_8859_1).contains(TestData.PAIRING.token), "the token is not readable in the file")
        assertEquals(TestData.PAIRING, store.load())

        // Another address in the header: the authentication fails and the pairing counts as gone.
        val bytes = file.readBytes()
        val text = String(bytes, Charsets.ISO_8859_1)
        file.writeBytes(text.replace("mcas.example.org", "evil.example.org").toByteArray(Charsets.ISO_8859_1))
        assertNull(store.load())
        assertFalse(file.exists())

        store.save(TestData.PAIRING)
        assertNull(EncryptedPairingStore(file) { softwareKey() }.load(), "a lost key means pairing again")
        dir.deleteRecursively()
    }
}
