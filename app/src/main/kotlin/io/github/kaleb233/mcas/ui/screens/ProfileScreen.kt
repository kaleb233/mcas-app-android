package io.github.kaleb233.mcas.ui.screens

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.mcas.core.Rules
import com.mcas.core.api.ProfileContactDto
import com.mcas.core.api.ProfileDiagnosisDto
import com.mcas.core.api.ProfileDoctorDto
import com.mcas.core.api.ProfileInput
import com.mcas.core.api.ProfileIntoleranceDto
import com.mcas.core.api.ProfileMedicationDto
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.designsystem.component.CardTitle
import io.github.kaleb233.mcas.designsystem.component.ChipGroup
import io.github.kaleb233.mcas.designsystem.component.ChoiceChip
import io.github.kaleb233.mcas.designsystem.component.ConnectionBanner
import io.github.kaleb233.mcas.designsystem.component.DialogCard
import io.github.kaleb233.mcas.designsystem.component.FieldLabel
import io.github.kaleb233.mcas.designsystem.component.LabeledField
import io.github.kaleb233.mcas.designsystem.component.McasCard
import io.github.kaleb233.mcas.designsystem.component.McasTopBar
import io.github.kaleb233.mcas.designsystem.component.Notice
import io.github.kaleb233.mcas.designsystem.component.OutlineButton
import io.github.kaleb233.mcas.designsystem.component.PickerField
import io.github.kaleb233.mcas.designsystem.component.PrimaryButton
import io.github.kaleb233.mcas.designsystem.component.SegmentedPicker
import io.github.kaleb233.mcas.designsystem.component.SubtleButton
import io.github.kaleb233.mcas.designsystem.component.SwitchRow
import io.github.kaleb233.mcas.designsystem.component.TonalButton
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.McasTheme
import io.github.kaleb233.mcas.designsystem.theme.Spacing
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.ui.components.DatePickerDialog
import io.github.kaleb233.mcas.ui.currentLocale
import io.github.kaleb233.mcas.ui.formatDate
import io.github.kaleb233.mcas.ui.problemText
import io.github.kaleb233.mcas.ui.profile.FieldProblem
import io.github.kaleb233.mcas.ui.profile.NEW_CONTACT
import io.github.kaleb233.mcas.ui.profile.NEW_DIAGNOSIS
import io.github.kaleb233.mcas.ui.profile.NEW_DOCTOR
import io.github.kaleb233.mcas.ui.profile.NEW_INTOLERANCE
import io.github.kaleb233.mcas.ui.profile.NEW_MEDICATION
import io.github.kaleb233.mcas.ui.profile.ProfileEditorState
import io.github.kaleb233.mcas.ui.profile.ProfileField
import io.github.kaleb233.mcas.ui.profile.ProfileIssue
import io.github.kaleb233.mcas.ui.profile.emergencyMedsFromCatalog
import io.github.kaleb233.mcas.ui.profile.intolerancesFromFoods
import java.time.LocalDate

/** What the profile page can do; the view model provides them, previews leave them empty. */
data class ProfileActions(
    val back: () -> Unit = {},
    val edit: ((ProfileInput) -> ProfileInput) -> Unit = {},
    val takeOverMedications: () -> Unit = {},
    val takeOverFoods: () -> Unit = {},
    val save: () -> Unit = {},
    val discard: () -> Unit = {},
    val keepEditing: () -> Unit = {},
    val retry: () -> Unit = {},
)

private val EARLIEST: LocalDate = LocalDate.parse(Rules.Profile.EARLIEST_DATE)

/**
 * The profile behind the emergency card (ADR 0015): sections as in the web app's form, everything typed by the person.
 * The catalogue only lends names (never a dose); save and cancel stay pinned at the bottom of the long form.
 */
