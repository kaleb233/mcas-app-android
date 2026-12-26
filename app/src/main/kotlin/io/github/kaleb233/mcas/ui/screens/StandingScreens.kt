package io.github.kaleb233.mcas.ui.screens

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mcas.core.api.ScheduleDto
import com.mcas.core.api.ScheduleSuggestionDto
import com.mcas.core.api.TrialDto
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.designsystem.component.BadgeStyle
import io.github.kaleb233.mcas.designsystem.component.CardTitle
import io.github.kaleb233.mcas.designsystem.component.ConnectionBanner
import io.github.kaleb233.mcas.designsystem.component.EmptyState
import io.github.kaleb233.mcas.designsystem.component.McasCard
import io.github.kaleb233.mcas.designsystem.component.McasTopBar
import io.github.kaleb233.mcas.designsystem.component.Notice
import io.github.kaleb233.mcas.designsystem.component.OutlineButton
import io.github.kaleb233.mcas.designsystem.component.PrimaryButton
import io.github.kaleb233.mcas.designsystem.component.SectionLabel
import io.github.kaleb233.mcas.designsystem.component.StatusBadge
import io.github.kaleb233.mcas.designsystem.component.TonalButton
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.McasTheme
import io.github.kaleb233.mcas.designsystem.theme.Spacing
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.designsystem.theme.wholeWords
import io.github.kaleb233.mcas.ui.currentLocale
import io.github.kaleb233.mcas.ui.formatDate
import io.github.kaleb233.mcas.ui.problemText
import io.github.kaleb233.mcas.ui.standing.MedicationState
import io.github.kaleb233.mcas.ui.standing.RegularMedication
import io.github.kaleb233.mcas.ui.standing.StandingData
import io.github.kaleb233.mcas.ui.standing.SwitchState
import io.github.kaleb233.mcas.ui.standing.isRunning
import io.github.kaleb233.mcas.ui.standing.samePlan
import io.github.kaleb233.mcas.ui.standing.standingTexts
import io.github.kaleb233.mcas.ui.trials.trialTexts
import java.time.LocalDate

data class StandingActions(
    val back: () -> Unit = {},
    val add: () -> Unit = {},
    val adopt: (ScheduleSuggestionDto) -> Unit = {},
    /** The page of one medication. */
    val open: (medicationId: String) -> Unit = {},
    /** The trial that a medication is part of. */
    val openTrial: (trialId: String) -> Unit = {},
    /** Switches a medication on or off from now on. */
    val switch: (medicationId: String, on: Boolean) -> Unit = { _, _ -> },
    val sendAgain: (medicationId: String) -> Unit = {},
    /** Pausing; [open] when switching off drops what is planned, and the person has to know that before. */
    val pause: (medicationId: String, open: Boolean) -> Unit = { _, _ -> },
    val end: (medicationId: String) -> Unit = {},
    val change: (ScheduleDto) -> Unit = {},
    /** Correcting a phase; [count]: so that it counts without entries. */
    val edit: (ScheduleDto, count: Boolean) -> Unit = { _, _ -> },
    val retry: () -> Unit = {},
) {
    /** The switch of [medication]: with something planned for later, switching off asks before. */
    fun toggle(medication: RegularMedication, on: Boolean) =
        if (on || medication.planned.isEmpty()) switch(medication.medicationId, on) else pause(medication.medicationId, true)
}

/** The frame of both pages: title, connection, and what is there as soon as it was loaded. */
@Composable
private fun Page(title: String, data: StandingData, modifier: Modifier, scroll: ScrollState, actions: StandingActions, content: @Composable ColumnScope.() -> Unit) {
    val res = LocalResources.current
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        McasTopBar(title, onBack = actions.back, backLabel = stringResource(R.string.action_back))
        when {
            !data.online -> ConnectionBanner(stringResource(R.string.offline_banner), action = stringResource(R.string.action_retry), onAction = actions.retry)
            data.problem != null && data.phases != null ->
                ConnectionBanner(problemText(data.problem, res).title, action = stringResource(R.string.action_retry), onAction = actions.retry)
        }
        Column(
            Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = Spacing.md, vertical = Spacing.xs),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            when {
                data.phases != null -> content()
                data.problem != null -> {
                    problemText(data.problem, res, offline = !data.online).let { Notice(it.title, Tone.Red, TablerIcons.AlertCircle, text = it.text) }
                    if (data.online) OutlineButton(stringResource(R.string.action_retry), actions.retry, icon = TablerIcons.Refresh)
                }
                else -> Hint(stringResource(R.string.label_loading))
            }
        }
    }
}

