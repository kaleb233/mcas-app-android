package io.github.kaleb233.mcas.ui.trials

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.ui.graphics.vector.ImageVector
import com.mcas.core.Rules
import com.mcas.core.analysis.Sign
import com.mcas.core.analysis.TrialOutcome
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.SafetyReasonDto
import com.mcas.core.api.ScheduleDto
import com.mcas.core.api.TrialDayDto
import com.mcas.core.api.TrialDayValuesDto
import com.mcas.core.api.TrialDto
import com.mcas.core.api.TrialGroupDto
import com.mcas.core.api.TrialOtherDto
import com.mcas.core.api.TrialPartDto
import com.mcas.core.api.TrialResultDto
import com.mcas.core.api.TrialSignDaysDto
import com.mcas.core.service.TrialService
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.ui.formatDate
import io.github.kaleb233.mcas.ui.formatDateShort
import io.github.kaleb233.mcas.ui.formatTime
import io.github.kaleb233.mcas.ui.standing.StandingTexts
import java.text.NumberFormat
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.util.Locale

/** What can be tried (ADR 0025), in the order in which it is offered. */
enum class TrialKind(val code: String, val icon: ImageVector, val tone: Tone, @StringRes val title: Int, @StringRes val hint: Int) {
    Food(Rules.Trials.FOOD, TablerIcons.Apple, Tone.Orange, R.string.trial_kind_food, R.string.trial_kind_food_hint),
    Medication(Rules.Trials.MEDICATION, TablerIcons.Pill, Tone.Grape, R.string.trial_kind_medication, R.string.trial_kind_medication_hint),
    Dose(Rules.Trials.DOSE, TablerIcons.ArrowsExchange, Tone.Grape, R.string.trial_kind_dose, R.string.trial_kind_dose_hint),
    Omit(Rules.Trials.OMIT, TablerIcons.CalendarPause, Tone.Grape, R.string.trial_kind_omit, R.string.trial_kind_omit_hint),
    Habit(Rules.Trials.HABIT, TablerIcons.Run, Tone.Teal, R.string.trial_kind_habit, R.string.trial_kind_habit_hint),
    ;

    /** What is taken on its days follows from it and from the regular medication, whose plan stays what it is. */
    val ofMedication: Boolean get() = code in Rules.Trials.OF_MEDICATION

    companion object {
        /** A kind that came with a newer server shows like something in everyday life. */
        fun of(code: String): TrialKind = entries.firstOrNull { it.code == code } ?: Habit
    }
}

/** Where a thing that is tried stands; states with the same [section] stand together in the list. */
enum class TrialState(val code: String, @StringRes val section: Int) {
    Running(TrialService.RUNNING, R.string.trials_section_running),

    /** Planned ahead, but it does not begin: something severe is known about the same thing that nobody has confirmed. */
    Held(TrialService.HELD, R.string.trials_section_planned),
    Planned(TrialService.PLANNED, R.string.trials_section_planned),
    Waiting(TrialService.WAITING, R.string.trials_section_waiting),
    Over(TrialService.OVER, R.string.trials_section_over),
    ;

    companion object {
        fun of(group: TrialGroupDto): TrialState = entries.firstOrNull { it.code == group.state } ?: Over
    }
}

/** The trial that the state of the group is about: what goes on now comes before one that is planned after it. */
val TrialGroupDto.current: TrialDto get() = trials.firstOrNull { it.id == trialId } ?: trials.first()

/** Whether it is over on [today]: its last day has passed, or the person has ended it. */
fun TrialDto.isOver(today: LocalDate): Boolean = end < today || end == today && endsAt != null

/** Whether it has yet to begin on [today]; one held back has not, whatever its first day. */
fun TrialDto.isAhead(today: LocalDate): Boolean = held || start > today

/** The trials that took place and are over on [today], the latest first. */
fun TrialGroupDto.over(today: LocalDate): List<TrialDto> = trials.filter { it.isOver(today) && !it.held }

/** A severe reaction that no doctor knows about yet, as far as the person said. */
val TrialGroupDto.unconfirmed: Boolean get() = safety.required && !safety.confirmed