@Composable
fun ProfileScreen(
    state: ProfileEditorState,
    modifier: Modifier = Modifier,
    scroll: ScrollState = rememberScrollState(),
    actions: ProfileActions = ProfileActions(),
) {
    val res = LocalResources.current
    val draft = state.draft
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        McasTopBar(stringResource(R.string.profile_title), onBack = actions.back, backLabel = stringResource(R.string.action_back))
        when {
            draft == null -> Unit
            !state.online -> ConnectionBanner(stringResource(R.string.offline_banner), action = stringResource(R.string.action_retry), onAction = actions.retry)
            state.loadProblem != null ->
                ConnectionBanner(problemText(state.loadProblem, res).title, action = stringResource(R.string.action_retry), onAction = actions.retry)
        }
        Column(
            Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = Spacing.md, vertical = Spacing.xs),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            when {
                draft == null && (state.loadProblem != null || !state.online) -> {
                    Notice(stringResource(R.string.card_offline_title), Tone.Yellow, TablerIcons.WifiOff, text = stringResource(R.string.profile_offline_text))
                    state.loadProblem?.let { problem ->
                        Text(problemText(problem, res, offline = !state.online).title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    OutlineButton(stringResource(R.string.action_retry), actions.retry, icon = TablerIcons.Refresh)
                }
                draft == null -> Text(stringResource(R.string.label_loading), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> Form(draft, state, actions)
            }
        }
        if (draft != null) BottomBar(state, actions)
    }
    if (state.confirmingDiscard) {
        Dialog(onDismissRequest = actions.keepEditing) { DiscardDialog(state.unknown, actions) }
    }
}

@Composable
private fun Form(draft: ProfileInput, state: ProfileEditorState, actions: ProfileActions) {
    val enabled = !state.locked
    val issues = state.issues
    fun edit(change: (ProfileInput) -> ProfileInput) = actions.edit(change)

    Text(stringResource(R.string.profile_hint), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

    Block(stringResource(R.string.profile_person)) {
        LabeledField(
            stringResource(R.string.profile_name), draft.name.orEmpty(), { value -> edit { it.copy(name = value) } },
            enabled = enabled, error = issueText(issues, ProfileField.Name),
        )
        DateField(stringResource(R.string.profile_birth_date), draft.birthDate, state.today, enabled, issueText(issues, ProfileField.BirthDate)) { date ->
            edit { it.copy(birthDate = date) }
        }
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            FieldLabel(stringResource(R.string.profile_blood_type))
            ChipGroup {
                ChoiceChip(
                    stringResource(R.string.profile_blood_type_none), draft.bloodType == null, { edit { it.copy(bloodType = null) } },
                    tone = Tone.Gray, enabled = enabled,
                )
                for (type in Rules.Profile.BLOOD_TYPES) {
                    ChoiceChip(type.replace('-', '−'), draft.bloodType == type, { edit { it.copy(bloodType = type) } }, enabled = enabled)
                }
            }
            Hint(stringResource(R.string.profile_blood_type_hint))
        }
    }

    Block(stringResource(R.string.profile_diagnoses), stringResource(R.string.profile_diagnoses_hint)) {
        Rows(
            draft.diagnoses, Rules.Profile.MAX_DIAGNOSES, stringResource(R.string.profile_add_diagnosis), enabled,
            onAdd = { edit { it.copy(diagnoses = it.diagnoses + NEW_DIAGNOSIS) } },
            onRemove = { index -> edit { it.copy(diagnoses = it.diagnoses.without(index)) } },
        ) { index, item ->
            fun update(change: (ProfileDiagnosisDto) -> ProfileDiagnosisDto) =
                edit { it.copy(diagnoses = it.diagnoses.change(index, change)) }
            LabeledField(
                stringResource(R.string.profile_diagnosis), item.text, { value -> update { it.copy(text = value) } },
                enabled = enabled, singleLine = false, error = issueText(issues, ProfileField.DiagnosisText, index),
            )
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                FieldLabel(stringResource(R.string.profile_status))
                SegmentedPicker(
                    Rules.Profile.DIAGNOSIS_STATUSES.map { it to stringResource(statusLabel(it)) },
                    item.status,
                    { status -> update { it.copy(status = status) } },
                    enabled = enabled,
                )
            }
            LabeledField(
                stringResource(R.string.profile_since), item.since.orEmpty(), { value -> update { it.copy(since = value) } },
                enabled = enabled, error = issueText(issues, ProfileField.DiagnosisSince, index),
            )
        }
    }

    Block(stringResource(R.string.profile_emergency_meds), stringResource(R.string.profile_emergency_meds_hint)) {
        Rows(
            draft.emergencyMeds, Rules.Profile.MAX_EMERGENCY_MEDS, stringResource(R.string.profile_add_medication), enabled,
            onAdd = { edit { it.copy(emergencyMeds = it.emergencyMeds + NEW_MEDICATION) } },
            onRemove = { index -> edit { it.copy(emergencyMeds = it.emergencyMeds.without(index)) } },
        ) { index, item ->
            fun update(change: (ProfileMedicationDto) -> ProfileMedicationDto) =
                edit { it.copy(emergencyMeds = it.emergencyMeds.change(index, change)) }
            LabeledField(
                stringResource(R.string.profile_med_name), item.name, { value -> update { it.copy(name = value) } },
                enabled = enabled, singleLine = false, error = issueText(issues, ProfileField.MedicationName, index),
            )
            LabeledField(
                stringResource(R.string.profile_dose), item.dose.orEmpty(), { value -> update { it.copy(dose = value) } },
                enabled = enabled, error = issueText(issues, ProfileField.Dose, index),
            )
            LabeledField(
                stringResource(R.string.profile_instructions), item.instructions.orEmpty(), { value -> update { it.copy(instructions = value) } },
                enabled = enabled, singleLine = false, error = issueText(issues, ProfileField.Instructions, index),
            )
        }
        val room = Rules.Profile.MAX_EMERGENCY_MEDS - draft.emergencyMeds.size
        val fromCatalog = state.catalog?.let { emergencyMedsFromCatalog(it, draft.emergencyMeds).size }?.coerceAtMost(room) ?: 0
        if (enabled && fromCatalog > 0) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SubtleButton(pluralStringResource(R.plurals.profile_from_catalog, fromCatalog, fromCatalog), actions.takeOverMedications, icon = TablerIcons.Pill)
                Hint(stringResource(R.string.profile_from_catalog_hint))
            }
        }
    }

    Block(stringResource(R.string.profile_plan), stringResource(R.string.profile_plan_hint)) {
        LabeledField(
            null, draft.emergencyPlan.orEmpty(), { value -> edit { it.copy(emergencyPlan = value) } },
            enabled = enabled, singleLine = false, minLines = 3, error = issueText(issues, ProfileField.Plan),
        )
        LabeledField(
            stringResource(R.string.profile_plan_author), draft.emergencyPlanAuthor.orEmpty(), { value -> edit { it.copy(emergencyPlanAuthor = value) } },
            enabled = enabled, error = issueText(issues, ProfileField.PlanAuthor),
        )
        DateField(stringResource(R.string.profile_plan_date), draft.emergencyPlanDate, state.today, enabled, issueText(issues, ProfileField.PlanDate)) { date ->
            edit { it.copy(emergencyPlanDate = date) }
        }
    }

    Block(stringResource(R.string.profile_intolerances), stringResource(R.string.profile_intolerances_hint)) {
        Rows(
            draft.intolerances, Rules.Profile.MAX_INTOLERANCES, stringResource(R.string.profile_add_intolerance), enabled,
            onAdd = { edit { it.copy(intolerances = it.intolerances + NEW_INTOLERANCE) } },
            onRemove = { index -> edit { it.copy(intolerances = it.intolerances.without(index)) } },
        ) { index, item ->
            fun update(change: (ProfileIntoleranceDto) -> ProfileIntoleranceDto) =
                edit { it.copy(intolerances = it.intolerances.change(index, change)) }
            LabeledField(
                stringResource(R.string.profile_substance), item.substance, { value -> update { it.copy(substance = value) } },
                enabled = enabled, singleLine = false, error = issueText(issues, ProfileField.Substance, index),
            )
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                FieldLabel(stringResource(R.string.profile_kind))
                ChipGroup {
                    for (kind in Rules.Profile.INTOLERANCE_KINDS) {
                        ChoiceChip(stringResource(kindLabel(kind)), item.kind == kind, { update { it.copy(kind = kind) } }, enabled = enabled)
                    }
                }
            }
            LabeledField(
                stringResource(R.string.profile_reaction), item.reaction.orEmpty(), { value -> update { it.copy(reaction = value) } },
                enabled = enabled, singleLine = false, error = issueText(issues, ProfileField.Reaction, index),
            )
            SwitchRow(stringResource(R.string.profile_severe), item.severe, { severe -> update { it.copy(severe = severe) } }, enabled = enabled)
        }
        val room = Rules.Profile.MAX_INTOLERANCES - draft.intolerances.size
        val fromFoods = state.catalog?.let { intolerancesFromFoods(it, draft.intolerances).size }?.coerceAtMost(room) ?: 0
        if (enabled && fromFoods > 0) {
            SubtleButton(pluralStringResource(R.plurals.profile_from_foods, fromFoods, fromFoods), actions.takeOverFoods, icon = TablerIcons.ToolsKitchen2)
        }
    }

    Block(stringResource(R.string.profile_anesthesia), stringResource(R.string.profile_anesthesia_hint)) {
        LabeledField(
            null, draft.anesthesiaNotes.orEmpty(), { value -> edit { it.copy(anesthesiaNotes = value) } },
            enabled = enabled, singleLine = false, minLines = 2, error = issueText(issues, ProfileField.Anesthesia),
        )
    }

    Block(stringResource(R.string.profile_contacts)) {
        Rows(
            draft.contacts, Rules.Profile.MAX_CONTACTS, stringResource(R.string.profile_add_contact), enabled,
            onAdd = { edit { it.copy(contacts = it.contacts + NEW_CONTACT) } },
            onRemove = { index -> edit { it.copy(contacts = it.contacts.without(index)) } },
        ) { index, item ->
            fun update(change: (ProfileContactDto) -> ProfileContactDto) =
                edit { it.copy(contacts = it.contacts.change(index, change)) }
            LabeledField(
                stringResource(R.string.profile_name), item.name, { value -> update { it.copy(name = value) } },
                enabled = enabled, error = issueText(issues, ProfileField.ContactName, index),
            )
            LabeledField(
                stringResource(R.string.profile_relation), item.relation.orEmpty(), { value -> update { it.copy(relation = value) } },
                enabled = enabled, error = issueText(issues, ProfileField.Relation, index),
            )
            LabeledField(
                stringResource(R.string.profile_phone), item.phone, { value -> update { it.copy(phone = value) } },
                enabled = enabled, phone = true, leadingIcon = TablerIcons.Phone, error = issueText(issues, ProfileField.ContactPhone, index),
            )
        }
    }

    Block(stringResource(R.string.profile_doctors)) {
        Rows(
            draft.doctors, Rules.Profile.MAX_DOCTORS, stringResource(R.string.profile_add_doctor), enabled,
            onAdd = { edit { it.copy(doctors = it.doctors + NEW_DOCTOR) } },
            onRemove = { index -> edit { it.copy(doctors = it.doctors.without(index)) } },
        ) { index, item ->
            fun update(change: (ProfileDoctorDto) -> ProfileDoctorDto) =
                edit { it.copy(doctors = it.doctors.change(index, change)) }
            LabeledField(
                stringResource(R.string.profile_name), item.name, { value -> update { it.copy(name = value) } },
                enabled = enabled, error = issueText(issues, ProfileField.DoctorName, index),
            )
            LabeledField(
                stringResource(R.string.profile_specialty), item.specialty.orEmpty(), { value -> update { it.copy(specialty = value) } },
                enabled = enabled, error = issueText(issues, ProfileField.Specialty, index),
            )
            LabeledField(
                stringResource(R.string.profile_phone), item.phone.orEmpty(), { value -> update { it.copy(phone = value) } },
                enabled = enabled, phone = true, leadingIcon = TablerIcons.Phone, error = issueText(issues, ProfileField.DoctorPhone, index),
            )
            LabeledField(
                stringResource(R.string.profile_address), item.address.orEmpty(), { value -> update { it.copy(address = value) } },
                enabled = enabled, singleLine = false, error = issueText(issues, ProfileField.Address, index),
            )
        }
    }

    Block(stringResource(R.string.profile_notes)) {
        if (state.standalone) Hint(stringResource(R.string.profile_regular_meds_hint))
        LabeledField(
            null, draft.notes.orEmpty(), { value -> edit { it.copy(notes = value) } },
            enabled = enabled, singleLine = false, minLines = 3, error = issueText(issues, ProfileField.Notes),
        )
    }
}

