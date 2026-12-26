package io.github.kaleb233.mcas.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.designsystem.component.LabeledField
import io.github.kaleb233.mcas.designsystem.component.SectionLabel
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.Spacing
import io.github.kaleb233.mcas.ui.LocalClock24
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

/** With [onClear] the dialog also offers to remove the time (optional fields). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimePickerDialog(initial: LocalTime, onDismiss: () -> Unit, onClear: (() -> Unit)? = null, onPick: (LocalTime) -> Unit) {
    val state = rememberTimePickerState(initial.hour, initial.minute, is24Hour = LocalClock24.current)
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton({ onPick(LocalTime.of(state.hour, state.minute)) }) { Text(stringResource(R.string.action_ok)) } },
        dismissButton = {
            Row {
                if (onClear != null) TextButton(onClear) { Text(stringResource(R.string.action_clear)) }
                TextButton(onDismiss) { Text(stringResource(R.string.action_cancel)) }
            }
        },
        text = { TimePicker(state) },
    )
}

/**
 * A date from [earliest] up to [latest] (journal days in the future cannot be logged); with [initial] null nothing is
 * chosen yet. With [onClear] the dialog also offers to remove a chosen date (optional fields).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DatePickerDialog(
    initial: LocalDate?,
    latest: LocalDate,
    onDismiss: () -> Unit,
    earliest: LocalDate? = null,
    onClear: (() -> Unit)? = null,
    onPick: (LocalDate) -> Unit,
) {
    fun millis(date: LocalDate) = date.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
    val first = earliest?.let(::millis) ?: Long.MIN_VALUE
    val limit = millis(latest)
    val years = (earliest?.year ?: DatePickerDefaults.YearRange.first)..latest.year
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial?.let(::millis),
        yearRange = years,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis in first..limit

            override fun isSelectableYear(year: Int) = year in years
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton({ state.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atOffset(ZoneOffset.UTC).toLocalDate()) } ?: onDismiss() }) {
                Text(stringResource(R.string.action_ok))
            }
        },
        dismissButton = {
            Row {
                if (onClear != null && initial != null) TextButton(onClear) { Text(stringResource(R.string.action_clear)) }
                TextButton(onDismiss) { Text(stringResource(R.string.action_cancel)) }
            }
        },
    ) { DatePicker(state) }
}

data class SelectOption(
    val id: String,
    val label: String,
    val group: String? = null,
    /** Its name alone, where the [label] says more. */
    val name: String = label,
    /** Shows only to whoever looks for it, so that nobody adds it once more. */
    val hidden: Boolean = false,
)

/**
 * Search and pick from a catalogue: one or several entries; with [onCreate] a name that is not there yet can be
 * created right away (details are filled in later in the catalogue).
 */
@Composable
fun SearchSelectDialog(
    title: String,
    options: List<SelectOption>,
    selected: Set<String>,
    multiple: Boolean,
    onDismiss: () -> Unit,
    onDone: (Set<String>) -> Unit,
    onCreate: ((String) -> Unit)? = null,
) {
    var query by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf(selected) }
    val filtered = options.filter { if (query.isBlank()) !it.hidden || it.id in selected else it.label.contains(query.trim(), ignoreCase = true) }
    val exact = options.any { option -> listOf(option.name, option.label).any { it.trim().equals(query.trim(), ignoreCase = true) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        confirmButton = { TextButton({ onDone(picked) }) { Text(stringResource(R.string.action_ok)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.action_cancel)) } },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                LabeledField(stringResource(R.string.action_search), query, { query = it }, leadingIcon = TablerIcons.Search)
                if (onCreate != null && query.isNotBlank() && !exact) {
                    TextButton({ onCreate(query.trim()) }) { Text(stringResource(R.string.select_create, query.trim())) }
                }
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    var lastGroup: String? = null
                    for (option in filtered) {
                        if (option.group != null && option.group != lastGroup) {
                            lastGroup = option.group
                            item(key = "group-${option.group}") { SectionLabel(option.group, Modifier.padding(top = Spacing.xs)) }
                        }
                        item(key = option.id) {
                            val checked = option.id in picked
                            val toggle = {
                                picked = when {
                                    !multiple -> setOf(option.id)
                                    checked -> picked - option.id
                                    else -> picked + option.id
                                }
                            }
                            Row(
                                Modifier.fillMaxWidth().clickable(role = if (multiple) Role.Checkbox else Role.RadioButton, onClick = toggle).padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (multiple) Checkbox(checked, { toggle() }) else RadioButton(checked, toggle)
                                Text(option.label, style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                    if (filtered.isEmpty()) item { Text("–", Modifier.padding(Spacing.sm)) }
                }
            }
        },
    )
}
