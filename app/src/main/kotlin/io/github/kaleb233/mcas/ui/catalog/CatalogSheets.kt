package io.github.kaleb233.mcas.ui.catalog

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
import com.mcas.core.Rules
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.designsystem.component.ChipGroup
import io.github.kaleb233.mcas.designsystem.component.ChoiceChip
import io.github.kaleb233.mcas.designsystem.component.ConfirmDeleteButton
import io.github.kaleb233.mcas.designsystem.component.FieldLabel
import io.github.kaleb233.mcas.designsystem.component.LabeledField
import io.github.kaleb233.mcas.designsystem.component.Notice
import io.github.kaleb233.mcas.designsystem.component.OutlineButton
import io.github.kaleb233.mcas.designsystem.component.PickerField
import io.github.kaleb233.mcas.designsystem.component.PrimaryButton
import io.github.kaleb233.mcas.designsystem.component.SheetSurface
import io.github.kaleb233.mcas.designsystem.component.SwitchRow
import io.github.kaleb233.mcas.designsystem.component.TonalButton
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.DomainTones
import io.github.kaleb233.mcas.designsystem.theme.Spacing
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.ui.SYMPTOM_LABELS
import io.github.kaleb233.mcas.ui.components.FoodsField
import io.github.kaleb233.mcas.ui.components.MealPreparationField
import io.github.kaleb233.mcas.ui.components.MealSizeField
import io.github.kaleb233.mcas.ui.components.SearchSelectDialog
import io.github.kaleb233.mcas.ui.components.SelectOption
import io.github.kaleb233.mcas.ui.entry.EntryTime
import io.github.kaleb233.mcas.ui.entry.TimeField
import io.github.kaleb233.mcas.ui.foodCategoryLabel
import io.github.kaleb233.mcas.ui.medicationKindLabel
import io.github.kaleb233.mcas.ui.organLabel
import io.github.kaleb233.mcas.ui.problemText
import io.github.kaleb233.mcas.ui.symptomName
import io.github.kaleb233.mcas.ui.tagCategoryLabel
import io.github.kaleb233.mcas.ui.toleranceLabel
import java.time.LocalTime

/** What a catalogue sheet can do; the view model provides them, previews leave them empty. */
data class CatalogSheetActions(
    val edit: ((ItemDraft) -> ItemDraft) -> Unit = {},
    val save: () -> Unit = {},
    val delete: () -> Unit = {},
    val archive: () -> Unit = {},
    val close: () -> Unit = {},
    val createFood: (String) -> Unit = {},
)

/** The sheet of one catalogue entry: its fields, problems, and save/delete at the bottom. */
@Composable
fun CatalogSheet(state: CatalogItemState, actions: CatalogSheetActions, modifier: Modifier = Modifier) {
    val res = LocalResources.current
    val title = if (state.type == CatalogType.UsualMeals) {
        stringResource(if (state.editing) R.string.usual_meal_one else R.string.usual_meals_add)
    } else {
        stringResource(state.type.title) + " · " + stringResource(if (state.editing) R.string.entry_edit else R.string.catalog_item_new)
    }
    SheetSurface(
        title,
        actions.close,
        modifier,
        closeLabel = stringResource(R.string.action_close),
        attention = (state.unknown || state.inUse || state.missing).takeIf { it } ?: state.problem,
        actions = { Buttons(state, actions) },
    ) {
        when {
            state.unknown -> Notice(stringResource(R.string.save_unknown_title), Tone.Yellow, TablerIcons.AlertCircle, text = stringResource(R.string.save_unknown_text))
            state.inUse -> {
                Notice(stringResource(R.string.error_in_use), Tone.Yellow, TablerIcons.Archive)
                if (state.draft?.active == true) TonalButton(stringResource(R.string.catalog_archive), actions.archive, icon = TablerIcons.Archive, tone = Tone.Yellow)
            }
            else -> state.problem?.let { problem ->
                val text = problemText(problem, res, writing = true)
                Notice(text.title, Tone.Red, TablerIcons.AlertCircle, text = text.text)
            }
        }
        if (state.missing) Notice(stringResource(R.string.catalog_missing), Tone.Red, TablerIcons.AlertCircle)
        val enabled = !state.locked
        when (val draft = state.draft) {
            null -> Unit
            is FoodItemDraft -> FoodFields(draft, state, enabled) { change -> actions.edit { if (it is FoodItemDraft) change(it) else it } }
            is MedicationItemDraft -> MedicationFields(draft, state, enabled) { change -> actions.edit { if (it is MedicationItemDraft) change(it) else it } }
            is TagItemDraft -> TagFields(draft, state, enabled) { change -> actions.edit { if (it is TagItemDraft) change(it) else it } }
            is ContainerItemDraft -> ContainerFields(draft, state, enabled) { change -> actions.edit { if (it is ContainerItemDraft) change(it) else it } }
            is SymptomItemDraft -> SymptomFields(draft, state, enabled) { change -> actions.edit { if (it is SymptomItemDraft) change(it) else it } }
            is UsualMealItemDraft -> UsualMealFields(draft, state, enabled, actions.createFood) { change -> actions.edit { if (it is UsualMealItemDraft) change(it) else it } }
        }
        state.draft?.takeUnless { it is UsualMealItemDraft }?.let { draft ->
            SwitchRow(stringResource(R.string.catalog_active), draft.active, { active -> actions.edit { it.withActive(active) } }, enabled = enabled)
        }
    }
}

