package io.github.kaleb233.mcas.ui.screens

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.client.LocalReason
import io.github.kaleb233.mcas.data.backup.BackupFailure
import io.github.kaleb233.mcas.data.backup.BackupState
import io.github.kaleb233.mcas.designsystem.component.CardTitle
import io.github.kaleb233.mcas.designsystem.component.ConfirmDeleteButton
import io.github.kaleb233.mcas.designsystem.component.FieldLabel
import io.github.kaleb233.mcas.designsystem.component.McasCard
import io.github.kaleb233.mcas.designsystem.component.McasTopBar
import io.github.kaleb233.mcas.designsystem.component.NavRow
import io.github.kaleb233.mcas.designsystem.component.Notice
import io.github.kaleb233.mcas.designsystem.component.OutlineButton
import io.github.kaleb233.mcas.designsystem.component.PrimaryButton
import io.github.kaleb233.mcas.designsystem.component.SegmentedPicker
import io.github.kaleb233.mcas.designsystem.component.StatusBadge
import io.github.kaleb233.mcas.designsystem.component.SubtleButton
import io.github.kaleb233.mcas.designsystem.component.SwitchRow
import io.github.kaleb233.mcas.designsystem.component.ToneIcon
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.Spacing
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.local.Backups
import io.github.kaleb233.mcas.local.Refusal
import io.github.kaleb233.mcas.ui.backup.DataPageState
import io.github.kaleb233.mcas.ui.backup.RestoreStep
import io.github.kaleb233.mcas.ui.backup.StandaloneSetupState
import io.github.kaleb233.mcas.ui.backup.StandaloneStep
import io.github.kaleb233.mcas.ui.backup.UnavailableState
import io.github.kaleb233.mcas.ui.currentLocale
import io.github.kaleb233.mcas.ui.formatDate
import io.github.kaleb233.mcas.ui.problemText
import io.github.kaleb233.mcas.ui.timeText
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class StandaloneSetupActions(
    val back: () -> Unit = {},
    val startNew: () -> Unit = {},
    val chooseBackup: () -> Unit = {},
    val useBackup: () -> Unit = {},
    val cancelRestore: () -> Unit = {},
    val chooseFolder: () -> Unit = {},
    val later: () -> Unit = {},
)

/** Setting up standalone mode: a new journal or a backup, then the folder for daily backups. */
@Composable
fun StandaloneSetupScreen(
    state: StandaloneSetupState,
    modifier: Modifier = Modifier,
    scroll: ScrollState = rememberScrollState(),
    zone: ZoneId = ZoneId.systemDefault(),
    actions: StandaloneSetupActions = StandaloneSetupActions(),
) {
    val res = LocalResources.current
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        McasTopBar(stringResource(R.string.setup_mode_standalone), onBack = actions.back, backLabel = stringResource(R.string.action_back))
        Column(
            Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = Spacing.md, vertical = Spacing.xs),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            state.problem?.let { problem ->
                val text = problemText(problem, res)
                Notice(text.title, Tone.Red, TablerIcons.AlertCircle, text = text.text)
            }
            when (state.step) {
                StandaloneStep.Start -> {
                    Text(stringResource(R.string.standalone_intro), style = MaterialTheme.typography.bodyMedium)
                    McasCard {
                        NavRow(stringResource(R.string.standalone_new), TablerIcons.Plus, Tone.Teal, actions.startNew, description = stringResource(R.string.standalone_new_text))
                        NavRow(
                            stringResource(R.string.standalone_restore), TablerIcons.DatabaseImport, Tone.Blue, actions.chooseBackup,
                            description = stringResource(R.string.standalone_restore_text),
                        )
                    }
                    if (state.checking) Hint(stringResource(R.string.backup_checking))
                    state.restore?.let { step ->
                        RestoreCard(step, zone, stringResource(R.string.standalone_use_backup), actions.useBackup, actions.cancelRestore, actions.chooseBackup)
                    }
                }
                StandaloneStep.Folder -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        ToneIcon(TablerIcons.Folder, Tone.Teal, size = 40.dp)
                        Text(stringResource(R.string.standalone_folder_title), style = MaterialTheme.typography.titleMedium)
                    }
                    Text(stringResource(R.string.standalone_folder_text), style = MaterialTheme.typography.bodyMedium)
                    Hint(stringResource(R.string.backup_folder_hint))
                    Notice(stringResource(R.string.backup_unencrypted_title), Tone.Yellow, TablerIcons.Lock, text = stringResource(R.string.backup_unencrypted_text))
                    if (state.starting) {
                        Hint(stringResource(R.string.standalone_starting))
                    } else {
                        PrimaryButton(stringResource(R.string.action_choose_folder), actions.chooseFolder, Modifier.fillMaxWidth(), icon = TablerIcons.Folder)
                        SubtleButton(stringResource(R.string.action_later), actions.later)
                        Hint(stringResource(R.string.standalone_later_hint))
                    }
                }
            }
        }
    }
}

