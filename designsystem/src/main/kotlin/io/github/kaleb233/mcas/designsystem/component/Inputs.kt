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
import androidx.compose.foundation.selection.selectable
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.EnergyColors
import io.github.kaleb233.mcas.designsystem.theme.McasTheme
import io.github.kaleb233.mcas.designsystem.theme.Radii
import io.github.kaleb233.mcas.designsystem.theme.SgColors
import io.github.kaleb233.mcas.designsystem.theme.Spacing
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.designsystem.theme.contrastText
import io.github.kaleb233.mcas.designsystem.theme.wholeWords

/** Label above the field, as in the web app's forms; [icon] where several like it follow each other. */
@Composable
fun FieldLabel(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, tone: Tone = Tone.Gray) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        if (icon != null) Icon(icon, null, Modifier.size(20.dp), tint = McasTheme.tone(tone).outline)
        Text(text, style = MaterialTheme.typography.bodyMedium.wholeWords(), fontWeight = FontWeight.Medium)
    }
}

/**
 * A text or number field with its label above, an optional unit suffix and a hint or error below. Without [label] the
 * heading around it names the field (a card with a single text).
 */
@Composable
fun LabeledField(
    label: String?,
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
    enabled: Boolean = true,
    /** Integers only (amounts, pulse) instead of decimals. */
    integer: Boolean = false,
    /** A phone number: the dial pad with + and spaces. */
    phone: Boolean = false,
    /** Called when the field gains or loses focus – check-in fields save when the person leaves them. */
    onFocusChange: ((Boolean) -> Unit)? = null,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (label != null) FieldLabel(label)
        val focusManager = LocalFocusManager.current
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth().then(if (onFocusChange != null) Modifier.onFocusChanged { onFocusChange(it.isFocused) } else Modifier),
            enabled = enabled,
            placeholder = placeholder?.let { { Text(it) } },
            suffix = suffix?.let { { Text(it) } },
            leadingIcon = leadingIcon?.let { { Icon(it, null, modifier = Modifier.size(20.dp)) } },
            isError = error != null,
            singleLine = singleLine,
            minLines = minLines,
            keyboardOptions = KeyboardOptions(
                keyboardType = when {
                    phone -> KeyboardType.Phone
                    integer -> KeyboardType.Number
                    number -> KeyboardType.Decimal
                    else -> KeyboardType.Text
                },
                imeAction = if (singleLine) ImeAction.Done else ImeAction.Default,
            ),
            keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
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
fun PickerField(
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector = TablerIcons.ChevronDown,
    enabled: Boolean = true,
    error: String? = null,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FieldLabel(label)
        Surface(
            onClick = onClick,
            enabled = enabled,
            shape = MaterialTheme.shapes.medium,
            color = McasTheme.extra.card,
            border = BorderStroke(1.dp, if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).alpha(if (enabled) 1f else 0.6f),
        ) {
            Row(Modifier.padding(horizontal = Spacing.md), verticalAlignment = Alignment.CenterVertically) {
                Text(value, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            }
        }
        if (error != null) Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
}

/** A setting or flag: title, description and switch in one tappable row. */
@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
    enabled: Boolean = true,
) {
    Row(
        modifier.fillMaxWidth().clickable(enabled = enabled, role = Role.Switch) { onCheckedChange(!checked) }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (description != null) {
                Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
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
                BasicText(
                    format(step),
                    style = style.copy(color = contrastText(color), textAlign = TextAlign.Center),
                    maxLines = 1,
                    autoSize = TextAutoSize.StepBased(minFontSize = 7.sp, maxFontSize = style.fontSize),
                )
            }
        }
    }
}

/**
 * A segmented choice like Mantine's SegmentedControl; each option can carry its own tone (e.g. grade colours). [quiet]
 * options say nothing special: selected, they are only outlined, so that the others catch the eye.
 */
@Composable
fun <T> SegmentedPicker(
    options: List<Pair<T, String>>,
    selected: T?,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    tone: (T) -> Tone = { Tone.Teal },
    enabled: Boolean = true,
    quiet: (T) -> Boolean = { false },
) {
    Row(
        modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.6f)
            .background(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.shapes.medium)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for ((value, label) in options) {
            val active = value == selected
            val filled = active && !quiet(value)
            val colors = McasTheme.tone(tone(value))
            val shape = RoundedCornerShape(Radii.sm)
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 40.dp)
                    .background(if (filled) colors.filled else if (active) McasTheme.extra.card else MaterialTheme.colorScheme.surfaceContainer, shape)
                    .then(if (active && !filled) Modifier.border(1.dp, MaterialTheme.colorScheme.outline, shape) else Modifier)
                    .selectable(active, enabled = enabled, role = Role.RadioButton) { onSelect(value) },
                contentAlignment = Alignment.Center,
            ) {
                // With a very large font the label gets smaller instead of breaking in the middle of a word.
                val style = MaterialTheme.typography.labelLarge
                BasicText(
                    label,
                    style = style.copy(color = if (filled) colors.onFilled else MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center),
                    maxLines = 1,
                    autoSize = TextAutoSize.StepBased(minFontSize = 7.sp, maxFontSize = style.fontSize),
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
    /** Opens a date picker when the date itself is tapped. */
    onDateClick: (() -> Unit)? = null,
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onPrevious) { Icon(TablerIcons.ChevronLeft, previousLabel) }
        Column(
            Modifier.weight(1f).then(if (onDateClick != null) Modifier.clickable(role = Role.Button, onClick = onDateClick) else Modifier),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(date, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
            if (todayLabel != null) Text(todayLabel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
        IconButton(onNext, enabled = nextEnabled) { Icon(TablerIcons.ChevronRight, nextLabel) }
    }
}
