package io.github.kaleb233.mcas.ui.screens

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import com.mcas.core.api.DayDetailDto
import com.mcas.core.api.DayUsualMealDto
import com.mcas.core.api.Protocol.DailyLogFields
import com.mcas.core.api.ScheduleDto
import com.mcas.core.api.TrialDayDto
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.client.LiveState
import io.github.kaleb233.mcas.data.RowState
import io.github.kaleb233.mcas.data.reaction.QuickReaction
import io.github.kaleb233.mcas.data.reminder.Filled
import io.github.kaleb233.mcas.data.reminder.Ratings
import io.github.kaleb233.mcas.designsystem.component.ActionChip
import io.github.kaleb233.mcas.designsystem.component.BadgeStyle
import io.github.kaleb233.mcas.designsystem.component.CardTitle
import io.github.kaleb233.mcas.designsystem.component.ChipGroup
import io.github.kaleb233.mcas.designsystem.component.ChoiceChip
import io.github.kaleb233.mcas.designsystem.component.ConnectionBanner
import io.github.kaleb233.mcas.designsystem.component.DateSwitcher
import io.github.kaleb233.mcas.designsystem.component.DoctorBadge
import io.github.kaleb233.mcas.designsystem.component.EmergencyButton
import io.github.kaleb233.mcas.designsystem.component.EmptyState
import io.github.kaleb233.mcas.designsystem.component.EnergyPicker
import io.github.kaleb233.mcas.designsystem.component.FieldLabel
import io.github.kaleb233.mcas.designsystem.component.GradeTile
import io.github.kaleb233.mcas.designsystem.component.LabeledField
import io.github.kaleb233.mcas.designsystem.component.McasCard
import io.github.kaleb233.mcas.designsystem.component.Notice
import io.github.kaleb233.mcas.designsystem.component.OutlineButton
import io.github.kaleb233.mcas.designsystem.component.PrimaryButton
import io.github.kaleb233.mcas.designsystem.component.QuickAddTile
import io.github.kaleb233.mcas.designsystem.component.SectionLabel
import io.github.kaleb233.mcas.designsystem.component.SegmentedPicker
import io.github.kaleb233.mcas.designsystem.component.SgPicker
import io.github.kaleb233.mcas.designsystem.component.StatTile
import io.github.kaleb233.mcas.designsystem.component.StatusBadge
import io.github.kaleb233.mcas.designsystem.component.SubtleButton
import io.github.kaleb233.mcas.designsystem.component.TimelineRow
import io.github.kaleb233.mcas.designsystem.component.TonalButton
import io.github.kaleb233.mcas.designsystem.component.ToneIcon
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.DomainTones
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
import io.github.kaleb233.mcas.ui.gradeHint
import io.github.kaleb233.mcas.ui.gradeLabel
import io.github.kaleb233.mcas.ui.gradeWord
import io.github.kaleb233.mcas.ui.problemText
import io.github.kaleb233.mcas.ui.standing.standingTexts
import io.github.kaleb233.mcas.ui.standing.switchedOff
import io.github.kaleb233.mcas.ui.standing.withoutEntry
import io.github.kaleb233.mcas.ui.sync.SyncNotice
import io.github.kaleb233.mcas.ui.timeText
import io.github.kaleb233.mcas.ui.today.EnergyDay
import io.github.kaleb233.mcas.ui.today.EveningDay
import io.github.kaleb233.mcas.ui.today.EveningForm
import io.github.kaleb233.mcas.ui.today.Evenings
import io.github.kaleb233.mcas.ui.today.Rating
import io.github.kaleb233.mcas.ui.today.TodayData
import io.github.kaleb233.mcas.ui.today.dayStats
import io.github.kaleb233.mcas.ui.today.differences
import io.github.kaleb233.mcas.ui.today.timeline
import io.github.kaleb233.mcas.ui.today.untimedTags
import io.github.kaleb233.mcas.ui.trials.TrialDayCard
import io.github.kaleb233.mcas.ui.trials.TrialReadyCard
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
    /** A new entry for a day: that of the screen, or the one a form on top is about. */
    val add: (EntryKind, LocalDate) -> Unit = { _, _ -> },
    val open: (EntryKind, String) -> Unit = { _, _ -> },
    /** Saves a check-in field; the last one is the rev of the check-in the person saw (0: none yet). */
    val checkIn: (String, JsonElement, Long) -> Unit = { _, _, _ -> },
    /** The energy of a day the card on top asks about; null takes the value back. */
    val fillEnergy: (LocalDate, Int?) -> Unit = { _, _ -> },
    val evening: EveningActions = EveningActions(),
    val reaction: ReactionTodayActions = ReactionTodayActions(),
    /** Enters a usual meal on this day. */
    val enterMeal: (DayUsualMealDto) -> Unit = {},
    val openUsualMeals: () -> Unit = {},
    val retry: () -> Unit = {},
    val openCard: () -> Unit = {},
    /** The planned intakes of a medication on this day, to say what was different. */
    val openIntakes: (medicationId: String) -> Unit = {},
    /** The page of a regular medication, where it is switched on again. */
    val openMedication: (medicationId: String) -> Unit = {},
    /** The form in which a phase that counts with entries only can count by itself. */
    val countMedication: (ScheduleDto) -> Unit = {},
    val openTrial: (trialId: String) -> Unit = {},
    /** The person did without what is tried on this day, or not after all. */
    val setTrialDay: (TrialDayDto, done: Boolean) -> Unit = { _, _ -> },
    val endTrial: (trialId: String) -> Unit = {},
    /** Standalone mode: the page with the backups. */
    val openBackups: () -> Unit = {},
    val openSync: () -> Unit = {},
    val openSettle: () -> Unit = {},
)

