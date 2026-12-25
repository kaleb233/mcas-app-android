package io.github.kaleb233.mcas.ui.catalog

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.vector.ImageVector
import com.mcas.core.Rules
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.ContainerDto
import com.mcas.core.api.ContainerInput
import com.mcas.core.api.FoodDto
import com.mcas.core.api.FoodInput
import com.mcas.core.api.MedicationDefDto
import com.mcas.core.api.MedicationDefInput
import com.mcas.core.api.SymptomDefDto
import com.mcas.core.api.SymptomDefInput
import com.mcas.core.api.TagDto
import com.mcas.core.api.TagInput
import com.mcas.core.api.UsualMealDto
import com.mcas.core.api.UsualMealInput
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.ui.entry.parseDecimal
import io.github.kaleb233.mcas.ui.entry.plainNumber
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The catalogues the app maintains (lab tests stay in the web app), and the usual meals, which have a page of their own. */
enum class CatalogType(@StringRes val title: Int, val icon: ImageVector, val tone: Tone, val table: String) {
    Foods(R.string.catalog_foods, TablerIcons.Apple, Tone.Orange, "food_items"),
    Medications(R.string.catalog_medications, TablerIcons.Pill, Tone.Grape, "medication_defs"),
    Tags(R.string.catalog_tags, TablerIcons.Tag, Tone.Teal, "tags"),
    Containers(R.string.catalog_containers, TablerIcons.Cup, Tone.Blue, "containers"),
    Symptoms(R.string.catalog_symptoms, TablerIcons.Stethoscope, Tone.Pink, "symptom_defs"),
    UsualMeals(R.string.usual_meals_title, TablerIcons.ToolsKitchen2, Tone.Orange, "usual_meals");

    /** How many entries the catalogue has (archived ones included, as the web app counts them). */
    fun count(catalog: CatalogDto): Int = when (this) {
        Foods -> catalog.foods.size
        Medications -> catalog.medications.size
        Tags -> catalog.tags.size
        Containers -> catalog.containers.size
        Symptoms -> catalog.symptoms.size
        UsualMeals -> catalog.usualMeals.size
    }

    companion object {
        /** Those listed under More: names to pick from. */
        val catalogs: List<CatalogType> = entries - UsualMeals
    }
}

enum class ItemIssue { NameMissing, NameTooLong, VolumeRange, DoseInvalid, UnitMissing, TextTooLong, TimeMissing, FoodsMissing, FoodsTooMany }

class InvalidItem(val issues: Set<ItemIssue>) : Exception(issues.joinToString())

/** Who the row is: a new one with its client id and creation time, or a change based on [baseRev]. */
data class ItemIdentity(val id: String? = null, val createdAt: Long? = null, val baseRev: Long? = null)

/**
 * The editable content of a catalogue sheet; kept in the SavedStateHandle as JSON. Fields the sheet does not show
 * (sort order, a tag's colour) travel along unchanged.
 */
@Serializable
sealed interface ItemDraft {
    val name: String
    val active: Boolean

    fun withActive(active: Boolean): ItemDraft
}

@Serializable
@SerialName("food")
data class FoodItemDraft(
    override val name: String = "",
    val category: String = "OTHER",
    val histamineLevel: Int? = null,
    val histamineRich: Boolean = false,
    val liberator: Boolean = false,
    val daoBlocker: Boolean = false,
    val proteinRich: Boolean = false,
    /** Set only by the person – never by the app (ADR 0008/0012). */
    val tolerance: String = "UNKNOWN",
    val notes: String = "",
    override val active: Boolean = true,
) : ItemDraft {
    override fun withActive(active: Boolean) = copy(active = active)
}

@Serializable
@SerialName("medication")
data class MedicationItemDraft(
    override val name: String = "",
    val unit: String = "mg",
    val dose: String = "",
    val kind: String? = null,
    val asNeeded: Boolean = false,
    val brand: String = "",
    val excipients: String = "",
    override val active: Boolean = true,
    val sortOrder: Int = 0,
) : ItemDraft {
    override fun withActive(active: Boolean) = copy(active = active)
}

