package io.github.kaleb233.mcas.ui.trials

import com.mcas.core.Rules
import com.mcas.core.api.ChallengeSafetyDto
import com.mcas.core.api.MedicationDefDto
import com.mcas.core.api.ScheduleDto
import com.mcas.core.api.TrialCheckDto
import com.mcas.core.api.TrialDto
import com.mcas.core.api.TrialInput
import com.mcas.core.api.TrialStartInput
import io.github.kaleb233.mcas.data.RowSave
import io.github.kaleb233.mcas.ui.entry.parseDecimal
import io.github.kaleb233.mcas.ui.entry.plainNumber
import io.github.kaleb233.mcas.ui.standing.isRunning
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import kotlinx.serialization.Serializable

/** What keeps the form from starting a trial, from top to bottom as the fields stand there. */
enum class TrialIssue { WhatMissing, Unfitting, DoseInvalid, SameDose, TimesMissing, EveryDaysRange, EndMissing, TooLong, AmountTooLong, CommentTooLong, Overlaps, ConfirmationMissing }

/** The form that starts a trial; kept in the SavedStateHandle as JSON. */
@Serializable
data class TrialDraft(
    val kind: TrialKind,
    val start: String,
    /** The person said themselves when it begins; until then it follows from the rest ([begun]). */
    val dated: Boolean = false,
    /** The food or the medication. */
    val thingId: String? = null,
    /** Something in everyday life, in the person's words. */
    val title: String = "",
    val dose: String = "",
    /** Sorted `HH:mm`, each once; with another dose empty for the usual ones. */
    val times: List<String> = emptyList(),
    val everyDays: String = "1",
    /** The lengths to choose from. */
    val lengths: List<Int> = LENGTHS,
    /** So many days; null: up to [until]. */
    val days: Int? = DAYS,
    val until: String? = null,
    val amount: String = "",
    val time: String? = null,
    val comment: String = "",
    /** The person says that a doctor knows of this ([ChallengeSafetyDto.known]); asked for after a severe reaction only. */
    val confirmedFor: List<String>? = null,
) {
    val from: LocalDate get() = LocalDate.parse(start)

    /** The last day; null while it is not said. */
    val last: LocalDate? get() = days?.let { from.plusDays(it - 1L) } ?: until?.let(LocalDate::parse)

    /** How many days, both ends included. */
    val length: Int? get() = last?.let { ChronoUnit.DAYS.between(from, it).toInt() + 1 }

    /** The same from another day on, which the person chose. */
    fun movedTo(day: LocalDate) = copy(start = day.toString(), dated = true, until = until?.let { LocalDate.parse(it).plusDays(ChronoUnit.DAYS.between(from, day)).toString() })

    /** Whether the food should have been eaten by [now] already on the day it is. */
    fun hasPassed(now: LocalTime): Boolean = kind == TrialKind.Food && time != null && LocalTime.parse(time) <= now

    /**
     * Until the person says otherwise it begins with the first day that is one from morning to night: what was taken this
     * morning was the usual, and nobody has eaten at eight what they set up at noon.
     */
    fun begun(now: LocalDateTime): TrialDraft {
        if (dated) return this
        val today = now.toLocalDate()
        return copy(start = (if (kind.ofMedication || hasPassed(now.toLocalTime())) today.plusDays(1) else today).toString())
    }

    companion object {
        /** Two short trials tell more than one long one (docs/analysis.md of the server). */
        val LENGTHS = listOf(3, 5, 7)
        const val DAYS = 5
        const val BREAKFAST = "08:00"

        /** What the form starts with. */
        fun new(kind: TrialKind, now: LocalDateTime, portion: String) = TrialDraft(
            kind, now.toLocalDate().toString(),
            times = if (kind == TrialKind.Medication) listOf(BREAKFAST) else emptyList(),
            amount = if (kind == TrialKind.Food) portion else "", time = BREAKFAST.takeIf { kind == TrialKind.Food },
        ).begun(now)

        /** [trial] once more. */
        fun again(trial: TrialDto, now: LocalDateTime): TrialDraft = new(trial.what, now, "").copy(
            thingId = trial.foodItemId ?: trial.medicationDefId, title = trial.title.orEmpty(), dose = trial.dose?.let(::plainNumber).orEmpty(),
            times = trial.times, everyDays = "${trial.everyDays}", lengths = (LENGTHS + trial.length).distinct().sorted(), days = trial.length,
            amount = trial.amount.orEmpty(), time = trial.time,
        ).begun(now)
    }
}

/** What is usually taken of the medication when the trial begins; null for anything else. The phases are whole days here and below (`asDays`). */
fun TrialDraft.usual(phases: List<ScheduleDto>): ScheduleDto? = phases.lastOrNull { kind.ofMedication && it.medicationDefId == thingId && it.isRunning(from) }

