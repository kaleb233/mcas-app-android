package io.github.kaleb233.mcas.ui.screens

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.mcas.core.NightTime
import com.mcas.core.Rules
import com.mcas.core.api.DailyLogDto
import com.mcas.core.api.Protocol.DailyLogFields
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.client.LiveState
import io.github.kaleb233.mcas.data.reminder.Filled
import io.github.kaleb233.mcas.designsystem.component.BadgeStyle
import io.github.kaleb233.mcas.designsystem.component.CardTitle
import io.github.kaleb233.mcas.designsystem.component.ChipGroup
import io.github.kaleb233.mcas.designsystem.component.ConnectionBanner
import io.github.kaleb233.mcas.designsystem.component.DateSwitcher
import io.github.kaleb233.mcas.designsystem.component.EmptyState
import io.github.kaleb233.mcas.designsystem.component.EnergyPicker
import io.github.kaleb233.mcas.designsystem.component.FieldLabel
import io.github.kaleb233.mcas.designsystem.component.LabeledField
import io.github.kaleb233.mcas.designsystem.component.McasCard
import io.github.kaleb233.mcas.designsystem.component.Notice
import io.github.kaleb233.mcas.designsystem.component.OutlineButton
import io.github.kaleb233.mcas.designsystem.component.QuickAddTile
import io.github.kaleb233.mcas.designsystem.component.SectionLabel
import io.github.kaleb233.mcas.designsystem.component.SgPicker
import io.github.kaleb233.mcas.designsystem.component.StatTile
import io.github.kaleb233.mcas.designsystem.component.StatusBadge
import io.github.kaleb233.mcas.designsystem.component.SubtleButton
import io.github.kaleb233.mcas.designsystem.component.SwitchRow
import io.github.kaleb233.mcas.designsystem.component.TimelineRow
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.Spacing
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.designsystem.theme.wholeWords
import io.github.kaleb233.mcas.ui.EntryKind
import io.github.kaleb233.mcas.ui.LocalClock24
import io.github.kaleb233.mcas.ui.components.DatePickerDialog
import io.github.kaleb233.mcas.ui.currentLocale
import io.github.kaleb233.mcas.ui.energyLabel
import io.github.kaleb233.mcas.ui.entry.TimeField
import io.github.kaleb233.mcas.ui.entry.parseDecimal
import io.github.kaleb233.mcas.ui.formatDateShort
import io.github.kaleb233.mcas.ui.formatDayHeader
import io.github.kaleb233.mcas.ui.formatDecimal
import io.github.kaleb233.mcas.ui.formatInt
import io.github.kaleb233.mcas.ui.problemText
import io.github.kaleb233.mcas.ui.standing.IntakeMark
import io.github.kaleb233.mcas.ui.standing.IntakeState
import io.github.kaleb233.mcas.ui.standing.StandingLine
import io.github.kaleb233.mcas.ui.standing.standingLines
import io.github.kaleb233.mcas.ui.standing.standingTexts
import io.github.kaleb233.mcas.ui.sync.SyncNotice
import io.github.kaleb233.mcas.ui.timeText
import io.github.kaleb233.mcas.ui.today.EnergyDay
import io.github.kaleb233.mcas.ui.today.TodayData
import io.github.kaleb233.mcas.ui.today.dayStats
import io.github.kaleb233.mcas.ui.today.timeline
import io.github.kaleb233.mcas.ui.today.untimedTags
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.contentOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** What the Today screen can do. */
data class TodayActions(
    val previousDay: () -> Unit = {},
    val nextDay: () -> Unit = {},
    val pickDate: (LocalDate) -> Unit = {},
    val add: (EntryKind) -> Unit = {},
    val open: (EntryKind, String) -> Unit = { _, _ -> },
    /** Saves a check-in field; the last one is the rev of the check-in the person saw (0: none yet). */
    val checkIn: (String, JsonElement, Long) -> Unit = { _, _, _ -> },
    /** The energy of a day the card on top asks about; null takes the value back. */
    val fillEnergy: (LocalDate, Int?) -> Unit = { _, _ -> },
    val retry: () -> Unit = {},
    val openCard: () -> Unit = {},
    /** The planned intakes of a medication on this day, to say what was different. */
    val openIntakes: (medicationId: String) -> Unit = {},
    val openStanding: () -> Unit = {},
    /** Standalone mode: the page with the backups. */
    val openBackups: () -> Unit = {},
    val openSync: () -> Unit = {},
    val openSettle: () -> Unit = {},
)

