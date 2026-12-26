package io.github.kaleb233.mcas.designsystem.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.kaleb233.mcas.designsystem.theme.McasTheme

/**
 * What all charts of a page share, so that the same day stands at the same place in each of them: as many [steps] as there are days, a
 * margin on the left for the names of the scales, and the step that is [selected], marked in every chart.
 */
@Immutable
data class ChartFrame(val steps: Int, val margin: Dp, val selected: Int? = null)

/** A name on a scale: a line of the grid, or a step below the chart. */
@Immutable
data class ChartLabel(val at: Float, val text: String)

/** A bar between two values; from 0 to 0 it is a small mark on the line, for a value that is there and happens to be 0. */
@Immutable
data class ChartBar(val from: Float, val to: Float, val color: Color)

@Immutable
data class ChartLine(val values: List<Float?>, val color: Color)

/** Steps that belong together, from the first to the last. */
@Immutable
data class ChartSpan(val first: Int, val last: Int, val color: Color)

/** The margin that holds every one of the [labels]. */
@Composable
fun chartMargin(labels: List<String>): Dp {
    val measurer = rememberTextMeasurer()
    val style = labelStyle()
    val density = LocalDensity.current
    return remember(labels, style, density) { with(density) { (labels.maxOfOrNull { measurer.measure(it, style).size.width } ?: 0).toDp() } + GAP }
}

/**
 * Bars on a scale from [min] to [max], one stack per step, with a [line] on top. Like all charts here it is silent for screen readers:
 * whoever shows it says the same in words.
 */
@Composable
fun BarChart(
    frame: ChartFrame,
    min: Float,
    max: Float,
    bars: List<List<ChartBar>>,
    modifier: Modifier = Modifier,
    height: Dp = 96.dp,
    grid: List<ChartLabel> = emptyList(),
    steps: List<ChartLabel> = emptyList(),
    line: List<Float?> = emptyList(),
    onSelect: (Int) -> Unit = {},
) {
    val ink = MaterialTheme.colorScheme.onSurface
    val card = McasTheme.extra.card
    Plot(frame, min, max, height, modifier, grid, steps, onSelect) {
        bars.forEachIndexed { step, stack -> for (bar in stack) bar(step, bar) }
        if (line.isNotEmpty()) curve(line, ink, card, end = true)
    }
}

/**
 * One or more lines on a scale, with a dot for every value. A line goes on to a value that is at most [reach] steps away: over a longer gap
 * nobody knows how it went.
 */
@Composable
fun LineChart(
    frame: ChartFrame,
    min: Float,
    max: Float,
    lines: List<ChartLine>,
    modifier: Modifier = Modifier,
    height: Dp = 96.dp,
    grid: List<ChartLabel> = emptyList(),
    steps: List<ChartLabel> = emptyList(),
    reach: Int = 1,
    onSelect: (Int) -> Unit = {},
) {
    val card = McasTheme.extra.card
    Plot(frame, min, max, height, modifier, grid, steps, onSelect) { for (line in lines) curve(line.values, line.color, card, reach, dots = true) }
}

/**
 * A row of cells, one per step: 0 is as usual, more than that as high as the row (the more, the stronger the colour), less a low one, null
 * nothing at all. Heights can be told apart in the narrowest cell, and what stands out is the difference, not the usual.
 */
@Composable
fun CellRow(frame: ChartFrame, cells: List<Double?>, color: Color, modifier: Modifier = Modifier, height: Dp = 18.dp, onSelect: (Int) -> Unit = {}) {
    val usual = MaterialTheme.colorScheme.surfaceContainerHighest
    val nothing = MaterialTheme.colorScheme.outlineVariant
    Plot(frame, 0f, 1f, height, modifier, emptyList(), emptyList(), onSelect) {
        cells.forEachIndexed { step, value ->
            if (value == null) {
                // Too narrow for an outline, a gap says the same.
                if (pitch >= 6.dp.toPx()) cell(left(step), pitch, nothing, nothingStroke())
                return@forEachIndexed
            }
            cell(left(step), pitch, usual)
            if (value > 0) cell(left(step), pitch, color.copy(alpha = value.toFloat().coerceIn(0.25f, 1f)))
            if (value < 0) cell(left(step), pitch, color, from = 1 - LESS)
        }
    }
}

