package dev.letsmoe.wayfare.ui.screens.newgame

import kotlin.math.abs

/**
 * A slider over a fixed list of values instead of a straight range. Sizes that span two orders of
 * magnitude (1 km to 500 km) would leave the useful city sizes in the first few pixels of a linear
 * slider; steps keep every size easy to hit.
 */
class StepScale(
    val values: List<Int>,
) {
    init {
        require(values.isNotEmpty() && values.zipWithNext().all { (a, b) -> a < b }) { "steps must be ascending" }
    }

    val lastIndex: Int get() = values.lastIndex

    /** The value at [index], which is clamped into the scale. */
    fun valueAt(index: Int): Int = values[index.coerceIn(0, lastIndex)]

    /** The index of the step closest to [value]; the smaller one when two are equally close. */
    fun indexOfNearest(value: Int): Int = values.indices.minBy { abs(values[it] - value) }
}