/** The journal of one day: switch the day, log, check in, see the timeline (web: Tagebuch). */
@Composable
fun TodayScreen(
    data: TodayData,
    modifier: Modifier = Modifier,
    scroll: ScrollState = rememberScrollState(),
    zone: ZoneId = ZoneId.systemDefault(),
    now: Long = System.currentTimeMillis(),
    actions: TodayActions = TodayActions(),
) {
    val locale = currentLocale
    val res = LocalResources.current
    var pickingDate by remember { mutableStateOf(false) }
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        when {
            !data.online -> ConnectionBanner(stringResource(R.string.offline_banner), action = stringResource(R.string.action_retry), onAction = actions.retry)
            data.problem != null && data.day != null ->
                ConnectionBanner(problemText(data.problem, res).title, action = stringResource(R.string.action_retry), onAction = actions.retry)
        }
        Column(
            Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = Spacing.md, vertical = Spacing.xs),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DateSwitcher(
                    date = formatDayHeader(data.date, data.today, locale),
                    todayLabel = if (data.date == data.today) stringResource(R.string.label_today) else null,
                    onPrevious = actions.previousDay,
                    onNext = actions.nextDay,
                    modifier = Modifier.weight(1f),
                    nextEnabled = data.date < data.today,
                    previousLabel = stringResource(R.string.action_previous_day),
                    nextLabel = stringResource(R.string.action_next_day),
                    onDateClick = { pickingDate = true },
                )
                IconButton(actions.openCard) { Icon(TablerIcons.Id, stringResource(R.string.card_title)) }
            }
            if (pickingDate) DatePickerDialog(data.date, data.today, { pickingDate = false }) { picked -> pickingDate = false; actions.pickDate(picked) }
            data.status?.let { status ->
                if (status.clockOff) Notice(stringResource(R.string.hint_clock_title), Tone.Yellow, TablerIcons.Clock, text = stringResource(R.string.hint_clock_text))
                if (status.zoneDiffers) {
                    Notice(stringResource(R.string.hint_zone_title), Tone.Blue, TablerIcons.InfoCircle, text = stringResource(R.string.hint_zone_text, status.info.timeZone, status.phoneZone))
                }
            }
            data.backupDue?.let { due ->
                val last = due.lastSuccess
                Notice(
                    if (last == null) stringResource(R.string.backup_due_none) else stringResource(R.string.backup_due_old, dateTimeText(last, zone)),
                    Tone.Yellow,
                    TablerIcons.DatabaseExport,
                    text = stringResource(R.string.backup_due_text),
                )
                OutlineButton(stringResource(R.string.action_open_backups), actions.openBackups, icon = TablerIcons.Database)
            }
            data.syncNotice?.let { SyncNoticeView(it, zone, actions) }
            if (data.energyDays.isNotEmpty()) EnergyCard(data.energyDays, data.today, actions.fillEnergy)
            QuickAddGrid(actions.add)
            val day = data.day
            if (day == null) {
                if (data.problem != null) {
                    val text = problemText(data.problem, res, offline = !data.online)
                    Notice(text.title, Tone.Red, TablerIcons.AlertCircle, text = text.text)
                } else {
                    Text(stringResource(R.string.label_loading), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                return@Column
            }
            CheckInCard(data, zone, actions.checkIn)
            val stats = dayStats(day)
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                StatTile(
                    stringResource(R.string.day_fluids),
                    stringResource(R.string.unit_ml, formatInt(stats.fluidDayMl + stats.fluidNightMl, locale)),
                    Modifier.weight(1f).fillMaxHeight(),
                    hint = stringResource(R.string.day_fluids_split, formatInt(stats.fluidDayMl, locale), formatInt(stats.fluidNightMl, locale)),
                )
                StatTile(stringResource(R.string.day_meals), formatInt(stats.meals, locale), Modifier.weight(1f).fillMaxHeight())
                StatTile(stringResource(R.string.day_wakes), "${stats.wakes}×", Modifier.weight(1f).fillMaxHeight())
            }
            if (day.standing.isNotEmpty()) StandingCard(standingLines(day.standing, data.catalog, now, standingTexts()), actions)
            McasCard {
                CardTitle(stringResource(R.string.timeline_title)) {
                    if (data.live == LiveState.Live) StatusBadge(stringResource(R.string.live_badge), Tone.Green, icon = TablerIcons.CircleCheck)
                }
                val untimed = untimedTags(day, data.catalog)
                if (untimed.isNotEmpty()) {
                    FieldLabel(stringResource(R.string.timeline_untimed_tags))
                    ChipGroup {
                        for (tag in untimed) {
                            StatusBadge(tag.name, tag.tone, modifier = Modifier.clickable(role = Role.Button) { actions.open(EntryKind.Tag, tag.id) })
                        }
                    }
                }
                val items = timeline(day, data.catalog, zone, res, locale, LocalClock24.current)
                if (items.isEmpty() && untimed.isEmpty()) {
                    EmptyState(TablerIcons.Book2, stringResource(R.string.timeline_empty))
                } else {
                    for (item in items) {
                        TimelineRow(
                            timeText(item.at.toLocalTime()), item.kind.icon, item.tone, item.title, details = item.details,
                            modifier = if (item.id != null) Modifier.clickable(role = Role.Button) { actions.open(item.kind, item.id) } else Modifier,
                        )
                    }
                }
            }
        }
    }
}

