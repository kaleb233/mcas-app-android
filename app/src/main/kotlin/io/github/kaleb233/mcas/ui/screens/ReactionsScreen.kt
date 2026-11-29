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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mcas.core.Rules
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.designsystem.component.BadgeStyle
import io.github.kaleb233.mcas.designsystem.component.ChipGroup
import io.github.kaleb233.mcas.designsystem.component.DoctorBadge
import io.github.kaleb233.mcas.designsystem.component.EmptyState
import io.github.kaleb233.mcas.designsystem.component.McasCard
import io.github.kaleb233.mcas.designsystem.component.McasTopBar
import io.github.kaleb233.mcas.designsystem.component.SeverityChip
import io.github.kaleb233.mcas.designsystem.component.StatusBadge
import io.github.kaleb233.mcas.designsystem.component.ToneIcon
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.DomainTones
import io.github.kaleb233.mcas.designsystem.theme.Spacing
import io.github.kaleb233.mcas.ui.ReactionItem
import io.github.kaleb233.mcas.ui.currentLocale
import io.github.kaleb233.mcas.ui.formatDateShort
import io.github.kaleb233.mcas.ui.formatTime
import io.github.kaleb233.mcas.ui.gradeLabel
import io.github.kaleb233.mcas.ui.organLabel
import io.github.kaleb233.mcas.ui.severityLabel

/** Reactions, newest first, each with grade, organ systems, symptoms, medication and the suspects marked by the person. */
@Composable
fun ReactionsScreen(items: List<ReactionItem>, modifier: Modifier = Modifier, scroll: ScrollState = rememberScrollState()) {
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        McasTopBar(stringResource(R.string.nav_reactions), subtitle = stringResource(R.string.reactions_subtitle), actions = {
            IconButton({}) { Icon(TablerIcons.Plus, stringResource(R.string.reaction_new)) }
        })
        Column(
            Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = Spacing.md, vertical = Spacing.xs),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            if (items.isEmpty()) McasCard { EmptyState(TablerIcons.AlertTriangle, stringResource(R.string.reactions_empty)) }
            for (item in items) ReactionCard(item)
        }
    }
}

@Composable
private fun ReactionCard(item: ReactionItem) {
    val locale = currentLocale
    val tone = DomainTones.grade(item.grade)
    val time = if (item.end == null) {
        "${formatTime(item.start)} · ${stringResource(R.string.reaction_ongoing)}"
    } else {
        "${formatTime(item.start)}–${formatTime(item.end)}"
    }
    McasCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            ToneIcon(TablerIcons.AlertTriangle, tone, size = 36.dp)
            Column(Modifier.weight(1f)) {
                Text(formatDateShort(item.date, locale), style = MaterialTheme.typography.titleSmall)
                Text(time, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        ChipGroup {
            StatusBadge(stringResource(gradeLabel(item.grade)), tone, style = if (item.grade >= 3) BadgeStyle.Filled else BadgeStyle.Light)
            for (organ in item.organs) StatusBadge(stringResource(organLabel(organ)), DomainTones.organ(organ))
        }
        if (item.symptoms.isNotEmpty()) {
            val severities = (1..3).map { stringResource(severityLabel(it)) }
            ChipGroup {
                for ((name, organ, severity) in item.symptoms) {
                    SeverityChip(name, severity, DomainTones.organ(organ), onClick = null, severityLabel = { severities.getOrNull(it - 1) }, compact = true)
                }
            }
        }
        if (item.medications.isNotEmpty()) Detail(TablerIcons.Pill, stringResource(R.string.reaction_meds), item.medications.joinToString(", "))
        if (item.suspects.isNotEmpty()) Detail(TablerIcons.Search, stringResource(R.string.reaction_suspects), item.suspects.joinToString(", "))
        // ADR 0008: grade 3 and up, or airway/circulation involved – whatever else was chosen.
        if (item.grade >= 3 || item.organs.any { it in Rules.CRITICAL_ORGANS }) DoctorBadge(stringResource(R.string.reaction_doctor))
    }
}

@Composable
private fun Detail(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, text: String) {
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
