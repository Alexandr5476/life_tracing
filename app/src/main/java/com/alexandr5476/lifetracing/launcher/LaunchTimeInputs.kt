package com.alexandr5476.lifetracing.launcher

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.history.HistoricalLocalDateTime
import com.alexandr5476.lifetracing.ui.components.LifeTracingPrimaryButton
import com.alexandr5476.lifetracing.ui.components.LifeTracingSecondaryButton
import com.alexandr5476.lifetracing.ui.components.OffsetChoices
import com.alexandr5476.lifetracing.ui.components.OffsetTarget
import com.alexandr5476.lifetracing.ui.components.TemporalInput
import com.alexandr5476.lifetracing.ui.components.TimeEntryContext
import com.alexandr5476.lifetracing.ui.theme.spacing
import java.time.Duration
import java.time.ZoneOffset

internal class MomentActions(
    val edit: (String) -> Unit,
    val select: (ZoneOffset) -> Unit,
)

@Composable
@Suppress("FunctionNaming")
internal fun LaunchTimeInputs(
    times: LaunchTimes,
    enabled: Boolean,
    start: MomentActions? = null,
    end: MomentActions? = null,
    timerTarget: Duration? = null,
) {
    TimeEntryContext(times.zone, timerTarget)
    val first = remember { FocusRequester() }
    val viewport = remember { BringIntoViewRequester() }
    LaunchedEffect(Unit) {
        viewport.bringIntoView()
        first.requestFocus()
    }

    @Composable
    fun Moment(
        value: HistoricalLocalDateTime,
        input: OptionInput,
        actions: MomentActions,
    ) {
        val isStart = input == OptionInput.START
        val optional = !isStart && times.start != null
        val label = if (isStart) R.string.manual_history_started else R.string.manual_history_completed
        val tag = if (isStart) "launcher-options-start" else "launcher-options-end"
        val focus =
            if (optional) Modifier else Modifier.focusRequester(first).bringIntoViewRequester(viewport)
        TemporalInput(
            value = value.text,
            zone = times.zone,
            onValueChange = actions.edit,
            validation = times.issue.messageAt(input),
            modifier = focus.testTag(tag),
            enabled = enabled,
            label = { Text(stringResource(if (optional) R.string.launcher_optional_end else label)) },
            optional = optional,
        )
        OffsetChoices(
            stringResource(label),
            value.validOffsets,
            value.selectedOffset,
            enabled,
        ) { index, offset, _ ->
            OffsetTarget(Modifier.testTag("$tag-offset-$index")) { actions.select(offset) }
        }
    }
    times.start?.let { Moment(it, OptionInput.START, requireNotNull(start)) }
    times.end?.let { Moment(it, OptionInput.END, requireNotNull(end)) }
}

internal class TimeAction(
    val enabled: Boolean,
    val modifier: Modifier = Modifier,
    val onClick: () -> Unit,
)

@Composable
@Suppress("FunctionNaming")
internal fun LaunchTimeActions(
    times: LaunchTimes,
    cancel: TimeAction,
    submit: TimeAction,
    reviewStale: (() -> Unit)? = null,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
        LifeTracingSecondaryButton(
            onClick = cancel.onClick,
            enabled = cancel.enabled,
            modifier = cancel.modifier,
        ) { Text(stringResource(R.string.launcher_cancel)) }
        if (reviewStale != null) {
            LifeTracingSecondaryButton(onClick = reviewStale, enabled = submit.enabled) {
                Text(stringResource(R.string.manual_history_review_current))
            }
        } else {
            val label = if (times.startsSession) R.string.launcher_one_off_start else R.string.plan_time_entry_save
            LifeTracingPrimaryButton(
                onClick = submit.onClick,
                enabled = submit.enabled,
                modifier = submit.modifier,
            ) { Text(stringResource(label)) }
        }
    }
}

internal enum class OptionInput { START, END, ELAPSED, FORM }

@Composable
internal fun StartOptionsIssue?.messageAt(input: OptionInput): String? {
    val target =
        when (this) {
            null -> return null
            StartOptionsIssue.INVALID_START, StartOptionsIssue.NONEXISTENT_START,
            StartOptionsIssue.AMBIGUOUS_START, StartOptionsIssue.FUTURE_START,
            -> OptionInput.START
            StartOptionsIssue.INVALID_END, StartOptionsIssue.NONEXISTENT_END, StartOptionsIssue.AMBIGUOUS_END,
            StartOptionsIssue.FUTURE_END, StartOptionsIssue.REVERSED_INTERVAL,
            -> OptionInput.END
            StartOptionsIssue.INVALID_ELAPSED -> OptionInput.ELAPSED
            else -> OptionInput.FORM
        }
    return if (target == input) stringResource(resource()) else null
}

@Suppress("CyclomaticComplexMethod")
internal fun StartOptionsIssue.resource(): Int =
    when (this) {
        StartOptionsIssue.INVALID_ELAPSED -> R.string.sequence_elapsed_invalid
        StartOptionsIssue.INVALID_START, StartOptionsIssue.INVALID_END -> R.string.manual_history_invalid_datetime
        StartOptionsIssue.NONEXISTENT_START,
        StartOptionsIssue.NONEXISTENT_END,
        -> R.string.manual_history_nonexistent_time
        StartOptionsIssue.AMBIGUOUS_START, StartOptionsIssue.AMBIGUOUS_END -> R.string.manual_history_ambiguous_time
        StartOptionsIssue.FUTURE_START -> R.string.launcher_options_future_start
        StartOptionsIssue.FUTURE_END -> R.string.manual_history_future_completion
        StartOptionsIssue.REVERSED_INTERVAL -> R.string.manual_history_reversed_interval
        StartOptionsIssue.INVALID_NUMBER -> R.string.field_invalid_number
        StartOptionsIssue.INVALID_CATEGORY -> R.string.manual_history_invalid_category
        StartOptionsIssue.EXPIRED_FINISH -> R.string.launcher_options_expired_finish
        StartOptionsIssue.STALE_TEMPLATE -> R.string.manual_history_template_stale
        StartOptionsIssue.ZONE_CHANGED -> R.string.launcher_options_zone_changed
        StartOptionsIssue.READ_FAILURE -> R.string.manual_history_template_failure
        StartOptionsIssue.SAVE_FAILURE -> R.string.manual_history_save_failure
    }
