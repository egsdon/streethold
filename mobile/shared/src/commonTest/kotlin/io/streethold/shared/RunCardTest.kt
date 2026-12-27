package io.streethold.shared

import io.streethold.contracts.api.activity.EffortType
import io.streethold.contracts.api.activity.Sport
import io.streethold.contracts.api.profile.UnitSystem
import io.streethold.designsystem.FitColors
import io.streethold.domain.ActivitySummary
import io.streethold.shared.activities.PaceColor
import io.streethold.shared.activities.worthSaying
import io.streethold.shared.home.ofToday
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.time.Instant
import kotlinx.datetime.TimeZone

class RunCardTest {
    private fun run(id: String, at: String, offset: Int? = null, hidden: Boolean = false) = ActivitySummary(
        id = id, sport = Sport.RUNNING, subSport = null, name = "Run", startAt = Instant.parse(at), utcOffsetS = offset,
        elapsedS = 1800.0, movingS = 1800.0, distanceM = 5000.0, avgSpeedMps = null, avgHr = null, totalAscentM = null, trainingLoad = null, polyline = null, hidden = hidden,
    )

    @Test
    fun homeShowsOnlyWhatWasDoneToday() {
        val rome = TimeZone.of("Europe/Rome")
        val now = Instant.parse("2026-12-27T19:00:00Z")
        val all = listOf(
            run("yesterday", "2026-12-26T22:30:00Z"), run("just after midnight", "2026-12-26T23:30:00Z"), run("morning", "2026-12-27T07:00:00Z"),
            run("hidden", "2026-12-27T08:00:00Z", hidden = true), run("still yesterday there", "2026-12-27T01:00:00Z", offset = -5 * 3600),
        )
        assertEquals(listOf("morning", "just after midnight"), all.ofToday(rome, now).map { it.id })
    }

    @Test
    fun thePaceHasAColourFromCoolToHot() {
        fun at(minutes: Int, seconds: Int = 0) = PaceColor.of(Sport.RUNNING, 1000.0 / (minutes * 60 + seconds))
        assertEquals(FitColors.Accent, at(4, 45))
        assertEquals(at(2, 50), at(3, 30), "no hotter than the quickest")
        assertEquals(at(8), at(12), "no cooler than the easiest")
        assertEquals(5, setOf(at(3), at(4, 45), at(5, 30), at(6, 30), at(8)).size)
        assertNotEquals(at(5), at(5, 10), "a little slower shows")
        assertNull(PaceColor.of(Sport.CYCLING, 8.0))
        assertNull(PaceColor.of(Sport.RUNNING, 0.0))
    }

    @Test
    fun aRecordIsToldInTheUnitsSomeoneCountsIn() {
        val all = listOf(EffortType.KM_5, EffortType.MILE_1, EffortType.KM_1)
        assertEquals(listOf(EffortType.KM_5, EffortType.KM_1), all.worthSaying(UnitSystem.METRIC))
        assertEquals(listOf(EffortType.KM_5, EffortType.MILE_1), all.worthSaying(UnitSystem.IMPERIAL))
    }
}
