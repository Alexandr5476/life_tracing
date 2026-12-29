@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.launcher

import android.os.SystemClock
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.ui.components.LifeTracingLinearProgressIndicator
import com.alexandr5476.lifetracing.ui.components.LifeTracingSecondaryButton
import com.alexandr5476.lifetracing.ui.components.RecordList
import com.alexandr5476.lifetracing.ui.components.RecordStyle
import com.alexandr5476.lifetracing.ui.durationValue
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.Instant

/** A display contract only. The owner of the command admits, cancels and commits it. */
interface PreflightTiming {
    val attemptId: Long
    val duration: Duration
    val endsAt: Instant
}

internal fun PreflightTiming.remainingAt(now: Instant): Duration =
    Duration.between(now, endsAt).coerceAtLeast(Duration.ZERO)

private const val COUNTDOWN_TICK_MS = 250L

@Composable
internal fun PreflightCard(
    preflight: PreflightTiming,
    targetName: String?,
    cancel: () -> Unit,
) {
    key(preflight.attemptId) {
        var cancellable by remember { mutableStateOf(true) }
        DisposableEffect(Unit) {
            onDispose { cancellable = false }
        }
        RecordList(style = RecordStyle.ACTIVE) {
            targetName?.let {
                Text(it, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Text(
                stringResource(R.string.launcher_preflight),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            PreflightClock(preflight)
            LifeTracingSecondaryButton(onClick = {
                if (cancellable) cancel()
            }) { Text(stringResource(R.string.launcher_cancel)) }
        }
    }
}

@Composable
private fun PreflightClock(preflight: PreflightTiming) {
    val anchor = remember { Instant.now() }
    val elapsedAtAnchor = remember { SystemClock.elapsedRealtime() }
    var now by remember { mutableStateOf(anchor) }
    LaunchedEffect(preflight.endsAt) {
        while (now < preflight.endsAt) {
            delay(COUNTDOWN_TICK_MS)
            now = anchor.plusMillis(SystemClock.elapsedRealtime() - elapsedAtAnchor)
        }
    }
    PreflightCountdown(preflight, now)
}

/** A changing countdown is readable on demand without announcing every tick. */
@Composable
internal fun PreflightCountdown(
    preflight: PreflightTiming,
    now: Instant,
) {
    val remaining = preflight.remainingAt(now)
    val formatted = durationValue(remaining)
    val description = stringResource(R.string.launcher_countdown_remaining, formatted.spoken)
    Text(
        stringResource(R.string.launcher_countdown, formatted.visible),
        modifier = Modifier.semantics { contentDescription = description },
    )
    val progress = 1f - remaining.toMillis().toFloat() / preflight.duration.toMillis().coerceAtLeast(1L)
    LifeTracingLinearProgressIndicator(
        progress = { progress.coerceIn(0f, 1f) },
        modifier = Modifier.clearAndSetSemantics { hideFromAccessibility() },
    )
}
