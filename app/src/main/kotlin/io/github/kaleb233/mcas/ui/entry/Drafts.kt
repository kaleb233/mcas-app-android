package io.github.kaleb233.mcas.ui.entry

import com.mcas.core.NightTime
import com.mcas.core.Rules
import com.mcas.core.api.DayTagDto
import com.mcas.core.api.DayTagInput
import com.mcas.core.api.DrinkDto
import com.mcas.core.api.DrinkInput
import com.mcas.core.api.EpisodeDto
import com.mcas.core.api.EpisodeInput
import com.mcas.core.api.MealDto
import com.mcas.core.api.MealInput
import com.mcas.core.api.MedicationEntryDto
import com.mcas.core.api.MedicationEntryInput
import com.mcas.core.api.NightEntryDto
import com.mcas.core.api.NightEntryInput
import com.mcas.core.api.SymptomEntryDto
import com.mcas.core.api.SymptomEntryInput
import com.mcas.core.api.VitalDto
import com.mcas.core.api.VitalInput
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * A point in time as the person sets it: date and minute. An entry being edited remembers its stored [original]
 * timestamp, which is kept – seconds included – as long as date and minute stay as they were.
 */
@Serializable
data class EntryTime(val date: String, val time: String, val original: Long? = null) {
    val localDate: LocalDate get() = LocalDate.parse(date)
    val localTime: LocalTime get() = LocalTime.parse(time)

    fun with(date: LocalDate = localDate, time: LocalTime = localTime) = copy(date = date.toString(), time = time.format(HH_MM))

    fun timestamp(zone: ZoneId): Long {
        val minute = localDate.atTime(localTime).atZone(zone).toInstant().toEpochMilli()
        val original = original ?: return minute
        val originalMinute = Instant.ofEpochMilli(original).atZone(zone).toLocalDateTime().withSecond(0).withNano(0)
        return if (originalMinute == LocalDateTime.of(localDate, localTime)) original else minute
    }

    companion object {
        val HH_MM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

        fun of(timestamp: Long, zone: ZoneId): EntryTime {
            val local = Instant.ofEpochMilli(timestamp).atZone(zone).toLocalDateTime()
            return EntryTime(local.toLocalDate().toString(), local.toLocalTime().format(HH_MM), timestamp)
        }

        /** Now for today (exact, like the web app), noon for an earlier day. */
        fun default(date: LocalDate, now: Long, zone: ZoneId): EntryTime {
            val current = Instant.ofEpochMilli(now).atZone(zone)
            return if (current.toLocalDate() == date) of(now, zone) else EntryTime(date.toString(), "12:00")
        }
    }
}

/** What a field of a sheet is missing or gets wrong. */
enum class Issue {
    VolumeRange, TimeMissing, FoodsTooMany, MedicationMissing, DoseInvalid, TagsMissing, NightVolumeRange, SymptomsMissing,
    DurationRange, EndBeforeStart, SuspectsTooMany, VitalsNeedOne, BloodPressurePair, HeartRateRange, SystolicRange,
    DiastolicRange, Spo2Range, CommentTooLong,
}

class Invalid(val issues: Set<Issue>) : Exception(issues.joinToString())

/** The editable content of an entry sheet; kept in the SavedStateHandle as JSON. */
@Serializable
sealed interface Draft

@Serializable
@SerialName("drink")
data class DrinkDraft(
    val time: EntryTime,
    val containerId: String? = null,
    val volume: String = "",
    val isNight: Boolean = false,
    val comment: String = "",
) : Draft

@Serializable
@SerialName("meal")
data class MealDraft(
    val time: EntryTime,
    val foodIds: List<String> = emptyList(),
    val size: String = "LARGE",
    val preparation: String? = null,
    val comment: String = "",
) : Draft

@Serializable
@SerialName("medication")
data class MedicationDraft(val time: EntryTime, val medicationId: String? = null, val dose: String = "", val comment: String = "") : Draft

/** New tags may be several at once (one row each); an existing day tag is one. */
@Serializable
@SerialName("tags")
data class TagDraft(val time: EntryTime, val tagIds: List<String> = emptyList(), val withTime: Boolean = true, val comment: String = "") : Draft

/** A wake-up in a night; the night belongs to its evening's date (as on the server and in the web app). */
@Serializable
@SerialName("night")
data class NightDraft(val evening: String, val time: String = "03:00", val volume: String = "", val comment: String = "", val original: Long? = null) : Draft

/** New symptoms may be several at once (one row each, severity 1–3); an existing entry is one. */
@Serializable
@SerialName("symptoms")
data class SymptomDraft(
    val time: EntryTime,
    val picked: Map<String, Int> = emptyMap(),
    val approximate: Boolean = false,
    val duration: String = "",
    val episodeId: String? = null,
    val comment: String = "",
) : Draft

