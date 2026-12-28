package io.streethold.shared

import io.streethold.contracts.api.integration.IntegrationCapabilitiesDto
import io.streethold.contracts.api.integration.IntegrationDto
import io.streethold.contracts.api.integration.IntegrationProvider
import io.streethold.contracts.api.integration.IntegrationStatus
import io.streethold.contracts.api.progress.ConsistencyDto
import io.streethold.contracts.api.progress.GarminVo2maxDto
import io.streethold.contracts.api.progress.NightDto
import io.streethold.contracts.api.progress.ProgressDto
import io.streethold.contracts.api.progress.RecoveryDto
import io.streethold.shared.home.HomeState
import io.streethold.shared.home.Insight
import io.streethold.shared.home.WatchNumbers
import io.streethold.shared.profile.WatchMakers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate

/** What Home says of the watch, and which watches there are. */
class WatchNumbersTest {
    private val today = LocalDate(2026, 12, 22)
    private fun garmin(status: IntegrationStatus) = IntegrationDto(IntegrationProvider.GARMIN, configured = true, status = status, capabilities = IntegrationCapabilitiesDto(activityImport = true, workoutPublish = false))
    private fun state(r: RecoveryDto?, status: IntegrationStatus = IntegrationStatus.NOT_CONNECTED) = HomeState(
        today, garmin = garmin(status),
        progress = ProgressDto(asOf = today, weeks = emptyList(), consistency = ConsistencyDto(0, 0, 0, 0), load = emptyList(), vo2max = emptyList(), records = emptyList(), recovery = r),
    )

    @Test
    fun homeShowsTheDaysNumbersAndLeavesTheWeeksOut() {
        val r = RecoveryDto(lastNight = NightDto(today, sleepSeconds = 26_100, sleepScore = 82, hrv = 52, hrvStatus = "BALANCED"), steps = 8_000, intensityMinutes = 90)
        val seen = assertIs<WatchNumbers.Found>(WatchNumbers.of(state(r), health = false))
        assertEquals(listOf(Insight.SLEEP, Insight.HRV, Insight.STEPS), seen.cards.map { it.insight })
    }

    @Test
    fun withoutAnyItOffersAWatchOrWaitsForTheOneThereIs() {
        assertFalse(assertIs<WatchNumbers.None>(WatchNumbers.of(state(null), health = false)).connected)
        assertFalse(assertIs<WatchNumbers.None>(WatchNumbers.of(state(RecoveryDto()), health = false)).connected)
        assertTrue(assertIs<WatchNumbers.None>(WatchNumbers.of(state(null), health = true)).connected)
        assertTrue(assertIs<WatchNumbers.None>(WatchNumbers.of(state(null, IntegrationStatus.CONNECTED), health = false)).connected)
        // Not known yet, or no connection: nothing is said.
        assertEquals(WatchNumbers.Unknown, WatchNumbers.of(HomeState(today), health = false))
        assertEquals(WatchNumbers.Unknown, WatchNumbers.of(state(null).copy(garmin = null), health = false))
    }

    @Test
    fun theListIsOfThisPhonesWatches() {
        assertEquals("Apple Watch", WatchMakers.of(apple = true, garminHere = false).first().watch)
        val android = WatchMakers.of(apple = false, garminHere = false).map { it.watch }
        assertTrue("Garmin" in android && "Samsung Galaxy Watch" in android && "Apple Watch" !in android)
        assertFalse(WatchMakers.of(apple = false, garminHere = true).any { it.watch == "Garmin" }, "it has its own card")
    }
}
