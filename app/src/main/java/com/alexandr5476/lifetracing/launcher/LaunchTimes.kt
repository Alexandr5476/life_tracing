package com.alexandr5476.lifetracing.launcher

import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.history.HistoricalLocalDateTime
import com.alexandr5476.lifetracing.history.HistoricalLocalDateTimeResolution
import com.alexandr5476.lifetracing.history.resolveHistoricalLocalDateTime
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/** An absent boundary is not offered. Only a measured Activity can leave its end blank. */
internal data class LaunchTimes(
    val zone: ZoneId,
    val start: HistoricalLocalDateTime?,
    val end: HistoricalLocalDateTime?,
    val issue: StartOptionsIssue? = null,
) {
    init {
        require(start != null || end != null)
    }

    val startsSession: Boolean get() = start != null && end?.text.isNullOrBlank()

    /** Validate the wall clock again. Offsets offered by the UI never authorize a write. */
    fun resolve(
        commandAt: Instant,
        allowImmediateStart: Boolean = true,
        allowClockPrecision: Boolean = true,
    ): LaunchTimeResult {
        fun HistoricalLocalDateTime.resolveInput() =
            resolveHistoricalLocalDateTime(text, zone, selectedOffset, allowClockPrecision)

        val first = start?.resolveInput()
        val last = end?.takeUnless { startsSession }?.resolveInput()
        return first?.problem(start = true)
            ?: last?.problem(start = false)
            ?: validateOrder(
                (first as? HistoricalLocalDateTimeResolution.Resolved)?.instant,
                (last as? HistoricalLocalDateTimeResolution.Resolved)?.instant,
                commandAt,
                allowImmediateStart,
            )
    }

    private fun validateOrder(
        started: Instant?,
        completed: Instant?,
        commandAt: Instant,
        allowImmediateStart: Boolean,
    ): LaunchTimeResult {
        val afterNow = started != null && started > commandAt
        val immediate = started == commandAt && completed == null
        return when {
            afterNow || (!allowImmediateStart && immediate) -> LaunchTimeResult.Invalid(StartOptionsIssue.FUTURE_START)
            completed != null && completed > commandAt -> LaunchTimeResult.Invalid(StartOptionsIssue.FUTURE_END)
            completed != null && started != null && completed < started ->
                LaunchTimeResult.Invalid(StartOptionsIssue.REVERSED_INTERVAL)
            else -> LaunchTimeResult.Valid(started, completed)
        }
    }
}

internal sealed interface LaunchTimeResult {
    data class Valid(
        val startedAt: Instant?,
        val completedAt: Instant?,
    ) : LaunchTimeResult

    data class Invalid(
        val issue: StartOptionsIssue,
        val offsets: List<ZoneOffset> = emptyList(),
    ) : LaunchTimeResult
}

private fun HistoricalLocalDateTimeResolution.problem(start: Boolean): LaunchTimeResult.Invalid? =
    when (this) {
        HistoricalLocalDateTimeResolution.Invalid ->
            LaunchTimeResult.Invalid(if (start) StartOptionsIssue.INVALID_START else StartOptionsIssue.INVALID_END)
        HistoricalLocalDateTimeResolution.Nonexistent ->
            LaunchTimeResult.Invalid(
                if (start) StartOptionsIssue.NONEXISTENT_START else StartOptionsIssue.NONEXISTENT_END,
            )
        is HistoricalLocalDateTimeResolution.Ambiguous ->
            LaunchTimeResult.Invalid(
                if (start) StartOptionsIssue.AMBIGUOUS_START else StartOptionsIssue.AMBIGUOUS_END,
                offsets,
            )
        is HistoricalLocalDateTimeResolution.Resolved -> null
    }

internal fun TimeTrackingMode.initialLaunchTimes(
    now: Instant,
    zone: ZoneId,
): LaunchTimes {
    val captured = now.optionTime(zone)
    val noLive = this == TimeTrackingMode.NO_LIVE_TRACKING
    return LaunchTimes(
        zone,
        captured.takeUnless { noLive },
        if (noLive) captured else HistoricalLocalDateTime("", null, emptyList()),
    )
}

internal fun candidateOffsets(
    text: String,
    zone: ZoneId,
): List<ZoneOffset> {
    if (text.isBlank()) return emptyList()
    val local = resolveHistoricalLocalDateTime(text, zone, null, allowClockPrecision = true)
    return (local as? HistoricalLocalDateTimeResolution.Ambiguous)?.offsets.orEmpty()
}
