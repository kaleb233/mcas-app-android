package io.github.kaleb233.mcas.ui.screens

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.designsystem.component.CardTitle
import io.github.kaleb233.mcas.designsystem.component.ChipGroup
import io.github.kaleb233.mcas.designsystem.component.ChoiceChip
import io.github.kaleb233.mcas.designsystem.component.ConnectionBanner
import io.github.kaleb233.mcas.designsystem.component.DoctorBadge
import io.github.kaleb233.mcas.designsystem.component.McasCard
import io.github.kaleb233.mcas.designsystem.component.McasTopBar
import io.github.kaleb233.mcas.designsystem.component.Notice
import io.github.kaleb233.mcas.designsystem.component.PrimaryButton
import io.github.kaleb233.mcas.designsystem.component.SegmentedPicker
import io.github.kaleb233.mcas.designsystem.component.SectionLabel
import io.github.kaleb233.mcas.designsystem.component.ToneIcon
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.DomainTones
import io.github.kaleb233.mcas.designsystem.theme.Spacing
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.ui.currentLocale
import io.github.kaleb233.mcas.ui.formatDayHeader
import io.github.kaleb233.mcas.ui.problemText
import io.github.kaleb233.mcas.ui.reactions.HOURS
import io.github.kaleb233.mcas.ui.reactions.HistoryEntry
import io.github.kaleb233.mcas.ui.reactions.ReactionData
import io.github.kaleb233.mcas.ui.reactions.hoursText
import io.github.kaleb233.mcas.ui.reactions.Suspects
import io.github.kaleb233.mcas.ui.reactions.reactionHistory
import io.github.kaleb233.mcas.ui.standing.standingTexts
import io.github.kaleb233.mcas.ui.reactions.reactionOverview
import io.github.kaleb233.mcas.ui.timeText
import io.github.kaleb233.mcas.ui.trials.trialTexts
import java.time.ZoneId

data class ReactionActions(
    val back: () -> Unit = {},
    val edit: () -> Unit = {},
    val setHours: (Int) -> Unit = {},
    val toggleFood: (String) -> Unit = {},
    val toggleTag: (String) -> Unit = {},
    val sendAgain: () -> Unit = {},
    val retry: () -> Unit = {},
)

/**
 * One reaction: what it was, what to do (doctor, emergency labs, 112) and what happened in the hours before – where
 * the person marks foods and tags as suspects (web: Reaktionen, Vorgeschichte).
 */
@Composable
fun ReactionScreen(
    data: ReactionData,
    modifier: Modifier = Modifier,
    scroll: ScrollState = rememberScrollState(),
    zone: ZoneId = ZoneId.systemDefault(),
    actions: ReactionActions = ReactionActions(),
) {
    val res = LocalResources.current
    val locale = currentLocale
    val summary = data.summary
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        McasTopBar(
            stringResource(R.string.kind_reaction),
            subtitle = summary?.let { formatDayHeader(data.date, data.today, locale) },
            onBack = actions.back,
            backLabel = stringResource(R.string.action_back),
            actions = { if (summary != null) IconButton(actions.edit) { Icon(TablerIcons.Pencil, stringResource(R.string.reaction_edit)) } },
        )
        when {
            !data.online -> ConnectionBanner(stringResource(R.string.offline_banner), action = stringResource(R.string.action_retry), onAction = actions.retry)
            data.problem != null && summary != null ->
                ConnectionBanner(problemText(data.problem, res).title, action = stringResource(R.string.action_retry), onAction = actions.retry)
        }
        Column(
            Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = Spacing.md, vertical = Spacing.xs),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            if (summary == null) {
                if (data.problem != null) {
                    val text = problemText(data.problem, res, offline = !data.online)
                    Notice(text.title, Tone.Red, TablerIcons.AlertCircle, text = text.text)
                } else {
                    Text(stringResource(R.string.label_loading), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                return@Column
            }
            val overview = reactionOverview(summary, data.catalog, zone, res, locale, data.timeline, data.pending)
            McasCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    ToneIcon(TablerIcons.AlertTriangle, DomainTones.grade(overview.grade), size = 36.dp)
                    Text(reactionTime(overview), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                }
                ReactionBadges(overview)
                ReactionSymptoms(overview)
                if (overview.medications.isNotEmpty()) ReactionDetail(TablerIcons.Pill, stringResource(R.string.reaction_meds), overview.medications.joinToString(", "))
                overview.comment?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                if (overview.doctor) DoctorBadge(stringResource(R.string.reaction_doctor))
            }
            if (overview.grade >= 4) {
                Notice(stringResource(R.string.reaction_emergency_title), Tone.Red, TablerIcons.Phone, text = stringResource(R.string.reaction_emergency_text), filled = true)
            }
            if (overview.grade >= 3) {
                Notice(
                    stringResource(R.string.reaction_lab_title), Tone.Red, TablerIcons.FirstAidKit,
                    lines = listOf(
                        stringResource(R.string.reaction_lab_1), stringResource(R.string.reaction_lab_2),
                        stringResource(R.string.reaction_lab_3), stringResource(R.string.reaction_lab_4),
                    ),
                )
            }
            SaveState(data, actions)
            History(data, zone, actions)
        }
    }
}