/** Delete on the left, cancel and save on the right; with a very large font they wrap onto a second line. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Buttons(state: CatalogItemState, actions: CatalogSheetActions) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        if (state.editing && !state.unknown && !state.missing && !state.inUse) {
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

@Composable
private fun issueText(issues: Set<ItemIssue>, vararg wanted: ItemIssue): String? {
    val issue = wanted.firstOrNull { it in issues } ?: return null
    return when (issue) {
        ItemIssue.NameMissing -> stringResource(R.string.issue_name)
        ItemIssue.NameTooLong -> stringResource(R.string.issue_comment, Rules.NAME_MAX)
        ItemIssue.TextTooLong -> stringResource(R.string.issue_comment, Rules.COMMENT_MAX)
        ItemIssue.VolumeRange -> stringResource(R.string.issue_volume, Rules.CONTAINER_VOLUME_ML.first, Rules.CONTAINER_VOLUME_ML.last)
        ItemIssue.DoseInvalid -> stringResource(R.string.issue_dose)
        ItemIssue.UnitMissing -> stringResource(R.string.issue_unit)
        ItemIssue.TimeMissing -> stringResource(R.string.issue_time)
        ItemIssue.FoodsMissing -> stringResource(R.string.usual_meal_foods_missing)
        ItemIssue.FoodsTooMany -> stringResource(R.string.issue_too_many, Rules.MAX_MEAL_FOODS)
    }
}

@Composable
private fun NameField(name: String, state: CatalogItemState, enabled: Boolean, placeholder: String? = null, hint: String? = null, onChange: (String) -> Unit) {
    LabeledField(
        stringResource(R.string.catalog_name), name, onChange, enabled = enabled, placeholder = placeholder, hint = hint,
        error = issueText(state.issues, ItemIssue.NameMissing, ItemIssue.NameTooLong),
    )
}

/** One of a fixed set of values as chips (categories, tolerances, organ systems). */
@Composable
private fun <T> Choices(label: String, options: List<Pair<T, String>>, selected: T, enabled: Boolean, tone: (T) -> Tone, onPick: (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        FieldLabel(label)
        ChipGroup {
            for ((value, text) in options) ChoiceChip(text, value == selected, { if (enabled) onPick(value) }, tone = tone(value))
        }
    }
}

// ---- Usual meals ---------------------------------------------------------------------------

