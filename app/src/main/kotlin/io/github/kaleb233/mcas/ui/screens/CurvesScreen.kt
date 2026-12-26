package io.github.kaleb233.mcas.ui.screens

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.mcas.core.api.ScheduleDto
import com.mcas.core.api.TrialDto
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.data.reminder.Ratings
import io.github.kaleb233.mcas.designsystem.component.BarChart
import io.github.kaleb233.mcas.designsystem.component.CellRow
import io.github.kaleb233.mcas.designsystem.component.ChartBar
import io.github.kaleb233.mcas.designsystem.component.ChartFrame
import io.github.kaleb233.mcas.designsystem.component.ChartLabel
import io.github.kaleb233.mcas.designsystem.component.ChartLine
import io.github.kaleb233.mcas.designsystem.component.ChartSpan
import io.github.kaleb233.mcas.designsystem.component.ChipGroup
import io.github.kaleb233.mcas.designsystem.component.ChoiceChip
import io.github.kaleb233.mcas.designsystem.component.LineChart
import io.github.kaleb233.mcas.designsystem.component.McasCard
import io.github.kaleb233.mcas.designsystem.component.Notice
import io.github.kaleb233.mcas.designsystem.component.OutlineButton
import io.github.kaleb233.mcas.designsystem.component.SectionLabel
import io.github.kaleb233.mcas.designsystem.component.SpanRows
import io.github.kaleb233.mcas.designsystem.component.SubtleButton
import io.github.kaleb233.mcas.designsystem.component.TonalButton
import io.github.kaleb233.mcas.designsystem.component.chartMargin
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.DomainTones
import io.github.kaleb233.mcas.designsystem.theme.EnergyColors
import io.github.kaleb233.mcas.designsystem.theme.McasTheme
import io.github.kaleb233.mcas.designsystem.theme.Radii
import io.github.kaleb233.mcas.designsystem.theme.Spacing
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.designsystem.theme.wholeWords
import io.github.kaleb233.mcas.ui.components.Hint
import io.github.kaleb233.mcas.ui.currentLocale
import io.github.kaleb233.mcas.ui.formatDayHeader
import io.github.kaleb233.mcas.ui.formatDayMonth
import io.github.kaleb233.mcas.ui.formatDecimal
import io.github.kaleb233.mcas.ui.formatInt
import io.github.kaleb233.mcas.ui.formatMonthShort
import io.github.kaleb233.mcas.ui.formatRange
import io.github.kaleb233.mcas.ui.formatSigned
import io.github.kaleb233.mcas.ui.gradeLabel
import io.github.kaleb233.mcas.ui.history.CurveRange
import io.github.kaleb233.mcas.ui.history.CurveStep
import io.github.kaleb233.mcas.ui.history.CurveValues
import io.github.kaleb233.mcas.ui.history.Curves
import io.github.kaleb233.mcas.ui.history.CurvesData
import io.github.kaleb233.mcas.ui.history.MeasuredCurve
import io.github.kaleb233.mcas.ui.history.MedicationChange
import io.github.kaleb233.mcas.ui.history.ReactionCurve
import io.github.kaleb233.mcas.ui.history.Scale
import io.github.kaleb233.mcas.ui.positionInlineLabel
import io.github.kaleb233.mcas.ui.problemText
import io.github.kaleb233.mcas.ui.standing.samePlan
import io.github.kaleb233.mcas.ui.standing.standingTexts
import io.github.kaleb233.mcas.ui.today.Rating
import io.github.kaleb233.mcas.ui.trials.TrialTexts
import io.github.kaleb233.mcas.ui.trials.end
import io.github.kaleb233.mcas.ui.trials.start
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

data class CurvesActions(
    val setRange: (CurveRange) -> Unit = {},
    val earlier: () -> Unit = {},
    val later: () -> Unit = {},
    /** Marks the day or week with this date everywhere; null marks nothing. */
    val select: (LocalDate?) -> Unit = {},
    val zoom: (CurveStep) -> Unit = {},
    val openDay: (LocalDate) -> Unit = {},
    val retry: () -> Unit = {},
)

