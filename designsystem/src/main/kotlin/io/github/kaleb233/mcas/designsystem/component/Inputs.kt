package io.github.kaleb233.mcas.designsystem.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardOptions
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.EnergyColors
import io.github.kaleb233.mcas.designsystem.theme.McasTheme
import io.github.kaleb233.mcas.designsystem.theme.Radii
import io.github.kaleb233.mcas.designsystem.theme.SgColors
import io.github.kaleb233.mcas.designsystem.theme.Spacing
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.designsystem.theme.contrastText

/** Label above the field, as in the web app's forms. */
@Composable
fun FieldLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
}

/** A text or number field with its label above, an optional unit suffix and a hint or error below. */
@Composable
fun LabeledField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    suffix: String? = null,
    hint: String? = null,
    error: String? = null,
    number: Boolean = false,
    singleLine: Boolean = true,
    minLines: Int = 1,
    leadingIcon: ImageVector? = null,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FieldLabel(label)
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            placeholder = placeholder?.let { { Text(it) } },
            suffix = suffix?.let { { Text(it) } },
            leadingIcon = leadingIcon?.let { { Icon(it, null, modifier = Modifier.size(20.dp)) } },
            isError = error != null,
            singleLine = singleLine,
            minLines = minLines,
            keyboardOptions = if (number) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default,
            shape = MaterialTheme.shapes.medium,
            textStyle = MaterialTheme.typography.bodyLarge,
            colors = OutlinedTextFieldDefaults.colors(
                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                unfocusedContainerColor = McasTheme.extra.card,
                focusedContainerColor = McasTheme.extra.card,
            ),
        )
        when {
            error != null -> Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            hint != null -> Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A field that opens a picker (time, date, select): shows the value, a trailing icon and reacts to a tap. */
@Composable
fun PickerField(label: String, value: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector = TablerIcons.ChevronDown) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FieldLabel(label)
        Surface(
            onClick = onClick,
            shape = MaterialTheme.shapes.medium,
            color = McasTheme.extra.card,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        ) {
            Row(Modifier.padding(horizontal = Spacing.md), verticalAlignment = Alignment.CenterVertically) {
                Text(value, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            }
        }
    }
}

/** A setting or flag: title, description and switch in one tappable row. */
@Composable
fun SwitchRow(title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier, description: String? = null) {
    Row(
        modifier.fillMaxWidth().clickable(role = Role.Switch) { onCheckedChange(!checked) }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (description != null) {
                Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/** Energy −3 … +3 as coloured circles; tapping the selected value clears it (as in the web app). */
@Composable
fun EnergyPicker(value: Int?, onChange: (Int?) -> Unit, modifier: Modifier = Modifier, label: (Int) -> String = { if (it > 0) "+$it" else "$it".replace('-', '−') }) {
    val dark = McasTheme.extra.dark
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        for (level in -3..3) {
            val color = EnergyColors.of(level, dark)
            val selected = value == level
            Box(
                Modifier
                    .size(40.dp)
                    .scale(if (selected) 1.12f else 1f)
                    .then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, CircleShape) else Modifier)
                    .padding(if (selected) 3.dp else 0.dp)
                    .background(color.copy(alpha = if (value != null && !selected) 0.45f else 1f), CircleShape)
                    .clickable(role = Role.RadioButton) { onChange(if (selected) null else level) },
                contentAlignment = Alignment.Center,
            ) {
                Text(label(level), style = MaterialTheme.typography.labelLarge, color = contrastText(color))
            }
        }
    }
}

/** Urine specific gravity as seven coloured steps (1,000 … 1,030). */
@Composable
fun SgPicker(value: Double?, onChange: (Double?) -> Unit, modifier: Modifier = Modifier, format: (Double) -> String = { "%.3f".format(it).replace('.', ',') }) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (step in SgColors.steps) {
            val color = SgColors.of(step)
            val selected = value != null && kotlin.math.abs(value - step) < 0.0026
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 36.dp)
                    .background(color.copy(alpha = if (value != null && !selected) 0.45f else 1f), RoundedCornerShape(Radii.xs))
                    .then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(Radii.xs)) else Modifier)
                    .clickable(role = Role.RadioButton) { onChange(if (selected) null else step) },
                contentAlignment = Alignment.Center,
            ) {
                val style = MaterialTheme.typography.labelSmall
                androidx.compose.foundation.text.BasicText(
                    format(step),
                    style = style.copy(color = contrastText(color), textAlign = TextAlign.Center),
                    maxLines = 1,
                    autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 7.sp, maxFontSize = style.fontSize),
                )
            }
        }
    }
}

/** A segmented choice like Mantine's SegmentedControl; each option can carry its own tone (e.g. grade colours). */
@Composable
fun <T> SegmentedPicker(options: List<Pair<T, String>>, selected: T?, onSelect: (T) -> Unit, modifier: Modifier = Modifier, tone: (T) -> Tone = { Tone.Teal }) {
    Row(
        modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.shapes.medium)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for ((value, label) in options) {
            val active = value == selected
            val colors = McasTheme.tone(tone(value))
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 40.dp)
                    .background(if (active) colors.filled else MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(Radii.sm))
                    .clickable(role = Role.RadioButton) { onSelect(value) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (active) colors.onFilled else MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** ‹ date › with "today" below, as in the journal's date card. */
@Composable
fun DateSwitcher(
    date: String,
    todayLabel: String?,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
    nextEnabled: Boolean = true,
    previousLabel: String? = null,
    nextLabel: String? = null,
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onPrevious) { Icon(TablerIcons.ChevronLeft, previousLabel) }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(date, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
            if (todayLabel != null) Text(todayLabel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
        IconButton(onNext, enabled = nextEnabled) { Icon(TablerIcons.ChevronRight, nextLabel) }
    }
}
