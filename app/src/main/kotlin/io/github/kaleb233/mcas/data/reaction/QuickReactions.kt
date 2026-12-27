package io.github.kaleb233.mcas.data.reaction

import com.mcas.core.analysis.Reactions
import com.mcas.core.api.Endpoints
import com.mcas.core.api.EpisodeDto
import com.mcas.core.api.EpisodeInput
import com.mcas.core.api.EpisodeSummaryDto
import com.mcas.core.api.McasJson
import com.mcas.core.sync.SyncAnswer
import com.mcas.core.sync.SyncIssue
import com.mcas.core.sync.SyncQuestion
import com.mcas.core.sync.SyncSide
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.data.Connection
import io.github.kaleb233.mcas.data.LocalConnection
import io.github.kaleb233.mcas.data.RowResult
import io.github.kaleb233.mcas.data.RowSave
import io.github.kaleb233.mcas.data.RowState
import io.github.kaleb233.mcas.data.Session
import io.github.kaleb233.mcas.data.SessionState
import io.github.kaleb233.mcas.data.Update
import io.github.kaleb233.mcas.data.reminder.AnswerRetry
import io.github.kaleb233.mcas.data.reminder.isClient
import io.github.kaleb233.mcas.data.reminder.mayPass
import io.github.kaleb233.mcas.data.reminder.ready
import io.github.kaleb233.mcas.data.sendRow
import io.github.kaleb233.mcas.local.SyncEngine
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** Where the phone keeps them. */
interface ReactionStore {
    val state: Flow<List<QuickReaction>>

    suspend fun update(change: (List<QuickReaction>) -> List<QuickReaction>)
}

/** What became of something the person said about a reaction. */
sealed interface Kept {
    data object Saved : Kept

    /** The server cannot be reached; saved as soon as it can. */
    data object Waiting : Kept

    /** The journal does not take it. The phone keeps it: the start of a reaction cannot be found out again. */
    data class Failed(val problem: Problem?) : Kept

    /** The reaction was deleted somewhere else in the meantime. */
    data object Gone : Kept
}

/** The notification of a reaction; a fake in tests. */
interface ReactionNotifier {
    /** Whether Android shows it at all. */
    val allowed: Boolean

    /** What there is to say about [reaction] now, in place of what was said before; gone by itself [until] then (epoch ms). */
    fun show(reaction: QuickReaction, until: Long)

    /** Right after "over": what became of it, for a moment. */
    fun over(reaction: QuickReaction, kept: Kept, until: Long)

    fun remove(id: String)

    fun removeAll()
}

/**
 * Reactions with one tap: the start is kept first, everything else is asked afterwards. However often the app is stopped or a
 * request gets lost in between, there is one entry in the end, with the start the person tapped.
 */
