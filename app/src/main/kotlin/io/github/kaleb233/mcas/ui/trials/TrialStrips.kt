package io.github.kaleb233.mcas.ui.trials

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mcas.core.analysis.Sign
import com.mcas.core.api.TrialDayValuesDto
import com.mcas.core.api.TrialDto
import com.mcas.core.api.TrialPartDto
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.designsystem.theme.EnergyColors
import io.github.kaleb233.mcas.designsystem.theme.McasTheme
import io.github.kaleb233.mcas.designsystem.theme.Spacing
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.designsystem.theme.wholeWords
import io.github.kaleb233.mcas.ui.components.Hint

/** The colours in which more of something, or worse, stands out. */
private fun Sign.tone(): Tone = when (this) {
    Sign.ENERGY -> Tone.Teal
    Sign.THIRST -> Tone.Blue
    Sign.NIGHT -> Tone.Indigo
    Sign.COMPLAINTS -> Tone.Pink
}

private val STRIP = 20.dp
private val BETWEEN = 4.dp

/** Narrower, and nobody could tell one day from the next; then the days scroll. */
private val NARROWEST = 5.5.dp

/**
 * The days of a trial and those around it at one glance, a cell per day and sign: the energy in its own colours, of the
 * others only what was different stands out. The days that are the trial carry a mark on top. What the cells say is in the
 * numbers below as well, so screen readers skip them.
 */
@Composable
fun DayStrips(trial: TrialDto, part: TrialPartDto, modifier: Modifier = Modifier) {
    val signs = if (part.hasEvenings) Sign.entries else listOf(Sign.ENERGY)
    // Beside a very large font there is no room left for the days.
    val beside = LocalDensity.current.fontScale < 1.5f
    val title = stringResource(R.string.trial_strips)
    // Its name stands below all of its days, whichever of them count, and the one after it.
    val first = part.days.indexOfFirst { it.date >= trial.startDate }
    val last = part.days.indexOfLast { it.date <= trial.endDate || it.part == "NEXT" }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Row(Modifier.clearAndSetSemantics { contentDescription = title }, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            if (beside) {
                Column(verticalArrangement = Arrangement.spacedBy(BETWEEN)) {
                    Box(Modifier.height(BETWEEN))
                    for (sign in signs) Box(Modifier.height(STRIP), contentAlignment = Alignment.CenterStart) { SignName(sign) }
                }
            }
            BoxWithConstraints(Modifier.weight(1f)) {
                val pitch = maxOf(maxWidth / part.days.size, NARROWEST)
                // The trial comes into sight, and what went before it as far as there is room.
                val scroll = rememberScrollState(with(LocalDensity.current) { (pitch * (first - 7)).roundToPx().coerceAtLeast(0) })
                Column(Modifier.horizontalScroll(scroll), verticalArrangement = Arrangement.spacedBy(BETWEEN)) {
                    Marks(part.days, pitch)
                    for (sign in signs) {
                        if (!beside) SignName(sign)
                        Strip(part.days, sign, pitch)
                    }
                    Axis(part.days.size, first, last, pitch)
                }
            }
        }
        if (signs.size > 1) Hint(stringResource(R.string.trial_legend))
    }
}

@Composable
private fun SignName(sign: Sign) = Text(stringResource(signLabel(sign)), style = MaterialTheme.typography.bodySmall, maxLines = 1)

/** Which days are the trial. */
@Composable
private fun Marks(days: List<TrialDayValuesDto>, pitch: Dp) {
    val color = MaterialTheme.colorScheme.primary
    Canvas(Modifier.width(pitch * days.size).height(BETWEEN)) { days.forEachIndexed { i, day -> if (day.counts) cell(i, pitch, color) } }
}

@Composable
private fun Strip(days: List<TrialDayValuesDto>, sign: Sign, pitch: Dp) {
    val dark = McasTheme.extra.dark
    val tone = McasTheme.tone(sign.tone()).filled
    val usual = MaterialTheme.colorScheme.surfaceContainerHighest
    val nothing = MaterialTheme.colorScheme.outlineVariant
    Canvas(Modifier.width(pitch * days.size).height(STRIP)) {
        days.forEachIndexed { i, day ->
            // What is not compared is there to see, but steps back.
            val alpha = if (day.aside) 0.35f else 1f
            val value = day.of(sign)
            when {
                value == null -> cell(i, pitch, nothing.copy(alpha = nothing.alpha * alpha), Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 2.dp.toPx()))))
                sign == Sign.ENERGY -> cell(i, pitch, EnergyColors.of(value, dark).copy(alpha = alpha))
                value == 0 -> cell(i, pitch, usual.copy(alpha = alpha))
                value > 0 -> cell(i, pitch, tone.copy(alpha = alpha))
                // Less or better than usual: the same colour, hollow.
                else -> cell(i, pitch, tone.copy(alpha = alpha), Stroke(1.5.dp.toPx()))
            }
        }
    }
}

