package io.streethold.shared.activities

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import io.streethold.contracts.api.activity.Sport
import io.streethold.designsystem.FitColors

/** How quick a pace was, as a colour from cool to hot, the same for everyone: blue is easy, orange quick, red very quick. */
internal object PaceColor {
    /** Seconds for a kilometre, quickest first, and their colours; those between are mixed. */
    private val steps = listOf(
        225.0 to Color(0xFFFF6B6B), 285.0 to FitColors.Accent, 330.0 to Color(0xFFFFC857), 390.0 to Color(0xFF7FD8A0), 480.0 to Color(0xFF7DB4FF),
    )

    /** Null without a pace: standing still, or a sport that goes by speed. */
    fun of(sport: Sport, speedMps: Double?): Color? {
        if (!ActivityFormat.usesPace(sport) || speedMps == null || speedMps <= 0.0) return null
        val seconds = 1000 / speedMps
        if (seconds <= steps.first().first) return steps.first().second
        val next = steps.indexOfFirst { seconds < it.first }
        if (next < 0) return steps.last().second
        val (from, quick) = steps[next - 1]
        val (to, slow) = steps[next]
        return lerp(quick, slow, ((seconds - from) / (to - from)).toFloat())
    }
}
