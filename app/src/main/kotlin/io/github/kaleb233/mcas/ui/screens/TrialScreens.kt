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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mcas.core.Rules
import com.mcas.core.analysis.TrialOutcome
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.TrialDto
import com.mcas.core.api.TrialGroupDto
import com.mcas.core.api.TrialPartDto
import com.mcas.core.api.TrialReportDto
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.designsystem.component.CardTitle
import io.github.kaleb233.mcas.designsystem.component.ChipGroup
import io.github.kaleb233.mcas.designsystem.component.ChoiceChip
import io.github.kaleb233.mcas.designsystem.component.ConfirmDeleteButton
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
import io.github.kaleb233.mcas.designsystem.component.ToneIcon
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.DomainTones
import io.github.kaleb233.mcas.designsystem.theme.McasTheme
import io.github.kaleb233.mcas.designsystem.theme.Spacing
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.designsystem.theme.wholeWords
import io.github.kaleb233.mcas.ui.components.Hint
import io.github.kaleb233.mcas.ui.problemText
import io.github.kaleb233.mcas.ui.toleranceLabel
import io.github.kaleb233.mcas.ui.trials.DayStrips
import io.github.kaleb233.mcas.ui.trials.HeldBadge
import io.github.kaleb233.mcas.ui.trials.SafetyStage
import io.github.kaleb233.mcas.ui.trials.TrialData
import io.github.kaleb233.mcas.ui.trials.TrialDayButtons
import io.github.kaleb233.mcas.ui.trials.TrialKind
import io.github.kaleb233.mcas.ui.trials.TrialNumbers
import io.github.kaleb233.mcas.ui.trials.TrialSafety
import io.github.kaleb233.mcas.ui.trials.TrialState
import io.github.kaleb233.mcas.ui.trials.TrialStateBadge
import io.github.kaleb233.mcas.ui.trials.TrialsData
import io.github.kaleb233.mcas.ui.trials.VerdictBadge
import io.github.kaleb233.mcas.ui.trials.current
import io.github.kaleb233.mcas.ui.trials.over
import io.github.kaleb233.mcas.ui.trials.stage
import io.github.kaleb233.mcas.ui.trials.told
import io.github.kaleb233.mcas.ui.trials.trialTexts
import io.github.kaleb233.mcas.ui.trials.unconfirmed
import io.github.kaleb233.mcas.ui.trials.verdictLabel
import io.github.kaleb233.mcas.ui.trials.verdictTone
import io.github.kaleb233.mcas.ui.trials.what
import java.time.LocalDate

data class TrialsActions(
    val back: () -> Unit = {},
    val start: () -> Unit = {},
    val open: (trialId: String) -> Unit = {},
    val retry: () -> Unit = {},
)

data class TrialActions(
    val back: () -> Unit = {},
    /** The person did without on a day, or not after all. */
    val setDay: (TrialDto, LocalDate, done: Boolean) -> Unit = { _, _, _ -> },
    val end: (TrialDto) -> Unit = {},
    /** Calls off a trial that has not begun, or does not. */
    val drop: (TrialDto) -> Unit = {},
    val setVerdict: (TrialDto, String?) -> Unit = { _, _ -> },
    /** Takes the verdict over into the catalogue. */
    val apply: (TrialDto) -> Unit = {},
    val again: (TrialDto) -> Unit = {},
    val edit: (TrialDto) -> Unit = {},
    val retry: () -> Unit = {},
)

/** The frame of both pages: title, connection, and what is there as soon as it was loaded. */
@Composable
private fun Page(
    title: String,
    loaded: Boolean,
    problem: Problem?,
    online: Boolean,
    modifier: Modifier,
    scroll: ScrollState,
    back: () -> Unit,
    retry: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val res = LocalResources.current
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        McasTopBar(title, onBack = back, backLabel = stringResource(R.string.action_back))
        when {
            !online -> ConnectionBanner(stringResource(R.string.offline_banner), action = stringResource(R.string.action_retry), onAction = retry)
            problem != null && loaded -> ConnectionBanner(problemText(problem, res).title, action = stringResource(R.string.action_retry), onAction = retry)
        }
        Column(
            Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = Spacing.md, vertical = Spacing.xs),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            when {
                loaded -> content()
                problem != null -> {
                    problemText(problem, res, offline = !online).let { Notice(it.title, Tone.Red, TablerIcons.AlertCircle, text = it.text) }
                    if (online) OutlineButton(stringResource(R.string.action_retry), retry, icon = TablerIcons.Refresh)
                }
                else -> Hint(stringResource(R.string.label_loading))
            }
        }
    }
}

// ---- All trials ------------------------------------------------------------------------------

