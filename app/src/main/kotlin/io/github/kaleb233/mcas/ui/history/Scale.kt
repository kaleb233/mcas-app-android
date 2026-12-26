package io.github.kaleb233.mcas.ui.history

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/** A scale with round numbers around what there is to show; [ticks] are those that get a line, with [digits] behind the point. */
class Scale(val min: Double, val max: Double, val ticks: List<Double>, val digits: Int = 0) {
    companion object {
        private val TOPS = listOf(1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 8.0, 10.0)
        private val STEPS = listOf(1.0, 2.0, 5.0, 10.0)

        /** From 0 to the next round number, for what is counted or added up. */
        fun fromZero(highest: Double): Scale {
            val unit = 10.0.pow(floor(log10(highest.coerceAtLeast(1.0))))
            val top = TOPS.first { it * unit >= highest } * unit
            return Scale(0.0, top, listOf(0.0, top))
        }

        /**
         * From just below to just above what was measured: from 0 on, all of it would look the same. Its steps are no smaller than the
         * [finest], in which the values are given. Null without a value.
         */
        fun around(values: List<Double>, finest: Double): Scale? {
            if (values.isEmpty()) return null
            val (low, high) = values.min() to values.max()
            // A quarter of the span, or something in proportion to a value that never changes.
            val raw = (((high - low) / 4).takeIf { it > 0 } ?: (abs(high) / 50)).coerceAtLeast(finest)
            val unit = 10.0.pow(floor(log10(raw)))
            val step = STEPS.first { it * unit >= raw * (1 - EXACT) } * unit
            val from = floor(low / step + EXACT)
            val to = ceil(high / step - EXACT).coerceAtLeast(from + 1)
            val steps = if ((to - from) % 2 == 0.0) listOf(from, (from + to) / 2, to) else listOf(from, to)
            return Scale(from * step, to * step, steps.map { it * step }, digits = (-floor(log10(step) + EXACT)).toInt().coerceAtLeast(0))
        }

        /** 1.015 / 0.005 is not quite 203 for a computer. */
        private const val EXACT = 1e-9
    }
}