/** A suspect change without an answer, or one that was refused. */
@Composable
private fun SaveState(data: ReactionData, actions: ReactionActions) {
    val res = LocalResources.current
    if (data.unknown) {
        Notice(stringResource(R.string.save_unknown_title), Tone.Yellow, TablerIcons.AlertCircle, text = stringResource(R.string.save_unknown_text))
        PrimaryButton(
            stringResource(if (data.saving) R.string.action_saving else R.string.action_send_again), actions.sendAgain,
            enabled = !data.saving,
        )
    } else {
        data.saveProblem?.let { problem ->
            val text = problemText(problem, res, writing = true)
            Notice(text.title, Tone.Red, TablerIcons.AlertCircle, text = text.text)
        }
    }
}

@Composable
private fun History(data: ReactionData, zone: ZoneId, actions: ReactionActions) {
    val res = LocalResources.current
    val locale = currentLocale
    val episode = data.summary?.episode ?: return
    McasCard {
        CardTitle(stringResource(R.string.reaction_history))
        SegmentedPicker(HOURS.map { it to stringResource(R.string.reaction_hours, it) }, data.hours, actions.setHours)
        Text(
            stringResource(R.string.reaction_history_range, data.hours) + " · " + stringResource(R.string.reaction_suspects_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val timeline = data.timeline
        if (timeline == null) {
            Text(stringResource(R.string.label_loading), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@McasCard
        }
        if (timeline.standing.isNotEmpty()) Constant(stringResource(R.string.standing_title), standingTexts().summary(timeline.standing, data.catalog))
        trialTexts().summary(timeline.trials, data.catalog)?.let { Constant(stringResource(R.string.trial_during), it) }
        val entries = reactionHistory(timeline, data.catalog, episode.startTime, zone, res, locale)
        if (entries.isEmpty()) {
            Text(stringResource(R.string.reaction_history_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@McasCard
        }
        val suspects = data.suspects ?: Suspects(emptyList(), emptyList())
        var lastDate: java.time.LocalDate? = null
        for (entry in entries) {
            val date = entry.at.toLocalDate()
            if (date != lastDate) {
                SectionLabel(formatDayHeader(date, data.today, locale), Modifier.padding(top = Spacing.xs))
                lastDate = date
            }
            HistoryRow(entry, suspects, !data.locked, actions)
        }
    }
}

/** What went on all the time and has no line of its own: the regular medication, a trial. */
@Composable
private fun Constant(title: String, text: String) = Text(
    buildAnnotatedString {
        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(title) }
        append(": ")
        append(text)
    },
    style = MaterialTheme.typography.bodySmall,
)

/**
 * One line of the history: the kind's icon, then time and "x h before" above what happened – the content keeps the
 * card's width, so foods with their flags and very large fonts fit without breaking words.
 */
@Composable
private fun HistoryRow(entry: HistoryEntry, suspects: Suspects, enabled: Boolean, actions: ReactionActions) {
    val locale = currentLocale
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.Top) {
        ToneIcon(entry.kind.icon, entry.tone, size = 28.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val before = if (entry.beforeMs <= 0) {
                stringResource(R.string.reaction_during)
            } else {
                stringResource(R.string.reaction_hours_before, hoursText(entry.beforeMs, locale))
            }
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)) { append(timeText(entry.at.toLocalTime())) }
                    append(" · ")
                    append(before)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            entry.text?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            if (entry.chips.isNotEmpty()) {
                ChipGroup {
                    for (chip in entry.chips) {
                        val selected = if (chip.isFood) chip.id in suspects.foods else chip.id in suspects.tags
                        ChoiceChip(
                            (listOf(chip.name) + chip.flags).joinToString(" · "),
                            selected,
                            { if (enabled) (if (chip.isFood) actions.toggleFood else actions.toggleTag)(chip.id) },
                            tone = if (chip.isFood) Tone.Orange else Tone.Teal,
                        )
                    }
                }
            }
            entry.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}
