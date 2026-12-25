package io.github.kaleb233.mcas.ui.screens

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mcas.core.Rules
import com.mcas.core.api.CatalogDto
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.designsystem.component.BadgeStyle
import io.github.kaleb233.mcas.designsystem.component.ChipGroup
import io.github.kaleb233.mcas.designsystem.component.ConnectionBanner
import io.github.kaleb233.mcas.designsystem.component.EmptyState
import io.github.kaleb233.mcas.designsystem.component.LabeledField
import io.github.kaleb233.mcas.designsystem.component.McasCard
import io.github.kaleb233.mcas.designsystem.component.McasTopBar
import io.github.kaleb233.mcas.designsystem.component.SectionLabel
import io.github.kaleb233.mcas.designsystem.component.StatusBadge
import io.github.kaleb233.mcas.designsystem.component.SwitchRow
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.DomainTones
import io.github.kaleb233.mcas.designsystem.theme.Radii
import io.github.kaleb233.mcas.designsystem.theme.Spacing
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.ui.catalog.CatalogListState
import io.github.kaleb233.mcas.ui.catalog.CatalogType
import io.github.kaleb233.mcas.ui.currentLocale
import io.github.kaleb233.mcas.ui.entry.plainNumber
import io.github.kaleb233.mcas.ui.foodCategoryLabel
import io.github.kaleb233.mcas.ui.medicationKindLabel
import io.github.kaleb233.mcas.ui.organLabel
import io.github.kaleb233.mcas.ui.symptomName
import io.github.kaleb233.mcas.ui.tagCategoryLabel
import io.github.kaleb233.mcas.ui.toleranceLabel

data class CatalogActions(
    val back: () -> Unit = {},
    val add: () -> Unit = {},
    val open: (String) -> Unit = {},
    val setQuery: (String) -> Unit = {},
    val setShowArchived: (Boolean) -> Unit = {},
    val retry: () -> Unit = {},
)

/** One catalogue entry as a list row. */
private data class CatalogRow(
    val id: String,
    val name: String,
    val details: String?,
    val active: Boolean,
    val badges: List<Pair<String, Tone>> = emptyList(),
    /** Symptoms are grouped by organ system, as in the web app. */
    val group: String? = null,
)

/** A catalogue (web: Lebensmittel, Medikamente, Einstellungen → Kataloge): search, archived on request, tap to edit. */
@Composable
fun CatalogScreen(
    state: CatalogListState,
    modifier: Modifier = Modifier,
    scroll: ScrollState = rememberScrollState(),
    actions: CatalogActions = CatalogActions(),
) {
    val type = state.type
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        McasTopBar(
            stringResource(type.title),
            onBack = actions.back,
            backLabel = stringResource(R.string.action_back),
            actions = { IconButton(actions.add) { Icon(TablerIcons.Plus, stringResource(R.string.catalog_item_new)) } },
        )
        if (!state.online) ConnectionBanner(stringResource(R.string.offline_banner), action = stringResource(R.string.action_retry), onAction = actions.retry)
        Column(
            Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = Spacing.md, vertical = Spacing.xs),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            LabeledField(stringResource(R.string.action_search), state.query, actions.setQuery, leadingIcon = TablerIcons.Search)
            SwitchRow(stringResource(R.string.catalog_show_archived), state.showArchived, actions.setShowArchived)
            val catalog = state.catalog
            if (catalog == null) {
                Text(stringResource(R.string.label_loading), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                return@Column
            }
            val all = rows(type, catalog)
            val shown = all.filter { (state.showArchived || it.active) && (state.query.isBlank() || it.name.contains(state.query.trim(), ignoreCase = true)) }
            if (shown.isEmpty()) {
                McasCard { EmptyState(type.icon, stringResource(if (all.isEmpty()) R.string.catalog_empty else R.string.catalog_no_match)) }
                return@Column
            }
            McasCard(padding = androidx.compose.foundation.layout.PaddingValues(vertical = Spacing.xs)) {
                var group: String? = null
                shown.forEachIndexed { index, row ->
                    if (row.group != null && row.group != group) {
                        group = row.group
                        SectionLabel(row.group, Modifier.padding(start = Spacing.md, top = Spacing.xs))
                    } else if (index > 0) {
                        HorizontalDivider(Modifier.padding(horizontal = Spacing.md), color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    ItemRow(row) { actions.open(row.id) }
                }
            }
        }
    }
}

@Composable
private fun ItemRow(row: CatalogRow, onClick: () -> Unit) {
    Surface(onClick = onClick, color = Color.Transparent, shape = RoundedCornerShape(Radii.md), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = Spacing.md, vertical = Spacing.xs), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                row.name,
                style = MaterialTheme.typography.bodyLarge,
                color = if (row.active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            row.details?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (row.badges.isNotEmpty() || !row.active) {
                ChipGroup {
                    if (!row.active) StatusBadge(stringResource(R.string.catalog_archived), Tone.Gray, style = BadgeStyle.Outline, icon = TablerIcons.Archive)
                    for ((text, tone) in row.badges) StatusBadge(text, tone)
                }
            }
        }
    }
}