@Composable
private fun Hint(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun date(text: String): String = formatDate(LocalDate.parse(text), currentLocale)

/** What is taken regularly: a card with a switch each, what is over, and what the server found in earlier intakes. */
@Composable
fun StandingScreen(data: StandingData, modifier: Modifier = Modifier, scroll: ScrollState = rememberScrollState(), actions: StandingActions = StandingActions()) {
    Page(stringResource(R.string.standing_title), data, modifier, scroll, actions) {
        val (ended, current) = data.medications.partition { it.state == MedicationState.Ended }
        Hint(stringResource(R.string.standing_intro) + " " + stringResource(R.string.standing_discuss))
        if (data.triedUnknown) TriedUnknown()
        PrimaryButton(stringResource(R.string.standing_new), actions.add, Modifier.fillMaxWidth(), icon = TablerIcons.Plus)
        // Something new that is only tried has no plan of its own.
        val new = data.tried.filter { trial -> current.none { it.medicationId == trial.medicationDefId } }
        when {
            current.isNotEmpty() -> Hint(stringResource(R.string.standing_open_hint))
            new.isEmpty() -> EmptyState(TablerIcons.Pill, stringResource(R.string.standing_empty))
        }
        for (medication in current) MedicationCard(medication, data, actions)
        for (trial in new) TriedCard(trial, data, actions)
        if (data.suggestions.isNotEmpty()) Suggestions(data, actions)
        if (ended.isNotEmpty()) {
            McasCard {
                SectionLabel(stringResource(R.string.standing_ended))
                for (medication in ended) {
                    PhaseRow(data.name(medication.medicationId), period(medication.phase, data.today)) { actions.open(medication.medicationId) }
                }
            }
        }
    }
}

/** "since 24 Jul 2026", "1 Nov 2026 – 10 Dec 2026", "from 1 Jan 2027". */
@Composable
private fun period(phase: ScheduleDto, today: LocalDate): String {
    val end = phase.endDate
    return when {
        end != null -> "${date(phase.startDate)} – ${date(end)}"
        LocalDate.parse(phase.startDate) > today -> stringResource(R.string.standing_from, date(phase.startDate))
        else -> stringResource(R.string.standing_since, date(phase.startDate))
    }
}

/** Where the medication stands, in one line. */
@Composable
private fun status(medication: RegularMedication): String {
    val phase = medication.phase
    return when (medication.state) {
        MedicationState.Running ->
            listOfNotNull(stringResource(R.string.standing_since, date(phase.startDate)), phase.endDate?.let { stringResource(R.string.standing_until, date(it)) }).joinToString(" · ")
        MedicationState.Paused ->
            medication.planned.firstOrNull()?.let { stringResource(R.string.standing_resumes, date(it.startDate)) } ?: stringResource(R.string.standing_off_open)
        MedicationState.Planned -> stringResource(R.string.standing_starts, date(phase.startDate))
        MedicationState.Ended -> phase.endDate?.let { stringResource(R.string.standing_until, date(it)) }.orEmpty()
    }
}

@Composable
private fun MedicationCard(medication: RegularMedication, data: StandingData, actions: StandingActions) {
    val id = medication.medicationId
    McasCard(onClick = { actions.open(id) }) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Name(medication, data)
                Text(standingTexts().plan(medication.phase, data.unit(id)), style = MaterialTheme.typography.bodyMedium)
                Tried(medication, data)
                Hint(status(medication))
            }
            if (medication.state != MedicationState.Planned) {
                // As in Android's settings: what is left of the line opens the page, the switch stands for itself.
                VerticalDivider(Modifier.height(32.dp))
                TakenSwitch(medication, data, actions)
            }
        }
        Later(medication, data)
        Counting(medication)
        SwitchNotice(data.switches[id]) { actions.sendAgain(id) }
    }
}

