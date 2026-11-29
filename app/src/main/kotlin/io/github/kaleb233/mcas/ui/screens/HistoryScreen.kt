package io.github.kaleb233.mcas.ui.screens

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.designsystem.component.CardTitle
import io.github.kaleb233.mcas.designsystem.component.ChipGroup
import io.github.kaleb233.mcas.designsystem.component.McasCard
import io.github.kaleb233.mcas.designsystem.component.McasTopBar
import io.github.kaleb233.mcas.designsystem.component.StatusBadge
import io.github.kaleb233.mcas.designsystem.component.TonalButton
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.EnergyColors
import io.github.kaleb233.mcas.designsystem.theme.McasTheme
import io.github.kaleb233.mcas.designsystem.theme.Radii
import io.github.kaleb233.mcas.designsystem.theme.Spacing
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.designsystem.theme.contrastText
import androidx.compose.ui.graphics.compositeOver
import io.github.kaleb233.mcas.ui.HistoryState
import io.github.kaleb233.mcas.ui.currentLocale
import io.github.kaleb233.mcas.ui.energyLabel
import io.github.kaleb233.mcas.ui.formatDayHeader
import io.github.kaleb233.mcas.ui.formatInt
import io.github.kaleb233.mcas.ui.formatMonth
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.time.temporal.WeekFields

/** A month at a glance: energy of each day as colour, a dot for days with a reaction (web: Tabelle/Trends). */
@Composable
fun HistoryScreen(state: HistoryState, modifier: Modifier = Modifier, scroll: ScrollState = rememberScrollState()) {
    val locale = currentLocale
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        McasTopBar(stringResource(R.string.nav_history))
        Column(
            Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = Spacing.md, vertical = Spacing.xs),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            McasCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton({}) { Icon(TablerIcons.ChevronLeft, stringResource(R.string.history_previous_month)) }
                    Text(formatMonth(state.year, state.month, locale), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                    IconButton({}, enabled = state.month != state.today.monthValue || state.year != state.today.year) {
                        Icon(TablerIcons.ChevronRight, stringResource(R.string.history_next_month))
                    }
                }
                MonthGrid(state)
                Legend()
            }
            val selected = state.days[state.selected]
            McasCard {
                CardTitle(formatDayHeader(state.selected, state.today, locale))
                ChipGroup {
                    selected?.energy?.let {
                        val tone = when {
                            it > 0 -> Tone.Green
                            it < 0 -> Tone.Orange
                            else -> Tone.Gray
                        }
                        StatusBadge("${stringResource(R.string.checkin_energy)}: ${stringResource(energyLabel(it))}", tone)
                    }
                    if ((selected?.reactions ?: 0) > 0) {
                        StatusBadge(pluralStringResource(R.plurals.history_reaction_count, selected!!.reactions, selected.reactions), Tone.Red, icon = TablerIcons.AlertTriangle)
                    }
                }
                Text(
                    "${stringResource(R.string.day_fluids)}: ${stringResource(R.string.unit_ml, formatInt(state.selectedFluidsMl, locale))} · " +
                        "${stringResource(R.string.day_meals)}: ${state.selectedMeals}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                TonalButton(stringResource(R.string.history_open_day), {}, icon = TablerIcons.Book2)
            }
        }
    }
}

@Composable
private fun MonthGrid(state: HistoryState) {
    val locale = currentLocale
    val firstDay = WeekFields.of(locale).firstDayOfWeek
    val weekdays = (0..6).map { firstDay.plus(it.toLong()) }
    val first = LocalDate.of(state.year, state.month, 1)
    val offset = ((first.dayOfWeek.value - firstDay.value) + 7) % 7
    val cells: List<LocalDate?> = List(offset) { null } + (1..first.lengthOfMonth()).map { first.withDayOfMonth(it) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row {
            for (day in weekdays) {
                Text(
                    weekdayLabel(day, locale),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        for (week in cells.chunked(7)) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (index in 0 until 7) {
                    val date = week.getOrNull(index)
                    Box(Modifier.weight(1f).aspectRatio(1f)) { if (date != null) DayCell(date, state) }
                }
            }
        }
    }
}

private fun weekdayLabel(day: DayOfWeek, locale: java.util.Locale): String =
    day.getDisplayName(TextStyle.SHORT, locale).removeSuffix(".").take(if (locale.language == "de") 2 else 3)

@Composable
private fun DayCell(date: LocalDate, state: HistoryState) {
    val dark = McasTheme.extra.dark
    val day = state.days[date]
    val future = date.isAfter(state.today)
    val shape = RoundedCornerShape(Radii.xs)
    val card = McasTheme.extra.card
    val background = when {
        future -> MaterialTheme.colorScheme.surfaceContainerLow
        day?.energy == null -> EnergyColors.of(null, dark)
        else -> EnergyColors.of(day.energy, dark).copy(alpha = if (dark) 0.85f else 0.7f).compositeOver(card)
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(background, shape)
            .then(
                when (date) {
                    state.selected -> Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape)
                    state.today -> Modifier.border(1.dp, MaterialTheme.colorScheme.primary, shape)
                    else -> Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "${date.dayOfMonth}",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (date == state.today) FontWeight.Bold else FontWeight.Medium,
            color = if (future) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f) else contrastText(background),
        )
        if ((day?.reactions ?: 0) > 0) {
            // Strong red with a ring in the card colour, so it stands out on every energy colour.
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(3.dp)
                    .size(10.dp)
                    .background(McasTheme.extra.card, CircleShape)
                    .padding(1.5.dp)
                    .background(Tone.Red.shades[7], CircleShape),
            )
        }
    }
}

@Composable
private fun Legend() {
    val dark = McasTheme.extra.dark
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Text("−3", style = MaterialTheme.typography.labelSmall)
        for (level in -3..3) Box(Modifier.size(12.dp).background(EnergyColors.of(level, dark), RoundedCornerShape(3.dp)))
        Text("+3", style = MaterialTheme.typography.labelSmall)
        Box(Modifier.weight(1f))
        Box(Modifier.size(9.dp).background(Tone.Red.shades[7], CircleShape))
        Text(stringResource(R.string.history_legend_reaction), style = MaterialTheme.typography.labelSmall)
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Box(Modifier.size(12.dp).background(EnergyColors.of(null, dark), RoundedCornerShape(3.dp)))
        Text(stringResource(R.string.history_legend_none), style = MaterialTheme.typography.labelSmall)
    }
}
