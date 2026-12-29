package com.alexandr5476.lifetracing.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.alexandr5476.lifetracing.R

internal enum class PrimaryTab(
    val label: Int,
    val icon: Int,
) {
    DAY(R.string.daily_title, R.drawable.nav_day),
    PLAN(R.string.daily_plan, R.drawable.nav_plan),
    STATISTICS(R.string.daily_statistics, R.drawable.nav_statistics),
    LIBRARY(R.string.daily_library, R.drawable.nav_library),
    SETTINGS(R.string.settings_title, R.drawable.nav_settings),
}

@Composable
@Suppress("FunctionNaming")
internal fun PrimaryTabs(
    selected: PrimaryTab?,
    settingsModifier: Modifier = Modifier,
    onSelect: (PrimaryTab) -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (selected == PrimaryTab.LIBRARY && catalogNeedsKeyboardSpace(maxHeight)) return@BoxWithConstraints
            val labelStyle = MaterialTheme.typography.labelSmall
            val measurer = rememberTextMeasurer()
            val names = PrimaryTab.entries.map { stringResource(it.label) }
            val density = LocalDensity.current
            val minimum = with(density) { LocalMinimumInteractiveComponentSize.current.roundToPx() }
            val gap = with(density) { 8.dp.roundToPx() }
            val natural =
                names.map { name ->
                    val text = measurer.measure(name, style = labelStyle, softWrap = false)
                    maxOf(minimum, text.size.width + gap)
                }
            val available = constraints.maxWidth
            val compact = natural.sum() > available
            val labelSpace = available - minimum * (names.size - 1)
            val visibleSelection = selected?.ordinal?.takeIf { natural[it] - gap <= labelSpace }
            val widths = tabWidths(available, minimum, natural, visibleSelection)
            Row(Modifier.fillMaxWidth().selectableGroup().testTag("daily-shell-actions")) {
                PrimaryTab.entries.forEach { tab ->
                    val active = tab == selected
                    val name = names[tab.ordinal]
                    val showLabel = !compact || tab.ordinal == visibleSelection
                    Column(
                        Modifier
                            .weight(widths[tab.ordinal])
                            .testTag("primary-tab-" + tab.name.lowercase(java.util.Locale.ROOT))
                            .then(if (tab == PrimaryTab.SETTINGS) settingsModifier else Modifier)
                            .heightIn(min = LocalMinimumInteractiveComponentSize.current)
                            .selectable(selected = active, role = Role.Tab, onClick = { if (!active) onSelect(tab) })
                            .padding(vertical = 3.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        TabContent(tab, name, active, showLabel, labelStyle)
                    }
                }
            }
        }
    }
}

@Composable
@Suppress("FunctionNaming")
private fun TabContent(
    tab: PrimaryTab,
    name: String,
    active: Boolean,
    showLabel: Boolean,
    labelStyle: TextStyle,
) {
    val colors = MaterialTheme.colorScheme
    val color = if (active) colors.primary else colors.onSurfaceVariant
    val indicator =
        if (active && !showLabel) {
            Modifier
                .background(colors.primaryContainer, MaterialTheme.shapes.large)
                .padding(horizontal = 10.dp, vertical = 6.dp)
        } else {
            Modifier
        }
    Box(indicator) {
        Icon(
            painterResource(tab.icon),
            name.takeUnless { showLabel },
            Modifier.size(20.dp),
            tint = if (active && !showLabel) colors.onPrimaryContainer else color,
        )
    }
    if (showLabel) {
        Text(
            name,
            if (active) Modifier.clearAndSetSemantics { contentDescription = name } else Modifier,
            color = color,
            style = labelStyle,
            textAlign = TextAlign.Center,
            softWrap = true,
        )
    }
}

/** Borrow space from short names before dropping labels. Keep every icon target wide enough. */
private fun tabWidths(
    available: Int,
    minimum: Int,
    preferred: List<Int>,
    active: Int?,
): List<Float> {
    val count = preferred.size
    val equal = available.toFloat() / count
    val extra = (available - preferred.sum()).toFloat() / count
    return when {
        equal >= preferred.max() -> List(count) { 1f }
        extra >= 0 -> preferred.map { it + extra }
        active == null || equal <= minimum -> List(count) { 1f }
        else -> {
            val roomForIcons = available - preferred[active]
            val icon = minOf(available / (count + 1), roomForIcons / (count - 1)).coerceAtLeast(minimum)
            List(count) { if (it == active) (available - icon * (count - 1)).toFloat() else icon.toFloat() }
        }
    }
}