@Composable
private fun TriedUnknown() = Notice(stringResource(R.string.trial_tried_unknown), Tone.Yellow, TablerIcons.AlertTriangle)

/** What is taken instead, as long as a trial lasts. */
@Composable
private fun Tried(medication: RegularMedication, data: StandingData) {
    val trial = data.tried.firstOrNull { it.medicationDefId == medication.medicationId } ?: return
    Text(trialTexts().now(trial, data.unit(medication.medicationId), data.today), style = MaterialTheme.typography.bodyMedium, color = McasTheme.tone(Tone.Teal).text, fontWeight = FontWeight.SemiBold)
}

/** A medication that is new and only tried. */
@Composable
private fun TriedCard(trial: TrialDto, data: StandingData, actions: StandingActions) {
    val id = trial.medicationDefId ?: return
    McasCard(onClick = { actions.openTrial(trial.id) }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(data.name(id), style = MaterialTheme.typography.titleMedium.wholeWords())
                Text(trialTexts().now(trial, data.unit(id), data.today), style = MaterialTheme.typography.bodyMedium, color = McasTheme.tone(Tone.Teal).text, fontWeight = FontWeight.SemiBold)
            }
            Icon(TablerIcons.ChevronRight, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The name, and in words what the switch shows. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Name(medication: RegularMedication, data: StandingData) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        Text(data.name(medication.medicationId), style = MaterialTheme.typography.titleMedium.wholeWords())
        when (medication.state) {
            MedicationState.Paused -> StatusBadge(stringResource(R.string.standing_off), Tone.Orange)
            MedicationState.Planned -> StatusBadge(stringResource(R.string.standing_planned), Tone.Gray, style = BadgeStyle.Outline)
            else -> Unit
        }
    }
}

@Composable
private fun TakenSwitch(medication: RegularMedication, data: StandingData, actions: StandingActions) {
    val switch = data.switches[medication.medicationId]
    val label = stringResource(R.string.standing_switch, data.name(medication.medicationId))
    Switch(
        checked = medication.state == MedicationState.Running,
        onCheckedChange = { on -> actions.toggle(medication, on) },
        enabled = switch?.saving != true && switch?.unknown != true,
        modifier = Modifier.semantics { contentDescription = label },
    )
}

