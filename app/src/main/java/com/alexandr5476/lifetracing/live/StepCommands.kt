@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.live

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActiveSequenceState
import com.alexandr5476.lifetracing.domain.SequenceOccurrenceId
import com.alexandr5476.lifetracing.ui.components.LifeTracingPrimaryButton
import com.alexandr5476.lifetracing.ui.components.LifeTracingSecondaryButton
import com.alexandr5476.lifetracing.ui.components.LifeTracingTextButton
import com.alexandr5476.lifetracing.ui.theme.spacing

internal class StepCommands(
    val pause: () -> Unit,
    val resume: () -> Unit,
    val finish: () -> Unit,
    val next: () -> Unit,
    val complete: () -> Unit,
    val previous: (() -> Unit)? = null,
)

@Composable
internal fun StepControls(
    state: ActiveSequenceState,
    currentId: SequenceOccurrenceId?,
    enabled: Boolean,
    commands: StepCommands,
    valid: Boolean = true,
) {
    val actions = expandedActions(state)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
        if (actions.pause) {
            LifeTracingSecondaryButton(onClick = commands.pause, enabled = enabled) {
                Text(stringResource(R.string.daily_pause))
            }
        }
        when {
            actions.completeCurrent && currentId != null ->
                LifeTracingPrimaryButton(onClick = commands.complete, enabled = enabled && valid) {
                    Text(stringResource(R.string.daily_complete_step))
                }
            actions.startNext ->
                LifeTracingPrimaryButton(onClick = commands.next, enabled = enabled) {
                    Text(stringResource(R.string.daily_start_next))
                }
            actions.resume ->
                LifeTracingPrimaryButton(onClick = commands.resume, enabled = enabled) {
                    Text(stringResource(R.string.daily_resume))
                }
        }
        if (actions.resume && actions.endEarly) {
            LifeTracingSecondaryButton(onClick = commands.finish, enabled = enabled) {
                Text(stringResource(R.string.sequence_finish_all))
            }
        }
        commands.previous?.let {
            LifeTracingSecondaryButton(
                onClick = it,
                enabled = enabled,
            ) { Text(stringResource(R.string.runtime_previous)) }
        }
    }
}

@Composable
internal fun EarlierSteps(
    count: Int,
    expanded: Boolean,
    modifier: Modifier = Modifier,
    toggle: () -> Unit,
) {
    val description = stringResource(if (expanded) R.string.library_expanded else R.string.library_collapsed)
    LifeTracingTextButton(
        onClick = toggle,
        modifier = modifier.semantics { stateDescription = description },
    ) {
        Text(
            if (expanded) {
                stringResource(R.string.day_collapse_earlier)
            } else {
                stringResource(R.string.day_show_earlier, count)
            },
        )
    }
}
