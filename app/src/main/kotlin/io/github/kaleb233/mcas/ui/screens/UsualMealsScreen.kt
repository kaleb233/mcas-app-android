package io.github.kaleb233.mcas.ui.screens

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.designsystem.component.ConnectionBanner
import io.github.kaleb233.mcas.designsystem.component.EmptyState
import io.github.kaleb233.mcas.designsystem.component.McasCard
import io.github.kaleb233.mcas.designsystem.component.McasTopBar
import io.github.kaleb233.mcas.designsystem.component.NavRow
import io.github.kaleb233.mcas.designsystem.component.Notice
import io.github.kaleb233.mcas.designsystem.component.PrimaryButton
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.Spacing
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.ui.catalog.CatalogListState
import io.github.kaleb233.mcas.ui.timeText
import java.time.LocalTime

data class UsualMealsActions(
    val back: () -> Unit = {},
    val add: () -> Unit = {},
    val open: (String) -> Unit = {},
    val retry: () -> Unit = {},
)

/** The usual meals (ADR 0024): remembered once, entered in the evening or with one tap in Today. */
@Composable
fun UsualMealsScreen(
    state: CatalogListState,
    modifier: Modifier = Modifier,
    /** Whether there is a place for them: an older server has none. */
    possible: Boolean = true,
    scroll: ScrollState = rememberScrollState(),
    actions: UsualMealsActions = UsualMealsActions(),
) {
    val hint = MaterialTheme.typography.bodyMedium
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        McasTopBar(stringResource(R.string.usual_meals_title), onBack = actions.back, backLabel = stringResource(R.string.action_back))
        if (!state.online) ConnectionBanner(stringResource(R.string.offline_banner), action = stringResource(R.string.action_retry), onAction = actions.retry)
        Column(
            Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = Spacing.md, vertical = Spacing.xs),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Text(stringResource(R.string.usual_meals_intro), style = hint, color = color)
            val catalog = state.catalog
            if (catalog == null) {
                Text(stringResource(R.string.label_loading), style = hint, color = color)
                return@Column
            }
            if (!possible) {
                Notice(stringResource(R.string.usual_meals_old_server), Tone.Yellow, TablerIcons.InfoCircle)
                return@Column
            }
            PrimaryButton(stringResource(R.string.usual_meals_add), actions.add, Modifier.fillMaxWidth(), icon = TablerIcons.Plus)
            if (catalog.usualMeals.isEmpty()) {
                McasCard { EmptyState(TablerIcons.ToolsKitchen2, stringResource(R.string.usual_meals_empty)) }
                return@Column
            }
            val foods = catalog.foods.associate { it.id to it.name }
            McasCard {
                catalog.usualMeals.forEachIndexed { index, meal ->
                    if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    NavRow(
                        "${meal.name} · ${timeText(LocalTime.parse(meal.time))}", TablerIcons.ToolsKitchen2, Tone.Orange, { actions.open(meal.id) },
                        description = meal.foodIds.joinToString(", ") { foods[it] ?: "?" }.ifEmpty { stringResource(R.string.usual_meal_no_foods) },
                    )
                }
            }
            Text(stringResource(R.string.usual_meals_today_hint), style = hint, color = color)
        }
    }
}
