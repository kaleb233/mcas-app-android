package io.github.kaleb233.mcas.ui.backup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.data.BackupCheck
import io.github.kaleb233.mcas.data.SessionState
import io.github.kaleb233.mcas.data.backup.BackupFailure
import io.github.kaleb233.mcas.data.backup.BackupState
import io.github.kaleb233.mcas.local.BackupSummary
import io.github.kaleb233.mcas.local.LocalStore
import io.github.kaleb233.mcas.local.Refusal
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A backup the person chose, after its checks: waiting for confirmation, refused, or not checkable. */
sealed interface RestoreStep {
    data class Confirm(val summary: BackupSummary) : RestoreStep

    data class Refused(val reason: Refusal) : RestoreStep

    data class Failed(val problem: Problem.Local) : RestoreStep
}

/** The checked copy behind a [RestoreStep.Confirm]; it stays with the view model, a screen only shows its summary. */
private class PendingBackup(private val graph: AppGraph) {
    private var prepared: LocalStore.Prepared? = null

    suspend fun check(document: String): RestoreStep {
        discard()
        return when (val check = graph.backups.check(document)) {
            is BackupCheck.Ready -> {
                prepared = check.backup
                RestoreStep.Confirm(check.backup.summary)
            }
            is BackupCheck.Refused -> RestoreStep.Refused(check.reason)
            is BackupCheck.Failed -> RestoreStep.Failed(check.problem)
        }
    }

    fun take(): LocalStore.Prepared? = prepared.also { prepared = null }

    suspend fun discard() {
        take()?.let { graph.session.discard(it) }
    }

    /** When the view model goes: the copy is removed in the app's scope. */
    fun discardLater() {
        val left = take() ?: return
        graph.appScope.launch { graph.session.discard(left) }
    }
}

/**
 * The page "Data on this phone": backups by hand and daily; in standalone mode also restoring and deleting all data –
 * with sync the server's state would come back, and the page "Sync" has the ways out.
 */
data class DataPageState(
    val backup: BackupState = BackupState(),
    val synced: Boolean = false,
    /** The state before the last restore is kept on this phone. */
    val hasPrevious: Boolean = false,
    /** It is from before the data was joined with the server's: brought back while syncing, it would be joined again. */
    val previousAlone: Boolean = false,
    val saving: Boolean = false,
    val saved: Boolean = false,
    val saveFailure: BackupFailure? = null,
    /** The chosen folder could not be used. */
    val folderFailed: Boolean = false,
    val checking: Boolean = false,
    val restore: RestoreStep? = null,
    val restoring: Boolean = false,
    val restored: Boolean = false,
    val undone: Boolean = false,
    /** Restoring or bringing back the previous state failed. */
    val problem: Problem.Local? = null,
    val deleting: Boolean = false,
    val deleteProblem: Problem.Local? = null,
)

class DataViewModel(private val graph: AppGraph) : ViewModel() {
    private val _state = MutableStateFlow(DataPageState())
    val state: StateFlow<DataPageState> = _state.asStateFlow()
    private val pending = PendingBackup(graph)

    init {
        viewModelScope.launch { graph.backups.state.collect { backup -> _state.update { it.copy(backup = backup) } } }
        viewModelScope.launch { graph.syncInfo.collect { info -> _state.update { it.copy(synced = info != null) } } }
        viewModelScope.launch { refreshPrevious() }
    }

    fun manualName(): String = graph.backups.manualName()

    /** Saves a backup into [document], which the person just created; goes on when the page closes. */
    fun save(document: String) {
        _state.update { it.copy(saving = true, saved = false, saveFailure = null) }
        graph.appScope.launch {
            val failure = graph.backups.saveTo(document)
            _state.update { it.copy(saving = false, saved = failure == null, saveFailure = failure) }
        }
    }

    fun useFolder(folder: String) {
        _state.update { it.copy(folderFailed = false) }
        graph.appScope.launch {
            val failure = graph.backups.useFolder(folder)
            _state.update { it.copy(folderFailed = failure != null) }
        }
    }

