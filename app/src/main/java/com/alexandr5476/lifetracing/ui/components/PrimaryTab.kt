package com.alexandr5476.lifetracing.ui.components

import androidx.compose.foundation.layout.Arrangement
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
            val labelStyle = MaterialTheme.typography.labelSmall
            val measurer = rememberTextMeasurer()
            val names = PrimaryTab.entries.map { stringResource(it.label) }
            val available = with(LocalDensity.current) { maxWidth.roundToPx() } / names.size
            val compact =
                names.any {
                    measurer
                        .measure(
                            it,
                            style = labelStyle,
                            softWrap = false,
                        ).size.width > available
                }
            Row(Modifier.fillMaxWidth().selectableGroup().testTag("daily-shell-actions")) {
                PrimaryTab.entries.forEach { tab ->
                    val active = tab == selected
                    val colors = MaterialTheme.colorScheme
                    val color = if (active) colors.primary else colors.onSurfaceVariant
                    val name = names[tab.ordinal]
                    val showLabel = !compact || active
                    Column(
                        Modifier
                            .weight(if (compact && active) 2f else 1f)
                            .testTag("primary-tab-" + tab.name.lowercase(java.util.Locale.ROOT))
                            .then(if (tab == PrimaryTab.SETTINGS) settingsModifier else Modifier)
                            .heightIn(min = LocalMinimumInteractiveComponentSize.current)
                            .selectable(selected = active, role = Role.Tab, onClick = { if (!active) onSelect(tab) })
                            .padding(vertical = 3.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            painterResource(tab.icon),
                            name.takeUnless { showLabel },
                            Modifier.size(20.dp),
                            tint = color,
                        )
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
                }
            }
        }
    }
}
