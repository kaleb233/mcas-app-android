package io.github.kaleb233.mcas.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import com.mcas.core.Rules
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.designsystem.component.ChipGroup
import io.github.kaleb233.mcas.designsystem.component.ChoiceChip
import io.github.kaleb233.mcas.designsystem.component.DoctorBadge
import io.github.kaleb233.mcas.designsystem.component.FieldLabel
import io.github.kaleb233.mcas.designsystem.component.LabeledField
import io.github.kaleb233.mcas.designsystem.component.Notice
import io.github.kaleb233.mcas.designsystem.component.PickerField
import io.github.kaleb233.mcas.designsystem.component.SectionLabel
import io.github.kaleb233.mcas.designsystem.component.SegmentedPicker
import io.github.kaleb233.mcas.designsystem.component.SeverityChip
import io.github.kaleb233.mcas.designsystem.component.SheetSurface
import io.github.kaleb233.mcas.designsystem.component.SwitchRow
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.DomainTones
import io.github.kaleb233.mcas.designsystem.theme.Spacing
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.ui.DrinkState
import io.github.kaleb233.mcas.ui.ReactionDraftState
import io.github.kaleb233.mcas.ui.SYMPTOM_LABELS
import io.github.kaleb233.mcas.ui.SheetActions
import io.github.kaleb233.mcas.ui.SymptomState
import io.github.kaleb233.mcas.ui.formatTime
import io.github.kaleb233.mcas.ui.gradeHint
import io.github.kaleb233.mcas.ui.gradeLabel
import io.github.kaleb233.mcas.ui.organLabel

@Composable
fun DrinkSheet(state: DrinkState, modifier: Modifier = Modifier, onClose: () -> Unit = {}) {
    SheetSurface(stringResource(R.string.kind_drink), onClose, modifier, closeLabel = stringResource(R.string.action_close), actions = { SheetActions(onCancel = onClose) }) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            FieldLabel(stringResource(R.string.drink_container))
            ChipGroup {
                state.containers.forEachIndexed { index, container ->
                    ChoiceChip(stringResource(R.string.unit_ml, "${container.name} · ${container.volumeMl}"), state.selected == index, {}, tone = Tone.Blue)
                }
                ChoiceChip(stringResource(R.string.drink_custom), state.selected == null, {}, tone = Tone.Blue)
            }
        }
        LabeledField(
            stringResource(R.string.drink_volume),
            state.volumeMl,
            {},
            suffix = "ml",
            number = true,
            hint = stringResource(R.string.drink_volume_hint, Rules.DRINK_VOLUME_ML.first, Rules.DRINK_VOLUME_ML.last),
        )
        PickerField(stringResource(R.string.entry_time), formatTime(state.time), {}, icon = TablerIcons.Clock)
        LabeledField(stringResource(R.string.entry_note), state.note, {}, singleLine = false, minLines = 2)
    }
}

/** Symptom chips grouped by organ system; tapping cycles mild → moderate → severe → off (as in the web app). */
@Composable
fun SymptomSheet(state: SymptomState, modifier: Modifier = Modifier, onClose: () -> Unit = {}) {
    val severities = listOf(null, stringResource(R.string.severity_1), stringResource(R.string.severity_2), stringResource(R.string.severity_3))
    SheetSurface(stringResource(R.string.symptom_title), onClose, modifier, closeLabel = stringResource(R.string.action_close), actions = { SheetActions(onCancel = onClose) }) {
        Text(stringResource(R.string.symptom_pick_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        for ((organ, choices) in state.choices.groupBy { it.organSystem }) {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                SectionLabel(stringResource(organLabel(organ)))
                ChipGroup {
                    for (choice in choices) {
                        val label = choice.name ?: stringResource(SYMPTOM_LABELS.getValue(choice.seedKey!!))
                        SeverityChip(label, choice.severity, DomainTones.organ(organ), {}, severityLabel = { severities[it] })
                    }
                }
            }
        }
        PickerField(stringResource(R.string.symptom_onset), formatTime(state.onset), {}, icon = TablerIcons.Clock)
        SwitchRow(stringResource(R.string.symptom_time_approx), state.approximate, {})
    }
}

/**
 * A new reaction. From grade 3 on the emergency lab checklist and "discuss with a doctor" appear (ADR 0008);
 * grade 4 adds the emergency call. Suspects come from the 24 hours before and are only marked by the person.
 */
@Composable
fun ReactionSheet(state: ReactionDraftState, modifier: Modifier = Modifier, onClose: () -> Unit = {}) {
    SheetSurface(stringResource(R.string.reaction_new), onClose, modifier, closeLabel = stringResource(R.string.action_close), actions = { SheetActions(onCancel = onClose) }) {
        PickerField(stringResource(R.string.reaction_start), formatTime(state.start), {}, icon = TablerIcons.Clock)
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            FieldLabel(stringResource(R.string.reaction_grade))
            SegmentedPicker((1..4).map { it to "$it" }, state.grade, {}, tone = DomainTones::grade)
            Text(stringResource(gradeLabel(state.grade)), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text(stringResource(gradeHint(state.grade)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (state.grade >= 4) {
            Notice(stringResource(R.string.reaction_emergency_title), Tone.Red, TablerIcons.Phone, text = stringResource(R.string.reaction_emergency_text), filled = true)
        }
        if (state.grade >= 3) {
            DoctorBadge(stringResource(R.string.reaction_doctor))
            Notice(
                stringResource(R.string.reaction_lab_title),
                Tone.Red,
                TablerIcons.FirstAidKit,
                lines = listOf(
                    stringResource(R.string.reaction_lab_1),
                    stringResource(R.string.reaction_lab_2),
                    stringResource(R.string.reaction_lab_3),
                    stringResource(R.string.reaction_lab_4),
                ),
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            FieldLabel(stringResource(R.string.reaction_suspects))
            Text(stringResource(R.string.reaction_suspects_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            ChipGroup {
                for (suspect in state.suspects) {
                    val parts = listOfNotNull(suspect.label, suspect.flag, stringResource(R.string.unit_hours_before, suspect.hoursBefore))
                    ChoiceChip(parts.joinToString(" · "), suspect.selected, {}, tone = suspect.tone)
                }
            }
        }
    }
}
