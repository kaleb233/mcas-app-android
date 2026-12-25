package io.github.kaleb233.mcas.ui.entry

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontWeight
import com.mcas.core.Rules
import com.mcas.core.api.CatalogDto
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.designsystem.component.ChipGroup
import io.github.kaleb233.mcas.designsystem.component.ChoiceChip
import io.github.kaleb233.mcas.designsystem.component.ConfirmDeleteButton
import io.github.kaleb233.mcas.designsystem.component.DoctorBadge
import io.github.kaleb233.mcas.designsystem.component.FieldLabel
import io.github.kaleb233.mcas.designsystem.component.LabeledField
import io.github.kaleb233.mcas.designsystem.component.Notice
import io.github.kaleb233.mcas.designsystem.component.OutlineButton
import io.github.kaleb233.mcas.designsystem.component.PickerField
import io.github.kaleb233.mcas.designsystem.component.PrimaryButton
import io.github.kaleb233.mcas.designsystem.component.SectionLabel
import io.github.kaleb233.mcas.designsystem.component.SegmentedPicker
import io.github.kaleb233.mcas.designsystem.component.SeverityChip
import io.github.kaleb233.mcas.designsystem.component.SheetSurface
import io.github.kaleb233.mcas.designsystem.component.SubtleButton
import io.github.kaleb233.mcas.designsystem.component.SwitchRow
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.DomainTones
import io.github.kaleb233.mcas.designsystem.theme.Spacing
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.ui.components.SearchSelectDialog
import io.github.kaleb233.mcas.ui.components.SelectOption
import io.github.kaleb233.mcas.ui.components.TimePickerDialog
import io.github.kaleb233.mcas.ui.currentLocale
import io.github.kaleb233.mcas.ui.foodCategoryLabel
import io.github.kaleb233.mcas.ui.formatDateShort
import io.github.kaleb233.mcas.ui.gradeHint
import io.github.kaleb233.mcas.ui.gradeLabel
import io.github.kaleb233.mcas.ui.mealSizeLabel
import io.github.kaleb233.mcas.ui.organLabel
import io.github.kaleb233.mcas.ui.positionLabel
import io.github.kaleb233.mcas.ui.preparationLabel
import io.github.kaleb233.mcas.ui.problemText
import io.github.kaleb233.mcas.ui.severityLabel
import io.github.kaleb233.mcas.ui.symptomName
import io.github.kaleb233.mcas.ui.standing.countsAlready
import io.github.kaleb233.mcas.ui.tagCategoryLabel
import io.github.kaleb233.mcas.ui.timeText
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** What a sheet can do; the view model provides them, previews leave them empty. */
data class EntryActions(
    val edit: ((Draft) -> Draft) -> Unit = {},
    val save: () -> Unit = {},
    val delete: () -> Unit = {},
    val cancelDelete: () -> Unit = {},
    val close: () -> Unit = {},
    val createFood: (String) -> Unit = {},
    val createTag: (String) -> Unit = {},
    val createMedication: (String) -> Unit = {},
)

/** The sheet of one entry kind: fields, problems, and save/delete at the bottom. */
@Composable
fun EntrySheet(state: EntryUiState, actions: EntryActions, modifier: Modifier = Modifier, zone: ZoneId = ZoneId.systemDefault()) {
    val locale = currentLocale
    val title = stringResource(state.kind.label) + " · " +
        if (state.editing) stringResource(R.string.entry_edit) else formatDateShort(state.date, locale)
    SheetSurface(
        title,
        actions.close,
        modifier,
        closeLabel = stringResource(R.string.action_close),
        attention = state.unknown.takeIf { it } ?: state.problem ?: state.loadProblem,
        actions = { SheetButtons(state, actions) },
    ) {
        val res = LocalResources.current
        if (state.unknown) {
            Notice(stringResource(R.string.save_unknown_title), Tone.Yellow, TablerIcons.AlertCircle, text = stringResource(R.string.save_unknown_text))
        } else {
            state.problem?.let { problem ->
                val text = problemText(problem, res, writing = true)
                Notice(text.title, Tone.Red, TablerIcons.AlertCircle, text = text.text)
            }
        }
        state.loadProblem?.let { problem ->
            val text = problemText(problem, res)
            Notice(text.title, Tone.Red, TablerIcons.AlertCircle, text = text.text)
        }
        when (val draft = state.draft) {
            null -> Unit
            is DrinkDraft -> DrinkFields(draft, state) { change -> actions.edit { if (it is DrinkDraft) change(it) else it } }
            is MealDraft -> MealFields(draft, state, actions) { change -> actions.edit { if (it is MealDraft) change(it) else it } }
            is MedicationDraft -> MedicationFields(draft, state, actions, zone) { change -> actions.edit { if (it is MedicationDraft) change(it) else it } }
            is TagDraft -> TagFields(draft, state, actions) { change -> actions.edit { if (it is TagDraft) change(it) else it } }
            is NightDraft -> NightFields(draft, state) { change -> actions.edit { if (it is NightDraft) change(it) else it } }
            is SymptomDraft -> SymptomFields(draft, state, zone) { change -> actions.edit { if (it is SymptomDraft) change(it) else it } }
            is ReactionDraft -> ReactionFields(draft, state) { change -> actions.edit { if (it is ReactionDraft) change(it) else it } }
            is VitalDraft -> VitalFields(draft, state) { change -> actions.edit { if (it is VitalDraft) change(it) else it } }
        }
    }
}

