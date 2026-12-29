package com.alexandr5476.lifetracing.ui.components

import androidx.compose.foundation.layout.Column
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
import com.alexandr5476.lifetracing.ui.describedByParent
import com.alexandr5476.lifetracing.ui.occurrenceLabel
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
internal fun TimeEntryZone(zone: ZoneId) {
    Text(stringResource(R.string.plan_time_entry_zone, zone.id), style = MaterialTheme.typography.labelLarge)
}