@Serializable
@SerialName("tag")
data class TagItemDraft(
    override val name: String = "",
    val category: String = "TRIGGER",
    /** Only for symptom tags: the symptom they stand for. */
    val symptomDefId: String? = null,
    override val active: Boolean = true,
    val sortOrder: Int = 0,
    val color: String? = null,
) : ItemDraft {
    override fun withActive(active: Boolean) = copy(active = active)
}

@Serializable
@SerialName("container")
data class ContainerItemDraft(
    override val name: String = "",
    val volume: String = "250",
    override val active: Boolean = true,
    val sortOrder: Int = 0,
) : ItemDraft {
    override fun withActive(active: Boolean) = copy(active = active)
}

@Serializable
@SerialName("symptom")
data class SymptomItemDraft(
    /** Empty keeps the localised name of a built-in symptom. */
    override val name: String = "",
    val organSystem: String = "OTHER",
    override val active: Boolean = true,
    val sortOrder: Int = 0,
    /** Set for built-in symptoms. */
    val seedKey: String? = null,
) : ItemDraft {
    override fun withActive(active: Boolean) = copy(active = active)
}

/** A usual meal (ADR 0024). It cannot be archived: deleting it leaves its entries alone. */
@Serializable
@SerialName("usualMeal")
data class UsualMealItemDraft(
    override val name: String = "",
    /** `HH:mm`; null until the person picks it. */
    val time: String? = null,
    val foodIds: List<String> = emptyList(),
    val size: String = "LARGE",
    val preparation: String? = null,
) : ItemDraft {
    override val active: Boolean get() = true

    override fun withActive(active: Boolean) = this
}

fun newDraft(type: CatalogType): ItemDraft = when (type) {
    CatalogType.Foods -> FoodItemDraft()
    CatalogType.Medications -> MedicationItemDraft()
    CatalogType.Tags -> TagItemDraft()
    CatalogType.Containers -> ContainerItemDraft()
    CatalogType.Symptoms -> SymptomItemDraft()
    CatalogType.UsualMeals -> UsualMealItemDraft()
}

fun FoodDto.toDraft() = FoodItemDraft(
    name, category, histamineLevel, isHistamineRich, isLiberator, isDaoBlocker, isProteinRich, tolerance, notes.orEmpty(), isActive,
)

fun MedicationDefDto.toDraft() = MedicationItemDraft(
    name, unit, defaultDose?.let(::plainNumber).orEmpty(), kind, asNeeded, brand.orEmpty(), excipients.orEmpty(), isActive, sortOrder,
)

fun TagDto.toDraft() = TagItemDraft(name, category, symptomDefId, isActive, sortOrder, color)

fun ContainerDto.toDraft() = ContainerItemDraft(name, "$volumeMl", isActive, sortOrder)

fun SymptomDefDto.toDraft() = SymptomItemDraft(name.orEmpty(), organSystem, isActive, sortOrder, seedKey)

fun UsualMealDto.toDraft() = UsualMealItemDraft(name, time, foodIds, size, preparation)

private fun textIssue(text: String, max: Int = Rules.COMMENT_MAX) = if (text.trim().length > max) setOf(ItemIssue.TextTooLong) else emptySet()

private fun nameIssues(name: String, required: Boolean = true): Set<ItemIssue> = setOfNotNull(
    ItemIssue.NameMissing.takeIf { required && name.isBlank() },
    ItemIssue.NameTooLong.takeIf { name.trim().length > Rules.NAME_MAX },
)

private fun check(issues: Set<ItemIssue>) {
    if (issues.isNotEmpty()) throw InvalidItem(issues)
}

private fun String.orNull(): String? = trim().ifEmpty { null }