/** Delete on the left, cancel and save on the right; with a very large font they wrap onto a second line. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SheetButtons(state: EntryUiState, actions: EntryActions) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        if (state.editing && !state.unknown) {
            ConfirmDeleteButton(stringResource(R.string.action_delete), stringResource(R.string.action_really_delete), actions.delete, confirming = state.confirmingDelete, onAsk = actions.delete)
        }
        Spacer(Modifier.weight(1f))
        OutlineButton(stringResource(R.string.action_cancel), actions.close)
        val label = when {
            state.saving -> stringResource(R.string.action_saving)
            state.unknown -> stringResource(R.string.action_send_again)
            else -> stringResource(R.string.action_save)
        }
        PrimaryButton(label, actions.save, enabled = !state.saving && state.draft != null)
    }
}

/** A time field that opens the phone's time picker (12 or 24 hours as the phone is set). */
@Composable
fun TimeField(label: String, time: LocalTime?, enabled: Boolean, onPick: (LocalTime) -> Unit, modifier: Modifier = Modifier, empty: String = "–", error: String? = null) {
    var open by remember { mutableStateOf(false) }
    PickerField(label, time?.let { timeText(it) } ?: empty, { open = true }, modifier, icon = TablerIcons.Clock, enabled = enabled, error = error)
    if (open) TimePickerDialog(time ?: LocalTime.NOON, { open = false }) { picked -> open = false; onPick(picked) }
}

@Composable
private fun issueText(issues: Set<Issue>, vararg wanted: Issue): String? {
    val issue = wanted.firstOrNull { it in issues } ?: return null
    return when (issue) {
        Issue.VolumeRange -> stringResource(R.string.issue_volume, Rules.DRINK_VOLUME_ML.first, Rules.DRINK_VOLUME_ML.last)
        Issue.NightVolumeRange -> stringResource(R.string.issue_volume, Rules.NIGHT_DRINK_VOLUME_ML.first, Rules.NIGHT_DRINK_VOLUME_ML.last)
        Issue.TimeMissing -> stringResource(R.string.issue_time)
        Issue.FoodsTooMany -> stringResource(R.string.issue_too_many, Rules.MAX_MEAL_FOODS)
        Issue.SuspectsTooMany -> stringResource(R.string.issue_too_many, Rules.MAX_SUSPECTS)
        Issue.MedicationMissing -> stringResource(R.string.issue_medication)
        Issue.DoseInvalid -> stringResource(R.string.issue_dose)
        Issue.TagsMissing -> stringResource(R.string.issue_tags)
        Issue.SymptomsMissing -> stringResource(R.string.symptom_none_picked)
        Issue.DurationRange -> stringResource(R.string.issue_duration, Rules.SYMPTOM_DURATION_MIN.first, Rules.SYMPTOM_DURATION_MIN.last)
        Issue.EndBeforeStart -> stringResource(R.string.issue_end_before_start)
        Issue.VitalsNeedOne -> stringResource(R.string.vitals_need_one)
        Issue.BloodPressurePair -> stringResource(R.string.vitals_bp_pair)
        Issue.HeartRateRange -> stringResource(R.string.issue_range, Rules.HEART_RATE.first, Rules.HEART_RATE.last)
        Issue.SystolicRange -> stringResource(R.string.issue_range, Rules.SYSTOLIC.first, Rules.SYSTOLIC.last)
        Issue.DiastolicRange -> stringResource(R.string.issue_range, Rules.DIASTOLIC.first, Rules.DIASTOLIC.last)
        Issue.Spo2Range -> stringResource(R.string.issue_range, Rules.SPO2.first, Rules.SPO2.last)
        Issue.CommentTooLong -> stringResource(R.string.issue_comment, Rules.COMMENT_MAX)
    }
}

