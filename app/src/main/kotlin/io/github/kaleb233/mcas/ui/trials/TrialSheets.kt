package io.github.kaleb233.mcas.ui.trials

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.mcas.core.Rules
import com.mcas.core.api.ChallengeSafetyDto
import com.mcas.core.api.TrialCheckDto
import com.mcas.core.api.TrialDto
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.designsystem.component.ChipGroup
import io.github.kaleb233.mcas.designsystem.component.ChoiceChip
import io.github.kaleb233.mcas.designsystem.component.ConfirmDeleteButton
import io.github.kaleb233.mcas.designsystem.component.FieldLabel
import io.github.kaleb233.mcas.designsystem.component.LabeledField
import io.github.kaleb233.mcas.designsystem.component.NavRow
import io.github.kaleb233.mcas.designsystem.component.Notice
import io.github.kaleb233.mcas.designsystem.component.OutlineButton
import io.github.kaleb233.mcas.designsystem.component.PickerField
import io.github.kaleb233.mcas.designsystem.component.SheetSurface
import io.github.kaleb233.mcas.designsystem.component.SubtleButton
import io.github.kaleb233.mcas.designsystem.component.SwitchRow
import io.github.kaleb233.mcas.designsystem.component.TonalButton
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
import io.github.kaleb233.mcas.ui.entry.EntryTime
import io.github.kaleb233.mcas.ui.entry.TimeField
import io.github.kaleb233.mcas.ui.foodCategoryLabel
import io.github.kaleb233.mcas.ui.formatDateShort
import io.github.kaleb233.mcas.ui.formatTime
import io.github.kaleb233.mcas.ui.standing.standingTexts
import java.time.LocalDate
import java.time.LocalTime

/** How trials and what came of them read on this phone. */
@Composable
fun trialTexts(): TrialTexts = TrialTexts(LocalResources.current, currentLocale, LocalClock24.current)

@Composable
private fun shortDate(day: LocalDate): String = formatDateShort(day, currentLocale)

@Composable
private fun clock(time: String): String = formatTime(LocalTime.parse(time), LocalClock24.current, currentLocale)

/**
 * A severe reaction, or one of airways or circulation, that goes with what is tried (ADR 0008): only after talking to a
 * doctor. While it is being tried, the advice is to stop; one that was planned before does not begin. [stage] is that of the
 * trial it is about, if there is one already. With [onConfirm] the person has to confirm before they start: exactly what is
 * shown, so with anything else the switch is off again. [brief] where the page of the trial says the rest.
 */
@Composable
fun TrialSafety(
    safety: ChallengeSafetyDto,
    stage: SafetyStage? = null,
    brief: Boolean = false,
    confirmedFor: List<String>? = null,
    enabled: Boolean = true,
    onConfirm: ((List<String>?) -> Unit)? = null,
) {
    // One that does not begin always says why, also after another trial was confirmed or the entry was put right.
    if (stage != SafetyStage.Held && (!safety.required || safety.confirmed && onConfirm == null)) return
    val texts = trialTexts()
    val running = stage == SafetyStage.Stop || stage == SafetyStage.Before
    val (title, text) = when (stage) {
        SafetyStage.Stop -> R.string.trial_safety_stop to R.string.trial_safety_stop_text
        SafetyStage.Before -> R.string.trial_safety_before to R.string.trial_safety_before_text
        SafetyStage.Held -> R.string.trial_safety_held to if (brief) R.string.trial_safety_held_brief else R.string.trial_safety_held_text
        null -> R.string.trial_safety_title to R.string.trial_safety_text
    }
    val emergency = " " + stringResource(R.string.reaction_emergency_text)
    Notice(
        stringResource(title),
        Tone.Red,
        TablerIcons.Stethoscope,
        text = stringResource(text) + if ((running || onConfirm != null) && !brief) emergency else "",
        filled = stage == SafetyStage.Stop,
        lines = if (brief) emptyList() else safety.reasons.map(texts::reason),
    )
    if (onConfirm != null) SwitchRow(stringResource(R.string.trial_safety_confirm), confirmedFor == safety.known, { on -> onConfirm(safety.known.takeIf { on }) }, enabled = enabled)
}

// ---- Starting --------------------------------------------------------------------------------

