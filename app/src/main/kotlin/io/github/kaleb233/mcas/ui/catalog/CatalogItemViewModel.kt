package io.github.kaleb233.mcas.ui.catalog

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.ContainerDto
import com.mcas.core.api.ContainerInput
import com.mcas.core.api.Crud
import com.mcas.core.api.Endpoints
import com.mcas.core.api.ErrorCodes
import com.mcas.core.api.FoodDto
import com.mcas.core.api.FoodInput
import com.mcas.core.api.McasJson
import com.mcas.core.api.MedicationDefDto
import com.mcas.core.api.MedicationDefInput
import com.mcas.core.api.SymptomDefDto
import com.mcas.core.api.SymptomDefInput
import com.mcas.core.api.TagDto
import com.mcas.core.api.TagInput
import com.mcas.core.api.UsualMealDto
import com.mcas.core.api.UsualMealInput
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.Notice
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.data.RowBook
import io.github.kaleb233.mcas.data.RowResult
import io.github.kaleb233.mcas.data.RowSave
import io.github.kaleb233.mcas.data.RowState
import io.github.kaleb233.mcas.data.sendRow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.serializer

data class CatalogItemState(
    val type: CatalogType,
    val editing: Boolean,
    val draft: ItemDraft? = null,
    val catalog: CatalogDto? = null,
    /** The entry to edit is not in the catalogue (deleted meanwhile). */
    val missing: Boolean = false,
    val saving: Boolean = false,
    /** A request went out without an answer: only the same can be sent again. */
    val unknown: Boolean = false,
    val problem: Problem? = null,
    val issues: Set<ItemIssue> = emptySet(),
    val confirmingDelete: Boolean = false,
    /** Deleting was refused because entries use it: offer to archive instead. */
    val inUse: Boolean = false,
    val done: Boolean = false,
) {
    val locked: Boolean get() = saving || unknown
}

/**
 * One catalogue entry: create, change, archive or delete it safely (ADR 0018) – client id and creation time when the
 * sheet opens, changes with the entry's rev (merged field by field with changes made elsewhere), the exact request
 * kept until it is answered. Deleting a used entry is refused by the server (`in_use`); the sheet then offers to
 * archive it. Tolerances are only ever set by the person.
 */
