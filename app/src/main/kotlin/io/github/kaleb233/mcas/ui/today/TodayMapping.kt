package io.github.kaleb233.mcas.ui.today

import android.content.res.Resources
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.DayDetailDto
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.designsystem.theme.DomainTones
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.ui.EntryKind
import io.github.kaleb233.mcas.ui.formatTime
import io.github.kaleb233.mcas.ui.gradeLabel
import io.github.kaleb233.mcas.ui.mealSizeLabel
import io.github.kaleb233.mcas.ui.organLabel
import io.github.kaleb233.mcas.ui.positionInlineLabel
import io.github.kaleb233.mcas.ui.preparationLabel
import io.github.kaleb233.mcas.ui.severityLabel
import io.github.kaleb233.mcas.ui.standing.StandingTexts
import io.github.kaleb233.mcas.ui.standing.isDifferent
import io.github.kaleb233.mcas.ui.symptomName
import io.github.kaleb233.mcas.ui.tagCategoryLabel
import io.github.kaleb233.mcas.ui.trials.TrialTexts
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

/**
 * One line of the day's timeline; [id] opens the entry for editing (null: shown only, e.g. a stand test), [trialId] the
 * trial that stands for one, [medicationId] the planned intakes of a medication that counts by itself. [later]: still to come.
 */
data class TimelineItem(
    val at: LocalDateTime,
    val kind: EntryKind,
    val title: String,
    val details: String? = null,
    val tone: Tone = kind.tone,
    val id: String? = null,
    val trialId: String? = null,
    val medicationId: String? = null,
    val later: Boolean = false,
)

/** A day tag without time (shown above the timeline, as in the web app). */
data class DayTagChip(val id: String, val name: String, val tone: Tone)

data class DayStats(val fluidDayMl: Int, val fluidNightMl: Int, val meals: Int, val wakes: Int)

/** Key figures as the web app's journal shows them, computed from the day itself. */
fun dayStats(day: DayDetailDto): DayStats {
    val fluidDay = day.drinks.filterNot { it.isNight }.sumOf { it.volumeMl }
    val fluidNight = day.drinks.filter { it.isNight }.sumOf { it.volumeMl } + day.nightEntries.sumOf { it.drinkVolumeMl ?: 0 }
    return DayStats(fluidDay, fluidNight, day.meals.size, day.nightEntries.size)
}

/**
 * The timeline with the web app's texts (`Timeline.tsx`): every entry with time, kind colour, title and details,
 * sorted by time. Names come from the catalogue; a missing one shows "?".
 */