    fun setAutomatic(on: Boolean) {
        viewModelScope.launch { graph.backups.setAutomatic(on) }
    }

    fun setKeepDays(days: Int) {
        viewModelScope.launch { graph.backups.setKeepDays(days) }
    }

    fun check(document: String) {
        _state.update { it.copy(checking = true, restore = null, restored = false, undone = false, problem = null) }
        viewModelScope.launch {
            val step = pending.check(document)
            _state.update { it.copy(checking = false, restore = step) }
        }
    }

    fun cancelRestore() {
        _state.update { it.copy(restore = null) }
        viewModelScope.launch { pending.discard() }
    }

    /** Replaces the data with the checked backup (after the person confirmed). */
    fun restore() {
        val backup = pending.take() ?: return
        _state.update { it.copy(restoring = true, problem = null) }
        graph.appScope.launch {
            val problem = graph.session.restore(backup)
            // Gone after a restore; left over after a failure.
            graph.session.discard(backup)
            _state.update { it.copy(restoring = false, restore = null, restored = problem == null, problem = problem) }
            refreshPrevious()
        }
    }

    fun undo() {
        _state.update { it.copy(restoring = true, restored = false, undone = false, problem = null) }
        graph.appScope.launch {
            val problem = graph.session.undoRestore()
            _state.update { it.copy(restoring = false, undone = problem == null, problem = problem) }
        }
    }

    /** Leaves standalone mode: the setup shows once the data is deleted. */
    fun deleteAll() {
        _state.update { it.copy(deleting = true, deleteProblem = null) }
        graph.appScope.launch {
            val problem = graph.backups.leave()
            _state.update { it.copy(deleting = false, deleteProblem = problem) }
        }
    }

    private suspend fun refreshPrevious() {
        val (previous, alone) = graph.session.hasPrevious() to graph.session.previousIsAlone()
        _state.update { it.copy(hasPrevious = previous, previousAlone = alone) }
    }

    override fun onCleared() = pending.discardLater()
}

enum class StandaloneStep { Start, Folder }

/** Setting up standalone mode: a new database or a backup, then the folder for daily backups (or later). */
data class StandaloneSetupState(
    val step: StandaloneStep = StandaloneStep.Start,
    val checking: Boolean = false,
    val restore: RestoreStep? = null,
    /** The confirmed backup to start with; null starts with a new database. */
    val fromBackup: BackupSummary? = null,
    val starting: Boolean = false,
    val problem: Problem.Local? = null,
)

class StandaloneSetupViewModel(private val graph: AppGraph) : ViewModel() {
    private val _state = MutableStateFlow(StandaloneSetupState())
    val state: StateFlow<StandaloneSetupState> = _state.asStateFlow()
    private val pending = PendingBackup(graph)

    fun startNew() {
        viewModelScope.launch { pending.discard() }
        _state.update { it.copy(step = StandaloneStep.Folder, restore = null, fromBackup = null, problem = null) }
    }

    fun check(document: String) {
        _state.update { it.copy(checking = true, restore = null, problem = null) }
        viewModelScope.launch {
            val step = pending.check(document)
            _state.update { it.copy(checking = false, restore = step) }
        }
    }

    fun cancelRestore() {
        _state.update { it.copy(restore = null) }
        viewModelScope.launch { pending.discard() }
    }

    fun useBackup() {
        val confirm = _state.value.restore as? RestoreStep.Confirm ?: return
        _state.update { it.copy(step = StandaloneStep.Folder, fromBackup = confirm.summary, problem = null) }
    }

    /** From the folder step back to the start; a confirmed backup stays chosen. */
    fun back(): Boolean {
        if (_state.value.step == StandaloneStep.Start || _state.value.starting) return false
        _state.update { it.copy(step = StandaloneStep.Start, restore = it.fromBackup?.let(RestoreStep::Confirm), fromBackup = null) }
        return true
    }