/** The checks of the server's validation, from the shared rules (an invalid sheet is not sent). */
fun ItemDraft.validate(): Unit = when (this) {
    is FoodItemDraft -> check(nameIssues(name) + textIssue(notes))
    is MedicationItemDraft -> {
        val dose = parseDecimal(dose)
        check(
            nameIssues(name) + textIssue(excipients) + setOfNotNull(
                ItemIssue.UnitMissing.takeIf { unit.isBlank() },
                ItemIssue.DoseInvalid.takeIf { this.dose.isNotBlank() && (dose == null || dose !in Rules.DOSE) },
            ),
        )
    }
    is TagItemDraft -> check(nameIssues(name))
    is ContainerItemDraft -> check(nameIssues(name) + setOfNotNull(ItemIssue.VolumeRange.takeIf { volume.trim().toLongOrNull()?.let { it in Rules.CONTAINER_VOLUME_ML } != true }))
    is SymptomItemDraft -> check(nameIssues(name, required = seedKey == null))
    is UsualMealItemDraft -> check(
        nameIssues(name) + setOfNotNull(
            ItemIssue.TimeMissing.takeIf { time == null },
            ItemIssue.FoodsMissing.takeIf { foodIds.isEmpty() },
            ItemIssue.FoodsTooMany.takeIf { foodIds.size > Rules.MAX_MEAL_FOODS },
        ),
    )
}

fun FoodItemDraft.input(identity: ItemIdentity): FoodInput {
    validate()
    return FoodInput(
        name = name.trim(),
        category = category.takeIf { it in Rules.FOOD_CATEGORIES } ?: "OTHER",
        isProteinRich = proteinRich,
        isHistamineRich = histamineRich,
        isActive = active,
        histamineLevel = histamineLevel?.takeIf { it.toLong() in Rules.HISTAMINE_LEVEL },
        isLiberator = liberator,
        isDaoBlocker = daoBlocker,
        tolerance = tolerance.takeIf { it in Rules.TOLERANCES } ?: "UNKNOWN",
        notes = notes.orNull(),
        baseRev = identity.baseRev,
        id = identity.id,
        createdAt = identity.createdAt,
    )
}

fun MedicationItemDraft.input(identity: ItemIdentity): MedicationDefInput {
    validate()
    return MedicationDefInput(
        name = name.trim(),
        unit = unit.trim(),
        defaultDose = parseDecimal(dose),
        sortOrder = sortOrder,
        isActive = active,
        kind = kind?.takeIf { it in Rules.MEDICATION_KINDS },
        asNeeded = asNeeded,
        brand = brand.orNull(),
        excipients = excipients.orNull(),
        baseRev = identity.baseRev,
        id = identity.id,
        createdAt = identity.createdAt,
    )
}

fun TagItemDraft.input(identity: ItemIdentity): TagInput {
    validate()
    return TagInput(
        name = name.trim(),
        category = category.takeIf { it in Rules.TAG_CATEGORIES } ?: "OTHER",
        color = color,
        sortOrder = sortOrder,
        isActive = active,
        symptomDefId = symptomDefId.takeIf { category == "SYMPTOM" },
        baseRev = identity.baseRev,
        id = identity.id,
        createdAt = identity.createdAt,
    )
}

fun ContainerItemDraft.input(identity: ItemIdentity): ContainerInput {
    validate()
    return ContainerInput(
        name = name.trim(),
        volumeMl = volume.trim().toInt(),
        sortOrder = sortOrder,
        isActive = active,
        baseRev = identity.baseRev,
        id = identity.id,
        createdAt = identity.createdAt,
    )
}

fun SymptomItemDraft.input(identity: ItemIdentity): SymptomDefInput {
    validate()
    return SymptomDefInput(
        name = name.orNull(),
        organSystem = organSystem.takeIf { it in Rules.ORGAN_SYSTEMS } ?: "OTHER",
        sortOrder = sortOrder,
        isActive = active,
        baseRev = identity.baseRev,
        id = identity.id,
        createdAt = identity.createdAt,
    )
}

fun UsualMealItemDraft.input(identity: ItemIdentity): UsualMealInput {
    validate()
    return UsualMealInput(name.trim(), time!!, foodIds, size, preparation, identity.baseRev, identity.id, identity.createdAt)
}
