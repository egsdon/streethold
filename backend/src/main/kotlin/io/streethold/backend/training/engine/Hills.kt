package io.streethold.backend.training.engine

import kotlin.math.abs
import kotlin.math.max

/**
 * How far a run would have been on the flat for the same effort. Coaches count some 3.5 % for every percent uphill and
 * give back half of that downhill (Daniels' rule for hilly courses). The grade is that of whole pieces of [PIECE_M]
 * metres with the ground around them, as single samples of height jump about; less than [LEVEL] percent is flat.
 */
object Hills {
    private const val UP = 0.035
    private const val DOWN = 0.019
    private const val STEEPEST_UP = 15.0
    private const val STEEPEST_DOWN = 8.0
    private const val LEVEL = 1.0
    private const val PIECE_M = 100.0

    /**
     * The distance on the flat at each sample. [distance] only grows and [altitude] has a value at each sample; null
     * for a run without heights. Uphill counts only with [climbs]: where a barometer measured it.
     */
    fun flat(distance: DoubleArray, altitude: DoubleArray?, climbs: Boolean): DoubleArray {
        if (altitude == null || distance.size < 2) return distance
        val start = distance[0]
        val pieces = ((distance.last() - start) / PIECE_M).toInt()
        if (pieces < 1) return distance
        // The height at the end of each piece: the mean of a piece's length around it.
        val sums = DoubleArray(pieces + 1)
        val counts = IntArray(pieces + 1)
        for (i in distance.indices) {
            val at = ((distance[i] - start) / PIECE_M + 0.5).toInt()
            if (at <= pieces) { sums[at] += altitude[i]; counts[at]++ }
        }
        val factor = DoubleArray(pieces + 1) { 1.0 }
        for (p in 0 until pieces) {
            if (counts[p] == 0 || counts[p + 1] == 0) continue
            val percent = sums[p + 1] / counts[p + 1] - sums[p] / counts[p]
            factor[p] = when {
                abs(percent) < LEVEL -> 1.0
                percent > 0 -> if (climbs) 1 + UP * percent.coerceAtMost(STEEPEST_UP) else 1.0
                else -> 1 + DOWN * max(percent, -STEEPEST_DOWN)
            }
        }
        factor[pieces] = factor[pieces - 1]
        val out = DoubleArray(distance.size)
        for (i in 1 until distance.size) {
            val piece = ((distance[i] - start) / PIECE_M).toInt().coerceAtMost(pieces)
            out[i] = out[i - 1] + (distance[i] - distance[i - 1]) * factor[piece]
        }
        return out
    }

    /** [altitude] without its gaps; null when there is next to none of it. */
    fun filled(altitude: DoubleArray?): DoubleArray? {
        if (altitude == null || altitude.count(Double::isFinite) < altitude.size * 0.9) return null
        var last = altitude.first(Double::isFinite)
        return DoubleArray(altitude.size) { i -> if (altitude[i].isFinite()) altitude[i].also { last = it } else last }
    }
}