class QuickReactions(
    private val session: Session,
    private val store: ReactionStore,
    private val retry: AnswerRetry,
    private val notifier: ReactionNotifier,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    private val sending = Mutex()
    private val _problems = MutableStateFlow<Map<String, Problem?>>(emptyMap())

    /** All that the phone keeps. */
    val kept: Flow<List<QuickReaction>> get() = store.state

    /** Why the journal did not take a reaction, by its id; tried again whenever the app is opened. */
    val problems: StateFlow<Map<String, Problem?>> = _problems.asStateFlow()

    /** Whether Android shows the notification. */
    val allowed: Boolean get() = notifier.allowed

    /** The reaction [id]. With the [tap] that brought the person here, the one this began, should [id] turn out to be over by then ([of]). */
    suspend fun find(id: String, tap: Long? = null): QuickReaction? = store.state.first().of(id, tap)

    // ---- What the person taps and says (about the reaction that find tells) ------------------------

    /**
     * The person tapped [at] this time. While a reaction goes on, the tap is about that one: a second tap by mistake never makes a
     * second reaction. The phone may not know yet that it is over; then the tap was about another one ([QuickReaction.decided]). Null:
     * nothing is set up, so there is no journal it could be for.
     */
    suspend fun begin(at: Long = clock()): QuickReaction? {
        if (session.state.value == SessionState.NotSetUp) return null
        lateinit var begun: QuickReaction
        update { all ->
            val kept = all.filterNot { it.isOver(at) }
            begun = kept.goingOn(at)?.tappedAgain(at) ?: new(at)
            kept.filterNot { it.id == begun.id } + begun
        }
        // Also if the person had put it aside.
        show(begun)
        // Whether it still went on then has to be found out, also if nobody opens the app again. Not with every look at the journal: that
        // would start the pauses between the attempts anew. With sync the next one tells, and that runs only while the app is in use.
        if (session.connection !is LocalConnection && begun.again.any { it.at == at }) retry.schedule()
        return begun
    }

    /**
     * Since the [tap] that began one the phone has heard that another was going on, and the person has not said anything yet: the tap is about
     * that one, as if the phone had known. Only in front of their eyes, for they may mean another one ([beginAnother]).
     */
    suspend fun reconsider(tap: Long) = update { all ->
        val begun = all.find { it.fresh && it.tappedAt == tap } ?: return@update all
        val rest = all - begun
        val going = rest.goingOn(tap) ?: return@update all
        rest.map { if (it.id == going.id) it.tappedAgain(tap).insteadOf(begun) else it }
    }

    /** The tap [at] this time was about another reaction than [id], which goes on. */
    suspend fun beginAnother(id: String, at: Long): QuickReaction {
        lateinit var begun: QuickReaction
        update { all ->
            begun = all.find { it.tapped && it.tappedAt == at } ?: new(at)
            all.filterNot { it.id == begun.id }.map { if (it.id == id) it.asking(it.again.filter { tap -> tap.at != at }) else it } + begun
        }
        return begun
    }

    private fun new(at: Long) = QuickReaction(tappedAt = at, start = at, day = date(at).toString(), row = RowSave(key = ROW, createdAt = at))

    private fun date(at: Long): LocalDate = Instant.ofEpochMilli(at).atZone(zone()).toLocalDate()

    /** It began [minutes] before the tap. Only until it is in the journal; after that, its sheet is the place to change it. */
    suspend fun beganEarlier(id: String, minutes: Int, tap: Long? = null) {
        change(id, tap) { reaction ->
            val start = reaction.tappedAt - minutes * 60_000L
            if (reaction.grade != null) reaction else reaction.copy(start = start, day = date(start).toString())
        }
    }

    /** Keeps how severe the person said it is, which makes it an entry once it is [save]d. Null: it is not here any more. */
    suspend fun say(id: String, grade: Int, at: Long = clock(), tap: Long? = null): QuickReaction? = change(id, tap) { it.graded(grade, at) }

    /** Keeps that it is over since [at]; what was said first counts. Null: it is not here any more. */
    suspend fun sayOver(id: String, at: Long = clock(), tap: Long? = null): QuickReaction? =
        change(id, tap) { if (it.end == null) it.ended(at) else it }.also { if (it == null) notifier.remove(id) }

    suspend fun grade(id: String, grade: Int, at: Long = clock()): Kept = say(id, grade, at)?.let { save(id) } ?: Kept.Gone

    suspend fun over(id: String, at: Long = clock()): Kept = sayOver(id, at)?.let { save(id) } ?: Kept.Gone

    /** "Over" in the notification, which then says what became of it. */
    suspend fun overFromNotification(id: String, at: Long = clock()) {
        // Its notification stays until it can say that.
        val reaction = change(id, follows = false) { if (it.end == null) it.ended(at) else it } ?: return notifier.remove(id)
        val kept = save(id)
        if (kept == Kept.Gone) notifier.remove(id) else notifier.over(reaction, kept, clock() + NOTE_MS)
        (session.connection as? LocalConnection)?.sync?.engine?.now()?.join()
    }

    /** The tap was a mistake: nothing of it stays. Once it may be in the journal, its sheet is the place to delete it. */
    suspend fun discard(id: String, tap: Long? = null) {
        update { all -> all - setOfNotNull(all.of(id, tap)?.takeIf { it.grade == null || it.onlyHere }) }
    }

    /** The person has deleted it in its sheet, and with it what the last taps were taken for. */
    suspend fun deleted(id: String) = drop(id)

    // ---- What the journal says ---------------------------------------------------------------------

    /**
     * Looks at what the journal says about the reactions kept here: what was changed elsewhere counts, unless the person said something
     * here that is not saved yet, and one that was begun elsewhere and goes on is known from now on. Without an answer all stays as it is.
     */
    suspend fun refresh() {
        val connection = (session.ready() as? SessionState.Ready)?.connection ?: return
        val asked = store.state.first()
        val today = date(clock())
        // With sync, a tap may be settled only days later. At the end one day more than there can be: the person may have travelled west since.
        val from = (asked.filter { it.again.isNotEmpty() }.map { LocalDate.parse(it.day) } + today).min().minusDays(1)
        val look = try {
            look(connection, asked, from..today.plusDays(1))
        } catch (e: McasException) {
            // The next look, or the job that tries again, may have an answer.
            return
        }
        learn(asked, look)
        // A tap was about another reaction after all, and what the person said since has to go there.
        if (store.state.first().any { reaction -> reaction.waits && asked.none { it.id == reaction.id && it.waits } }) deliver()
    }

    /** What the [journal] has about [days]. For each reaction with a tap to settle also until when that is known, and if it is gone, since when. */
    private class Look(val journal: List<EpisodeSummaryDto>, val days: ClosedRange<LocalDate>, val known: Map<String, Long>, val deleted: Map<String, Long>)

    private suspend fun look(connection: Connection, reactions: List<QuickReaction>, days: ClosedRange<LocalDate>): Look {
        val open = reactions.filter { it.again.isNotEmpty() }.map { it.id }
        val known = open.associateWith { knownUntil(connection, it) }
        val journal = connection.api.get(Endpoints.episodeList, query = mapOf("from" to "${days.start}", "to" to "${days.endInclusive}"))
        val gone = open.filter { id -> journal.none { it.episode.id == id } }
        return Look(journal, days, known, gone.mapNotNull { id -> (connection as? LocalConnection)?.deletedAt(EPISODES, id)?.let { id to it } }.toMap())
    }

    /**
     * Until when the journal is known to have what was entered elsewhere about the reaction [id]. With sync the phone has its own, which
     * knows it since the last sync, and not before the person has answered what the sync asks about it.
     */
    private suspend fun knownUntil(connection: Connection, id: String): Long {
        // The clock may have been set back since the last tap.
        val now = maxOf(clock(), find(id)?.doubtful ?: 0)
        val local = connection as? LocalConnection
        val sync = local?.sync ?: return now
        // The pairing is lost, so the server will not say any more; or it has never heard of this one.
        if (sync.link == null || !sync.engine.mayKnow(EPISODES, id)) return now
        withdraw(sync.engine, local.api, id)
        return if (sync.engine.question(id) != null) 0 else sync.engine.state.value.lastSuccess ?: 0
    }

    private fun SyncEngine.question(id: String): SyncIssue? = state.value.issues.find { it.table.name == EPISODES && it.id == id }

    /**
     * What the person said after a tap that nobody could settle is in the phone's journal for the reaction [id] ([Ahead]), so the sync may ask
     * about it when that one was ended or deleted elsewhere. If it was over by the time of the tap, there is nothing to decide: what they said is about
     * another one. But only if the phone has nothing else to say there; what the person had said or changed before is theirs to decide.
     */
    private suspend fun withdraw(engine: SyncEngine, api: McasApi, id: String) {
        val reaction = find(id) ?: return
        val ahead = reaction.ahead?.takeIf { it.sent } ?: return
        val issue = engine.question(id) ?: return
        val server = issue.server ?: return
        val late = reaction.again.lateFor(if (server.deleted) issue.serverUpdatedAt else server.fields["endTime"] as? Long) ?: return
        val here = try {
            around(api, reaction).find { it.episode.id == id }?.episode ?: return
        } catch (e: McasException) {
            return
        }
        val was = ahead.entry
        val graded = late.grade == was.grade && (here.grade == was.grade || here.grade in ahead.grades)
        val timed = here.startTime == was.startTime && here.date == was.date && (here.endTime == was.endTime || here.endTime == ahead.end)
        val rest = here.copy(startTime = was.startTime, endTime = was.endTime, date = was.date, grade = was.grade, rev = was.rev, updatedAt = was.updatedAt)
        val answer = when (issue.question) {
            SyncQuestion.DELETED_ON_SERVER -> SyncAnswer.Delete.takeIf { graded && timed && rest == was }
            null -> issue.fields.filter { it == "grade" && graded || it == "startTime" && timed }.takeIf { it.isNotEmpty() }?.let { mine -> SyncAnswer.Fields(mine.associateWith { SyncSide.SERVER }) }
            else -> null
        }
        if (answer != null) engine.answer(issue, answer)
    }

    /** What has changed here since the question ([asked]) is left to the next time: the answer may be older. */
    private suspend fun learn(asked: List<QuickReaction>, look: Look) {
        val now = clock()
        update { all ->
            val old = all.filter { it.row.state == RowState.Done && it in asked && LocalDate.parse(it.day) in look.days }
            val settled = old.fold(all) { kept, reaction -> kept.decided(reaction.id, look) }
            val others = look.journal.filter { summary -> (settled + all + asked).none { it.id == summary.episode.id } }.map { it.toQuick() }.filter { it.start <= now && it.goesOn(now) }
            settled + others
        }
        tidy()
    }

    /** What becomes of the reaction [id] among these ([QuickReaction.decided]). */
    private fun List<QuickReaction>.decided(id: String, look: Look): List<QuickReaction> {
        val reaction = find { it.id == id } ?: return this
        val summary = look.journal.find { it.episode.id == id }
        // The person may have said here that one is over, and the journal does not know it yet.
        fun goingOn(at: Long): QuickReaction? = look.journal.filter { it.episode.id != id && it.episode.wentOn(at) }
            .map { going -> find { it.id == going.episode.id } ?: going.toQuick() }.filter { it.end == null || it.end > at }.maxByOrNull { it.start }
        val decided = reaction.decided(summary?.episode, look.deleted[id], look.known[id] ?: 0, ::goingOn, ::new)
            .map { if (it.id == id && summary != null) it.copy(critical = summary.critical) else it }
        return filterNot { kept -> kept.id == id || decided.any { it.id == kept.id } } + decided
    }

    private fun EpisodeDto.wentOn(at: Long) = at - startTime in 0 until Reactions.OPEN_EPISODE_MS && (endTime ?: Long.MAX_VALUE) > at

    /** The phone was started again: what goes on is said again, Android has forgotten it. */
    suspend fun showAgain() {
        tidy()
        store.state.first().forEach(::show)
    }

    /** Nothing is set up any more: what waited has nowhere to go, and whose reactions these were is over. Except for [carryOver]. */
    suspend fun forget() {
        notifier.removeAll()
        _problems.value = emptyMap()
        val now = clock()
        val all = store.state.first()
        val carried = all.filter { it.carried && now - (it.doubtful ?: it.tappedAt) < ASK_MS }
        if (carried != all) store.update { current -> current.filter { it in carried } }
    }

    /** The phone is about to be paired anew: what is not in the journal yet goes with it, for its start cannot be found out again. */
    suspend fun carryOver() = update { all -> all.filterNot { it.saved && it.again.isEmpty() }.map { it.copy(carried = true) } }

    // ---- Keeping ---------------------------------------------------------------------------------------

    /** Changes what is kept. The notifications say it as well, unless something else is about to be said there. */
    private suspend fun update(follows: Boolean = true, change: (List<QuickReaction>) -> List<QuickReaction>) {
        var before = emptyList<QuickReaction>()
        var after = emptyList<QuickReaction>()
        store.update { all ->
            before = all
            change(all).also { after = it }
        }
        if (!follows) return
        for (was in before) if (was.end == null && after.none { it.id == was.id && it.end == null }) notifier.remove(was.id)
        for (reaction in after) if (before.none { it.id == reaction.id && it.told == reaction.told }) show(reaction)
    }

    /** What its notification says, and where that leads. Whoever has put it aside does not get it back for less. */
    private val QuickReaction.told: List<Any?> get() = listOf(start, day, grade, doubtful)

    /** Changes one of them in the store, found there as by [find]; null if it is not there (any more). */
    private suspend fun change(id: String, tap: Long? = null, follows: Boolean = true, change: (QuickReaction) -> QuickReaction): QuickReaction? {
        var changed: QuickReaction? = null
        update(follows) { all ->
            val which = all.of(id, tap)?.id
            all.map { if (it.id == which) change(it).also { now -> changed = now } else it }
        }
        return changed
    }

    private suspend fun drop(id: String) {
        update { all -> all.filterNot { it.id == id } }
        notifier.remove(id)
    }

    /** Nothing is left to ask or to save. */
    private fun QuickReaction.isOver(now: Long): Boolean = when {
        grade == null -> now - tappedAt >= ASK_MS
        saved && again.isEmpty() -> !goesOn(now)
        else -> false
    }

    private suspend fun tidy() {
        val now = clock()
        val over = store.state.first().filter { it.isOver(now) }.ifEmpty { return }
        update { all -> all.filterNot { it.isOver(now) } }
        over.forEach { notifier.remove(it.id) }
    }

    private fun show(reaction: QuickReaction) {
        if (reaction.tapped && reaction.goesOn(clock())) notifier.show(reaction, reaction.start + RUNNING_MS)
    }

    // ---- Saving ----------------------------------------------------------------------------------------

    /** Saves what waits; false as long as something still has to. */
    suspend fun deliver(): Boolean = sending.withLock {
        if (session.ready() is SessionState.Ready && store.state.first().any { it.carried }) {
            // The phone is paired again.
            update { all -> all.map { it.copy(carried = false) } }
            store.state.first().forEach(::show)
        }
        val all = store.state.first().filter { it.waits || it.again.isNotEmpty() }.map { send(it.id) }
        tidy()
        all.none { it == Kept.Waiting }
    }

    /**
     * Saves what the person said about [id]. The job that tries again is set first: a window that has just been closed is no
     * reason for Android to keep the app running until the server has answered.
     */
    suspend fun save(id: String): Kept {
        session.ready()
        if (session.isClient) retry.schedule()
        val kept = withTimeoutOrNull(SEND_MS) { sending.withLock { send(id) } } ?: Kept.Waiting
        if (kept == Kept.Waiting && !session.isClient) retry.schedule()
        tidy()
        return kept
    }

    /** Saves one, and the other reaction that what was said turns out to be about: with several taps that may be the next but one. */
    private suspend fun send(id: String): Kept {
        val sent = mutableSetOf(id)
        while (true) {
            val kept = sendOne(sent.last())
            sent += store.state.first().find { it.waits && it.id !in sent && sent.any(it.insteadOf::contains) }?.id ?: return kept
        }
    }

    private suspend fun sendOne(id: String): Kept {
        val state = session.ready()
        val connection = (state as? SessionState.Ready)?.connection
        val kept = when {
            connection != null -> try {
                sendOne(connection, id)
            } catch (e: McasException) {
                later(e.problem)
            }
            // The data is on its way to this phone: when it is here.
            state is SessionState.Fetching -> Kept.Waiting
            else -> Kept.Failed((state as? SessionState.Unavailable)?.problem)
        }
        _problems.update { if (kept is Kept.Failed) it + (id to kept.problem) else it - id }
        if (kept == Kept.Gone) drop(id)
        return kept
    }

    /** Only a server can be waited for: what fails on this phone fails now. */
    private fun later(problem: Problem): Kept = if (mayPass(problem)) Kept.Waiting else Kept.Failed(problem)

    /** First the entry, then what was said about it since; that may be more by then. */
    private suspend fun sendOne(connection: Connection, id: String): Kept {
        val local = connection as? LocalConnection
        var written = false
        var looked = false
        while (true) {
            val reaction = find(id) ?: return Kept.Gone
            if (reaction.row.state != RowState.Done) {
                if (!reaction.waits) break
                when (val result = enter(connection.api, id)) {
                    null, RowResult.Gone -> {
                        // Deleted elsewhere since it had arrived: a tap after that was about another one.
                        if (find(id)?.again?.isNotEmpty() == true) decide(id, look(connection, listOf(reaction), reaction.around))
                        return Kept.Gone
                    }
                    // What was said after another tap may be about another one, which the next round finds out.
                    is RowResult.Saved -> change(id) { if (it.again.isEmpty()) it.settled(result.answer.value) else it }
                    is RowResult.Unknown -> return later(result.problem)
                    is RowResult.Failed -> return later(result.problem)
                }
                written = true
                continue
            }
            if (!reaction.waits && (reaction.again.isEmpty() || looked)) break
            // With sync, only the server can say which one the last tap was about. As long as nothing was said since, that can wait for the next one.
            if (reaction.waits && reaction.again.isNotEmpty() && !looked) local?.sync?.let { withTimeoutOrNull(LOOK_MS) { it.engine.now().join() } }
            looked = local != null
            val look = look(connection, listOf(reaction), reaction.around)
            val stored = look.journal.find { it.episode.id == id }?.episode
            if (reaction.again.isNotEmpty()) decide(id, look)
            if (stored == null) return Kept.Gone
            if (reaction.again.isNotEmpty()) {
                // Without the server's word the phone's own journal has it for this one: its rules have to know of something severe at once (ADR
                // 0025). If it was about another one, that is put right as soon as the server says so.
                val doubtful = local != null && reaction.waits && find(id)?.again.orEmpty().any { it in reaction.again }
                if (!doubtful) continue
                // Before the first of it: once more is only added to that.
                val sent = local?.sync?.engine?.inStep(EPISODES, id) ?: false
                change(id) { it.copy(ahead = it.ahead ?: Ahead(stored, sent)) }
            }
            amend(connection.api, reaction, stored)
            written = true
        }
        if (written) connection.changed(Update.Tables(setOf(EPISODES)))
        return Kept.Saved
    }

    /**
     * Puts it into the journal: always with the same id, and with the same content once it may have arrived. What goes out is
     * fixed in one step with everything said before; what comes later is a change ([QuickReaction.settled]).
     */
    private suspend fun enter(api: McasApi, id: String): RowResult<EpisodeDto>? {
        val reaction = change(id) {
            it.copy(row = it.row.copy(state = RowState.Unknown, sentJson = it.row.sentJson ?: McasJson.encodeToString(it.input())), unanswered = !it.onlyHere)
        } ?: return null
        return sendRow(
            api, reaction.row, Endpoints.episodes.create, EpisodeInput.serializer(), fresh = { reaction.input() },
            persist = { row -> change(id) { it.copy(row = row) } },
            // Refused as something else with the same id: it did arrive, and was changed since.
            arrived = { around(api, reaction).find { it.episode.id == id }?.episode },
        )
    }

    private val QuickReaction.around: ClosedRange<LocalDate> get() = LocalDate.parse(day).let { it.minusDays(1)..it.plusDays(1) }

    /** The journal's reactions of the days around this one. */
    private suspend fun around(api: McasApi, reaction: QuickReaction): List<EpisodeSummaryDto> =
        api.get(Endpoints.episodeList, query = reaction.around.let { mapOf("from" to "${it.start}", "to" to "${it.endInclusive}") })

    /**
     * Changes the entry from what is [stored] to what the person said since: only an end that is missing, and only a grade they saw or
     * said. Anything else came from elsewhere and stays. A repeated change finds its values there already.
     */
    private suspend fun amend(api: McasApi, reaction: QuickReaction, stored: EpisodeDto) {
        val grade = if (stored.grade in reaction.replaces) checkNotNull(reaction.grade) else stored.grade
        val end = stored.endTime ?: reaction.end?.takeIf { reaction.endOpen }?.coerceAtLeast(stored.startTime)
        val now = if (grade == stored.grade && end == stored.endTime) stored else {
            val input = EpisodeInput(
                stored.date, stored.startTime, end, grade, stored.suspectedFoodIds, stored.suspectedTagIds, stored.comment, baseRev = stored.rev,
            )
            api.call(Endpoints.episodes.update, input, path = mapOf("id" to stored.id), editedAt = reaction.saidAt).value
        }
        change(reaction.id) { it.settled(now).copy(ahead = it.ahead?.with(stored, now)) }
    }

    /** Settles which reaction the taps on [id] were about, as far as the journal can say that. */
    private suspend fun decide(id: String, look: Look) = update { all -> all.decided(id, look) }

    private fun EpisodeSummaryDto.toQuick() = QuickReaction(
        tappedAt = episode.startTime, start = episode.startTime, day = episode.date, grade = episode.grade, end = episode.endTime,
        row = RowSave(ROW, episode.id, episode.createdAt, RowState.Done), tapped = false, critical = critical, gradedAt = episode.updatedAt,
    )

    companion object {
        /** How long the app asks how severe a reaction was; further back nobody remembers well enough. */
        const val ASK_MS = 3 * 24 * Reactions.HOUR

        /** How long the app asks whether a reaction is over. */
        const val RUNNING_MS = 24 * Reactions.HOUR

        /** How long the notification says what became of "over". */
        const val NOTE_MS = 30_000L

        /** How long to wait for what the server has. */
        private const val LOOK_MS = 4_000L

        /** How long a tap waits for the server; Android gives an app that works in the background about ten seconds. */
        private const val SEND_MS = 7_000L
        private const val ROW = "main"
        private const val EPISODES = "episodes"
    }
}