/** Rows of spans, one below the other: what lasted from when to when. */
@Composable
fun SpanRows(frame: ChartFrame, rows: List<List<ChartSpan>>, modifier: Modifier = Modifier, onSelect: (Int) -> Unit = {}) {
    Plot(frame, 0f, 1f, SPAN * rows.size + SPAN_GAP * (rows.size - 1).coerceAtLeast(0), modifier, emptyList(), emptyList(), onSelect) {
        rows.forEachIndexed { row, spans ->
            val top = row * (SPAN + SPAN_GAP).toPx()
            for (span in spans) {
                val from = left(span.first) + 1.dp.toPx()
                val width = (left(span.last + 1) - 1.dp.toPx() - from).coerceAtLeast(3.dp.toPx())
                drawRoundRect(span.color, Offset(from, top), Size(width, SPAN.toPx()), CornerRadius(SPAN.toPx() / 2))
            }
        }
    }
}

// ---- Drawing -------------------------------------------------------------------------------

private val GAP = 8.dp
private val SPAN = 8.dp
private val SPAN_GAP = 4.dp

/** How much of a cell is filled for less than usual. */
private const val LESS = 0.4f

@Composable
private fun labelStyle(): TextStyle = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Normal)

/** The place of steps and values within a chart. */
private class PlotScope(
    draw: DrawScope, private val min: Float, private val max: Float, private val margin: Float, private val top: Float, private val plotHeight: Float, steps: Int,
) : DrawScope by draw {
    val pitch: Float = (size.width - margin) / steps

    fun left(step: Int): Float = margin + step * pitch

    fun middle(step: Int): Float = left(step) + pitch / 2

    fun y(value: Float): Float = top + (max - value) / (max - min) * plotHeight

    fun bar(step: Int, bar: ChartBar) {
        val width = minOf(pitch - minOf(4.dp.toPx(), pitch * 0.35f), 12.dp.toPx())
        val x = middle(step) - width / 2
        val round = CornerRadius(minOf(3.dp.toPx(), width / 2))
        val (a, b) = y(bar.from) to y(bar.to)
        if (a == b) {
            val half = 2.5.dp.toPx()
            drawRoundRect(bar.color, Offset(x, a - half), Size(width, 2 * half), round)
            return
        }
        // Square where it stands on the line, round at the end that says the value.
        val rect = Rect(x, minOf(a, b), x + width, maxOf(a, b).coerceAtLeast(minOf(a, b) + 1.dp.toPx()))
        val up = b < a
        val shape = RoundRect(
            rect, topLeft = if (up) round else CornerRadius.Zero, topRight = if (up) round else CornerRadius.Zero,
            bottomLeft = if (up) CornerRadius.Zero else round, bottomRight = if (up) CornerRadius.Zero else round,
        )
        drawPath(Path().apply { addRoundRect(shape) }, bar.color)
    }

    /** Breaks off where the next value is more than [reach] steps away; with [dots] every value has one, with [end] the newest. */
    fun curve(values: List<Float?>, color: Color, halo: Color, reach: Int = 1, dots: Boolean = false, end: Boolean = false) {
        val points = values.mapIndexedNotNull { step, value -> value?.let { step to Offset(middle(step), y(it)) } }
        val path = Path()
        points.forEachIndexed { i, (step, point) ->
            if (i == 0 || step - points[i - 1].first > reach) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
        }
        drawPath(path, halo, style = Stroke(5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawPath(path, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        val radius = minOf(3.5.dp.toPx(), pitch * 0.45f)
        val marked = if (dots) points else points.takeLast(1).filter { end }
        for ((_, point) in marked) {
            drawCircle(halo, radius + 1.5.dp.toPx(), point)
            drawCircle(color, radius, point)
        }
    }
}

@Composable
private fun Plot(
    frame: ChartFrame,
    min: Float,
    max: Float,
    height: Dp,
    modifier: Modifier,
    grid: List<ChartLabel>,
    steps: List<ChartLabel>,
    onSelect: (Int) -> Unit,
    content: PlotScope.() -> Unit,
) {
    val measurer = rememberTextMeasurer()
    val style = labelStyle()
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    val lines = MaterialTheme.colorScheme.outlineVariant
    // The dark scheme's container is darker than the card and would hardly be seen on it.
    val chosen = if (McasTheme.extra.dark) MaterialTheme.colorScheme.primary.copy(alpha = 0.28f) else MaterialTheme.colorScheme.primaryContainer
    val density = LocalDensity.current
    val textHeight = remember(style, density) { with(density) { measurer.measure("0", style).size.height.toDp() } }
    // The names of the scale stand beside their lines, also beside the top one.
    val above = if (grid.isEmpty()) 0.dp else textHeight / 2
    // Below the lowest name of the scale, which reaches half its height under the line.
    val between = if (grid.isEmpty()) 4.dp else textHeight / 2 + 1.dp
    val below = if (steps.isEmpty()) 0.dp else textHeight + between
    Canvas(modifier.fillMaxWidth().height(above + height + below).chooseStep(frame, onSelect).clearAndSetSemantics {}) {
        val plot = PlotScope(this, min, max, frame.margin.toPx(), above.toPx(), height.toPx(), frame.steps)
        frame.selected?.let { step ->
            val out = 1.dp.toPx()
            drawRoundRect(chosen, Offset(plot.left(step) - out, 0f), Size(plot.pitch + 2 * out, (above + height).toPx()), CornerRadius(4.dp.toPx()))
        }
        for (line in grid) {
            val y = plot.y(line.at)
            drawLine(lines, Offset(frame.margin.toPx(), y), Offset(size.width, y), 1.dp.toPx())
            val text = measurer.measure(line.text, style)
            drawText(text, dim, Offset(frame.margin.toPx() - GAP.toPx() - text.size.width, y - text.size.height / 2f))
        }
        plot.content()
        stepNames(steps, plot, measurer, style, dim, (above + height + between).toPx())
    }
}

/** The names below the chart, each under its step; those that would run into the one before are left out. */
private fun DrawScope.stepNames(names: List<ChartLabel>, plot: PlotScope, measurer: TextMeasurer, style: TextStyle, color: Color, top: Float) {
    var free = 0f
    for (name in names) {
        val text = measurer.measure(name.text, style)
        val left = (plot.left(0) + (name.at + 0.5f) * plot.pitch - text.size.width / 2f).coerceIn(0f, maxOf(0f, size.width - text.size.width))
        if (left < free) continue
        drawText(text, color, Offset(left, top))
        free = left + text.size.width + 6.dp.toPx()
    }
}

/** A tap chooses the step under it, a finger moving sideways the one it is at; up and down still scrolls the page. */
@Composable
private fun Modifier.chooseStep(frame: ChartFrame, onSelect: (Int) -> Unit): Modifier {
    val select by rememberUpdatedState(onSelect)
    fun PointerInputScope.choose(x: Float) {
        val margin = frame.margin.toPx()
        select(((x - margin) / (size.width - margin) * frame.steps).toInt().coerceIn(0, frame.steps - 1))
    }
    return pointerInput(frame.steps, frame.margin) { detectTapGestures { choose(it.x) } }
        .pointerInput(frame.steps, frame.margin) {
            detectHorizontalDragGestures { change, _ ->
                change.consume()
                choose(change.position.x)
            }
        }
}

/** The outline of a day of which nothing is known. */
fun DrawScope.nothingStroke(): Stroke = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 2.dp.toPx())))

/**
 * A cell of a strip, [pitch] wide with the gap to the next one and as high as the drawing, or only the part of it that begins [from] there;
 * with [outline] it is hollow.
 */
fun DrawScope.cell(left: Float, pitch: Float, color: Color, outline: Stroke? = null, from: Float = 0f) {
    val gap = minOf(2.dp.toPx(), pitch * 0.25f)
    val inset = (outline?.width ?: 0f) / 2
    val top = size.height * from
    val at = Offset(left + gap / 2 + inset, top + inset)
    val size = Size(pitch - gap - 2 * inset, size.height - top - 2 * inset)
    val corner = CornerRadius(minOf(3.dp.toPx(), size.width / 2, size.height / 2))
    if (outline == null) drawRoundRect(color, at, size, corner) else drawRoundRect(color, at, size, corner, outline)
}