@Serializable
@SerialName("reaction")
data class ReactionDraft(
    val start: EntryTime,
    val end: EntryTime? = null,
    val grade: Int = 2,
    val foodIds: List<String> = emptyList(),
    val tagIds: List<String> = emptyList(),
    val comment: String = "",
) : Draft

@Serializable
@SerialName("vitals")
data class VitalDraft(
    val time: EntryTime,
    val position: String = Rules.VITAL_POSITIONS.first(),
    val heartRate: String = "",
    val systolic: String = "",
    val diastolic: String = "",
    val spo2: String = "",
    val comment: String = "",
) : Draft

// ---- From stored entries ------------------------------------------------------------------

fun DrinkDto.toDraft(zone: ZoneId) = DrinkDraft(EntryTime.of(timestamp, zone), containerId, "$volumeMl", isNight, comment.orEmpty())

fun MealDto.toDraft(zone: ZoneId) = MealDraft(EntryTime.of(timestamp, zone), foodIds, size, preparation, comment.orEmpty())

fun MedicationEntryDto.toDraft(zone: ZoneId) = MedicationDraft(EntryTime.of(timestamp, zone), medicationDefId, dose?.let(::plainNumber).orEmpty(), comment.orEmpty())

fun DayTagDto.toDraft(zone: ZoneId, fallback: EntryTime) =
    TagDraft(timestamp?.let { EntryTime.of(it, zone) } ?: fallback, listOf(tagId), timestamp != null, comment.orEmpty())

fun NightEntryDto.toDraft(zone: ZoneId) = NightDraft(
    date,
    Instant.ofEpochMilli(wakeTime).atZone(zone).toLocalTime().format(EntryTime.HH_MM),
    drinkVolumeMl?.toString().orEmpty(),
    comment.orEmpty(),
    wakeTime,
)

fun SymptomEntryDto.toDraft(zone: ZoneId) =
    SymptomDraft(EntryTime.of(timestamp, zone), mapOf(symptomDefId to severity), timeApprox, durationMin?.toString().orEmpty(), episodeId, comment.orEmpty())

fun EpisodeDto.toDraft(zone: ZoneId) =
    ReactionDraft(EntryTime.of(startTime, zone), endTime?.let { EntryTime.of(it, zone) }, grade, suspectedFoodIds, suspectedTagIds, comment.orEmpty())

fun VitalDto.toDraft(zone: ZoneId) = VitalDraft(
    EntryTime.of(timestamp, zone), position, heartRate?.toString().orEmpty(), systolic?.toString().orEmpty(),
    diastolic?.toString().orEmpty(), spo2?.toString().orEmpty(), comment.orEmpty(),
)

/** 2.5 → "2.5", 400.0 → "400" (the text field shows it in the person's locale). */
fun plainNumber(value: Double): String = if (value % 1.0 == 0.0) value.toLong().toString() else value.toString()

// ---- To API inputs (null comment when empty, as the web app sends it) -----------------------------

private fun String.textOrNull(): String? = trim().takeIf { it.isNotEmpty() }

/** Accepts "64,2" as well as "64.2". */
fun parseDecimal(text: String): Double? = text.trim().replace(',', '.').takeIf { it.isNotEmpty() }?.toDoubleOrNull()

private fun parseInt(text: String): Int? = text.trim().takeIf { it.isNotEmpty() }?.toIntOrNull()

private fun commentIssue(comment: String) = if (comment.trim().length > Rules.COMMENT_MAX) setOf(Issue.CommentTooLong) else emptySet()

private fun check(issues: Set<Issue>) {
    if (issues.isNotEmpty()) throw Invalid(issues)
}

/** Row identity for inputs: a new row carries its client id and creation time, an update its base rev. */
data class Identity(val id: String? = null, val createdAt: Long? = null, val baseRev: Long? = null)

fun DrinkDraft.input(date: LocalDate, zone: ZoneId, identity: Identity): DrinkInput {
    val volumeMl = parseInt(volume)
    check(setOfNotNull(Issue.VolumeRange.takeIf { volumeMl == null || volumeMl.toLong() !in Rules.DRINK_VOLUME_ML }) + commentIssue(comment))
    return DrinkInput(date.toString(), time.timestamp(zone), containerId, volumeMl!!, isNight, comment.textOrNull(), identity.baseRev, identity.id, identity.createdAt)
}

fun MealDraft.input(date: LocalDate, zone: ZoneId, identity: Identity): MealInput {
    check(setOfNotNull(Issue.FoodsTooMany.takeIf { foodIds.size > Rules.MAX_MEAL_FOODS }) + commentIssue(comment))
    return MealInput(date.toString(), time.timestamp(zone), size, preparation, comment.textOrNull(), foodIds, identity.baseRev, identity.id, identity.createdAt)
}

