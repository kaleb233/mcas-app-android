package io.github.kaleb233.mcas.ui.profile

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mcas.core.Ids
import com.mcas.core.Rules
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.Endpoints
import com.mcas.core.api.ErrorCodes
import com.mcas.core.api.McasJson
import com.mcas.core.api.ProfileDto
import com.mcas.core.api.ProfileInput
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.Notice
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.get
import io.github.kaleb233.mcas.data.RowBook
import io.github.kaleb233.mcas.data.RowResult
import io.github.kaleb233.mcas.data.RowSave
import io.github.kaleb233.mcas.data.sendRow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate

data class ProfileEditorState(
    val today: LocalDate,
    /** The form; null until the stored profile is loaded (or a draft that survived the app being stopped). */
    val draft: ProfileInput? = null,
    /** What the server has: the base of the dirty check. */
    val stored: ProfileDto? = null,
    val catalog: CatalogDto? = null,
    val loading: Boolean = true,
    val loadProblem: Problem? = null,
    val online: Boolean = true,
    val saving: Boolean = false,
    /** A save went out without an answer: only the same data can be sent again. */
    val unknown: Boolean = false,
    val problem: Problem? = null,
    val issues: Set<ProfileIssue> = emptySet(),
    val confirmingDiscard: Boolean = false,
    val done: Boolean = false,
    /** Standalone mode: no therapy phases (they are made in the web app), so regular medication goes into the notes. */
    val standalone: Boolean = false,
) {
    val locked: Boolean get() = saving || unknown

    /** Unsaved changes that leaving would lose. */
    val dirty: Boolean get() = draft != null && (unknown || stored?.let { changed(it, draft) } ?: true)
}

/**
 * Edits the profile behind the emergency card (ADR 0015) in both modes. Everything in it is typed by the person; the
 * only shortcuts are the web app's buttons that copy names from the catalogue – never a dose, never a diagnosis.
 * Saving is safe as with entries (ADR 0018): the stored rev as base, merged field by field with changes made
 * elsewhere (the lists as a whole), the exact request kept until it is answered, running on in the app scope.
 */
class ProfileViewModel(private val graph: AppGraph, private val handle: SavedStateHandle) : ViewModel() {
    private val book = RowBook(handle, ROWS)

    private val _state = MutableStateFlow(ProfileEditorState(graph.today()))
    val state: StateFlow<ProfileEditorState> = _state.asStateFlow()

    init {
        // A draft that survived Android stopping the app wins over what the server has now.
        val kept = handle.get<String>(DRAFT)?.let { McasJson.decodeFromString(ProfileInput.serializer(), it) }
        _state.update { it.copy(draft = kept, unknown = book.unknown, standalone = graph.standalone) }
        viewModelScope.launch { graph.online.collect { online -> _state.update { it.copy(online = online) } } }
        viewModelScope.launch { graph.fromConnection(null) { it.catalog }.collect { catalog -> _state.update { it.copy(catalog = catalog) } } }
        load()
    }

    fun retry() {
        graph.session.connection?.let {
            it.refreshCatalog()
            it.retry()
        }
        load()
    }

    fun edit(change: (ProfileInput) -> ProfileInput) {
        val current = _state.value
        if (current.locked) return
        val draft = current.draft ?: return
        setDraft(change(draft))
        _state.update { it.copy(issues = emptySet(), problem = null, confirmingDiscard = false) }
    }

    /** Adds the catalogue's emergency medication (names only), as many as still fit. */
    fun takeOverMedications() = edit { draft ->
        val catalog = _state.value.catalog ?: return@edit draft
        val room = Rules.Profile.MAX_EMERGENCY_MEDS - draft.emergencyMeds.size
        draft.copy(emergencyMeds = draft.emergencyMeds + emergencyMedsFromCatalog(catalog, draft.emergencyMeds).take(room.coerceAtLeast(0)))
    }

    /** Adds the foods marked "avoid" as food intolerances, as many as still fit. */
    fun takeOverFoods() = edit { draft ->
        val catalog = _state.value.catalog ?: return@edit draft
        val room = Rules.Profile.MAX_INTOLERANCES - draft.intolerances.size
        draft.copy(intolerances = draft.intolerances + intolerancesFromFoods(catalog, draft.intolerances).take(room.coerceAtLeast(0)))
    }

    fun save() {
        val current = _state.value
        if (current.saving) return
        val draft = current.draft ?: return
        val input = if (current.unknown) {
            // The same request again; sendRow takes the JSON it kept.
            draft
        } else {
            val cleaned = draft.cleaned()
            setDraft(cleaned)
            val issues = cleaned.issues(graph.today())
            if (issues.isNotEmpty()) {
                _state.update { it.copy(issues = issues, problem = null) }
                return
            }
            cleaned
        }
        val api = graph.session.connection?.api ?: return
        _state.update { it.copy(saving = true, problem = null, confirmingDiscard = false) }
        graph.appScope.launch {
            val row = book.row(MAIN, graph.clock(), graph.clock(), Ids.PROFILE_ID, again = true)
            when (val result = sendRow(api, row, Endpoints.saveProfile, ProfileInput.serializer(), { input }, ::persist)) {
                is RowResult.Saved -> {
                    graph.notify(Notice.ProfileSaved(result.answer.conflicts))
                    _state.update { it.copy(saving = false, stored = result.answer.value, done = true) }
                }
                // The profile is never deleted; should a server ever answer so, nothing was saved.
                RowResult.Gone -> stopped(Problem.Server(409, ErrorCodes.DELETED))
                is RowResult.Unknown -> stopped(result.problem)
                is RowResult.Failed -> stopped(result.problem)
            }
        }
    }

    /** Back: leaves at once without unsaved changes, otherwise asks first. */
    fun back() {
        val current = _state.value
        if (current.dirty && !current.saving) {
            _state.update { it.copy(confirmingDiscard = true) }
        } else {
            _state.update { it.copy(done = true) }
        }
    }

    fun discard() = _state.update { it.copy(confirmingDiscard = false, done = true) }

    fun keepEditing() = _state.update { it.copy(confirmingDiscard = false) }

    private fun load() {
        val api = graph.session.connection?.api ?: return
        _state.update { it.copy(loading = true, loadProblem = null) }
        viewModelScope.launch {
            try {
                val stored = api.get(Endpoints.profile)
                _state.update { state ->
                    val draft = state.draft ?: stored.toInput().also { setDraft(it) }
                    state.copy(stored = stored, draft = draft, loading = false, loadProblem = null, today = graph.today())
                }
            } catch (e: McasException) {
                _state.update { it.copy(loading = false, loadProblem = e.problem) }
            }
        }
    }

    private fun stopped(problem: Problem) {
        // The page may be closed already; then the person still learns that it was not saved.
        if (_state.value.done) graph.notify(Notice.Failed(problem))
        _state.update { it.copy(saving = false, problem = problem) }
    }

    private fun setDraft(draft: ProfileInput) {
        handle[DRAFT] = McasJson.encodeToString(ProfileInput.serializer(), draft)
        _state.update { it.copy(draft = draft) }
    }

    private fun persist(row: RowSave) {
        book.persist(row)
        _state.update { it.copy(unknown = book.unknown) }
    }

    private companion object {
        const val DRAFT = "draft"
        const val ROWS = "rows"
        const val MAIN = "profile"
    }
}
