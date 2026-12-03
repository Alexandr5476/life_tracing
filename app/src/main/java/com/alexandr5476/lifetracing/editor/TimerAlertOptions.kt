@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.editor

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActivityTemplateSettings
import com.alexandr5476.lifetracing.domain.TimeTrackingMode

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
    Row(
        Modifier.fillMaxWidth().toggleable(
            value = checked,
            enabled = enabled,
            role = Role.Checkbox,
            onValueChange = change,
        ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
        Text(stringResource(label))
    }
}
