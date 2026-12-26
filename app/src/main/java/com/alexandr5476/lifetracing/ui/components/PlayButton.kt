@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilledIconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.alexandr5476.lifetracing.R

@Composable
internal fun PlayButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    markComplete: Boolean = false,
) {
    FilledIconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.semantics { contentDescription = label },
    ) {
        androidx.compose.material3.Icon(
            painter =
                androidx.compose.ui.res
                    .painterResource(if (markComplete) R.drawable.ic_check else R.drawable.ic_play_filled),
            contentDescription = null,
            modifier = Modifier.size(20.dp),
        )
    }
}
