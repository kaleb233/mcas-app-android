package io.github.kaleb233.mcas.designsystem.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.DomainTones
import io.github.kaleb233.mcas.designsystem.theme.McasTheme
import io.github.kaleb233.mcas.designsystem.theme.Radii
import io.github.kaleb233.mcas.designsystem.theme.Spacing
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.designsystem.theme.wholeWords

/** One grade of a reaction as a wide button, easy to hit in a bad moment: number, word and, with room, what it stands for. [spoken] is all of it. */
@Composable
fun GradeButton(grade: Int, label: String, hint: String?, spoken: String, onClick: () -> Unit, modifier: Modifier = Modifier, selected: Boolean = false) {
    val colors = McasTheme.tone(DomainTones.grade(grade))
    GradeSurface(grade, spoken, onClick, modifier.fillMaxWidth(), selected) {
        Row(
            Modifier.heightIn(min = 64.dp).padding(horizontal = Spacing.md, vertical = Spacing.xs),
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("$grade", Modifier.widthIn(min = 20.dp), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = colors.onLight, textAlign = TextAlign.Center)
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.titleMedium, color = colors.onLight)
                if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall.wholeWords(), color = colors.onLight)
            }
            if (selected) Icon(TablerIcons.Check, null, tint = colors.onLight, modifier = Modifier.size(22.dp))
        }
    }
}

/** What one of the [GradeTiles] says: number, word and, for a screen reader, all of it. */
data class GradeOption(val grade: Int, val label: String, val spoken: String)

/** All grades as small tiles: in one row where every word fits, otherwise two by two. */
@Composable
fun GradeTiles(options: List<GradeOption>, onClick: (Int) -> Unit, modifier: Modifier = Modifier, selected: Int? = null) {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.bodySmall
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val widest = with(LocalDensity.current) { options.maxOf { measurer.measure(it.label, style, softWrap = false, maxLines = 1).size.width }.toDp() }
        val tile = (maxWidth - Spacing.xs * (options.size - 1)) / options.size
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            maxItemsInEachRow = if (widest + TILE_PADDING * 2 <= tile) options.size else 2,
        ) {
            for (option in options) GradeTile(option.grade, option.label, option.spoken, { onClick(option.grade) }, Modifier.weight(1f), selected = option.grade == selected)
        }
    }
}

private val TILE_PADDING = 4.dp

@Composable
private fun GradeTile(grade: Int, label: String, spoken: String, onClick: () -> Unit, modifier: Modifier, selected: Boolean) {
    val colors = McasTheme.tone(DomainTones.grade(grade))
    GradeSurface(grade, spoken, onClick, modifier, selected) {
        Column(Modifier.heightIn(min = 56.dp).padding(horizontal = TILE_PADDING, vertical = Spacing.xs), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xxs), verticalAlignment = Alignment.CenterVertically) {
                Text("$grade", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = colors.onLight)
                if (selected) Icon(TablerIcons.Check, null, tint = colors.onLight, modifier = Modifier.size(18.dp))
            }
            Text(label, style = MaterialTheme.typography.bodySmall, color = colors.onLight, maxLines = 1)
        }
    }
}

@Composable
private fun GradeSurface(grade: Int, spoken: String, onClick: () -> Unit, modifier: Modifier, selected: Boolean, content: @Composable () -> Unit) {
    val colors = McasTheme.tone(DomainTones.grade(grade))
    Surface(
        onClick,
        modifier.semantics {
            contentDescription = spoken
            role = Role.Button
            this.selected = selected
        },
        shape = RoundedCornerShape(Radii.md),
        color = colors.light,
        border = if (selected) BorderStroke(2.dp, colors.onLight) else null,
    ) {
        // Said by the button as a whole already.
        Box(Modifier.clearAndSetSemantics {}, propagateMinConstraints = true) { content() }
    }
}

/** The way to an emergency call: the one filled red button there is. */
@Composable
fun EmergencyButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val red = McasTheme.tone(Tone.Red)
    Button(
        onClick,
        modifier.fillMaxWidth().heightIn(min = 56.dp),
        shape = MaterialTheme.shapes.medium,
        colors = ButtonDefaults.buttonColors(containerColor = red.filled, contentColor = red.onFilled),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
            Icon(TablerIcons.Phone, null, modifier = Modifier.size(20.dp))
            Text(text, style = MaterialTheme.typography.titleMedium)
        }
    }
}
