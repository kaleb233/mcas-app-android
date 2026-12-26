package io.github.kaleb233.mcas.ui.reactions

import android.content.res.Resources
import com.mcas.core.Rules
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.EpisodeSummaryDto
import com.mcas.core.api.TimelineDto
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.designsystem.theme.DomainTones
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.ui.EntryKind
import io.github.kaleb233.mcas.ui.positionInlineLabel
import io.github.kaleb233.mcas.ui.severityLabel
import io.github.kaleb233.mcas.ui.standing.StandingTexts
import io.github.kaleb233.mcas.ui.standing.isDifferent
import io.github.kaleb233.mcas.ui.symptomName
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

/** A symptom of a reaction; [severity] is null where only the kind of symptom is known (the list). */
data class ReactionSymptom(val name: String, val organ: String, val severity: Int?)

/** What a reaction card shows, from the server's summary (and, in the detail, the timeline). */
data class ReactionOverview(
    val id: String,
    val start: LocalDateTime,
    val end: LocalDateTime?,
    val grade: Int,
    val organs: List<String>,
    val symptoms: List<ReactionSymptom>,
    /** Intakes during the reaction, e.g. "Cetirizine 10 mg" (only with the timeline). */
    val medications: List<String>,
    val suspects: List<String>,
    /** ADR 0008: the server's cluster rule or the app's own check – whichever says so. */
    val doctor: Boolean,
    val comment: String?,
)

/**
 * The card of one reaction. Organs come from the symptoms' catalogue entries, severities and medications from the
 * [timeline] where it is loaded; [suspects] overrides the stored suspects while a change is being saved.
 */
fun reactionOverview(
    summary: EpisodeSummaryDto,
    catalog: CatalogDto?,
    zone: ZoneId,
    res: Resources,
    locale: Locale,
    timeline: TimelineDto? = null,
    suspects: Suspects? = null,
): ReactionOverview {
    val episode = summary.episode
    val defs = catalog?.symptoms.orEmpty().associateBy { it.id }
    val entries = timeline?.symptoms.orEmpty().filter { it.id in summary.symptomEntryIds }
    val severity = entries.groupBy { it.symptomDefId }.mapValues { (_, list) -> list.maxOf { it.severity } }
    val defIds = (summary.symptomDefIds + entries.map { it.symptomDefId }).distinct()
    val symptoms = defIds.map { id ->
        val def = defs[id]
        ReactionSymptom(symptomName(def, res), def?.organSystem ?: "OTHER", severity[id])
    }
    val organs = Rules.ORGAN_SYSTEMS.filter { organ -> symptoms.any { it.organ == organ } }
    val meds = catalog?.medications.orEmpty().associateBy { it.id }
    val number = NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 3 }
    val medications = timeline?.medications.orEmpty().filter { it.id in summary.medicationEntryIds }.sortedBy { it.timestamp }.map { entry ->
        val med = meds[entry.medicationDefId]
        listOfNotNull(med?.name ?: "?", entry.dose?.let { "${number.format(it)} ${med?.unit.orEmpty()}".trim() }).joinToString(" ")
    }
    val chosen = suspects ?: Suspects(episode.suspectedFoodIds, episode.suspectedTagIds)
    val foods = catalog?.foods.orEmpty().associateBy { it.id }
    val tags = catalog?.tags.orEmpty().associateBy { it.id }
    fun at(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDateTime()
    return ReactionOverview(
        id = episode.id,
        start = at(episode.startTime),
        end = episode.endTime?.let(::at),
        grade = episode.grade,
        organs = organs,
        symptoms = symptoms,
        medications = medications,
        suspects = chosen.foods.map { foods[it]?.name ?: "?" } + chosen.tags.map { tags[it]?.name ?: "?" },
        doctor = summary.critical || Rules.discussWithDoctor(episode.grade, organs),
        comment = episode.comment,
    )
}

/** A food or tag of the history that can be marked as suspect; [flags] are what the catalogue says about it. */
data class SuspectChip(val id: String, val name: String, val isFood: Boolean, val flags: List<String>)

/** One line of the history before a reaction (web: Vorgeschichte). */
data class HistoryEntry(
    val at: LocalDateTime,
    /** Milliseconds before the reaction's start; zero or less while it was running. */
    val beforeMs: Long,
    val kind: EntryKind,
    val tone: Tone,
    val text: String? = null,
    /** Foods of a meal or a timed tag: tap marks or unmarks them as suspects. */
    val chips: List<SuspectChip> = emptyList(),
    /** E.g. "leftovers" for a meal, "time corrected" for a shifted night. */
    val note: String? = null,
)

/**
 * The history with the web app's rows and texts, newest first: meals (foods as suspects), foods that were being tried,
 * timed tags (suspects, except tags of category symptom), medication, planned intakes that went differently, symptoms,
 * wake-ups, vital signs and drinks with a note.
 */