/** Reactions that are open: how severe one is, that it is over, that it was none, and the sheets for the rest. */
data class ReactionTodayActions(
    val grade: (QuickReaction, Int) -> Unit = { _, _ -> },
    val over: (QuickReaction) -> Unit = {},
    val mistake: (QuickReaction) -> Unit = {},
    val symptoms: (QuickReaction) -> Unit = {},
    val edit: (QuickReaction) -> Unit = {},
    val dial: (String) -> Unit = {},
)

/** The evening question (ADR 0024): "yes" for a day, "no" and later changes open the form. */
data class EveningActions(
    val asUsual: (LocalDate) -> Unit = {},
    /** The form for a day; true: in the check-in instead of on top. */
    val open: (LocalDate, Boolean) -> Unit = { _, _ -> },
    val edit: ((EveningForm) -> EveningForm) -> Unit = {},
    val save: () -> Unit = {},
    val clear: () -> Unit = {},
    val close: () -> Unit = {},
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
            // Before everything else: nothing here is as urgent as a reaction that goes on.
            if (data.date == data.today) for (reaction in data.reactions) OpenReactionCard(reaction, data, zone, actions.reaction)
            val form = data.eveningForm
            if (form != null && !form.inCheckIn) McasCard { EveningFields(form, data.today, actions) }
            val open = openDays(data.energyDays, data.evenings.filter { it.date != form?.date })
            if (open.isNotEmpty()) OpenDaysCard(open, data.today, data.canOpenEvening, actions)
            // Below the questions: how a day was is said before the trial comes to mind, and it moves nothing under the finger.
            for (item in data.day?.trials.orEmpty()) {
                TrialDayCard(
                    item, data.today, zone, data.catalog, data.trials.firstOrNull { group -> group.trials.any { it.id == item.trial.id } }, data.trialsUnknown, !data.savingTrial,
                    open = { actions.openTrial(item.trial.id) }, setDay = { done -> actions.setTrialDay(item, done) }, end = { actions.endTrial(item.trial.id) },
                )
            }
            for ((trial, group) in data.trialsToJudge) TrialReadyCard(trial, group, data.catalog) { actions.openTrial(trial.id) }
            QuickAddGrid { kind -> actions.add(kind, data.date) }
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
            if (day.usualMeals.isNotEmpty()) UsualMealsCard(day, data.enteringMeals, zone, actions)
            CheckInCard(data, zone, actions)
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
            McasCard {
                CardTitle(stringResource(R.string.timeline_title)) {
                    if (data.live == LiveState.Live) StatusBadge(stringResource(R.string.live_badge), Tone.Green, icon = TablerIcons.CircleCheck)
                }
                StandingNotes(day, data, zone, actions)
                val untimed = untimedTags(day, data.catalog)
                if (untimed.isNotEmpty()) {
                    FieldLabel(stringResource(R.string.timeline_untimed_tags))
                    ChipGroup {
                        for (tag in untimed) {
                            StatusBadge(tag.name, tag.tone, modifier = Modifier.clickable(role = Role.Button) { actions.open(EntryKind.Tag, tag.id) })
                        }
                    }
                }
                val items = timeline(day, data.catalog, zone, res, locale, LocalClock24.current, now)
                if (items.isEmpty() && untimed.isEmpty()) {
                    EmptyState(TablerIcons.Book2, stringResource(R.string.timeline_empty))
                } else {
                    for (item in items) {
                        val open: (() -> Unit)? = when {
                            item.id != null -> ({ actions.open(item.kind, item.id) })
                            item.trialId != null -> ({ actions.openTrial(item.trialId) })
                            item.medicationId != null -> ({ actions.openIntakes(item.medicationId) })
                            else -> null
                        }
                        TimelineRow(
                            timeText(item.at.toLocalTime()), if (item.later) TablerIcons.Clock else item.kind.icon, item.tone, item.title, details = item.details, faint = item.later,
                            // What a planned intake means has to be readable in full.
                            detailLines = if (item.medicationId != null) Int.MAX_VALUE else 1,
                            modifier = if (open != null) Modifier.clickable(role = Role.Button, onClick = open) else Modifier,
                        )
                    }
                }
            }
        }
    }
}