data class DataActions(
    val back: () -> Unit = {},
    val save: () -> Unit = {},
    val chooseFolder: () -> Unit = {},
    val setAutomatic: (Boolean) -> Unit = {},
    val setKeepDays: (Int) -> Unit = {},
    val chooseBackup: () -> Unit = {},
    val restore: () -> Unit = {},
    val cancelRestore: () -> Unit = {},
    val undo: () -> Unit = {},
    val deleteAll: () -> Unit = {},
)

/** "Data on this phone": backups by hand and daily; in standalone mode also restoring and leaving the mode. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DataScreen(
    state: DataPageState,
    modifier: Modifier = Modifier,
    scroll: ScrollState = rememberScrollState(),
    zone: ZoneId = ZoneId.systemDefault(),
    actions: DataActions = DataActions(),
) {
    val res = LocalResources.current
    val backup = state.backup
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        McasTopBar(stringResource(R.string.data_title), onBack = actions.back, backLabel = stringResource(R.string.action_back))
        Column(
            Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = Spacing.md, vertical = Spacing.xs),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            McasCard {
                CardTitle(stringResource(R.string.backup_section))
                LastBackup(backup, zone)
                if (backup.failing) FailureNotice(backup, zone)
                when {
                    state.saving -> Hint(stringResource(R.string.backup_saving))
                    else -> PrimaryButton(stringResource(R.string.action_save_backup), actions.save, Modifier.fillMaxWidth(), icon = TablerIcons.DeviceFloppy)
                }
                if (state.saved) Notice(stringResource(R.string.backup_saved), Tone.Green, TablerIcons.CircleCheck)
                state.saveFailure?.let { failure ->
                    Notice(stringResource(R.string.backup_save_failed), Tone.Red, TablerIcons.AlertCircle, text = failureTitle(failure))
                }
            }
            McasCard {
                CardTitle(stringResource(R.string.backup_daily))
                val folder = backup.folder
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    ToneIcon(TablerIcons.Folder, if (folder != null) Tone.Teal else Tone.Gray)
                    Text(
                        if (folder != null) stringResource(R.string.backup_folder, backup.folderName ?: "?") else stringResource(R.string.backup_folder_none),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (state.folderFailed) Notice(stringResource(R.string.backup_folder_failed), Tone.Red, TablerIcons.AlertCircle)
                OutlineButton(
                    stringResource(if (folder != null) R.string.action_choose_other_folder else R.string.action_choose_folder),
                    actions.chooseFolder,
                    icon = TablerIcons.Folder,
                )
                if (folder == null) Hint(stringResource(R.string.backup_folder_hint))
                SwitchRow(
                    stringResource(R.string.backup_daily_switch),
                    checked = backup.scheduled,
                    onCheckedChange = actions.setAutomatic,
                    description = stringResource(R.string.backup_daily_text),
                    enabled = folder != null,
                )
                FieldLabel(stringResource(R.string.backup_keep))
                SegmentedPicker(Backups.RETENTION_DAYS.map { it to stringResource(R.string.backup_keep_days, it) }, backup.keepDays, actions.setKeepDays)
                Hint(stringResource(R.string.backup_keep_hint))
            }
            McasCard {
                CardTitle(stringResource(R.string.standalone_restore))
                Text(stringResource(if (state.synced) R.string.restore_sync_text else R.string.restore_text), style = MaterialTheme.typography.bodyMedium)
                state.problem?.let { problem ->
                    val text = problemText(problem, res)
                    Notice(text.title, Tone.Red, TablerIcons.AlertCircle, text = text.text)
                }
                if (state.restored) Notice(stringResource(R.string.backup_restored), Tone.Green, TablerIcons.CircleCheck)
                if (state.undone) Notice(stringResource(R.string.restore_undone), Tone.Green, TablerIcons.CircleCheck)
                when {
                    state.restoring -> Hint(stringResource(R.string.backup_restoring))
                    state.checking -> Hint(stringResource(R.string.backup_checking))
                    state.restore != null -> RestoreCard(
                        state.restore, zone, stringResource(R.string.action_restore), actions.restore, actions.cancelRestore, actions.chooseBackup,
                        note = stringResource(R.string.backup_replaces),
                    )
                    !state.synced -> OutlineButton(stringResource(R.string.action_choose_backup), actions.chooseBackup, icon = TablerIcons.DatabaseImport)
                }
                if (state.hasPrevious && !state.restoring && state.restore == null) {
                    if (state.synced && state.previousAlone) {
                        Hint(stringResource(R.string.undo_join_text))
                    } else {
                        OutlineButton(stringResource(R.string.action_undo_restore), actions.undo, icon = TablerIcons.History)
                        Hint(stringResource(if (state.synced) R.string.undo_load_text else R.string.undo_restore_text))
                    }
                }
            }
            Notice(stringResource(R.string.backup_unencrypted_title), Tone.Yellow, TablerIcons.Lock, text = stringResource(R.string.backup_unencrypted_text))
            // With sync, the page "Sync" has the ways to end it.
            if (state.synced) return@Column
            McasCard {
                CardTitle(stringResource(R.string.leave_title))
                Text(stringResource(R.string.leave_text), style = MaterialTheme.typography.bodyMedium)
                state.deleteProblem?.let { problem ->
                    Notice(stringResource(R.string.leave_failed), Tone.Red, TablerIcons.AlertCircle, text = problemText(problem, res).title)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    OutlineButton(stringResource(R.string.action_save_backup), actions.save, icon = TablerIcons.DeviceFloppy)
                    if (!state.deleting) {
                        ConfirmDeleteButton(stringResource(R.string.action_delete_all), stringResource(R.string.action_delete_all_confirm), actions.deleteAll, icon = TablerIcons.Trash)
                    }
                }
            }
        }
    }
}

data class UnavailableActions(
    val retry: () -> Unit = {},
    val chooseBackup: () -> Unit = {},
    val start: () -> Unit = {},
    val cancelRestore: () -> Unit = {},
    val saveFile: () -> Unit = {},
    val delete: () -> Unit = {},
    /** A synced phone: load everything from the server again. */
    val fetchAgain: () -> Unit = {},
)

