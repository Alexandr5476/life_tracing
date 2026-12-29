@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.live

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.RuntimeOccurrence
import com.alexandr5476.lifetracing.ui.theme.spacing

private const val SECONDARY_ALPHA = 0.8f
private const val MINIMUM_TEXT_CONTRAST = 4.5f
private const val LUMINANCE_OFFSET = 0.05f

internal fun timelineSecondaryColor(
    foreground: Color,
    background: Color,
): Color {
    val muted = foreground.copy(alpha = SECONDARY_ALPHA)
    val text = muted.compositeOver(background).luminance()
    val surface = background.luminance()
    val ratio = (maxOf(text, surface) + LUMINANCE_OFFSET) / (minOf(text, surface) + LUMINANCE_OFFSET)
    return if (ratio >= MINIMUM_TEXT_CONTRAST) muted else foreground
}

@Composable
internal fun activeSupportingColor(): Color {
    val colors = MaterialTheme.colorScheme
    return remember(colors.onPrimaryContainer, colors.primaryContainer) {
        timelineSecondaryColor(colors.onPrimaryContainer, colors.primaryContainer)
    }
}

/** During a wait the state heading already identifies this as the next step. */
@Composable
internal fun UpcomingStep(
    step: RuntimeOccurrence,
    name: String,
    modifier: Modifier = Modifier,
    afterCurrent: Boolean = false,
) {
    val description = stringResource(R.string.day_upcoming_step, name)
    val color = activeSupportingColor()
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        if (afterCurrent) {
            Text(
                stringResource(R.string.day_next_label),
                Modifier.clearAndSetSemantics {},
                color = color,
                style = MaterialTheme.typography.labelLarge,
            )
        }
        Text(
            name,
            modifier.semantics { contentDescription = description },
            color = color,
            style = if (afterCurrent) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleMedium,
        )
        step.repeatIteration?.let {
            Text(
                stringResource(R.string.history_repeat_iteration, it),
                color = color,
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}
