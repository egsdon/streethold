package io.streethold.shared.activities

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.streethold.contracts.api.activity.EffortType
import io.streethold.contracts.api.profile.UnitSystem
import io.streethold.designsystem.FitColors
import io.streethold.designsystem.FitIcons
import io.streethold.shared.joinedBy
import io.streethold.shared.resolve
import io.streethold.shared.resources.Res
import io.streethold.shared.resources.run_new_best
import io.streethold.shared.ui.TestTags
import org.jetbrains.compose.resources.stringResource

/** The records worth a word to someone who counts in [units]: a mile says little to who runs kilometres. */
internal fun List<EffortType>.worthSaying(units: UnitSystem): List<EffortType> =
    filter { it != if (units == UnitSystem.IMPERIAL) EffortType.KM_1 else EffortType.MILE_1 }

/** A trophy, and the distances this run was a new best over; nothing without one. */
@Composable
internal fun RunBests(bests: List<EffortType>, units: UnitSystem, modifier: Modifier = Modifier) {
    val told = bests.worthSaying(units)
    if (told.isEmpty()) return
    Row(modifier.testTag(TestTags.RUN_BESTS), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(FitIcons.Trophy, null, Modifier.size(22.dp), tint = FitColors.Done)
        Text(stringResource(Res.string.run_new_best, told.map { ActivityFormat.effortLabel(it) }.joinedBy(", ").resolve()), style = MaterialTheme.typography.titleMedium, color = FitColors.Done)
    }
}