/** The data on this phone cannot be opened: what happened, and what the person can do – nothing happens by itself. */
@Composable
fun UnavailableScreen(
    state: UnavailableState,
    modifier: Modifier = Modifier,
    scroll: ScrollState = rememberScrollState(),
    zone: ZoneId = ZoneId.systemDefault(),
    actions: UnavailableActions = UnavailableActions(),
) {
    val res = LocalResources.current
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        McasTopBar(stringResource(R.string.data_title))
        Column(
            Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = Spacing.md, vertical = Spacing.xs),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            val text = problemText(state.problem, res)
            val detail = if (state.problem.reason == LocalReason.Damaged) stringResource(R.string.unavailable_damaged_text) else text.text
            Notice(text.title, Tone.Red, TablerIcons.AlertCircle, text = detail, lines = listOf(stringResource(R.string.unavailable_keep)))
            if (state.retrying) {
                Hint(stringResource(R.string.label_loading))
            } else {
                OutlineButton(stringResource(R.string.action_retry), actions.retry, icon = TablerIcons.Refresh)
            }
            if (state.synced) {
                McasCard {
                    CardTitle(stringResource(R.string.unavailable_load_title))
                    Text(stringResource(R.string.unavailable_load_text), style = MaterialTheme.typography.bodyMedium)
                    PrimaryButton(stringResource(R.string.unavailable_load_title), actions.fetchAgain, icon = TablerIcons.DatabaseImport)
                }
            } else {
                McasCard {
                    CardTitle(stringResource(R.string.standalone_restore))
                    Text(stringResource(R.string.unavailable_restore_text), style = MaterialTheme.typography.bodyMedium)
                    state.startProblem?.let { problem ->
                        val problemText = problemText(problem, res)
                        Notice(problemText.title, Tone.Red, TablerIcons.AlertCircle, text = problemText.text)
                    }
                    when {
                        state.starting -> Hint(stringResource(R.string.backup_restoring))
                        state.checking -> Hint(stringResource(R.string.backup_checking))
                        state.restore != null -> RestoreCard(
                            state.restore, zone, stringResource(R.string.action_restore), actions.start, actions.cancelRestore, actions.chooseBackup,
                            note = stringResource(R.string.backup_replaces_damaged),
                        )
                        else -> OutlineButton(stringResource(R.string.action_choose_backup), actions.chooseBackup, icon = TablerIcons.DatabaseImport)
                    }
                }
            }
            McasCard {
                CardTitle(stringResource(R.string.unavailable_save_title))
                Text(stringResource(R.string.unavailable_save_text), style = MaterialTheme.typography.bodyMedium)
                if (state.saving) {
                    Hint(stringResource(R.string.backup_saving))
                } else {
                    OutlineButton(stringResource(R.string.action_save_file), actions.saveFile, icon = TablerIcons.DeviceFloppy)
                }
                if (state.saved) Notice(stringResource(R.string.unavailable_saved), Tone.Green, TablerIcons.CircleCheck)
                state.saveProblem?.let { problem -> Notice(problemText(problem, res).title, Tone.Red, TablerIcons.AlertCircle) }
            }
            McasCard {
                CardTitle(stringResource(if (state.synced) R.string.sync_online_only else R.string.unavailable_restart_title))
                Text(stringResource(if (state.synced) R.string.sync_online_only_text else R.string.unavailable_restart_text), style = MaterialTheme.typography.bodyMedium)
                state.deleteProblem?.let { problem ->
                    Notice(stringResource(R.string.leave_failed), Tone.Red, TablerIcons.AlertCircle, text = problemText(problem, res).title)
                }
                if (!state.deleting) {
                    ConfirmDeleteButton(
                        stringResource(if (state.synced) R.string.sync_online_only_action else R.string.action_delete_restart),
                        stringResource(if (state.synced) R.string.sync_online_only_confirm else R.string.action_delete_restart_confirm),
                        actions.delete,
                        icon = TablerIcons.Trash,
                    )
                }
            }
        }
    }
}