/** A section of the form: a card with its title and the web app's hint below it. */
@Composable
private fun Block(title: String, hint: String? = null, content: @Composable ColumnScope.() -> Unit) {
    McasCard {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            CardTitle(title)
            if (hint != null) Hint(hint)
        }
        content()
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/**
 * The rows of a list with "remove" under each and "add" below them; at the limit of `Rules.Profile` the add button
 * gives way to the limit. While saving nothing can be added or removed.
 */
@Composable
private fun <T> Rows(
    items: List<T>,
    max: Int,
    addLabel: String,
    enabled: Boolean,
    onAdd: () -> Unit,
    onRemove: (Int) -> Unit,
    row: @Composable (index: Int, item: T) -> Unit,
) {
    items.forEachIndexed { index, item ->
        if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            row(index, item)
            if (enabled) {
                SubtleButton(
                    stringResource(R.string.profile_remove), { onRemove(index) },
                    Modifier.align(Alignment.End), icon = TablerIcons.Trash, tone = Tone.Red,
                )
            }
        }
    }
    when {
        !enabled -> Unit
        items.size < max -> TonalButton(addLabel, onAdd, icon = TablerIcons.Plus)
        else -> Hint(stringResource(R.string.issue_too_many, max))
    }
}

/** A date from 1900 until today, optional: the picker can also remove it. */
@Composable
private fun DateField(label: String, value: String?, today: LocalDate, enabled: Boolean, error: String?, onChange: (String?) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val date = value?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    PickerField(label, date?.let { formatDate(it, currentLocale) } ?: value ?: "–", { open = true }, icon = TablerIcons.Calendar, enabled = enabled, error = error)
    if (open) {
        DatePickerDialog(date, today, { open = false }, earliest = EARLIEST, onClear = { open = false; onChange(null) }) { picked ->
            open = false
            onChange(picked.toString())
        }
    }
}