data class TrialStartActions(
    val choose: (TrialKind) -> Unit = {},
    /** Back to the kinds. */
    val otherKind: () -> Unit = {},
    val edit: ((TrialDraft) -> TrialDraft) -> Unit = {},
    /** A food or a medication the catalogue does not have yet. */
    val create: (String) -> Unit = {},
    val openStanding: () -> Unit = {},
    /** The medication in the catalogue, where its unit is. */
    val openMedication: (id: String) -> Unit = {},
    val retry: () -> Unit = {},
    val save: () -> Unit = {},
    val close: () -> Unit = {},
)

/** First what kind of trial, then one form for all of them: what, how long, and what is to be known before. */
@Composable
fun TrialStartSheet(state: TrialStartState, actions: TrialStartActions, modifier: Modifier = Modifier) {
    val draft = state.draft
    // The form is longer than the screen: what keeps it from being saved comes into sight.
    val marked = remember { BringIntoViewRequester() }
    val first = TrialIssue.entries.firstOrNull { it in state.issues }
    LaunchedEffect(state.issues) { if (first != null) marked.bringIntoView() }
    val mark = { issue: TrialIssue -> if (issue == first) Modifier.bringIntoViewRequester(marked) else Modifier }
    SheetSurface(
        stringResource(draft?.kind?.title ?: R.string.trials_start),
        actions.close,
        modifier,
        closeLabel = stringResource(R.string.action_close),
        attention = attention(state.unknown, false, state.problem, state.loadProblem) ?: state.moved.takeIf { it },
        actions = if (draft == null) null else {
            { SheetButtons(startLabel(draft, state.today), state.saving, state.unknown, state.ready && !state.needsRegular || state.unknown, actions.close, actions.save) }
        },
    ) {
        SaveNotices(state.unknown, false, state.problem, state.loadProblem)
        if (state.loadProblem == null && state.catalog == null) Hint(stringResource(R.string.label_loading))
        if (state.loadProblem != null) OutlineButton(stringResource(R.string.action_retry), actions.retry, icon = TablerIcons.Refresh)
        if (state.moved) TimePassed()
        when {
            draft != null -> StartForm(draft, state, actions, mark)
            state.again -> if (state.loadProblem == null) Hint(stringResource(R.string.label_loading))
            else -> Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                for (kind in TrialKind.entries) NavRow(stringResource(kind.title), kind.icon, kind.tone, { actions.choose(kind) }, description = stringResource(kind.hint))
            }
        }
    }
}

@Composable
private fun TimePassed() = Notice(stringResource(R.string.trial_time_passed), Tone.Yellow, TablerIcons.Clock)

@Composable
private fun startLabel(draft: TrialDraft, today: LocalDate): String {
    val last = draft.last
    return when {
        last != null && last < today -> stringResource(R.string.trial_note)
        draft.from == today -> stringResource(R.string.trial_start_today)
        // Also a day that is over: it has begun then.
        else -> stringResource(R.string.trial_start_on, shortDate(draft.from))
    }
}

@Composable
private fun StartForm(draft: TrialDraft, state: TrialStartState, actions: TrialStartActions, mark: (TrialIssue) -> Modifier) {
    val enabled = !state.locked
    if (!state.again) SubtleButton(stringResource(R.string.trial_other_kind), actions.otherKind, icon = TablerIcons.ChevronLeft, enabled = enabled)
    What(draft, state, actions, mark)
    if (state.needsRegular) return
    if (draft.kind == TrialKind.Medication || draft.kind == TrialKind.Dose) Dose(draft, state, actions.edit, actions.openMedication, mark)
    HowLong(draft, state, actions.edit, mark)
    if (draft.kind == TrialKind.Food) Portion(draft.amount, draft.time, enabled, TrialIssue.AmountTooLong in state.issues, mark(TrialIssue.AmountTooLong)) { amount, time -> actions.edit { it.copy(amount = amount, time = time) } }
    LabeledField(
        stringResource(R.string.entry_note), draft.comment, { text -> actions.edit { it.copy(comment = text) } }, mark(TrialIssue.CommentTooLong),
        singleLine = false, minLines = 2, enabled = enabled,
        error = stringResource(R.string.issue_comment, Rules.COMMENT_MAX).takeIf { TrialIssue.CommentTooLong in state.issues },
    )
    state.check?.let { Known(it, draft, state, actions.edit, mark) }
    if (draft.kind.ofMedication) {
        val plans = when (draft.kind) {
            TrialKind.Medication -> R.string.trial_plans_medication
            TrialKind.Dose -> R.string.trial_plans_dose
            else -> R.string.trial_plans_omit
        }
        Hint(listOfNotNull(stringResource(plans), stringResource(R.string.trial_from_now).takeIf { draft.from == state.today }, stringResource(R.string.standing_discuss)).joinToString(" "))
    }
    if (draft.isPast(state.today)) return
    // After a severe reaction nothing here invites to do it more often.
    Hint(listOfNotNull(stringResource(R.string.trial_hint), stringResource(R.string.trial_hint_short).takeIf { state.check?.safety?.required != true }).joinToString(" "))
}