fun MedicationDraft.input(date: LocalDate, zone: ZoneId, identity: Identity): MedicationEntryInput {
    val parsedDose = parseDecimal(dose)
    check(
        setOfNotNull(
            Issue.MedicationMissing.takeIf { medicationId == null },
            Issue.DoseInvalid.takeIf { dose.isNotBlank() && (parsedDose == null || parsedDose !in Rules.DOSE) },
        ) + commentIssue(comment),
    )
    return MedicationEntryInput(date.toString(), time.timestamp(zone), medicationId!!, parsedDose, comment.textOrNull(), identity.baseRev, identity.id, identity.createdAt)
}

fun TagDraft.input(tagId: String, date: LocalDate, zone: ZoneId, identity: Identity): DayTagInput {
    check(setOfNotNull(Issue.TagsMissing.takeIf { tagIds.isEmpty() }) + commentIssue(comment))
    return DayTagInput(date.toString(), tagId, if (withTime) time.timestamp(zone) else null, comment.textOrNull(), identity.baseRev, identity.id, identity.createdAt)
}

fun TagDraft.validate() = check(setOfNotNull(Issue.TagsMissing.takeIf { tagIds.isEmpty() }) + commentIssue(comment))

fun NightDraft.input(zone: ZoneId, identity: Identity): NightEntryInput {
    val parsed = parseInt(volume)
    // Empty or 0 means nothing was drunk (as the web app sends it: null).
    val ml = parsed?.takeIf { it != 0 }
    check(
        setOfNotNull(Issue.NightVolumeRange.takeIf { volume.isNotBlank() && (parsed == null || ml != null && ml.toLong() !in Rules.NIGHT_DRINK_VOLUME_ML) }) +
            commentIssue(comment),
    )
    val evening = LocalDate.parse(evening)
    val minute = NightTime.timestamp(evening, LocalTime.parse(time), zone)
    // An unchanged wake time keeps its seconds.
    val wake = original?.takeIf { stored ->
        Instant.ofEpochMilli(stored).atZone(zone).toLocalDateTime().withSecond(0).withNano(0) == Instant.ofEpochMilli(minute).atZone(zone).toLocalDateTime()
    } ?: minute
    return NightEntryInput(evening.toString(), wake, ml, comment.textOrNull(), identity.baseRev, identity.id, identity.createdAt)
}

fun SymptomDraft.input(symptomDefId: String, date: LocalDate, zone: ZoneId, identity: Identity): SymptomEntryInput {
    validate()
    return SymptomEntryInput(
        date.toString(), time.timestamp(zone), approximate, symptomDefId, picked.getValue(symptomDefId), parseInt(duration), episodeId,
        comment.textOrNull(), identity.baseRev, identity.id, identity.createdAt,
    )
}

fun SymptomDraft.validate() {
    val minutes = parseInt(duration)
    check(
        setOfNotNull(
            Issue.SymptomsMissing.takeIf { picked.none { it.value > 0 } },
            Issue.DurationRange.takeIf { duration.isNotBlank() && (minutes == null || minutes.toLong() !in Rules.SYMPTOM_DURATION_MIN) },
        ) + commentIssue(comment),
    )
}

fun ReactionDraft.input(date: LocalDate, zone: ZoneId, identity: Identity): EpisodeInput {
    val startTs = start.timestamp(zone)
    val endTs = end?.timestamp(zone)
    check(
        setOfNotNull(
            Issue.EndBeforeStart.takeIf { endTs != null && endTs < startTs },
            Issue.SuspectsTooMany.takeIf { foodIds.size > Rules.MAX_SUSPECTS || tagIds.size > Rules.MAX_SUSPECTS },
        ) + commentIssue(comment),
    )
    return EpisodeInput(date.toString(), startTs, endTs, grade, foodIds, tagIds, comment.textOrNull(), identity.baseRev, identity.id, identity.createdAt)
}

fun VitalDraft.input(date: LocalDate, zone: ZoneId, identity: Identity): VitalInput {
    val pulse = parseInt(heartRate)
    val sys = parseInt(systolic)
    val dia = parseInt(diastolic)
    val oxygen = parseInt(spo2)
    fun Int?.outside(range: LongRange, text: String) = text.isNotBlank() && (this == null || toLong() !in range)
    check(
        setOfNotNull(
            Issue.VitalsNeedOne.takeIf { pulse == null && sys == null && dia == null && oxygen == null },
            Issue.BloodPressurePair.takeIf { (sys == null) != (dia == null) || sys != null && dia != null && sys <= dia },
            Issue.HeartRateRange.takeIf { pulse.outside(Rules.HEART_RATE, heartRate) },
            Issue.SystolicRange.takeIf { sys.outside(Rules.SYSTOLIC, systolic) },
            Issue.DiastolicRange.takeIf { dia.outside(Rules.DIASTOLIC, diastolic) },
            Issue.Spo2Range.takeIf { oxygen.outside(Rules.SPO2, spo2) },
        ) + commentIssue(comment),
    )
    return VitalInput(date.toString(), time.timestamp(zone), position, pulse, sys, dia, oxygen, comment.textOrNull(), identity.baseRev, identity.id, identity.createdAt)
}
