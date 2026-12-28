package io.streethold.backend.training.engine

import io.streethold.contracts.workout.Heat
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RunLevelTest {
    private class Run(val time: DoubleArray, val distance: DoubleArray, val altitude: DoubleArray)

    /** One sample a second: each part is metres, seconds per km and grade in percent. */
    private fun run(vararg parts: Triple<Int, Int, Double>): Run {
        val d = mutableListOf(0.0)
        val alt = mutableListOf(100.0)
        for ((meters, pace, grade) in parts) {
            val v = 1000.0 / pace
            repeat((meters / v).toInt()) { d += d.last() + v; alt += alt.last() + v * grade / 100 }
        }
        return Run(DoubleArray(d.size) { it.toDouble() }, d.toDoubleArray(), alt.toDoubleArray())
    }

    private fun level(r: Run, climbs: Boolean = true, feels: Double? = null) = RunLevel.of(r.time, r.distance, r.altitude, climbs, feels)

    @Test
    fun `a hard three kilometres in the middle of an easy run count in full`() {
        val l = assertNotNull(level(run(Triple(2000, 360, 0.0), Triple(3010, 250, 0.0), Triple(2000, 360, 0.0))))
        assertEquals(3000, l.meters)
        assertEquals(750, l.seconds, "3 km in 12:30")
        assertEquals(RunningFitness.fromPerformance(3000.0, 750.0)!!.vo2max, l.vo2max, 0.1)
        // Its fastest mile alone said much less.
        assertTrue(l.vo2max > RunningFitness.fromPerformance(1609.344, 1609.344 * 0.25)!!.vo2max + 1)
    }

    @Test
    fun `too short a run says nothing`() {
        assertNull(level(run(Triple(1200, 240, 0.0))))
        assertNull(RunLevel.of(DoubleArray(0), DoubleArray(0), null, true, null))
        assertNull(RunLevel.of(doubleArrayOf(0.0, 600.0), null, null, true, null))
    }

    @Test
    fun `downhill counts for less, and uphill for more where the watch measures height`() {
        val flat = level(run(Triple(3100, 260, 0.0)))!!.vo2max
        val down = level(run(Triple(3100, 260, -4.0)))!!.vo2max
        val up = level(run(Triple(3100, 260, 3.0)))!!.vo2max
        assertTrue(down < flat - 2, "$down against $flat")
        assertTrue(up > flat + 3, "$up against $flat")
        assertEquals(flat, level(run(Triple(3100, 260, 3.0)), climbs = false)!!.vo2max, 0.1, "a phone's height is too rough to give anything for")
        assertEquals(down, level(run(Triple(3100, 260, -4.0)), climbs = false)!!.vo2max, 0.1, "but downhill never makes anyone fitter")
    }

    @Test
    fun `small ups and downs are flat`() {
        val r = run(Triple(3100, 260, 0.0))
        val wavy = DoubleArray(r.distance.size) { 100 + 0.5 * kotlin.math.sin(r.distance[it] / 40) }
        assertEquals(level(r)!!.vo2max, RunLevel.of(r.time, r.distance, wavy, true, null)!!.vo2max, 0.2)
    }

    @Test
    fun `heat is taken out`() {
        val r = run(Triple(3100, 260, 0.0))
        assertEquals(level(r)!!.vo2max, level(r, feels = 15.0)!!.vo2max)
        assertTrue(level(r, feels = 30.0)!!.vo2max > level(r)!!.vo2max + 1.5)
        assertEquals(0.0, Heat.slower(8.0))
        assertEquals(0.03, Heat.slower(25.0), 1e-9)
        assertEquals(Heat.MOST, Heat.slower(48.0))
    }

    @Test
    fun `a better level makes tempo and intervals faster, a bit at a time, and nothing slower`() {
        val now = Paces(360, 300, 275)
        fun with(vo2max: Double) = PaceRaise.of(now, RunningFitness.ofVo2max(vo2max))
        assertNull(with(38.0), "a slower run says nothing")
        val a = assertNotNull(with(44.0))
        assertEquals(360, a.easy, "easy stays easy")
        assertTrue(a.tempo in 270..295 && a.interval in 250..270 && a.tempo % 5 == 0 && a.interval % 5 == 0, "$a")
        assertTrue(abs(a.tempo - RunningFitness.ofVo2max(44.0).thresholdSecondsPerKm) <= 3)
        val most = assertNotNull(with(75.0), "a bicycle, or a jump of the GPS")
        assertTrue(most.tempo >= 300 * 0.92 - 0.01 && most.interval >= 275 * 0.92 - 0.01, "at most 8 % at once: $most")
        assertNull(PaceRaise.of(a, RunningFitness.ofVo2max(44.0)), "the same run again changes nothing")
    }
}
