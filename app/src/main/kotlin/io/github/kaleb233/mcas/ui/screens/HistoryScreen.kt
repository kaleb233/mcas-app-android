package io.github.kaleb233.mcas.ui.screens

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.DaySummaryDto
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.data.reminder.Ratings
import io.github.kaleb233.mcas.designsystem.component.CardTitle
import io.github.kaleb233.mcas.designsystem.component.ChipGroup
import io.github.kaleb233.mcas.designsystem.component.ConnectionBanner
import io.github.kaleb233.mcas.designsystem.component.McasCard
import io.github.kaleb233.mcas.designsystem.component.McasTopBar
import io.github.kaleb233.mcas.designsystem.component.Notice
import io.github.kaleb233.mcas.designsystem.component.StatusBadge
import io.github.kaleb233.mcas.designsystem.component.TonalButton
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.EnergyColors
import io.github.kaleb233.mcas.designsystem.theme.McasTheme
import io.github.kaleb233.mcas.designsystem.theme.Radii
import io.github.kaleb233.mcas.designsystem.theme.Spacing
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.designsystem.theme.contrastText
import io.github.kaleb233.mcas.ui.currentLocale
import io.github.kaleb233.mcas.ui.energyLabel
import io.github.kaleb233.mcas.ui.formatDate
import io.github.kaleb233.mcas.ui.formatDayHeader
import io.github.kaleb233.mcas.ui.formatInt
import io.github.kaleb233.mcas.ui.formatMonth
import io.github.kaleb233.mcas.ui.history.HistoryData
import io.github.kaleb233.mcas.ui.today.differences
import io.github.kaleb233.mcas.ui.problemText
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.time.temporal.WeekFields

data class HistoryActions(
    val previousMonth: () -> Unit = {},
    val nextMonth: () -> Unit = {},
    val select: (LocalDate) -> Unit = {},
    val openDay: (LocalDate) -> Unit = {},
    val retry: () -> Unit = {},
)

/** A month at a glance: energy of each day as colour, a dot for days with a reaction (web: Tabelle/Trends). */
@Composable
fun HistoryScreen(data: HistoryData, modifier: Modifier = Modifier, scroll: ScrollState = rememberScrollState(), actions: HistoryActions = HistoryActions()) {
    val locale = currentLocale
    val res = LocalResources.current
    val loaded = data.loaded == data.month
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        McasTopBar(stringResource(R.string.nav_history))
        when {
            !data.online -> ConnectionBanner(stringResource(R.string.offline_banner), action = stringResource(R.string.action_retry), onAction = actions.retry)
            data.problem != null && loaded -> ConnectionBanner(problemText(data.problem, res).title, action = stringResource(R.string.action_retry), onAction = actions.retry)
        }
        Column(
            Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = Spacing.md, vertical = Spacing.xs),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            McasCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(actions.previousMonth) { Icon(TablerIcons.ChevronLeft, stringResource(R.string.history_previous_month)) }
                    Text(formatMonth(data.month.year, data.month.monthValue, locale), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                    IconButton(actions.nextMonth, enabled = data.month < YearMonth.from(data.today)) {
                        Icon(TablerIcons.ChevronRight, stringResource(R.string.history_next_month))
                    }
                }
                MonthGrid(data, if (loaded) data.days else emptyMap(), actions.select)
                Legend()
            }
            McasCard {
                CardTitle(formatDayHeader(data.selected, data.today, locale))
                when {
                    loaded -> DaySummary(data.days[data.selected], data.catalog)
                    data.problem != null -> {
                        val text = problemText(data.problem, res, offline = !data.online)
                        Notice(text.title, Tone.Red, TablerIcons.AlertCircle, text = text.text)
                    }
                    else -> Text(stringResource(R.string.label_loading), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TonalButton(stringResource(R.string.history_open_day), { actions.openDay(data.selected) }, icon = TablerIcons.Book2)
            }
        }
    }
}