fun timeline(day: DayDetailDto, catalog: CatalogDto?, zone: ZoneId, res: Resources, locale: Locale, is24: Boolean = true, now: Long = System.currentTimeMillis()): List<TimelineItem> {
    fun at(ms: Long): LocalDateTime = Instant.ofEpochMilli(ms).atZone(zone).toLocalDateTime()
    fun t(id: Int, vararg args: Any) = res.getString(id, *args)
    fun join(vararg parts: String?) = parts.filterNot { it.isNullOrBlank() }.joinToString(" · ").ifEmpty { null }
    val containers = catalog?.containers.orEmpty().associateBy { it.id }
    val foods = catalog?.foods.orEmpty().associateBy { it.id }
    val medications = catalog?.medications.orEmpty().associateBy { it.id }
    val tags = catalog?.tags.orEmpty().associateBy { it.id }
    val symptoms = catalog?.symptoms.orEmpty().associateBy { it.id }
    val number = NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 3 }

    return buildList {
        for (drink in day.drinks) {
            add(
                TimelineItem(
                    at(drink.timestamp), EntryKind.Drink, t(R.string.unit_ml, "${drink.volumeMl}"),
                    join(drink.containerId?.let { containers[it]?.name }, t(R.string.timeline_night).takeIf { drink.isNight }, drink.comment),
                    id = drink.id,
                ),
            )
        }
        for (meal in day.meals) {
            val names = meal.foodIds.joinToString(", ") { foods[it]?.name ?: "?" }.ifEmpty { t(R.string.kind_meal) }
            add(
                TimelineItem(
                    at(meal.timestamp), EntryKind.Meal, names,
                    join(t(mealSizeLabel(meal.size)), meal.preparation?.let { t(preparationLabel(it)) }, meal.comment),
                    id = meal.id,
                ),
            )
        }
        // A food that is tried counts as eaten without an entry.
        val trials = TrialTexts(res, locale, is24)
        for (item in day.trials) {
            val timestamp = item.timestamp ?: continue
            val details = join(t(R.string.trial_badge), item.trial.amount, t(R.string.trial_done_food))
            add(TimelineItem(at(timestamp), EntryKind.Meal, trials.name(item.trial, catalog), details, trialId = item.trial.id))
        }
        for (entry in day.medications) {
            val med = medications[entry.medicationDefId]
            val dose = entry.dose?.let { " ${number.format(it)} ${med?.unit.orEmpty()}" }.orEmpty()
            add(TimelineItem(at(entry.timestamp), EntryKind.Medication, "${med?.name ?: "?"}$dose".trim(), entry.comment, id = entry.id))
        }
        // The regular medication stands at its times like an entry, although there is none: it counts by itself (ADR 0023).
        val standing = StandingTexts(res, locale, is24)
        for (intake in day.standing) {
            val med = medications[intake.medicationDefId]
            val later = intake.timestamp > now
            val state = when {
                intake.isDifferent -> standing.different(intake, med?.unit)
                later -> t(R.string.standing_state_later, standing.time(intake.time))
                else -> t(R.string.standing_state_taken)
            }
            add(
                TimelineItem(
                    at(intake.timestamp), EntryKind.Medication, listOfNotNull(med?.name ?: "?", standing.dose(intake.dose ?: intake.plannedDose, med?.unit)).joinToString(" "),
                    join(t(R.string.standing_title), state), if (intake.isDifferent) Tone.Orange else if (later) Tone.Gray else EntryKind.Medication.tone,
                    medicationId = intake.medicationDefId, later = later,
                ),
            )
        }
        for (dayTag in day.dayTags) {
            val timestamp = dayTag.timestamp ?: continue
            val tag = tags[dayTag.tagId]
            add(
                TimelineItem(
                    at(timestamp), EntryKind.Tag, tag?.name ?: "?", join(tag?.let { t(tagCategoryLabel(it.category)) }, dayTag.comment),
                    DomainTones.tagCategory(tag?.category ?: "OTHER"), dayTag.id,
                ),
            )
        }
        for (entry in day.symptoms) {
            val def = symptoms[entry.symptomDefId]
            add(
                TimelineItem(
                    at(entry.timestamp), EntryKind.Symptom, "${symptomName(def, res)} · ${t(severityLabel(entry.severity))}",
                    join(t(R.string.symptom_time_approx).takeIf { entry.timeApprox }, def?.let { t(organLabel(it.organSystem)) }, entry.comment),
                    DomainTones.organ(def?.organSystem ?: "OTHER"), entry.id,
                ),
            )
        }
        for (episode in day.episodes) {
            val start = at(episode.startTime).toLocalTime()
            val end = episode.endTime?.let { at(it).toLocalTime() }
            add(
                TimelineItem(
                    at(episode.startTime), EntryKind.Reaction, t(gradeLabel(episode.grade)),
                    join("${formatTime(start, is24, locale)}–${end?.let { formatTime(it, is24, locale) } ?: t(R.string.reaction_ongoing)}", episode.comment),
                    DomainTones.grade(episode.grade), episode.id,
                ),
            )
        }
        for (night in day.nightEntries) {
            val title = t(R.string.timeline_woke_up) + (night.drinkVolumeMl?.let { " · " + t(R.string.unit_ml, "$it") }.orEmpty())
            add(TimelineItem(at(night.wakeTime), EntryKind.Night, title, night.comment, id = night.id))
        }
        for (vital in day.vitals) {
            val parts = listOfNotNull(
                vital.heartRate?.let { t(R.string.vitals_fmt_pulse, it) },
                if (vital.systolic != null && vital.diastolic != null) t(R.string.vitals_fmt_bp, vital.systolic!!, vital.diastolic!!) else null,
                vital.spo2?.let { t(R.string.vitals_fmt_spo2, it) },
            )
            add(
                TimelineItem(
                    at(vital.timestamp), EntryKind.Vitals, "${parts.joinToString(" · ")} (${t(positionInlineLabel(vital.position))})", vital.comment,
                    id = vital.id,
                ),
            )
        }
    }.sortedBy { it.at }
}

fun untimedTags(day: DayDetailDto, catalog: CatalogDto?): List<DayTagChip> {
    val tags = catalog?.tags.orEmpty().associateBy { it.id }
    return day.dayTags.filter { it.timestamp == null }.map { dayTag ->
        val tag = tags[dayTag.tagId]
        DayTagChip(dayTag.id, tag?.name ?: "?", DomainTones.tagCategory(tag?.category ?: "OTHER"))
    }
}
