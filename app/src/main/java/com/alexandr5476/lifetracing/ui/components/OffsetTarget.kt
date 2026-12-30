package com.alexandr5476.lifetracing.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.ui.TimerTarget
import com.alexandr5476.lifetracing.ui.describedByParent
import com.alexandr5476.lifetracing.ui.occurrenceLabel
import com.alexandr5476.lifetracing.ui.theme.spacing
import java.time.Duration
import java.time.ZoneId
import java.time.ZoneOffset

internal class OffsetTarget(
    val modifier: Modifier,
    val select: () -> Unit,
)

/** Both endpoints may read 02:30. Always name the boundary in the accessible choice. */
@Composable
@Suppress("FunctionNaming")
internal fun OffsetChoices(
    endpoint: String,
    offsets: List<ZoneOffset>,
    selectedOffset: ZoneOffset?,
    enabled: Boolean,
    target: @Composable (index: Int, offset: ZoneOffset, description: String) -> OffsetTarget,
) {
    if (offsets.size < 2) return
    Column(Modifier.selectableGroup()) {
        offsets.forEachIndexed { index, offset ->
            key(offset) {
                val occurrence = offset.occurrenceLabel(index)
                val description = stringResource(R.string.offset_choice, endpoint, occurrence)
                val action = target(index, offset, description)
                val chosen = offset == selectedOffset
                LifeTracingChoiceButton(
                    selected = chosen,
                    enabled = enabled,
                    onClick = action.select,
                    modifier =
                        action.modifier.semantics {
                            contentDescription = description
                        },
                ) {
                    Text(occurrence, Modifier.describedByParent())
                }
            }
        }
    }
}

@Composable
@Suppress("FunctionNaming")
internal fun TimeEntryContext(
    zone: ZoneId,
    timerTarget: Duration? = null,
    zoneModifier: Modifier = Modifier,
) {
    val zoneText = stringResource(R.string.record_time_zone, zone.id)
    val style = MaterialTheme.typography.labelLarge
    FlowRow(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.medium)) {
        Text(zoneText, zoneModifier, style = style.readableWords(zoneText))
        TimerTarget(timerTarget, style)
    }
}
