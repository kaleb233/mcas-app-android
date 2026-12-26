package io.github.kaleb233.mcas.data.reaction

import com.mcas.core.analysis.Reactions
import com.mcas.core.api.Endpoints
import com.mcas.core.api.EpisodeDto
import com.mcas.core.api.EpisodeInput
import com.mcas.core.api.McasJson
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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * A reaction begun with one tap (tile, home screen, app icon). The phone keeps it from the moment of the tap until the journal has
 * all of it, so nothing is lost if the app is stopped or the server is out of reach. Reactions of the journal that go on are kept
 * as well ([tapped] is false): the next tap is about them.
 */
@Serializable
data class QuickReaction(
    /** When the person tapped (epoch ms). */
    val tappedAt: Long,
    /** When it began: with the tap, or as long before as they said. */
    val start: Long,
    /** The day it began, where the person was. */
    val day: String,
    /** Null: not said yet. The app never assumes one, and without it there is no entry (ADR 0008). */
    val grade: Int? = null,
    /** Null: it goes on, as far as the phone knows. */
    val end: Long? = null,
    /** Its row in the journal, there once this is [RowState.Done]. */
    val row: RowSave,
    /**
     * What [grade] may replace in the journal: the grade the person saw there and all they said since, for each of those may have
     * arrived without an answer. Empty: nothing to change.
     */
    val replaces: List<Int> = emptyList(),
    /** [end] is not in the journal yet, although the reaction is. */
    val endOpen: Boolean = false,
    /** When the person said the last of it. */
    val saidAt: Long = tappedAt,
    /** Begun with a tap on this phone, which then has a notification for it. */
    val tapped: Boolean = true,
) {
    val id: String get() = row.id

    /** The journal has everything the person said. */
    val saved: Boolean get() = row.state == RowState.Done && replaces.isEmpty() && !endOpen

    /** There is something to save; without a grade there is not. */
    val waits: Boolean get() = grade != null && !saved

    /** It has not been said how severe it is, or it goes on; for a day at the most ([QuickReactions.RUNNING_MS]). */
    fun goesOn(now: Long): Boolean = end == null && now - start < QuickReactions.RUNNING_MS

    /** What the person says later is part of the entry if that has not left the phone; otherwise it is a change. */
    internal fun graded(grade: Int, at: Long): QuickReaction {
        val before = if (row.state == RowState.Pending || saved && grade == this.grade) emptyList() else (replaces + listOfNotNull(this.grade)).distinct()
        return copy(grade = grade, replaces = before, saidAt = at)
    }

    internal fun ended(at: Long): QuickReaction = copy(end = maxOf(at, start), endOpen = row.state != RowState.Pending, saidAt = at)

    internal fun input() = EpisodeInput(day, start, end, checkNotNull(grade), id = id, createdAt = row.createdAt)
}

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

    suspend fun find(id: String): QuickReaction? = store.state.first().find { it.id == id }

    /**
     * The person tapped [at] this time. While a reaction goes on, the tap is about that one: a second tap by mistake never makes a
     * second reaction. As long as the analysis takes one without an end for the same ([Reactions.OPEN_EPISODE_MS]). Null: nothing is
     * set up, so there is no journal it could be for.
     */
    suspend fun begin(at: Long = clock()): QuickReaction? {
        if (session.state.value == SessionState.NotSetUp) return null
        lateinit var begun: QuickReaction
        store.update { all ->
            val kept = all.filterNot { it.isOver(at) }
            val going = kept.filter { it.end == null && at - it.start in 0 until Reactions.OPEN_EPISODE_MS }.maxByOrNull { it.start }
            begun = going ?: new(at)
            if (going == null) kept + begun else kept
        }
        show(begun)
        return begun
    }

    /** The tap [at] this time was about another reaction than the one going on. */
    suspend fun beginAnother(at: Long): QuickReaction {
        val begun = new(at)
        store.update { all -> all + begun }
        show(begun)
        return begun
    }

    private fun new(at: Long) = QuickReaction(tappedAt = at, start = at, day = dayOf(at), row = RowSave(key = ROW, createdAt = at))

    private fun dayOf(at: Long): String = Instant.ofEpochMilli(at).atZone(zone()).toLocalDate().toString()

    /** It began [minutes] before the tap. Only until it is in the journal; after that, its sheet is the place to change it. */
    suspend fun beganEarlier(id: String, minutes: Int) {
        val changed = change(id) { reaction ->
            val start = reaction.tappedAt - minutes * 60_000L
            if (reaction.grade != null) reaction else reaction.copy(start = start, day = dayOf(start))
        }
        changed?.let(::show)
    }

    /** Keeps how severe the person said it is, which makes it an entry once it is [save]d. Null: it is not here any more. */
    suspend fun say(id: String, grade: Int, at: Long = clock()): QuickReaction? = change(id) { it.graded(grade, at) }?.also(::show)

    /** Keeps that it is over since [at]; what was said first counts. Null: it is not here any more. */
    suspend fun sayOver(id: String, at: Long = clock()): QuickReaction? = change(id) { if (it.end == null) it.ended(at) else it }.also { notifier.remove(id) }

    suspend fun grade(id: String, grade: Int, at: Long = clock()): Kept = say(id, grade, at)?.let { save(id) } ?: Kept.Gone

    suspend fun over(id: String, at: Long = clock()): Kept = sayOver(id, at)?.let { save(id) } ?: Kept.Gone

    /** "Over" in the notification, which then says what became of it. */
    suspend fun overFromNotification(id: String, at: Long = clock()) {
        val reaction = change(id) { if (it.end == null) it.ended(at) else it } ?: return notifier.remove(id)
        val kept = save(id)
        if (kept == Kept.Gone) notifier.remove(id) else notifier.over(reaction, kept, clock() + NOTE_MS)
        (session.connection as? LocalConnection)?.sync?.engine?.now()?.join()
    }

    /** The tap was a mistake: nothing of it stays. Once it may be in the journal, its sheet is the place to delete it. */
    suspend fun discard(id: String) {
        store.update { all -> all.filterNot { it.id == id && (it.grade == null || it.row.state == RowState.Pending) } }
        if (find(id) == null) notifier.remove(id)
    }

    /** Saves what waits; false as long as something still has to. */
    suspend fun deliver(): Boolean = sending.withLock {
        val all = store.state.first().filter { it.waits }.map { send(it.id) }
        tidy()
        all.none { it == Kept.Waiting }
    }

    /**
     * The app reads the reactions from [from] to [to]: what was changed elsewhere counts, unless the person said something here that is
     * not saved yet, and one that was begun elsewhere and goes on is known from now on. What has changed here while the answer of [read]
     * was on its way is left to the next time: the answer may be older.
     */
    suspend fun learn(from: LocalDate, to: LocalDate, read: suspend () -> List<EpisodeDto>) {
        val asked = store.state.first()
        val episodes = read()
        val stored = episodes.associateBy { it.id }
        val now = clock()
        var before = emptyList<QuickReaction>()
        var after = emptyList<QuickReaction>()
        store.update { all ->
            before = all
            val known = all.mapNotNull { reaction ->
                if (!reaction.saved || reaction !in asked || LocalDate.parse(reaction.day) !in from..to) return@mapNotNull reaction
                stored[reaction.id]?.let { reaction.copy(start = it.startTime, day = it.date, grade = it.grade, end = it.endTime) }
            }
            val others = episodes.filter { episode -> (all + asked).none { it.id == episode.id } }.map { it.toQuick() }.filter { it.start <= now && it.goesOn(now) }
            (known + others).also { after = it }
        }
        for (reaction in before) {
            val changed = after.find { it.id == reaction.id }
            if (changed == null || changed.end != null) notifier.remove(reaction.id) else if (changed != reaction) show(changed)
        }
        tidy()
    }

    /** Nothing is set up any more: what waited has nowhere to go, and whose reactions these were is over. */
    suspend fun forget() {
        notifier.removeAll()
        _problems.value = emptyMap()
        if (store.state.first().isNotEmpty()) store.update { emptyList() }
    }

    // ---- Keeping ---------------------------------------------------------------------------------------

    /** Changes one of them in the store; null if it is not there (any more). */
    private suspend fun change(id: String, change: (QuickReaction) -> QuickReaction): QuickReaction? {
        var changed: QuickReaction? = null
        store.update { all -> all.map { if (it.id == id) change(it).also { now -> changed = now } else it } }
        return changed
    }

    /** Nothing is left to ask or to save. */
    private fun QuickReaction.isOver(now: Long): Boolean = when {
        grade == null -> now - tappedAt >= ASK_MS
        saved -> !goesOn(now)
        else -> false
    }

    private suspend fun tidy() {
        val now = clock()
        val over = store.state.first().filter { it.isOver(now) }.ifEmpty { return }
        store.update { all -> all.filterNot { it.isOver(now) } }
        over.forEach { notifier.remove(it.id) }
    }

    private fun show(reaction: QuickReaction) {
        if (reaction.tapped && reaction.goesOn(clock())) notifier.show(reaction, reaction.start + RUNNING_MS)
    }

    // ---- Saving ----------------------------------------------------------------------------------------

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

    private suspend fun send(id: String): Kept {
        val state = session.ready()
        val connection = (state as? SessionState.Ready)?.connection
        val kept = when {
            connection != null -> try {
                send(connection, id)
            } catch (e: McasException) {
                if (mayPass(e.problem)) Kept.Waiting else Kept.Failed(e.problem)
            }
            // The data is on its way to this phone: when it is here.
            state is SessionState.Fetching -> Kept.Waiting
            else -> Kept.Failed((state as? SessionState.Unavailable)?.problem)
        }
        _problems.update { if (kept is Kept.Failed) it + (id to kept.problem) else it - id }
        if (kept == Kept.Gone) {
            store.update { all -> all.filterNot { it.id == id } }
            notifier.remove(id)
        }
        return kept
    }

    /** First the entry, then what was said about it since; that may be more by then. */
    private suspend fun send(connection: Connection, id: String): Kept {
        var written = false
        while (true) {
            val reaction = find(id) ?: return Kept.Gone
            if (!reaction.waits) break
            if (reaction.row.state == RowState.Done) {
                if (!amend(connection.api, reaction)) return Kept.Gone
            } else {
                when (val result = enter(connection.api, id)) {
                    null, RowResult.Gone -> return Kept.Gone
                    is RowResult.Saved -> Unit
                    is RowResult.Unknown -> return Kept.Waiting
                    is RowResult.Failed -> return if (mayPass(result.problem)) Kept.Waiting else Kept.Failed(result.problem)
                }
            }
            written = true
        }
        if (written) connection.changed(Update.Tables(setOf(EPISODES)))
        return Kept.Saved
    }

    /**
     * Puts it into the journal: always with the same id, and with the same content once it may have arrived. What goes out is
     * fixed in one step with everything said before; what comes later is a change ([QuickReaction.graded]).
     */
    private suspend fun enter(api: McasApi, id: String): RowResult<EpisodeDto>? {
        val reaction = change(id) { it.copy(row = it.row.copy(state = RowState.Unknown, sentJson = it.row.sentJson ?: McasJson.encodeToString(it.input()))) } ?: return null
        return sendRow(
            api, reaction.row, Endpoints.episodes.create, EpisodeInput.serializer(), fresh = { reaction.input() },
            persist = { row -> change(id) { it.copy(row = row) } },
            // Refused as something else with the same id: it did arrive, and was changed since.
            arrived = { stored(api, reaction) },
        )
    }

    private suspend fun stored(api: McasApi, reaction: QuickReaction): EpisodeDto? {
        val day = LocalDate.parse(reaction.day)
        val around = mapOf("from" to day.minusDays(1).toString(), "to" to day.plusDays(1).toString())
        return api.get(Endpoints.episodeList, query = around).map { it.episode }.find { it.id == reaction.id }
    }

    /**
     * Changes the entry to what the person said since: only an end that is missing, and only a grade they saw or said. Anything else
     * came from elsewhere and stays. A repeated change finds its values there already. False: the entry is gone.
     */
    private suspend fun amend(api: McasApi, reaction: QuickReaction): Boolean {
        val stored = stored(api, reaction) ?: return false
        val grade = if (stored.grade in reaction.replaces) checkNotNull(reaction.grade) else stored.grade
        val end = if (reaction.endOpen) stored.endTime ?: reaction.end?.coerceAtLeast(stored.startTime) else stored.endTime
        val now = if (grade == stored.grade && end == stored.endTime) stored else {
            val input = EpisodeInput(
                stored.date, stored.startTime, end, grade, stored.suspectedFoodIds, stored.suspectedTagIds, stored.comment, baseRev = stored.rev,
            )
            api.call(Endpoints.episodes.update, input, path = mapOf("id" to stored.id), editedAt = reaction.saidAt).value
        }
        change(reaction.id) { current ->
            // Said meanwhile: goes out next.
            val regraded = current.grade != reaction.grade
            val endedSince = current.end != reaction.end
            current.copy(
                start = now.startTime, day = now.date,
                grade = if (regraded) current.grade else now.grade, replaces = if (regraded) (current.replaces + now.grade).distinct() else emptyList(),
                end = if (endedSince) current.end else now.endTime, endOpen = endedSince,
            )
        }
        return true
    }

    private fun EpisodeDto.toQuick() = QuickReaction(
        tappedAt = startTime, start = startTime, day = date, grade = grade, end = endTime, row = RowSave(ROW, id, createdAt, RowState.Done), tapped = false,
    )

    companion object {
        /** How long the app asks how severe a reaction was; further back nobody remembers well enough. */
        const val ASK_MS = 3 * 24 * Reactions.HOUR

        /** How long the app asks whether a reaction is over. */
        const val RUNNING_MS = 24 * Reactions.HOUR

        /** How long the notification says what became of "over". */
        const val NOTE_MS = 30_000L

        /** How long a tap waits for the server; Android gives an app that works in the background about ten seconds. */
        private const val SEND_MS = 7_000L
        private const val ROW = "main"
        private const val EPISODES = "episodes"
    }
}
