package io.github.kaleb233.mcas.data.reaction

import com.mcas.core.Ids
import com.mcas.core.api.Endpoint
import com.mcas.core.api.Endpoints
import com.mcas.core.api.EpisodeDto
import com.mcas.core.api.EpisodeInput
import com.mcas.core.api.ErrorCodes
import com.mcas.core.api.FoodInput
import com.mcas.core.api.TrialInput
import com.mcas.core.api.TrialStartInput
import com.mcas.core.sync.SyncAnswer
import com.mcas.core.sync.SyncContent
import com.mcas.core.sync.SyncQuestion
import com.mcas.core.sync.SyncSide
import io.github.kaleb233.mcas.AppGraph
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
import io.github.kaleb233.mcas.data.LocalConnection
import io.github.kaleb233.mcas.data.Session
import io.github.kaleb233.mcas.data.SessionState
import io.github.kaleb233.mcas.local.Decision
import io.github.kaleb233.mcas.local.InProcessServer
import io.github.kaleb233.mcas.local.SyncEngine
import io.github.kaleb233.mcas.standaloneGraph
import io.github.kaleb233.mcas.syncGraph
import io.github.kaleb233.mcas.testServer
import java.time.Instant
import java.time.LocalDateTime
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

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
        val another = quick.beginAnother(first.id, now)
        assertEquals(another.id, quick.beginAnother(first.id, now).id, "a second tap on the same button")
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
        val web = server.web.create(Endpoints.episodes, EpisodeInput("2026-11-20", now - minutes(30), grade = 1))
        server.web.create(Endpoints.episodes, EpisodeInput("2026-11-19", now - minutes(25 * 60), grade = 1))
        server.web.create(Endpoints.episodes, EpisodeInput("2026-11-20", now - minutes(90), now - minutes(60), grade = 1))
        quick.refresh()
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
        quick.refresh()
        assertEquals(3, fakes.notifier.shown.getValue(begun.id).grade)
        server.web.delete(Endpoints.episodes, begun.id, changed.rev, now)
        quick.refresh()
        assertEquals(emptyList(), fakes.store.state.value)
        assertEquals(emptyMap(), fakes.notifier.shown)
    }

    @Test
    fun `an answer that was on its way does not take back what the person said meanwhile`() = runTest {
        val quick = reactions(paired())
        suspend fun refresh(meanwhile: suspend () -> Unit) {
            phone.after = {
                if (it == Endpoints.episodeList) {
                    phone.after = {}
                    meanwhile()
                }
            }
            quick.refresh()
        }
        lateinit var begun: QuickReaction
        refresh {
            begun = quick.tap()
            quick.grade(begun.id, 2)
        }
        assertEquals(listOf(begun.id to true), fakes.store.state.value.map { it.id to it.saved })
        assertEquals(setOf(begun.id), fakes.notifier.shown.keys, "it is in the journal, only not in that answer")
        refresh { quick.over(begun.id) }
        assertEquals(emptyList(), fakes.store.state.value, "over is over")
        assertEquals(emptyMap(), fakes.notifier.shown)
        assertEquals(now, server.web.episodes().single().endTime)
    }

    /** The person ends it in the web app, or changes how severe it is there. */
    private suspend fun onTheWeb(id: String, change: (EpisodeInput) -> EpisodeInput) = onTheWeb(server.web.episodes().single { it.id == id }, change)

    private suspend fun onTheWeb(stored: EpisodeDto, change: (EpisodeInput) -> EpisodeInput) {
        val input = EpisodeInput(stored.date, stored.startTime, stored.endTime, stored.grade, comment = stored.comment, baseRev = stored.rev)
        server.web.update(Endpoints.episodes, stored.id, change(input), now)
    }

    private fun said(episodes: List<EpisodeDto>) = episodes.sortedBy { it.startTime }.map { Said(it.startTime, it.grade, it.endTime) }

    @Test
    fun `a tap after it was over elsewhere is about another one, and so is what the person says then`() = runTest {
        val quick = reactions(paired())
        val first = quick.tap()
        quick.grade(first.id, 2)
        now += minutes(20)
        val end = now
        onTheWeb(first.id) { it.copy(endTime = end) }
        now += minutes(60)
        // The phone has not heard of the end.
        val tapped = now
        assertEquals(first.id, quick.tap().id)
        now += minutes(1)
        assertEquals(Kept.Saved, quick.grade(first.id, 4))
        assertEquals(listOf(Said(first.start, 2, end), Said(tapped, 4, null)), said(server.web.episodes()))
        val second = fakes.store.state.value.single()
        assertEquals(tapped to 4, second.start to second.grade)
        assertEquals(setOf(second.id), fakes.notifier.shown.keys)
        now += minutes(5)
        quick.over(second.id)
        assertEquals(listOf(Said(first.start, 2, end), Said(tapped, 4, now)), said(server.web.episodes()))
        assertEquals(emptyList(), fakes.store.state.value)
    }

    @Test
    fun `also if that one was deleted elsewhere, and before anything is said`() = runTest {
        val quick = reactions(paired())
        val first = quick.tap()
        quick.grade(first.id, 2)
        server.web.delete(Endpoints.episodes, first.id, server.web.episodes().single().rev, now)
        now += minutes(80)
        quick.tap()
        quick.refresh()
        val second = fakes.store.state.value.single()
        assertEquals(Triple(now, null, true), Triple(second.start, second.grade, second.id != first.id))
        assertEquals(setOf(second.id), fakes.notifier.shown.keys)
        assertEquals(emptyList(), server.web.episodes(), "without a grade there is no entry")
        // The window still asks about the first one: the answer finds the one it is about.
        assertEquals(second.id, quick.say(first.id, 3, tap = now)?.id)
        quick.save(second.id)
        assertEquals(listOf(Said(now, 3, null)), said(server.web.episodes()))
    }

    @Test
    fun `a tap while it went on is about that one, whatever happens to it later`() = runTest {
        val quick = reactions(paired())
        val first = quick.tap()
        quick.grade(first.id, 2)
        now += minutes(40)
        quick.tap()
        quick.refresh()
        assertEquals(emptyList(), fakes.store.state.value.single().again, "the journal says that it goes on")
        now += minutes(5)
        phone.down = Problem.Unreachable
        quick.tap()
        quick.refresh()
        now += minutes(5)
        val end = now
        onTheWeb(first.id) { it.copy(endTime = end) }
        now += minutes(5)
        assertEquals(Kept.Waiting, quick.grade(first.id, 3))
        phone.down = null
        assertTrue(quick.deliver())
        assertEquals(listOf(Said(first.start, 3, end)), said(server.web.episodes()))
        assertEquals(emptyList(), fakes.store.state.value)
    }

    @Test
    fun `without a connection nobody knows which one a tap is about, so it is settled later`() = runTest {
        val quick = reactions(paired())
        val first = quick.tap()
        quick.grade(first.id, 1)
        now += minutes(10)
        val end = now
        onTheWeb(first.id) { it.copy(endTime = end) }
        phone.down = Problem.Unreachable
        now += minutes(30)
        val tapped = now
        val scheduled = fakes.retry.scheduled
        quick.tap()
        quick.refresh()
        assertEquals(1, fakes.retry.scheduled - scheduled, "tried again later, but not anew with every look")
        now += minutes(1)
        quick.grade(first.id, 3)
        now += minutes(9)
        // Once more, only to say that it is over.
        quick.tap()
        now += minutes(1)
        val over = now
        assertEquals(Kept.Waiting, quick.over(first.id))
        phone.down = null
        assertTrue(quick.deliver())
        assertEquals(listOf(Said(first.start, 1, end), Said(tapped, 3, over)), said(server.web.episodes()))
        assertEquals(emptyList(), fakes.store.state.value)
    }

    /** The network puts the clock right while the window asks. */
    @Test
    fun `what was said after a tap is about it, whatever the clock says`() = runTest {
        val quick = reactions(paired())
        val first = quick.tap()
        quick.grade(first.id, 2)
        now += minutes(20)
        val end = now
        onTheWeb(first.id) { it.copy(endTime = end) }
        phone.down = Problem.Unreachable
        now += minutes(60)
        val tapped = quick.tap().let { now }
        now -= 14_000
        quick.grade(first.id, 4)
        phone.down = null
        now += minutes(1)
        assertTrue(quick.deliver())
        assertEquals(listOf(Said(first.start, 2, end), Said(tapped, 4, null)), said(server.web.episodes()))
    }

    @Test
    fun `it is settled as well when the clock was set back since`() = runTest {
        val quick = reactions(paired())
        val first = quick.tap()
        quick.grade(first.id, 1)
        now += minutes(150)
        quick.tap()
        val said = quick.say(first.id, 2)
        now -= minutes(120)
        assertEquals(Kept.Saved, quick.save(assertNotNull(said).id))
        assertEquals(listOf(Said(first.start, 2, null)), said(server.web.episodes()))
        assertEquals(emptyList(), fakes.store.state.value.single().again)
    }

    @Test
    fun `whoever taps only to say that it is over means the one that goes on`() = runTest {
        val quick = reactions(paired())
        val first = quick.tap()
        quick.grade(first.id, 1)
        now += minutes(10)
        val end = now
        onTheWeb(first.id) { it.copy(endTime = end) }
        now += minutes(30)
        quick.tap()
        quick.over(first.id)
        assertEquals(listOf(Said(first.start, 1, end)), said(server.web.episodes()))
        assertEquals(emptyList(), fakes.store.state.value)
        assertEquals(emptyMap(), fakes.notifier.shown)
    }

    /** With its own journal, in step with the server. */
    private suspend fun TestScope.synced(): AppGraph =
        syncGraph(folder.newFolder(), phone, appScope(), MemoryPairingStore(TestData.PAIRING.copy(sync = true)), { now }, reactions = fakes).also {
            it.session.load()
            it.session.fetch()
            advanceTimeBy(5_000)
        }

    /** One begun at home that is over in the web app; the phone, out of reach since, takes the next tap for it. */
    private suspend fun AppGraph.outOfReach(elsewhere: suspend (id: String) -> Unit): QuickReaction {
        val first = reactions.tap()
        assertEquals(Kept.Saved, reactions.grade(first.id, 2))
        assertNotNull(sync).engine.now().join()
        now += minutes(20)
        elsewhere(first.id)
        phone.down = Problem.Unreachable
        now += minutes(60)
        assertEquals(first.id, reactions.tap().id)
        return first
    }

    @Test
    fun `with sync, what is said is in the phone's own journal at once, and goes to the right one when the server has the say`() = runTest {
        val graph = synced()
        val engine = assertNotNull(graph.sync).engine
        val quick = graph.reactions
        val here = assertNotNull(graph.session.connection).api
        val first = graph.outOfReach { id -> onTheWeb(id) { it.copy(endTime = now) } }
        val end = now - minutes(60)
        val tapped = now
        val scheduled = fakes.retry.scheduled
        now += minutes(1)
        assertEquals(Kept.Saved, quick.grade(first.id, 4))
        assertEquals(listOf(Said(first.start, 4, null)), said(here.episodes()))
        now += minutes(30)
        val over = now
        assertEquals(Kept.Saved, quick.over(first.id))
        assertEquals(listOf(Said(first.start, 4, over)), said(here.episodes()))
        now += minutes(3 * 24 * 60)
        quick.refresh()
        assertTrue(quick.deliver())
        assertEquals(listOf(tapped), fakes.store.state.value.single().again.map { it.at }, "nobody can say yet which one it was about")
        assertEquals(scheduled, fakes.retry.scheduled, "the sync runs only while the app is in use")

        phone.down = null
        engine.now().join()
        quick.refresh()
        engine.now().join()
        val right = listOf(Said(first.start, 2, end), Said(tapped, 4, over))
        assertEquals(right to right, said(here.episodes()) to said(server.web.episodes()))
        assertEquals(emptyList(), engine.state.value.issues.map { it.id }, "nothing to ask the person")
        assertEquals(emptyList(), fakes.store.state.value)
        graph.session.connection?.close()
    }

    @Test
    fun `also if that one was deleted elsewhere before the tap`() = runTest {
        val graph = synced()
        val engine = assertNotNull(graph.sync).engine
        val first = graph.outOfReach { id -> server.web.delete(Endpoints.episodes, id, server.web.episodes().single().rev, now) }
        val tapped = now
        now += minutes(1)
        assertEquals(Kept.Saved, graph.reactions.grade(first.id, 3))
        phone.down = null
        engine.now().join()
        assertEquals(listOf(first.id), engine.state.value.issues.map { it.id }, "deleted there and changed here")
        graph.reactions.refresh()
        engine.now().join()
        assertEquals(listOf(Said(tapped, 3, null)), said(server.web.episodes()))
        assertEquals(emptyList(), engine.state.value.issues.map { it.id })
        assertEquals(listOf(tapped to 3), fakes.notifier.shown.values.map { it.start to it.grade })
        graph.session.connection?.close()
    }

    @Test
    fun `also if it was graded anew there when it ended`() = runTest {
        val graph = synced()
        val engine = assertNotNull(graph.sync).engine
        val first = graph.outOfReach { id -> onTheWeb(id) { it.copy(endTime = now, grade = 1) } }
        val end = now - minutes(60)
        val tapped = now
        now += minutes(1)
        graph.reactions.grade(first.id, 4)
        phone.down = null
        engine.now().join()
        graph.reactions.refresh()
        engine.now().join()
        assertEquals(listOf(Said(first.start, 1, end), Said(tapped, 4, null)), said(server.web.episodes()))
        assertEquals(emptyList(), engine.state.value.issues.map { it.id })
        graph.session.connection?.close()
    }

    /** Both sides have ended it, and the tap was before that: only the person knows. */
    @Test
    fun `what the web app has said since the tap is a question`() = runTest {
        val graph = synced()
        val engine = assertNotNull(graph.sync).engine
        val first = graph.outOfReach { }
        val tapped = now
        now += minutes(1)
        graph.reactions.grade(first.id, 3)
        now += minutes(5)
        onTheWeb(first.id) { it.copy(endTime = now) }
        val there = now
        now += minutes(5)
        graph.reactions.over(first.id)
        phone.down = null
        engine.now().join()
        graph.reactions.refresh()
        val issue = engine.state.value.issues.single()
        assertEquals(setOf("startTime"), issue.fields)
        assertEquals(listOf(tapped), fakes.store.state.value.single().again.map { it.at }, "not settled before that")
        engine.answer(issue, SyncAnswer.Fields(mapOf("startTime" to SyncSide.SERVER)))
        engine.now().join()
        graph.reactions.refresh()
        assertEquals(listOf(Said(first.start, 3, there)), said(server.web.episodes()))
        assertEquals(emptyList(), fakes.store.state.value)
        graph.session.connection?.close()
    }

    /** Changed here and elsewhere: the app only answers what it has brought about itself. */
    @Test
    fun `what the person has changed here is theirs to decide, also if they have tapped since`() = runTest {
        suspend fun asked(tap: Boolean, change: (EpisodeInput) -> EpisodeInput, elsewhere: suspend (EpisodeDto) -> Unit): List<Pair<SyncQuestion?, Set<String>>> {
            val graph = synced()
            val engine = assertNotNull(graph.sync).engine
            val here = assertNotNull(graph.session.connection).api
            now += minutes(24 * 60)
            val first = graph.reactions.tap()
            graph.reactions.grade(first.id, 2)
            engine.now().join()
            phone.down = Problem.Unreachable
            val entry = here.episodes().single { it.id == first.id }
            here.update(Endpoints.episodes, first.id, change(EpisodeInput(entry.date, entry.startTime, null, entry.grade, baseRev = entry.rev)), now)
            now += minutes(20)
            elsewhere(server.web.episodes().single { it.id == first.id })
            now += minutes(60)
            if (tap) graph.reactions.tap()
            now += minutes(1)
            if (tap) graph.reactions.grade(first.id, 4)
            phone.down = null
            engine.now().join()
            graph.reactions.refresh()
            engine.now().join()
            graph.session.connection?.close()
            fakes.store.update { emptyList() }
            return engine.state.value.issues.map { it.question to it.fields }
        }
        for (tap in listOf(false, true)) {
            assertEquals(listOf(null to setOf("startTime")), asked(tap, { it.copy(startTime = it.startTime - minutes(30)) }) { entry -> onTheWeb(entry) { it.copy(endTime = now) } })
            assertEquals(listOf(SyncQuestion.DELETED_ON_SERVER), asked(tap, { it.copy(comment = "after the oats") }) { server.web.delete(Endpoints.episodes, it.id, it.rev, now) }.map { it.first })
            assertEquals(listOf(null to setOf("grade")), asked(tap, { it.copy(grade = 1) }) { entry -> onTheWeb(entry) { it.copy(endTime = now, grade = 3) } })
        }
    }

    /** The first tap came while it went on, so what was said after it is about that one, and the web app says something else. */
    @Test
    fun `a grade from while it still went on is not taken back with what came later`() = runTest {
        val graph = synced()
        val engine = assertNotNull(graph.sync).engine
        val first = graph.outOfReach { }
        now += minutes(1)
        graph.reactions.grade(first.id, 1)
        now += minutes(9)
        onTheWeb(first.id) { it.copy(endTime = now, grade = 3) }
        now += minutes(30)
        val second = graph.reactions.tap().let { now }
        now += minutes(1)
        graph.reactions.grade(first.id, 4)
        phone.down = null
        engine.now().join()
        graph.reactions.refresh()
        engine.now().join()
        val issue = engine.state.value.issues.single()
        assertEquals(setOf("grade"), issue.fields)
        assertEquals(1L to 3L, (issue.phone.fields["grade"] as Number).toLong() to (issue.server?.fields?.get("grade") as Number).toLong(), "of the two, not what was said later")
        assertEquals(Said(second, 4, null), said(server.web.episodes()).last())
        graph.session.connection?.close()
    }

    @Test
    fun `deleted elsewhere after the tap, it is gone with all that was said about it`() = runTest {
        val graph = synced()
        val engine = assertNotNull(graph.sync).engine
        val first = graph.outOfReach { }
        graph.reactions.grade(first.id, 3)
        now += minutes(10)
        server.web.delete(Endpoints.episodes, first.id, server.web.episodes().single().rev, now)
        phone.down = null
        now += minutes(5)
        engine.now().join()
        graph.reactions.refresh()
        val issue = engine.state.value.issues.single()
        assertEquals(SyncQuestion.DELETED_ON_SERVER, issue.question)
        engine.answer(issue, SyncAnswer.Delete)
        engine.now().join()
        graph.reactions.refresh()
        assertEquals(emptyList(), fakes.store.state.value)
        assertEquals(emptyList(), server.web.episodes())
        assertEquals(emptyMap(), fakes.notifier.shown)
        graph.session.connection?.close()
    }

    @Test
    fun `of two taps the one after the deletion begins the new one`() = runTest {
        val graph = synced()
        val engine = assertNotNull(graph.sync).engine
        val first = graph.outOfReach { }
        now += minutes(20)
        server.web.delete(Endpoints.episodes, first.id, server.web.episodes().single().rev, now)
        now += minutes(60)
        val second = graph.reactions.tap().let { now }
        graph.reactions.grade(first.id, 3)
        phone.down = null
        now += minutes(1)
        engine.now().join()
        graph.reactions.refresh()
        engine.now().join()
        assertEquals(listOf(Said(second, 3, null)), said(server.web.episodes()))
        assertEquals(emptyList(), engine.state.value.issues.map { it.id })
        graph.session.connection?.close()
    }

    /** The rules of the phone have to know of a severe reaction, whether the server can be reached or not. */
    @Test
    fun `with sync and out of reach, a severe one holds a trial back, also after a second tap`() = runTest {
        val graph = synced()
        val here = assertNotNull(graph.session.connection).api
        val oats = here.create(Endpoints.foods, FoodInput("Oats", id = Ids.newId())).id
        here.create(
            Endpoints.trials,
            TrialInput("FOOD", oats, startDate = "2026-11-20", endDate = "2026-11-22", time = "07:00", start = TrialStartInput(), createdAt = now - minutes(60), id = Ids.newId()),
        )
        val first = graph.outOfReach { }
        assertEquals(emptyList(), here.get(Endpoints.trialList).single().safety.reasons.filter { it.grade == 4 })
        graph.reactions.grade(first.id, 4)
        assertEquals(1, here.get(Endpoints.trialList).single().safety.reasons.count { it.grade == 4 })
        graph.session.connection?.close()
    }

    @Test
    fun `with sync, nobody else knows one from out of its reach`() = runTest {
        val graph = synced()
        val quick = graph.reactions
        phone.down = Problem.Unreachable
        val begun = quick.tap()
        quick.grade(begun.id, 1)
        now += minutes(30)
        quick.tap()
        assertEquals(Kept.Saved, quick.grade(begun.id, 2))
        assertEquals(emptyList(), fakes.store.state.value.single().again, "nobody can have ended it")
        assertEquals(listOf(Said(begun.start, 2, null)), said(assertNotNull(graph.session.connection).api.episodes()))
        graph.session.connection?.close()
    }

    @Test
    fun `a tap that nobody answered is not forgotten when the notification says much later that it is over`() = runTest {
        val quick = reactions(paired())
        val first = quick.tap()
        quick.grade(first.id, 2)
        now += minutes(20)
        val end = now
        onTheWeb(first.id) { it.copy(endTime = end) }
        phone.down = Problem.Unreachable
        now += minutes(60)
        val tapped = quick.tap().let { now }
        now += minutes(40)
        val over = now
        quick.overFromNotification(first.id)
        phone.down = null
        assertTrue(quick.deliver())
        assertEquals(listOf(Said(first.start, 2, end)), said(server.web.episodes()))
        val asked = fakes.store.state.value.single()
        assertEquals(Triple(tapped, null, over), Triple(asked.start, asked.grade, asked.end), "how severe that one was has not been said")
        assertEquals(emptyMap(), fakes.notifier.shown, "it is over")
        assertEquals(Kept.Saved, quick.grade(asked.id, 1))
        assertEquals(Said(tapped, 1, over), said(server.web.episodes()).last())
    }

    @Test
    fun `an end from the web app stays when the phone was about to change something else`() = runTest {
        val quick = reactions(paired())
        val begun = quick.tap()
        quick.grade(begun.id, 2)
        now += minutes(20)
        phone.before = {
            if (it == Endpoints.episodes.update) {
                phone.before = {}
                onTheWeb(begun.id) { input -> input.copy(endTime = now) }
            }
        }
        assertEquals(Kept.Saved, quick.grade(begun.id, 1))
        assertEquals(listOf(Said(begun.start, 1, now)), said(server.web.episodes()))
        assertEquals(emptyList(), fakes.store.state.value)
    }

    @Test
    fun `the notification says what the journal has, also when saving brings it`() = runTest {
        val quick = reactions(paired())
        val begun = quick.tap()
        quick.grade(begun.id, 2)
        val stored = server.web.episodes().single()
        onTheWeb(stored) { it.copy(startTime = stored.startTime - minutes(10), grade = 4) }
        now += minutes(5)
        quick.grade(begun.id, 1)
        assertEquals(4 to begun.start - minutes(10), fakes.notifier.shown.getValue(begun.id).let { it.grade to it.start })
    }

    @Test
    fun `a grade from elsewhere that nobody saw here stays, also after a slip`() = runTest {
        val quick = reactions(paired())
        val begun = quick.tap()
        quick.grade(begun.id, 1)
        onTheWeb(begun.id) { it.copy(grade = 4) }
        // The person puts the 2 right while it is on its way.
        phone.after = {
            if (it == Endpoints.episodeList) {
                phone.after = {}
                quick.say(begun.id, 3)
            }
        }
        quick.grade(begun.id, 2)
        assertEquals(4, server.web.episodes().single().grade)
        assertEquals(4 to true, fakes.store.state.value.single().let { it.grade to it.saved })
        // Now they have seen it.
        quick.grade(begun.id, 2)
        assertEquals(2, server.web.episodes().single().grade)
    }

    @Test
    fun `what is said after a refusal reaches an entry that had arrived without an answer`() = runTest {
        val quick = reactions(paired())
        val begun = quick.tap()
        phone.after = { if (it == Endpoints.episodes.create) throw McasException(Problem.ConnectionLost) }
        assertEquals(Kept.Waiting, quick.grade(begun.id, 2))
        phone.after = {}
        phone.down = Problem.Server(401, ErrorCodes.DEVICE_REVOKED)
        assertTrue(quick.deliver(), "waiting does not help")
        assertIs<Problem.Server>(quick.problems.value[begun.id])
        phone.down = null
        now += minutes(5)
        quick.say(begun.id, 3)
        now += minutes(20)
        assertEquals(Kept.Saved, quick.over(begun.id))
        assertEquals(listOf(Said(begun.start, 3, now)), said(server.web.episodes()))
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

    /** The device was disconnected in the web app, and the app offers to pair it anew. */
    @Test
    fun `what is not in the journal yet comes along when the phone is paired anew`() = runTest {
        val graph = syncGraph(folder.root.resolve("unused"), phone, appScope(), MemoryPairingStore(TestData.PAIRING), { now }, reactions = fakes)
        graph.followMode()
        graph.session.load()
        advanceUntilIdle()
        val quick = graph.reactions
        val saved = quick.tap()
        quick.grade(saved.id, 1)
        now += minutes(7 * 60)
        phone.down = Problem.Server(401, ErrorCodes.DEVICE_REVOKED)
        val asked = quick.tap()
        now += minutes(7 * 60)
        val refused = quick.tap()
        assertIs<Kept.Failed>(quick.grade(refused.id, 3))
        graph.pairAgain()
        advanceUntilIdle()
        assertEquals(SessionState.NotSetUp, graph.session.state.value)
        assertEquals(setOf(asked.id, refused.id), fakes.store.state.value.map { it.id }.toSet())
        assertEquals(emptyMap(), fakes.notifier.shown, "without a journal nothing is asked")
        phone.down = null
        graph.session.paired(TestData.PAIRING)
        advanceUntilIdle()
        assertEquals(setOf(saved.id, refused.id), server.web.episodes().map { it.id }.toSet())
        assertEquals(setOf(asked.id, refused.id), fakes.notifier.shown.keys)
        // Whoever disconnects the phone on purpose leaves nothing behind.
        graph.session.forget()
        advanceUntilIdle()
        assertEquals(emptyList(), fakes.store.state.value)
    }

    @Test
    fun `so does a tap that may have been about another one`() = runTest {
        val graph = syncGraph(folder.root.resolve("unused"), phone, appScope(), MemoryPairingStore(TestData.PAIRING), { now }, reactions = fakes)
        graph.followMode()
        graph.session.load()
        advanceUntilIdle()
        val first = graph.reactions.tap()
        graph.reactions.grade(first.id, 2)
        onTheWeb(first.id) { it.copy(endTime = now) }
        phone.down = Problem.Server(401, ErrorCodes.DEVICE_REVOKED)
        now += minutes(60)
        graph.reactions.tap()
        graph.pairAgain()
        advanceUntilIdle()
        now += minutes(5)
        phone.down = null
        graph.session.paired(TestData.PAIRING)
        advanceUntilIdle()
        assertEquals(listOf(now - minutes(5)), fakes.store.state.value.map { it.start })
        assertEquals(1, fakes.notifier.shown.size)
    }

    @Test
    fun `after the phone was started again, what goes on is said again`() = runTest {
        val quick = reactions(paired())
        val begun = quick.tap()
        quick.grade(begun.id, 2)
        now += minutes(7 * 60)
        val asked = quick.tap()
        fakes.notifier.shown.clear()
        now += minutes(18 * 60)
        reactions(paired()).showAgain()
        assertEquals(setOf(asked.id), fakes.notifier.shown.keys, "the other one is a day old")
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
        // There is no server to wait for: what fails here fails now.
        now += minutes(5)
        val next = quick.tap()
        (graph.session.connection as LocalConnection).database.close()
        assertIs<Kept.Failed>(quick.grade(next.id, 2))
        assertIs<Problem.Local>(quick.problems.value[next.id])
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
            trouble(random, percent = 45) { lost++ }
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

    /** Every request may not leave the phone, not reach the server, be refused, lose its answer, or take longer than the app may run. */
    private fun trouble(random: Random, percent: Int, endless: Boolean = true, lost: () -> Unit = {}) {
        fun some(answers: Boolean): suspend (Endpoint<*, *>) -> Unit = {
            delay(random.nextLong(20))
            when (if (random.nextInt(100) < percent) random.nextInt(if (answers) 4 else 5) else -1) {
                0 -> throw McasException(if (answers) Problem.ConnectionLost else Problem.Unreachable).also { lost() }
                1 -> throw McasException(Problem.Timeout(outcomeUnknown = true)).also { lost() }
                2 -> throw McasException(Problem.Server(503, "unavailable")).also { lost() }
                3 -> if (endless) awaitCancellation() else throw McasException(Problem.ConnectionLost)
                4 -> throw McasException(Problem.Server(401, ErrorCodes.DEVICE_REVOKED)).also { lost() }
            }
        }
        phone.before = some(answers = false)
        phone.after = some(answers = true)
    }

    /** Today and the days around it. */
    private fun today(): Map<String, String> = Instant.ofEpochMilli(now).atZone(TestData.ZONE).toLocalDate().let { mapOf("from" to "${it.minusDays(1)}", "to" to "${it.plusDays(1)}") }

    /** One reaction as it really was: whatever was said about it last counts. */
    private class Truth(start: Long, val history: Int, var grade: Int? = null) {
        /** The last of them counts: the person may correct it in its sheet. */
        val starts = mutableListOf(start)
        val start get() = starts.last()
        var end: Long? = null
        var comment: String? = null
        var deleted = false

        /** It was graded 4 in the web app, and the phone has not shown that when the person said something else: then the 4 stays. */
        var unseen: Boolean? = null

        /** The phone took a grade for another reaction, and the web app changed this one before that was settled: the severe one of both may stay. */
        var severe: Int? = null

        val goesOn get() = end == null && !deleted
    }

    private fun noTrouble() {
        phone.before = {}
        phone.after = {}
    }

    @Test
    fun `whatever happens in the web app meanwhile, every tap has its reaction, with what the person said about it`() = runTest(timeout = 10.minutes) {
        histories(HISTORIES, paired())
        advanceUntilIdle()
    }

    @Test
    fun `with sync as well`() = runTest(timeout = 10.minutes) {
        val graph = synced()
        histories(HISTORIES / 2, graph.session, assertNotNull(graph.sync).engine)
        graph.session.connection?.close()
    }

    /** The window of the [tap] that was taken for the reaction [id]: what it shows by now. */
    private suspend fun QuickReactions.window(id: String, tap: Long): QuickReaction? {
        val all = fakes.store.state.value
        val shown = all.of(id, tap)
        if (shown != null && shown.fresh && shown.tappedAt == tap && (all - shown).goingOn(tap) != null) reconsider(tap)
        return find(id, tap)
    }

    /** Whatever changes it, a notification says what the phone knows. */
    private fun assertNotified(history: Int) {
        fun QuickReaction.told() = id to Triple(start, grade, doubtful)
        val expected = fakes.store.state.value.filter { it.tapped && it.goesOn(now) }.associate { it.told() }
        assertEquals(expected, fakes.notifier.shown.values.filter { it.goesOn(now) }.associate { it.told() }, "history $history")
    }

    /**
     * The phone hears of the web app late or never; the person taps, says something in the window, and closes the app in between. With
     * [sync], what they say is in the phone's own journal at once, and what is changed on both sides becomes a question to them (ADR 0022).
     */
    private suspend fun TestScope.histories(count: Int, session: Session, sync: SyncEngine? = null) {
        val truths = mutableListOf<Truth>()
        var late = 0
        var elsewhere = 0
        // The phone's own journal; client mode has none.
        val here = if (sync != null) assertNotNull(session.connection).api else null
        for (seed in FIRST until FIRST + count) {
            val random = Random(seed)
            fakes.store.pause = { delay(random.nextLong(5)) }
            // Sometimes the phone is out of reach most of the time.
            val percent = listOf(10, 30, 70).random(random)
            trouble(random, percent, endless = sync == null)
            var quick = reactions(session)
            var about = Truth(now, seed).also(truths::add)
            var tap = now
            var id = quick.tap().id
            // Not after another one has begun in the web app: that one needs a tap here first.
            var open = true

            /** What was said in the window is in the phone's own journal, whether the server answers or not. */
            suspend fun assertHere(said: (EpisodeDto) -> Boolean) {
                // Without a grade there is no entry.
                val kept = quick.find(id, tap)?.takeIf { it.grade != null } ?: return
                val entry = (here ?: return).episodes().find { it.id == kept.id }
                assertTrue(entry != null && said(entry), "history $seed: the phone's own journal has $entry")
            }

            /** The phone itself has it, and not something else in its place. */
            fun known() = fakes.store.state.value.any { it.start in about.starts }
            repeat(random.nextInt(4, 14)) {
                now += minutes(random.nextInt(1, 25))
                if (random.nextInt(4) == 0) quick = reactions(session)
                // The app's requests end by themselves after a while; these here do not.
                if (random.nextInt(4) == 0) withTimeoutOrNull(9_000) { quick.refresh() }
                if (sync != null && random.nextInt(3) == 0) sync.now().join()
                // The app looks whenever something changes, also while something is being saved.
                val looking = if (random.nextInt(3) == 0) launch { delay(random.nextLong(100)); withTimeoutOrNull(9_000) { quick.refresh() } } else null
                val inJournal = server.web.get(Endpoints.episodeList, query = today()).map { it.episode }.find { it.startTime in about.starts }
                when (random.nextInt(if (sync == null) 11 else 13)) {
                    0, 1, 2 -> {
                        id = quick.tap().id
                        tap = now
                        open = true
                        if (!about.goesOn) {
                            // One that nobody has ended goes on, as far as anybody can tell.
                            about = truths.findLast { it.history == seed && it.goesOn } ?: Truth(now, seed).also(truths::add)
                            if (about.start == now && quick.find(id, tap)?.tappedAt != tap) late++
                        }
                    }
                    3, 4, 5 -> if (open && !about.deleted) {
                        var shown = quick.window(id, tap)
                        if (shown?.fresh == true && shown.start !in about.starts) {
                            if (about.start == tap) {
                                // It asks about a tap that was not answered before, but this one is new.
                                shown = quick.beginAnother(shown.id, tap)
                                id = shown.id
                            } else {
                                // It asks about a new one, for the phone has not heard of the one from the web app.
                                about = Truth(shown.start, seed).also(truths::add)
                            }
                        }
                        val grade = random.nextInt(1, 4)
                        val kept = quick.say(id, grade, tap = tap)
                        if (kept == null) {
                            assertNotNull(about.end, "history $seed: the window is gone, but the reaction goes on")
                        } else {
                            // Said about the one that goes on, whichever the phone took that for, it is the last word.
                            if (about.unseen == true && (shown?.grade == 4 || shown?.start !in about.starts)) about.unseen = false
                            if (about.unseen != true) about.grade = grade
                            val saved = quick.save(kept.id)
                            if (sync != null) assertNotEquals(Kept.Waiting, saved, "history $seed")
                            assertHere { it.grade == grade || about.unseen == true && it.grade == 4 }
                        }
                    }
                    6 -> if (open && !about.deleted && quick.window(id, tap)?.grade != null) {
                        val kept = quick.sayOver(id, tap = tap)?.also { quick.save(it.id) }
                        assertHere { it.endTime != null }
                        // That closes the window.
                        open = false
                        when {
                            // They tapped only for this: it is about the one before, which was over already.
                            about.grade == null && about.goesOn && now - about.start < QuickReaction.MOMENT_MS -> {
                                truths -= about
                                about = truths.last()
                            }
                            kept != null && about.goesOn -> about.end = now
                        }
                    }
                    7, 8 -> if (inJournal != null && inJournal.endTime == null && about.goesOn) {
                        onTheWeb(inJournal) { it.copy(endTime = now) }
                        about.end = now
                        if (inJournal.grade != about.grade && fakes.store.state.value.none { it.start in about.starts && it.grade == about.grade }) about.severe = maxOf(inJournal.grade, about.grade ?: 0)
                    }
                    // Not while the phone takes what is said here for another one: of the two, the last word would count.
                    9 -> if (inJournal != null && random.nextBoolean() && about.unseen == null && known()) {
                        onTheWeb(inJournal) { it.copy(grade = 4) }
                        about.grade = 4
                        about.unseen = true
                    } else if (inJournal != null && !about.deleted && (sync != null || fakes.store.state.value.none { it.again.isNotEmpty() })) {
                        // Without its own journal the phone cannot find out whether that was before the tap or after it.
                        if (sync == null) noTrouble()
                        server.web.delete(Endpoints.episodes, inJournal.id, server.web.get(Endpoints.episodeList, query = today()).single { it.episode.id == inJournal.id }.episode.rev, now)
                        about.deleted = true
                        open = false
                        trouble(random, percent, endless = sync == null)
                    }
                    10 -> if (!about.goesOn) {
                        val grade = random.nextInt(1, 4)
                        server.web.create(Endpoints.episodes, EpisodeInput("${Instant.ofEpochMilli(now).atZone(TestData.ZONE).toLocalDate()}", now, grade = grade))
                        about = Truth(now, seed, grade).also(truths::add)
                        open = false
                        elsewhere++
                    }
                    // In the app's own sheet, on what the phone's journal shows. Not while a tap is open: the entry is about two of them then.
                    11, 12 -> here?.episodes()?.find { it.startTime in about.starts }?.let { entry ->
                        if (about.deleted || fakes.store.state.value.none { it.id == entry.id && it.saved && it.again.isEmpty() }) return@let
                        if (random.nextBoolean()) about.starts += entry.startTime - 60_000 else about.comment = "said at $now"
                        val input = EpisodeInput(entry.date, about.start, entry.endTime, entry.grade, entry.suspectedFoodIds, entry.suspectedTagIds, about.comment ?: entry.comment, baseRev = entry.rev)
                        here.update(Endpoints.episodes, entry.id, input, now)
                        quick.refresh()
                    }
                }
                looking?.join()
                assertNotified(seed)
            }
            // Whatever began with a tap and nobody has answered yet is asked about, at the latest with the next look.
            for (truth in truths.filter { it.history == seed && it.grade == null && it.goesOn }) {
                assertTrue(fakes.store.state.value.any { kept -> kept.grade == null && kept.start <= truth.start || kept.again.any { it.at == truth.start } }, "history $seed: a tap is lost")
            }
            if (random.nextBoolean()) {
                noTrouble()
                assertTrue(reactions(session).deliver())
            }
            now += minutes(24 * 60)
        }
        noTrouble()
        fakes.store.pause = {}
        assertTrue(reactions(session).deliver())
        if (sync != null) settle(sync, assertNotNull(here), truths, reactions(session))
        val entered = server.web.episodes().associateBy { it.startTime }
        val expected = truths.filter { !it.deleted && it.grade != null }
        val wrong = expected.filter { was -> entered[was.start].let { it == null || it.grade != was.grade && it.grade != was.severe || it.endTime != was.end || it.comment != was.comment } }
            .map { was -> "history ${was.history}: was ${Said(was.start, checkNotNull(was.grade), was.end)} ${was.comment}, entered ${entered[was.start]}" }
        assertEquals(emptyList(), wrong.take(5), "${wrong.size} wrong")
        val extra = entered.filterKeys { start -> expected.none { it.start == start } }.values.map { more -> "history ${truths.findLast { it.starts.first() <= more.startTime }?.history}: $more" }
        assertEquals(emptyList(), extra.take(5), "${extra.size} entries too many")
        assertEquals(expected.size, server.web.episodes().size)
        assertTrue(late > count / 30, "$late taps were taken for a reaction that was over")
        assertTrue(elsewhere > count / 30, "$elsewhere reactions began in the web app")
        now += QuickReactions.ASK_MS
        reactions(session).deliver()
        assertEquals(emptyList(), fakes.store.state.value)
    }

    /**
     * The person answers what the sync asks: the last thing that was said counts, here or there. Had the app answered in their place, or lost a
     * question, something else would be in the journal now.
     */
    private suspend fun settle(sync: SyncEngine, here: McasApi, truths: List<Truth>, quick: QuickReactions) {
        // Answers may bring up what waited behind them.
        repeat(3) {
            sync.now().join()
            quick.refresh()
            sync.now().join()
            for (issue in sync.state.value.issues) {
                val truth = truths.single { truth -> issue.phone.fields["startTime"] in truth.starts || issue.server?.fields?.get("startTime") in truth.starts }
                fun right(side: SyncContent?, group: String) = side != null && when (group) {
                    "grade" -> (side.fields["grade"] as Number?)?.toInt() == truth.grade
                    "comment" -> side.fields["comment"] == truth.comment
                    else -> side.fields["endTime"] == truth.end
                }
                if (issue.question != null) assertEquals(Decision.Done, sync.answer(issue, if (truth.deleted) SyncAnswer.Delete else SyncAnswer.Keep))
                val left = sync.state.value.issues.find { it.id == issue.id } ?: continue
                sync.answer(left, SyncAnswer.Fields(left.fields.associateWith { if (right(issue.phone, it)) SyncSide.PHONE else SyncSide.SERVER }))
                // Corrected here and ended there: neither side has both, so the person puts the rest right.
                here.episodes().find { it.id == issue.id && it.startTime != truth.start }?.let { entry ->
                    here.update(Endpoints.episodes, entry.id, EpisodeInput(entry.date, truth.start, entry.endTime, entry.grade, comment = entry.comment, baseRev = entry.rev), now)
                }
            }
        }
        sync.now().join()
        quick.refresh()
        sync.now().join()
        assertEquals(emptyList(), sync.state.value.issues.map { it.id })
    }

    private companion object {
        /** More of them: `MCAS_HISTORIES=1400`, and others: `MCAS_FIRST=5000`. Many at once take long, for each reads the whole journal. */
        val HISTORIES = System.getenv("MCAS_HISTORIES")?.toInt() ?: 300
        val FIRST = System.getenv("MCAS_FIRST")?.toInt() ?: 1
    }
}
