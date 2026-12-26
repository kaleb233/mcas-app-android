package io.github.kaleb233.mcas.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.mcas.core.Rules
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.designsystem.component.FieldLabel
import io.github.kaleb233.mcas.designsystem.component.Notice
import io.github.kaleb233.mcas.designsystem.component.OutlineButton
import io.github.kaleb233.mcas.designsystem.component.PickerField
import io.github.kaleb233.mcas.designsystem.component.PrimaryButton
import io.github.kaleb233.mcas.designsystem.component.SubtleButton
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.McasTheme
import io.github.kaleb233.mcas.designsystem.theme.Spacing
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.ui.currentLocale
import io.github.kaleb233.mcas.ui.entry.EntryTime
import io.github.kaleb233.mcas.ui.formatDate
import io.github.kaleb233.mcas.ui.problemText
import io.github.kaleb233.mcas.ui.timeText
import java.time.LocalDate
import java.time.LocalTime

// What the sheets of the regular medication and of the trials have in common.

@Composable
fun Hint(text: String, modifier: Modifier = Modifier) = Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** What [SaveNotices] has to say; when it changes, the sheet goes back to the top where it stands. */
fun attention(unknown: Boolean, outdated: Boolean, problem: Problem?, loadProblem: Problem?): Any? =
    if (unknown) "unknown" else if (outdated) "outdated" else problem ?: loadProblem

/** What the person has to know about the last attempt to save, the most important first. */
@Composable
fun SaveNotices(unknown: Boolean, outdated: Boolean, problem: Problem?, loadProblem: Problem?) {
    val res = LocalResources.current
    when {
        unknown -> Notice(stringResource(R.string.save_unknown_title), Tone.Yellow, TablerIcons.AlertCircle, text = stringResource(R.string.save_unknown_text))
        outdated -> Notice(stringResource(R.string.standing_outdated), Tone.Yellow, TablerIcons.AlertCircle, text = stringResource(R.string.standing_outdated_text))
        problem != null -> problemText(problem, res, writing = true).let { Notice(it.title, Tone.Red, TablerIcons.AlertCircle, text = it.text) }
    }
    loadProblem?.let { problemText(it, res) }?.let { Notice(it.title, Tone.Red, TablerIcons.AlertCircle, text = it.text) }
}

/** Something on the left at most, cancel and save on the right; with a very large font they wrap. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SheetButtons(save: String, saving: Boolean, unknown: Boolean, enabled: Boolean, onClose: () -> Unit, onSave: () -> Unit, left: (@Composable () -> Unit)? = null) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        left?.invoke()
        Spacer(Modifier.weight(1f))
        OutlineButton(stringResource(R.string.action_cancel), onClose)
        val label = when {
            saving -> stringResource(R.string.action_saving)
            unknown -> stringResource(R.string.action_send_again)
            else -> save
        }
        PrimaryButton(label, onSave, enabled = enabled && !saving)
    }
}

/** A day field with its own calendar; [onClear] for a day that need not be there. */
@Composable
fun DayField(
    label: String,
    day: LocalDate?,
    earliest: LocalDate?,
    latest: LocalDate,
    enabled: Boolean,
    onPick: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    empty: String = "–",
    hint: String? = null,
    error: String? = null,
    onClear: (() -> Unit)? = null,
) {
    var open by remember { mutableStateOf(false) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        PickerField(label, day?.let { formatDate(it, currentLocale) } ?: empty, { open = true }, icon = TablerIcons.Calendar, enabled = enabled, error = error)
        if (hint != null && error == null) Hint(hint)
    }
    if (open) {
        DatePickerDialog(day, latest, { open = false }, earliest, onClear = onClear?.let { clear -> { open = false; clear() } }) { picked ->
            open = false
            onPick(picked)
        }
    }
}

/** These clock times (`HH:mm`, sorted, each once) with [time], if need be [instead] of another. */
fun List<String>.withTime(time: String, instead: String? = null): List<String> = (this - listOfNotNull(instead).toSet() + time).distinct().sorted()

/** A time for the next intake in the form: the usual ones first, then the first free full hour. */
fun nextTime(times: List<LocalTime>): LocalTime =
    (listOf(8, 22, 12, 18) + (0..23)).map { LocalTime.of(it, 0) }.first { it !in times || times.size >= 24 }

/** The clock times of a day: tap one to move it, the cross takes it away. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TimesField(label: String, times: List<String>, enabled: Boolean, error: String?, onChange: ((List<String>) -> List<String>) -> Unit, modifier: Modifier = Modifier) {
    // The time that is being moved; an empty one is new.
    var picking by remember { mutableStateOf<String?>(null) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        FieldLabel(label)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalArrangement = Arrangement.spacedBy(Spacing.xs), itemVerticalAlignment = Alignment.CenterVertically) {
            for (time in times) TimeChip(LocalTime.parse(time), enabled, { picking = time }) { onChange { it - time } }
            if (times.size < Rules.INTAKES_PER_DAY.last) SubtleButton(stringResource(R.string.standing_add_time), { if (enabled) picking = "" }, icon = TablerIcons.Plus)
        }
        if (error != null) Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
    picking?.let { moving ->
        val initial = if (moving.isEmpty()) nextTime(times.map(LocalTime::parse)) else LocalTime.parse(moving)
        TimePickerDialog(initial, { picking = null }) { picked ->
            picking = null
            onChange { it.withTime(picked.format(EntryTime.HH_MM), instead = moving.ifEmpty { null }) }
        }
    }
}

@Composable
private fun TimeChip(time: LocalTime, enabled: Boolean, onClick: () -> Unit, onRemove: () -> Unit) {
    val text = timeText(time)
    Surface(shape = RoundedCornerShape(50), color = McasTheme.extra.card, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text, style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            )
            IconButton(onRemove, Modifier.size(40.dp), enabled = enabled) {
                Icon(TablerIcons.X, stringResource(R.string.standing_remove_time, text), modifier = Modifier.size(16.dp))
            }
        }
    }
}