/** Whether only the energy was compared: there are no evening answers, or not enough of them yet to tell what is usual. */
val TrialGroupDto.energyOnly: Boolean get() = result.signs == listOf(Sign.ENERGY.name)

/** What a severe reaction means for a trial: to stop it, not to go on before a doctor knows, or that it does not begin. */
enum class SafetyStage { Stop, Before, Held }

/** What it means for [trial], if that goes on or would begin; the reaction was during it or before. */
fun TrialGroupDto.stage(trial: TrialDto): SafetyStage? = when {
    trial.held -> SafetyStage.Held
    TrialState.of(this) != TrialState.Running || trial.id != current.id -> null
    safety.reasons.any { it.trialId == trial.id } -> SafetyStage.Stop
    else -> SafetyStage.Before
}

/**
 * The medications that are being tried: what is taken now follows from them and from the regular medication, of which [running]
 * are the phases now. Another dose of it, or none, is only something as long as it is taken at all.
 */
fun List<TrialGroupDto>.triedMedications(running: List<ScheduleDto>): List<TrialDto> = filter { TrialState.of(it) == TrialState.Running }.map { it.current }
    .filter { trial -> trial.medicationDefId != null && (trial.what == TrialKind.Medication || running.any { it.medicationDefId == trial.medicationDefId }) }

val TrialDto.what: TrialKind get() = TrialKind.of(kind)
val TrialDto.start: LocalDate get() = LocalDate.parse(startDate)
val TrialDto.end: LocalDate get() = LocalDate.parse(endDate)
val TrialDto.length: Int get() = ChronoUnit.DAYS.between(start, end).toInt() + 1

val TrialResultDto.told: TrialOutcome get() = TrialOutcome.entries.firstOrNull { it.name == outcome } ?: TrialOutcome.GAPS

/** Whether anything was said about the evenings; without, only the energy is worth a line. */
val TrialPartDto.hasEvenings: Boolean get() = days.any { it.thirst != null || it.night != null || it.complaints != null }

fun TrialDayValuesDto.of(sign: Sign): Int? = when (sign) {
    Sign.ENERGY -> energy
    Sign.THIRST -> thirst
    Sign.NIGHT -> night
    Sign.COMPLAINTS -> complaints
}

/** The days that count as the trial: those it was done on, and the one after. */
val TrialDayValuesDto.counts: Boolean get() = part == "TRIAL" || part == "NEXT"

/** Days that are shown but not compared. */
val TrialDayValuesDto.aside: Boolean get() = part == "SKIPPED" || part == "LEFT_OUT"

/** One line of the numbers: [marked] where the sign stands out. */
data class TrialRow(val label: String, val trial: String, val around: String, val marked: Boolean)

@StringRes
fun signLabel(sign: Sign): Int = when (sign) {
    Sign.ENERGY -> R.string.trial_sign_energy
    Sign.THIRST -> R.string.trial_sign_thirst
    Sign.NIGHT -> R.string.trial_sign_night
    Sign.COMPLAINTS -> R.string.trial_sign_complaints
}

@StringRes
fun differenceLabel(sign: Sign, worse: Boolean): Int = when (sign) {
    Sign.ENERGY -> if (worse) R.string.trial_worse_energy else R.string.trial_better_energy
    Sign.THIRST -> if (worse) R.string.trial_worse_thirst else R.string.trial_better_thirst
    Sign.NIGHT -> if (worse) R.string.trial_worse_night else R.string.trial_better_night
    Sign.COMPLAINTS -> if (worse) R.string.trial_worse_complaints else R.string.trial_better_complaints
}

@StringRes
fun verdictLabel(verdict: String): Int = when (verdict) {
    "TOLERATED" -> R.string.trial_verdict_tolerated
    "NOT_TOLERATED" -> R.string.trial_verdict_not_tolerated
    "BETTER" -> R.string.trial_verdict_better
    "WORSE" -> R.string.trial_verdict_worse
    "NO_DIFFERENCE" -> R.string.trial_verdict_no_difference
    else -> R.string.trial_verdict_unclear
}

fun verdictTone(verdict: String): Tone = when (verdict) {
    "TOLERATED", "BETTER" -> Tone.Green
    "NOT_TOLERATED", "WORSE" -> Tone.Red
    else -> Tone.Gray
}