/** Problems of the last save, the unknown outcome or the fields to check; cancel and save below. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BottomBar(state: ProfileEditorState, actions: ProfileActions) {
    val res = LocalResources.current
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.md, vertical = Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                when {
                    state.unknown -> Notice(stringResource(R.string.save_unknown_title), Tone.Yellow, TablerIcons.AlertCircle, text = stringResource(R.string.save_unknown_text))
                    state.problem != null -> {
                        val text = problemText(state.problem, res, writing = true)
                        Notice(text.title, Tone.Red, TablerIcons.AlertCircle, text = text.text)
                    }
                    state.issues.isNotEmpty() -> Notice(
                        stringResource(R.string.profile_issues), Tone.Red, TablerIcons.AlertCircle,
                        lines = sectionsOf(state.issues).map { res.getString(it) },
                    )
                }
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    OutlineButton(stringResource(R.string.action_cancel), actions.back)
                    val label = when {
                        state.saving -> stringResource(R.string.action_saving)
                        state.unknown -> stringResource(R.string.action_send_again)
                        else -> stringResource(R.string.profile_save)
                    }
                    PrimaryButton(label, actions.save, enabled = !state.saving && state.dirty)
                }
            }
        }
    }
}

/** "Discard changes?" – the card of the dialog, also drawn on its own for the screenshots. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DiscardDialog(unknown: Boolean, actions: ProfileActions, modifier: Modifier = Modifier) {
    val red = McasTheme.tone(Tone.Red)
    DialogCard(
        stringResource(R.string.profile_discard_title),
        stringResource(if (unknown) R.string.profile_discard_unknown_text else R.string.profile_discard_text),
        modifier,
        icon = TablerIcons.AlertTriangle,
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs, Alignment.End), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            TextButton(actions.keepEditing) { Text(stringResource(R.string.profile_keep_editing)) }
            TextButton(actions.discard, colors = ButtonDefaults.textButtonColors(contentColor = red.text)) { Text(stringResource(R.string.profile_discard)) }
        }
    }
}

@Composable
private fun issueText(issues: Set<ProfileIssue>, field: ProfileField, index: Int = -1): String? {
    val issue = issues.firstOrNull { it.field == field && it.index == index } ?: return null
    return when (issue.problem) {
        FieldProblem.Missing -> stringResource(R.string.profile_issue_required)
        FieldProblem.TooLong -> stringResource(R.string.issue_comment, field.max)
        FieldProblem.Date -> stringResource(R.string.profile_issue_date, formatDate(EARLIEST, currentLocale))
    }
}

/** The sections that hold [issues], in the order of the form. */
private fun sectionsOf(issues: Set<ProfileIssue>): List<Int> =
    issues.map { it.field }.sortedBy { it.ordinal }.map(::sectionOf).distinct()