/** What is tried: from the catalogue, among what is taken regularly, or in the person's words. */
@Composable
private fun What(draft: TrialDraft, state: TrialStartState, actions: TrialStartActions, mark: (TrialIssue) -> Modifier) {
    // The same thing once more is the same thing.
    val enabled = !state.locked && !state.again
    val missing = stringResource(R.string.trial_what_missing).takeIf { TrialIssue.WhatMissing in state.issues }
    if (draft.kind == TrialKind.Habit) {
        LabeledField(
            stringResource(R.string.trial_what), draft.title, { text -> actions.edit { it.copy(title = text.take(Rules.NAME_MAX)) } }, mark(TrialIssue.WhatMissing),
            placeholder = stringResource(R.string.trial_habit_example), enabled = enabled, error = missing,
        )
        return
    }
    val phases = state.phases.orEmpty()
    val food = draft.kind == TrialKind.Food
    val new = food || draft.kind == TrialKind.Medication
    val options = if (food) foodOptions(state) else medicationOptions(state, draft)
    if (!new && state.phases != null && state.catalog != null && options.isEmpty()) {
        Notice(stringResource(R.string.trial_no_regular), Tone.Yellow, TablerIcons.InfoCircle)
        OutlineButton(stringResource(R.string.standing_title), actions.openStanding, icon = TablerIcons.Pill)
        return
    }
    val label = stringResource(if (food) R.string.trial_what else R.string.trial_which)
    // What is said beside the name in the list stays there once it is chosen.
    val names = options.associate { it.id to it.label }
    var picking by remember { mutableStateOf(false) }
    Column(mark(TrialIssue.WhatMissing).then(mark(TrialIssue.Unfitting)), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
        // Without the catalogue nobody could tell what is in it already.
        PickerField(label, draft.thingId?.let { names[it] ?: "?" } ?: stringResource(R.string.select_choose), { picking = true }, enabled = enabled && state.catalog != null, error = missing)
        val usual = draft.usual(phases)
        when {
            state.phases != null && !draft.fits(phases) ->
                Text(stringResource(if (draft.kind == TrialKind.Medication) R.string.trial_taken else R.string.trial_not_taken), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            draft.kind == TrialKind.Medication -> if (!state.again) Hint(stringResource(R.string.trial_new_medication_hint))
            usual != null -> Hint(stringResource(R.string.trial_usual, standingTexts().plan(usual, unitOf(draft, state))))
        }
    }
    if (picking && enabled) {
        SearchSelectDialog(
            label, options, setOfNotNull(draft.thingId), multiple = false,
            onDismiss = { picking = false },
            onDone = { picked -> picking = false; picked.firstOrNull()?.let { id -> actions.edit { it.copy(thingId = id) } } },
            onCreate = if (new) { name -> picking = false; actions.create(name) } else null,
        )
    }
}

/** What is archived shows to whoever looks for it: it has its history there. */
@Composable
private fun foodOptions(state: TrialStartState): List<SelectOption> {
    val res = LocalResources.current
    return state.catalog?.foods.orEmpty()
        .sortedWith(compareBy({ res.getString(foodCategoryLabel(it.category)) }, { it.name.lowercase() }))
        .map { SelectOption(it.id, if (it.isActive) it.name else res.getString(R.string.trial_archived, it.name), res.getString(foodCategoryLabel(it.category)), it.name, hidden = !it.isActive) }
}

@Composable
private fun medicationOptions(state: TrialStartState, draft: TrialDraft): List<SelectOption> {
    val res = LocalResources.current
    return state.catalog?.medications.orEmpty().mapNotNull { medication -> draft.offer(medication, state.phases.orEmpty())?.let { medication to it } }
        .sortedWith(compareBy({ (_, offer) -> offer }, { (medication) -> medication.sortOrder }, { (medication) -> medication.name.lowercase() }))
        .map { (medication, offer) ->
            val label = when (offer) {
                Offer.Fitting -> null
                Offer.Archived -> R.string.trial_archived
                Offer.Regular -> R.string.trial_regularly
                Offer.NotNow -> R.string.trial_not_now
            }
            SelectOption(medication.id, label?.let { res.getString(it, medication.name) } ?: medication.name, name = medication.name, hidden = offer == Offer.Archived || offer == Offer.Regular)
        }
}

private fun unitOf(draft: TrialDraft, state: TrialStartState): String? = state.catalog?.medications?.firstOrNull { it.id == draft.thingId }?.unit

/** The dose is the person's; for a new medication also when it is taken. */
@Composable
private fun Dose(draft: TrialDraft, state: TrialStartState, edit: ((TrialDraft) -> TrialDraft) -> Unit, openMedication: (String) -> Unit, mark: (TrialIssue) -> Modifier) {
    val enabled = !state.locked
    val new = draft.kind == TrialKind.Medication
    val issue = listOf(TrialIssue.DoseInvalid, TrialIssue.SameDose).firstOrNull { it in state.issues }
    LabeledField(
        stringResource(if (new) R.string.standing_dose else R.string.trial_dose), draft.dose, { text -> edit { it.copy(dose = text) } }, mark(issue ?: TrialIssue.DoseInvalid),
        suffix = unitOf(draft, state), number = true, enabled = enabled,
        error = issue?.let { stringResource(if (it == TrialIssue.DoseInvalid) R.string.issue_dose else R.string.trial_same_dose) },
    )
    // One that was added here has the unit most have.
    val unit = unitOf(draft, state)
    if (state.isNew && unit != null) SubtleButton(stringResource(R.string.trial_other_unit, unit), { openMedication(draft.thingId!!) }, icon = TablerIcons.Pencil, enabled = enabled)
    if (!new && draft.usual(state.phases.orEmpty()) == null) return
    TimesField(
        stringResource(if (new) R.string.standing_times_title else R.string.trial_other_times), draft.times, enabled,
        stringResource(R.string.standing_times_missing).takeIf { TrialIssue.TimesMissing in state.issues }, { change -> edit { it.copy(times = change(it.times)) } }, mark(TrialIssue.TimesMissing),
    )
    if (new) {
        LabeledField(
            stringResource(R.string.standing_rhythm), draft.everyDays, { text -> edit { it.copy(everyDays = text) } }, mark(TrialIssue.EveryDaysRange), integer = true, enabled = enabled,
            error = stringResource(R.string.issue_range, Rules.EVERY_DAYS.first, Rules.EVERY_DAYS.last).takeIf { TrialIssue.EveryDaysRange in state.issues },
        )
    }
}

@Composable
private fun HowLong(draft: TrialDraft, state: TrialStartState, edit: ((TrialDraft) -> TrialDraft) -> Unit, mark: (TrialIssue) -> Modifier) {
    val enabled = !state.locked
    DayField(stringResource(R.string.trial_from), draft.from, null, state.today.plusYears(1), enabled, { day -> edit { it.copy(start = day.toString(), dated = true) } })
    draft.time?.takeIf { draft.from == state.today && draft.hasPassed(state.now.toLocalTime()) }?.let {
        Hint(stringResource(R.string.trial_already_eaten, clock(it)))
    }
    Column(mark(TrialIssue.TooLong), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        FieldLabel(stringResource(R.string.trial_how_long))
        ChipGroup {
            for (days in draft.lengths) {
                ChoiceChip(pluralStringResource(R.plurals.trial_days, days, days), draft.days == days, { edit { it.copy(days = days) } }, enabled = enabled)
            }
            ChoiceChip(stringResource(R.string.trial_until), draft.days == null, { edit { it.copy(days = null) } }, enabled = enabled)
        }
    }
    if (draft.days == null) {
        DayField(
            stringResource(R.string.trial_last_day), draft.until?.let(LocalDate::parse), draft.from, draft.from.plusDays(Rules.Trials.DAYS.last - 1), enabled, { day -> edit { it.copy(until = day.toString()) } },
            mark(TrialIssue.EndMissing),
            error = when {
                TrialIssue.EndMissing in state.issues -> stringResource(if (draft.until == null) R.string.trial_end_missing else R.string.issue_end_before_start)
                TrialIssue.TooLong in state.issues -> stringResource(R.string.trial_too_long, Rules.Trials.DAYS.last)
                else -> null
            },
        )
    }
}

/** How much of a food, and when it is usually eaten. */
@Composable
private fun Portion(amount: String, time: String?, enabled: Boolean, tooLong: Boolean, modifier: Modifier = Modifier, onChange: (String, String?) -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            LabeledField(
                stringResource(R.string.trial_how_much), amount, { onChange(it, time) }, Modifier.weight(1f), enabled = enabled,
                error = stringResource(R.string.issue_comment, Rules.Trials.AMOUNT_MAX).takeIf { tooLong },
            )
            TimeField(
                stringResource(R.string.trial_when), time?.let(LocalTime::parse), enabled, { onChange(amount, it.format(EntryTime.HH_MM)) }, Modifier.weight(1f),
                onClear = { onChange(amount, null) },
            )
        }
        Hint(stringResource(R.string.trial_when_hint))
    }
}

