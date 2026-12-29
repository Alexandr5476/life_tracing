package com.alexandr5476.lifetracing.daily

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.retain.RetainedEffect
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One submission guard for fact editors across configuration changes. */
internal class RecordSubmission(
    val failureText: Int,
) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    var committed by mutableStateOf(false)
        private set
    var saving by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)

    fun submitWrite(write: () -> Unit) = submit { withContext(Dispatchers.IO) { write() } }

    fun submit(write: suspend () -> Unit) {
        if (saving || !scope.isActive) return
        saving = true
        failed = false
        scope.launch {
            try {
                write()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                failed = true
                saving = false
                return@launch
            }
            committed = true
        }
    }
}

/** Retain the command and its outcome, never a callback into a destroyed composition. */
@Composable
internal fun rememberRecordSubmission(
    failure: Int,
    onSaved: () -> Unit,
): RecordSubmission {
    val submission = retain { RecordSubmission(failure) }
    RetainedEffect(submission) { onRetire { submission.scope.cancel() } }
    LaunchedEffect(submission.committed) {
        if (submission.committed) onSaved()
    }
    return submission
}