/**
 * The regular medication of the day (ADR 0023): it counts by itself, so this only shows what counts and is the way to say
 * what was different. One line per medication, all of it one button: times are too small to be hit one by one.
 */
@Composable
private fun StandingCard(lines: List<StandingLine>, actions: TodayActions) {
    McasCard {
        CardTitle(stringResource(R.string.standing_title)) { SubtleButton(stringResource(R.string.standing_all), actions.openStanding) }
        for (line in lines) {
            Column(
                Modifier.fillMaxWidth().clickable(role = Role.Button) { actions.openIntakes(line.medicationId) }.padding(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(listOfNotNull(line.name, line.dose).joinToString(" "), style = MaterialTheme.typography.bodyMedium.wholeWords(), fontWeight = FontWeight.SemiBold)
                ChipGroup { for (intake in line.intakes) IntakeBadge(intake) }
            }
        }
        Text(stringResource(R.string.standing_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A planned intake: counted, still to come, left out, or with another dose – always with its own icon. */
@Composable
private fun IntakeBadge(intake: IntakeMark) {
    val spoken = when (intake.state) {
        IntakeState.Taken -> stringResource(R.string.standing_state_taken)
        IntakeState.Later -> stringResource(R.string.standing_state_later)
        IntakeState.Skipped -> stringResource(R.string.standing_skipped)
        IntakeState.Other -> stringResource(R.string.standing_other_dose)
    }
    val said = Modifier.semantics { contentDescription = listOfNotNull(intake.time, spoken, intake.dose).joinToString(", ") }
    when (intake.state) {
        IntakeState.Taken -> StatusBadge(intake.time, Tone.Grape, said, icon = TablerIcons.Check, caps = false)
        IntakeState.Later -> StatusBadge(intake.time, Tone.Gray, said, BadgeStyle.Outline, TablerIcons.Clock, caps = false)
        IntakeState.Skipped -> StatusBadge("${intake.time} · $spoken", Tone.Orange, said, BadgeStyle.Filled, TablerIcons.X, caps = false)
        IntakeState.Other -> StatusBadge(listOfNotNull(intake.time, intake.dose ?: spoken).joinToString(" · "), Tone.Orange, said, icon = TablerIcons.ArrowsExchange, caps = false)
    }
}

/** What the person has to do for the sync, with the way there; without anything to do, Today says nothing about it. */
@Composable
private fun SyncNoticeView(notice: SyncNotice, zone: ZoneId, actions: TodayActions) {
    val res = LocalResources.current
    when (notice) {
        SyncNotice.Unpaired ->
            Notice(stringResource(R.string.sync_unpaired_title), Tone.Red, TablerIcons.PlugConnectedX, text = stringResource(R.string.sync_unpaired_text))
        SyncNotice.Replaced ->
            Notice(stringResource(R.string.sync_replaced_title), Tone.Yellow, TablerIcons.AlertTriangle, text = stringResource(R.string.sync_replaced_text))
        is SyncNotice.Incompatible -> problemText(notice.problem, res).let { Notice(it.title, Tone.Yellow, TablerIcons.AlertTriangle, text = it.text) }
        is SyncNotice.Questions -> Notice(
            pluralStringResource(R.plurals.today_sync_questions, notice.count, notice.count), Tone.Yellow, TablerIcons.AlertTriangle,
            text = stringResource(R.string.sync_questions_text),
        )
        is SyncNotice.Waiting -> Notice(
            stringResource(R.string.today_sync_waiting, dateTimeText(notice.since, zone)), Tone.Yellow, TablerIcons.Clock,
            text = listOfNotNull(notice.problem?.let { problemText(it, res).title + "." }, stringResource(R.string.today_sync_waiting_text)).joinToString(" "),
        )
    }
    if (notice is SyncNotice.Questions) {
        OutlineButton(stringResource(R.string.action_settle), actions.openSettle, icon = TablerIcons.Check)
    } else {
        OutlineButton(stringResource(R.string.action_open_sync), actions.openSync, icon = TablerIcons.Refresh)
    }
}

/**
 * The energy of today and of the last days, as long as it is missing: the one value worth entering every day. A day keeps
 * its place while the person is here, also with a value, and choosing one moves nothing under their finger.
 */
@Composable
private fun EnergyCard(days: List<EnergyDay>, today: LocalDate, fill: (LocalDate, Int?) -> Unit) {
    val (now, open) = days.partition { it.date == today }
    McasCard {
        CardTitle(stringResource(if (now.isEmpty()) R.string.energy_open_title else R.string.energy_today)) { now.forEach { EnergyWord(it) } }
        for (day in now) EnergyScale(day, fill, legend = true)
        if (now.isNotEmpty() && open.isNotEmpty()) SectionLabel(stringResource(R.string.energy_open))
        for (day in open) {
            val date = formatDateShort(day.date, currentLocale)
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                FieldLabel(if (day.date == today.minusDays(1)) "${stringResource(R.string.label_yesterday)} · $date" else date, Modifier.weight(1f))
                EnergyWord(day)
            }
            EnergyScale(day, fill, legend = day == days.first())
        }
    }
}

/** The chosen value in words. */
@Composable
private fun EnergyWord(day: EnergyDay) {
    day.level?.let { Text(stringResource(energyLabel(it)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
}

/** The scale of one day, what its ends mean ([legend]), and what the person should know about the value. */
@Composable
private fun EnergyScale(day: EnergyDay, fill: (LocalDate, Int?) -> Unit, legend: Boolean) {
    EnergyPicker(day.level, { fill(day.date, it) })
    if (legend) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            val style = MaterialTheme.typography.bodySmall
            val color = MaterialTheme.colorScheme.onSurfaceVariant
            Text(stringResource(energyLabel(Rules.ENERGY.first.toInt())), Modifier.weight(1f), style = style, color = color)
            Text(stringResource(energyLabel(Rules.ENERGY.last.toInt())), Modifier.weight(1f), style = style, color = color, textAlign = TextAlign.End)
        }
    }
    when (val filled = day.filled) {
        null, Filled.Saved -> Unit
        Filled.Waiting -> Notice(stringResource(R.string.energy_waiting), Tone.Yellow, TablerIcons.Clock)
        is Filled.Taken -> Notice(stringResource(R.string.energy_taken), Tone.Blue, TablerIcons.InfoCircle)
        is Filled.Failed -> {
            val text = filled.problem?.let { problemText(it, LocalResources.current) }
            Notice(text?.title ?: stringResource(R.string.reminder_failed), Tone.Red, TablerIcons.AlertCircle, text = text?.text)
        }
    }
}

/** All eight kinds, four per row – two with a very large font, so no label is cut off. */
@Composable
private fun QuickAddGrid(onQuickAdd: (EntryKind) -> Unit) {
    val perRow = if (LocalDensity.current.fontScale >= 1.5f) 2 else 4
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        for (row in EntryKind.entries.chunked(perRow)) {
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                for (kind in row) {
                    QuickAddTile(stringResource(kind.label), kind.icon, kind.tone, { onQuickAdd(kind) }, Modifier.weight(1f).fillMaxHeight())
                }
            }
        }
    }
}

/**
 * The check-in as in the web app: every field saves on its own (PATCH); text fields when the person leaves them, and
 * a field being typed in is never overwritten by an update from elsewhere. Each save names the check-in the person
 * saw, so a change that arrived meanwhile is not lost unseen.
 */
@Composable
private fun CheckInCard(data: TodayData, zone: ZoneId, checkIn: (String, JsonElement, Long) -> Unit) {
    val locale = currentLocale
    val log: DailyLogDto? = data.day?.dailyLog
    val rev = log?.rev ?: 0
    fun save(field: String, value: JsonElement, seen: Long = rev) = checkIn(field, value, seen)
    val pending = data.pendingCheckIn
    fun shown(field: String): JsonElement? = pending[field]
    val energy = shown(DailyLogFields.ENERGY_LEVEL)?.let { (it as? JsonPrimitive)?.intOrNull } ?: if (DailyLogFields.ENERGY_LEVEL in pending) null else log?.energyLevel
    val symptomFree = shown(DailyLogFields.SYMPTOM_FREE)?.let { (it as? JsonPrimitive)?.booleanOrNull } ?: if (DailyLogFields.SYMPTOM_FREE in pending) null else log?.symptomFree
    val sg = shown(DailyLogFields.URIN_SG)?.let { (it as? JsonPrimitive)?.doubleOrNull } ?: if (DailyLogFields.URIN_SG in pending) null else log?.urinSG
    val sleep = shown(DailyLogFields.SLEEP_START_TIME)?.let { (it as? JsonPrimitive)?.longOrNull } ?: if (DailyLogFields.SLEEP_START_TIME in pending) null else log?.sleepStartTime
    McasCard {
        CardTitle(stringResource(R.string.checkin_title)) {
            if (pending.isNotEmpty()) Text("…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        data.checkInProblem?.let { problem ->
            val text = problemText(problem, LocalResources.current)
            Notice(text.title, Tone.Red, TablerIcons.AlertCircle, text = text.text)
        }
        // While the energy is asked for on top, it is not here as well.
        if (data.energyDays.none { it.date == data.date }) {
            FieldLabel(stringResource(R.string.checkin_energy))
            EnergyPicker(energy, { value -> save(DailyLogFields.ENERGY_LEVEL, value?.let(::JsonPrimitive) ?: JsonNull) })
            energy?.let {
                Text(stringResource(energyLabel(it)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        SwitchRow(
            stringResource(R.string.checkin_symptom_free),
            symptomFree == true,
            // Off means "not said", not "had symptoms": the field goes back to empty (as in the web app).
            { checked -> save(DailyLogFields.SYMPTOM_FREE, if (checked) JsonPrimitive(true) else JsonNull) },
            description = stringResource(R.string.checkin_symptom_free_hint),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            CommitField(
                stringResource(R.string.checkin_weight_morning), log?.weightMorningKg?.let { formatDecimal(it, locale) }.orEmpty(), rev, Modifier.weight(1f), suffix = "kg",
            ) { text, seen -> save(DailyLogFields.WEIGHT_MORNING_KG, decimalOrNull(text, Rules.WEIGHT_KG), seen) }
            CommitField(
                stringResource(R.string.checkin_weight_evening), log?.weightEveningKg?.let { formatDecimal(it, locale) }.orEmpty(), rev, Modifier.weight(1f), suffix = "kg",
            ) { text, seen -> save(DailyLogFields.WEIGHT_EVENING_KG, decimalOrNull(text, Rules.WEIGHT_KG), seen) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            TimeField(
                stringResource(R.string.checkin_sleep_start),
                sleep?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalTime() },
                enabled = true,
                // The sleep start of the evening: times after midnight lie on the next day (core NightTime).
                onPick = { picked -> save(DailyLogFields.SLEEP_START_TIME, JsonPrimitive(NightTime.timestamp(data.date, picked, zone))) },
                modifier = Modifier.weight(1f),
            )
            CommitField(
                stringResource(R.string.checkin_urine_volume), log?.urinVolumeMl?.toString().orEmpty(), rev, Modifier.weight(1f), suffix = "ml", integer = true,
            ) { text, seen -> save(DailyLogFields.URIN_VOLUME_ML, text.trim().toLongOrNull()?.takeIf { it in Rules.URINE_VOLUME_ML }?.let(::JsonPrimitive) ?: JsonNull, seen) }
        }
        FieldLabel(stringResource(R.string.checkin_urine_sg))
        SgPicker(sg, { value -> save(DailyLogFields.URIN_SG, value?.let(::JsonPrimitive) ?: JsonNull) }, format = { formatDecimal(it, locale, digits = 3) })
        CommitField(
            stringResource(R.string.checkin_day_note), (shown(DailyLogFields.COMMENT) as? JsonPrimitive)?.contentOrNull ?: log?.comment.orEmpty(), rev, singleLine = false,
        ) { text, seen -> save(DailyLogFields.COMMENT, text.trim().takeIf { it.isNotEmpty() }?.let(::JsonPrimitive) ?: JsonNull, seen) }
    }
}

private fun decimalOrNull(text: String, range: ClosedFloatingPointRange<Double>): JsonElement =
    parseDecimal(text)?.takeIf { it in range }?.let(::JsonPrimitive) ?: JsonNull

/**
 * A text field that saves when the person leaves it (or presses done) and only then; while it has the focus, a new
 * value from the server does not replace what is being typed. [onCommit] gets the [rev] the person started from.
 */
@Composable
private fun CommitField(
    label: String,
    serverValue: String,
    rev: Long,
    modifier: Modifier = Modifier,
    suffix: String? = null,
    integer: Boolean = false,
    singleLine: Boolean = true,
    onCommit: (String, Long) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    var seen by remember { mutableStateOf(rev) }
    var text by remember { mutableStateOf(serverValue) }
    LaunchedEffect(serverValue) { if (!focused) text = serverValue }
    LabeledField(
        label, text, { text = it }, modifier, suffix = suffix, number = !integer && singleLine, integer = integer, singleLine = singleLine,
        minLines = if (singleLine) 1 else 2,
        onFocusChange = { now ->
            if (now && !focused) seen = rev
            if (focused && !now && text != serverValue) onCommit(text, seen)
            focused = now
        },
    )
}
