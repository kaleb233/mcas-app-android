package io.github.kaleb233.mcas.ui.standing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import com.mcas.core.Rules
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.designsystem.component.ConfirmDeleteButton
import io.github.kaleb233.mcas.designsystem.component.FieldLabel
import io.github.kaleb233.mcas.designsystem.component.LabeledField
import io.github.kaleb233.mcas.designsystem.component.Notice
import io.github.kaleb233.mcas.designsystem.component.PickerField
import io.github.kaleb233.mcas.designsystem.component.SegmentedPicker
import io.github.kaleb233.mcas.designsystem.component.SheetSurface
import io.github.kaleb233.mcas.designsystem.component.SubtleButton
import io.github.kaleb233.mcas.designsystem.component.SwitchRow
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.Spacing
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.ui.LocalClock24
import io.github.kaleb233.mcas.ui.components.DayField
import io.github.kaleb233.mcas.ui.components.Hint
import io.github.kaleb233.mcas.ui.components.SaveNotices
import io.github.kaleb233.mcas.ui.components.SearchSelectDialog
import io.github.kaleb233.mcas.ui.components.SelectOption
import io.github.kaleb233.mcas.ui.components.SheetButtons
import io.github.kaleb233.mcas.ui.components.TimesField
import io.github.kaleb233.mcas.ui.components.attention
import io.github.kaleb233.mcas.ui.currentLocale
import io.github.kaleb233.mcas.ui.formatDate
import io.github.kaleb233.mcas.ui.formatDateShort
import java.time.LocalDate

/** How doses, times and plans read on this phone. */
@Composable
fun standingTexts(): StandingTexts = StandingTexts(LocalResources.current, currentLocale, LocalClock24.current)

// ---- The intakes of a day --------------------------------------------------------------------

data class IntakeActions(
    val edit: (time: String, (IntakeDraft) -> IntakeDraft) -> Unit = { _, _ -> },
    val save: () -> Unit = {},
    val close: () -> Unit = {},
    val pause: () -> Unit = {},
)

/** What was different about the planned intakes of one medication: each time with its own choice. */
@Composable
fun IntakeSheet(state: IntakeUiState, actions: IntakeActions, modifier: Modifier = Modifier) {
    val locale = currentLocale
    val texts = standingTexts()
    val medication = state.catalog?.medications?.firstOrNull { it.id == state.medicationId }
    val title = medication?.name ?: if (state.catalog == null) stringResource(R.string.standing_title) else "?"
    SheetSurface(
        title + " · " + formatDateShort(state.date, locale),
        actions.close,
        modifier,
        closeLabel = stringResource(R.string.action_close),
        attention = attention(state.unknown, state.outdated, state.problem, state.loadProblem),
        actions = { SheetButtons(stringResource(R.string.action_save), state.saving, state.unknown, !state.intakes.isNullOrEmpty(), actions.close, actions.save) },
    ) {
        SaveNotices(state.unknown, state.outdated, state.problem, state.loadProblem)
        val intakes = state.intakes
        when {
            intakes == null -> if (state.loadProblem == null) Hint(stringResource(R.string.label_loading))
            intakes.isEmpty() -> Hint(stringResource(R.string.standing_none_that_day))
            else -> Hint(stringResource(R.string.standing_note_hint))
        }
        for (draft in intakes.orEmpty()) {
            val time = draft.intake.time
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                FieldLabel(listOfNotNull(texts.time(time), texts.dose(draft.intake.plannedDose, medication?.unit)).joinToString(" · "))
                SegmentedPicker(
                    listOf(
                        IntakeChoice.Planned to stringResource(R.string.standing_as_planned_one),
                        IntakeChoice.Skipped to stringResource(R.string.standing_skipped),
                        IntakeChoice.Other to stringResource(R.string.standing_other_dose),
                    ),
                    draft.choice,
                    { choice -> actions.edit(time) { it.copy(choice = choice) } },
                    tone = { if (it == IntakeChoice.Planned) Tone.Teal else Tone.Orange },
                    enabled = !state.locked,
                )
                if (draft.choice == IntakeChoice.Other) {
                    LabeledField(
                        stringResource(R.string.standing_dose_taken), draft.dose, { text -> actions.edit(time) { it.copy(dose = text) } },
                        suffix = medication?.unit, number = true, enabled = !state.locked,
                        error = stringResource(R.string.issue_dose).takeIf { state.checked && draft.invalid },
                    )
                }
            }
        }
        if (state.running && intakes.orEmpty().any { it.intake.trialId == null }) {
            SubtleButton(stringResource(R.string.standing_pause), actions.pause, enabled = state.canPause, icon = TablerIcons.CalendarPause)
        }
    }
}

