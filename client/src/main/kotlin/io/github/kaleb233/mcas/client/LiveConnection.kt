package io.github.kaleb233.mcas.client

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.random.Random

/** The live connection as the app shows it. */
sealed interface LiveState {
    /** Not running: the app is in the background. */
    data object Off : LiveState

    data object Connecting : LiveState

    data object Live : LiveState

    /** Lost or not reachable; the next attempt follows after [retryInMs] (or at once when the network returns). */
    data class Waiting(val problem: Problem, val retryInMs: Long) : LiveState

    /** The pairing no longer works: no more attempts until the person pairs again. */
    data class Stopped(val problem: Problem) : LiveState
}

/**
 * Keeps `GET /api/events` open while [start]ed (the app is in the foreground) and reconnects with growing pauses.
 * [events] passes on what the server sends; after every reconnect a [LiveEvent.Ready] tells whether anything changed
 * in the meantime (its rev).
 */
class LiveConnection(
    private val api: McasApi,
    private val scope: CoroutineScope,
    private val backoffMs: List<Long> = listOf(1_000, 2_000, 5_000, 10_000, 30_000),
    private val random: Random = Random.Default,
) {
    private val _state = MutableStateFlow<LiveState>(LiveState.Off)
    val state: StateFlow<LiveState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<LiveEvent>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val events: SharedFlow<LiveEvent> = _events.asSharedFlow()

    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var job: Job? = null

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch { run() }
    }

    fun stop() {
        job?.cancel()
        job = null
        _state.value = LiveState.Off
    }

    /** The network is back or the person tapped "retry": skip the current pause. */
    fun retryNow() {
        wake.trySend(Unit)
    }

    private suspend fun run() {
        var attempt = 0
        while (true) {
            _state.value = LiveState.Connecting
            val problem = try {
                api.events().collect { event ->
                    if (event is LiveEvent.Ready) {
                        attempt = 0
                        _state.value = LiveState.Live
                    }
                    _events.emit(event)
                }
                Problem.ConnectionLost
            } catch (e: CancellationException) {
                throw e
            } catch (e: McasException) {
                e.problem
            } catch (e: Exception) {
                Problem.of(e)
            }
            if (problem is Problem.Server && problem.pairingInvalid) {
                _state.value = LiveState.Stopped(problem)
                return
            }
            val base = backoffMs[attempt.coerceAtMost(backoffMs.lastIndex)]
            val pause = base + (base * 0.2 * random.nextDouble()).toLong()
            attempt++
            _state.value = LiveState.Waiting(problem, pause)
            withTimeoutOrNull(pause) { wake.receive() }
        }
    }
}
