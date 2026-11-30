package io.github.kaleb233.mcas.client

import com.mcas.core.api.Endpoint
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

private fun failing(problem: Problem): Flow<LiveEvent> = flow { throw McasException(problem) }

@OptIn(ExperimentalCoroutinesApi::class)
class LiveConnectionTest {
    /** One scripted stream per connection attempt. */
    private class ScriptedApi(vararg streams: Flow<LiveEvent>) : McasApi {
        private val queue = ArrayDeque(streams.toList())
        var attempts = 0

        override suspend fun <I, O> call(endpoint: Endpoint<I, O>, input: I, path: Map<String, String>, query: Map<String, String?>, editedAt: Long?) =
            error("not used")

        override fun events(): Flow<LiveEvent> {
            attempts++
            return queue.removeFirstOrNull() ?: failing(Problem.Unreachable)
        }
    }

    private object NoJitter : Random() {
        override fun nextBits(bitCount: Int) = 0
    }

    private fun TestScope.connection(api: McasApi) = LiveConnection(api, backgroundScope, listOf(1_000, 2_000, 5_000), NoJitter)

    @Test
    fun `reconnects with growing pauses and starts over once live`() = runTest {
        val api = ScriptedApi(
            failing(Problem.Unreachable),
            failing(Problem.HostNotFound),
            flow { emit(LiveEvent.Ready(5)); emit(LiveEvent.Change(6, listOf("drink_entries"), listOf("web"))) },
        )
        val live = connection(api)
        val received = mutableListOf<LiveEvent>()
        backgroundScope.launch { live.events.collect { received += it } }
        live.start()
        runCurrent()
        assertEquals(LiveState.Waiting(Problem.Unreachable, 1_000), live.state.value)
        advanceTimeBy(1_001)
        assertEquals(LiveState.Waiting(Problem.HostNotFound, 2_000), live.state.value)
        advanceTimeBy(2_001)
        // Connected, got two events, then the stream ended: the pauses start again from the first.
        assertEquals(listOf(LiveEvent.Ready(5), LiveEvent.Change(6, listOf("drink_entries"), listOf("web"))), received)
        assertEquals(LiveState.Waiting(Problem.ConnectionLost, 1_000), live.state.value)
        assertEquals(3, api.attempts)
    }

    @Test
    fun `the network coming back skips the pause`() = runTest {
        val api = ScriptedApi(failing(Problem.Unreachable), failing(Problem.Unreachable), failing(Problem.Unreachable))
        val live = connection(api)
        live.start()
        runCurrent()
        advanceTimeBy(1_001)
        assertEquals(LiveState.Waiting(Problem.Unreachable, 2_000), live.state.value)
        live.retryNow()
        runCurrent()
        assertEquals(3, api.attempts)
        assertEquals(LiveState.Waiting(Problem.Unreachable, 5_000), live.state.value)
    }

    @Test
    fun `a revoked pairing stops all attempts`() = runTest {
        val api = ScriptedApi(failing(Problem.Server(401, "device_revoked")))
        val live = connection(api)
        live.start()
        advanceTimeBy(60_000)
        assertEquals(LiveState.Stopped(Problem.Server(401, "device_revoked")), live.state.value)
        assertEquals(1, api.attempts)
    }

    @Test
    fun `stop ends the connection and start resumes it`() = runTest {
        val api = ScriptedApi(flow { emit(LiveEvent.Ready(1)); kotlinx.coroutines.awaitCancellation() })
        val live = connection(api)
        live.start()
        runCurrent()
        assertEquals(LiveState.Live, live.state.value)
        live.stop()
        runCurrent()
        assertEquals(LiveState.Off, live.state.value)
        live.start()
        runCurrent()
        assertEquals(2, api.attempts)
    }
}