/** What is being tried, what waits for days to compare with, and what came of the rest: what works, what does not. */
@Composable
fun TrialsScreen(data: TrialsData, modifier: Modifier = Modifier, scroll: ScrollState = rememberScrollState(), actions: TrialsActions = TrialsActions()) {
    Page(stringResource(R.string.trials_title), data.groups != null, data.problem, data.online, modifier, scroll, actions.back, actions.retry) {
        val groups = data.groups.orEmpty()
        PrimaryButton(stringResource(R.string.trials_start), actions.start, Modifier.fillMaxWidth(), icon = TablerIcons.Plus)
        if (groups.isEmpty()) {
            EmptyState(TablerIcons.Flask2, stringResource(R.string.trials_empty) + " " + stringResource(R.string.trials_intro))
            return@Page
        }
        val bySection = groups.groupBy { TrialState.of(it).section }
        // One that does not begin waits for the person, whatever else goes on with the same thing.
        val held = groups.flatMap { group -> group.trials.filter { it.held && it.id != group.trialId } }
        for (section in TrialState.entries.map { it.section }.distinct()) {
            val here = bySection[section].orEmpty()
            val waiting = if (section == TrialState.Held.section) held else emptyList()
            if (here.isEmpty() && waiting.isEmpty()) continue
            McasCard {
                SectionLabel(stringResource(section))
                for (group in here) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    TrialRow(group.current, trialTexts().line(group), group.unconfirmed || group.current.held, data.catalog, { TrialStateBadge(group) }) { actions.open(group.trialId) }
                }
                for (trial in waiting) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    TrialRow(trial, trialTexts().ahead(trial), true, data.catalog, { HeldBadge() }) { actions.open(trial.id) }
                }
            }
        }
    }
}

@Composable
private fun TrialRow(trial: TrialDto, line: String, critical: Boolean, catalog: CatalogDto?, badge: @Composable () -> Unit, onClick: () -> Unit) {
    val kind = trial.what
    // Beside a large font there is no room for the badge.
    val beside = LocalDensity.current.fontScale < 1.25f
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        ToneIcon(kind.icon, kind.tone, size = 40.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(trialTexts().name(trial, catalog), style = MaterialTheme.typography.bodyLarge.wholeWords())
            Hint(line)
            if (critical) Text(stringResource(R.string.trial_short_critical), style = MaterialTheme.typography.bodySmall, color = McasTheme.tone(Tone.Red).text)
            if (!beside) badge()
        }
        if (beside) badge()
    }
}

// ---- One of them -----------------------------------------------------------------------------

/**
 * One thing that was tried: the days of the trial that matters now beside those around it, what all trials of it say
 * together, the person's verdict, and the other trials.
 */
@Composable
fun TrialScreen(data: TrialData, modifier: Modifier = Modifier, scroll: ScrollState = rememberScrollState(), actions: TrialActions = TrialActions()) {
    val report = data.report
    val title = report?.group?.current?.let { trialTexts().name(it, data.catalog) } ?: stringResource(R.string.trials_title)
    Page(title, report != null, data.problem, data.online, modifier, scroll, actions.back, actions.retry) {
        val group = report?.group ?: return@Page
        val state = TrialState.of(group)
        val trial = group.current
        TrialSafety(group.safety, group.stage(trial))
        // Whatever became of it, the page loads what is stored now, and a tap can be repeated.
        data.refused?.let { problemText(it, LocalResources.current) }?.let { Notice(it.title, Tone.Red, TablerIcons.AlertCircle, text = it.text) }
        TrialCard(report, trial, data.catalog, actions)
        when (state) {
            TrialState.Running -> {
                val done = report.parts.firstOrNull { it.trialId == trial.id }?.days?.firstOrNull { it.date == data.today.toString() }?.part == "TRIAL"
                TrialDayButtons(trial, data.today, data.today, done, !data.saving, { actions.setDay(trial, data.today, it) }, { actions.end(trial) })
            }
            TrialState.Planned, TrialState.Held -> Drop(trial, actions)
            else -> Unit
        }
        if (report.parts.isNotEmpty()) Result(group, data.today)
        Verdict(group, data, actions)
        // After a severe reaction nothing here invites to do it again; whoever does starts a trial and confirms.
        if ((state == TrialState.Waiting || state == TrialState.Over) && !group.safety.required) {
            OutlineButton(stringResource(R.string.trial_again), { actions.again(trial) }, Modifier.fillMaxWidth(), icon = TablerIcons.Repeat)
        }
        for (other in group.trials) if (other.id != trial.id) TrialCard(report, other, data.catalog, actions, droppable = true)
    }
}

