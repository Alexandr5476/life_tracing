package com.alexandr5476.lifetracing.live

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import com.alexandr5476.lifetracing.domain.ActiveRuntime
import com.alexandr5476.lifetracing.domain.RuntimeDisplayBaseline
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.time.Duration

/** Never borrow a clock from a detached child or a replaced execution, even during a refresh. */
internal fun RuntimeDisplayBaseline?.forRuntime(runtime: ActiveRuntime?): RuntimeDisplayBaseline? =
    this?.takeIf { runtime != null && it.matches(runtime) }

internal class DisplayTime(
    private val baseline: RuntimeDisplayBaseline?,
    sample: LongState,
) {
    val now by sample

    fun forRuntime(runtime: ActiveRuntime) = baseline.forRuntime(runtime)
}

/** Share a single sample with foreground editors. Reading now only invalidates the visible clocks. */
@Composable
internal fun rememberDisplayTime(
    baseline: RuntimeDisplayBaseline?,
    fixed: Long? = null,
): DisplayTime {
    val sample = remember(baseline, fixed) { mutableLongStateOf(fixed ?: SystemClock.elapsedRealtime()) }
    LaunchedEffect(sample) {
        if (baseline == null || fixed != null) return@LaunchedEffect
        while (isActive) {
            delay(Duration.ofSeconds(1).toMillis())
            sample.longValue = SystemClock.elapsedRealtime()
        }
    }
    return remember(sample) { DisplayTime(baseline, sample) }
}
