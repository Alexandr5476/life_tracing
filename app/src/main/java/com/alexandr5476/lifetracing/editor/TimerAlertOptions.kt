@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.editor

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActivityTemplateSettings
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.ui.components.LabeledCheckbox

@Composable
internal fun TimerAlertOptions(
    mode: TimeTrackingMode,
    settings: ActivityTemplateSettings,
    editable: Boolean,
    sound: (Boolean) -> Unit,
    vibration: (Boolean) -> Unit,
) {
    if (mode == TimeTrackingMode.TIMER) {
        AlertToggle(R.string.sequence_editor_local_timer_sound, settings.timerEndSound, editable, sound)
        AlertToggle(R.string.sequence_editor_local_timer_vibration, settings.timerEndVibration, editable, vibration)
    }
}

@Composable
private fun AlertToggle(
    label: Int,
    checked: Boolean,
    enabled: Boolean,
    change: (Boolean) -> Unit,
) {
    LabeledCheckbox(
        label = stringResource(label),
        checked = checked,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
        onCheckedChange = change,
    )
}