@Composable
private fun rows(type: CatalogType, catalog: CatalogDto): List<CatalogRow> {
    val res = LocalResources.current
    val locale = currentLocale
    fun t(id: Int, vararg args: Any) = res.getString(id, *args)
    return when (type) {
        CatalogType.Foods -> catalog.foods.map { food ->
            val flags = listOfNotNull(
                t(R.string.food_histamine_rich).takeIf { food.isHistamineRich },
                t(R.string.food_liberator).takeIf { food.isLiberator },
                t(R.string.food_dao_blocker).takeIf { food.isDaoBlocker },
                t(R.string.food_protein_rich).takeIf { food.isProteinRich },
            )
            CatalogRow(
                food.id, food.name,
                listOfNotNull(t(foodCategoryLabel(food.category)), food.histamineLevel?.let { t(R.string.food_histamine_value, it) }).joinToString(" · "),
                food.isActive,
                // "unknown" on nearly every row would only be noise; the sheet shows it.
                listOfNotNull((t(toleranceLabel(food.tolerance)) to DomainTones.tolerance(food.tolerance)).takeIf { food.tolerance != "UNKNOWN" }) +
                    flags.map { it to Tone.Orange },
            )
        }
        CatalogType.Medications -> catalog.medications.map { med ->
            val dose = med.defaultDose?.let { "${plainNumber(it).replace('.', decimalSeparator(locale))} ${med.unit}" } ?: med.unit
            CatalogRow(
                med.id, med.name,
                listOfNotNull(dose, med.kind?.let { t(medicationKindLabel(it)) }, med.brand).joinToString(" · "),
                med.isActive,
                listOfNotNull((t(R.string.medication_as_needed) to Tone.Blue).takeIf { med.asNeeded }),
            )
        }
        CatalogType.Tags -> catalog.tags.map { tag ->
            CatalogRow(tag.id, tag.name, null, tag.isActive, listOf(t(tagCategoryLabel(tag.category)) to DomainTones.tagCategory(tag.category)))
        }
        CatalogType.Containers -> catalog.containers.map { container ->
            CatalogRow(container.id, container.name, t(R.string.unit_ml, "${container.volumeMl}"), container.isActive)
        }
        CatalogType.Symptoms -> Rules.ORGAN_SYSTEMS.flatMap { organ ->
            catalog.symptoms.filter { it.organSystem == organ }.map { symptom ->
                CatalogRow(symptom.id, symptomName(symptom, res), null, symptom.isActive, group = t(organLabel(organ)))
            }
        } + catalog.symptoms.filter { it.organSystem !in Rules.ORGAN_SYSTEMS }.map { symptom ->
            CatalogRow(symptom.id, symptomName(symptom, res), null, symptom.isActive, group = t(organLabel("OTHER")))
        }
        // They have a page of their own (UsualMealsScreen).
        CatalogType.UsualMeals -> emptyList()
    }
}

private fun decimalSeparator(locale: java.util.Locale): Char = java.text.DecimalFormatSymbols.getInstance(locale).decimalSeparator