@Composable
private fun NoteField(comment: String, state: EntryUiState, onChange: (String) -> Unit) {
    LabeledField(
        stringResource(R.string.entry_note), comment, onChange, singleLine = false, minLines = 2, enabled = !state.locked,
        error = issueText(state.issues, Issue.CommentTooLong),
    )
}

// ---- Drink ---------------------------------------------------------------------------------

@Composable
private fun DrinkFields(draft: DrinkDraft, state: EntryUiState, edit: ((DrinkDraft) -> DrinkDraft) -> Unit) {
    val containers = state.catalog?.containers.orEmpty().filter { it.isActive || it.id == draft.containerId }.sortedBy { it.sortOrder }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        FieldLabel(stringResource(R.string.drink_container))
        if (containers.isEmpty()) {
            Text(stringResource(R.string.drink_no_containers), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            ChipGroup {
                for (container in containers) {
                    ChoiceChip(stringResource(R.string.unit_ml, "${container.name} · ${container.volumeMl}"), draft.containerId == container.id, {
                        if (!state.locked) edit { it.copy(containerId = container.id, volume = "${container.volumeMl}") }
                    }, tone = Tone.Blue)
                }
                ChoiceChip(stringResource(R.string.drink_custom), draft.containerId == null, { if (!state.locked) edit { it.copy(containerId = null) } }, tone = Tone.Blue)
            }
        }
    }
    LabeledField(
        stringResource(R.string.drink_volume), draft.volume,
        { text -> edit { d -> d.copy(volume = text, containerId = d.containerId.takeIf { id -> containers.firstOrNull { it.id == id }?.volumeMl?.toString() == text }) } },
        suffix = "ml", integer = true, enabled = !state.locked,
        hint = stringResource(R.string.drink_volume_hint, Rules.DRINK_VOLUME_ML.first, Rules.DRINK_VOLUME_ML.last),
        error = issueText(state.issues, Issue.VolumeRange),
    )
    TimeField(stringResource(R.string.entry_time), draft.time.localTime, !state.locked, { picked -> edit { it.copy(time = it.time.with(time = picked)) } })
    SwitchRow(stringResource(R.string.drink_is_night), draft.isNight, { checked -> edit { it.copy(isNight = checked) } }, enabled = !state.locked)
    NoteField(draft.comment, state) { text -> edit { it.copy(comment = text) } }
}

// ---- Meal ----------------------------------------------------------------------------------