// ---- Pausing and ending ----------------------------------------------------------------------

data class PauseActions(val setOpen: (Boolean) -> Unit = {}, val setDay: (LocalDate) -> Unit = {}, val save: () -> Unit = {}, val close: () -> Unit = {})

/** Pauses or ends a medication; what goes with it is said before. */
@Composable
fun PauseSheet(state: PauseUiState, actions: PauseActions, modifier: Modifier = Modifier) {
    val locale = currentLocale
    val texts = standingTexts()
    val medication = state.catalog?.medications?.firstOrNull { it.id == state.medication?.medicationId }
    val name = medication?.name ?: "…"
    SheetSurface(
        stringResource(if (state.ending) R.string.standing_end_title else R.string.standing_pause_title, name),
        actions.close,
        modifier,
        closeLabel = stringResource(R.string.action_close),
        attention = attention(state.unknown, state.outdated, state.problem, state.loadProblem),
        actions = {
            val save = stringResource(if (state.ending) R.string.standing_end_now else if (state.off) R.string.action_save else R.string.standing_pause_now)
            SheetButtons(save, state.saving, state.unknown, state.medication != null || state.unknown, actions.close, actions.save)
        },
    ) {
        SaveNotices(state.unknown, state.outdated, state.problem, state.loadProblem)
        if (!state.ending && state.comesBack) {
            SegmentedPicker(
                listOf(false to stringResource(R.string.standing_pause_day), true to stringResource(R.string.standing_off_open)), state.open, actions.setOpen,
                enabled = !state.locked,
            )
            if (!state.open) {
                DayField(
                    stringResource(R.string.standing_resume_on), state.day, state.today.plusDays(1), state.latest ?: state.today.plusYears(1), !state.locked,
                    { actions.setDay(it) }, hint = stringResource(R.string.standing_resume_on_hint),
                )
            }
        }
        Text(
            stringResource(if (state.ending) R.string.standing_end_hint else if (state.off) R.string.standing_off_hint else R.string.standing_pause_hint),
            style = MaterialTheme.typography.bodyMedium,
        )
        if (state.dropped.isNotEmpty()) {
            Notice(
                stringResource(R.string.standing_dropped), Tone.Yellow, TablerIcons.AlertTriangle,
                lines = state.dropped.map { stringResource(R.string.standing_next, formatDate(LocalDate.parse(it.startDate), locale), texts.plan(it, medication?.unit)) },
            )
        }
        Hint(stringResource(R.string.standing_discuss))
    }
}

// ---- The form of a phase ---------------------------------------------------------------------

data class PhaseActions(
    val edit: ((PhaseDraft) -> PhaseDraft) -> Unit = {},
    val pickMedication: (String) -> Unit = {},
    val createMedication: (String) -> Unit = {},
    val save: () -> Unit = {},
    val delete: () -> Unit = {},
    val close: () -> Unit = {},
)

