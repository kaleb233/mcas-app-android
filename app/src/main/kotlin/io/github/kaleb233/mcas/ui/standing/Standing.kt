package io.github.kaleb233.mcas.ui.standing

import android.content.res.Resources
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.ScheduleDto
import com.mcas.core.api.StandingIntakeDto
import com.mcas.core.service.SchedulePlan
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.ui.formatTime
import java.text.NumberFormat
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs

/** Where a regular medication stands: taken now, off until a day or until further notice, starting later, or over. */
enum class MedicationState { Running, Paused, Planned, Ended }

/** A regular medication (ADR 0023) with all its phases, read as in the web app (`lib/standing.ts`). */
data class RegularMedication(
    val medicationId: String,
    val state: MedicationState,
    /** The phase it is about: the running one, the first one planned, or the last. */
    val phase: ScheduleDto,
    /** What starts later, the next one first. */
    val planned: List<ScheduleDto>,
    /** All phases, the oldest first. */
    val phases: List<ScheduleDto>,
) {
    /** The version of the plan as shown: what switching it off or on is based on. */
    val rev: Long get() = phases.maxOf { it.rev }
}

/** Taken on [today] and not switched off. */
fun ScheduleDto.isRunning(today: LocalDate): Boolean =
    LocalDate.parse(startDate) <= today && endDate.let { it == null || LocalDate.parse(it) >= today } && countsUntil == 0L

/** The phases as whole days: one that was switched off ends with the day before that, for it is not taken all day any more. */
fun List<ScheduleDto>.asDays(zone: ZoneId): List<ScheduleDto> = mapNotNull { phase ->
    if (phase.countsUntil == 0L) return@mapNotNull phase
    val last = SchedulePlan.date(phase.countsUntil, zone).minusDays(1)
    val end = phase.endDate?.let(LocalDate::parse)?.let { minOf(it, last) } ?: last
    phase.copy(endDate = end.toString(), countsUntil = 0).takeIf { end >= LocalDate.parse(it.startDate) }
}

private fun regularMedication(phases: List<ScheduleDto>, today: LocalDate): RegularMedication {
    val sorted = phases.sortedBy { it.startDate }
    val (planned, begun) = sorted.partition { LocalDate.parse(it.startDate) > today }
    // Until the person has settled it, a sync may have left two plans for the same days: the later one counts (core).
    val running = begun.lastOrNull { it.isRunning(today) }
    val last = begun.lastOrNull()
    val state = when {
        running != null -> MedicationState.Running
        last != null && (last.paused || last.countsUntil != 0L && planned.isNotEmpty()) -> MedicationState.Paused
        planned.isNotEmpty() -> MedicationState.Planned
        else -> MedicationState.Ended
    }
    val phase = running ?: if (state == MedicationState.Planned) planned.first() else last!!
    return RegularMedication(phase.medicationDefId, state, phase, planned, sorted)
}

/** The regular medications by state (running first) and [name]. */
fun regularMedications(phases: List<ScheduleDto>, today: LocalDate, name: (String) -> String): List<RegularMedication> =
    phases.groupBy { it.medicationDefId }.values.map { regularMedication(it, today) }.sortedWith(compareBy({ it.state }, { name(it.medicationId).lowercase() }))

/** Whether two phases mean the same for the person taking it. */
fun samePlan(a: ScheduleDto, b: ScheduleDto): Boolean =
    a.dose == b.dose && a.times == b.times && a.timesPerDay == b.timesPerDay && a.everyDays == b.everyDays

/** Whether something was different: left out, or another dose than planned. */
val StandingIntakeDto.isDifferent: Boolean get() = !taken || dose != plannedDose

/** The planned intake that an entry at [timestamp] may repeat, because it counts already. */
fun countsAlready(intakes: List<StandingIntakeDto>, medicationId: String?, timestamp: Long): StandingIntakeDto? =
    intakes.filter { it.medicationDefId == medicationId && it.taken && abs(it.timestamp - timestamp) <= SAME_INTAKE_MS }.minByOrNull { abs(it.timestamp - timestamp) }

/**
 * From when on a medication counts without entries that is set up [today]: from the beginning of the day, so that the day shows it at once.
 * What was [entered] today must not count twice: an entry may stand for an intake that is planned up to two hours later.
 */
fun countsSince(entered: List<Long>, today: LocalDate, zone: ZoneId): Long =
    maxOf(today.atStartOfDay(zone).toInstant().toEpochMilli(), (entered.maxOrNull() ?: 0) + SAME_INTAKE_MS + 1)

private const val SAME_INTAKE_MS = 2 * 3_600_000L

// ---- In words ------------------------------------------------------------------------------

