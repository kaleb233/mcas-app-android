package io.github.kaleb233.mcas.data.reaction

import com.mcas.core.analysis.Reactions
import com.mcas.core.api.EpisodeDto
import com.mcas.core.api.EpisodeInput
import io.github.kaleb233.mcas.data.RowSave
import io.github.kaleb233.mcas.data.RowState
import kotlinx.serialization.Serializable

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
     * arrived without an answer. A grade that is not among them came from elsewhere, and stays.
     */
    val replaces: List<Int> = emptyList(),
    /** The person said [end], and the journal is not known to have one. */
    val endOpen: Boolean = false,
    /** When the person said the last of it. */
    val saidAt: Long = tappedAt,
    /** How often the person has said here how severe it is: the order of things does not depend on the clock. */
    val grades: Int = 0,
    /** Since when [grade] may be what was said last, here or elsewhere. */
    val gradedAt: Long? = null,
    /** Begun with a tap on this phone, which then has a notification for it. */
    val tapped: Boolean = true,
    /** Something severe of the airways or the circulation belongs to it: a matter for a doctor, whatever the grade (ADR 0008). */
    val critical: Boolean = false,
    /** Taps that were taken to be about this one, until the journal says that it went on at that time. */
    val again: List<Again> = emptyList(),
    /** With sync: what this phone's journal has got although nobody could say yet whether the last of [again] was about this one. */
    val ahead: Ahead? = null,
    /** The reactions a tap was taken for, one after the other, although they were not going on: this is the one the tap was about. */
    val insteadOf: List<String> = emptyList(),
    /** It was sent once without an answer. That it was refused since does not mean that the journal has never had it. */
    val unanswered: Boolean = false,
    /** It waits for the phone to be paired anew. */
    val carried: Boolean = false,
) {
    val id: String get() = row.id

    /** Nobody else can know it yet. */
    val onlyHere: Boolean get() = row.state == RowState.Pending && !unanswered

    /** The journal has everything the person said. */
    val saved: Boolean get() = row.state == RowState.Done && replaces.isEmpty() && !endOpen

    /** There is something to save; without a grade there is not. */
    val waits: Boolean get() = grade != null && !saved

    /** The last tap of which nobody can say yet whether it was about this one. */
    val doubtful: Long? get() = again.lastOrNull()?.at

    /** The person has tapped, and that is all. */
    internal val fresh: Boolean get() = tapped && onlyHere && grade == null && end == null && start == tappedAt

    /** It has not been said how severe it is, or it goes on; for a day at the most ([QuickReactions.RUNNING_MS]). */
    fun goesOn(now: Long): Boolean = end == null && now - start < QuickReactions.RUNNING_MS

    /** The tap [at] this time is about this one, as far as the phone knows. The tile and its window both tell of the same tap. */
    internal fun tappedAgain(at: Long): QuickReaction =
        if (tappedAt == at || onlyHere || again.any { it.at == at }) this else copy(again = again + Again(at, grade, replaces, saidAt, grades))

    /** A tap that was taken to be about [taken] is about this one. */
    internal fun insteadOf(taken: QuickReaction): QuickReaction = copy(insteadOf = (insteadOf + taken.insteadOf + taken.id).distinct())

    internal fun graded(grade: Int, at: Long): QuickReaction = copy(
        grade = grade, replaces = if (saved && grade == this.grade) emptyList() else (replaces + listOfNotNull(this.grade)).distinct(),
        saidAt = maxOf(at, saidAt), gradedAt = at, grades = grades + 1,
    )

    /** Said [at] that time about the one this turns out to be. If it is not certain that this was the last word, the more severe one stays. */
    private fun told(grade: Int, at: Long) = if (at > (gradedAt ?: 0) || grade > (this.grade ?: 0)) graded(grade, at) else this

    internal fun ended(at: Long): QuickReaction = copy(end = maxOf(at, start), endOpen = true, saidAt = maxOf(at, saidAt))

    /** Only these [taps] are left to settle. */
    internal fun asking(taps: List<Again>): QuickReaction = copy(again = taps, ahead = ahead.takeIf { taps.isNotEmpty() })

    /** The journal has it as [stored]. What the person said counts as far as it may replace that; the rest is as it is there. */
    internal fun settled(stored: EpisodeDto): QuickReaction = copy(
        start = stored.startTime, day = stored.date,
        grade = if (stored.grade in replaces) grade else stored.grade,
        gradedAt = if (stored.grade == grade || stored.grade in replaces) gradedAt else stored.updatedAt,
        replaces = if (stored.grade == grade) emptyList() else replaces.takeIf { stored.grade in it }.orEmpty(),
        end = stored.endTime ?: end.takeIf { endOpen },
        endOpen = endOpen && stored.endTime == null,
    )

    /** As it was when that [tap] came. What this phone's journal has got since is taken back. */
    private fun before(tap: Again) = copy(
        grade = tap.grade, replaces = (tap.replaces + ahead?.grades.orEmpty()).distinct(), end = null, endOpen = false,
        saidAt = if (ahead == null) tap.saidAt else saidAt, grades = tap.grades,
    ).asking(emptyList())

    /**
     * What becomes of it now that the journal has it as [stored] (null: it is gone, since [deletedAt] if that is known). Taps that came when it
     * was over were about another one: the one that was [goingOn] then, or one that began with the first of them ([begin]). What the person
     * said since is about that one, too. If the journal knows no end, it went on at the time of a tap only as far as the journal is [known].
     */
    internal fun decided(
        stored: EpisodeDto?, deletedAt: Long?, known: Long, goingOn: (at: Long) -> QuickReaction?, begin: (at: Long) -> QuickReaction,
    ): List<QuickReaction> {
        val late = again.lateFor(if (stored == null) deletedAt ?: Long.MIN_VALUE else stored.endTime)
        if (late == null) {
            if (stored == null) return emptyList()
            return listOf(asking(again.filter { it.at > known }).let { if (it.saved) it.settled(stored) else it })
        }
        val itself = stored?.let { was -> before(late).copy(end = was.endTime).let { if (it.saved) it.settled(was) else it } }
        val graded = grade.takeIf { grades > late.grades }
        // It was over by then: a later end is what the person said since.
        val over = end?.takeIf { endOpen || it > late.at }
        // Whoever taps only to say that it is over does not begin another one.
        val done = graded == null && over != null && over - late.at < MOMENT_MS
        var other = (goingOn(late.at) ?: begin(late.at).takeUnless { done } ?: return listOfNotNull(itself)).insteadOf(this)
        // That one may have been over in turn when the next of the taps came.
        for (tap in again.filter { it.at > late.at }) {
            if (tap.grade != null && tap.grades > late.grades) other = other.told(tap.grade, tap.saidAt)
            other = other.tappedAgain(tap.at)
        }
        if (graded != null) other = other.told(graded, maxOf(gradedAt ?: 0, late.at))
        // Also if that one has an end already: it may be about a later one still, and otherwise the end of the journal stays.
        if (over != null && !other.endOpen) other = other.ended(over)
        return listOfNotNull(itself, other)
    }

    internal fun input() = EpisodeInput(day, start, end, checkNotNull(grade), id = id, createdAt = row.createdAt)

    companion object {
        /** For so long, a tap and what is said after it are about the same. */
        const val MOMENT_MS = 10 * 60_000L
    }
}