/**
 * The days of a range next to each other, one card per subject and only of what the person enters. The same day stands at the same place in
 * every chart; the one that is marked is told below, where it does not move the chart away under the finger, or beside the charts where the
 * page is wider than it is high.
 */
@Composable
fun CurvesPage(data: CurvesData, modifier: Modifier = Modifier, scroll: ScrollState = rememberScrollState(), actions: CurvesActions = CurvesActions()) {
    val (curves, selected) = data.curves to data.selected
    BoxWithConstraints(modifier) {
        val (width, height) = maxWidth to maxHeight
        when {
            curves == null || selected == null -> AllCharts(data, Modifier.fillMaxSize(), scroll, actions)
            width > height * 1.2f && width >= BESIDE -> Row {
                AllCharts(data, Modifier.weight(1f).fillMaxHeight(), scroll, actions)
                Selected(data, curves, selected, Modifier.width(width * 0.45f).fillMaxHeight(), actions)
            }
            else -> Column {
                AllCharts(data, Modifier.weight(1f).fillMaxWidth(), scroll, actions)
                Selected(data, curves, selected, Modifier.fillMaxWidth().heightIn(max = height * 0.5f), actions)
            }
        }
    }
}

/** Room enough for the charts and the marked day next to each other. */
private val BESIDE = 560.dp

