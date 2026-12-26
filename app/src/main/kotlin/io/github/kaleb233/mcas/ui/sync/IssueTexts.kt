package io.github.kaleb233.mcas.ui.sync

import android.content.res.Resources
import androidx.compose.ui.graphics.vector.ImageVector
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.EpisodeDto
import com.mcas.core.api.ErrorCodes
import com.mcas.core.api.McasJson
import com.mcas.core.api.ProfileContactDto
import com.mcas.core.api.ProfileDiagnosisDto
import com.mcas.core.api.ProfileDoctorDto
import com.mcas.core.api.ProfileIntoleranceDto
import com.mcas.core.api.ProfileMedicationDto
import com.mcas.core.store.Row
import com.mcas.core.sync.SyncContent
import com.mcas.core.sync.SyncIssue
import com.mcas.core.sync.SyncQuestion
import com.mcas.core.sync.SyncTable
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.ui.EntryKind
import io.github.kaleb233.mcas.ui.SYMPTOM_LABELS
import io.github.kaleb233.mcas.ui.catalog.CatalogType
import io.github.kaleb233.mcas.ui.conflictFieldLabel
import io.github.kaleb233.mcas.ui.energyLabel
import io.github.kaleb233.mcas.ui.errorText
import io.github.kaleb233.mcas.ui.foodCategoryLabel
import io.github.kaleb233.mcas.ui.formatDate
import io.github.kaleb233.mcas.ui.formatDateShort
import io.github.kaleb233.mcas.ui.formatTime
import io.github.kaleb233.mcas.ui.gradeLabel
import io.github.kaleb233.mcas.ui.mealSizeLabel
import io.github.kaleb233.mcas.ui.medicationKindLabel
import io.github.kaleb233.mcas.ui.organLabel
import io.github.kaleb233.mcas.ui.positionInlineLabel
import io.github.kaleb233.mcas.ui.preparationLabel
import io.github.kaleb233.mcas.ui.profileConflictLabel
import io.github.kaleb233.mcas.ui.severityLabel
import io.github.kaleb233.mcas.ui.standing.StandingTexts
import io.github.kaleb233.mcas.ui.symptomName
import io.github.kaleb233.mcas.ui.tagCategoryLabel
import io.github.kaleb233.mcas.ui.today.Rating
import io.github.kaleb233.mcas.ui.toleranceLabel
import io.github.kaleb233.mcas.ui.trials.TrialKind
import io.github.kaleb233.mcas.ui.trials.TrialTexts
import io.github.kaleb233.mcas.ui.trials.verdictLabel
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonPrimitive
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

/** What an open question is about: the kind of entry, its name or content, and when it was. */
data class IssueHead(val icon: ImageVector, val tone: Tone, val kind: String, val title: String?, val time: String?)

/** One line of an entry: the label as on its sheet and the value in words. */
data class ValueLine(val label: String, val value: String)

/**
 * The rows behind the questions of the sync (ADR 0022) in words, with the labels of the sheets. Names come from the
 * [catalog], a missing one shows "?"; [episodes] are the reactions a symptom may belong to.
 */