@Composable
private fun MealFields(draft: MealDraft, state: EntryUiState, actions: EntryActions, edit: ((MealDraft) -> MealDraft) -> Unit) {
    val res = LocalResources.current
    val foods = state.catalog?.foods.orEmpty()
    var picking by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        FieldLabel(stringResource(R.string.meal_foods))
        ChipGroup {
            for (id in draft.foodIds) {
                ChoiceChip(foods.firstOrNull { it.id == id }?.name ?: "?", true, { if (!state.locked) edit { it.copy(foodIds = it.foodIds - id) } }, tone = Tone.Orange)
            }
        }
        SubtleButton(stringResource(R.string.meal_pick_foods), { picking = true }, icon = TablerIcons.Plus)
        issueText(state.issues, Issue.FoodsTooMany)?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
    if (picking && !state.locked) {
        SearchSelectDialog(
            stringResource(R.string.meal_foods),
            foods.filter { it.isActive || it.id in draft.foodIds }
                .sortedWith(compareBy({ res.getString(foodCategoryLabel(it.category)) }, { it.name.lowercase() }))
                .map { SelectOption(it.id, it.name, res.getString(foodCategoryLabel(it.category))) },
            draft.foodIds.toSet(),
            multiple = true,
            onDismiss = { picking = false },
            onDone = { picked -> picking = false; edit { d -> d.copy(foodIds = d.foodIds.filter { it in picked } + picked.filterNot { it in d.foodIds }) } },
            onCreate = { name -> picking = false; actions.createFood(name) },
        )
    }
    TimeField(stringResource(R.string.entry_time), draft.time.localTime, !state.locked, { picked -> edit { it.copy(time = it.time.with(time = picked)) } })
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        FieldLabel(stringResource(R.string.meal_size))
        SegmentedPicker(listOf("SNACK", "SMALL", "LARGE").map { it to stringResource(mealSizeLabel(it)) }, draft.size, { size -> if (!state.locked) edit { it.copy(size = size) } })
    }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        FieldLabel(stringResource(R.string.meal_preparation))
        ChipGroup {
            for (option in listOf(null) + Rules.MEAL_PREPARATIONS.sortedBy { PREPARATION_ORDER.indexOf(it) }) {
                ChoiceChip(stringResource(preparationLabel(option)), draft.preparation == option, { if (!state.locked) edit { it.copy(preparation = option) } }, tone = Tone.Orange)
            }
        }
        Text(stringResource(R.string.meal_preparation_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    NoteField(draft.comment, state) { text -> edit { it.copy(comment = text) } }
}

private val PREPARATION_ORDER = listOf("FRESH", "LEFTOVER", "PROCESSED", "EATING_OUT")

// ---- Medication ----------------------------------------------------------------------------

@Composable
private fun MedicationFields(
    draft: MedicationDraft,
    state: EntryUiState,
    actions: EntryActions,
    zone: ZoneId,
    edit: ((MedicationDraft) -> MedicationDraft) -> Unit,
) {
    val medications = state.catalog?.medications.orEmpty()
    val selected = medications.firstOrNull { it.id == draft.medicationId }
    var picking by remember { mutableStateOf(false) }
    PickerField(
        stringResource(R.string.kind_medication), selected?.name ?: stringResource(R.string.select_choose), { picking = true },
        enabled = !state.locked, error = issueText(state.issues, Issue.MedicationMissing),
    )
    if (picking && !state.locked) {
        SearchSelectDialog(
            stringResource(R.string.kind_medication),
            medications.filter { it.isActive || it.id == draft.medicationId }.sortedWith(compareBy({ it.sortOrder }, { it.name.lowercase() })).map { SelectOption(it.id, it.name) },
            setOfNotNull(draft.medicationId),
            multiple = false,
            onDismiss = { picking = false },
            onDone = { picked ->
                picking = false
                val id = picked.firstOrNull()
                val med = medications.firstOrNull { it.id == id }
                // The usual dose comes from the catalogue, as in the web app; the person changes it as needed.
                edit { d -> d.copy(medicationId = id, dose = med?.defaultDose?.let(::plainNumber) ?: d.dose) }
            },
            onCreate = { name -> picking = false; actions.createMedication(name) },
        )
    }
    LabeledField(
        stringResource(R.string.medication_dose), draft.dose, { text -> edit { it.copy(dose = text) } },
        suffix = selected?.unit, number = true, enabled = !state.locked, error = issueText(state.issues, Issue.DoseInvalid),
    )
    TimeField(stringResource(R.string.entry_time), draft.time.localTime, !state.locked, { picked -> edit { it.copy(time = it.time.with(time = picked)) } })
    countsAlready(state.standing, draft.medicationId, draft.time.timestamp(zone))?.let { intake ->
        val past = intake.timestamp <= state.now
        Notice(
            stringResource(if (past) R.string.standing_counts_already else R.string.standing_will_count, timeText(LocalTime.parse(intake.time))), Tone.Yellow, TablerIcons.InfoCircle,
            text = stringResource(if (past) R.string.standing_counts_already_text else R.string.standing_will_count_text),
        )
    }
    NoteField(draft.comment, state) { text -> edit { it.copy(comment = text) } }
}

// ---- Tags ----------------------------------------------------------------------------------

@Composable
private fun TagFields(draft: TagDraft, state: EntryUiState, actions: EntryActions, edit: ((TagDraft) -> TagDraft) -> Unit) {
    val res = LocalResources.current
    val tags = state.catalog?.tags.orEmpty()
    var picking by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        FieldLabel(stringResource(R.string.tags_title))
        ChipGroup {
            for (id in draft.tagIds) {
                val tag = tags.firstOrNull { it.id == id }
                val saved = id in state.savedKeys
                ChoiceChip(
                    listOfNotNull(tag?.name ?: "?", stringResource(R.string.entry_saved_mark).takeIf { saved }).joinToString(" · "),
                    true,
                    { if (!state.locked && !saved && !state.editing) edit { it.copy(tagIds = it.tagIds - id) } },
                    tone = DomainTones.tagCategory(tag?.category ?: "OTHER"),
                )
            }
        }
        SubtleButton(stringResource(if (state.editing) R.string.tags_change else R.string.tags_pick), { picking = true }, icon = TablerIcons.Plus)
        issueText(state.issues, Issue.TagsMissing)?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
    if (picking && !state.locked) {
        SearchSelectDialog(
            stringResource(R.string.tags_title),
            tags.filter { it.isActive || it.id in draft.tagIds }
                .sortedWith(compareBy({ CATEGORY_ORDER.indexOf(it.category) }, { it.sortOrder }, { it.name.lowercase() }))
                .map { SelectOption(it.id, it.name, res.getString(tagCategoryLabel(it.category))) },
            draft.tagIds.toSet(),
            multiple = !state.editing,
            onDismiss = { picking = false },
            onDone = { picked ->
                picking = false
                edit { d -> d.copy(tagIds = (d.tagIds.filter { it in picked || it in state.savedKeys } + picked.filterNot { it in d.tagIds })) }
            },
            onCreate = if (state.editing) null else { name -> picking = false; actions.createTag(name) },
        )
    }
    SwitchRow(stringResource(R.string.tags_with_time), draft.withTime, { checked -> edit { it.copy(withTime = checked) } }, enabled = !state.locked)
    if (draft.withTime) {
        TimeField(stringResource(R.string.entry_time), draft.time.localTime, !state.locked, { picked -> edit { it.copy(time = it.time.with(time = picked)) } })
    }
    NoteField(draft.comment, state) { text -> edit { it.copy(comment = text) } }
}

private val CATEGORY_ORDER = listOf("TRIGGER", "ACTIVITY", "ENVIRONMENT", "SYMPTOM", "OTHER")

// ---- Night ---------------------------------------------------------------------------------

@Composable
private fun NightFields(draft: NightDraft, state: EntryUiState, edit: ((NightDraft) -> NightDraft) -> Unit) {
    val locale = currentLocale
    val evening = LocalDate.parse(draft.evening)
    if (!state.editing) {
        val last = state.date.minusDays(1)
        // In app terms "last night" ended this morning; the stored date is its evening (as in the web app).
        SegmentedPicker(
            listOf(last to stringResource(R.string.night_last), state.date to stringResource(R.string.night_this)),
            evening,
            { picked -> if (!state.locked) edit { it.copy(evening = picked.toString()) } },
        )
    }
    Text(
        stringResource(R.string.night_hint, formatDateShort(evening, locale), formatDateShort(evening.plusDays(1), locale)),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    TimeField(stringResource(R.string.night_wake_time), LocalTime.parse(draft.time), !state.locked, { picked -> edit { it.copy(time = picked.format(EntryTime.HH_MM)) } })
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        FieldLabel(stringResource(R.string.night_drink_volume))
        ChipGroup {
            for (ml in listOf(0, 100, 150, 200, 300)) {
                val selected = (draft.volume.toIntOrNull() ?: 0) == ml
                ChoiceChip(if (ml == 0) "–" else stringResource(R.string.unit_ml, "$ml"), selected, { if (!state.locked) edit { it.copy(volume = if (ml == 0) "" else "$ml") } }, tone = Tone.Indigo)
            }
        }
        LabeledField(
            stringResource(R.string.night_own_volume), draft.volume, { text -> edit { it.copy(volume = text) } }, suffix = "ml", integer = true, enabled = !state.locked,
            error = issueText(state.issues, Issue.NightVolumeRange),
        )
    }
    NoteField(draft.comment, state) { text -> edit { it.copy(comment = text) } }
}

// ---- Symptoms ------------------------------------------------------------------------------

@Composable
private fun SymptomFields(draft: SymptomDraft, state: EntryUiState, zone: ZoneId, edit: ((SymptomDraft) -> SymptomDraft) -> Unit) {
    val res = LocalResources.current
    val symptoms = state.catalog?.symptoms.orEmpty()
    val severities = listOf(null, stringResource(R.string.severity_1), stringResource(R.string.severity_2), stringResource(R.string.severity_3))
    if (state.editing) {
        var picking by remember { mutableStateOf(false) }
        val (id, severity) = draft.picked.entries.firstOrNull()?.toPair() ?: (null to 2)
        PickerField(stringResource(R.string.kind_symptom), symptomName(symptoms.firstOrNull { it.id == id }, res), { picking = true }, enabled = !state.locked)
        if (picking && !state.locked) {
            SearchSelectDialog(
                stringResource(R.string.kind_symptom),
                symptoms.filter { it.isActive || it.id == id }.sortedWith(compareBy({ Rules.ORGAN_SYSTEMS.indexOf(it.organSystem) }, { it.sortOrder }))
                    .map { SelectOption(it.id, symptomName(it, res), res.getString(organLabel(it.organSystem))) },
                setOfNotNull(id),
                multiple = false,
                onDismiss = { picking = false },
                onDone = { picked -> picking = false; picked.firstOrNull()?.let { newId -> edit { it.copy(picked = mapOf(newId to severity)) } } },
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            FieldLabel(stringResource(R.string.symptom_severity))
            SegmentedPicker((1..3).map { it to severities[it]!! }, severity, { level -> if (!state.locked && id != null) edit { it.copy(picked = mapOf(id to level)) } })
        }
    } else {
        Text(stringResource(R.string.symptom_pick_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val groups = Rules.ORGAN_SYSTEMS.mapNotNull { organ ->
            symptoms.filter { it.organSystem == organ && (it.isActive || (draft.picked[it.id] ?: 0) > 0) }.sortedBy { it.sortOrder }
                .takeIf { it.isNotEmpty() }?.let { organ to it }
        }
        for ((organ, items) in groups) {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                SectionLabel(stringResource(organLabel(organ)))
                ChipGroup {
                    for (symptom in items) {
                        val level = draft.picked[symptom.id] ?: 0
                        val saved = symptom.id in state.savedKeys
                        SeverityChip(
                            symptomName(symptom, res), level, DomainTones.organ(organ),
                            onClick = if (state.locked || saved) null else ({ edit { it.copy(picked = it.picked + (symptom.id to (level + 1) % 4)) } }),
                            severityLabel = { severities[it] },
                        )
                    }
                }
            }
        }
        issueText(state.issues, Issue.SymptomsMissing)?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        TimeField(stringResource(R.string.symptom_onset), draft.time.localTime, !state.locked, { picked -> edit { it.copy(time = it.time.with(time = picked)) } }, Modifier.weight(1f))
        LabeledField(
            stringResource(R.string.symptom_duration), draft.duration, { text -> edit { it.copy(duration = text) } }, Modifier.weight(1f),
            suffix = "min", integer = true, enabled = !state.locked, error = issueText(state.issues, Issue.DurationRange),
        )
    }
    SwitchRow(stringResource(R.string.symptom_time_approx), draft.approximate, { checked -> edit { it.copy(approximate = checked) } }, enabled = !state.locked)
    if (state.episodes.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            FieldLabel(stringResource(R.string.symptom_episode))
            ChipGroup {
                ChoiceChip(stringResource(R.string.symptom_no_episode), draft.episodeId == null, { if (!state.locked) edit { it.copy(episodeId = null) } })
                for (episode in state.episodes.sortedBy { it.startTime }) {
                    val start = java.time.Instant.ofEpochMilli(episode.startTime).atZone(zone).toLocalTime()
                    ChoiceChip("${timeText(start)} · ${stringResource(gradeLabel(episode.grade))}", draft.episodeId == episode.id, {
                        if (!state.locked) edit { it.copy(episodeId = episode.id) }
                    }, tone = DomainTones.grade(episode.grade))
                }
            }
        }
    }
    NoteField(draft.comment, state) { text -> edit { it.copy(comment = text) } }
}

// ---- Reaction ------------------------------------------------------------------------------

@Composable
private fun ReactionFields(draft: ReactionDraft, state: EntryUiState, edit: ((ReactionDraft) -> ReactionDraft) -> Unit) {
    val res = LocalResources.current
    val locale = currentLocale
    val catalog: CatalogDto? = state.catalog
    var endDatePicker by remember { mutableStateOf(false) }
    TimeField(stringResource(R.string.reaction_start), draft.start.localTime, !state.locked, { picked -> edit { it.copy(start = it.start.with(time = picked)) } })
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        TimeField(
            stringResource(R.string.reaction_end), draft.end?.localTime, !state.locked,
            { picked ->
                edit { d ->
                    // Like the web app: an end before the start lies on the next day – unless a date was chosen.
                    val date = d.end?.localDate ?: if (picked < d.start.localTime) d.start.localDate.plusDays(1) else d.start.localDate
                    d.copy(end = EntryTime(date.toString(), picked.format(EntryTime.HH_MM), d.end?.original))
                }
            },
            Modifier.weight(1f),
            empty = stringResource(R.string.reaction_ongoing),
            error = issueText(state.issues, Issue.EndBeforeStart),
        )
        PickerField(
            stringResource(R.string.reaction_end_date),
            draft.end?.let { formatDateShort(it.localDate, locale) } ?: "–",
            { endDatePicker = true },
            Modifier.weight(1f),
            icon = TablerIcons.Calendar,
            enabled = !state.locked && draft.end != null,
        )
    }
    if (draft.end != null && !state.locked) {
        SubtleButton(stringResource(R.string.reaction_clear_end), { edit { it.copy(end = null) } }, icon = TablerIcons.X)
    }
    if (endDatePicker && draft.end != null) {
        io.github.kaleb233.mcas.ui.components.DatePickerDialog(draft.end.localDate, state.today, { endDatePicker = false }) { picked ->
            endDatePicker = false
            edit { d -> d.copy(end = d.end?.with(date = picked)) }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        FieldLabel(stringResource(R.string.reaction_grade))
        SegmentedPicker((1..4).map { it to "$it" }, draft.grade, { grade -> if (!state.locked) edit { it.copy(grade = grade) } }, tone = DomainTones::grade)
        Text(stringResource(gradeLabel(draft.grade)), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        Text(stringResource(gradeHint(draft.grade)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (draft.grade >= 4) {
        Notice(stringResource(R.string.reaction_emergency_title), Tone.Red, TablerIcons.Phone, text = stringResource(R.string.reaction_emergency_text), filled = true)
    }
    if (Rules.discussWithDoctor(draft.grade, emptyList())) {
        DoctorBadge(stringResource(R.string.reaction_doctor))
        Notice(
            stringResource(R.string.reaction_lab_title), Tone.Red, TablerIcons.FirstAidKit,
            lines = listOf(
                stringResource(R.string.reaction_lab_1), stringResource(R.string.reaction_lab_2),
                stringResource(R.string.reaction_lab_3), stringResource(R.string.reaction_lab_4),
            ),
        )
    }
    // Suspects: offered from the 24 hours before, chosen only by the person (ADR 0008/0012).
    val foods = catalog?.foods.orEmpty().associateBy { it.id }
    val tags = catalog?.tags.orEmpty().associateBy { it.id }
    var pickFoods by remember { mutableStateOf(false) }
    var pickTags by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        FieldLabel(stringResource(R.string.reaction_suspects))
        Text(stringResource(R.string.reaction_suspects_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ChipGroup {
            for (suspect in state.suspects) {
                val selected = if (suspect.isFood) suspect.id in draft.foodIds else suspect.id in draft.tagIds
                val name = if (suspect.isFood) foods[suspect.id]?.name else tags[suspect.id]?.name
                val flag = if (suspect.isFood && foods[suspect.id]?.isHistamineRich == true) stringResource(R.string.reaction_flag_histamine) else null
                ChoiceChip(
                    listOfNotNull(name ?: "?", flag, stringResource(R.string.unit_hours_before, suspect.hoursBefore)).joinToString(" · "),
                    selected,
                    {
                        if (!state.locked) edit { d ->
                            if (suspect.isFood) d.copy(foodIds = if (selected) d.foodIds - suspect.id else d.foodIds + suspect.id)
                            else d.copy(tagIds = if (selected) d.tagIds - suspect.id else d.tagIds + suspect.id)
                        }
                    },
                    tone = if (suspect.isFood) Tone.Orange else Tone.Teal,
                )
            }
            val offered = state.suspects.map { it.id }.toSet()
            for (id in draft.foodIds.filterNot { it in offered }) {
                ChoiceChip(foods[id]?.name ?: "?", true, { if (!state.locked) edit { it.copy(foodIds = it.foodIds - id) } }, tone = Tone.Orange)
            }
            for (id in draft.tagIds.filterNot { it in offered }) {
                ChoiceChip(tags[id]?.name ?: "?", true, { if (!state.locked) edit { it.copy(tagIds = it.tagIds - id) } }, tone = Tone.Teal)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            SubtleButton(stringResource(R.string.reaction_more_foods), { pickFoods = true }, icon = TablerIcons.Plus)
            SubtleButton(stringResource(R.string.reaction_more_tags), { pickTags = true }, icon = TablerIcons.Plus)
        }
        issueText(state.issues, Issue.SuspectsTooMany)?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
    if (pickFoods && !state.locked) {
        SearchSelectDialog(
            stringResource(R.string.meal_foods),
            foods.values.sortedBy { it.name.lowercase() }.map { SelectOption(it.id, it.name, res.getString(foodCategoryLabel(it.category))) }
                .sortedBy { it.group },
            draft.foodIds.toSet(), multiple = true, onDismiss = { pickFoods = false },
            onDone = { picked -> pickFoods = false; edit { it.copy(foodIds = it.foodIds.filter { id -> id in picked } + picked.filterNot { id -> id in it.foodIds }) } },
        )
    }
    if (pickTags && !state.locked) {
        SearchSelectDialog(
            stringResource(R.string.tags_title),
            tags.values.filter { it.category != "SYMPTOM" }.sortedWith(compareBy({ CATEGORY_ORDER.indexOf(it.category) }, { it.name.lowercase() }))
                .map { SelectOption(it.id, it.name, res.getString(tagCategoryLabel(it.category))) },
            draft.tagIds.toSet(), multiple = true, onDismiss = { pickTags = false },
            onDone = { picked -> pickTags = false; edit { it.copy(tagIds = it.tagIds.filter { id -> id in picked } + picked.filterNot { id -> id in it.tagIds }) } },
        )
    }
    NoteField(draft.comment, state) { text -> edit { it.copy(comment = text) } }
}

// ---- Vitals --------------------------------------------------------------------------------

@Composable
private fun VitalFields(draft: VitalDraft, state: EntryUiState, edit: ((VitalDraft) -> VitalDraft) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        FieldLabel(stringResource(R.string.vitals_position))
        SegmentedPicker(listOf("SUPINE", "SITTING", "STANDING").map { it to stringResource(positionLabel(it)) }, draft.position, { position ->
            if (!state.locked) edit { it.copy(position = position) }
        })
    }
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        LabeledField(
            stringResource(R.string.vitals_heart_rate), draft.heartRate, { text -> edit { it.copy(heartRate = text) } }, Modifier.weight(1f),
            suffix = "/min", integer = true, enabled = !state.locked, error = issueText(state.issues, Issue.HeartRateRange),
        )
        TimeField(stringResource(R.string.entry_time), draft.time.localTime, !state.locked, { picked -> edit { it.copy(time = it.time.with(time = picked)) } }, Modifier.weight(1f))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        LabeledField(
            stringResource(R.string.vitals_systolic), draft.systolic, { text -> edit { it.copy(systolic = text) } }, Modifier.weight(1f),
            integer = true, enabled = !state.locked, error = issueText(state.issues, Issue.SystolicRange),
        )
        LabeledField(
            stringResource(R.string.vitals_diastolic), draft.diastolic, { text -> edit { it.copy(diastolic = text) } }, Modifier.weight(1f),
            integer = true, enabled = !state.locked, error = issueText(state.issues, Issue.DiastolicRange),
        )
    }
    LabeledField(
        stringResource(R.string.vitals_spo2), draft.spo2, { text -> edit { it.copy(spo2 = text) } }, suffix = "%", integer = true,
        enabled = !state.locked, error = issueText(state.issues, Issue.Spo2Range),
    )
    issueText(state.issues, Issue.VitalsNeedOne, Issue.BloodPressurePair)?.let {
        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
    NoteField(draft.comment, state) { text -> edit { it.copy(comment = text) } }
}
