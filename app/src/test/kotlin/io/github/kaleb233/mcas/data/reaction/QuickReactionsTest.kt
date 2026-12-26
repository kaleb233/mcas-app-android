package io.github.kaleb233.mcas.data.reaction

import com.mcas.core.api.Endpoint
import com.mcas.core.api.Endpoints
import com.mcas.core.api.EpisodeDto
import com.mcas.core.api.EpisodeInput
import io.github.kaleb233.mcas.MemoryPairingStore
import io.github.kaleb233.mcas.ReactionFakes
import io.github.kaleb233.mcas.TestData
import io.github.kaleb233.mcas.appScope
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.create
import io.github.kaleb233.mcas.client.delete
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.client.update
import io.github.kaleb233.mcas.data.Session
import io.github.kaleb233.mcas.data.SessionState
import io.github.kaleb233.mcas.local.InProcessServer
import io.github.kaleb233.mcas.standaloneGraph
import io.github.kaleb233.mcas.syncGraph
import io.github.kaleb233.mcas.testServer
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A reaction with one tap: its start is never lost, and there is never more than one of it. */
@OptIn(ExperimentalCoroutinesApi::class)
class QuickReactionsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var server: InProcessServer
    private lateinit var phone: InProcessServer.DeviceApi
    private val fakes = ReactionFakes()
    private var now = TestData.NOW

    @Before
    fun start() {
        server = testServer(folder.newFolder("server")) { now }
        phone = server.api("device-1")
    }

    @After
    fun stop() = server.close()

    /** The app paired with the server. */
    private suspend fun TestScope.paired(): Session =
        syncGraph(folder.root.resolve("unused"), phone, appScope(), MemoryPairingStore(TestData.PAIRING), { now }).session.also { it.load() }

    /** A new process with what the phone keeps. */
    private fun reactions(session: Session) = fakes.reactions(session) { now }

    private suspend fun McasApi.episodes(): List<EpisodeDto> = get(Endpoints.episodeList, query = mapOf("from" to "2026-01-01", "to" to "2045-12-31")).map { it.episode }

    private fun minutes(count: Int) = count * 60_000L

    private suspend fun QuickReactions.tap(): QuickReaction = assertNotNull(begin())

    @Test
    fun `the start is kept at once and the rest is asked, without a grade there is no entry`() = runTest {
        val quick = reactions(paired())
        val begun = quick.tap()
        assertEquals(now, begun.start)
        assertEquals(listOf(begun), fakes.store.state.value)
        assertEquals(begun, fakes.notifier.shown[begun.id])
        now += minutes(5)
        assertTrue(quick.deliver())
        assertEquals(emptyList(), server.web.episodes())
        assertEquals(emptyList(), phone.calls.filter { it == Endpoints.episodes.create })

        assertEquals(Kept.Saved, quick.grade(begun.id, 2))
        val episode = server.web.episodes().single()
        assertEquals(EpisodeDto(begun.id, "2026-11-20", begun.start, null, 2, emptyList(), emptyList(), null, episode.rev, begun.start, episode.updatedAt), episode)
        assertEquals(2, fakes.notifier.shown.getValue(begun.id).grade)
        assertEquals(begun.start + QuickReactions.RUNNING_MS, fakes.notifier.until)
    }

    @Test
    fun `it may have begun earlier, also on the day before, until the grade makes it an entry`() = runTest {
        now = LocalDateTime.of(2026, 11, 20, 0, 20).atZone(TestData.ZONE).toInstant().toEpochMilli()
        val quick = reactions(paired())
        val begun = quick.tap()
        quick.beganEarlier(begun.id, 30)
        assertEquals("2026-11-19", quick.find(begun.id)?.day)
        quick.beganEarlier(begun.id, 0)
        assertEquals("2026-11-20", quick.find(begun.id)?.day)
        quick.beganEarlier(begun.id, 60)
        now += minutes(2)
        quick.grade(begun.id, 3)
        quick.beganEarlier(begun.id, 0)
        val episode = server.web.episodes().single()
        assertEquals("2026-11-19" to begun.tappedAt - minutes(60), episode.date to episode.startTime)
    }

    @Test
    fun `while a reaction goes on, the next tap is about it, later or on request about another one`() = runTest {
        val quick = reactions(paired())
        val first = quick.tap()
        now += minutes(1)
        assertEquals(first.id, quick.tap().id)
        quick.grade(first.id, 1)
        now += minutes(5 * 60)
        assertEquals(first.id, quick.tap().id)
        val another = quick.beginAnother(now)
        assertNotEquals(first.id, another.id)
        assertEquals(now, another.start)
        // Now the latest one is meant.
        now += minutes(1)
        assertEquals(another.id, quick.tap().id)
        quick.over(first.id)
        quick.discard(another.id)
        assertNotEquals(first.id, quick.tap().id)
        // Without an end, one counts for six hours.
        now += minutes(6 * 60)
        assertEquals(2, fakes.store.state.value.size.also { quick.tap() } + 1)
        assertEquals(2, fakes.store.state.value.size)
    }

    @Test
    fun `a mistake leaves nothing behind`() = runTest {
        val quick = reactions(paired())
        val begun = quick.tap()
        quick.discard(begun.id)
        assertEquals(emptyList(), fakes.store.state.value)
        assertEquals(emptyMap(), fakes.notifier.shown)
        assertEquals(Kept.Gone, quick.grade(begun.id, 2))
        assertTrue(quick.deliver())
        assertEquals(emptyList(), server.web.episodes())
    }

    @Test
    fun `over is the moment of the first tap on it, and the phone keeps nothing after that`() = runTest {
        val quick = reactions(paired())
        val begun = quick.tap()
        quick.grade(begun.id, 2)
        now += minutes(40)
        val end = now
        quick.overFromNotification(begun.id)
        assertEquals(Kept.Saved, fakes.notifier.over[begun.id])
        assertEquals(end + QuickReactions.NOTE_MS, fakes.notifier.until)
        now += minutes(3)
        quick.overFromNotification(begun.id)
        assertEquals(emptyMap(), fakes.notifier.over)
        assertEquals(end, server.web.episodes().single().endTime)
        assertEquals(emptyList(), fakes.store.state.value)
    }

    @Test
    fun `without a connection everything waits and arrives as it was said`() = runTest {
        val quick = reactions(paired())
        phone.down = Problem.Unreachable
        val begun = quick.tap()
        now += minutes(1)
        assertEquals(Kept.Waiting, quick.grade(begun.id, 2))
        assertTrue(fakes.retry.scheduled > 0)
        now += minutes(20)
        assertEquals(Kept.Waiting, quick.grade(begun.id, 3))
        now += minutes(20)
        val end = now
        quick.overFromNotification(begun.id)
        assertEquals(Kept.Waiting, fakes.notifier.over[begun.id])
        assertEquals(emptyList(), server.web.episodes())
        now += minutes(300)
        phone.down = null
        assertTrue(quick.deliver())
        val episode = server.web.episodes().single()
        assertEquals(Said(begun.start, 3, end), Said(episode.startTime, episode.grade, episode.endTime))
        assertEquals(emptyList(), fakes.store.state.value)
    }

    @Test
    fun `what was said elsewhere stays, the phone only fills what is missing and replaces what the person saw`() = runTest {
        val quick = reactions(paired())
        val begun = quick.tap()
        quick.grade(begun.id, 2)
        val stored = server.web.episodes().single()
        val end = now + minutes(10)
        val comment = "from the web"
        now += minutes(15)
        server.web.update(Endpoints.episodes, begun.id, EpisodeInput(stored.date, stored.startTime - minutes(5), end, 4, comment = comment, baseRev = stored.rev), now)
        now += minutes(5)
        // The person saw grade 2 and no end; now the phone knows that it is over.
        assertEquals(Kept.Saved, quick.grade(begun.id, 3))
        assertEquals(emptyList(), fakes.store.state.value)
        assertEquals(emptyMap(), fakes.notifier.shown)
        assertEquals(Kept.Gone, quick.over(begun.id))
        val episode = server.web.episodes().single()
        assertEquals(listOf(stored.startTime - minutes(5), end, 4, comment), listOf(episode.startTime, episode.endTime, episode.grade, episode.comment))
    }

    @Test
    fun `what the person said in between is not taken for somebody else's, also if nobody knows whether it arrived`() = runTest {
        val quick = reactions(paired())
        val begun = quick.tap()
        quick.grade(begun.id, 1)
        phone.after = { if (it == Endpoints.episodes.update) throw McasException(Problem.ConnectionLost) }
        assertEquals(Kept.Waiting, quick.grade(begun.id, 2))
        assertEquals(2, server.web.episodes().single().grade)
        phone.after = {}
        assertEquals(Kept.Saved, quick.grade(begun.id, 3))
        assertEquals(3, server.web.episodes().single().grade)
        // Back to where it was.
        phone.after = { if (it == Endpoints.episodes.update) throw McasException(Problem.ConnectionLost) }
        quick.grade(begun.id, 4)
        phone.after = {}
        assertEquals(Kept.Saved, quick.grade(begun.id, 3))
        assertEquals(3, server.web.episodes().single().grade)
    }

    @Test
    fun `what the app reads tells the phone what became of a reaction, and of those begun elsewhere`() = runTest {
        val quick = reactions(paired())
        val day = LocalDate.of(2026, 11, 20)
        suspend fun learn(meanwhile: suspend () -> Unit = {}) = quick.learn(day.minusDays(1), day) { server.web.episodes().also { meanwhile() } }
        val web = server.web.create(Endpoints.episodes, EpisodeInput("2026-11-20", now - minutes(30), grade = 1))
        server.web.create(Endpoints.episodes, EpisodeInput("2026-11-19", now - minutes(25 * 60), grade = 1))
        server.web.create(Endpoints.episodes, EpisodeInput("2026-11-20", now - minutes(90), now - minutes(60), grade = 1))
        learn()
        val known = fakes.store.state.value.single()
        assertEquals(web.id to false, known.id to known.tapped)
        assertEquals(emptyMap(), fakes.notifier.shown)
        // The next tap is about that one.
        assertEquals(web.id, quick.tap().id)
        assertEquals(Kept.Saved, quick.over(web.id))
        assertEquals(now, server.web.episodes().single { it.id == web.id }.endTime)

        val begun = quick.tap()
        quick.grade(begun.id, 2)
        val stored = server.web.episodes().single { it.id == begun.id }
        val changed = server.web.update(Endpoints.episodes, begun.id, EpisodeInput(stored.date, stored.startTime, null, 3, baseRev = stored.rev), now).value
        learn()
        assertEquals(3, fakes.notifier.shown.getValue(begun.id).grade)
        server.web.delete(Endpoints.episodes, begun.id, changed.rev, now)
        learn()
        assertEquals(emptyList(), fakes.store.state.value)
        assertEquals(emptyMap(), fakes.notifier.shown)
    }

    @Test
    fun `an answer that was on its way does not take back what the person said meanwhile`() = runTest {
        val quick = reactions(paired())
        val day = LocalDate.of(2026, 11, 20)
        suspend fun learn(meanwhile: suspend () -> Unit) = quick.learn(day.minusDays(1), day) { server.web.episodes().also { meanwhile() } }
        lateinit var begun: QuickReaction
        learn {
            begun = assertNotNull(quick.begin())
            quick.grade(begun.id, 2)
        }
        assertEquals(listOf(begun.id to true), fakes.store.state.value.map { it.id to it.saved })
        assertEquals(setOf(begun.id), fakes.notifier.shown.keys, "it is in the journal, only not in that answer")
        learn { quick.over(begun.id) }
        assertEquals(emptyList(), fakes.store.state.value, "over is over")
        assertEquals(emptyMap(), fakes.notifier.shown)
        assertEquals(now, server.web.episodes().single().endTime)
    }

    @Test
    fun `one the journal does not take stays with its reason, one that was deleted is gone`() = runTest {
        val quick = reactions(paired())
        val begun = quick.tap()
        phone.before = { if (it == Endpoints.episodes.create) throw McasException(Problem.Server(400, "validation", "no")) }
        assertIs<Kept.Failed>(quick.grade(begun.id, 2))
        assertIs<Problem.Server>(quick.problems.value[begun.id])
        assertEquals(begun.id, fakes.store.state.value.single().id)
        phone.before = {}
        assertTrue(quick.deliver())
        assertEquals(emptyMap(), quick.problems.value)
        val stored = server.web.episodes().single()
        server.web.delete(Endpoints.episodes, begun.id, stored.rev, now)
        assertEquals(Kept.Gone, quick.over(begun.id))
        assertEquals(emptyList(), fakes.store.state.value)
        assertEquals(emptyMap(), fakes.notifier.shown)
    }

    @Test
    fun `the question goes after three days, a reaction without an end after one`() = runTest {
        val quick = reactions(paired())
        val asked = quick.tap()
        now += minutes(7 * 60)
        val going = quick.tap()
        quick.grade(going.id, 1)
        now += minutes(24 * 60)
        quick.deliver()
        assertEquals(listOf(asked.id), fakes.store.state.value.map { it.id })
        now = asked.tappedAt + QuickReactions.ASK_MS
        quick.deliver()
        assertEquals(emptyList(), fakes.store.state.value)
        assertEquals(emptyMap(), fakes.notifier.shown)
        assertNull(server.web.episodes().single().endTime)
    }

    @Test
    fun `without a journal nothing is kept, and disconnecting takes everything along`() = runTest {
        val graph = syncGraph(folder.root.resolve("unused"), phone, appScope(), MemoryPairingStore(TestData.PAIRING), { now })
        graph.session.load()
        val quick = reactions(graph.session)
        quick.tap()
        quick.forget()
        assertEquals(emptyList(), fakes.store.state.value)
        assertEquals(emptyMap(), fakes.notifier.shown)
        graph.session.forget()
        assertEquals(SessionState.NotSetUp, graph.session.state.value)
        assertNull(quick.begin())
        assertEquals(emptyList(), fakes.store.state.value)
    }

    @Test
    fun `standalone everything is there at once`() = runTest {
        val graph = standaloneGraph(folder.root.resolve("phone"), appScope(), { now })
        graph.session.load()
        graph.session.startStandalone()
        val quick = reactions(graph.session)
        val begun = quick.tap()
        quick.beganEarlier(begun.id, 15)
        assertEquals(Kept.Saved, quick.grade(begun.id, 2))
        now += minutes(5)
        assertEquals(Kept.Saved, quick.grade(begun.id, 3))
        now += minutes(5)
        assertEquals(Kept.Saved, quick.over(begun.id))
        val episode = assertNotNull(graph.session.connection).api.episodes().single()
        assertEquals(begun.id to Said(begun.start - minutes(15), 3, now), episode.id to Said(episode.startTime, episode.grade, episode.endTime))
        assertEquals(0, fakes.retry.scheduled)
    }

    /** What the person said, by the id of the reaction. */
    private data class Said(val start: Long, val grade: Int, val end: Long?)

    @Test
    fun `whatever gets lost or stopped in between, there is one reaction in the end, as the person said it`() = runTest {
        val session = paired()
        val expected = mutableMapOf<String, Said>()
        val steps = mutableMapOf<String, String>()
        var lost = 0
        for (seed in 1..HISTORIES) {
            val random = Random(seed)
            // Every request may not leave the phone, not reach the server, lose its answer, or take longer than the app may run.
            fun trouble(answers: Boolean): suspend (Endpoint<*, *>) -> Unit = {
                when (if (random.nextInt(100) < 45) random.nextInt(4) else -1) {
                    0 -> throw McasException(if (answers) Problem.ConnectionLost else Problem.Unreachable).also { lost++ }
                    1 -> throw McasException(Problem.Timeout(outcomeUnknown = true)).also { lost++ }
                    2 -> throw McasException(Problem.Server(503, "unavailable")).also { lost++ }
                    3 -> awaitCancellation()
                }
            }
            phone.before = trouble(answers = false)
            phone.after = trouble(answers = true)
            var quick = reactions(session)
            suspend fun meanwhile() {
                now += minutes(random.nextInt(1, 30))
                if (random.nextInt(3) == 0) quick = reactions(session)
                // The app's requests end by themselves after a while; these here do not.
                if (random.nextInt(3) == 0) withTimeoutOrNull(5_000) { quick.deliver() }
            }
            val begun = quick.tap()
            val earlier = listOf(0, 15, 30, 60).random(random)
            if (random.nextBoolean()) assertEquals(begun.id, quick.tap().id)
            quick.beganEarlier(begun.id, earlier)
            var said = Said(begun.tappedAt - minutes(earlier), random.nextInt(1, 5), null)
            quick.grade(begun.id, said.grade)
            repeat(random.nextInt(3)) {
                meanwhile()
                said = said.copy(grade = random.nextInt(1, 5))
                quick.grade(begun.id, said.grade)
            }
            meanwhile()
            if (random.nextInt(4) > 0) {
                said = said.copy(end = now)
                if (random.nextBoolean()) quick.over(begun.id) else quick.overFromNotification(begun.id)
                meanwhile()
                quick.over(begun.id)
            }
            expected[begun.id] = said
            steps[begun.id] = "history $seed"
            // The next day; sometimes the connection is back only then.
            if (random.nextBoolean()) {
                phone.before = {}
                phone.after = {}
                assertTrue(reactions(session).deliver())
            }
            now += minutes(24 * 60)
        }
        phone.before = {}
        phone.after = {}
        assertTrue(reactions(session).deliver())
        val entered = server.web.episodes().associate { it.id to Said(it.startTime, it.grade, it.endTime) }
        val wrong = expected.keys.filter { entered[it] != expected[it] }.map { id -> "${steps[id]}: said ${expected[id]}, entered ${entered[id]}" }
        assertEquals(emptyList(), wrong)
        assertEquals(expected.keys, entered.keys)
        assertEquals(emptyList(), fakes.store.state.value)
        assertTrue(lost > HISTORIES, "$lost requests got lost")
        advanceUntilIdle()
    }

    private companion object {
        /** More of them: `MCAS_HISTORIES=5000`. */
        val HISTORIES = System.getenv("MCAS_HISTORIES")?.toInt() ?: 300
    }
}