/** Sets up a medication, corrects a phase, or changes dose and times from a day on. */
@Composable
fun PhaseSheet(state: PhaseUiState, actions: PhaseActions, modifier: Modifier = Modifier) {
    val title = when (state.mode) {
        PhaseMode.New -> stringResource(R.string.standing_new)
        PhaseMode.Edit -> stringResource(R.string.standing_edit)
        PhaseMode.Change -> stringResource(R.string.standing_change)
    }
    // The form is longer than the screen: what keeps it from being saved comes into sight.
    val marked = remember { BringIntoViewRequester() }
    val first = IN_ORDER.firstOrNull { it in state.issues }
    LaunchedEffect(state.issues) { if (first != null) marked.bringIntoView() }
    val mark = { issue: PhaseIssue -> if (issue == first) Modifier.bringIntoViewRequester(marked) else Modifier }
    SheetSurface(
        title,
        actions.close,
        modifier,
        closeLabel = stringResource(R.string.action_close),
        attention = attention(state.unknown, state.outdated, state.problem, state.loadProblem) ?: (state.confirmingDelete || state.over).takeIf { it },
        actions = {
            SheetButtons(
                stringResource(R.string.action_save), state.saving, state.unknown, state.draft != null, actions.close, actions.save,
                left = if (state.mode != PhaseMode.Edit || state.unknown || state.phase == null) {
                    null
                } else {
                    { ConfirmDeleteButton(stringResource(R.string.action_delete), stringResource(R.string.action_really_delete), actions.delete, confirming = state.confirmingDelete, onAsk = actions.delete) }
                },
            )
        },
    ) {
        SaveNotices(state.unknown, state.outdated, state.problem, state.loadProblem)
        if (state.over) Notice(stringResource(R.string.standing_over), Tone.Yellow, TablerIcons.InfoCircle, text = stringResource(R.string.standing_over_text))
        if (state.confirmingDelete) Notice(stringResource(R.string.standing_delete_title), Tone.Yellow, TablerIcons.AlertTriangle, text = stringResource(R.string.standing_delete_hint))
        val draft = state.draft ?: return@SheetSurface
        when (state.mode) {
            PhaseMode.New -> Unit
            PhaseMode.Edit -> Hint(stringResource(R.string.standing_edit_hint))
            PhaseMode.Change -> Hint(stringResource(R.string.standing_change_hint) + " " + stringResource(R.string.standing_discuss))
        }
        MedicationField(draft, state, actions, mark)
        Days(draft, state, actions.edit, mark)
        Plan(draft, state, actions.edit, mark)
        LabeledField(
            stringResource(R.string.entry_note), draft.comment, { text -> actions.edit { it.copy(comment = text) } }, mark(PhaseIssue.CommentTooLong),
            singleLine = false, minLines = 2, enabled = !state.locked,
            error = stringResource(R.string.issue_comment, Rules.COMMENT_MAX).takeIf { PhaseIssue.CommentTooLong in state.issues },
        )
    }
}

/** The fields that can be marked, from top to bottom. */
private val IN_ORDER = listOf(
    PhaseIssue.MedicationMissing, PhaseIssue.EndBeforeStart, PhaseIssue.DoseInvalid, PhaseIssue.TimesMissing, PhaseIssue.EveryDaysRange, PhaseIssue.TimesPerDayRange,
    PhaseIssue.RampUpRange, PhaseIssue.CommentTooLong,
)

@Composable
private fun MedicationField(draft: PhaseDraft, state: PhaseUiState, actions: PhaseActions, mark: (PhaseIssue) -> Modifier) {
    val medications = state.catalog?.medications.orEmpty()
    var picking by remember { mutableStateOf(false) }
    val enabled = !state.locked && state.mode == PhaseMode.New
    PickerField(
        stringResource(R.string.kind_medication), medications.firstOrNull { it.id == draft.medicationId }?.name ?: stringResource(R.string.select_choose), { picking = true },
        mark(PhaseIssue.MedicationMissing), enabled = enabled, error = stringResource(R.string.issue_medication).takeIf { PhaseIssue.MedicationMissing in state.issues },
    )
    if (picking && enabled) {
        SearchSelectDialog(
            stringResource(R.string.kind_medication),
            medications.filter { it.isActive || it.id == draft.medicationId }.sortedWith(compareBy({ it.sortOrder }, { it.name.lowercase() })).map { SelectOption(it.id, it.name) },
            setOfNotNull(draft.medicationId),
            multiple = false,
            onDismiss = { picking = false },
            onDone = { picked -> picking = false; picked.firstOrNull()?.let(actions.pickMedication) },
            onCreate = { name -> picking = false; actions.createMedication(name) },
        )
    }
}

