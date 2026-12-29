@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.editor

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.ui.components.LifeTracingPrimaryButton
import com.alexandr5476.lifetracing.ui.theme.spacing

// Compose extends the touch area of a partially clipped child beyond the scroll viewport.
// Put the lower inset outside scrolling, so this reach cannot overlap the pinned action.
@Composable
internal fun Modifier.editorPageInsets(): Modifier {
    val inset = MaterialTheme.spacing.xLarge
    val reach = LocalViewConfiguration.current.minimumTouchTargetSize.height / 2
    return padding(start = inset, top = inset, end = inset, bottom = maxOf(inset, reach))
}

// Leave room to edit even when the IME is visible and a multi-line failure needs its own viewport.
private const val NOTICE_SHARE = 0.25f
private const val ACTION_SHARE = 0.5f

@Composable
internal fun TemplateEditorFrame(
    feedback: @Composable () -> Unit,
    actions: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize().imePadding()) {
        val spacing = MaterialTheme.spacing
        val available = maxHeight
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().weight(1f)) { content() }
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = available * NOTICE_SHARE)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = spacing.xLarge),
            ) { feedback() }
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = available * ACTION_SHARE)
                    .verticalScroll(
                        rememberScrollState(),
                    ).padding(horizontal = spacing.xLarge, vertical = spacing.small),
            ) { actions() }
        }
    }
}

@Composable
internal fun EditorSubmission(
    @StringRes label: Int,
    enabled: Boolean,
    saving: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    LifeTracingPrimaryButton(onClick, editorFocusTarget().then(modifier).fillMaxWidth(), enabled && !saving) {
        if (saving) EditorStatus(R.string.activity_editor_saving) else Text(stringResource(label))
    }
}

@Composable
internal fun EditorStatus(
    @StringRes message: Int,
) {
    val visible = LocalEditorVisible.current
    Text(stringResource(message), modifier = Modifier.semantics { if (visible) liveRegion = LiveRegionMode.Polite })
}
