package com.alexandr5476.lifetracing.history

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.alexandr5476.lifetracing.ui.components.LifeTracingPrimaryButton
import com.alexandr5476.lifetracing.ui.components.LifeTracingSecondaryButton
import com.alexandr5476.lifetracing.ui.components.LifeTracingTextButton
import com.alexandr5476.lifetracing.ui.components.TextActionStyle

internal enum class HistoryActionRole { CONFIRM, OTHER, DELETE }

@Composable
@Suppress("FunctionNaming")
internal fun HistoryActionButton(
    role: HistoryActionRole,
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    content: @Composable RowScope.() -> Unit,
) {
    when (role) {
        HistoryActionRole.CONFIRM -> LifeTracingPrimaryButton(onClick, modifier, enabled, content)
        HistoryActionRole.OTHER -> LifeTracingSecondaryButton(onClick, modifier, enabled, content)
        HistoryActionRole.DELETE ->
            LifeTracingTextButton(onClick, modifier, enabled, TextActionStyle.DESTRUCTIVE, content)
    }
}
