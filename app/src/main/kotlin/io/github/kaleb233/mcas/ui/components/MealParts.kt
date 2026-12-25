package io.github.kaleb233.mcas.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import com.mcas.core.Rules
import com.mcas.core.api.FoodDto
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.designsystem.component.ChipGroup
import io.github.kaleb233.mcas.designsystem.component.ChoiceChip
import io.github.kaleb233.mcas.designsystem.component.FieldLabel
import io.github.kaleb233.mcas.designsystem.component.SegmentedPicker
import io.github.kaleb233.mcas.designsystem.component.SubtleButton
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.Spacing
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.ui.foodCategoryLabel
import io.github.kaleb233.mcas.ui.mealSizeLabel
import io.github.kaleb233.mcas.ui.preparationLabel

/** The foods of a meal as chips; more are picked from the catalogue, and one that is missing there is added on the way. */
@Composable
fun FoodsField(ids: List<String>, foods: List<FoodDto>, locked: Boolean, error: String?, onChange: ((List<String>) -> List<String>) -> Unit, onCreate: (String) -> Unit) {
    val res = LocalResources.current
    var picking by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        FieldLabel(stringResource(R.string.meal_foods))
        ChipGroup {
            for (id in ids) {
                ChoiceChip(foods.firstOrNull { it.id == id }?.name ?: "?", true, { if (!locked) onChange { it - id } }, tone = Tone.Orange)
            }
        }
        SubtleButton(stringResource(R.string.meal_pick_foods), { picking = true }, icon = TablerIcons.Plus)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
    if (picking && !locked) {
        SearchSelectDialog(
            stringResource(R.string.meal_foods),
            foods.filter { it.isActive || it.id in ids }
                .sortedWith(compareBy({ res.getString(foodCategoryLabel(it.category)) }, { it.name.lowercase() }))
                .map { SelectOption(it.id, it.name, res.getString(foodCategoryLabel(it.category))) },
            ids.toSet(),
            multiple = true,
            onDismiss = { picking = false },
            onDone = { picked -> picking = false; onChange { now -> now.filter { it in picked } + picked.filterNot { it in now } } },
            onCreate = { name -> picking = false; onCreate(name) },
        )
    }
}

@Composable
fun MealSizeField(size: String, locked: Boolean, onChange: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        FieldLabel(stringResource(R.string.meal_size))
        SegmentedPicker(listOf("SNACK", "SMALL", "LARGE").map { it to stringResource(mealSizeLabel(it)) }, size, { if (!locked) onChange(it) })
    }
}

/** How a meal was prepared; null: not said. */
@Composable
fun MealPreparationField(preparation: String?, locked: Boolean, onChange: (String?) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        FieldLabel(stringResource(R.string.meal_preparation))
        ChipGroup {
            for (option in listOf(null) + Rules.MEAL_PREPARATIONS.sortedBy { PREPARATION_ORDER.indexOf(it) }) {
                ChoiceChip(stringResource(preparationLabel(option)), preparation == option, { if (!locked) onChange(option) }, tone = Tone.Orange)
            }
        }
        Text(stringResource(R.string.meal_preparation_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private val PREPARATION_ORDER = listOf("FRESH", "LEFTOVER", "PROCESSED", "EATING_OUT")