/** What comes after this; what goes on the way it was is in the status already. */
@Composable
private fun Later(medication: RegularMedication, data: StandingData) {
    val texts = standingTexts()
    val unit = data.unit(medication.medicationId)
    val told = medication.state == MedicationState.Planned || medication.state == MedicationState.Paused && medication.planned.firstOrNull()?.let { samePlan(it, medication.phase) } == true
    for (phase in if (told) medication.planned.drop(1) else medication.planned) {
        val end = phase.endDate
        val plan = texts.plan(phase, unit)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(TablerIcons.ChevronRight, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                if (end == null) stringResource(R.string.standing_next, date(phase.startDate), plan) else stringResource(R.string.standing_next_until, date(phase.startDate), date(end), plan),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun Counting(medication: RegularMedication) {
    if (medication.state != MedicationState.Running && medication.state != MedicationState.Planned) return
    Hint(stringResource(if (medication.phase.countsFrom != 0L) R.string.standing_counts else R.string.standing_only_entries))
}

/** The switch was not saved, or nobody knows. */
@Composable
private fun SwitchNotice(state: SwitchState?, sendAgain: () -> Unit) {
    if (state == null || state.saving) return
    if (state.unknown) {
        Notice(stringResource(R.string.save_unknown_title), Tone.Yellow, TablerIcons.AlertCircle, text = stringResource(R.string.save_unknown_text))
        OutlineButton(stringResource(R.string.action_send_again), sendAgain, icon = TablerIcons.Refresh)
    } else {
        state.problem?.let { problemText(it, LocalResources.current, writing = true) }?.let { Notice(it.title, Tone.Red, TablerIcons.AlertCircle, text = it.text) }
    }
}

/** What the paired server found in earlier intakes (client mode); nothing is set up by itself. */
@Composable
private fun Suggestions(data: StandingData, actions: StandingActions) {
    val texts = standingTexts()
    McasCard {
        CardTitle(stringResource(R.string.standing_suggestions))
        Hint(stringResource(R.string.standing_suggestions_hint))
        for (suggestion in data.suggestions) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(data.name(suggestion.medicationDefId), style = MaterialTheme.typography.titleSmall.wholeWords())
                Hint(texts.plan(suggestion.dose, suggestion.times, suggestion.timesPerDay, 1, data.unit(suggestion.medicationDefId)))
                Hint("${date(suggestion.startDate)} – ${suggestion.endDate?.let { date(it) } ?: stringResource(R.string.label_today)}")
            }
            TonalButton(stringResource(R.string.standing_adopt), { actions.adopt(suggestion) }, icon = TablerIcons.Plus)
        }
    }
}

/** One medication: what is taken now, everything that can be done with it, and all its phases. */
@Composable
fun StandingItemScreen(
    data: StandingData,
    medicationId: String,
    modifier: Modifier = Modifier,
    scroll: ScrollState = rememberScrollState(),
    actions: StandingActions = StandingActions(),
) {
    val medication = data.medications.firstOrNull { it.medicationId == medicationId }
    Page(data.name(medicationId), data, modifier, scroll, actions) {
        if (medication == null) {
            Notice(stringResource(R.string.standing_gone), Tone.Yellow, TablerIcons.InfoCircle)
            return@Page
        }
        if (data.triedUnknown) TriedUnknown()
        val state = medication.state
        val phase = medication.phase
        val switch = data.switches[medicationId]
        McasCard {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(standingTexts().plan(phase, data.unit(medicationId)), style = MaterialTheme.typography.titleMedium)
                    Tried(medication, data)
                    Hint(status(medication))
                }
                if (state == MedicationState.Running || state == MedicationState.Paused) TakenSwitch(medication, data, actions)
            }
            data.tried.firstOrNull { it.medicationDefId == medicationId }?.let { trial ->
                TonalButton(stringResource(R.string.trial_open), { actions.openTrial(trial.id) }, icon = TablerIcons.Flask2)
            }
            Later(medication, data)
            Counting(medication)
            if (state == MedicationState.Running && phase.countsFrom == 0L) TonalButton(stringResource(R.string.standing_count_now), { actions.edit(phase, true) })
            SwitchNotice(switch) { actions.sendAgain(medicationId) }
        }
        val free = switch?.saving != true && switch?.unknown != true
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            if (state == MedicationState.Planned || state == MedicationState.Ended) {
                PrimaryButton(
                    stringResource(if (state == MedicationState.Planned) R.string.standing_start_now else R.string.standing_take_again),
                    { actions.switch(medicationId, true) }, Modifier.fillMaxWidth(), icon = TablerIcons.Check, enabled = free,
                )
            }
            if (state == MedicationState.Running) TonalButton(stringResource(R.string.standing_change), { actions.change(phase) }, Modifier.fillMaxWidth(), icon = TablerIcons.ArrowsExchange)
            if (state == MedicationState.Running || state == MedicationState.Paused) {
                val pause = if (state == MedicationState.Running) R.string.standing_pause else R.string.standing_change_resume
                OutlineButton(stringResource(pause), { actions.pause(medicationId, false) }, Modifier.fillMaxWidth(), icon = TablerIcons.CalendarPause)
                OutlineButton(stringResource(R.string.standing_end_medication), { actions.end(medicationId) }, Modifier.fillMaxWidth(), icon = TablerIcons.PlayerStop)
            }
            Hint(stringResource(R.string.standing_discuss))
        }
        McasCard {
            CardTitle(stringResource(R.string.standing_history))
            Hint(stringResource(R.string.standing_history_hint))
            for (item in medication.phases.asReversed()) {
                val current = item.isRunning(data.today)
                PhaseRow(standingTexts().plan(item, data.unit(medicationId)), listOfNotNull(period(item, data.today), item.comment).joinToString(" · "), current) { actions.edit(item, false) }
            }
        }
    }
}

/** A line that opens something: what, and below when. */
@Composable
private fun PhaseRow(title: String, text: String, current: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge.wholeWords())
            Hint(text)
        }
        if (current) StatusBadge(stringResource(R.string.standing_running), Tone.Teal)
        Icon(TablerIcons.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
    }
}
