package io.streethold.shared

import io.streethold.shared.profile.WatchMakers
import io.streethold.shared.profile.WatchStep
import io.streethold.shared.profile.isDone
import io.streethold.shared.profile.steps
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What a watch in the list asks for once it is tapped. */
class WatchStepsTest {
    private fun maker(watch: String, apple: Boolean) = WatchMakers.of(apple, garminHere = false).single { it.watch == watch }

    @Test
    fun aPhoneWithoutHealthConnectGetsItFirst() {
        assertEquals(listOf(WatchStep.GET_HEALTH, WatchStep.SHARE, WatchStep.ALLOW), maker("Garmin", apple = false).steps(healthHere = false))
        assertEquals(listOf(WatchStep.SHARE, WatchStep.ALLOW), maker("Garmin", apple = false).steps(healthHere = true))
    }

    @Test
    fun anAppleWatchOnlyHasToBeAllowed() {
        assertEquals(listOf(WatchStep.ALLOW), maker("Apple Watch", apple = true).steps(healthHere = true))
    }

    @Test
    fun everyMakersAppIsFoundInThisPhonesStore() {
        for (apple in listOf(true, false)) for (m in WatchMakers.of(apple, garminHere = false)) {
            val start = if (apple) "https://apps.apple.com/app/id" else "https://play.google.com/store/apps/details?id="
            if (m.app == null) assertNull(m.link(apple)) else assertTrue(m.link(apple).orEmpty().startsWith(start) && m.link(apple) != start, "${m.watch}, apple: $apple")
        }
    }

    @Test
    fun aStepIsTickedOnlyWhenThePhoneKnowsItIsDone() {
        assertFalse(WatchStep.GET_HEALTH.isDone(healthHere = false, on = false))
        assertTrue(WatchStep.GET_HEALTH.isDone(healthHere = true, on = false))
        assertFalse(WatchStep.ALLOW.isDone(healthHere = true, on = false))
        assertTrue(WatchStep.ALLOW.isDone(healthHere = true, on = true))
        // What the watch's own app shares can't be seen from here.
        assertFalse(WatchStep.SHARE.isDone(healthHere = true, on = true))
    }
}