@Composable
private fun DaySummary(day: DaySummaryDto?, catalog: CatalogDto?) {
    val locale = currentLocale
    if (day == null) {
        Text(stringResource(R.string.timeline_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val energy = day.dailyLog?.energyLevel
    val symptomFree = day.dailyLog?.symptomFree == true
    val evening = Ratings.of(day.dailyLog)
    val skipped = day.skippedMedicationIds.distinct()
    if (energy != null || symptomFree || evening != Ratings() || day.reactionCount > 0 || skipped.isNotEmpty()) {
        ChipGroup {
            energy?.let {
                val tone = when {
                    it > 0 -> Tone.Green
                    it < 0 -> Tone.Orange
                    else -> Tone.Gray
                }
                StatusBadge("${stringResource(R.string.checkin_energy)}: ${stringResource(energyLabel(it))}", tone)
            }
            for (difference in evening.differences()) StatusBadge(stringResource(difference), Tone.Gray)
            if (evening.answered && evening.differences().isEmpty()) StatusBadge(stringResource(R.string.evening_as_usual), Tone.Gray, icon = TablerIcons.Check)
            if (symptomFree) StatusBadge(stringResource(R.string.history_symptom_free), Tone.Green, icon = TablerIcons.CircleCheck)
            if (day.reactionCount > 0) {
                StatusBadge(pluralStringResource(R.plurals.history_reaction_count, day.reactionCount, day.reactionCount), Tone.Red, icon = TablerIcons.AlertTriangle)
            }
            for (id in skipped) {
                val name = catalog?.medications?.firstOrNull { it.id == id }?.name ?: "?"
                StatusBadge(stringResource(R.string.standing_skipped_name, name), Tone.Orange, icon = TablerIcons.X)
            }
        }
    }
    val parts = buildList {
        add("${stringResource(R.string.day_fluids)}: ${stringResource(R.string.unit_ml, formatInt(day.fluidDayMl + day.fluidNightMl, locale))}")
        add("${stringResource(R.string.day_meals)}: ${formatInt(day.mealCount, locale)}")
        if (day.nightWakeCount > 0) add("${stringResource(R.string.day_wakes)}: ${day.nightWakeCount}×")
    }
    Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun MonthGrid(data: HistoryData, days: Map<LocalDate, DaySummaryDto>, select: (LocalDate) -> Unit) {
    val locale = currentLocale
    val firstDay = WeekFields.of(locale).firstDayOfWeek
    val weekdays = (0..6).map { firstDay.plus(it.toLong()) }
    val first = data.month.atDay(1)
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
                    Box(Modifier.weight(1f).aspectRatio(1f)) { if (date != null) DayCell(date, days[date], data, select) }
                }
            }
        }
    }
}

private fun weekdayLabel(day: DayOfWeek, locale: java.util.Locale): String =
    day.getDisplayName(TextStyle.SHORT, locale).removeSuffix(".").take(if (locale.language == "de") 2 else 3)

@Composable
private fun DayCell(date: LocalDate, day: DaySummaryDto?, data: HistoryData, select: (LocalDate) -> Unit) {
    val dark = McasTheme.extra.dark
    val energy = day?.dailyLog?.energyLevel
    val reactions = day?.reactionCount ?: 0
    val future = date.isAfter(data.today)
    val shape = RoundedCornerShape(Radii.xs)
    val background = when {
        future -> MaterialTheme.colorScheme.surfaceContainerLow
        energy == null -> EnergyColors.of(null, dark)
        else -> EnergyColors.of(energy, dark).copy(alpha = if (dark) 0.85f else 0.7f).compositeOver(McasTheme.extra.card)
    }
    // Read out as one: the date, the energy and the reactions of that day.
    val description = listOfNotNull(
        formatDate(date, currentLocale),
        energy?.let { "${stringResource(R.string.checkin_energy)}: ${stringResource(energyLabel(it))}" },
        if (reactions > 0) pluralStringResource(R.plurals.history_reaction_count, reactions, reactions) else null,
    ).joinToString(", ")
    Box(
        Modifier
            .fillMaxSize()
            .background(background, shape)
            .then(
                when (date) {
                    data.selected -> Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape)
                    data.today -> Modifier.border(1.dp, MaterialTheme.colorScheme.primary, shape)
                    else -> Modifier
                },
            )
            .then(if (future) Modifier else Modifier.clickable { select(date) })
            .clearAndSetSemantics {
                contentDescription = description
                if (!future) role = Role.Button
                selected = date == data.selected
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "${date.dayOfMonth}",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (date == data.today) FontWeight.Bold else FontWeight.Medium,
            color = if (future) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f) else contrastText(background),
        )
        if (reactions > 0) {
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

/** Energy scale and the reaction dot; wraps instead of breaking words with a very large font. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Legend() {
    val dark = McasTheme.extra.dark
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text("−3", style = MaterialTheme.typography.labelSmall)
            for (level in -3..3) Box(Modifier.size(12.dp).background(EnergyColors.of(level, dark), RoundedCornerShape(3.dp)))
            Text("+3", style = MaterialTheme.typography.labelSmall)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Box(Modifier.size(9.dp).background(Tone.Red.shades[7], CircleShape))
            Text(stringResource(R.string.history_legend_reaction), style = MaterialTheme.typography.labelSmall)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Box(Modifier.size(12.dp).background(EnergyColors.of(null, dark), RoundedCornerShape(3.dp)))
            Text(stringResource(R.string.history_legend_none), style = MaterialTheme.typography.labelSmall)
        }
    }
}