@Composable
private fun AllCharts(data: CurvesData, modifier: Modifier, scroll: ScrollState, actions: CurvesActions) {
    val locale = currentLocale
    val curves = data.curves
    Column(
        modifier.verticalScroll(scroll).padding(horizontal = Spacing.md, vertical = Spacing.xs),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        ChipGroup {
            for ((range, label) in listOf(CurveRange.Weeks to R.string.curves_range_weeks, CurveRange.Months to R.string.curves_range_months, CurveRange.Year to R.string.reactions_range_year)) {
                ChoiceChip(stringResource(label), data.range == range, { actions.setRange(range) })
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(actions.earlier) { Icon(TablerIcons.ChevronLeft, stringResource(R.string.curves_earlier)) }
            Text(
                formatRange(data.end.minusDays(data.range.days - 1), data.end, data.today, locale),
                Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center,
            )
            IconButton(actions.later, enabled = data.end < data.today) { Icon(TablerIcons.ChevronRight, stringResource(R.string.curves_later)) }
        }
        when {
            curves == null && data.problem != null -> {
                val text = problemText(data.problem, LocalResources.current, offline = !data.online)
                Notice(text.title, Tone.Red, TablerIcons.AlertCircle, text = text.text)
                if (data.online) OutlineButton(stringResource(R.string.action_retry), actions.retry, icon = TablerIcons.Refresh)
            }
            curves == null -> Quiet(stringResource(R.string.label_loading))
            curves.isEmpty && curves.days.isEmpty() -> McasCard { Quiet(stringResource(R.string.curves_empty)) }
            curves.isEmpty -> McasCard { Quiet(stringResource(R.string.curves_no_curve)) }
            else -> Charts(data, curves) { step -> actions.select(curves.steps[step].last) }
        }
    }
}

@Composable
private fun Quiet(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

// ---- The charts ------------------------------------------------------------------------------

@Composable
private fun Charts(data: CurvesData, curves: Curves, onSelect: (Int) -> Unit) {
    val locale = currentLocale
    val weekly = data.range.stepDays > 1
    val dark = McasTheme.extra.dark
    fun whole(value: Double) = formatInt(value.roundToInt(), locale)

    // The means of a year stay close together; days use the whole scale.
    val far = if (weekly && curves.energy?.values.orEmpty().none { abs(it ?: 0.0) > 2 }) 2.0 else 3.0
    val energy = Scale(-far, far, listOf(-far, 0.0, far))
    val reactions = curves.reactions?.let { Scale.fromZero(if (weekly) it.counts.max().toDouble() else it.burden.max().toDouble()) }
    val wakes = curves.wakes?.let { Scale.fromZero(it.max().toDouble()) }
    val fluids = curves.fluids?.let { Scale.fromZero(it.day.zip(it.night) { day, night -> (day ?: 0.0) + (night ?: 0.0) }.max()) }
    fun known(vararg curves: MeasuredCurve?) = curves.flatMap { it?.values.orEmpty().filterNotNull() }
    val weight = Scale.around(known(curves.weightMorning, curves.weightEvening), finest = 0.1)
    val urineSg = Scale.around(known(curves.urineSg), finest = 0.001)
    val urineVolume = curves.urineVolume?.let { Scale.fromZero(known(it).max()) }
    val pulse = Scale.around(known(curves.pulse?.curve), finest = 1.0)
    val pressure = Scale.around(known(curves.pressure?.curve, curves.pressure?.lower), finest = 1.0)

    // The names of all scales are as wide as the widest, so that every day stands below itself.
    val texts = mapOf(
        energy to { value: Double -> formatSigned(value, locale) }, reactions to ::whole, wakes to ::whole, fluids to ::whole, weight to { formatDecimal(it, locale, weight?.digits ?: 0) },
        urineSg to { formatDecimal(it, locale, 3) }, urineVolume to ::whole, pulse to ::whole, pressure to ::whole,
    )
    fun grid(scale: Scale) = scale.ticks.map { ChartLabel(it.toFloat(), texts.getValue(scale)(it)) }
    val margin = chartMargin(texts.keys.filterNotNull().flatMap { scale -> grid(scale).map { it.text } })
    val frame = ChartFrame(curves.steps.size, margin, data.selected?.let(curves.steps::indexOf)?.takeIf { it >= 0 })
    val names = stepNames(data.range, curves.steps, locale)

    /** What is counted has no bar where there was nothing; of what was measured, 0 is a value as well. */
    @Composable
    fun bars(scale: Scale, color: Color, values: List<Double?>, counted: Boolean = true) = BarChart(
        frame, scale.min.toFloat(), scale.max.toFloat(), values.map { value -> listOfNotNull(value?.takeIf { it > 0 || !counted }?.let { ChartBar(0f, it.toFloat(), color) }) },
        grid = grid(scale), steps = names, onSelect = onSelect,
    )

    @Composable
    fun lines(scale: Scale, vararg lines: Pair<CurveValues, Color>) = LineChart(
        frame, scale.min.toFloat(), scale.max.toFloat(), lines.map { (values, color) -> ChartLine(values.map { it?.toFloat() }, color) }, grid = grid(scale), steps = names,
        reach = REACH_DAYS / data.range.stepDays, onSelect = onSelect,
    )
    val means = if (weekly) stringResource(R.string.curves_weekly_measured) else null

    Different(data, curves, frame, onSelect)
    curves.energy?.let { curve ->
        ChartCard(
            stringResource(R.string.checkin_energy), stringResource(R.string.curves_mean, formatSigned(curve.mean, locale)),
            stringResource(R.string.curves_filled, curve.filled, curve.days) + " · " + stringResource(if (weekly) R.string.curves_weekly else R.string.curves_line),
            weekly, onSelect, curves,
        ) {
            BarChart(
                frame, energy.min.toFloat(), energy.max.toFloat(), curve.values.map { value -> listOfNotNull(value?.let { ChartBar(0f, it.toFloat(), EnergyColors.of(it.roundToInt(), dark)) }) },
                grid = grid(energy), steps = names, line = curve.smooth.map { it?.toFloat() }, onSelect = onSelect,
            )
        }
    }
    if (curves.evenings != null) Evenings(curves, frame, weekly, onSelect)
    if (curves.reactions != null && reactions != null) {
        val curve = curves.reactions
        val pink = McasTheme.tone(Tone.Pink).filled
        ChartCard(
            stringResource(R.string.nav_reactions), stringResource(R.string.curves_total, formatInt(curve.total, locale)),
            stringResource(if (weekly) R.string.curves_count_weeks else R.string.curves_reactions_days), weekly, onSelect, curves,
        ) {
            if (weekly) {
                bars(reactions, pink, curve.counts.map { it.toDouble() })
            } else {
                Grades(curve, frame, onSelect)
                bars(reactions, pink, curve.burden.map { it.toDouble() })
            }
        }
    }
    if (curves.wakes != null && wakes != null) {
        ChartCard(
            stringResource(R.string.curves_wakes), stringResource(R.string.curves_total, formatInt(curves.wakes.sum(), locale)),
            stringResource(if (weekly) R.string.curves_count_weeks else R.string.curves_wakes_days), weekly, onSelect, curves,
        ) { bars(wakes, McasTheme.tone(Tone.Indigo).filled, curves.wakes.map { it.toDouble() }) }
    }
    if (curves.fluids != null && fluids != null) {
        val (blue, indigo) = McasTheme.tone(Tone.Cyan).filled to McasTheme.tone(Tone.Indigo).filled
        ChartCard(
            stringResource(R.string.day_fluids), stringResource(R.string.curves_mean, stringResource(R.string.unit_ml, whole(curves.fluids.mean))),
            stringResource(if (weekly) R.string.curves_weekly else R.string.curves_fluids_days), weekly, onSelect, curves,
        ) {
            BarChart(
                frame, 0f, fluids.max.toFloat(),
                curves.fluids.day.zip(curves.fluids.night) { day, night ->
                    val lower = (day ?: 0.0).toFloat()
                    listOfNotNull(ChartBar(0f, lower, blue).takeIf { lower > 0 }, ChartBar(lower, lower + (night ?: 0.0).toFloat(), indigo).takeIf { (night ?: 0.0) > 0 })
                },
                grid = grid(fluids), steps = names, onSelect = onSelect,
            )
            Keys(R.string.curves_day to blue, R.string.curves_night to indigo)
        }
    }
    if (weight != null) {
        val (morning, evening) = McasTheme.tone(Tone.Teal).filled to McasTheme.tone(Tone.Orange).filled
        ChartCard(
            stringResource(R.string.curves_weight), last(listOfNotNull(curves.weightMorning, curves.weightEvening).maxBy { it.lastDay }) { stringResource(R.string.curves_kg, formatDecimal(it, locale)) },
            means, weekly, onSelect, curves,
        ) {
            lines(weight, *listOfNotNull(curves.weightMorning?.let { it.values to morning }, curves.weightEvening?.let { it.values to evening }).toTypedArray())
            Keys(*listOfNotNull(curves.weightMorning?.let { R.string.curves_morning to morning }, curves.weightEvening?.let { R.string.curves_evening to evening }).toTypedArray())
        }
    }
    if (curves.urineSg != null && urineSg != null) {
        ChartCard(stringResource(R.string.checkin_urine_sg), last(curves.urineSg) { formatDecimal(it, locale, 3) }, means, weekly, onSelect, curves) {
            lines(urineSg, curves.urineSg.values to McasTheme.tone(Tone.Orange).filled)
        }
    }
    if (curves.urineVolume != null && urineVolume != null) {
        ChartCard(stringResource(R.string.curves_urine_volume), last(curves.urineVolume) { stringResource(R.string.unit_ml, whole(it)) }, means, weekly, onSelect, curves) {
            bars(urineVolume, McasTheme.tone(Tone.Orange).filled, curves.urineVolume.values, counted = false)
        }
    }
    if (curves.pulse != null && pulse != null) {
        val resting = curves.pulse
        ChartCard(
            "${stringResource(R.string.curves_pulse)} · ${stringResource(positionInlineLabel(resting.position))}", last(resting.curve) { stringResource(R.string.curves_pulse_value, whole(it)) }, means, weekly, onSelect, curves,
        ) { lines(pulse, resting.curve.values to McasTheme.tone(Tone.Red).filled) }
    }
    if (curves.pressure?.lower != null && pressure != null) {
        val (resting, diastolic) = curves.pressure to curves.pressure.lower
        val (upper, lower) = McasTheme.tone(Tone.Violet).filled to McasTheme.tone(Tone.Cyan).filled
        ChartCard(
            "${stringResource(R.string.curves_pressure)} · ${stringResource(positionInlineLabel(resting.position))}",
            last(resting.curve) { stringResource(R.string.curves_pressure_value, whole(it), whole(diastolic.last)) }, means, weekly, onSelect, curves,
        ) {
            lines(pressure, resting.curve.values to upper, diastolic.values to lower)
            Keys(R.string.curves_systolic to upper, R.string.curves_diastolic to lower)
        }
    }
}

/** Two measurements belong to one line if they are no further apart. */
private const val REACH_DAYS = 14

/** The highest grade of each day, as high as it is severe: also in a row of bad days every one is there to see. */
@Composable
private fun Grades(curve: ReactionCurve, frame: ChartFrame, onSelect: (Int) -> Unit) {
    val colors = (1..4).associateWith { McasTheme.tone(DomainTones.grade(it)).filled }
    val unknown = McasTheme.tone(Tone.Red).filled
    BarChart(
        frame, 0f, 4f,
        curve.counts.mapIndexed { step, count -> if (count == 0) emptyList() else curve.grades[step].let { listOf(ChartBar(0f, (it ?: 0).toFloat(), colors[it] ?: unknown)) } },
        height = 44.dp, grid = listOf(ChartLabel(0f, ""), ChartLabel(2f, "2"), ChartLabel(4f, "4")), onSelect = onSelect,
    )
}

@Composable
private fun last(curve: MeasuredCurve, text: @Composable (Double) -> String): String = stringResource(R.string.curves_last, text(curve.last))

/** One subject: its name, what it comes to, how to read the chart, and the chart. For a screen reader a double tap marks the newest day. */
@Composable
private fun ChartCard(title: String, value: String, hint: String?, weekly: Boolean, onSelect: (Int) -> Unit, curves: Curves, content: @Composable ColumnScope.() -> Unit) {
    val choose = stringResource(if (weekly) R.string.curves_choose_week else R.string.curves_choose)
    McasCard {
        Column(
            Modifier.fillMaxWidth().semantics(mergeDescendants = true) {
                onClick(choose) {
                    onSelect(curves.steps.lastIndex)
                    true
                }
            },
        ) {
            FlowTitle(title, value)
            if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        content()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlowTitle(title: String, value: String) = FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
    Text(title, Modifier.padding(end = Spacing.sm), style = MaterialTheme.typography.titleMedium.wholeWords())
    Text(value, style = MaterialTheme.typography.titleSmall)
}

/** What the colours of a chart stand for. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Keys(vararg keys: Pair<Int, Color>) = FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
    for ((label, color) in keys) Key(stringResource(label), color)
}

@Composable
private fun Key(text: String, color: Color) = Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.size(width = 14.dp, height = 8.dp).background(color, RoundedCornerShape(4.dp)))
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** The three answers of the evening, a row of cells for each, with how often it was not as usual. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Evenings(curves: Curves, frame: ChartFrame, weekly: Boolean, onSelect: (Int) -> Unit) {
    val evenings = curves.evenings ?: return
    val logs = curves.steps.flatMap { it.days }.mapNotNull { curves.days[it]?.dailyLog }
    McasCard {
        Text(stringResource(R.string.curves_evenings), style = MaterialTheme.typography.titleMedium.wholeWords())
        for ((label, cells, tone, answers, more, less) in listOf(
            EveningRow(R.string.evening_thirst, evenings.thirst, Tone.Blue, logs.mapNotNull { it.thirst }, R.string.evening_more, R.string.evening_less),
            // The one before the day: its waking up stands at the day on which it began.
            EveningRow(R.string.evening_night_before, evenings.night, Tone.Indigo, logs.mapNotNull { it.nightRating }, R.string.evening_worse, R.string.evening_better),
            EveningRow(R.string.evening_complaints, evenings.complaints, Tone.Pink, logs.mapNotNull { it.complaints }, R.string.evening_more, R.string.evening_less),
        )) {
            val counts = listOf(answers.count { it > 0 } to more, answers.count { it < 0 } to less).filter { it.first > 0 }
                .map { (n, word) -> stringResource(R.string.curves_evening_count, n, stringResource(word)) }
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
                FlowRow(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(label), Modifier.padding(end = Spacing.sm), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                    Text(
                        counts.ifEmpty { listOf(if (answers.isEmpty()) "–" else stringResource(R.string.evening_same)) }.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                CellRow(frame, cells, McasTheme.tone(tone).filled, onSelect = onSelect)
            }
        }
        Hint(stringResource(if (weekly) R.string.curves_evening_legend_weeks else R.string.curves_evening_legend))
    }
}

private data class EveningRow(val label: Int, val cells: CurveValues, val tone: Tone, val answers: List<Int>, val more: Int, val less: Int)

// ---- What was different ----------------------------------------------------------------------

/** So many of them say what was different before the rest is folded away: over a year there are many. */
private const val FEW = 4

/** Something that was different: in words, and when. */
private class Difference(val text: String, val spans: List<ChartSpan>)

/** What was tried and what changed in the medication, each above the same days. What is over longest comes last. */
@Composable
private fun Different(data: CurvesData, curves: Curves, frame: ChartFrame, onSelect: (Int) -> Unit) {
    if (curves.trials.isEmpty() && curves.medications.isEmpty()) return
    val (teal, grape) = McasTheme.tone(Tone.Teal).filled to McasTheme.tone(Tone.Grape).filled
    fun step(date: LocalDate) = curves.steps.indexOfFirst { date in it }.takeIf { it >= 0 }
    fun span(first: LocalDate, last: LocalDate?, color: Color) = ChartSpan(step(first) ?: 0, last?.let(::step) ?: curves.steps.lastIndex, color)
    val differences = curves.medications.asReversed().map { change ->
        Difference(medicationText(change, data, curves.steps.first().first, data.end), change.phases.map { span(LocalDate.parse(it.startDate), it.endDate?.let(LocalDate::parse), grape) })
    } + curves.trials.asReversed().map { Difference(trialText(it, data), listOf(span(it.start, it.end, teal))) }
    var all by rememberSaveable { mutableStateOf(false) }
    val few = differences.size <= FEW + 1
    McasCard {
        SectionLabel(stringResource(R.string.curves_different))
        for (difference in if (all || few) differences else differences.take(FEW)) {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
                Text(difference.text, style = MaterialTheme.typography.bodySmall)
                SpanRows(frame, listOf(difference.spans), onSelect = onSelect)
            }
        }
        if (!few) SubtleButton(if (all) stringResource(R.string.curves_show_less) else stringResource(R.string.curves_show_all, differences.size), { all = !all })
    }
}

@Composable
private fun trialText(trial: TrialDto, data: CurvesData): String {
    val locale = currentLocale
    return stringResource(R.string.curves_trial, TrialTexts(LocalResources.current, locale).name(trial, data.catalog), formatRange(trial.start, trial.end, data.today, locale))
}

/** "Famotidine: from 3 Nov 40 mg", "Cetirizine: from 2 Mar 10 mg 1× daily; until 5 Nov" – only what happened between [first] and [last]. */
@Composable
private fun medicationText(change: MedicationChange, data: CurvesData, first: LocalDate, last: LocalDate): String {
    val medication = data.catalog?.medications?.firstOrNull { it.id == change.medicationId }
    val locale = currentLocale
    val texts = standingTexts()
    fun plan(phase: ScheduleDto, before: ScheduleDto?): String? = when {
        before == null -> listOfNotNull(texts.dose(phase.dose, medication?.unit), texts.often(phase)).joinToString(" ").ifEmpty { null }
        samePlan(before, phase) -> null
        // The dose alone if nothing else changed, otherwise all of it: another time or rhythm is a change as well.
        phase.dose != null && samePlan(before.copy(dose = phase.dose), phase) -> texts.dose(phase.dose, medication?.unit)
        else -> texts.plan(phase, medication?.unit).takeIf { it != "–" }
    }
    val parts = change.phases.flatMapIndexed { i, phase ->
        val start = LocalDate.parse(phase.startDate)
        val end = phase.endDate?.let(LocalDate::parse)
        val next = change.phases.getOrNull(i + 1)?.let { LocalDate.parse(it.startDate) }
        listOfNotNull(
            if (start in first..last) listOfNotNull(stringResource(R.string.standing_from, formatDayMonth(start, locale)), plan(phase, change.phases.getOrNull(i - 1))).joinToString(" ") else null,
            // What may still go on tomorrow is not over, and what goes on with another plan is told as that.
            if (end != null && end in first..last && end < data.end && next != end.plusDays(1)) stringResource(R.string.standing_until, formatDayMonth(end, locale)) else null,
        )
    }
    return stringResource(R.string.curves_medication, medication?.name ?: "?", parts.joinToString("; "))
}

/** Names below a chart: the Mondays of four weeks, the months of more. */
private fun stepNames(range: CurveRange, steps: List<CurveStep>, locale: Locale): List<ChartLabel> = steps.mapIndexedNotNull { i, step ->
    when (range) {
        CurveRange.Weeks -> if (step.first.dayOfWeek == DayOfWeek.MONDAY) ChartLabel(i.toFloat(), formatDayMonth(step.first, locale)) else null
        else -> step.days.firstOrNull { it.dayOfMonth == 1 }?.let { ChartLabel(i.toFloat(), formatMonthShort(it, locale)) }
    }
}

// ---- The marked day --------------------------------------------------------------------------

/** What is known of the marked day or week, with a way to the one before and after it and to the day itself. */
@Composable
private fun Selected(data: CurvesData, curves: Curves, step: CurveStep, modifier: Modifier, actions: CurvesActions) {
    val locale = currentLocale
    val index = curves.steps.indexOf(step)
    Surface(modifier, color = McasTheme.extra.card, shape = RoundedCornerShape(topStart = Radii.xl, topEnd = Radii.xl), shadowElevation = 6.dp) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = Spacing.md, vertical = Spacing.xs), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton({ actions.select(curves.steps[index - 1].last) }, enabled = index > 0) {
                    Icon(TablerIcons.ChevronLeft, stringResource(if (step.isDay) R.string.action_previous_day else R.string.curves_previous_week))
                }
                Text(
                    if (step.isDay) formatDayHeader(step.first, data.today, locale) else formatRange(step.first, step.last, data.today, locale),
                    Modifier.weight(1f), style = MaterialTheme.typography.titleSmall.wholeWords(), textAlign = TextAlign.Center,
                )
                IconButton({ actions.select(curves.steps[index + 1].last) }, enabled = index < curves.steps.lastIndex) {
                    Icon(TablerIcons.ChevronRight, stringResource(if (step.isDay) R.string.action_next_day else R.string.curves_next_week))
                }
                IconButton({ actions.select(null) }) { Icon(TablerIcons.X, stringResource(R.string.curves_deselect)) }
            }
            if (step.isDay) DaySummary(curves.days[step.first], data.catalog) else WeekSummary(curves, step, index)
            for (change in curves.medicationsIn(step)) Text(medicationText(change, data, step.first, step.last), style = MaterialTheme.typography.bodyMedium)
            for (trial in curves.trialsIn(step)) Text(trialText(trial, data), style = MaterialTheme.typography.bodyMedium)
            if (step.isDay) {
                TonalButton(stringResource(R.string.history_open_day), { actions.openDay(step.first) }, icon = TablerIcons.Book2)
            } else {
                TonalButton(stringResource(R.string.curves_zoom), { actions.zoom(step) }, icon = TablerIcons.Search)
            }
        }
    }
}