/** What a day counts as: done as planned, or how it was without it. */
@StringRes
fun dayLabel(item: TrialDayDto): Int {
    // Without a word of the person a day with a medication is none because of what was taken.
    val said = item.date in item.trial.skippedDates
    return when (item.trial.what) {
        TrialKind.Food -> if (item.done) R.string.trial_done_food else R.string.trial_not_food
        TrialKind.Medication -> if (item.done) R.string.trial_done_medication else if (said) R.string.trial_not_medication else R.string.trial_nothing_taken
        TrialKind.Dose -> if (item.byHand && item.done) R.string.trial_only_entries else if (item.done) R.string.trial_done_medication else R.string.trial_not_dose
        TrialKind.Omit -> if (item.done) R.string.trial_done_omit else if (said) R.string.trial_not_omit else R.string.trial_not_left_out
        TrialKind.Habit -> if (item.done) R.string.trial_done_habit else R.string.trial_not_habit
    }
}

/** The button that ends a trial right now, in the words of what that means. */
@StringRes
fun endLabel(kind: TrialKind): Int = when (kind) {
    TrialKind.Food, TrialKind.Habit -> R.string.trial_end_now
    TrialKind.Medication -> R.string.trial_end_now_medication
    TrialKind.Dose -> R.string.trial_end_now_dose
    TrialKind.Omit -> R.string.trial_end_now_omit
}

/** The button that says a day was without it, or takes that back ([said]). */
@StringRes
fun dayAction(kind: TrialKind, said: Boolean, today: Boolean): Int = when (kind) {
    TrialKind.Dose -> if (said) R.string.trial_after_all_dose else if (today) R.string.trial_not_today_dose else R.string.trial_not_that_day_dose
    TrialKind.Omit -> if (said) R.string.trial_after_all_omit else if (today) R.string.trial_not_today_omit else R.string.trial_not_that_day_omit
    else -> when {
        !said -> if (today) R.string.trial_not_today else R.string.trial_not_that_day
        kind == TrialKind.Food -> R.string.trial_after_all_food
        kind == TrialKind.Medication -> R.string.trial_after_all_medication
        else -> R.string.trial_after_all_habit
    }
}

/** Puts trials and what came of them into words, as the web app does (`lib/trials.ts`, `features/trials`). */
class TrialTexts(private val res: Resources, private val locale: Locale, private val is24: Boolean = true) {
    private fun t(id: Int, vararg args: Any): String = res.getString(id, *args)

    private fun count(id: Int, n: Int, vararg args: Any): String = res.getQuantityString(id, n, n, *args)

    private fun date(day: LocalDate): String = formatDateShort(day, locale)

    private fun time(time: String): String = formatTime(LocalTime.parse(time), is24, locale)

    private val standing = StandingTexts(res, locale, is24)

    /** "Oats", "Famotidine 40 mg", "Without famotidine", "Evening walk" */
    fun name(trial: TrialDto, catalog: CatalogDto?): String = name(trial.what, trial.foodItemId, trial.medicationDefId, trial.title, trial.dose, catalog)

