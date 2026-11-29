package io.github.kaleb233.mcas.ui.screens

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.designsystem.component.CardTitle
import io.github.kaleb233.mcas.designsystem.component.ConnectionBanner
import io.github.kaleb233.mcas.designsystem.component.DateSwitcher
import io.github.kaleb233.mcas.designsystem.component.EmptyState
import io.github.kaleb233.mcas.designsystem.component.EnergyPicker
import io.github.kaleb233.mcas.designsystem.component.FieldLabel
import io.github.kaleb233.mcas.designsystem.component.LabeledField
import io.github.kaleb233.mcas.designsystem.component.McasCard
import io.github.kaleb233.mcas.designsystem.component.PickerField
import io.github.kaleb233.mcas.designsystem.component.QuickAddTile
import io.github.kaleb233.mcas.designsystem.component.StatTile
import io.github.kaleb233.mcas.designsystem.component.SwitchRow
import io.github.kaleb233.mcas.designsystem.component.TimelineRow
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.Spacing
import io.github.kaleb233.mcas.ui.EntryKind
import io.github.kaleb233.mcas.ui.TodayState
import io.github.kaleb233.mcas.ui.currentLocale
import io.github.kaleb233.mcas.ui.energyLabel
import io.github.kaleb233.mcas.ui.formatDayHeader
import io.github.kaleb233.mcas.ui.formatDecimal
import io.github.kaleb233.mcas.ui.formatInt
import io.github.kaleb233.mcas.ui.formatTime

/** The journal of one day: switch the day, log, check in, see the timeline (web: Tagebuch). */
@Composable
fun TodayScreen(
    state: TodayState,
    modifier: Modifier = Modifier,
    scroll: ScrollState = rememberScrollState(),
    onQuickAdd: (EntryKind) -> Unit = {},
    onEmergencyCard: () -> Unit = {},
) {
    val locale = currentLocale
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (state.offline) ConnectionBanner(stringResource(R.string.offline_banner), action = stringResource(R.string.action_retry))
        Column(
            Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = Spacing.md, vertical = Spacing.xs),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DateSwitcher(
                    date = formatDayHeader(state.date, state.today, locale),
                    todayLabel = if (state.date == state.today) stringResource(R.string.label_today) else null,
                    onPrevious = {},
                    onNext = {},
                    modifier = Modifier.weight(1f),
                    nextEnabled = state.date < state.today,
                    previousLabel = stringResource(R.string.action_previous_day),
                    nextLabel = stringResource(R.string.action_next_day),
                )
                IconButton(onEmergencyCard) { Icon(TablerIcons.Id, stringResource(R.string.card_title)) }
            }
            QuickAddGrid(onQuickAdd)
            McasCard {
                CardTitle(stringResource(R.string.checkin_title))
                FieldLabel(stringResource(R.string.checkin_energy))
                EnergyPicker(state.energy, {})
                state.energy?.let {
                    Text(stringResource(energyLabel(it)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                SwitchRow(
                    stringResource(R.string.checkin_symptom_free),
                    state.symptomFree,
                    {},
                    description = stringResource(R.string.checkin_symptom_free_hint),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    LabeledField(
                        stringResource(R.string.checkin_weight_morning),
                        state.weightMorningKg?.let { formatDecimal(it, locale) }.orEmpty(),
                        {},
                        Modifier.weight(1f),
                        suffix = "kg",
                        number = true,
                    )
                    PickerField(
                        stringResource(R.string.checkin_sleep_start),
                        state.sleepStart?.let(::formatTime) ?: "–",
                        {},
                        Modifier.weight(1f),
                        icon = TablerIcons.Clock,
                    )
                }
            }
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                StatTile(stringResource(R.string.day_fluids), stringResource(R.string.unit_ml, formatInt(state.fluidsMl, locale)), Modifier.weight(1f).fillMaxHeight())
                StatTile(stringResource(R.string.day_meals), formatInt(state.meals, locale), Modifier.weight(1f).fillMaxHeight())
                StatTile(stringResource(R.string.day_wakes), "${state.wakes}×", Modifier.weight(1f).fillMaxHeight())
            }
            McasCard {
                CardTitle(stringResource(R.string.timeline_title))
                if (state.timeline.isEmpty()) {
                    EmptyState(TablerIcons.Book2, stringResource(R.string.timeline_empty))
                } else {
                    for (item in state.timeline) {
                        TimelineRow(formatTime(item.time), item.kind.icon, item.tone, item.title, details = item.details)
                    }
                }
            }
        }
    }
}

/** All eight kinds, four per row; labels may wrap so large fonts never cut them off. */
@Composable
private fun QuickAddGrid(onQuickAdd: (EntryKind) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        for (row in EntryKind.entries.chunked(4)) {
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                for (kind in row) {
                    QuickAddTile(stringResource(kind.label), kind.icon, kind.tone, { onQuickAdd(kind) }, Modifier.weight(1f).fillMaxHeight())
                }
            }
        }
    }
}