/** A reaction that was begun with one tap or goes on: first how severe it is, then whether it is over and what came with it. */
@Composable
private fun OpenReactionCard(reaction: QuickReaction, data: TodayData, zone: ZoneId, actions: ReactionTodayActions) {
    val time = timeText(Instant.ofEpochMilli(reaction.start).atZone(zone).toLocalTime())
    val grade = reaction.grade
    val end = reaction.end
    McasCard(highlighted = true) {
        if (grade == null) {
            val day = LocalDate.parse(reaction.day)
            CardTitle(if (day == data.today) stringResource(R.string.quick_today_ask, time) else stringResource(R.string.quick_today_ask_day, formatDateShort(day, currentLocale), time))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                // With a very large font, two by two.
                maxItemsInEachRow = if (LocalDensity.current.fontScale > 1.3f) 2 else 4,
            ) {
                for (level in Rules.EPISODE_GRADE.map { it.toInt() }) {
                    GradeTile(
                        level, stringResource(gradeWord(level)), spoken = "${stringResource(gradeLabel(level))}. ${stringResource(gradeHint(level))}",
                        onClick = { actions.grade(reaction, level) }, modifier = Modifier.weight(1f),
                    )
                }
            }
            SubtleButton(stringResource(R.string.quick_mistake), { actions.mistake(reaction) })
            return@McasCard
        }
        val span = if (end == null) stringResource(R.string.quick_since, time) else stringResource(R.string.quick_was, "$time – ${timeText(Instant.ofEpochMilli(end).atZone(zone).toLocalTime())}")
        // The badge goes below the title where a large font needs the room.
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(Spacing.xxs), itemVerticalAlignment = Alignment.CenterVertically) {
            Text(span, Modifier.padding(end = Spacing.xs), style = MaterialTheme.typography.titleMedium.wholeWords())
            StatusBadge(stringResource(gradeLabel(grade)), DomainTones.grade(grade), caps = false)
        }
        if (Rules.discussWithDoctor(grade, emptyList())) DoctorBadge(stringResource(R.string.reaction_doctor))
        if (grade >= 4 && end == null) {
            Notice(stringResource(R.string.reaction_emergency_title), Tone.Red, TablerIcons.AlertTriangle, text = stringResource(R.string.reaction_emergency_text))
            EmergencyButton(stringResource(R.string.quick_call), { actions.dial(EMERGENCY_CALL) })
        }
        val failed = reaction.id in data.reactionProblems
        when {
            failed -> FailedNotice(Filled.Failed(data.reactionProblems[reaction.id]))
            reaction.waits -> Notice(stringResource(R.string.energy_waiting), Tone.Yellow, TablerIcons.Clock)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            if (end == null) PrimaryButton(stringResource(R.string.quick_over), { actions.over(reaction) }, icon = TablerIcons.Check)
            // The sheets work on what the journal has.
            if (!reaction.waits) {
                OutlineButton(stringResource(R.string.quick_symptoms), { actions.symptoms(reaction) }, icon = TablerIcons.Stethoscope)
                SubtleButton(stringResource(R.string.quick_edit), { actions.edit(reaction) }, icon = TablerIcons.Pencil)
            }
            if (failed && reaction.row.state == RowState.Pending) SubtleButton(stringResource(R.string.quick_mistake), { actions.mistake(reaction) })
        }
    }
}

