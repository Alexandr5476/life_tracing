@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import com.alexandr5476.lifetracing.ui.theme.spacing

private const val STATUS_HEIGHT_DIVISOR = 4

/** The list keeps its scroll position. Neither a long list nor a long error can bury the recovery action. */
@Composable
internal fun StatusLayout(
    modifier: Modifier,
    visible: Boolean,
    status: @Composable (StatusArea) -> Unit,
    content: @Composable (Modifier) -> Unit,
) {
    BoxWithConstraints(modifier) {
        val statusMaxHeight = maxHeight / STATUS_HEIGHT_DIVISOR
        Column(Modifier.fillMaxSize()) {
            content(Modifier.weight(1f))
            status(StatusArea(statusMaxHeight, visible))
        }
    }
}

internal class StatusArea(
    private val maxHeight: Dp,
    private val visible: Boolean,
) {
    @Composable
    fun Message(
        message: String,
        error: Boolean,
        modifier: Modifier = Modifier,
        scrollModifier: Modifier = Modifier,
        actions: @Composable () -> Unit = {},
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = MaterialTheme.spacing.xLarge, vertical = MaterialTheme.spacing.medium),
        ) {
            Box(scrollModifier.heightIn(max = maxHeight).verticalScroll(key(message) { rememberScrollState() })) {
                Text(
                    message,
                    modifier = modifier.semantics { if (visible) liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            actions()
        }
    }
}
