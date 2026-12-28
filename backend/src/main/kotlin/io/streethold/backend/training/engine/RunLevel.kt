package io.streethold.backend.training.engine

import io.streethold.contracts.workout.Heat
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * What one run outdoors shows about how fast someone is now: of all its stretches the one that takes the most, hills
 * and heat counted. No one can tell whether it was run flat out, so it can only show too little: a run raises what is
 * known about a runner, never lowers it.
 */
data class RunLevel(
    val vo2max: Double,
    /** The stretch that shows it, as it was run. */
    val meters: Int,
    val seconds: Int,
) {
    companion object {
        /** Goes up when the reading changes: every run is read again then. */
        const val RULES = 1

        private val STRETCHES = listOf(1609.344, 2000.0, 3000.0, 4000.0, 5000.0, 6000.0, 8000.0, 10_000.0, 12_000.0, 15_000.0, 21_097.5, 30_000.0, 42_195.0)

        /** Faster than this over a mile or more is an error of the GPS. */
        private const val MAX_SPEED = 8.0

        /** [climbs]: whether height was measured well enough to give something for uphill. [feelsC]: how warm it felt, if known. */
        fun of(time: DoubleArray, distance: DoubleArray?, altitude: DoubleArray?, climbs: Boolean, feelsC: Double?): RunLevel? {
            if (distance == null) return null
            val idx = time.indices.filter { distance[it].isFinite() }
            if (idx.size < 2) return null
            val d = DoubleArray(idx.size)
            var far = Double.NEGATIVE_INFINITY
            idx.forEachIndexed { k, i -> far = max(far, distance[i]); d[k] = far }
            val t = DoubleArray(idx.size) { time[idx[it]] }
            val flat = Hills.flat(d, Hills.filled(altitude?.let { a -> DoubleArray(idx.size) { a[idx[it]] } }), climbs)
            val cool = 1 - (feelsC?.let(Heat::slower) ?: 0.0)
            var best: RunLevel? = null
            for (target in STRETCHES) {
                if (target > d.last() - d[0]) break
                var i = 0
                for (j in 1 until d.size) {
                    while (i + 1 < j && d[j] - d[i + 1] >= target) i++
                    if (d[j] - d[i] < target) continue
                    // It begins exactly [target] metres before sample j, between samples i and i + 1.
                    val f = if (d[i + 1] > d[i]) ((d[j] - target - d[i]) / (d[i + 1] - d[i])).coerceIn(0.0, 1.0) else 0.0
                    val seconds = t[j] - (t[i] + (t[i + 1] - t[i]) * f)
                    if (seconds <= 0 || target / seconds > MAX_SPEED) continue
                    val fitness = RunningFitness.fromPerformance(flat[j] - (flat[i] + (flat[i + 1] - flat[i]) * f), seconds * cool) ?: continue
                    if (best == null || fitness.vo2max > best.vo2max) best = RunLevel(fitness.vo2max, target.roundToInt(), seconds.roundToInt())
                }
            }
            return best
        }
    }
}

/** What a better level makes of a plan's paces. */
object PaceRaise {
    /** The most one run changes: more is a bicycle, or a jump of the GPS, or shows again in the next run. */
    const val MOST = 0.08

    /** Seconds per km that a change is worth. */
    const val LEAST = 5

    /** Tempo and intervals as [level] has them where that is faster than [now]; null when it isn't. Easy stays easy. */
    fun of(now: Paces, level: RunningFitness): Paces? {
        fun raised(now: Int, level: Int): Int {
            val to = maxOf((level / 5.0).roundToInt() * 5, kotlin.math.ceil(now * (1 - MOST) / 5).toInt() * 5, Paces.RANGE.first)
            return if (now - to >= LEAST) to else now
        }
        val new = now.copy(tempo = raised(now.tempo, level.thresholdSecondsPerKm), interval = raised(now.interval, level.intervalSecondsPerKm))
        return new.takeIf { it != now && it.interval <= it.tempo }
    }
}