fun reactionHistory(timeline: TimelineDto, catalog: CatalogDto?, startTime: Long, zone: ZoneId, res: Resources, locale: Locale): List<HistoryEntry> {
    fun t(id: Int, vararg args: Any) = res.getString(id, *args)
    fun at(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDateTime()
    val foods = catalog?.foods.orEmpty().associateBy { it.id }
    val tags = catalog?.tags.orEmpty().associateBy { it.id }
    val meds = catalog?.medications.orEmpty().associateBy { it.id }
    val defs = catalog?.symptoms.orEmpty().associateBy { it.id }
    val shifted = timeline.shiftedNightIds.toSet()
    val number = NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 3 }
    fun entry(time: Long, kind: EntryKind, tone: Tone = kind.tone, text: String? = null, chips: List<SuspectChip> = emptyList(), note: String? = null) =
        HistoryEntry(at(time), startTime - time, kind, tone, text, chips, note)

    fun suspect(id: String): SuspectChip {
        val food = foods[id]
        val flags = listOfNotNull(
            t(R.string.reaction_flag_histamine).takeIf { food?.isHistamineRich == true },
            t(R.string.reaction_flag_liberator).takeIf { food?.isLiberator == true },
            t(R.string.reaction_flag_avoid).takeIf { food?.tolerance == "AVOID" },
        )
        return SuspectChip(id, food?.name ?: "?", isFood = true, flags = flags)
    }

    return buildList {
        for (meal in timeline.meals) {
            add(entry(meal.timestamp, EntryKind.Meal, chips = meal.foodIds.map(::suspect), note = t(R.string.reaction_flag_leftover).takeIf { meal.preparation == "LEFTOVER" }))
        }
        // It counts as eaten without an entry.
        for (tried in timeline.trials) {
            val food = tried.trial.foodItemId ?: continue
            add(entry(tried.timestamp ?: continue, EntryKind.Meal, chips = listOf(suspect(food)), note = t(R.string.trial_badge)))
        }
        for (dayTag in timeline.dayTags) {
            val time = dayTag.timestamp ?: continue
            val tag = tags[dayTag.tagId]
            val tone = DomainTones.tagCategory(tag?.category ?: "OTHER")
            // A symptom tag is a complaint, not a possible trigger: shown, but never offered as suspect.
            if (tag?.category == "SYMPTOM") {
                add(entry(time, EntryKind.Tag, tone, text = tag.name))
            } else {
                add(entry(time, EntryKind.Tag, tone, chips = listOf(SuspectChip(dayTag.tagId, tag?.name ?: "?", isFood = false, flags = emptyList()))))
            }
        }
        for (intake in timeline.medications) {
            val med = meds[intake.medicationDefId]
            val dose = intake.dose?.let { " ${number.format(it)} ${med?.unit.orEmpty()}" }.orEmpty()
            add(entry(intake.timestamp, EntryKind.Medication, text = "${med?.name ?: "?"}$dose".trim()))
        }
        // What counts by itself is one line above the list; here is only what was different, for that may matter.
        val texts = StandingTexts(res, locale)
        for (intake in timeline.standing.filter { it.isDifferent }) {
            val med = meds[intake.medicationDefId]
            add(entry(intake.timestamp, EntryKind.Medication, Tone.Orange, text = "${med?.name ?: "?"} ${texts.different(intake, med?.unit)}"))
        }
        for (symptom in timeline.symptoms) {
            val def = defs[symptom.symptomDefId]
            add(
                entry(
                    symptom.timestamp, EntryKind.Symptom, DomainTones.organ(def?.organSystem ?: "OTHER"),
                    text = "${symptomName(def, res)} · ${t(severityLabel(symptom.severity))}",
                    note = t(R.string.symptom_time_approx).takeIf { symptom.timeApprox },
                ),
            )
        }
        for (night in timeline.nightEntries) {
            val text = t(R.string.timeline_woke_up) + (night.drinkVolumeMl?.let { " · " + t(R.string.unit_ml, "$it") }.orEmpty())
            add(entry(night.wakeTime, EntryKind.Night, text = text, note = t(R.string.reaction_shifted_night).takeIf { night.id in shifted }))
        }
        for (vital in timeline.vitals) {
            val parts = listOfNotNull(
                vital.heartRate?.let { t(R.string.vitals_fmt_pulse, it) },
                if (vital.systolic != null && vital.diastolic != null) t(R.string.vitals_fmt_bp, vital.systolic!!, vital.diastolic!!) else null,
                vital.spo2?.let { t(R.string.vitals_fmt_spo2, it) },
            )
            add(entry(vital.timestamp, EntryKind.Vitals, text = "${parts.joinToString(" · ")} (${t(positionInlineLabel(vital.position))})"))
        }
        for (drink in timeline.drinks) {
            val comment = drink.comment ?: continue
            add(entry(drink.timestamp, EntryKind.Drink, text = "${t(R.string.unit_ml, "${drink.volumeMl}")} · $comment"))
        }
    }.sortedByDescending { it.at }
}

/** Hours as the web app shows them before a reaction: one decimal below ten ("2,5"; "2"), whole hours above. */
fun hoursText(ms: Long, locale: Locale): String {
    val hours = ms / 3_600_000.0
    val rounded = if (hours < 10) Math.round(hours * 10) / 10.0 else Math.round(hours).toDouble()
    return NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 1 }.format(rounded)
}