/** One trial: its facts, its days, the numbers, and what else changed in that time. [droppable]: one that is still to come can be called off here. */
@Composable
private fun TrialCard(report: TrialReportDto, trial: TrialDto, catalog: CatalogDto?, actions: TrialActions, droppable: Boolean = false) {
    val texts = trialTexts()
    val trials = report.group.trials
    val part: TrialPartDto? = report.parts.firstOrNull { it.trialId == trial.id }
    McasCard {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.trial_nth, trials.size - trials.indexOf(trial)), style = MaterialTheme.typography.titleMedium)
                Hint(texts.facts(trial))
                when {
                    trial.held -> HeldBadge()
                    part == null -> StatusBadge(stringResource(R.string.trial_state_planned), Tone.Gray)
                    trials.size > 1 -> trial.verdict?.let { VerdictBadge(it) }
                }
            }
            IconButton({ actions.edit(trial) }) { Icon(TablerIcons.Pencil, stringResource(R.string.trial_edit), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        // The page is about another one, so its own card says why it does not begin, and what happened unless that stands on top.
        if (droppable && trial.held) report.group.let { group -> TrialSafety(if (group.unconfirmed) group.safety.copy(reasons = emptyList()) else group.safety, SafetyStage.Held) }
        if (part != null) {
            for (reason in part.critical) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val red = McasTheme.tone(Tone.Red).text
                    Icon(TablerIcons.Stethoscope, null, Modifier.size(18.dp), tint = red)
                    Text(texts.reaction(reason), style = MaterialTheme.typography.bodyMedium, color = red, fontWeight = FontWeight.SemiBold)
                }
            }
            DayStrips(trial, part)
            TrialNumbers(texts.rows(part, report.group.result))
            texts.alike(trial, part)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            if (part.others.isNotEmpty()) Text(texts.others(part.others, catalog), style = MaterialTheme.typography.bodySmall)
        }
        trial.comment?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        if (droppable && part == null) Drop(trial, actions)
    }
}

/** Calls off a trial that is still to come, or does not begin. */
@Composable
private fun Drop(trial: TrialDto, actions: TrialActions) =
    ConfirmDeleteButton(stringResource(R.string.trial_drop), stringResource(R.string.trial_really_drop), { actions.drop(trial) }, icon = TablerIcons.X)

/** What all trials of the same thing say together. */
@Composable
private fun Result(group: TrialGroupDto, today: LocalDate) {
    val texts = trialTexts()
    val (tone, icon) = when (group.result.told) {
        TrialOutcome.WORSE -> Tone.Orange to TablerIcons.TrendingDown
        TrialOutcome.BETTER -> Tone.Teal to TablerIcons.TrendingUp
        TrialOutcome.NO_CLEAR_DIFFERENCE -> Tone.Gray to TablerIcons.Equal
        TrialOutcome.GAPS, TrialOutcome.TOO_FEW_DAYS, TrialOutcome.TOO_LITTLE_HISTORY -> Tone.Gray to TablerIcons.HelpCircle
        TrialOutcome.WAITING, TrialOutcome.RUNNING -> Tone.Gray to if (group.comparable) TablerIcons.Hourglass else TablerIcons.HelpCircle
    }
    Notice(texts.resultTitle(group), tone, icon, text = texts.resultText(group, today))
}

/** Only the person judges, after the last trial that is over; the catalogue changes only when they take it over. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Verdict(group: TrialGroupDto, data: TrialData, actions: TrialActions) {
    val trials = group.trials
    val over = group.over(data.today)
    val trial = over.firstOrNull() ?: return
    val food = data.catalog?.foods?.firstOrNull { it.id == trial.foodItemId }
    val tolerance = Rules.Trials.TOLERANCES[trial.verdict]
    McasCard {
        // With more than one it has to be said which is meant: the next may be going on already.
        CardTitle(if (trials.size > 1) stringResource(R.string.trial_verdict_of, trials.size - trials.indexOf(trial)) else stringResource(R.string.trial_verdict))
        ChipGroup {
            for (verdict in Rules.Trials.verdicts(trial.kind)) {
                val chosen = trial.verdict == verdict
                ChoiceChip(stringResource(verdictLabel(verdict)), chosen, { actions.setVerdict(trial, verdict.takeUnless { chosen }) }, tone = verdictTone(verdict), enabled = !data.saving)
            }
        }
        val before = over.drop(1).firstOrNull { it.verdict != null }?.takeIf { trial.verdict == null }
        Hint(
            listOfNotNull(
                before?.let { stringResource(R.string.trial_verdict_before, trials.size - trials.indexOf(it), stringResource(verdictLabel(it.verdict!!))) },
                stringResource(if (trial.what == TrialKind.Food) R.string.trial_verdict_hint_food else R.string.trial_verdict_hint),
            ).joinToString(" "),
        )
        if (food != null && tolerance != null) {
            // The badge below where a large font leaves no room beside it.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), itemVerticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.trial_in_catalog), style = MaterialTheme.typography.bodyMedium)
                StatusBadge(stringResource(toleranceLabel(food.tolerance)), DomainTones.tolerance(food.tolerance))
            }
            if (food.tolerance != tolerance) TonalButton(stringResource(R.string.trial_apply, stringResource(toleranceLabel(tolerance))), { if (!data.saving) actions.apply(trial) })
        }
    }
}
