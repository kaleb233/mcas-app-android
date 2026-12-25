package io.github.kaleb233.mcas.ui.catalog

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import com.mcas.core.Ids
import com.mcas.core.api.ContainerDto
import com.mcas.core.api.ContainerInput
import com.mcas.core.api.Endpoints
import com.mcas.core.api.FoodDto
import com.mcas.core.api.FoodInput
import com.mcas.core.api.MedicationDefDto
import com.mcas.core.api.MedicationDefInput
import com.mcas.core.api.SymptomDefDto
import com.mcas.core.api.SymptomDefInput
import com.mcas.core.api.TagInput
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.FakeApi
import io.github.kaleb233.mcas.MainDispatcherRule
import io.github.kaleb233.mcas.Notice
import io.github.kaleb233.mcas.TestData
import io.github.kaleb233.mcas.appScope
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.testGraph
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Catalogue sheets: safe saving (ADR 0018), the person's tolerance, and archiving what is still used. */
@OptIn(ExperimentalCoroutinesApi::class)
class CatalogItemViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val api = FakeApi()
    private val notices = mutableListOf<Notice>()
    private lateinit var graph: AppGraph

    private val medication = MedicationDefDto("med-1", "Cetirizine", "mg", 10.0, 3, true, "H1", false, null, "lactose", 4, 0, 0)

    private fun food(input: FoodInput, id: String = input.id!!, rev: Long = 1) = FoodDto(
        id, input.name, input.category, input.isProteinRich, input.isHistamineRich, input.isActive, input.histamineLevel, input.isLiberator,
        input.isDaoBlocker, input.tolerance, input.notes, rev, 0, 0,
    )

    private suspend fun TestScope.open(type: CatalogType, id: String? = null, handle: SavedStateHandle = SavedStateHandle()): CatalogItemViewModel {
        graph = testGraph(api, appScope())
        graph.session.load()
        graph.appScope.launch { graph.notices.collect { notices += it } }
        advanceUntilIdle()
        return CatalogItemViewModel(graph, handle, type, id).also { advanceUntilIdle() }
    }

    @Test
    fun `whoever leaves with Back without an answer is told that it is unclear`() = runTest {
        api.on(Endpoints.foods.create) { McasException(Problem.ConnectionLost) }
        val vm = open(CatalogType.Foods)
        vm.edit { (it as FoodItemDraft).copy(name = "Buckwheat") }
        vm.save()
        advanceUntilIdle()
        assertEquals(emptyList<Notice>(), notices, "the sheet itself says it")
        ViewModelStore().also { it.put("vm", vm) }.clear()
        advanceUntilIdle()
        assertEquals(listOf<Notice>(Notice.Failed(Problem.ConnectionLost)), notices)
    }

    @Test
    fun `a new food gets its client id and creation time and an unknown tolerance`() = runTest {
        api.on(Endpoints.foods.create) { food(it.input as FoodInput) }
        val vm = open(CatalogType.Foods)
        vm.edit { (it as FoodItemDraft).copy(name = " Buckwheat ", category = "GRAIN", histamineLevel = 0) }
        vm.save()
        advanceUntilIdle()

        val sent = api.callsTo(Endpoints.foods.create).single().input as FoodInput
        assertTrue(Ids.isValid(sent.id!!))
        assertEquals(TestData.NOW, sent.createdAt)
        assertEquals("Buckwheat", sent.name)
        assertEquals("UNKNOWN", sent.tolerance, "the app never sets a tolerance by itself")
        assertTrue(vm.state.value.done)
        assertEquals(listOf<Notice>(Notice.Saved()), notices)
        assertEquals(listOf("Buckwheat"), graph.session.connection!!.catalog.value!!.foods.map { it.name }, "in the cached catalogue at once")
    }

    @Test
    fun `a name is required and nothing invalid is sent`() = runTest {
        val vm = open(CatalogType.Containers)
        vm.edit { (it as ContainerItemDraft).copy(name = "", volume = "6000") }
        vm.save()
        advanceUntilIdle()
        assertEquals(setOf(ItemIssue.NameMissing, ItemIssue.VolumeRange), vm.state.value.issues)
        assertEquals(emptyList(), api.callsTo(Endpoints.containers.create))
    }

    @Test
    fun `an edit keeps the hidden fields and is based on the stored rev`() = runTest {
        api.on(Endpoints.catalog) { FakeApi.CATALOG.copy(medications = listOf(medication)) }
        api.on(Endpoints.medications.update) { call ->
            val input = call.input as MedicationDefInput
            medication.copy(defaultDose = input.defaultDose, rev = 5)
        }
        val vm = open(CatalogType.Medications, id = "med-1")
        assertEquals("10", (vm.state.value.draft as MedicationItemDraft).dose)
        vm.edit { (it as MedicationItemDraft).copy(dose = "2,5") }
        vm.save()
        advanceUntilIdle()

        val call = api.callsTo(Endpoints.medications.update).single()
        val input = call.input as MedicationDefInput
        assertEquals(mapOf("id" to "med-1"), call.path)
        assertEquals(4L, input.baseRev)
        assertEquals(2.5, input.defaultDose)
        assertEquals(3, input.sortOrder)
        assertEquals("lactose", input.excipients)
        assertEquals(TestData.NOW, call.editedAt)
        assertNull(input.id, "a change never sends a new id")
    }

    @Test
    fun `deleting an entry in use offers to archive it instead`() = runTest {
        api.on(Endpoints.catalog) { FakeApi.CATALOG.copy(medications = listOf(medication)) }
        api.on(Endpoints.medications.delete) { McasException(Problem.Server(409, "in_use")) }
        api.on(Endpoints.medications.update) { call -> medication.copy(isActive = (call.input as MedicationDefInput).isActive, rev = 5) }
        val vm = open(CatalogType.Medications, id = "med-1")
        vm.delete()
        assertTrue(vm.state.value.confirmingDelete)
        vm.delete()
        advanceUntilIdle()
        assertEquals(mapOf("baseRev" to "4"), api.callsTo(Endpoints.medications.delete).single().query)
        assertTrue(vm.state.value.inUse)
        assertFalse(vm.state.value.done)

        vm.archive()
        advanceUntilIdle()
        assertFalse((api.callsTo(Endpoints.medications.update).single().input as MedicationDefInput).isActive)
        assertTrue(vm.state.value.done)
        assertEquals(listOf<Notice>(Notice.Saved()), notices)
    }

    @Test
    fun `send again after a delete without an answer repeats the delete`() = runTest {
        api.on(Endpoints.catalog) { FakeApi.CATALOG.copy(medications = listOf(medication)) }
        val outcomes = ArrayDeque<Any>(listOf(McasException(Problem.Timeout(outcomeUnknown = true))))
        api.on(Endpoints.medications.delete) { outcomes.removeFirstOrNull() ?: Unit }
        val vm = open(CatalogType.Medications, id = "med-1")
        vm.delete()
        vm.delete()
        advanceUntilIdle()
        assertTrue(vm.state.value.unknown)
        vm.save()
        advanceUntilIdle()
        assertEquals(2, api.callsTo(Endpoints.medications.delete).size)
        assertEquals(emptyList(), api.callsTo(Endpoints.medications.update))
        assertEquals(listOf<Notice>(Notice.Deleted()), notices)
        assertEquals(emptyList(), graph.session.connection!!.catalog.value!!.medications)
    }

    @Test
    fun `an entry missing from the catalogue cannot be edited`() = runTest {
        val vm = open(CatalogType.Foods, id = "gone")
        assertTrue(vm.state.value.missing)
        assertNull(vm.state.value.draft)
    }

    @Test
    fun `a built-in symptom keeps its translated name when the field stays empty`() = runTest {
        val flush = FakeApi.CATALOG.symptoms.first()
        api.on(Endpoints.symptoms.update) { call -> flush.copy(organSystem = (call.input as SymptomDefInput).organSystem, rev = 2) }
        val vm = open(CatalogType.Symptoms, id = flush.id)
        vm.edit { (it as SymptomItemDraft).copy(organSystem = "GENERAL") }
        vm.save()
        advanceUntilIdle()
        val input = api.callsTo(Endpoints.symptoms.update).single().input as SymptomDefInput
        assertNull(input.name)
        assertEquals("GENERAL", input.organSystem)
    }

    @Test
    fun `rules of the drafts come from core`() {
        assertFailsWith<InvalidItem> { SymptomItemDraft(name = "").input(ItemIdentity()) }
        SymptomItemDraft(name = "", seedKey = "flush").input(ItemIdentity())
        assertFailsWith<InvalidItem> { FoodItemDraft(name = "x".repeat(101)).input(ItemIdentity()) }
        assertFailsWith<InvalidItem> { MedicationItemDraft(name = "A", unit = " ").input(ItemIdentity()) }
        assertFailsWith<InvalidItem> { MedicationItemDraft(name = "A", dose = "-1").input(ItemIdentity()) }
        val tag = TagItemDraft(name = "Stress", category = "TRIGGER", symptomDefId = "flush").input(ItemIdentity())
        assertNull(tag.symptomDefId, "only symptom tags stand for a symptom")
        assertEquals("flush", TagItemDraft(name = "Itch", category = "SYMPTOM", symptomDefId = "flush").input(ItemIdentity()).symptomDefId)
        assertEquals(ContainerInput("Glass", 250), ContainerItemDraft(name = "Glass").input(ItemIdentity()))
        val created: TagInput = TagItemDraft(name = "Walk").input(ItemIdentity(id = "tag-1", createdAt = 5))
        assertEquals("tag-1" to 5L, created.id to created.createdAt)
    }

    @Test
    fun `counts include archived entries`() {
        val catalog = FakeApi.CATALOG.copy(
            containers = listOf(ContainerDto("c1", "Glass", 250, 1, true, 1, 0, 0), ContainerDto("c2", "Old", 200, 2, false, 1, 0, 0)),
            symptoms = FakeApi.CATALOG.symptoms + SymptomDefDto("own", null, "Kribbeln", "NEURO", 9, false, 1, 0, 0),
        )
        assertEquals(2, CatalogType.Containers.count(catalog))
        assertEquals(4, CatalogType.Symptoms.count(catalog))
    }
}
