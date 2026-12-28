package io.streethold.shared.calendar

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.streethold.contracts.api.activity.Sport
import io.streethold.contracts.api.plan.ScheduledWorkoutKind
import io.streethold.contracts.api.plan.ScheduledWorkoutStatus
import io.streethold.contracts.api.plan.TodayDto
import io.streethold.contracts.api.profile.UnitSystem
import io.streethold.designsystem.FitColors
import io.streethold.designsystem.FitPrimaryButton
import io.streethold.designsystem.FitSecondaryButton
import io.streethold.designsystem.FitSheet
import io.streethold.designsystem.FitSwitchRow
import io.streethold.designsystem.FitWheels
import io.streethold.designsystem.WheelColumn
import io.streethold.domain.PlannedWorkout
import io.streethold.shared.UiText
import io.streethold.shared.joinedBy
import io.streethold.shared.resolve
import io.streethold.shared.resources.Res
import io.streethold.shared.resources.action_cancel
import io.streethold.shared.resources.advice_change
import io.streethold.shared.resources.today_as_planned
import io.streethold.shared.resources.today_feels
import io.streethold.shared.resources.today_hot
import io.streethold.shared.resources.today_less_time
import io.streethold.shared.resources.today_tired
import io.streethold.shared.resources.today_title
import io.streethold.shared.resources.today_treadmill
import io.streethold.shared.resources.unit_minutes_short
import io.streethold.shared.resources.wheel_minutes
import io.streethold.shared.sky.BestTime
import io.streethold.shared.ui.TestTags
import io.streethold.shared.uiText
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.stringResource

/** A run of today still to do. A race stays what it is. */
internal fun PlannedWorkout.canBeDifferent(on: LocalDate): Boolean =
    status == ScheduledWorkoutStatus.PLANNED && scheduledOn == on && kind != ScheduledWorkoutKind.RACE && definition.sport == Sport.RUNNING

private const val LEAST = 15
private const val STEP = 5

/** How many minutes there may be instead of [plannedSeconds]. A run [changed] already no longer says how long it was: up to two hours. */
internal fun lessMinutes(plannedSeconds: Int?, changed: Boolean): List<Int> {
    val most = if (changed || plannedSeconds == null) 120 else (plannedSeconds - 1) / 60
    return (LEAST..most step STEP).toList()
}

/** "30 min · Treadmill"; null when the day is as any other. */
internal fun todayWords(t: TodayDto, units: UnitSystem): UiText? = listOfNotNull(
    t.minutes?.let { TrainingFormat.hoursMinutes(it * 60) },
    uiText(Res.string.today_tired).takeIf { t.tired },
    uiText(Res.string.today_treadmill).takeIf { t.treadmill },
    t.feelsC?.let { uiText(Res.string.today_feels, BestTime.degrees(it, units)) },
).takeIf { it.isNotEmpty() }?.joinedBy(" · ")

/** What is different today; the run is made anew from the planned one. [hotC] is how warm it feels, on a day hot enough to run slower. */
@Composable
internal fun TodaySheet(w: PlannedWorkout, hotC: Double?, units: UnitSystem, onChange: (TodayDto) -> Unit, onDismiss: () -> Unit) {
    val set = w.today ?: TodayDto()
    val choices = remember(w.id) { lessMinutes(w.estimate.durationSeconds, changed = w.today != null) }
    var today by remember(w.id) { mutableStateOf(set) }
    FitSheet(
        title = stringResource(Res.string.today_title),
        onDismiss = onDismiss,
        draggable = false,
        buttons = { sheet ->
            FitPrimaryButton(stringResource(Res.string.advice_change), { sheet.close { onChange(today) } }, Modifier.weight(1f).testTag(TestTags.TODAY_CHANGE), enabled = today != set)
            if (w.today != null) FitSecondaryButton(stringResource(Res.string.today_as_planned), { sheet.close { onChange(TodayDto()) } }, Modifier.testTag(TestTags.TODAY_AS_PLANNED), container = FitColors.Field)
            else FitSecondaryButton(stringResource(Res.string.action_cancel), { sheet.close() }, container = FitColors.Field)
        },
    ) {
        Column {
            if (choices.isNotEmpty()) {
                val some = choices[choices.size / 2]
                FitSwitchRow(stringResource(Res.string.today_less_time), today.minutes != null, { today = today.copy(minutes = if (it) set.minutes ?: some else null) }, Modifier.testTag(TestTags.TODAY_LESS_TIME))
                today.minutes?.let { m ->
                    FitWheels(
                        listOf(WheelColumn(stringResource(Res.string.wheel_minutes), choices.map { "$it" }, choices.indexOfFirst { it >= m }.coerceAtLeast(0), stringResource(Res.string.unit_minutes_short), 56.dp) { today = today.copy(minutes = choices[it]) }),
                        Modifier.padding(vertical = 8.dp),
                    )
                }
            }
            FitSwitchRow(stringResource(Res.string.today_tired), today.tired, { today = today.copy(tired = it) }, Modifier.testTag(TestTags.TODAY_TIRED))
            // Indoors the day isn't hot.
            FitSwitchRow(stringResource(Res.string.today_treadmill), today.treadmill, { today = today.copy(treadmill = it, feelsC = today.feelsC.takeIf { _ -> !it }) }, Modifier.testTag(TestTags.TODAY_TREADMILL))
            (hotC ?: set.feelsC)?.takeIf { !today.treadmill }?.let { feels ->
                FitSwitchRow(
                    stringResource(Res.string.today_hot), today.feelsC != null, { today = today.copy(feelsC = if (it) feels else null) }, Modifier.testTag(TestTags.TODAY_HOT),
                    remark = uiText(Res.string.today_feels, BestTime.degrees(feels, units)).resolve(),
                )
            }
        }
    }
}