/**
 * What the timeline cannot tell about the regular medication today (ADR 0023): what was switched off, and what is taken but counts with
 * entries only, until it is entered.
 */
@Composable
private fun StandingNotes(day: DayDetailDto, data: TodayData, zone: ZoneId, actions: TodayActions) {
    val texts = standingTexts()
    val locale = currentLocale
    val medications = data.catalog?.medications.orEmpty().associateBy { it.id }
    for (item in switchedOff(data.medications, data.date, zone)) {
        val back = item.planned.firstOrNull()?.let { formatDateShort(LocalDate.parse(it.startDate), locale) }
        val state = if (back != null) stringResource(R.string.standing_resumes, back) else stringResource(R.string.standing_off_open)
        StandingNote(medications[item.medicationId]?.name ?: "?", "${stringResource(R.string.standing_off)}, $state", stringResource(R.string.standing_take_again_open)) { actions.openMedication(item.medicationId) }
    }
    val known = day.standing.map { it.medicationDefId } + day.medications.map { it.medicationDefId }
    for (item in withoutEntry(data.medications, data.date, known.toSet())) {
        val medication = medications[item.medicationId]
        val name = listOfNotNull(medication?.name ?: "?", texts.dose(item.phase.dose, medication?.unit)).joinToString(" ")
        StandingNote(name, stringResource(R.string.standing_only_entries), stringResource(R.string.standing_count_now)) { actions.countMedication(item.phase) }
    }
}

@Composable
private fun StandingNote(name: String, state: String, action: String, onAction: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        ToneIcon(TablerIcons.Pill, Tone.Grape)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(name, style = MaterialTheme.typography.bodyMedium.wholeWords(), fontWeight = FontWeight.SemiBold)
            Text(state, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TonalButton(action, onAction)
        }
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

/** A day with something left to say: its energy, how the rest of it was, or both. */
private data class OpenDay(val date: LocalDate, val energy: EnergyDay?, val evening: EveningDay?)

private fun openDays(energy: List<EnergyDay>, evenings: List<EveningDay>): List<OpenDay> =
    (energy.map { it.date } + evenings.map { it.date }).distinct().sortedDescending()
        .map { date -> OpenDay(date, energy.firstOrNull { it.date == date }, evenings.firstOrNull { it.date == date }) }

/**
 * What is worth saying every day, as long as it is missing for today and the last days: the energy, and whether everything
 * else was as usual. A day keeps its place while the person is here, also when it is answered, and nothing moves under
 * their finger.
 */
@Composable
private fun OpenDaysCard(days: List<OpenDay>, today: LocalDate, canOpen: Boolean, actions: TodayActions) {
    val (now, open) = days.partition { it.date == today }
    // What it is about is said once.
    val explained = days.firstOrNull { it.evening?.answer == null && it.evening != null }
    McasCard {
        for (day in now) {
            day.energy?.let { energy ->
                CardTitle(stringResource(R.string.energy_today)) { EnergyWord(energy) }
                EnergyScale(energy, actions.fillEnergy, legend = true)
            }
            day.evening?.let { evening -> EveningQuestion(evening, actions.evening, canOpen, title = day.energy == null, hint = day == explained) }
        }
        if (now.isEmpty()) CardTitle(stringResource(if (open.all { it.evening == null }) R.string.energy_open_title else R.string.energy_open))
        if (now.isNotEmpty() && open.isNotEmpty()) SectionLabel(stringResource(R.string.energy_open))
        for (day in open) {
            val date = formatDateShort(day.date, currentLocale)
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                FieldLabel(if (day.date == today.minusDays(1)) "${stringResource(R.string.label_yesterday)} · $date" else date, Modifier.weight(1f))
                day.energy?.let { EnergyWord(it) }
            }
            day.energy?.let { EnergyScale(it, actions.fillEnergy, legend = day == days.first { other -> other.energy != null }) }
            day.evening?.let { EveningQuestion(it, actions.evening, canOpen, title = false, hint = day == explained) }
        }
    }
}