private fun DrawScope.cell(index: Int, pitch: Dp, color: Color, outline: Stroke? = null) {
    val gap = minOf(2.dp, pitch * 0.25f).toPx()
    val inset = (outline?.width ?: 0f) / 2
    val at = Offset(index * pitch.toPx() + gap / 2 + inset, inset)
    val size = Size(pitch.toPx() - gap - 2 * inset, size.height - 2 * inset)
    val corner = CornerRadius(minOf(3.dp.toPx(), size.width / 2, size.height / 2))
    if (outline == null) drawRoundRect(color, at, size, corner) else drawRoundRect(color, at, size, corner, outline)
}

/** What lies left and right of the trial. Its own name comes first; the others as far as there is room beside it. */
@Composable
private fun Axis(days: Int, first: Int, last: Int, pitch: Dp) {
    val style = MaterialTheme.typography.bodySmall
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    Layout(
        content = {
            Text(stringResource(R.string.trial_during), style = style, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(pluralStringResource(R.plurals.trial_before, first, first), style = style, color = dim, maxLines = 1)
            Text(stringResource(R.string.trial_before_short), style = style, color = dim, maxLines = 1)
            Text(stringResource(R.string.trial_after), style = style, color = dim, maxLines = 1)
        },
        modifier = Modifier.width(pitch * days),
    ) { measurables, constraints ->
        val (trial, before, short, after) = measurables.map { it.measure(Constraints()) }
        val width = constraints.maxWidth
        val between = Spacing.xs.roundToPx()
        val middle = (pitch.toPx() * (first + last + 1) / 2).toInt()
        val left = (middle - trial.width / 2).coerceIn(0, maxOf(0, width - trial.width))
        layout(width, trial.height) {
            trial.place(left, 0)
            if (first > 0) listOf(before, short).firstOrNull { it.width + between <= left }?.place(0, 0)
            if (days - 1 - last > 0 && left + trial.width + between <= width - after.width) after.place(width - after.width, 0)
        }
    }
}

/** The same days in numbers: the trial with the day after it, and the days around it; what stands out is bold. */
@Composable
fun TrialNumbers(rows: List<TrialRow>, modifier: Modifier = Modifier) {
    val scale = LocalDensity.current.fontScale
    val text = MaterialTheme.typography.bodyMedium
    fun weight(row: TrialRow) = if (row.marked) FontWeight.Bold else null
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        if (scale >= 1.5f) {
            // Three columns of a very large font do not fit beside each other.
            for (row in rows) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column {
                    Text(row.label, style = text.wholeWords(), fontWeight = FontWeight.Medium)
                    Text(stringResource(R.string.trial_during_line, row.trial), style = text, fontWeight = weight(row))
                    Text(stringResource(R.string.trial_otherwise_line, row.around), style = text, fontWeight = weight(row))
                }
            }
            return@Column
        }
        val column = Modifier.width(72.dp * maxOf(1f, scale))
        Row(verticalAlignment = Alignment.Bottom) {
            Box(Modifier.weight(1f))
            for (head in listOf(R.string.trial_during_column, R.string.trial_otherwise)) {
                Text(stringResource(head), column, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.End)
            }
        }
        for (row in rows) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            // Read out, a number does not say in which column it stands.
            val words = listOf(row.label, stringResource(R.string.trial_during_line, row.trial), stringResource(R.string.trial_otherwise_line, row.around)).joinToString(", ")
            Row(Modifier.clearAndSetSemantics { contentDescription = words }, verticalAlignment = Alignment.CenterVertically) {
                Text(row.label, Modifier.weight(1f), style = text.wholeWords(), fontWeight = weight(row))
                Text(row.trial, column, style = text, fontWeight = weight(row), textAlign = TextAlign.End)
                Text(row.around, column, style = text, fontWeight = weight(row), textAlign = TextAlign.End)
            }
        }
    }
}
