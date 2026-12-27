package io.github.kaleb233.mcas.designsystem.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import io.github.kaleb233.mcas.designsystem.theme.McasTheme
import io.github.kaleb233.mcas.designsystem.theme.Radii
import io.github.kaleb233.mcas.designsystem.theme.Spacing
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.designsystem.theme.wholeWords

/**
 * The card of the web app: card surface, 1 dp outline-variant border, radius 20; with [onClick] the whole card is a button.
 * [highlighted] for what is going on right now.
 */
@Composable
fun McasCard(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(Spacing.md),
    onClick: (() -> Unit)? = null,
    highlighted: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(Radii.lg)
    val border = BorderStroke(1.dp, if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)
    val inner: @Composable () -> Unit = {
        Column(Modifier.padding(padding), verticalArrangement = Arrangement.spacedBy(Spacing.sm), content = content)
    }
    if (onClick == null) {
        Surface(modifier = modifier.fillMaxWidth(), shape = shape, color = McasTheme.extra.card, border = border, content = inner)
    } else {
        Surface(onClick = onClick, modifier = modifier.fillMaxWidth(), shape = shape, color = McasTheme.extra.card, border = border, content = inner)
    }
}

/** Card heading with an optional action on the right. */
@Composable
fun CardTitle(text: String, modifier: Modifier = Modifier, action: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleMedium.wholeWords(), modifier = Modifier.weight(1f))
        action()
    }
}

/** Small uppercase label above a group, dimmed (web: xs / 700 / uppercase). */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        modifier = modifier,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** A round icon on a tinted background (timeline, entry kinds). */
@Composable
fun ToneIcon(icon: ImageVector, tone: Tone, modifier: Modifier = Modifier, size: Dp = 32.dp, contentDescription: String? = null) {
    val colors = McasTheme.tone(tone)
    Box(modifier.size(size).background(colors.light, CircleShape), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription, tint = colors.onLight, modifier = Modifier.size(size * 0.56f))
    }
}

enum class BadgeStyle { Light, Filled, Outline }

/**
 * Status pill of the web app: uppercase, bold, always text (and an icon where it helps) besides the colour.
 * Filled only for severe states (grade ≥ 3, suspicious, not tolerated) and where something was different from the plan.
 * [caps] false for text with units ("5 mg").
 */
@Composable
fun StatusBadge(
    text: String,
    tone: Tone,
    modifier: Modifier = Modifier,
    style: BadgeStyle = BadgeStyle.Light,
    icon: ImageVector? = null,
    caps: Boolean = true,
) {
    val colors = McasTheme.tone(tone)
    val (background, content) = when (style) {
        BadgeStyle.Light -> colors.light to colors.onLight
        BadgeStyle.Filled -> colors.filled to colors.onFilled
        BadgeStyle.Outline -> McasTheme.extra.card.copy(alpha = 0f) to colors.outline
    }
    Row(
        modifier
            .background(background, RoundedCornerShape(50))
            .then(if (style == BadgeStyle.Outline) Modifier.border(1.dp, colors.outline, RoundedCornerShape(50)) else Modifier)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (icon != null) Icon(icon, null, tint = content, modifier = Modifier.size(12.dp))
        Text(if (caps) text.uppercase() else text, style = MaterialTheme.typography.labelSmall, color = content, maxLines = 2)
    }
}

/**
 * One row of the day timeline (web: time 44 px tabular, 32 px light icon, title semibold, dimmed details); [faint] for what is still to
 * come.
 */
@Composable
fun TimelineRow(
    time: String,
    icon: ImageVector,
    tone: Tone,
    title: String,
    modifier: Modifier = Modifier,
    details: String? = null,
    faint: Boolean = false,
    detailLines: Int = 1,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val color = if (faint) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified
    Row(
        modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Text(time, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = color, maxLines = 1, softWrap = false, modifier = Modifier.widthIn(min = 44.dp))
        ToneIcon(icon, tone)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium.wholeWords(), fontWeight = FontWeight.SemiBold, color = color, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (details != null) {
                Text(details, style = MaterialTheme.typography.bodySmall.wholeWords(), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = detailLines, overflow = TextOverflow.Ellipsis)
            }
        }
        trailing()
    }
}

/** A small key figure (web: label, big number, hint). */
@Composable
fun StatTile(label: String, value: String, modifier: Modifier = Modifier, hint: String? = null) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(Radii.lg),
        color = McasTheme.extra.card,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(Spacing.sm)) {
            Text(label, style = MaterialTheme.typography.bodySmall.wholeWords(), color = MaterialTheme.colorScheme.onSurfaceVariant)
            // Shrinks instead of wrapping when three tiles share a small screen with a large font.
            BasicText(
                value,
                style = MaterialTheme.typography.titleLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                maxLines = 1,
                autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = MaterialTheme.typography.titleLarge.fontSize),
            )
            if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun VSpace(height: Dp) = Spacer(Modifier.size(height))