/** A tap [at] this time while a reaction went on, as far as the phone knew, and what the person had said about that one by then. */
@Serializable
data class Again(val at: Long, val grade: Int?, val replaces: List<Int>, val saidAt: Long, val grades: Int = 0)

/** The first of these taps that came when it was over already; null if it went on at all of them, or has no end ([over]). */
internal fun List<Again>.lateFor(over: Long?): Again? = firstOrNull { over != null && it.at >= over }

/** What was written into the journal of the phone although it may be about another reaction. */
@Serializable
data class Ahead(
    /** The entry as it was before. */
    val entry: EpisodeDto,
    /** The server had it just like that: nothing the person had said by then can get lost with a value of the server. */
    val sent: Boolean,
    val grades: List<Int> = emptyList(),
    val end: Long? = null,
) {
    /** The journal had it as [before] and has it as [now]. */
    internal fun with(before: EpisodeDto, now: EpisodeDto) = copy(
        grades = if (now.grade == before.grade) grades else (grades + now.grade).distinct(), end = if (now.endTime == before.endTime) end else now.endTime,
    )
}

/**
 * Which of these the [tap] at that time was about, when it was taken for the reaction [id]: the one it began, the one that was going on
 * in place of [id], or the one that an earlier tap began. Not [id] any more, if that was over by then.
 */
fun List<QuickReaction>.of(id: String, tap: Long?): QuickReaction? =
    find { it.tapped && it.tappedAt == tap }
        ?: filter { id in it.insteadOf && tap != null && it.tappedAt <= tap }.maxByOrNull { it.tappedAt }
        ?: find { it.id == id && (tap == null || it.end == null || it.endOpen || it.end > tap) }

/** The one going on [at] that time. As long as the analysis takes one without an end for the same ([Reactions.OPEN_EPISODE_MS]). */
fun List<QuickReaction>.goingOn(at: Long): QuickReaction? = filter { it.end == null && at - it.start in 0 until Reactions.OPEN_EPISODE_MS }.maxByOrNull { it.start }
