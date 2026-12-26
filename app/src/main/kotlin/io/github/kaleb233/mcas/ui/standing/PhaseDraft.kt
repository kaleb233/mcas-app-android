package io.github.kaleb233.mcas.ui.standing

import com.mcas.core.Ids
import com.mcas.core.Rules
import com.mcas.core.api.ScheduleChangeInput
import com.mcas.core.api.ScheduleDto
import com.mcas.core.api.ScheduleInput
import com.mcas.core.api.ScheduleSuggestionDto
import io.github.kaleb233.mcas.data.RowSave
import io.github.kaleb233.mcas.ui.components.withTime
import io.github.kaleb233.mcas.ui.entry.parseDecimal
import io.github.kaleb233.mcas.ui.entry.plainNumber
import kotlinx.serialization.Serializable
import java.time.LocalDate

/**
 * What the form is about: a new medication, a correction of a phase from its first day on, or a change from a day on,
 * for good or up to another day.
 */
enum class PhaseMode { New, Edit, Change }

/** What the form is missing or gets wrong. */
enum class PhaseIssue { MedicationMissing, DoseInvalid, TimesMissing, TimesPerDayRange, EveryDaysRange, RampUpRange, EndBeforeStart, CommentTooLong }

/** The form of a phase; kept in the SavedStateHandle as JSON. Changing a phase, [start] and [end] are those of the change. */
@Serializable
data class PhaseDraft(
    val start: String,
    val end: String? = null,
    val medicationId: String? = null,
    val dose: String = "",
    /** Sorted `HH:mm`, each once. */
    val times: List<String> = emptyList(),
    /** Only without [times], for a phase that counts with entries. */
    val timesPerDay: String = "",
    val everyDays: String = "1",
    val counts: Boolean = true,
    val rampUp: String = "0",
    val comment: String = "",
) {
    val startDate: LocalDate get() = LocalDate.parse(start)
    val endDate: LocalDate? get() = end?.let(LocalDate::parse)

    fun withTime(time: String, instead: String? = null) = copy(times = times.withTime(time, instead))
}

fun ScheduleDto.toDraft() = PhaseDraft(
    startDate, endDate, medicationDefId, dose?.let(::plainNumber).orEmpty(), times, timesPerDay?.toString().orEmpty(), "$everyDays",
    counts = countsFrom != 0L, rampUp = rampUpDays?.toString().orEmpty(), comment = comment.orEmpty(),
)

/** The draft of a change: from today on, as far as the phase allows it, and what is taken now as the starting point. */
fun ScheduleDto.toChangeDraft(today: LocalDate) = toDraft().copy(start = firstChangeDay(today).toString(), end = null, rampUp = "0", comment = "")

/** A change comes after the first day of the phase, and before it ends. */
private fun ScheduleDto.firstChangeDay(today: LocalDate): LocalDate {
    val day = maxOf(today, LocalDate.parse(startDate).plusDays(1))
    return endDate?.let { minOf(day, LocalDate.parse(it)) } ?: day
}

fun ScheduleSuggestionDto.toDraft(kind: String?) = PhaseDraft(
    startDate, endDate, medicationDefId, dose?.let(::plainNumber).orEmpty(), times, timesPerDay?.toString().orEmpty(), rampUp = "${Rules.defaultRampUp(kind)}",
)

/**
 * Whether a phase that ends on [end] can count without entries. One that is over before it is set up is told by its
 * entries; one that has counted keeps doing so, however long ago it ended.
 */
fun canCount(phase: ScheduleDto?, end: LocalDate?, today: LocalDate): Boolean = phase != null && phase.countsFrom != 0L || end == null || end >= today

/** Whether the intakes of the phase count without an entry once this is saved. */
fun PhaseDraft.counting(mode: PhaseMode, phase: ScheduleDto?, today: LocalDate): Boolean =
    if (mode == PhaseMode.Change) phase != null && phase.countsFrom != 0L else counts && canCount(phase, endDate, today)

private fun int(text: String): Int? = text.trim().toIntOrNull()

private fun String.wrong(range: LongRange): Boolean = int(this).let { it == null || it.toLong() !in range }

fun PhaseDraft.issues(counting: Boolean): Set<PhaseIssue> = setOfNotNull(
    PhaseIssue.MedicationMissing.takeIf { medicationId == null },
    PhaseIssue.DoseInvalid.takeIf { dose.isNotBlank() && parseDecimal(dose).let { it == null || it !in Rules.DOSE } },
    PhaseIssue.TimesMissing.takeIf { counting && times.isEmpty() },
    PhaseIssue.TimesPerDayRange.takeIf { times.isEmpty() && timesPerDay.isNotBlank() && timesPerDay.wrong(Rules.INTAKES_PER_DAY) },
    PhaseIssue.EveryDaysRange.takeIf { everyDays.wrong(Rules.EVERY_DAYS) },
    PhaseIssue.RampUpRange.takeIf { rampUp.isNotBlank() && rampUp.wrong(Rules.RAMP_UP_DAYS) },
    PhaseIssue.EndBeforeStart.takeIf { endDate.let { it != null && it < startDate } },
    PhaseIssue.CommentTooLong.takeIf { comment.trim().length > Rules.COMMENT_MAX },
)

private val PhaseDraft.perDay: Int? get() = if (times.isEmpty()) int(timesPerDay) else times.size

private val PhaseDraft.note: String? get() = comment.trim().takeIf { it.isNotEmpty() }

/** A new phase; where its intakes count, they do so [since] then. */
fun PhaseDraft.createInput(row: RowSave, counting: Boolean, since: Long) = ScheduleInput(
    medicationId!!, start, end, parseDecimal(dose), perDay, int(rampUp), note, id = row.id, createdAt = row.createdAt,
    times = times, everyDays = int(everyDays), countsFrom = if (counting) since else 0,
)

/** The corrected [phase]. Another last day replaces the moment at which it was switched off. */
fun PhaseDraft.updateInput(phase: ScheduleDto, counting: Boolean, since: Long): ScheduleInput {
    val reopened = end != phase.endDate
    return ScheduleInput(
        medicationId!!, start, end, parseDecimal(dose), perDay, int(rampUp), note, baseRev = phase.rev,
        times = times, everyDays = int(everyDays),
        countsFrom = if (!counting) 0 else phase.countsFrom.takeIf { it != 0L } ?: since,
        countsUntil = if (reopened) 0 else phase.countsUntil,
        paused = !reopened && phase.paused,
    )
}

fun PhaseDraft.changeInput(row: RowSave, phase: ScheduleDto) = ScheduleChangeInput(
    start, parseDecimal(dose), perDay, int(rampUp), note, baseRev = phase.rev, newId = row.id, until = end, times = times, everyDays = int(everyDays),
    returnId = Ids.newId(),
)

/** Whether the stored phase says what was sent. */
fun ScheduleDto.says(sent: ScheduleInput): Boolean =
    medicationDefId == sent.medicationDefId && startDate == sent.startDate && endDate == sent.endDate && dose == sent.dose && timesPerDay == sent.timesPerDay &&
        rampUpDays == sent.rampUpDays && comment == sent.comment && times == sent.times && everyDays == sent.everyDays && countsFrom == sent.countsFrom &&
        countsUntil == sent.countsUntil && paused == sent.paused
