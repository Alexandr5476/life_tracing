package com.alexandr5476.lifetracing.launcher

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.daily.LiveActivityTiming
import com.alexandr5476.lifetracing.daily.LiveSequenceTiming
import com.alexandr5476.lifetracing.domain.DailyActive
import com.alexandr5476.lifetracing.domain.RuntimeDisplayBaseline
import com.alexandr5476.lifetracing.domain.RuntimeDisplayIdentity
import com.alexandr5476.lifetracing.live.rememberDisplayTime
import com.alexandr5476.lifetracing.ui.components.LifeTracingPrimaryButton
import com.alexandr5476.lifetracing.ui.components.RecordList
import com.alexandr5476.lifetracing.ui.components.RecordStyle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.onEach

internal data class LiveSwitchPreview(
    val active: DailyActive,
    val baseline: RuntimeDisplayBaseline,
)

internal val emptyLiveSwitchPreviews = kotlinx.coroutines.flow.flowOf<LiveSwitchPreview?>(null)

@Composable
@Suppress("FunctionNaming")
internal fun LiveSwitchCard(
    previews: Flow<LiveSwitchPreview?>,
    selectedName: String?,
    onConfirm: (RuntimeDisplayIdentity?) -> Unit,
) {
    var reload by remember { mutableIntStateOf(0) }
    val load by produceState<LauncherLoad<LiveSwitchPreview?>>(LauncherLoad.Loading, previews, reload) {
        value = LauncherLoad.Loading
        previews
            .onEach { value = LauncherLoad.Content(it) }
            .catch { value = LauncherLoad.Failure(it.message.orEmpty()) }
            .collect()
    }
    RecordList(style = RecordStyle.ACTIVE) {
        when (val current = load) {
            LauncherLoad.Idle, LauncherLoad.Loading -> Text(stringResource(R.string.launcher_loading))
            is LauncherLoad.Failure -> {
                Text(stringResource(R.string.launcher_switch_read_failed))
                LifeTracingPrimaryButton(onClick = { reload++ }) { Text(stringResource(R.string.launcher_retry)) }
            }
            is LauncherLoad.Content -> {
                val preview = current.value
                val button = if (preview == null) R.string.launcher_switch_start else R.string.launcher_switch_confirm
                when (val active = preview?.active) {
                    is DailyActive.Activity -> {
                        LiveActivityTiming(active, rememberDisplayTime(preview.baseline))
                        LauncherStatus(stringResource(R.string.launcher_switch_current))
                    }
                    is DailyActive.Sequence -> {
                        LiveSequenceTiming(active, rememberDisplayTime(preview.baseline))
                        LauncherStatus(stringResource(R.string.launcher_switch_sequence))
                    }
                    null -> LauncherStatus(stringResource(R.string.launcher_switch_ended))
                }
                selectedName?.let {
                    Text(
                        stringResource(R.string.launcher_switch_selected, it),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                key(preview?.baseline?.identity) {
                    LifeTracingPrimaryButton(
                        onClick = { onConfirm(preview?.baseline?.identity) },
                        modifier = Modifier.fillMaxWidth().testTag("live-switch-confirm"),
                    ) {
                        Text(stringResource(button))
                    }
                }
            }
        }
    }
}