class CatalogItemViewModel(
    private val graph: AppGraph,
    private val handle: SavedStateHandle,
    val type: CatalogType,
    private val itemId: String?,
    /** What a new entry starts with; empty by default. */
    private val preset: ItemDraft? = null,
) : ViewModel() {
    private val book = RowBook(handle, ROWS)
    private val openedAt: Long = handle[OPENED_AT] ?: graph.clock().also { handle[OPENED_AT] = it }
    private var baseRev: Long? = handle[BASE_REV]

    private val _state = MutableStateFlow(CatalogItemState(type, editing = itemId != null))
    val state: StateFlow<CatalogItemState> = _state.asStateFlow()

    init {
        val saved = handle.get<String>(DRAFT)?.let { McasJson.decodeFromString(ItemDraft.serializer(), it) }
        _state.update { it.copy(draft = saved, unknown = book.unknown) }
        viewModelScope.launch { graph.session.connection?.catalog?.collect { catalog -> _state.update { it.copy(catalog = catalog) } } }
        if (saved == null) {
            if (itemId == null) {
                setDraft(preset ?: newDraft(type))
            } else {
                viewModelScope.launch {
                    val catalog = graph.session.connection?.catalog?.filterNotNull()?.first() ?: return@launch
                    val found = find(catalog, itemId)
                    if (found == null) {
                        _state.update { it.copy(missing = true) }
                    } else {
                        baseRev = found.second
                        handle[BASE_REV] = found.second
                        setDraft(found.first)
                    }
                }
            }
        }
    }

    fun edit(change: (ItemDraft) -> ItemDraft) {
        val current = _state.value
        if (current.locked) return
        val draft = current.draft ?: return
        setDraft(change(draft))
        _state.update { it.copy(issues = emptySet(), problem = null, confirmingDelete = false) }
    }

    fun save() {
        if (_state.value.saving) return
        // "Send again" after a delete without an answer repeats the delete, never a change.
        if (book.rows[DELETE]?.state == RowState.Unknown) return sendDelete()
        // After a new food without an answer it is about that food; the person saves the usual meal when it is there.
        book.rows.values.find { it.state == RowState.Unknown && it.key.startsWith(FOOD) }?.let { return sendFood(it, it.key.removePrefix(FOOD)) }
        val draft = _state.value.draft ?: return
        if (!_state.value.unknown) {
            try {
                draft.validate()
            } catch (e: InvalidItem) {
                _state.update { it.copy(issues = e.issues) }
                return
            }
        }
        val api = graph.session.connection?.api ?: return
        _state.update { it.copy(saving = true, problem = null, inUse = false) }
        graph.appScope.launch {
            val row = book.row(MAIN, openedAt, graph.clock(), itemId)
            val identity = if (itemId == null) ItemIdentity(id = row.id, createdAt = row.createdAt) else ItemIdentity(baseRev = baseRev)
            val path = itemId?.let { mapOf("id" to it) }.orEmpty()
            val result: RowResult<Any?> = when (draft) {
                is FoodItemDraft -> send(api, row, Endpoints.foods, FoodInput.serializer(), path) { draft.input(identity) }
                is MedicationItemDraft -> send(api, row, Endpoints.medications, MedicationDefInput.serializer(), path) { draft.input(identity) }
                is TagItemDraft -> send(api, row, Endpoints.tags, TagInput.serializer(), path) { draft.input(identity) }
                is ContainerItemDraft -> send(api, row, Endpoints.containers, ContainerInput.serializer(), path) { draft.input(identity) }
                is SymptomItemDraft -> send(api, row, Endpoints.symptoms, SymptomDefInput.serializer(), path) { draft.input(identity) }
                is UsualMealItemDraft -> send(api, row, Endpoints.usualMeals, UsualMealInput.serializer(), path) { draft.input(identity) }
            }
            when (result) {
                is RowResult.Saved -> {
                    result.answer.value?.let(::remember)
                    finish(Notice.Saved(result.answer.conflicts))
                }
                RowResult.Gone -> finish(Notice.GoneMeanwhile)
                is RowResult.Unknown -> stopped(result.problem)
                is RowResult.Failed -> stopped(result.problem)
            }
        }
    }

    /** A food that is missing in the catalogue, right from the usual meal (its details can come later). */
    fun createFood(name: String) {
        if (name.isBlank() || _state.value.locked) return
        sendFood(book.row("$FOOD${name.trim().lowercase()}", openedAt, graph.clock(), null), name)
    }

    private fun sendFood(row: RowSave, name: String) {
        val api = graph.session.connection?.api ?: return
        _state.update { it.copy(saving = true, problem = null) }
        viewModelScope.launch {
            val result = sendRow(api, row, Endpoints.foods.create, FoodInput.serializer(), { FoodInput(name.trim(), id = row.id, createdAt = row.createdAt) }, ::persist)
            _state.update { it.copy(saving = false) }
            when (result) {
                is RowResult.Saved -> {
                    remember(result.answer.value)
                    edit { draft -> if (draft is UsualMealItemDraft) draft.copy(foodIds = draft.foodIds + result.answer.value.id) else draft }
                }
                RowResult.Gone -> Unit
                is RowResult.Unknown -> _state.update { it.copy(problem = result.problem) }
                is RowResult.Failed -> _state.update { it.copy(problem = result.problem) }
            }
        }
    }

    /** Deleting was refused (in use): keep the entry, but hide it from the lists. */
    fun archive() {
        if (_state.value.locked) return
        edit { it.withActive(false) }
        save()
    }

    fun delete() {
        if (itemId == null || _state.value.locked) return
        if (!_state.value.confirmingDelete) {
            _state.update { it.copy(confirmingDelete = true, inUse = false) }
            return
        }
        sendDelete()
    }

    fun cancelDelete() = _state.update { it.copy(confirmingDelete = false) }

    /** Sheet closed by the person: a save still running goes on in the app scope and reports back. */
    fun close() = _state.update { it.copy(done = true) }

    /** The sheet is gone, whoever closed it: what is still being saved reports by itself from here on. */
    override fun onCleared() {
        val saving = _state.value.saving
        close()
        graph.sheetLeft(book, saving, _state.value.problem)
    }

    private fun sendDelete() {
        val id = itemId ?: return
        val api = graph.session.connection?.api ?: return
        _state.update { it.copy(saving = true, problem = null, confirmingDelete = false) }
        graph.appScope.launch {
            val row = book.row(DELETE, openedAt, graph.clock(), id)
            val result = sendRow(
                api, row, crud().delete, Unit.serializer(), { }, ::persist,
                path = mapOf("id" to id), query = mapOf("baseRev" to (baseRev ?: 0).toString()),
            )
            when (result) {
                is RowResult.Saved, RowResult.Gone -> {
                    graph.session.connection?.updateCatalog { it.without(type, id) }
                    finish(Notice.Deleted((result as? RowResult.Saved)?.answer?.conflicts.orEmpty()))
                }
                is RowResult.Unknown -> stopped(result.problem)
                is RowResult.Failed -> {
                    val problem = result.problem
                    if (problem is Problem.Server && problem.code == ErrorCodes.IN_USE) {
                        _state.update { it.copy(saving = false, inUse = true) }
                    } else {
                        stopped(problem)
                    }
                }
            }
        }
    }

    private suspend fun <I, D> send(
        api: McasApi,
        row: RowSave,
        crud: Crud<I, D>,
        serializer: KSerializer<I>,
        path: Map<String, String>,
        input: () -> I,
    ): RowResult<D> = if (itemId == null) {
        sendRow(api, row, crud.create, serializer, input, ::persist)
    } else {
        sendRow(api, row, crud.update, serializer, input, ::persist, path)
    }

    /** Puts the saved entry into the cached catalogue at once (the live update refreshes it later anyway). */
    private fun remember(saved: Any) {
        val connection = graph.session.connection ?: return
        connection.updateCatalog { catalog ->
            when (saved) {
                is FoodDto -> catalog.copy(foods = catalog.foods.upsert(saved) { it.id })
                is MedicationDefDto -> catalog.copy(medications = catalog.medications.upsert(saved) { it.id })
                is TagDto -> catalog.copy(tags = catalog.tags.upsert(saved) { it.id })
                is ContainerDto -> catalog.copy(containers = catalog.containers.upsert(saved) { it.id })
                is SymptomDefDto -> catalog.copy(symptoms = catalog.symptoms.upsert(saved) { it.id })
                is UsualMealDto -> catalog.copy(usualMeals = catalog.usualMeals.upsert(saved) { it.id }.sortedWith(compareBy({ it.time }, { it.name.lowercase() })))
                else -> catalog
            }
        }
    }

    private fun finish(notice: Notice) {
        graph.notify(notice)
        _state.update { it.copy(saving = false, done = true) }
    }

    private fun stopped(problem: Problem) {
        // The sheet may be closed already; then the person still learns that it was not saved.
        if (_state.value.done) graph.notify(Notice.Failed(problem))
        _state.update { it.copy(saving = false, problem = problem) }
    }

    private fun setDraft(draft: ItemDraft) {
        handle[DRAFT] = McasJson.encodeToString(ItemDraft.serializer(), draft)
        _state.update { it.copy(draft = draft) }
    }

    private fun persist(row: RowSave) {
        book.persist(row)
        _state.update { it.copy(unknown = book.unknown) }
    }

    private fun crud(): Crud<*, *> = when (type) {
        CatalogType.Foods -> Endpoints.foods
        CatalogType.Medications -> Endpoints.medications
        CatalogType.Tags -> Endpoints.tags
        CatalogType.Containers -> Endpoints.containers
        CatalogType.Symptoms -> Endpoints.symptoms
        CatalogType.UsualMeals -> Endpoints.usualMeals
    }

    private fun find(catalog: CatalogDto, id: String): Pair<ItemDraft, Long>? = when (type) {
        CatalogType.Foods -> catalog.foods.firstOrNull { it.id == id }?.let { it.toDraft() to it.rev }
        CatalogType.Medications -> catalog.medications.firstOrNull { it.id == id }?.let { it.toDraft() to it.rev }
        CatalogType.Tags -> catalog.tags.firstOrNull { it.id == id }?.let { it.toDraft() to it.rev }
        CatalogType.Containers -> catalog.containers.firstOrNull { it.id == id }?.let { it.toDraft() to it.rev }
        CatalogType.Symptoms -> catalog.symptoms.firstOrNull { it.id == id }?.let { it.toDraft() to it.rev }
        CatalogType.UsualMeals -> catalog.usualMeals.firstOrNull { it.id == id }?.let { it.toDraft() to it.rev }
    }

    companion object {
        private const val DRAFT = "draft"
        private const val ROWS = "rows"
        private const val BASE_REV = "baseRev"
        private const val OPENED_AT = "openedAt"
        private const val MAIN = "main"
        private const val DELETE = "delete"
        private const val FOOD = "food:"

        private fun <T> List<T>.upsert(item: T, id: (T) -> String): List<T> =
            if (any { id(it) == id(item) }) map { if (id(it) == id(item)) item else it } else this + item

        fun CatalogDto.without(type: CatalogType, id: String): CatalogDto = when (type) {
            CatalogType.Foods -> copy(foods = foods.filterNot { it.id == id })
            CatalogType.Medications -> copy(medications = medications.filterNot { it.id == id })
            CatalogType.Tags -> copy(tags = tags.filterNot { it.id == id })
            CatalogType.Containers -> copy(containers = containers.filterNot { it.id == id })
            CatalogType.Symptoms -> copy(symptoms = symptoms.filterNot { it.id == id })
            CatalogType.UsualMeals -> copy(usualMeals = usualMeals.filterNot { it.id == id })
        }
    }
}