@Composable
private fun UsualMealFields(
    draft: UsualMealItemDraft, state: CatalogItemState, enabled: Boolean, createFood: (String) -> Unit, edit: ((UsualMealItemDraft) -> UsualMealItemDraft) -> Unit,
) {
    NameField(draft.name, state, enabled, placeholder = stringResource(R.string.usual_meal_name_hint)) { name -> edit { it.copy(name = name) } }
    TimeField(
        stringResource(R.string.usual_meal_time), draft.time?.let(LocalTime::parse), enabled, { picked -> edit { it.copy(time = picked.format(EntryTime.HH_MM)) } },
        error = issueText(state.issues, ItemIssue.TimeMissing),
    )
    FoodsField(
        draft.foodIds, state.catalog?.foods.orEmpty(), !enabled, issueText(state.issues, ItemIssue.FoodsMissing, ItemIssue.FoodsTooMany),
        onChange = { change -> edit { it.copy(foodIds = change(it.foodIds)) } }, onCreate = createFood,
    )
    MealSizeField(draft.size, !enabled) { size -> edit { it.copy(size = size) } }
    MealPreparationField(draft.preparation, !enabled) { preparation -> edit { it.copy(preparation = preparation) } }
    if (state.editing) {
        Text(stringResource(R.string.usual_meal_change_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ---- Foods ---------------------------------------------------------------------------------

@Composable
private fun FoodFields(draft: FoodItemDraft, state: CatalogItemState, enabled: Boolean, edit: ((FoodItemDraft) -> FoodItemDraft) -> Unit) {
    NameField(draft.name, state, enabled) { name -> edit { it.copy(name = name) } }
    Choices(
        stringResource(R.string.catalog_category), Rules.FOOD_CATEGORIES.map { it to stringResource(foodCategoryLabel(it)) }, draft.category, enabled,
        { Tone.Orange },
    ) { category -> edit { it.copy(category = category) } }
    // Chips, not equal segments: "unknown" keeps its width in every language and font size.
    Choices(
        stringResource(R.string.food_histamine_level),
        (listOf<Int?>(null) + Rules.HISTAMINE_LEVEL.map { it.toInt() }).map { it to (it?.toString() ?: stringResource(R.string.food_histamine_unknown)) },
        draft.histamineLevel, enabled, { Tone.Orange },
    ) { level -> edit { it.copy(histamineLevel = level) } }
    Column {
        FieldLabel(stringResource(R.string.food_flags))
        SwitchRow(stringResource(R.string.food_histamine_rich), draft.histamineRich, { value -> edit { it.copy(histamineRich = value) } }, enabled = enabled)
        SwitchRow(stringResource(R.string.food_liberator), draft.liberator, { value -> edit { it.copy(liberator = value) } }, enabled = enabled)
        SwitchRow(stringResource(R.string.food_dao_blocker), draft.daoBlocker, { value -> edit { it.copy(daoBlocker = value) } }, enabled = enabled)
        SwitchRow(stringResource(R.string.food_protein_rich), draft.proteinRich, { value -> edit { it.copy(proteinRich = value) } }, enabled = enabled)
    }
    Choices(
        stringResource(R.string.food_tolerance), Rules.TOLERANCES.map { it to stringResource(toleranceLabel(it)) }, draft.tolerance, enabled,
        DomainTones::tolerance,
    ) { tolerance -> edit { it.copy(tolerance = tolerance) } }
    // ADR 0008/0012: the tolerance is the person's own judgement; the app never sets or suggests it.
    Text(stringResource(R.string.food_tolerance_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    LabeledField(
        stringResource(R.string.food_notes), draft.notes, { notes -> edit { it.copy(notes = notes) } }, singleLine = false, minLines = 2, enabled = enabled,
        error = issueText(state.issues, ItemIssue.TextTooLong),
    )
}

// ---- Medications ---------------------------------------------------------------------------

@Composable
private fun MedicationFields(draft: MedicationItemDraft, state: CatalogItemState, enabled: Boolean, edit: ((MedicationItemDraft) -> MedicationItemDraft) -> Unit) {
    NameField(draft.name, state, enabled) { name -> edit { it.copy(name = name) } }
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        LabeledField(
            stringResource(R.string.medication_default_dose), draft.dose, { dose -> edit { it.copy(dose = dose) } }, Modifier.weight(1f),
            number = true, enabled = enabled, error = issueText(state.issues, ItemIssue.DoseInvalid),
        )
        LabeledField(
            stringResource(R.string.medication_unit), draft.unit, { unit -> edit { it.copy(unit = unit) } }, Modifier.weight(1f),
            enabled = enabled, error = issueText(state.issues, ItemIssue.UnitMissing),
        )
    }
    Choices(
        stringResource(R.string.medication_kind),
        listOf<String?>(null).plus(Rules.MEDICATION_KINDS).map { it to stringResource(medicationKindLabel(it)) },
        draft.kind, enabled, { Tone.Grape },
    ) { kind -> edit { it.copy(kind = kind) } }
    LabeledField(stringResource(R.string.medication_brand), draft.brand, { brand -> edit { it.copy(brand = brand) } }, enabled = enabled)
    LabeledField(
        stringResource(R.string.medication_excipients), draft.excipients, { text -> edit { it.copy(excipients = text) } },
        singleLine = false, minLines = 2, enabled = enabled, hint = stringResource(R.string.medication_excipients_hint),
        error = issueText(state.issues, ItemIssue.TextTooLong),
    )
    SwitchRow(stringResource(R.string.medication_as_needed), draft.asNeeded, { value -> edit { it.copy(asNeeded = value) } }, enabled = enabled)
}

// ---- Tags ----------------------------------------------------------------------------------

@Composable
private fun TagFields(draft: TagItemDraft, state: CatalogItemState, enabled: Boolean, edit: ((TagItemDraft) -> TagItemDraft) -> Unit) {
    val res = LocalResources.current
    NameField(draft.name, state, enabled) { name -> edit { it.copy(name = name) } }
    Choices(
        stringResource(R.string.catalog_category), Rules.TAG_CATEGORIES.map { it to stringResource(tagCategoryLabel(it)) }, draft.category, enabled,
        DomainTones::tagCategory,
    ) { category -> edit { it.copy(category = category) } }
    if (draft.category == "SYMPTOM") {
        val symptoms = state.catalog?.symptoms.orEmpty()
        var picking by remember { mutableStateOf(false) }
        val current = symptoms.firstOrNull { it.id == draft.symptomDefId }
        PickerField(
            stringResource(R.string.tag_maps_to_symptom),
            current?.let { symptomName(it, res) } ?: stringResource(R.string.tag_no_symptom),
            { picking = true },
            enabled = enabled,
        )
        Text(stringResource(R.string.tag_maps_to_symptom_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (picking) {
            val options = Rules.ORGAN_SYSTEMS.flatMap { organ ->
                symptoms.filter { it.organSystem == organ && (it.isActive || it.id == draft.symptomDefId) }
                    .map { SelectOption(it.id, symptomName(it, res), group = res.getString(organLabel(organ))) }
            }
            SearchSelectDialog(
                stringResource(R.string.tag_maps_to_symptom), options, setOfNotNull(draft.symptomDefId), multiple = false,
                onDismiss = { picking = false },
                onDone = { picked ->
                    picking = false
                    edit { it.copy(symptomDefId = picked.firstOrNull()) }
                },
            )
        }
    }
}

// ---- Containers ----------------------------------------------------------------------------

@Composable
private fun ContainerFields(draft: ContainerItemDraft, state: CatalogItemState, enabled: Boolean, edit: ((ContainerItemDraft) -> ContainerItemDraft) -> Unit) {
    NameField(draft.name, state, enabled) { name -> edit { it.copy(name = name) } }
    LabeledField(
        stringResource(R.string.container_volume), draft.volume, { volume -> edit { it.copy(volume = volume) } },
        number = true, integer = true, enabled = enabled, error = issueText(state.issues, ItemIssue.VolumeRange),
    )
}

// ---- Symptoms ------------------------------------------------------------------------------

@Composable
private fun SymptomFields(draft: SymptomItemDraft, state: CatalogItemState, enabled: Boolean, edit: ((SymptomItemDraft) -> SymptomItemDraft) -> Unit) {
    val builtIn = draft.seedKey != null
    NameField(
        draft.name, state, enabled,
        placeholder = draft.seedKey?.let(SYMPTOM_LABELS::get)?.let { stringResource(it) },
        hint = if (builtIn) stringResource(R.string.symptom_built_in_hint) else null,
    ) { name -> edit { it.copy(name = name) } }
    Choices(
        stringResource(R.string.symptom_organ_system), Rules.ORGAN_SYSTEMS.map { it to stringResource(organLabel(it)) }, draft.organSystem, enabled,
        DomainTones::organ,
    ) { organ -> edit { it.copy(organSystem = organ) } }
}