/**
 * "Everything else as usual?" with what "yes" enters; once answered, what was said and the way to change it. No other form
 * opens ([canOpen]) while the person has changed something in one that is not saved.
 */
@Composable
private fun EveningQuestion(day: EveningDay, actions: EveningActions, canOpen: Boolean, title: Boolean, hint: Boolean) {
    val answer = day.answer
    if (answer != null) {
        EveningAnswer(answer, canOpen) { if (!day.saving) actions.open(day.date, false) }
    } else {
        if (title) CardTitle(stringResource(R.string.evening_question)) else FieldLabel(stringResource(R.string.evening_question))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            PrimaryButton(stringResource(R.string.evening_yes), { actions.asUsual(day.date) }, Modifier.weight(1f))
            OutlineButton(stringResource(R.string.evening_no), { actions.open(day.date, false) }, Modifier.weight(1f), enabled = canOpen)
        }
        val lines = listOfNotNull(
            stringResource(R.string.evening_hint).takeIf { hint },
            if (day.meals.isEmpty()) null else stringResource(R.string.evening_enters, day.meals.joinToString(", ") { it.name }),
        )
        if (lines.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                for (line in lines) Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    EveningNotice(day)
}

/** What became of the answer, if the person should know. */
@Composable
private fun EveningNotice(day: EveningDay) = when (val filled = day.filled) {
    null, Filled.Saved -> Unit
    Filled.Waiting -> Notice(stringResource(R.string.energy_waiting), Tone.Yellow, TablerIcons.Clock)
    is Filled.Taken -> Notice(stringResource(R.string.evening_taken), Tone.Blue, TablerIcons.InfoCircle)
    is Filled.Failed -> FailedNotice(filled)
}

/** An answer in words: only what was different, or that nothing was. */
@Composable
private fun EveningAnswer(ratings: Ratings, canChange: Boolean, change: () -> Unit) {
    val res = LocalResources.current
    val different = ratings.differences().map { res.getString(it) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Icon(TablerIcons.Check, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
        Text(
            // No line begins with the dot.
            if (different.isEmpty()) stringResource(R.string.evening_as_usual) else (different + stringResource(R.string.evening_rest_as_usual)).joinToString("\u00a0· "),
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
        )
        SubtleButton(stringResource(R.string.evening_change), change, enabled = canChange)
    }
}

/** "What was different?": three questions with "as usual" set, and the usual meals the day does not have yet. */
@Composable
private fun EveningFields(form: EveningForm, today: LocalDate, actions: TodayActions) {
    val evening = actions.evening
    val enabled = !form.saving
    val date = if (form.date == today) null else formatDateShort(form.date, currentLocale)
    CardTitle(stringResource(R.string.evening_form_title)) {
        if (date != null) Text(date, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Text(stringResource(R.string.evening_form_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    for (rating in Rating.entries) {
        // Seen on another day, "last night" would be the wrong one.
        FieldLabel(stringResource(if (rating == Rating.Night && date != null) R.string.evening_night_before else rating.label), icon = rating.icon, tone = rating.tone)
        SegmentedPicker(
            rating.values.map { (value, label) -> value to stringResource(label) }, rating.of(form.ratings),
            { value -> evening.edit { it.copy(ratings = rating.with(it.ratings, value)) } }, enabled = enabled, quiet = { it == Ratings.AS_USUAL },
        )
    }
    if (form.ratings.complaints == 1) {
        Text(stringResource(R.string.evening_complaints_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TonalButton(stringResource(R.string.evening_add_symptom), { actions.add(EntryKind.Symptom, form.date) }, icon = TablerIcons.Stethoscope)
    }
    if (form.meals.isNotEmpty()) {
        FieldLabel(stringResource(R.string.evening_eaten), icon = TablerIcons.ToolsKitchen2, tone = Tone.Orange)
        ChipGroup {
            for (meal in form.meals) {
                val eaten = meal.id in form.eaten
                ChoiceChip(meal.name, eaten, { evening.edit { it.copy(eaten = if (eaten) it.eaten - meal.id else it.eaten + meal.id) } }, tone = Tone.Orange, enabled = enabled)
            }
        }
        Text(stringResource(R.string.evening_eaten_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    form.failed?.let { FailedNotice(it) }
    // Below each other where a large font needs the room.
    FlowRow(
        Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.xs, Alignment.End), verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        if (form.canClear) SubtleButton(stringResource(R.string.evening_clear), evening.clear, tone = Tone.Red)
        OutlineButton(stringResource(R.string.action_cancel), evening.close)
        PrimaryButton(stringResource(if (form.saving) R.string.action_saving else R.string.action_save), evening.save, enabled = enabled)
    }
}

@Composable
private fun FailedNotice(failed: Filled.Failed) {
    val text = failed.problem?.let { problemText(it, LocalResources.current) }
    Notice(text?.title ?: stringResource(R.string.reminder_failed), Tone.Red, TablerIcons.AlertCircle, text = text?.text)
}

/** The usual meals of the day: a tap enters one, or opens the entry that stands for it. */
@Composable
private fun UsualMealsCard(day: DayDetailDto, entering: Set<String>, zone: ZoneId, actions: TodayActions) {
    val entries = Evenings.entries(day)
    McasCard {
        CardTitle(stringResource(R.string.usual_meals_title)) { SubtleButton(stringResource(R.string.standing_all), actions.openUsualMeals) }
        ChipGroup {
            for (usual in day.usualMeals) {
                val name = usual.meal.name
                val at = entries[usual.meal.id]?.let { timeText(Instant.ofEpochMilli(it).atZone(zone).toLocalTime()) }
                val spoken = if (at == null) stringResource(R.string.usual_meal_enter, name) else stringResource(R.string.usual_meal_entered, name, at)
                ActionChip(
                    if (at == null) name else "$name $at",
                    if (at == null) TablerIcons.Plus else TablerIcons.Check,
                    { usual.mealEntryId?.takeIf { at != null }?.let { actions.open(EntryKind.Meal, it) } ?: actions.enterMeal(usual) },
                    Modifier.semantics { contentDescription = spoken },
                    tone = Tone.Orange.takeIf { at != null },
                    enabled = usual.meal.id !in entering,
                )
            }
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
        is Filled.Failed -> FailedNotice(filled)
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
private fun CheckInCard(data: TodayData, zone: ZoneId, actions: TodayActions) {
    val locale = currentLocale
    val log: DailyLogDto? = data.day?.dailyLog
    val rev = log?.rev ?: 0
    fun save(field: String, value: JsonElement, seen: Long = rev) = actions.checkIn(field, value, seen)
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
        // The same for the evening question.
        if (data.eveningPossible && data.evenings.none { it.date == data.date }) CheckInEvening(data, log, actions)
        // Said with a switch the evening question has replaced; it still counts.
        if (symptomFree == true) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusBadge(stringResource(R.string.history_symptom_free), Tone.Green, icon = TablerIcons.CircleCheck)
                IconButton({ save(DailyLogFields.SYMPTOM_FREE, JsonNull) }) { Icon(TablerIcons.X, stringResource(R.string.evening_symptom_free_remove), Modifier.size(18.dp)) }
            }
        }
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

/** The evening answer of the day on the screen, or the way to give one. */
@Composable
private fun CheckInEvening(data: TodayData, log: DailyLogDto?, actions: TodayActions) {
    val form = data.eveningForm
    val given = data.checkInEvening
    val ratings = given?.answer ?: Ratings.of(log)
    when {
        form != null && form.inCheckIn -> Column(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.shapes.medium).padding(Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) { EveningFields(form, data.today, actions) }
        form != null && form.date == data.date -> Unit
        ratings.answered -> {
            FieldLabel(stringResource(R.string.evening_label))
            EveningAnswer(ratings, data.canOpenEvening) { actions.evening.open(data.date, true) }
            given?.let { EveningNotice(it) }
        }
        else -> {
            SubtleButton(stringResource(R.string.evening_later), { actions.evening.open(data.date, true) }, icon = TablerIcons.Pencil, enabled = data.canOpenEvening)
            given?.let { EveningNotice(it) }
        }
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
