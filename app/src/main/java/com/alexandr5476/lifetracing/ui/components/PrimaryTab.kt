package com.alexandr5476.lifetracing.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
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
        Row(Modifier.fillMaxWidth().selectableGroup().testTag("daily-shell-actions")) {
            PrimaryTab.entries.forEach { tab ->
                val active = tab == selected
                val colors = MaterialTheme.colorScheme
                val color = if (active) colors.primary else colors.onSurfaceVariant
                val name = stringResource(tab.label)
                Column(
                    Modifier
                        .weight(1f)
                        .testTag("primary-tab-" + tab.name.lowercase(java.util.Locale.ROOT))
                        .then(if (tab == PrimaryTab.SETTINGS) settingsModifier else Modifier)
                        .heightIn(min = 48.dp)
                        .selectable(selected = active, role = Role.Tab, onClick = { if (!active) onSelect(tab) })
                        .padding(vertical = 3.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(painterResource(tab.icon), null, Modifier.size(20.dp), tint = color)
                    Text(
                        name,
                        if (active) Modifier.clearAndSetSemantics { contentDescription = name } else Modifier,
                        color = color,
                        style = MaterialTheme.typography.labelSmall,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