    fun name(kind: TrialKind, foodItemId: String?, medicationDefId: String?, title: String?, dose: Double?, catalog: CatalogDto?): String {
        val medication = catalog?.medications?.firstOrNull { it.id == medicationDefId }
        return when (kind) {
            TrialKind.Habit -> title ?: "?"
            TrialKind.Food -> catalog?.foods?.firstOrNull { it.id == foodItemId }?.name ?: "?"
            TrialKind.Omit -> t(R.string.trial_without, medication?.name ?: "?")
            TrialKind.Medication, TrialKind.Dose -> {
                // The number and its unit stay on one line.
                val amount = dose?.let { listOfNotNull(NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 3 }.format(it), medication?.unit).joinToString("\u00a0") }
                listOfNotNull(medication?.name ?: "?", amount).joinToString(" ")
            }
        }
    }

    /** "1 portion at 12:30", or as much of it as was said. */
    fun portion(trial: TrialDto): String? = portion(trial.amount, trial.time)

    fun portion(amount: String?, time: String?): String? {
        val at = time?.let(::time)
        return if (amount != null && at != null) t(R.string.trial_amount_at, amount, at) else amount ?: at?.let { t(R.string.trial_at, it) }
    }

    /** "5 days from Sat 24 Oct · 1 portion at 12:30 · 1 day left out", with a medication "… · 08:00, 20:00 · every 3 days" */
    fun facts(trial: TrialDto): String = listOfNotNull(
        count(R.plurals.trial_days_from, trial.length, date(trial.start)),
        portion(trial),
        trial.times.takeIf { it.isNotEmpty() }?.joinToString(", ", transform = ::time),
        standing.rhythm(trial.everyDays),
        trial.skippedDates.size.takeIf { it > 0 }?.let { count(R.plurals.trial_skipped, it) },
    ).joinToString(" · ")

    /**
     * What is taken as long as the [trial] with a medication lasts, as far as it is different from the plan it stands beside:
     * "On trial until Sat 24 Oct: 40 mg", for something new "… 40 mg · 08:00", or that it is left out. [today] may be a day on
     * which the person did without it.
     */
    fun now(trial: TrialDto, unit: String?, today: LocalDate): String {
        val until = date(trial.end)
        // The number and its unit stay on one line.
        val dose = standing.dose(trial.dose, unit)?.replace(' ', '\u00a0')
        val times = trial.times.takeIf { it.isNotEmpty() }?.joinToString(", ", transform = ::time)
        val line = if (trial.what == TrialKind.Omit) t(R.string.trial_now_without, until) else t(R.string.trial_now, until, listOfNotNull(dose, times, standing.rhythm(trial.everyDays)).joinToString(" · "))
        if (today.toString() !in trial.skippedDates) return line
        return t(if (trial.what == TrialKind.Medication) R.string.trial_now_not_today else R.string.trial_now_usual_today, line)
    }

    /** The line below the name in the list. */
    fun line(group: TrialGroupDto): String {
        val trial = group.current
        return when (TrialState.of(group)) {
            TrialState.Planned, TrialState.Held -> ahead(trial)
            TrialState.Running -> listOfNotNull(dayOf(group), t(R.string.trial_nth, group.trials.size - group.trials.indexOf(trial))).joinToString(" · ")
            TrialState.Waiting -> listOf(
                count(R.plurals.trial_days, trial.length), group.resultOn?.let { t(R.string.trial_result_on, date(LocalDate.parse(it))) } ?: t(R.string.trial_short_few_days),
            ).joinToString(" · ")
            TrialState.Over -> listOfNotNull(
                count(R.plurals.trial_count, group.trials.size), words(group).takeUnless { group.unconfirmed }, t(R.string.trial_short_confirmed).takeIf { group.safety.confirmed },
            ).joinToString(" · ")
        }
    }

    /** The line of one that is still to come, or does not begin. */
    fun ahead(trial: TrialDto): String = count(R.plurals.trial_days_from, trial.length, date(trial.start))

    fun dayOf(group: TrialGroupDto): String? {
        val day = group.day ?: return null
        return group.days?.let { t(R.string.trial_day_of, day, it) }
    }

    /** What the comparison says in a few words: "less energy, more thirst"; null while there is nothing to say. */
    fun words(group: TrialGroupDto): String? {
        val result = group.result
        return when (val outcome = result.told) {
            TrialOutcome.WORSE, TrialOutcome.BETTER ->
                result.leading.map(Sign::valueOf).ifEmpty { listOf(Sign.ENERGY) }.joinToString(", ") { t(differenceLabel(it, outcome == TrialOutcome.WORSE)) }
            TrialOutcome.NO_CLEAR_DIFFERENCE -> clear(result) ?: t(if (group.energyOnly) R.string.trial_short_energy else R.string.trial_short_none)
            TrialOutcome.GAPS -> t(R.string.trial_short_gaps)
            TrialOutcome.TOO_FEW_DAYS -> t(R.string.trial_short_few_days)
            TrialOutcome.TOO_LITTLE_HISTORY -> t(R.string.trial_short_history)
            TrialOutcome.RUNNING, TrialOutcome.WAITING -> null
        }
    }

    private fun clear(result: TrialResultDto): String? =
        result.clear.takeIf { it.isNotEmpty() }?.joinToString(", ") { t(differenceLabel(Sign.valueOf(it.sign), it.worse)) }

    fun resultTitle(group: TrialGroupDto): String = when (group.result.told) {
        TrialOutcome.WORSE -> t(if (group.energyOnly) R.string.trial_title_energy_worse else R.string.trial_title_worse)
        TrialOutcome.BETTER -> t(if (group.energyOnly) R.string.trial_title_energy_better else R.string.trial_title_better)
        TrialOutcome.NO_CLEAR_DIFFERENCE -> t(if (group.energyOnly) R.string.trial_title_energy_none else R.string.trial_title_none)
        TrialOutcome.GAPS -> t(R.string.trial_title_gaps)
        TrialOutcome.TOO_FEW_DAYS -> t(R.string.trial_title_few_days)
        TrialOutcome.TOO_LITTLE_HISTORY -> t(R.string.trial_title_history)
        // Nothing to wait for: whatever is still said, there are too few days around it.
        TrialOutcome.RUNNING, TrialOutcome.WAITING ->
            if (group.comparable) t(R.string.trial_result_on, group.resultOn?.let { date(LocalDate.parse(it)) } ?: "–") else t(R.string.trial_title_not_comparable)
    }

    /**
     * What all trials of the same thing say together. It says that something was different, never why, and after a severe
     * reaction nothing invites to do it again.
     */
    fun resultText(group: TrialGroupDto, today: LocalDate): String {
        val result = group.result
        val over = group.over(today).size
        val critical = group.safety.required
        fun together(once: Int): String? = when {
            result.trials == 1 && over == 1 -> if (critical) null else t(once)
            result.trials < over -> t(R.string.trial_together_some, result.trials, over)
            else -> t(R.string.trial_together, result.trials)
        }
        val food = group.current.what == TrialKind.Food
        val first = t(R.string.trial_reaction_first).takeIf { group.unconfirmed && result.trials > 0 }
        val energy = t(R.string.trial_text_energy).takeIf { group.energyOnly }
        val lines = when (result.told) {
            TrialOutcome.WORSE, TrialOutcome.BETTER -> listOf(
                first, result.leading.takeIf { it.isNotEmpty() }?.let { t(R.string.trial_leading, signs(it)) }, t(R.string.trial_rare), together(R.string.trial_repeat), energy, t(R.string.trial_why),
            )
            TrialOutcome.NO_CLEAR_DIFFERENCE -> listOf(
                first, clear(result)?.let { t(R.string.trial_alone, it) }, t(if (food) R.string.trial_not_yet_tolerated else R.string.trial_not_yet_nothing), energy, together(R.string.trial_misses),
            )
            TrialOutcome.GAPS -> listOf(t(R.string.trial_text_gaps))
            TrialOutcome.TOO_FEW_DAYS -> listOf(t(R.string.trial_text_few_days))
            TrialOutcome.TOO_LITTLE_HISTORY -> listOf(t(R.string.trial_text_history))
            TrialOutcome.WAITING -> listOf(t(if (group.comparable) R.string.trial_text_waiting else R.string.trial_text_few_days))
            TrialOutcome.RUNNING -> listOf(t(if (group.comparable) R.string.trial_text_running else R.string.trial_text_few_days))
        }
        return lines.filterNotNull().joinToString(" ")
    }

    private fun signs(names: List<String>): String {
        val labels = names.map { t(signLabel(Sign.valueOf(it))) }
        return if (labels.size == 2) t(R.string.trial_two_signs, labels[0], labels[1]) else labels.joinToString(", ")
    }

    /** The numbers of [part]; what stands out in [result] is counted the way it stands out: better nights, not fewer bad ones. */
    fun rows(part: TrialPartDto, result: TrialResultDto): List<TrialRow> {
        val clear = result.clear.associate { it.sign to it.worse }
        // Compared by the energy alone, nothing leads: it is all there is.
        val alone = result.signs.singleOrNull().takeIf { result.told == TrialOutcome.WORSE || result.told == TrialOutcome.BETTER }
        return part.numbers.filter { it.sign == Sign.ENERGY.name || part.hasEvenings }.map { numbers ->
            val sign = Sign.valueOf(numbers.sign)
            val more = clear[numbers.sign] ?: (result.told != TrialOutcome.BETTER)
            fun cell(days: TrialSignDaysDto): String {
                val mean = days.mean
                return when {
                    days.days == 0 || mean == null -> "–"
                    sign == Sign.ENERGY -> mean(mean)
                    else -> t(R.string.trial_of_days, if (more) days.more else days.less, days.days)
                }
            }
            val label = when (sign) {
                Sign.ENERGY -> R.string.trial_energy_mean
                Sign.THIRST -> if (more) R.string.trial_row_more_thirst else R.string.trial_row_less_thirst
                Sign.NIGHT -> if (more) R.string.trial_row_more_night else R.string.trial_row_less_night
                Sign.COMPLAINTS -> if (more) R.string.trial_row_more_complaints else R.string.trial_row_less_complaints
            }
            TrialRow(t(label), cell(numbers.trial), cell(numbers.around), marked = numbers.sign in clear || numbers.sign in result.leading || numbers.sign == alone)
        }
    }

    /** "−1,3", "+0,3", "0" */
    private fun mean(value: Double): String {
        val text = NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 1 }.format(kotlin.math.abs(value))
        return if (text.none { it in '1'..'9' }) text else if (value > 0) "+$text" else "−$text"
    }

    fun others(others: List<TrialOtherDto>, catalog: CatalogDto?): String {
        val names = catalog?.medications.orEmpty().associate { it.id to it.name } + catalog?.foods.orEmpty().associate { it.id to it.name }
        return t(
            R.string.trial_others,
            others.joinToString(", ") {
                val text = when (it.kind) {
                    "CHALLENGE" -> R.string.trial_other_challenge
                    "TRIAL" -> R.string.trial_other_trial
                    else -> R.string.trial_other_medication
                }
                t(text, it.trial?.let { trial -> name(trial, catalog) } ?: names[it.refId] ?: "?", date(LocalDate.parse(it.date)))
            },
        )
    }

    /** On how many of the days it is compared with it was the same; null if on none. */
    fun alike(trial: TrialDto, part: TrialPartDto): String? {
        val id = when (trial.what) {
            TrialKind.Food -> R.plurals.trial_alike_food
            TrialKind.Medication -> R.plurals.trial_alike_medication
            TrialKind.Dose -> R.plurals.trial_alike_dose
            TrialKind.Omit -> R.plurals.trial_alike_omit
            TrialKind.Habit -> return null
        }
        return if (part.alike > 0) count(id, part.alike) + " " + t(R.string.trial_alike_hint) else null
    }

    /** "Grade 3 reaction on 24 October 2026", or that it was about airways or circulation. */
    fun reaction(reason: SafetyReasonDto): String {
        val day = formatDate(LocalDate.parse(reason.date), locale)
        val grade = reason.grade
        return if (grade != null && Rules.discussWithDoctor(grade, emptyList())) t(R.string.trial_reason_grade, grade, day) else t(R.string.trial_reason_organ, day)
    }

    /** Why it is only to be tried after talking to a doctor. */
    fun reason(reason: SafetyReasonDto): String {
        val what = reaction(reason)
        return when (reason.kind) {
            "TRIAL_REACTION" -> t(R.string.trial_reason_during, what)
            "LINKED_EPISODE" -> t(R.string.trial_reason_suspect, what)
            "CHALLENGE_SEVERE" -> t(R.string.trial_reason_challenge, what)
            else -> what
        }
    }

    /**
     * What was tried on the days before a reaction: "Oats (day 3 of 5)". Of several days the last one tells how long it had
     * been going on; null if nothing was.
     */
    fun summary(days: List<TrialDayDto>, catalog: CatalogDto?): String? =
        days.filter { it.done }.groupBy { it.trial.id }.values.map { it.maxBy(TrialDayDto::date) }.takeIf { it.isNotEmpty() }
            ?.joinToString(", ") { t(R.string.trial_summary, name(it.trial, catalog), it.day, it.days) }
}