/** What is to be known before this is tried on these days. */
@Composable
private fun Known(check: TrialCheckDto, draft: TrialDraft, state: TrialStartState, edit: ((TrialDraft) -> TrialDraft) -> Unit, mark: (TrialIssue) -> Modifier) {
    val overlaps = check.overlaps
    val past = draft.isPast(state.today)
    val free = check.freeDays.takeUnless { past }
    val after = check.freeDaysAfter.takeUnless { past }
    if (overlaps != null) {
        val next = overlaps.end.plusDays(1)
        Column(mark(TrialIssue.Overlaps), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Notice(
                stringResource(R.string.trial_overlaps), Tone.Orange, TablerIcons.AlertTriangle,
                text = stringResource(R.string.trial_overlaps_text, trialTexts().name(overlaps, state.catalog), shortDate(overlaps.start), shortDate(overlaps.end)),
            )
            OutlineButton(stringResource(R.string.trial_after_it, shortDate(next)), { edit { it.movedTo(next) } }, icon = TablerIcons.Calendar, enabled = !state.locked)
        }
    } else {
        if (free != null) {
            Notice(
                stringResource(R.string.trial_soon_title), Tone.Yellow, TablerIcons.InfoCircle,
                text = if (free == 0) stringResource(R.string.trial_soon_none) else pluralStringResource(R.plurals.trial_soon, free, free),
            )
        }
        if (after != null) {
            Notice(
                stringResource(R.string.trial_next_title), Tone.Yellow, TablerIcons.InfoCircle,
                text = if (after == 0) stringResource(R.string.trial_next_none) else pluralStringResource(R.plurals.trial_next, after, after),
            )
        }
    }
    if (check.challenge && !past) Notice(stringResource(R.string.trial_challenge_title), Tone.Yellow, TablerIcons.InfoCircle, text = stringResource(R.string.trial_challenge_text))
    if (check.safety.required) {
        Column(mark(TrialIssue.ConfirmationMissing), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            TrialSafety(check.safety, confirmedFor = draft.confirmedFor, enabled = !state.locked, onConfirm = if (past) null else ({ known -> edit { it.copy(confirmedFor = known) } }))
            if (TrialIssue.ConfirmationMissing in state.issues) {
                Text(stringResource(R.string.error_safety_confirmation_required), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

// ---- Ending and correcting -------------------------------------------------------------------

data class TrialEditActions(
    val edit: ((TrialEditDraft) -> TrialEditDraft) -> Unit = {},
    /** Another first day. */
    val begin: (LocalDate) -> Unit = {},
    val end: (last: LocalDate) -> Unit = {},
    val save: () -> Unit = {},
    val sendAgain: () -> Unit = {},
    val delete: () -> Unit = {},
    val retry: () -> Unit = {},
    val close: () -> Unit = {},
)

/** What a sheet about one trial shows until the trial is there. */
@Composable
private fun NotLoaded(state: TrialEditState, actions: TrialEditActions) {
    if (state.loadProblem == null) Hint(stringResource(R.string.label_loading))
    else OutlineButton(stringResource(R.string.action_retry), actions.retry, icon = TablerIcons.Refresh)
}

/** Right now, or was yesterday the last day? One tap ends the trial. */
@Composable
fun TrialEndSheet(state: TrialEditState, actions: TrialEditActions, modifier: Modifier = Modifier) {
    val trial = state.trial
    SheetSurface(
        stringResource(R.string.trial_end_title),
        actions.close,
        modifier,
        closeLabel = stringResource(R.string.action_close),
        attention = attention(state.unknown, state.outdated, state.problem, state.loadProblem) ?: state.moved.takeIf { it },
        actions = if (!state.locked) null else {
            { SheetButtons(stringResource(R.string.action_send_again), state.saving, state.unknown, true, actions.close, actions.sendAgain) }
        },
    ) {
        SaveNotices(state.unknown, state.outdated, state.problem, state.loadProblem)
        if (trial == null) return@SheetSurface NotLoaded(state, actions)
        Text(trialTexts().name(trial, state.catalog), style = MaterialTheme.typography.titleMedium)
        if (state.lastDays.isEmpty()) {
            Text(stringResource(R.string.trial_end_over), style = MaterialTheme.typography.bodyMedium)
            return@SheetSurface
        }
        if (state.locked) return@SheetSurface
        if (state.moved) TimePassed()
        for (day in state.lastDays) {
            val name = stringResource(if (day == state.today) endLabel(trial.what) else R.string.trial_end_yesterday)
            TonalButton(stringResource(R.string.trial_end_day, name, shortDate(day)), { actions.end(day) }, Modifier.fillMaxWidth())
        }
        val hint = when {
            trial.what == TrialKind.Medication -> R.string.trial_end_hint_new
            trial.what.ofMedication -> R.string.trial_end_hint_plan
            else -> R.string.trial_end_hint
        }
        Hint(stringResource(hint))
    }
}

/** Corrects what was written down about a trial, or deletes one that never was. */
@Composable
fun TrialEditSheet(state: TrialEditState, actions: TrialEditActions, modifier: Modifier = Modifier) {
    val trial = state.trial
    val marked = remember { BringIntoViewRequester() }
    val first = TrialEditIssue.entries.firstOrNull { it in state.issues }
    LaunchedEffect(state.issues) { if (first != null) marked.bringIntoView() }
    val mark = { issue: TrialEditIssue -> if (issue == first) Modifier.bringIntoViewRequester(marked) else Modifier }
    SheetSurface(
        stringResource(R.string.trial_edit),
        actions.close,
        modifier,
        closeLabel = stringResource(R.string.action_close),
        attention = attention(state.unknown, state.outdated, state.problem, state.loadProblem) ?: listOf(state.moved, state.confirmingDelete).takeIf { true in it },
        actions = {
            SheetButtons(
                stringResource(R.string.action_save), state.saving, state.unknown, state.draft != null, actions.close, if (state.unknown) actions.sendAgain else actions.save,
                left = if (trial == null || state.unknown) null else {
                    { ConfirmDeleteButton(stringResource(R.string.action_delete), stringResource(R.string.action_really_delete), actions.delete, confirming = state.confirmingDelete, onAsk = actions.delete) }
                },
            )
        },
    ) {
        SaveNotices(state.unknown, state.outdated, state.problem, state.loadProblem)
        val draft = state.draft
        if (trial == null || draft == null) return@SheetSurface NotLoaded(state, actions)
        if (state.moved) TimePassed()
        if (state.confirmingDelete) {
            val then = when {
                trial.what == TrialKind.Medication -> R.string.trial_delete_hint_new
                trial.what.ofMedication -> R.string.trial_delete_hint_plan
                else -> null
            }
            Notice(
                stringResource(R.string.trial_delete_title), Tone.Yellow, TablerIcons.AlertTriangle,
                text = listOfNotNull(R.string.trial_delete_hint, then).map { stringResource(it) }.joinToString(" "),
            )
        }
        val enabled = !state.locked
        state.asking?.let { safety -> TrialSafety(safety, confirmedFor = draft.confirmedFor, enabled = enabled, onConfirm = { known -> actions.edit { it.copy(confirmedFor = known) } }) }
        Text(trialTexts().name(trial, state.catalog), style = MaterialTheme.typography.titleMedium)
        if (trial.what == TrialKind.Habit) {
            LabeledField(
                stringResource(R.string.trial_what), draft.title, { text -> actions.edit { it.copy(title = text.take(Rules.NAME_MAX)) } }, mark(TrialEditIssue.TitleMissing), enabled = enabled,
                error = stringResource(R.string.trial_what_missing).takeIf { TrialEditIssue.TitleMissing in state.issues },
            )
        }
        if (trial.dose != null) EditDose(trial, draft, state, actions.edit, mark)
        // One held back is planned anew, and that cannot be for a day that is over.
        val ahead = trial.isAhead(state.today)
        DayField(
            stringResource(R.string.trial_from), draft.from,
            if (trial.held) state.today else if (ahead) null else draft.last.minusDays(Rules.Trials.DAYS.last - 1), if (ahead) state.today.plusYears(1) else draft.last,
            enabled, actions.begin, mark(TrialEditIssue.TooLong),
        )
        when (draft.countsToday(trial, state.now)) {
            CountsToday.EatenAlready -> Hint(stringResource(R.string.trial_already_eaten, clock(draft.time!!)))
            CountsToday.FromNow -> Hint(stringResource(R.string.trial_from_now))
            null -> Unit
        }
        DayField(
            stringResource(R.string.trial_last_day), draft.last, draft.from, draft.from.plusDays(Rules.Trials.DAYS.last - 1), enabled, { day -> actions.edit { it.copy(end = day.toString()) } },
            error = stringResource(R.string.trial_too_long, Rules.Trials.DAYS.last).takeIf { TrialEditIssue.TooLong in state.issues },
        )
        if (trial.what == TrialKind.Food) {
            Portion(draft.amount, draft.time, enabled, TrialEditIssue.AmountTooLong in state.issues, mark(TrialEditIssue.AmountTooLong)) { amount, time -> actions.edit { it.copy(amount = amount, time = time) } }
        }
        LabeledField(
            stringResource(R.string.entry_note), draft.comment, { text -> actions.edit { it.copy(comment = text) } }, mark(TrialEditIssue.CommentTooLong),
            singleLine = false, minLines = 2, enabled = enabled,
            error = stringResource(R.string.issue_comment, Rules.COMMENT_MAX).takeIf { TrialEditIssue.CommentTooLong in state.issues },
        )
    }
}

/** Dose and times of a trial with a medication, as the person has written them down. */
@Composable
private fun EditDose(trial: TrialDto, draft: TrialEditDraft, state: TrialEditState, edit: ((TrialEditDraft) -> TrialEditDraft) -> Unit, mark: (TrialEditIssue) -> Modifier) {
    val enabled = !state.locked
    val new = trial.what == TrialKind.Medication
    LabeledField(
        stringResource(if (new) R.string.standing_dose else R.string.trial_dose), draft.dose, { text -> edit { it.copy(dose = text) } }, mark(TrialEditIssue.DoseInvalid),
        suffix = state.catalog?.medications?.firstOrNull { it.id == trial.medicationDefId }?.unit, number = true, enabled = enabled,
        error = stringResource(R.string.issue_dose).takeIf { TrialEditIssue.DoseInvalid in state.issues },
    )
    TimesField(
        stringResource(if (new) R.string.standing_times_title else R.string.trial_other_times), draft.times, enabled,
        stringResource(R.string.standing_times_missing).takeIf { TrialEditIssue.TimesMissing in state.issues }, { change -> edit { it.copy(times = change(it.times)) } }, mark(TrialEditIssue.TimesMissing),
    )
    if (new) {
        LabeledField(
            stringResource(R.string.standing_rhythm), draft.everyDays, { text -> edit { it.copy(everyDays = text) } }, mark(TrialEditIssue.EveryDaysRange), integer = true, enabled = enabled,
            error = stringResource(R.string.issue_range, Rules.EVERY_DAYS.first, Rules.EVERY_DAYS.last).takeIf { TrialEditIssue.EveryDaysRange in state.issues },
        )
    }
    Hint(stringResource(R.string.trial_edit_all_days))
}
