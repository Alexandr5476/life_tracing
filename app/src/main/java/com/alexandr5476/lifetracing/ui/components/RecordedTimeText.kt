@file:Suppress("FunctionNaming") // Jetpack Compose uses PascalCase for content functions.

package com.alexandr5476.lifetracing.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.CompletedHistoryRoot
import com.alexandr5476.lifetracing.domain.RecordedTime
import com.alexandr5476.lifetracing.ui.HistoricalRange
import com.alexandr5476.lifetracing.ui.describedByParent
import com.alexandr5476.lifetracing.ui.durationText
import com.alexandr5476.lifetracing.ui.historicalTimestamp
import com.alexandr5476.lifetracing.ui.historicalTimestampRange
import com.alexandr5476.lifetracing.ui.spokenDuration
import com.alexandr5476.lifetracing.ui.theme.spacing

internal fun CompletedHistoryRoot.recordedTime() =
    RecordedTime(startedAt, completedAt, originalZoneId, endZoneId, activeDuration)

@Composable
internal fun spokenTime(time: RecordedTime): String {
    val zone = time.endZone ?: time.zone
    val exact =
        time.start?.let { historicalTimestampRange(it, time.end, time.zone, zone) }
            ?: historicalTimestamp(time.end, zone, includeDate = false)
    val spoken = time.duration?.let { stringResource(R.string.history_active_duration, spokenDuration(it)) }
    return listOfNotNull(spoken, exact, time.additionalTime(spoken = true)).joinToString(". ")
}

@Composable
internal fun RecordedTime.additionalTime(
    spoken: Boolean = false,
    includePauses: Boolean = true,
): String? {
    val pauses =
        paused?.takeIf { includePauses }?.let {
            stringResource(R.string.record_pauses, if (spoken) spokenDuration(it) else durationText(it))
        }
    val offset =
        offsetDelta?.let {
            val sign = if (it.isNegative) "−" else "+"
            val amount = sign + if (spoken) spokenDuration(it.abs()) else durationText(it.abs())
            if (spoken) stringResource(R.string.record_offset_spoken, amount) else amount
        }
    return listOfNotNull(pauses, offset).joinToString(" · ").ifEmpty { null }
}

@Composable
internal fun TimeContent(
    time: RecordedTime,
    inline: Boolean,
) {
    if (inline) {
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) { TimeFacts(time) }
    } else {
        TimeFacts(time)
    }
    time.additionalTime()?.let {
        Text(
            it,
            Modifier.describedByParent(),
            style = MaterialTheme.typography.labelMedium,
            textAlign = if (inline) TextAlign.Start else TextAlign.End,
        )
    }
}

@Composable
private fun TimeFacts(time: RecordedTime) {
    time.duration?.let { duration ->
        Text(durationText(duration), Modifier.describedByParent(), style = MaterialTheme.typography.labelLarge)
    }
    Text(
        HistoricalRange(time.start, time.end, time.zone, time.endZone).clocks(LocalConfiguration.current.locales[0]),
        Modifier.describedByParent(),
        style = MaterialTheme.typography.labelMedium,
    )
}
