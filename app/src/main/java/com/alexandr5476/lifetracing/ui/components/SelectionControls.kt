@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.ui.DisplayValue
import com.alexandr5476.lifetracing.ui.describedByParent
import com.alexandr5476.lifetracing.ui.theme.spacing

/** Keep the name on the selectable row even when scrolling hides its child Text. */
private fun Modifier.controlName(label: String): Modifier = semantics { contentDescription = label }

@Composable
internal fun LabeledSwitch(
    label: String,
    checked: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    change: (Boolean) -> Unit,
) {
    Row(
        modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .controlName(label)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
    ) {
        Text(label, Modifier.weight(1f).describedByParent(), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

/** Native controls expose selection. This glyph is decorative, independent of the spoken label. */
@Composable
internal fun SelectionMark(modifier: Modifier = Modifier) {
    Icon(painterResource(R.drawable.ic_check), contentDescription = null, modifier = modifier)
}

@Composable
internal fun LifeTracingFilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = label,
        modifier = modifier,
        enabled = enabled,
        leadingIcon =
            if (selected) {
                { SelectionMark(Modifier.size(FilterChipDefaults.IconSize)) }
            } else {
                null
            },
    )
}

@Composable
internal fun LabeledRadioButton(
    label: DisplayValue,
    selected: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    select: () -> Unit,
) {
    Row(
        modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .controlName(label.spoken)
            .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = select),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.medium),
    ) {
        RadioButton(selected, onClick = null, enabled = enabled)
        Text(label.visible, Modifier.describedByParent())
    }
}

private const val DISABLED_CONTENT_ALPHA = 0.38f

/** A single selected filter in a group. The parent owns focus and the selection itself. */
@Composable
internal fun FilterOption(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    select: () -> Unit,
) {
    val minimum = LocalMinimumInteractiveComponentSize.current
    val colors = MaterialTheme.colorScheme
    val color =
        when {
            !enabled -> colors.onSurface.copy(alpha = DISABLED_CONTENT_ALPHA)
            selected -> colors.onSecondaryContainer
            else -> colors.onSurface
        }
    Box(
        modifier
            .sizeIn(minWidth = minimum, minHeight = minimum)
            .clip(MaterialTheme.shapes.medium)
            .background(if (selected) colors.secondaryContainer else colors.surfaceContainerLow)
            // Preserve the filter row's width when changing the current page or type.
            .then(if (selected) Modifier.border(2.dp, color, MaterialTheme.shapes.medium) else Modifier)
            .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = select)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = color)
    }
}
