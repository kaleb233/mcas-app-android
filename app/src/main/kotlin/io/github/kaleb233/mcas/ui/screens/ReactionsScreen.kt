package io.github.kaleb233.mcas.ui.screens

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mcas.core.api.EpisodeSummaryDto
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.designsystem.component.BadgeStyle
import io.github.kaleb233.mcas.designsystem.component.ChipGroup
import io.github.kaleb233.mcas.designsystem.component.ConnectionBanner
import io.github.kaleb233.mcas.designsystem.component.DoctorBadge
import io.github.kaleb233.mcas.designsystem.component.EmptyState
import io.github.kaleb233.mcas.designsystem.component.McasCard
import io.github.kaleb233.mcas.designsystem.component.McasTopBar
import io.github.kaleb233.mcas.designsystem.component.Notice
import io.github.kaleb233.mcas.designsystem.component.SegmentedPicker
import io.github.kaleb233.mcas.designsystem.component.SeverityChip
import io.github.kaleb233.mcas.designsystem.component.StatusBadge
import io.github.kaleb233.mcas.designsystem.component.ToneIcon
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.DomainTones
import io.github.kaleb233.mcas.designsystem.theme.Spacing
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.ui.currentLocale
import io.github.kaleb233.mcas.ui.formatDateShort
import io.github.kaleb233.mcas.ui.gradeLabel
import io.github.kaleb233.mcas.ui.organLabel
import io.github.kaleb233.mcas.ui.problemText
import io.github.kaleb233.mcas.ui.reactions.ReactionOverview
import io.github.kaleb233.mcas.ui.reactions.ReactionRange
import io.github.kaleb233.mcas.ui.reactions.ReactionsData
import io.github.kaleb233.mcas.ui.reactions.reactionOverview
import io.github.kaleb233.mcas.ui.severityLabel
import io.github.kaleb233.mcas.ui.timeText
import java.time.ZoneId

data class ReactionsActions(
    val setRange: (ReactionRange) -> Unit = {},
    val open: (EpisodeSummaryDto) -> Unit = {},
    val add: () -> Unit = {},
    val retry: () -> Unit = {},
)

/** Reactions, newest first, each with grade, organ systems, symptoms and the suspects marked by the person. */
@Composable
fun ReactionsScreen(
    data: ReactionsData,
    modifier: Modifier = Modifier,
    scroll: ScrollState = rememberScrollState(),
    zone: ZoneId = ZoneId.systemDefault(),
    actions: ReactionsActions = ReactionsActions(),
) {
    val res = LocalResources.current
    val locale = currentLocale
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        McasTopBar(stringResource(R.string.nav_reactions), subtitle = stringResource(R.string.reactions_subtitle), actions = {
            IconButton(actions.add) { Icon(TablerIcons.Plus, stringResource(R.string.reaction_new)) }
        })
        when {
            !data.online -> ConnectionBanner(stringResource(R.string.offline_banner), action = stringResource(R.string.action_retry), onAction = actions.retry)
            data.problem != null && data.items != null ->
                ConnectionBanner(problemText(data.problem, res).title, action = stringResource(R.string.action_retry), onAction = actions.retry)
        }
        Column(
            Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = Spacing.md, vertical = Spacing.xs),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            SegmentedPicker(
                listOf(
                    ReactionRange.Days90 to stringResource(R.string.reactions_range_90),
                    ReactionRange.Year to stringResource(R.string.reactions_range_year),
                    ReactionRange.All to stringResource(R.string.reactions_range_all),
                ),
                data.range,
                actions.setRange,
            )
            val items = data.items
            when {
                items == null && data.problem != null -> {
                    val text = problemText(data.problem, res, offline = !data.online)
                    Notice(text.title, Tone.Red, TablerIcons.AlertCircle, text = text.text)
                }
                items == null -> Text(stringResource(R.string.label_loading), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                items.isEmpty() -> McasCard { EmptyState(TablerIcons.AlertTriangle, stringResource(R.string.reactions_empty)) }
                else -> for (item in items) {
                    ReactionCard(reactionOverview(item, data.catalog, zone, res, locale), onClick = { actions.open(item) })
                }
            }
        }
    }
}

/** The time of a reaction: "14:30–16:00", "14:30 · ongoing", or with the end's day when it ended on another one. */
@Composable
fun reactionTime(overview: ReactionOverview): String {
    val start = timeText(overview.start.toLocalTime())
    val end = overview.end ?: return "$start · ${stringResource(R.string.reaction_ongoing)}"
    return if (end.toLocalDate() == overview.start.toLocalDate()) {
        "$start–${timeText(end.toLocalTime())}"
    } else {
        "$start – ${formatDateShort(end.toLocalDate(), currentLocale)}, ${timeText(end.toLocalTime())}"
    }
}

/** A reaction in the list: day and time, grade, organ systems, symptoms, suspects and the doctor hint. */
@Composable
fun ReactionCard(overview: ReactionOverview, onClick: (() -> Unit)? = null) {
    val tone = DomainTones.grade(overview.grade)
    McasCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            ToneIcon(TablerIcons.AlertTriangle, tone, size = 36.dp)
            Column(Modifier.weight(1f)) {
                Text(formatDateShort(overview.start.toLocalDate(), currentLocale), style = MaterialTheme.typography.titleSmall)
                Text(reactionTime(overview), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        ReactionBadges(overview)
        ReactionSymptoms(overview)
        if (overview.medications.isNotEmpty()) ReactionDetail(TablerIcons.Pill, stringResource(R.string.reaction_meds), overview.medications.joinToString(", "))
        if (overview.suspects.isNotEmpty()) ReactionDetail(TablerIcons.Search, stringResource(R.string.reaction_suspects), overview.suspects.joinToString(", "))
        // ADR 0008: grade 3 and up, or airway/circulation involved – whatever else was chosen.
        if (overview.doctor) DoctorBadge(stringResource(R.string.reaction_doctor))
    }
}

@Composable
fun ReactionBadges(overview: ReactionOverview) {
    val tone = DomainTones.grade(overview.grade)
    ChipGroup {
        StatusBadge(stringResource(gradeLabel(overview.grade)), tone, style = if (overview.grade >= 3) BadgeStyle.Filled else BadgeStyle.Light)
        for (organ in overview.organs) StatusBadge(stringResource(organLabel(organ)), DomainTones.organ(organ))
    }
}

/** Symptoms with their severity where it is known (in the list only their kind). */
@Composable
fun ReactionSymptoms(overview: ReactionOverview) {
    if (overview.symptoms.isEmpty()) return
    val severities = (1..3).map { stringResource(severityLabel(it)) }
    ChipGroup {
        for (symptom in overview.symptoms) {
            SeverityChip(
                symptom.name, symptom.severity ?: 0, DomainTones.organ(symptom.organ), onClick = null,
                severityLabel = { level -> if (symptom.severity == null) null else severities.getOrNull(level - 1) },
                compact = true,
            )
        }
    }
}

@Composable
fun ReactionDetail(icon: ImageVector, label: String, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp).padding(top = 2.dp))
        Text(
            "$label: $text",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.Normal,
        )
    }
}