/** From when to when. A change starts within its phase; what is planned for later may lie ahead. */
@Composable
private fun Days(draft: PhaseDraft, state: PhaseUiState, edit: ((PhaseDraft) -> PhaseDraft) -> Unit, mark: (PhaseIssue) -> Modifier) {
    val changing = state.mode == PhaseMode.Change
    val phase = state.phase
    val ahead = state.today.plusYears(2)
    val phaseEnd = phase?.endDate?.let(LocalDate::parse)
    DayField(
        stringResource(if (changing) R.string.standing_change_from else R.string.standing_start), draft.startDate,
        if (changing && phase != null) LocalDate.parse(phase.startDate).plusDays(1) else null, phaseEnd.takeIf { changing } ?: ahead, !state.locked,
        { day -> edit { it.copy(start = day.toString()) } },
        hint = if (state.mode == PhaseMode.New) stringResource(R.string.standing_start_hint) else null,
    )
    DayField(
        stringResource(if (changing) R.string.standing_change_until else R.string.standing_end), draft.endDate, draft.startDate, ahead, !state.locked,
        { day -> edit { it.copy(end = day.toString()) } },
        mark(PhaseIssue.EndBeforeStart),
        empty = stringResource(if (changing) R.string.standing_for_good else R.string.standing_open_end),
        hint = when (state.mode) {
            PhaseMode.New -> stringResource(R.string.standing_end_day_hint)
            PhaseMode.Edit -> null
            PhaseMode.Change -> stringResource(R.string.standing_change_until_hint)
        },
        error = stringResource(R.string.issue_end_before_start).takeIf { PhaseIssue.EndBeforeStart in state.issues },
        onClear = { edit { it.copy(end = null) } },
    )
}

/** Dose, times and rhythm, whether they count by themselves, and the ramp-up. */
@Composable
private fun Plan(draft: PhaseDraft, state: PhaseUiState, edit: ((PhaseDraft) -> PhaseDraft) -> Unit, mark: (PhaseIssue) -> Modifier) {
    val unit = state.catalog?.medications?.firstOrNull { it.id == draft.medicationId }?.unit
    val enabled = !state.locked
    fun range(issue: PhaseIssue) = issue in state.issues
    LabeledField(
        stringResource(R.string.standing_dose), draft.dose, { text -> edit { it.copy(dose = text) } }, mark(PhaseIssue.DoseInvalid), suffix = unit, number = true, enabled = enabled,
        error = stringResource(R.string.issue_dose).takeIf { range(PhaseIssue.DoseInvalid) },
    )
    TimesField(
        stringResource(R.string.standing_times_title), draft.times, enabled, stringResource(R.string.standing_times_missing).takeIf { range(PhaseIssue.TimesMissing) },
        { change -> edit { it.copy(times = change(it.times)) } }, mark(PhaseIssue.TimesMissing),
    )
    LabeledField(
        stringResource(R.string.standing_rhythm), draft.everyDays, { text -> edit { it.copy(everyDays = text) } }, mark(PhaseIssue.EveryDaysRange), integer = true, enabled = enabled,
        error = stringResource(R.string.issue_range, Rules.EVERY_DAYS.first, Rules.EVERY_DAYS.last).takeIf { range(PhaseIssue.EveryDaysRange) },
    )
    if (state.mode != PhaseMode.Change && canCount(state.phase, draft.endDate, state.today)) {
        // Correcting is about the whole phase: without the switch, nothing it has counted so far is left.
        val counted = state.phase.let { it != null && it.countsFrom != 0L }
        SwitchRow(
            stringResource(R.string.standing_counts_switch), draft.counts, { on -> edit { it.copy(counts = on) } },
            description = stringResource(if (counted) R.string.standing_counts_whole else R.string.standing_counts_hint), enabled = enabled,
        )
        if (counted && !draft.counts) {
            Notice(stringResource(R.string.standing_uncount), Tone.Yellow, TablerIcons.AlertTriangle, text = stringResource(R.string.standing_uncount_text))
        }
    }
    if (!state.counting && draft.times.isEmpty()) {
        LabeledField(
            stringResource(R.string.standing_times_per_day), draft.timesPerDay, { text -> edit { it.copy(timesPerDay = text) } }, mark(PhaseIssue.TimesPerDayRange), integer = true, enabled = enabled,
            error = stringResource(R.string.issue_range, Rules.INTAKES_PER_DAY.first, Rules.INTAKES_PER_DAY.last).takeIf { range(PhaseIssue.TimesPerDayRange) },
        )
    }
    LabeledField(
        stringResource(R.string.standing_ramp_up), draft.rampUp, { text -> edit { it.copy(rampUp = text) } }, mark(PhaseIssue.RampUpRange), integer = true, enabled = enabled,
        hint = stringResource(R.string.standing_ramp_up_hint),
        error = stringResource(R.string.issue_range, Rules.RAMP_UP_DAYS.first, Rules.RAMP_UP_DAYS.last).takeIf { range(PhaseIssue.RampUpRange) },
    )
}