/** What the charts show of a week, in words. */
@Composable
private fun WeekSummary(curves: Curves, step: CurveStep, index: Int) {
    val locale = currentLocale
    val days = step.days.mapNotNull(curves.days::get)
    if (days.isEmpty()) return Quiet(stringResource(R.string.curves_empty))
    val answers = days.map { Ratings.of(it.dailyLog) }
    val grade = curves.reactions?.grades?.get(index)
    fun ml(curve: CurveValues?) = curve?.get(index)?.let { formatInt(it.roundToInt(), locale) }
    val counts = listOfNotNull(
        curves.energy?.values?.get(index)?.let { stringResource(R.string.curves_energy_value, formatSigned(it, locale)) },
        curves.reactions?.counts?.get(index)?.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.history_reaction_count, it, it) },
        grade?.let { stringResource(gradeLabel(it)) },
        curves.wakes?.get(index)?.takeIf { it > 0 }?.let { stringResource(R.string.curves_wakes_value, it) },
    )
    val evenings = Rating.entries.mapNotNull { rating ->
        val said = listOf(1, -1).mapNotNull { value -> answers.count { rating.of(it) == value }.takeIf { it > 0 }?.let { stringResource(R.string.curves_evening_count, it, stringResource(rating.answer(value))) } }
        val label = stringResource(if (rating == Rating.Night) R.string.evening_night_before else rating.label)
        if (said.isEmpty()) null else "$label ${said.joinToString(", ")}"
    }
    val measured = listOfNotNull(
        curves.fluids?.day?.get(index)?.plus(curves.fluids.night[index] ?: 0.0)?.let { "${stringResource(R.string.day_fluids)} ${stringResource(R.string.curves_mean, stringResource(R.string.unit_ml, formatInt(it.roundToInt(), locale)))}" },
        curves.weightMorning?.values?.get(index)?.let { "${stringResource(R.string.checkin_weight_morning)} ${stringResource(R.string.curves_kg, formatDecimal(it, locale))}" },
        curves.weightEvening?.values?.get(index)?.let { "${stringResource(R.string.checkin_weight_evening)} ${stringResource(R.string.curves_kg, formatDecimal(it, locale))}" },
        curves.urineSg?.values?.get(index)?.let { "${stringResource(R.string.checkin_urine_sg)} ${formatDecimal(it, locale, 3)}" },
        ml(curves.urineVolume?.values)?.let { "${stringResource(R.string.curves_urine_volume)} ${stringResource(R.string.unit_ml, it)}" },
        ml(curves.pulse?.curve?.values)?.let { "${stringResource(R.string.curves_pulse)} ${stringResource(R.string.curves_pulse_value, it)}" },
        ml(curves.pressure?.curve?.values)?.let { upper -> ml(curves.pressure?.lower?.values)?.let { "${stringResource(R.string.curves_pressure)} ${stringResource(R.string.curves_pressure_value, upper, it)}" } },
    )
    val lines = listOf(counts, evenings, measured).filter { it.isNotEmpty() }.map { it.joinToString(" · ") }
    for (line in lines) Text(line.replaceFirstChar { it.titlecase(locale) }, style = MaterialTheme.typography.bodyMedium)
    if (lines.isEmpty()) Quiet(stringResource(R.string.curves_too_few))
}
