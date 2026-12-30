@file:Suppress("MatchingDeclarationName") // Shared presentation functions and their input model.

package com.alexandr5476.lifetracing.plan

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.PlanReadRow
import com.alexandr5476.lifetracing.domain.PlanTarget
import com.alexandr5476.lifetracing.domain.PlanTrackableKind
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.ui.HistoricalRange
import com.alexandr5476.lifetracing.ui.datedClock
import com.alexandr5476.lifetracing.ui.displayOffset
import com.alexandr5476.lifetracing.ui.listClock
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Presentation only: neither labels nor section ordinals authorize a command. */
internal data class PlanExecutionActionTarget(
    val title: String,
    val kind: PlanTrackableKind,
    val target: PlanTarget,
    val noLive: Boolean,
    val effectiveLocalDate: LocalDate?,
    val exactLocalTime: LocalTime?,
    val exactUtcOffset: ZoneOffset?,
)

internal fun PlanReadRow.actionTarget() =
    PlanExecutionActionTarget(
        title,
        plan.kind,
        plan.target,
        activityMetadata?.timeTrackingMode == TimeTrackingMode.NO_LIVE_TRACKING,
        effectiveLocalDate,
        exactLocalTime,
        exactUtcOffset,
    )

@Composable
internal fun PlanTrackableKind.kindDescription(mode: TimeTrackingMode? = null): String =
    stringResource(
        when {
            this == PlanTrackableKind.SEQUENCE -> R.string.plan_execution_sequence
            mode == null -> R.string.plan_execution_activity_kind
            mode == TimeTrackingMode.NO_LIVE_TRACKING -> R.string.plan_execution_no_live
            else -> R.string.plan_execution_timed
        },
    )

/** Linear work over one presented section; no repository or historical lookups. */
@Composable
internal fun planExecutionActionDescriptions(targets: List<PlanExecutionActionTarget>): List<String> =
    disambiguatePlanDescriptions(targets.map { executionDescription(it) })

@Composable
internal fun disambiguatePlanDescriptions(descriptions: List<String>): List<String> {
    val counts = descriptions.groupingBy { it }.eachCount()
    val positions = mutableMapOf<String, Int>()
    return descriptions.map { description ->
        val count = counts.getValue(description)
        if (count == 1) {
            description
        } else {
            val ordinal = positions.getOrDefault(description, 0) + 1
            positions[description] = ordinal
            stringResource(R.string.plan_execution_action_ordinal, description, ordinal, count)
        }
    }
}

@Composable
private fun executionDescription(target: PlanExecutionActionTarget): String {
    val operation = stringResource(if (target.noLive) R.string.plan_complete_action else R.string.plan_start_action)
    val kind = target.kind.kindDescription()
    return stringResource(
        R.string.plan_execution_action_context,
        stringResource(R.string.plan_execution_action, target.title, operation),
        kind,
        target.scheduleDescription(),
    )
}

@Composable
internal fun planClock(
    clock: String,
    offset: ZoneOffset?,
): String =
    if (offset == null) clock else stringResource(R.string.calendar_time_with_offset, clock, offset.displayOffset())

@Composable
internal fun PlanTarget.scheduleLabel(zone: ZoneId = ZoneId.systemDefault()): String {
    val locale = LocalConfiguration.current.locales[0]
    val date = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale)
    return when (this) {
        is PlanTarget.FloatingDay -> stringResource(R.string.plan_execution_day, date.format(this.date))
        is PlanTarget.Week -> stringResource(R.string.plan_execution_week, date.format(weekStart))
        is PlanTarget.Month -> error("Month Plans have no execution action")
        is PlanTarget.ExactDay -> {
            val moment = HistoricalRange(null, scheduledAt, zone)
            val local = moment.last
            val clock = datedClock(locale, seconds = local.second != 0).format(local)
            stringResource(
                R.string.plan_execution_exact,
                planClock(clock, local.offset.takeIf { moment.showOffset(local) }),
            )
        }
    }
}

@Composable
internal fun PlanExecutionActionTarget.scheduleDescription(): String {
    val schedule = target
    if (schedule !is PlanTarget.ExactDay) return schedule.scheduleLabel()
    val locale = LocalConfiguration.current.locales[0]
    return if (effectiveLocalDate == null || exactLocalTime == null) {
        // Keep the canonical instant identifiable if the read model has no local projection.
        val fallback = HistoricalRange(null, schedule.scheduledAt, ZoneId.of("UTC"))
        stringResource(R.string.plan_execution_exact, fallback.details(locale, seconds = true))
    } else {
        val date = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale).format(effectiveLocalDate)
        val time = listClock(locale, seconds = exactLocalTime.second != 0).format(exactLocalTime)
        stringResource(R.string.plan_execution_exact_local, date, planClock(time, exactUtcOffset))
    }
}