/**
 * What is to be said about a medication that can be chosen. Nothing is left out without a word: added once more it would have
 * no history, and nobody would ask for a doctor.
 */
enum class Offer { Fitting, Archived, Regular, NotNow }

/** Null: this kind of trial cannot be about it, as it was never taken regularly. */
fun TrialDraft.offer(medication: MedicationDefDto, phases: List<ScheduleDto>): Offer? {
    val plan = phases.filter { it.medicationDefId == medication.id }
    val taken = plan.any { it.isRunning(from) }
    return when {
        kind == TrialKind.Medication -> if (taken) Offer.Regular else if (medication.isActive) Offer.Fitting else Offer.Archived
        plan.isEmpty() -> null
        else -> if (taken) Offer.Fitting else Offer.NotNow
    }
}

/** Whether it goes with the regular medication on every one of its days: something new must not be taken yet, another dose or none needs one that is. */
fun TrialDraft.fits(phases: List<ScheduleDto>): Boolean {
    val length = length
    if (!kind.ofMedication || thingId == null || length == null || length.toLong() !in Rules.Trials.DAYS) return true
    val plan = phases.filter { it.medicationDefId == thingId }
    return (0L until length).all { day -> plan.any { it.isRunning(from.plusDays(day)) } == (kind != TrialKind.Medication) }
}

private fun isNoDose(text: String): Boolean = parseDecimal(text).let { it == null || it <= 0 || it !in Rules.DOSE }

private fun isNoRhythm(text: String): Boolean = text.trim().toLongOrNull().let { it == null || it !in Rules.EVERY_DAYS }

/** Whether it is said what is tried and when; then the server or the phone can say what is to be known before. */
fun TrialDraft.complete(phases: List<ScheduleDto>): Boolean =
    issues(phases, check = null, from).none { it in setOf(TrialIssue.WhatMissing, TrialIssue.DoseInvalid, TrialIssue.EndMissing, TrialIssue.TooLong) }

/** It is written down on [today] after all of it is over. */
fun TrialDraft.isPast(today: LocalDate): Boolean = last.let { it != null && it < today }

fun TrialDraft.issues(phases: List<ScheduleDto>, check: TrialCheckDto?, today: LocalDate): Set<TrialIssue> {
    val withDose = kind == TrialKind.Medication || kind == TrialKind.Dose
    val usual = usual(phases)
    val length = length
    return setOfNotNull(
        TrialIssue.WhatMissing.takeIf {
            when (kind) {
                TrialKind.Habit -> title.isBlank()
                else -> thingId == null
            }
        },
        TrialIssue.Unfitting.takeIf { !fits(phases) },
        TrialIssue.DoseInvalid.takeIf { withDose && isNoDose(dose) },
        TrialIssue.SameDose.takeIf { kind == TrialKind.Dose && usual != null && (times.isEmpty() || times == usual.times) && parseDecimal(dose) == usual.dose },
        TrialIssue.TimesMissing.takeIf { kind == TrialKind.Medication && times.isEmpty() },
        TrialIssue.EveryDaysRange.takeIf { kind == TrialKind.Medication && isNoRhythm(everyDays) },
        TrialIssue.EndMissing.takeIf { length == null || length < 1 },
        TrialIssue.TooLong.takeIf { length != null && length > Rules.Trials.DAYS.last },
        TrialIssue.AmountTooLong.takeIf { kind == TrialKind.Food && amount.trim().length > Rules.Trials.AMOUNT_MAX },
        TrialIssue.CommentTooLong.takeIf { comment.trim().length > Rules.COMMENT_MAX },
        TrialIssue.Overlaps.takeIf { check?.overlaps != null },
        // What is only written down needs nobody's leave.
        TrialIssue.ConfirmationMissing.takeIf { check?.safety?.required == true && confirmedFor != check.safety.known && !isPast(today) },
    )
}

/** The query that asks what is to be known before this is tried. */
fun TrialDraft.question(): Map<String, String?> = mapOf(
    "kind" to kind.code, "foodItemId" to thingId.takeIf { kind == TrialKind.Food }, "medicationDefId" to thingId.takeIf { kind.ofMedication },
    "title" to title.trim().takeIf { kind == TrialKind.Habit }, "dose" to parseDecimal(dose)?.takeIf { kind == TrialKind.Medication || kind == TrialKind.Dose }?.toString(),
    "startDate" to start, "endDate" to last?.toString(),
)