class IssueTexts(
    private val res: Resources,
    private val catalog: CatalogDto?,
    private val zone: ZoneId,
    private val locale: Locale,
    private val is24: Boolean = true,
    private val episodes: List<EpisodeDto> = emptyList(),
) {
    private val number = NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 3 }
    private val standing = StandingTexts(res, locale, is24)
    private val trials = TrialTexts(res, locale, is24)

    private fun t(id: Int, vararg args: Any): String = res.getString(id, *args)

    private fun join(vararg parts: String?): String = parts.filterNot { it.isNullOrBlank() }.joinToString(" · ")

    // ---- The question ----------------------------------------------------------------------

    fun head(issue: SyncIssue): IssueHead {
        // What was deleted here is described as the server has it.
        val content = if (issue.phone.deleted) issue.server ?: issue.phone else issue.phone
        val fields = content.fields
        val name = issue.table.name
        CatalogType.entries.firstOrNull { it.table == name }?.let { type ->
            return IssueHead(type.icon, type.tone, t(type.title), value(issue.table, "name", fields), null)
        }
        EntryKind.entries.firstOrNull { it.table == name }?.let { kind ->
            val title = MAIN[kind]?.let { value(issue.table, it, fields) }
            val start = (fields["timestamp"] ?: fields["startTime"] ?: fields["wakeTime"]) as? Long
            return IssueHead(kind.icon, kind.tone, t(kind.label), title, start?.let(::dateTime) ?: day(fields["date"]))
        }
        if (name in STANDING) {
            val time = if (name == "medication_schedules") value(issue.table, "startDate", fields) else "${day(fields["date"])}, ${value(issue.table, "time", fields)}"
            return IssueHead(TablerIcons.Pill, Tone.Grape, t(R.string.standing_title), medication(fields["medicationDefId"]), time)
        }
        if (name == "trials") return IssueHead(TablerIcons.Flask2, Tone.Teal, t(R.string.trial_during), trial(fields), days(fields))
        if (name == "daily_logs") return IssueHead(TablerIcons.Calendar, Tone.Teal, t(R.string.checkin_title), null, day(fields["date"]))
        return IssueHead(TablerIcons.User, Tone.Teal, t(R.string.profile_title), null, null)
    }

    /** What happened, in one line. */
    fun summary(issue: SyncIssue): String = when (issue.question) {
        SyncQuestion.DELETED_ON_SERVER -> t(R.string.settle_deleted_server)
        SyncQuestion.DELETED_ON_PHONE -> t(R.string.settle_deleted_phone)
        SyncQuestion.IN_USE -> t(R.string.settle_in_use)
        SyncQuestion.REJECTED -> t(R.string.settle_rejected)
        null -> t(R.string.settle_fields, issue.fields.joinToString(", ") { label(issue.table, it) })
    }

    /** What the person decides. */
    fun explanation(issue: SyncIssue): String = when (issue.question) {
        SyncQuestion.DELETED_ON_SERVER -> t(R.string.settle_deleted_server_text)
        SyncQuestion.DELETED_ON_PHONE -> t(R.string.settle_deleted_phone_text)
        SyncQuestion.IN_USE -> t(R.string.settle_in_use_text)
        SyncQuestion.REJECTED -> t(if (issue.code == ErrorCodes.SCHEDULE_OVERLAP) R.string.settle_overlap_text else R.string.settle_rejected_text)
        null -> t(R.string.settle_fields_text)
    }

    /** Why the server refused the row. */
    fun reason(issue: SyncIssue): String = errorText(Problem.Server(400, issue.code.orEmpty(), issue.message), res)

    /** "changed: Fri 20 Nov, 07:30, web app"; [own] is this phone as the server names it. */
    fun changed(at: Long, by: String?, deleted: Boolean = false, own: String? = null): String {
        val source = when {
            by == null -> null
            by == own -> t(R.string.settle_source_this)
            by == "web" -> t(R.string.settle_source_web)
            by == "import" -> t(R.string.settle_source_import)
            by.startsWith("device:") -> t(R.string.settle_source_device)
            else -> null
        }
        return when {
            source == null -> t(if (deleted) R.string.settle_deleted_at else R.string.settle_changed, dateTime(at))
            else -> t(if (deleted) R.string.settle_deleted_by else R.string.settle_changed_by, dateTime(at), source)
        }
    }

    /** What the entry says, without what is empty or only matters to the lists. */
    fun lines(table: SyncTable, content: SyncContent): List<ValueLine> = table.groups.keys.mapNotNull { group ->
        val value = content.fields[group]
        when {
            group in HIDDEN || value == null || value == false || value == "" || value is List<*> && value.isEmpty() -> null
            group == "isActive" && value == true -> null
            group == "tolerance" && value == "UNKNOWN" -> null
            else -> ValueLine(label(table, group), value(table, group, content.fields)).takeUnless { it.value == t(R.string.settle_empty_value) }
        }
    }

    // ---- Fields ----------------------------------------------------------------------------

    /** The label of a [group] of fields, as on the entry's sheet. */
    fun label(table: SyncTable, group: String): String = t(
        when (group) {
            "timestamp", "wakeTime" -> R.string.field_date_time
            "startTime", "startDate" -> R.string.field_period
            "dose" -> R.string.field_plan
            "kind" -> if (table.name == "trials") R.string.trial_what else R.string.medication_kind
            "rampUpDays" -> R.string.standing_ramp_up
            "time" -> if (table.name == "usual_meals") R.string.usual_meal_time else R.string.entry_time
            "volumeMl" -> if (table.name == "containers") R.string.field_volume else R.string.drink_volume
            "medicationDefId" -> if (table.name in STANDING) R.string.kind_medication else R.string.field_medication
            "heartRate" -> R.string.field_measurement
            "suspectedFoodIds" -> R.string.field_suspected_foods
            "suspectedTagIds" -> R.string.field_suspected_tags
            "unit" -> R.string.field_unit
            "brand" -> R.string.field_brand
            "sortOrder" -> R.string.field_order
            "color" -> R.string.field_color
            "isActive" -> R.string.profile_status
            "weightMorningKg" -> R.string.checkin_weight_morning
            "weightEveningKg" -> R.string.checkin_weight_evening
            "energyLevel" -> R.string.checkin_energy
            "sleepStartTime" -> R.string.checkin_sleep_start
            "firstDrinkTime" -> R.string.field_first_drink
            "urinVolumeMl" -> R.string.checkin_urine_volume
            "urinSG" -> R.string.checkin_urine_sg
            "symptomFree" -> R.string.history_symptom_free
            "thirst" -> R.string.evening_thirst
            "nightRating" -> R.string.evening_night_before
            "complaints" -> R.string.evening_complaints
            "comment" -> if (table.name == "daily_logs") R.string.checkin_day_note else R.string.entry_note
            "date" -> R.string.field_date_time
            "seedKey" -> R.string.catalog_name
            else -> (if (table.name == "profile") profileConflictLabel(group) else conflictFieldLabel(group)) ?: R.string.field_order
        },
    )

    /** What a [group] of the row [fields] says; "empty" when nothing was entered. */
    fun value(table: SyncTable, group: String, fields: Row): String {
        val value = fields[group]
        val text: String? = when (table.name) {
            "drink_entries" -> when (group) {
                "timestamp" -> join(dateTime(value), t(R.string.timeline_night).takeIf { fields["isNight"] == true })
                "volumeMl" -> join(ml(value), name(fields["containerId"]) { id -> catalog?.containers?.firstOrNull { it.id == id }?.name })
                else -> null
            }
            "day_tags" -> when (group) {
                "timestamp" -> if (value == null) join(day(fields["date"]), t(R.string.settle_whole_day)) else dateTime(value)
                "tagId" -> tag(value)
                else -> null
            }
            "medication_schedules" -> when (group) {
                "medicationDefId" -> medication(value)
                "startDate" -> phase(fields)
                "dose" -> standing.plan(value as? Double, times(fields), int(fields["timesPerDay"]), int(fields["everyDays"]) ?: 1, unit(fields["medicationDefId"]))
                else -> null
            }
            "intake_exceptions" -> when (group) {
                "medicationDefId" -> medication(value)
                "time" -> (value as? String)?.let(standing::time)
                "taken" -> when {
                    value == false -> t(R.string.standing_skipped)
                    else -> standing.dose(fields["dose"] as? Double, unit(fields["medicationDefId"])) ?: t(R.string.standing_as_planned_one)
                }
                else -> null
            }
            "medication_entries" -> if (group == "medicationDefId") {
                val medication = catalog?.medications?.firstOrNull { it.id == value }
                join(medication?.name ?: "?", (fields["dose"] as? Double)?.let { "${number.format(it)} ${medication?.unit.orEmpty()}".trim() })
            } else {
                null
            }
            "episodes" -> if (group == "startTime") period(value, fields["endTime"]) else null
            "symptom_entries" -> when (group) {
                "timestamp" -> join(dateTime(value), t(R.string.symptom_time_approx).takeIf { fields["timeApprox"] == true })
                "symptomDefId" -> join(symptom(value), (fields["severity"] as? Long)?.let { t(severityLabel(it.toInt())) }, (fields["durationMin"] as? Long)?.let { "$it min" })
                "episodeId" -> value?.let { id -> episodes.firstOrNull { it.id == id }?.let { dateTime(it.startTime) } ?: t(R.string.settle_some_reaction) }
                else -> null
            }
            "vital_entries" -> if (group == "heartRate") measurement(fields) else null
            "tags" -> if (group == "category") join((value as? String)?.let { t(tagCategoryLabel(it)) }, fields["symptomDefId"]?.let(::symptom)) else null
            "medication_defs" -> when (group) {
                "unit" -> (fields["defaultDose"] as? Double)?.let { "${number.format(it)} $value" } ?: value as? String
                "brand" -> join(value as? String, fields["excipients"] as? String)
                "kind" -> t(medicationKindLabel(value as? String))
                else -> null
            }
            "symptom_defs" -> if (group == "name") value as? String ?: (fields["seedKey"] as? String)?.let(SYMPTOM_LABELS::get)?.let { t(it) } else null
            "usual_meals" -> if (group == "time") (value as? String)?.let(standing::time) else null
            "trials" -> when (group) {
                "kind" -> listOfNotNull(trial(fields), times(fields).takeIf { it.isNotEmpty() }?.joinToString(", ", transform = standing::time), standing.rhythm(int(fields["everyDays"]) ?: 1)).joinToString(" · ")
                "startDate" -> listOfNotNull(days(fields), moment(R.string.field_begun_at, fields["beginsAt"]), moment(R.string.field_ended_at, fields["endsAt"])).joinToString(" · ")
                "amount" -> trials.portion(value as? String, fields["time"] as? String)
                "skippedDates" -> (value as? List<*>)?.joinToString(", ") { date(it as String) }
                "verdict" -> (value as? String)?.let { t(verdictLabel(it)) }
                else -> null
            }
            "food_items" -> when (group) {
                "category" -> (value as? String)?.let { t(foodCategoryLabel(it)) }
                "histamineLevel" -> if (value == null) t(R.string.food_histamine_unknown) else null
                else -> null
            }
            "profile" -> profile(group, fields)
            else -> null
        }
        return (text ?: plain(group, value)).ifBlank { t(R.string.settle_empty_value) }
    }

    /** Fields that read the same in every table. */
    private fun plain(group: String, value: Any?): String = when (group) {
        "date" -> day(value).orEmpty()
        "wakeTime", "timestamp" -> dateTime(value)
        "sleepStartTime", "firstDrinkTime" -> (value as? Long)?.let { formatTime(at(it).toLocalTime(), is24, locale) }.orEmpty()
        "volumeMl", "drinkVolumeMl", "urinVolumeMl" -> ml(value)
        "weightMorningKg", "weightEveningKg" -> (value as? Double)?.let { "${number.format(it)} kg" }.orEmpty()
        "energyLevel" -> (value as? Long)?.let { t(energyLabel(it.toInt())) }.orEmpty()
        "thirst" -> rating(Rating.Thirst, value)
        "nightRating" -> rating(Rating.Night, value)
        "complaints" -> rating(Rating.Complaints, value)
        "size" -> (value as? String)?.let { t(mealSizeLabel(it)) }.orEmpty()
        "preparation" -> (value as? String)?.let { t(preparationLabel(it)) }.orEmpty()
        "foodIds", "suspectedFoodIds" -> names(value) { id -> catalog?.foods?.firstOrNull { it.id == id }?.name }
        "suspectedTagIds" -> names(value) { id -> catalog?.tags?.firstOrNull { it.id == id }?.name }
        "grade" -> (value as? Long)?.let { t(gradeLabel(it.toInt())) }.orEmpty()
        "tolerance" -> (value as? String)?.let { t(toleranceLabel(it)) }.orEmpty()
        "organSystem" -> (value as? String)?.let { t(organLabel(it)) }.orEmpty()
        "isActive" -> t(if (value == false) R.string.catalog_archived else R.string.catalog_active)
        else -> when (value) {
            null -> ""
            is Boolean -> t(if (value) R.string.settle_yes else R.string.settle_no)
            is Number -> number.format(value)
            else -> value.toString()
        }
    }

    /** What is tried. */
    private fun trial(fields: Row): String = trials.name(
        TrialKind.of(fields["kind"] as? String ?: ""), fields["foodItemId"] as? String, fields["medicationDefId"] as? String, fields["title"] as? String, fields["dose"] as? Double, catalog,
    )

    /** The moment of the first or the last day, where it is only part of the trial. */
    private fun moment(text: Int, value: Any?): String? = (value as? Long)?.let { t(text, formatTime(at(it).toLocalTime(), is24, locale)) }

    private fun days(fields: Row): String = listOfNotNull(fields["startDate"] as? String, fields["endDate"] as? String).distinct().joinToString(" – ", transform = ::date)

    private fun rating(rating: Rating, value: Any?): String = (value as? Long)?.let { t(rating.answer(it.toInt())) }.orEmpty()

    private fun profile(group: String, fields: Row): String? {
        val value = fields[group]
        return when (group) {
            "birthDate" -> (value as? String)?.let(::date).orEmpty()
            "emergencyPlan" -> listOfNotNull(
                value as? String,
                (fields["emergencyPlanAuthor"] as? String)?.let { t(R.string.card_plan_by, it) },
                (fields["emergencyPlanDate"] as? String)?.let(::date),
            ).joinToString("\n")
            "diagnoses" -> list(value, ProfileDiagnosisDto.serializer()) {
                join(it.text, t(if (it.status == "SUSPECTED") R.string.profile_status_suspected else R.string.profile_status_confirmed), it.since)
            }
            "intolerances" -> list(value, ProfileIntoleranceDto.serializer()) { join(it.substance, t(R.string.profile_severe).takeIf { _ -> it.severe }, it.reaction) }
            "emergencyMeds" -> list(value, ProfileMedicationDto.serializer()) { join(it.name, it.dose, it.instructions) }
            "contacts" -> list(value, ProfileContactDto.serializer()) { join(it.name, it.relation, it.phone) }
            "doctors" -> list(value, ProfileDoctorDto.serializer()) { join(it.name, it.specialty, it.phone, it.address) }
            else -> null
        }
    }

    private fun <T> list(value: Any?, serializer: KSerializer<T>, line: (T) -> String): String =
        (value as? JsonElement)?.let { McasJson.decodeFromJsonElement(ListSerializer(serializer), it) }.orEmpty().joinToString("\n", transform = line)

    private fun measurement(fields: Row): String {
        fun int(field: String) = (fields[field] as? Long)?.toInt()
        val (systolic, diastolic) = int("systolic") to int("diastolic")
        return join(
            int("heartRate")?.let { t(R.string.vitals_fmt_pulse, it) },
            if (systolic != null && diastolic != null) t(R.string.vitals_fmt_bp, systolic, diastolic) else null,
            int("spo2")?.let { t(R.string.vitals_fmt_spo2, it) },
            (fields["position"] as? String)?.let { t(positionInlineLabel(it)) },
        )
    }

    private fun period(start: Any?, end: Any?): String {
        val from = at(start as? Long ?: return "")
        val to = (end as? Long)?.let(::at) ?: return dateTime(start) + " – " + t(R.string.reaction_ongoing)
        // The day again only when the reaction went past midnight.
        return dateTime(start) + " – " + if (to.toLocalDate() == from.toLocalDate()) formatTime(to.toLocalTime(), is24, locale) else dateTime(end)
    }

    /** The days of a phase, and whether it was switched off. */
    private fun phase(fields: Row): String {
        val start = (fields["startDate"] as? String)?.let(::date).orEmpty()
        val end = (fields["endDate"] as? String)?.let(::date)
        val off = fields["paused"] == true || (fields["countsUntil"] as? Long).let { it != null && it != 0L }
        return join(if (end == null) t(R.string.standing_from, start) else "$start – $end", t(R.string.standing_off).takeIf { off })
    }

    private fun times(fields: Row): List<String> = (fields["times"] as? JsonArray).orEmpty().map { it.jsonPrimitive.content }

    private fun int(value: Any?): Int? = (value as? Number)?.toInt()

    private fun medication(id: Any?): String = catalog?.medications?.firstOrNull { it.id == id }?.name ?: "?"

    private fun unit(id: Any?): String? = catalog?.medications?.firstOrNull { it.id == id }?.unit

    private fun symptom(id: Any?): String = symptomName(catalog?.symptoms?.firstOrNull { it.id == id }, res)

    private fun tag(id: Any?): String = catalog?.tags?.firstOrNull { it.id == id }?.name ?: "?"

    private fun name(id: Any?, find: (String) -> String?): String? = (id as? String)?.let { find(it) ?: "?" }

    private fun names(ids: Any?, find: (String) -> String?): String = (ids as? List<*>).orEmpty().joinToString(", ") { find(it.toString()) ?: "?" }

    private fun ml(value: Any?): String = (value as? Long)?.let { t(R.string.unit_ml, "$it") }.orEmpty()

    private fun at(ms: Long): LocalDateTime = Instant.ofEpochMilli(ms).atZone(zone).toLocalDateTime()

    private fun dateTime(ms: Any?): String = (ms as? Long)?.let(::at)?.let { formatDateShort(it.toLocalDate(), locale) + ", " + formatTime(it.toLocalTime(), is24, locale) }.orEmpty()

    private fun day(date: Any?): String? = (date as? String)?.let { formatDateShort(LocalDate.parse(it), locale) }

    private fun date(text: String): String = formatDate(LocalDate.parse(text), locale)

    private companion object {
        /** The fields that say most about an entry; a night is told by its time. */
        val MAIN = mapOf(
            EntryKind.Drink to "volumeMl",
            EntryKind.Meal to "foodIds",
            EntryKind.Medication to "medicationDefId",
            EntryKind.Tag to "tagId",
            EntryKind.Symptom to "symptomDefId",
            EntryKind.Reaction to "grade",
            EntryKind.Vitals to "heartRate",
        )

        /** The regular medication: phases, and what was noted about planned intakes. */
        val STANDING = setOf("medication_schedules", "intake_exceptions")

        /** Not worth a line in an entry's overview. */
        val HIDDEN = setOf("sortOrder", "color", "seedKey", "date")
    }
}
