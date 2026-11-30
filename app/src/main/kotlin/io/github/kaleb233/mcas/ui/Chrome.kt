package io.github.kaleb233.mcas.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.designsystem.component.McasNavigationBar
import io.github.kaleb233.mcas.designsystem.component.NavItem
import io.github.kaleb233.mcas.designsystem.component.OutlineButton
import io.github.kaleb233.mcas.designsystem.component.PrimaryButton
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.Spacing

/** The four top-level destinations of the bottom navigation. */
enum class Destination(@StringRes val label: Int, val icon: ImageVector) {
    Today(R.string.nav_today, TablerIcons.LayoutDashboard),
    History(R.string.nav_history, TablerIcons.Calendar),
    Reactions(R.string.nav_reactions, TablerIcons.AlertTriangle),
    More(R.string.nav_more, TablerIcons.Dots),
}

/** Destinations the app has in this phase; History and Reactions come with 3c-2. */
val ACTIVE_DESTINATIONS = listOf(Destination.Today, Destination.More)

/** Background, the screen and the bottom navigation. */
@Composable
fun AppScaffold(
    selected: Destination,
    onSelect: (Destination) -> Unit,
    modifier: Modifier = Modifier,
    destinations: List<Destination> = Destination.entries,
    content: @Composable () -> Unit,
) {
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Box(Modifier.weight(1f)) { content() }
        McasNavigationBar(
            items = destinations.map { NavItem(stringResource(it.label), it.icon) },
            selected = destinations.indexOf(selected),
            onSelect = { onSelect(destinations[it]) },
        )
    }
}

/** Cancel and save at the end of an entry sheet. */
@Composable
fun SheetActions(onCancel: () -> Unit = {}, onSave: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        OutlineButton(stringResource(R.string.action_cancel), onCancel)
        Spacer(Modifier.size(Spacing.xs))
        PrimaryButton(stringResource(R.string.action_save), onSave)
    }
}
