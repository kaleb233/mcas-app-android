package io.github.kaleb233.mcas.preview

import com.mcas.core.api.EpisodeDto
import io.github.kaleb233.mcas.client.LocalReason
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.data.RowSave
import io.github.kaleb233.mcas.data.RowState
import io.github.kaleb233.mcas.data.reaction.QuickReaction
import io.github.kaleb233.mcas.preview.Samples.Companion.TODAY
import io.github.kaleb233.mcas.ui.EntryKind
import io.github.kaleb233.mcas.ui.entry.EntryTime
import io.github.kaleb233.mcas.ui.entry.EntryUiState
import io.github.kaleb233.mcas.ui.entry.SymptomDraft
import io.github.kaleb233.mcas.ui.reaction.QuickData
import io.github.kaleb233.mcas.ui.today.TodayData
import java.time.LocalDate

/** Invented reactions begun with one tap, at 14:32 on the sample day. */
val Samples.quick: QuickSamples get() = QuickSamples(this)

class QuickSamples(private val samples: Samples) {
    val tap: Long = samples.at("14:32")

    private fun reaction(start: Long = tap, grade: Int? = null, end: Long? = null, day: LocalDate = TODAY, state: RowState = if (grade == null) RowState.Pending else RowState.Done, tappedAt: Long = start) =
        QuickReaction(tappedAt, start, day.toString(), grade, end, RowSave("main", samples.id("quick-$start"), tappedAt, state))

    fun ask() = QuickData(reaction(), tap)

    /** Opened again from the notification, after the person had said that it began earlier. */
    fun askEarlier() = QuickData(reaction(start = tap - 30 * 60_000L, tappedAt = tap), tap)

    fun goesOn(grade: Int?) = QuickData(reaction(start = samples.at("13:40"), grade = grade), tap, wentOn = true, old = true)

    fun told(grade: Int) = QuickData(reaction(grade = grade), tap, told = true)

    fun noJournal() = QuickData(noJournal = true)

    fun full() = QuickData(tappedAt = tap, problem = Problem.Local(LocalReason.StorageFull))

    /** Two that wait for an answer, one from yesterday evening. */
    fun todayAsked(): TodayData = samples.today().copy(reactions = listOf(reaction(), reaction(samples.at("21:15", TODAY.minusDays(1)), day = TODAY.minusDays(1))))

    fun todayGoesOn(grade: Int, critical: Boolean = false): TodayData = samples.today().copy(reactions = listOf(reaction(grade = grade).copy(critical = critical)))

    /** Over without a connection, and one of two days ago that the journal has not taken since. */
    fun todayUnsaved(): TodayData {
        val over = reaction(grade = 2, end = samples.at("14:48"), state = RowState.Unknown)
        val refused = reaction(samples.at("21:15", TODAY.minusDays(2)), grade = 1, day = TODAY.minusDays(2), state = RowState.Pending)
        return samples.today().copy(reactions = listOf(over, refused), reactionProblems = mapOf(refused.id to Problem.Server(401, "device_revoked")))
    }

    /** What came with it: some of it picked, the frequent ones first. */
    fun symptoms(): EntryUiState {
        val episode = EpisodeDto(samples.id("quick-$tap"), TODAY.toString(), tap, null, 2, emptyList(), emptyList(), null, 1, tap, tap)
        val state = samples.entry(EntryKind.Symptom)
        val known = checkNotNull(state.catalog).symptoms
        fun id(seed: String) = known.first { it.seedKey == seed }.id
        val often = listOf("flush", "itching", "tachycardia", "nausea", "abdominal_pain", "brain_fog").map(::id)
        return state.copy(
            episodes = listOf(episode), forReaction = true, often = often,
            draft = SymptomDraft(EntryTime.of(tap, Samples.ZONE), mapOf(id("flush") to 2, id("itching") to 1, id("abdominal_pain") to 3), episodeId = episode.id),
        )
    }
}