fun TrialDraft.input(row: RowSave): TrialInput = TrialInput(
    kind = kind.code,
    foodItemId = thingId.takeIf { kind == TrialKind.Food },
    medicationDefId = thingId.takeIf { kind.ofMedication },
    title = title.trim().takeIf { kind == TrialKind.Habit },
    dose = parseDecimal(dose)?.takeIf { kind == TrialKind.Medication || kind == TrialKind.Dose },
    times = times.takeIf { kind == TrialKind.Medication || kind == TrialKind.Dose },
    everyDays = everyDays.trim().toIntOrNull().takeIf { kind == TrialKind.Medication },
    startDate = start,
    endDate = last!!.toString(),
    amount = amount.trim().takeIf { kind == TrialKind.Food && it.isNotEmpty() },
    time = time.takeIf { kind == TrialKind.Food },
    comment = comment.trim().takeIf { it.isNotEmpty() },
    id = row.id,
    createdAt = row.createdAt,
    start = said(confirmedFor),
)

/** What the person says about [known], what they were shown; if there is more by now, they are asked once more. */
private fun said(known: List<String>?) = TrialStartInput(safetyConfirmed = known != null, safetyConfirmedFor = known)

// ---- Correcting --------------------------------------------------------------------------------

/** From top to bottom as the fields stand there. */
enum class TrialEditIssue { TitleMissing, DoseInvalid, TimesMissing, EveryDaysRange, TooLong, AmountTooLong, CommentTooLong }

/** What can be corrected about a trial: everything the person said about it, for all of its days. */
@Serializable
data class TrialEditDraft(
    val title: String,
    val dose: String,
    val times: List<String>,
    val everyDays: String,
    val start: String,
    val end: String,
    val amount: String,
    val time: String?,
    val comment: String,
    /** As [TrialDraft.confirmedFor]; asked for when the correction lets the trial go on or begin after all, or is about something else. */
    val confirmedFor: List<String>? = null,
) {
    val from: LocalDate get() = LocalDate.parse(start)
    val last: LocalDate get() = LocalDate.parse(end)
}

fun TrialDto.toEditDraft() =
    TrialEditDraft(title.orEmpty(), dose?.let(::plainNumber).orEmpty(), times, "$everyDays", startDate, endDate, amount.orEmpty(), time, comment.orEmpty())

fun TrialEditDraft.issues(kind: TrialKind): Set<TrialEditIssue> = setOfNotNull(
    TrialEditIssue.TitleMissing.takeIf { kind == TrialKind.Habit && title.isBlank() },
    TrialEditIssue.DoseInvalid.takeIf { (kind == TrialKind.Medication || kind == TrialKind.Dose) && isNoDose(dose) },
    TrialEditIssue.TimesMissing.takeIf { kind == TrialKind.Medication && times.isEmpty() },
    TrialEditIssue.EveryDaysRange.takeIf { kind == TrialKind.Medication && isNoRhythm(everyDays) },
    TrialEditIssue.TooLong.takeIf { ChronoUnit.DAYS.between(from, last) + 1 !in Rules.Trials.DAYS },
    TrialEditIssue.AmountTooLong.takeIf { amount.trim().length > Rules.Trials.AMOUNT_MAX },
    TrialEditIssue.CommentTooLong.takeIf { comment.trim().length > Rules.COMMENT_MAX },
)

/** What counts for today already if [trial] is corrected like this [now]: it begins today, or the food is eaten at another time. */
enum class CountsToday { EatenAlready, FromNow }

fun TrialEditDraft.countsToday(trial: TrialDto, now: LocalDateTime): CountsToday? {
    val moved = start != trial.startDate
    return when {
        from != now.toLocalDate() -> null
        trial.what == TrialKind.Food && time != null && LocalTime.parse(time) <= now.toLocalTime() && (moved || time != trial.time) -> CountsToday.EatenAlready
        // Begun before, it counts from the morning of its first day on; only one that had not begun begins now.
        trial.what.ofMedication && moved && (start < trial.startDate || trial.held) -> CountsToday.FromNow
        else -> null
    }
}

/** [trial] corrected; what the form does not show stays as it is. */
fun TrialEditDraft.input(trial: TrialDto): TrialInput = TrialInput(
    kind = trial.kind, foodItemId = trial.foodItemId, medicationDefId = trial.medicationDefId, title = title.trim().takeIf { trial.what == TrialKind.Habit },
    dose = parseDecimal(dose)?.takeIf { trial.dose != null }, times = times, everyDays = everyDays.trim().toIntOrNull(),
    startDate = start, endDate = end,
    amount = amount.trim().takeIf { trial.what == TrialKind.Food && it.isNotEmpty() }, time = time.takeIf { trial.what == TrialKind.Food },
    skippedDates = trial.skippedDates, verdict = trial.verdict, comment = comment.trim().takeIf { it.isNotEmpty() }, baseRev = trial.rev,
    start = confirmedFor?.let(::said),
)