    /**
     * Starts standalone mode with the confirmed backup or a new database, then sets up daily backups into [folder]
     * (null: later). Runs in the app's scope: the setup closes as soon as the data is open.
     */
    fun start(folder: String?) {
        if (_state.value.starting) return
        _state.update { it.copy(starting = true, problem = null) }
        val backup = if (_state.value.fromBackup != null) pending.take() else null
        graph.appScope.launch {
            val problem = if (backup != null) graph.session.startFrom(backup) else graph.session.startStandalone()
            if (problem != null || graph.session.state.value !is SessionState.Ready) {
                backup?.let { graph.session.discard(it) }
                _state.update { it.copy(starting = false, step = StandaloneStep.Start, fromBackup = null, restore = null, problem = problem) }
                return@launch
            }
            // A folder that cannot be used shows on the page "Data on this phone" and Today warns.
            if (folder != null) graph.backups.useFolder(folder)
        }
    }

    override fun onCleared() = pending.discardLater()
}

/**
 * The phone's database cannot be opened: try again, restore a backup, keep the file, or start afresh. One that was
 * synced can be loaded from the server again instead, or given up for working online.
 */
data class UnavailableState(
    val problem: Problem.Local,
    val synced: Boolean = false,
    val retrying: Boolean = false,
    val checking: Boolean = false,
    val restore: RestoreStep? = null,
    val starting: Boolean = false,
    val startProblem: Problem.Local? = null,
    val saving: Boolean = false,
    val saved: Boolean = false,
    val saveProblem: Problem.Local? = null,
    val deleting: Boolean = false,
    val deleteProblem: Problem.Local? = null,
)

class UnavailableViewModel(private val graph: AppGraph, problem: Problem.Local, synced: Boolean = false) : ViewModel() {
    private val _state = MutableStateFlow(UnavailableState(problem, synced))
    val state: StateFlow<UnavailableState> = _state.asStateFlow()
    private val pending = PendingBackup(graph)

    init {
        viewModelScope.launch {
            graph.session.state.collect { session -> if (session is SessionState.Unavailable) _state.update { it.copy(problem = session.problem) } }
        }
    }

    fun damagedName(): String = graph.backups.damagedName()

    fun retry() {
        _state.update { it.copy(retrying = true) }
        graph.appScope.launch {
            graph.session.load()
            _state.update { it.copy(retrying = false) }
        }
    }

    fun check(document: String) {
        _state.update { it.copy(checking = true, restore = null, startProblem = null) }
        viewModelScope.launch {
            val step = pending.check(document)
            _state.update { it.copy(checking = false, restore = step) }
        }
    }

    fun cancelRestore() {
        _state.update { it.copy(restore = null) }
        viewModelScope.launch { pending.discard() }
    }

    /** Starts with the checked backup; the file that does not open stays as the previous state. */
    fun start() {
        val backup = pending.take() ?: return
        _state.update { it.copy(starting = true, startProblem = null) }
        graph.appScope.launch {
            val problem = graph.session.startFrom(backup)
            graph.session.discard(backup)
            _state.update { it.copy(starting = false, restore = null, startProblem = problem) }
        }
    }

    fun saveFile(document: String) {
        _state.update { it.copy(saving = true, saved = false, saveProblem = null) }
        graph.appScope.launch {
            val problem = graph.backups.saveDatabaseFile(document)
            _state.update { it.copy(saving = false, saved = problem == null, saveProblem = problem) }
        }
    }

    /** Loads everything from the server again; the file that does not open stays as the previous state. */
    fun fetchAgain() {
        graph.appScope.launch { graph.session.fetchAgain() }
    }

    fun delete() {
        _state.update { it.copy(deleting = true, deleteProblem = null) }
        graph.appScope.launch {
            val problem = if (_state.value.synced) graph.backups.leave(graph.session::onlineOnly) else graph.backups.leave()
            _state.update { it.copy(deleting = false, deleteProblem = problem) }
        }
    }

    override fun onCleared() = pending.discardLater()
}