private fun sectionOf(field: ProfileField): Int = when (field) {
    ProfileField.Name, ProfileField.BirthDate -> R.string.profile_person
    ProfileField.DiagnosisText, ProfileField.DiagnosisSince -> R.string.profile_diagnoses
    ProfileField.MedicationName, ProfileField.Dose, ProfileField.Instructions -> R.string.profile_emergency_meds
    ProfileField.Plan, ProfileField.PlanAuthor, ProfileField.PlanDate -> R.string.profile_plan
    ProfileField.Substance, ProfileField.Reaction -> R.string.profile_intolerances
    ProfileField.Anesthesia -> R.string.profile_anesthesia
    ProfileField.ContactName, ProfileField.Relation, ProfileField.ContactPhone -> R.string.profile_contacts
    ProfileField.DoctorName, ProfileField.Specialty, ProfileField.DoctorPhone, ProfileField.Address -> R.string.profile_doctors
    ProfileField.Notes -> R.string.profile_notes
}

private fun statusLabel(status: String): Int =
    if (status == "SUSPECTED") R.string.profile_status_suspected else R.string.profile_status_confirmed

private fun kindLabel(kind: String): Int = when (kind) {
    "DRUG" -> R.string.profile_kind_drug
    "EXCIPIENT" -> R.string.profile_kind_excipient
    "FOOD" -> R.string.profile_kind_food
    else -> R.string.profile_kind_other
}

private fun <T> List<T>.change(index: Int, change: (T) -> T): List<T> = mapIndexed { i, item -> if (i == index) change(item) else item }

private fun <T> List<T>.without(index: Int): List<T> = filterIndexed { i, _ -> i != index }