/** Puts doses, times and plans into words, as the web app does. */
class StandingTexts(private val res: Resources, private val locale: Locale, private val is24: Boolean = true) {
    private val number = NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 3 }

    private fun t(id: Int, vararg args: Any): String = res.getString(id, *args)

    /** "10 mg"; null without a dose. */
    fun dose(dose: Double?, unit: String?): String? = dose?.let { "${number.format(it)} ${unit.orEmpty()}".trim() }

    fun time(time: String): String = formatTime(LocalTime.parse(time), is24, locale)

    /** "10 mg · 08:00, 22:00 · every 2 days" */
    fun plan(phase: ScheduleDto, unit: String?): String = plan(phase.dose, phase.times, phase.timesPerDay, phase.everyDays, unit)

    fun plan(dose: Double?, times: List<String>, timesPerDay: Int?, everyDays: Int, unit: String?): String = listOfNotNull(
        dose(dose, unit),
        if (times.isNotEmpty()) times.joinToString(", ", transform = ::time) else timesPerDay?.let { t(R.string.card_times_per_day, it) },
        rhythm(everyDays),
    ).joinToString(" · ").ifEmpty { "–" }

    /** Null when it is taken every day. */
    fun rhythm(everyDays: Int): String? = when {
        everyDays <= 1 -> null
        everyDays == 7 -> t(R.string.standing_weekly)
        else -> t(R.string.standing_every_days, everyDays)
    }

    /** How often, for the emergency card: "2× daily", "1×, every 2 days", "every 28 days"; null if the phase does not say. */
    fun often(phase: ScheduleDto): String? {
        val perDay = phase.timesPerDay
        return when {
            perDay == null -> rhythm(phase.everyDays)
            phase.everyDays > 1 -> t(R.string.card_every_days, perDay, phase.everyDays)
            else -> t(R.string.card_times_per_day, perDay)
        }
    }

    /** What was different about an intake: "left out" or "5 mg instead of 10 mg". */
    fun different(intake: StandingIntakeDto, unit: String?): String =
        if (intake.taken) t(R.string.standing_instead, dose(intake.dose, unit) ?: "–", dose(intake.plannedDose, unit) ?: "–") else t(R.string.standing_skipped)

    /** The medications in one line for the hours before a reaction, each planned dose on its own: "Cetirizine 10 mg (once), … · all as planned". */
    fun summary(intakes: List<StandingIntakeDto>, catalog: CatalogDto?): String {
        val names = intakes.sortedBy { it.timestamp }.groupBy { it.medicationDefId to it.plannedDose }.map { (key, list) ->
            val (id, planned) = key
            val medication = catalog?.medications?.firstOrNull { it.id == id }
            val taken = list.count { it.taken }
            val times = if (taken < list.size) t(R.string.standing_taken_of, taken, list.size) else res.getQuantityString(R.plurals.standing_times, taken, taken)
            listOfNotNull(medication?.name ?: "?", dose(planned, medication?.unit), "($times)").joinToString(" ")
        }
        return names.joinToString(", ") + if (intakes.none { it.isDifferent }) " · " + t(R.string.standing_as_planned) else ""
    }
}

// ---- A day ---------------------------------------------------------------------------------

enum class IntakeState { Taken, Later, Skipped, Other }

/** One planned intake of a day; [dose] only where it was another one. */
data class IntakeMark(val time: String, val state: IntakeState, val dose: String?)

/** The planned intakes of one medication on a day, all of the same dose. */
data class StandingLine(val medicationId: String, val name: String, val dose: String?, val intakes: List<IntakeMark>)

/**
 * The regular medication of a day, one line per medication and planned dose in the order of their first intake: on the day
 * on which another dose begins, the evening is another one than the morning.
 */
fun standingLines(intakes: List<StandingIntakeDto>, catalog: CatalogDto?, now: Long, texts: StandingTexts): List<StandingLine> =
    intakes.sortedBy { it.timestamp }.groupBy { it.medicationDefId to it.plannedDose }.map { (key, list) ->
        val (id, planned) = key
        val medication = catalog?.medications?.firstOrNull { it.id == id }
        StandingLine(
            id, medication?.name ?: "?", texts.dose(planned, medication?.unit),
            list.map { intake ->
                val state = when {
                    !intake.taken -> IntakeState.Skipped
                    intake.isDifferent -> IntakeState.Other
                    intake.timestamp > now -> IntakeState.Later
                    else -> IntakeState.Taken
                }
                IntakeMark(texts.time(intake.time), state, if (state == IntakeState.Other) texts.dose(intake.dose, medication?.unit) else null)
            },
        )
    }