/** The last backup, the daily backup's state and its last failure, for "More". */
@Composable
fun BackupStatusBadge(backup: BackupState) {
    when {
        backup.failing -> StatusBadge(stringResource(R.string.backup_status_failed), Tone.Red, icon = TablerIcons.AlertCircle)
        !backup.scheduled -> StatusBadge(stringResource(R.string.backup_status_off), Tone.Yellow, icon = TablerIcons.AlertTriangle)
        else -> StatusBadge(stringResource(R.string.backup_status_on), Tone.Green, icon = TablerIcons.CircleCheck)
    }
}

@Composable
fun LastBackup(backup: BackupState, zone: ZoneId) {
    val last = backup.lastSuccess
    val text = when {
        last == null -> stringResource(R.string.backup_none)
        backup.lastSuccessAutomatic -> stringResource(R.string.backup_last_automatic, dateTimeText(last, zone))
        else -> stringResource(R.string.backup_last_manual, dateTimeText(last, zone))
    }
    Text(text, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun FailureNotice(backup: BackupState, zone: ZoneId) {
    val failure = backup.lastFailureReason ?: BackupFailure.WriteFailed
    val at = backup.lastFailure?.let { dateTimeText(it, zone) }
    Notice(
        stringResource(R.string.backup_failed_automatic),
        Tone.Red,
        TablerIcons.AlertCircle,
        text = at?.let { stringResource(R.string.backup_failed_at, it, failureTitle(failure)) } ?: failureTitle(failure),
        lines = listOf(failureHint(failure)),
    )
}

@Composable
private fun failureTitle(failure: BackupFailure): String = stringResource(
    when (failure) {
        BackupFailure.FolderUnavailable -> R.string.backup_failure_folder
        BackupFailure.StorageFull -> R.string.backup_failure_full
        BackupFailure.WriteFailed -> R.string.backup_failure_write
    },
)

@Composable
private fun failureHint(failure: BackupFailure): String = stringResource(
    when (failure) {
        BackupFailure.FolderUnavailable -> R.string.backup_failure_folder_hint
        BackupFailure.StorageFull -> R.string.backup_failure_full_hint
        BackupFailure.WriteFailed -> R.string.backup_failure_write_hint
    },
)

/** A checked backup: what it holds and the confirmation, or why it cannot be used. */
@Composable
private fun RestoreCard(
    step: RestoreStep,
    zone: ZoneId,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    onChooseOther: () -> Unit,
    note: String? = null,
) {
    val res = LocalResources.current
    when (step) {
        is RestoreStep.Confirm -> {
            val summary = step.summary
            val lines = buildList {
                add(pluralStringResource(R.plurals.backup_entries, summary.entries, summary.entries))
                summary.newestDay?.let { add(stringResource(R.string.backup_newest_day, formatDate(LocalDate.parse(it), currentLocale))) }
                summary.lastChange?.let { add(stringResource(R.string.backup_last_change, dateTimeText(it, zone))) }
            }
            Notice(stringResource(R.string.backup_checked), Tone.Green, TablerIcons.CircleCheck, text = note, lines = lines)
            PrimaryButton(confirmLabel, onConfirm, Modifier.fillMaxWidth(), icon = TablerIcons.DatabaseImport)
            SubtleButton(stringResource(R.string.action_cancel), onCancel)
        }
        is RestoreStep.Refused -> {
            Notice(stringResource(R.string.backup_refused_title), Tone.Red, TablerIcons.AlertCircle, text = refusalText(step.reason))
            OutlineButton(stringResource(R.string.action_choose_other_file), onChooseOther, icon = TablerIcons.DatabaseImport)
        }
        is RestoreStep.Failed -> {
            val text = problemText(step.problem, res)
            Notice(text.title, Tone.Red, TablerIcons.AlertCircle, text = text.text)
            OutlineButton(stringResource(R.string.action_choose_other_file), onChooseOther, icon = TablerIcons.DatabaseImport)
        }
    }
}

@Composable
private fun refusalText(reason: Refusal): String = stringResource(
    when (reason) {
        Refusal.NotABackup -> R.string.backup_refused_not_backup
        Refusal.NewerApp -> R.string.backup_refused_newer
        Refusal.Damaged -> R.string.backup_refused_damaged
        Refusal.BrokenReferences -> R.string.backup_refused_references
        Refusal.UnknownSchema -> R.string.backup_refused_schema
    },
)

/** Date and time of [epochMs] in [zone], in the phone's format. */
@Composable
fun dateTimeText(epochMs: Long, zone: ZoneId): String {
    val time = Instant.ofEpochMilli(epochMs).atZone(zone)
    return formatDate(time.toLocalDate(), currentLocale) + ", " + timeText(time.toLocalTime())
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
