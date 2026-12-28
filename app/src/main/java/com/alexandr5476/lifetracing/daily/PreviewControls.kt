@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.daily

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActiveSequenceRuntime
import com.alexandr5476.lifetracing.runtime.AndroidRuntimeCoordinator
import com.alexandr5476.lifetracing.ui.components.LifeTracingOutlinedTextField
import com.alexandr5476.lifetracing.ui.components.RecordDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val LocalPreviewRuntime = staticCompositionLocalOf<AndroidRuntimeCoordinator?> { null }

@Composable
internal fun SequenceNote(
    runtime: ActiveSequenceRuntime,
    step: com.alexandr5476.lifetracing.domain.ExpandedLiveSequenceOccurrence? = null,
    close: () -> Unit,
) {
    val coordinator = LocalPreviewRuntime.current
    val scope = rememberCoroutineScope()
    val initial =
        if (step ==
            null
        ) {
            runtime.snapshot.shortComment
        } else {
            runtime.stepComments[step.occurrence.id] ?: step.activity.shortComment
        }
    var note by androidx.compose.runtime.saveable.rememberSaveable(
        runtime.execution.id.value,
        step?.occurrence?.id?.value,
    ) {
        mutableStateOf(initial.orEmpty())
    }
    var failed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    RecordDialog(
        title = step?.activity?.name ?: runtime.snapshot.name,
        onDismissRequest = { if (!busy) close() },
        content = {
            LifeTracingOutlinedTextField(note, {
                note = it
            }, label = { Text(stringResource(R.string.live_comment)) }, enabled = !busy)
            if (failed) Text(stringResource(R.string.live_edit_failed))
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = close) { Text(stringResource(R.string.launcher_cancel)) }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) {
                            requireNotNull(
                                coordinator?.preview,
                            ).sequenceNote(runtime.execution.id, note, step?.occurrence?.id)
                            requireNotNull(coordinator).onRuntimeStateChanged()
                        }
                        close()
                    } catch (
                        error: kotlinx.coroutines.CancellationException,
                    ) {
                        throw error
                    } catch (_: Exception) {
                        failed = true
                    } finally {
                        busy = false
                    }
                }
            }) { Text(stringResource(R.string.activity_editor_done)) }
        },
    )
}

@Composable
internal fun ContinuousSwitch() {
    val coordinator = LocalPreviewRuntime.current ?: return
    val repo = coordinator.preview ?: return
    val generation by coordinator.semanticGeneration.collectAsState()
    var enabled by remember { mutableStateOf<Boolean?>(null) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(generation) { enabled = withContext(Dispatchers.IO) { repo.measurementEnabled() } }
    val toggle: (Boolean) -> Unit = { desired ->
        busy = true
        scope.launch {
            try {
                coordinator.setMeasurement(desired)
                enabled = withContext(Dispatchers.IO) { repo.measurementEnabled() }
                failed = false
            } catch (
                error: kotlinx.coroutines.CancellationException,
            ) {
                throw error
            } catch (_: Exception) {
                failed = true
            } finally {
                busy = false
            }
        }
    }
    Row(
        Modifier.fillMaxWidth().minimumInteractiveComponentSize().toggleable(
            value = enabled == true,
            enabled = !busy && enabled != null,
            role = androidx.compose.ui.semantics.Role.Switch,
            onValueChange = toggle,
        ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.measurement_enabled), Modifier.weight(1f))
        Switch(enabled == true, enabled = !busy && enabled != null, onCheckedChange = null)
    }
    if (failed) Text(stringResource(R.string.live_edit_failed))
}
