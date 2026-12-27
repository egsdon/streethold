package io.streethold.shared.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import io.streethold.contracts.api.activity.EffortType
import io.streethold.contracts.api.profile.UnitSystem
import io.streethold.designsystem.FitCard
import io.streethold.designsystem.FitColors
import io.streethold.domain.ActivitySummary
import io.streethold.shared.activities.ActivityFormat
import io.streethold.shared.activities.PaceColor
import io.streethold.shared.activities.RoutePicture
import io.streethold.shared.activities.RunBests
import io.streethold.shared.activities.rememberRoute
import io.streethold.shared.activities.sportIcon
import io.streethold.shared.resolve
import io.streethold.shared.ui.TestTags
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/** Those done today, where they were done, the latest first. */
internal fun List<ActivitySummary>.ofToday(zone: TimeZone, now: Instant): List<ActivitySummary> {
    val today = now.toLocalDateTime(zone).date
    return filter { !it.hidden && ActivityFormat.localStart(it.startAt, it.utcOffsetS, zone).date == today }.sortedByDescending { it.startAt }
}

/** One of today's in short: its shape, its name and its numbers. A touch opens all of it. */
@Composable
internal fun TodaysRun(a: ActivitySummary, units: UnitSystem, bests: List<EffortType>, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val pace = PaceColor.of(a.sport, a.avgSpeedMps)
    val route = rememberRoute(a.polyline)
    FitCard(modifier.fillMaxWidth().testTag(TestTags.HOME_RUN), onClick = onOpen, padding = PaddingValues(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            if (route != null) RoutePicture(
                route, Modifier.clip(MaterialTheme.shapes.medium), padding = PaddingValues(12.dp), lineWidth = 3.dp, streets = false, size = DpSize(76.dp, 76.dp), lineColor = pace ?: FitColors.Accent,
            ) else Box(Modifier.size(76.dp).clip(MaterialTheme.shapes.medium).background(FitColors.Lifted), Alignment.Center) { Icon(sportIcon(a.sport), null, Modifier.size(30.dp), tint = FitColors.Accent) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(a.name.ifBlank { ActivityFormat.sportLabel(a.sport).resolve() }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    val far = (a.distanceM ?: 0.0) > 0
                    ActivityFormat.size(a, units)?.let { Text(it.resolve(), style = MaterialTheme.typography.bodyLarge) }
                    // Without a distance its size is its time already.
                    if (far) ActivityFormat.duration(a.movingS ?: a.elapsedS)?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
                    if (far) ActivityFormat.paceOrSpeed(a.sport, a.avgSpeedMps, units)?.let { Text(it.resolve(), style = MaterialTheme.typography.bodyLarge, color = pace ?: FitColors.Accent) }
                }
                RunBests(bests, units)
            }
        }
    }
}
