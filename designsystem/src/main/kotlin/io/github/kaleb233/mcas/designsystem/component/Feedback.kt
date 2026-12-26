package io.github.kaleb233.mcas.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.McasTheme
import io.github.kaleb233.mcas.designsystem.theme.Radii
import io.github.kaleb233.mcas.designsystem.theme.Spacing
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.designsystem.theme.wholeWords

/**
 * A notice in the web app's alert style: tinted background, icon, title and text. [filled] is reserved for
 * emergencies (112) and recommendations to stop.
 */
@Composable
fun Notice(
    title: String,
    tone: Tone,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    text: String? = null,
    filled: Boolean = false,
    lines: List<String> = emptyList(),
) {
    val colors = McasTheme.tone(tone)
    val background = if (filled) colors.filled else colors.light
    val content = if (filled) colors.onFilled else colors.onLight
    Row(
        modifier.fillMaxWidth().background(background, RoundedCornerShape(Radii.md)).padding(Spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Icon(icon, null, tint = content, modifier = Modifier.size(20.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium.wholeWords(), fontWeight = FontWeight.Bold, color = content)
            if (text != null) Text(text, style = MaterialTheme.typography.bodySmall, color = content)
            for (line in lines) Text("• $line", style = MaterialTheme.typography.bodySmall, color = content)
        }
    }
}

/** "Discuss with a doctor" after grade ≥ 3 or airway/circulation symptoms (ADR 0008): red outline, stethoscope. */
@Composable
fun DoctorBadge(text: String, modifier: Modifier = Modifier) {
    StatusBadge(text, Tone.Red, modifier, BadgeStyle.Outline, TablerIcons.Stethoscope)
}

/** Empty state: icon, a line of text and an optional action. */
@Composable
fun EmptyState(icon: ImageVector, text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(Spacing.xl), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(32.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        action?.invoke()
    }
}

/** Shown while the server cannot be reached; forms keep their content. */
@Composable
fun ConnectionBanner(text: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    val colors = McasTheme.tone(Tone.Yellow)
    BoxWithConstraints(modifier.fillMaxWidth().background(colors.light)) {
        // The action keeps its width, but never more than 40 %: a very large font must not squeeze the message.
        val actionMax = maxWidth * 0.4f
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Spacing.md, vertical = Spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            Icon(TablerIcons.WifiOff, null, tint = colors.onLight, modifier = Modifier.size(18.dp))
            Text(text, style = MaterialTheme.typography.bodySmall, color = colors.onLight, modifier = Modifier.weight(1f))
            if (action != null) {
                Text(
                    action,
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.onLight,
                    modifier = Modifier.widthIn(max = actionMax).clickable(role = Role.Button, onClick = onAction).padding(4.dp),
                )
            }
        }
    }
}

/**
 * Tap-to-cycle symptom chip of the web app: 0 → 1 → 2 → 3 → 0; light for "mild", filled for "moderate",
 * darker filled for "severe", in the organ system's tone.
 */
@Composable
fun SeverityChip(
    label: String,
    severity: Int,
    tone: Tone,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    severityLabel: (Int) -> String? = { null },
    /** Smaller, for lists that only show the symptoms (reaction cards). */
    compact: Boolean = false,
) {
    val colors = McasTheme.tone(tone)
    val (background, content, border) = when (severity) {
        0 -> Triple(McasTheme.extra.card, MaterialTheme.colorScheme.onSurface, MaterialTheme.colorScheme.outlineVariant)
        1 -> Triple(colors.light, colors.onLight, colors.light)
        2 -> Triple(colors.filled, colors.onFilled, colors.filled)
        else -> Triple(tone.shades[if (McasTheme.extra.dark) 5 else 9], androidx.compose.ui.graphics.Color.White, tone.shades[if (McasTheme.extra.dark) 5 else 9])
    }
    val text = severityLabel(severity)?.let { "$label · $it" } ?: label
    Text(
        text,
        modifier = modifier
            .background(background, RoundedCornerShape(50))
            .border(1.dp, border, RoundedCornerShape(50))
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = if (compact) 10.dp else 12.dp, vertical = if (compact) 3.dp else 6.dp),
        style = if (compact) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
        color = content,
    )
}

/** A selectable chip (containers, foods, suspects); chosen ones carry a check mark besides the colour. */
@Composable
fun ChoiceChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, tone: Tone = Tone.Teal, enabled: Boolean = true) {
    val colors = McasTheme.tone(tone)
    val content = if (selected) colors.onLight else MaterialTheme.colorScheme.onSurface
    Row(
        modifier
            .alpha(if (enabled) 1f else 0.6f)
            .background(if (selected) colors.light else McasTheme.extra.card, RoundedCornerShape(50))
            .border(1.dp, if (selected) colors.outline else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(50))
            .toggleable(value = selected, enabled = enabled, role = Role.Checkbox, onValueChange = { onClick() })
            .padding(start = if (selected) 8.dp else 12.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (selected) Icon(TablerIcons.Check, null, tint = content, modifier = Modifier.size(16.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, color = content)
    }
}

/** A chip that does something when tapped, with [tone] once it is done; unlike [ChoiceChip] it is a button. */
@Composable
fun ActionChip(label: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier, tone: Tone? = null, enabled: Boolean = true) {
    val colors = tone?.let { McasTheme.tone(it) }
    val content = colors?.onLight ?: MaterialTheme.colorScheme.onSurface
    Row(
        modifier
            .alpha(if (enabled) 1f else 0.6f)
            .clip(RoundedCornerShape(50))
            .background(colors?.light ?: McasTheme.extra.card)
            .border(1.dp, colors?.outline ?: MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(50))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 40.dp)
            .padding(start = 10.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, null, tint = content, modifier = Modifier.size(16.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, color = content)
    }
}

@Composable
fun ChipGroup(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        content()
    }
}
