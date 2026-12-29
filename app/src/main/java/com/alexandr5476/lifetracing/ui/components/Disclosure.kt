@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.LayoutDirection
import com.alexandr5476.lifetracing.R

@Composable
internal fun DisclosureHeading(
    title: String,
    expanded: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val description = stringResource(if (expanded) R.string.library_expanded else R.string.library_collapsed)
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = LocalMinimumInteractiveComponentSize.current)
            .clip(MaterialTheme.shapes.small)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics {
                heading()
                stateDescription = description
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        DisclosureIndicator(expanded)
    }
}

private const val QUARTER_TURN = 90f

private enum class Direction { START, END, DOWN }

@Composable
private fun Chevron(
    direction: Direction,
    description: String? = null,
) {
    val towardStart = if (LocalLayoutDirection.current == LayoutDirection.Ltr) QUARTER_TURN else -QUARTER_TURN
    Icon(
        painterResource(R.drawable.ic_catalog_expand),
        contentDescription = description,
        modifier =
            Modifier.graphicsLayer {
                rotationZ =
                    when (direction) {
                        Direction.START -> towardStart
                        Direction.END -> -towardStart
                        Direction.DOWN -> 0f
                    }
            },
    )
}

@Composable
internal fun DisclosureIndicator(
    expanded: Boolean,
    description: String? = null,
) {
    Chevron(if (expanded) Direction.DOWN else Direction.END, description)
}

/** Announce the selected period without moving keyboard or accessibility focus off its arrows. */
internal fun Modifier.periodHeading(description: String? = null): Modifier =
    semantics {
        heading()
        liveRegion = LiveRegionMode.Polite
        if (description != null) contentDescription = description
    }

/** A focused arrow keeps its name. The action hint can change without announcing the next destination. */
@Composable
internal fun Modifier.periodDestination(range: String): Modifier {
    val hint = stringResource(R.string.period_show, range)
    return semantics { onClick(label = hint, action = null) }
}

@Composable
internal fun PeriodTitleButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    LifeTracingTextButton(
        onClick = onClick,
        modifier = modifier.semantics { onClick(label = label, action = null) },
        style = TextActionStyle.PERIOD,
        content = content,
    )
}

@Composable
internal fun PeriodButton(
    previous: Boolean,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    LifeTracingIconButton(
        onClick = onClick,
        modifier = modifier.semantics { contentDescription = label },
        enabled = enabled,
    ) {
        Chevron(if (previous) Direction.START else Direction.END)
    }
}
