@file:Suppress("FunctionNaming", "LongMethod", "TooManyFunctions")

package com.alexandr5476.lifetracing.plan

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.DailyPlan
import com.alexandr5476.lifetracing.domain.DailyPlanSnapshot
import com.alexandr5476.lifetracing.domain.PlanActionIdentity
import com.alexandr5476.lifetracing.domain.PlanActivityRowMetadata
import com.alexandr5476.lifetracing.domain.PlanEntryStatus
import com.alexandr5476.lifetracing.domain.PlanReadRow
import com.alexandr5476.lifetracing.domain.PlanSourceState
import com.alexandr5476.lifetracing.domain.PlanTarget
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.ui.DurationMetric
import com.alexandr5476.lifetracing.ui.components.AddIconButton
import com.alexandr5476.lifetracing.ui.components.CalendarDay
import com.alexandr5476.lifetracing.ui.components.CalendarText
import com.alexandr5476.lifetracing.ui.components.CalendarWeek
import com.alexandr5476.lifetracing.ui.components.LifeTracingAccessibleTargets
import com.alexandr5476.lifetracing.ui.components.LifeTracingSecondaryButton
import com.alexandr5476.lifetracing.ui.components.LifeTracingTextButton
import com.alexandr5476.lifetracing.ui.components.PendingScreenRead
import com.alexandr5476.lifetracing.ui.components.PeriodButton
import com.alexandr5476.lifetracing.ui.components.PeriodTitleButton
import com.alexandr5476.lifetracing.ui.components.RecordLabel
import com.alexandr5476.lifetracing.ui.components.RecordList
import com.alexandr5476.lifetracing.ui.components.SectionHeading
import com.alexandr5476.lifetracing.ui.components.calendarDateLabel
import com.alexandr5476.lifetracing.ui.components.contextKey
import com.alexandr5476.lifetracing.ui.components.periodDestination
import com.alexandr5476.lifetracing.ui.components.periodHeading
import com.alexandr5476.lifetracing.ui.describedByParent
import com.alexandr5476.lifetracing.ui.listClock
import com.alexandr5476.lifetracing.ui.theme.spacing
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
fun PlanRoute(
    controller: PlanController,
    onBack: () -> Unit,
    onExecute: (PlanActionIdentity) -> Unit = {},
    isRouteVisible: Boolean = true,
    ownsRoute: () -> Boolean = { isRouteVisible },
) {
    val state by controller.state.collectAsState()
    PendingScreenRead(state.week == PlanLoad.Loading)
    // Read navigation ownership at event admission; visibility effects may still be pending.
    // This gate does not revoke writers that the controller has already admitted.
    val admit: (() -> Unit) -> Unit = { action -> if (ownsRoute()) action() }
    PlanScreen(
        state,
        onAction = { action -> admit { controller.dispatch(action) } },
        onBack = { admit(onBack) },
        onExecute = { row -> admit { controller.executeIfOwned(row, onExecute) } },
        isRouteVisible = isRouteVisible,
    )
}

@Composable
@Suppress("CyclomaticComplexMethod") // Canonical load, lifecycle feedback and the existing modal owners.
fun PlanScreen(
    state: PlanPresentationState,
    onAction: (PlanAction) -> Unit,
    onBack: () -> Unit,
    onExecute: (PlanReadRow) -> Unit = {},
    isRouteVisible: Boolean = true,
) {
    androidx.activity.compose.BackHandler(enabled = isRouteVisible, onBack = onBack)
    val focus = rememberPlanCalendarFocus(state, isRouteVisible)
    LifeTracingAccessibleTargets {
        CompositionLocalProvider(LocalPlanCalendarFocus provides focus) {
            Column(Modifier.fillMaxSize().focusGroup().padding(horizontal = 16.dp)) {
                WeekNavigation(state, onAction)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .focusGroup()
                        .padding(top = MaterialTheme.spacing.medium, bottom = MaterialTheme.spacing.large),
                    verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.medium),
                ) {
                    when (val load = state.week) {
                        PlanLoad.Loading -> Text(stringResource(R.string.plan_loading))
                        is PlanLoad.Failure -> {
                            Text(load.message.label())
                            LifeTracingTextButton(
                                onClick = { onAction(PlanAction.Refresh) },
                                modifier = planCalendarFocusTarget().focusRequester(focus.retry),
                            ) { Text(stringResource(R.string.plan_retry)) }
                        }
                        is PlanLoad.Content -> WeekContent(load.value, state.isMutating, onAction, onExecute)
                    }
                    if (state.isMutating) Text(stringResource(R.string.plan_lifecycle_pending), Modifier.planFeedback())
                    state.mutationFailure?.let {
                        Text(
                            it.label(),
                            Modifier.planFeedback(),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (state.recoveryFailure != null && state.week !is PlanLoad.Failure && !state.cancelledOpen) {
                        Text(
                            state.recoveryFailure.label(),
                            Modifier.planFeedback(),
                            color = MaterialTheme.colorScheme.error,
                        )
                        LifeTracingTextButton(onClick = {
                            onAction(PlanAction.Refresh)
                        }, modifier = planCalendarFocusTarget()) { Text(stringResource(R.string.plan_retry)) }
                    }
                    LifeTracingTextButton(
                        onClick = {
                            onAction(PlanAction.OpenCancelled)
                        },
                        modifier =
                            planCalendarFocusTarget().focusRequester(focus.cancelled).semantics {
                                testTag = "plan-cancelled-entry"
                            },
                    ) { Text(stringResource(R.string.plan_cancelled)) }
                }
            }
        }
    }
    if (isRouteVisible) {
        state.catalog?.let { key(it.context.dialogId) { PlanCatalogDialog(it, onAction) } }
        state.form?.let { key(it.formId) { PlanScheduleDialog(it, state.isMutating, onAction) } }
    }
    if (isRouteVisible && state.cancelledOpen) {
        state.cancelledContext?.let { key(it.dialogId) { PlanCancelledDialog(state, onAction) } }
    }
}

private const val PLAN_WEEK_LAST_DAY_OFFSET = 6L

@Composable
private fun planWeekRange(start: java.time.LocalDate): String =
    shortWeekRange(start, LocalConfiguration.current.locales[0])

internal fun shortWeekRange(
    start: java.time.LocalDate,
    locale: java.util.Locale,
    abbreviated: Boolean = false,
): String {
    val end = start.plusDays(PLAN_WEEK_LAST_DAY_OFFSET)
    val sameMonth = start.month == end.month
    val first = if (sameMonth) "d" else "d MMM"
    val last = if (abbreviated) "d MMM" else "d MMMM"
    val separator = if (abbreviated && sameMonth) "–" else " – "
    return start.format(DateTimeFormatter.ofPattern(first, locale)) + separator +
        end.format(DateTimeFormatter.ofPattern(last, locale))
}

@Composable
private fun WeekNavigation(
    state: PlanPresentationState,
    onAction: (PlanAction) -> Unit,
) {
    val read = (state.week as? PlanLoad.Content)?.value
    val range = planWeekRange(state.weekStart)
    val today = read?.temporalContext?.today
    val isCurrent = today != null && today in state.weekStart..state.weekStart.plusDays(PLAN_WEEK_LAST_DAY_OFFSET)
    val weekDescription =
        stringResource(
            if (isCurrent) R.string.plan_calendar_current_week else R.string.plan_calendar_displayed_week,
            range,
        )
    val focus = LocalPlanCalendarFocus.current
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        val todayAction = stringResource(R.string.plan_go_today)
        PeriodButton(
            previous = true,
            label = stringResource(R.string.plan_previous_week),
            onClick = { onAction(PlanAction.PreviousWeek) },
            modifier =
                planCalendarFocusTarget()
                    .focusRequester(focus.back)
                    .periodDestination(planWeekRange(state.weekStart.minusWeeks(1)))
                    .semantics { testTag = "plan-previous-week" },
        )
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            PeriodTitleButton(
                label = todayAction,
                onClick = { onAction(PlanAction.Today) },
                modifier =
                    planCalendarFocusTarget().focusRequester(focus.today).semantics {
                        testTag = "plan-displayed-week-action"
                    },
            ) {
                CalendarText(
                    full = range,
                    compact =
                        shortWeekRange(
                            state.weekStart,
                            LocalConfiguration.current.locales[0],
                            abbreviated = true,
                        ).replace("–", "–\u200B"),
                    style = MaterialTheme.typography.titleMedium.copy(textAlign = TextAlign.Center),
                    modifier =
                        Modifier.fillMaxWidth().periodHeading(weekDescription).semantics {
                            testTag =
                                "plan-displayed-week"
                        },
                )
            }
        }
        PeriodButton(
            previous = false,
            label = stringResource(R.string.plan_next_week),
            onClick = { onAction(PlanAction.NextWeek) },
            modifier =
                planCalendarFocusTarget()
                    .periodDestination(planWeekRange(state.weekStart.plusWeeks(1)))
                    .semantics { testTag = "plan-next-week" },
        )
        AddIconButton(
            label = stringResource(R.string.plan_add),
            filled = true,
            enabled = !state.isMutating && state.recoveryFailure == null,
            onClick = { onAction(PlanAction.OpenCatalog) },
            modifier = planCalendarFocusTarget().focusRequester(focus.add).semantics { testTag = "plan-add" },
        )
    }
}

@Composable
private fun WeekContent(
    read: com.alexandr5476.lifetracing.domain.WeekPlanRead,
    isMutating: Boolean,
    onAction: (PlanAction) -> Unit,
    onExecute: (PlanReadRow) -> Unit,
) {
    val locale = LocalConfiguration.current.locales[0]
    val focus = LocalPlanCalendarFocus.current
    CalendarWeek(
        days =
            read.dayPresence.map { day ->
                val density = stringResource(R.string.plan_day_density, calendarDateLabel(day.date), day.count)
                val description =
                    if (day.date == read.temporalContext?.today) {
                        stringResource(R.string.plan_calendar_today, density)
                    } else {
                        density
                    }
                CalendarDay(day.date, description, marked = day.count > 0)
            },
        selected = read.selectedDate,
        onSelect = { onAction(PlanAction.SelectDate(it)) },
    ) { date ->
        val target = planCalendarFocusTarget().semantics { testTag = "plan-day-$date" }
        if (date == read.selectedDate) target.focusRequester(focus.selectedDay) else target
    }
    SectionHeading(
        read.selectedDate.format(DateTimeFormatter.ofPattern("EEEE, d", locale)),
        Modifier.semantics { testTag = "plan-selected-heading" },
    )
    if (read.selectedDayPlans.isEmpty()) PlanEmpty(R.string.plan_empty_day)
    PlanRows(read.selectedDayPlans, read.temporalContext?.zoneId, isMutating, onAction, onExecute)
    if (read.weekPlans.isNotEmpty()) {
        SectionHeading(stringResource(R.string.plan_this_week), Modifier.semantics { testTag = "plan-week-heading" })
        PlanRows(read.weekPlans, read.temporalContext?.zoneId, isMutating, onAction, onExecute)
    }
}

@Composable
private fun PlanEmpty(label: Int) {
    androidx.compose.material3.Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Text(
            stringResource(label),
            Modifier.padding(16.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

internal fun DailyPlan.asPlanRow(): PlanReadRow {
    val activity = (snapshot as? DailyPlanSnapshot.Activity)?.value
    return PlanReadRow(
        plan,
        effectiveLocalDate,
        exactLocalTime,
        snapshot.title,
        snapshot.shortComment,
        sourceState,
        engaged,
        overdue,
        activity?.let { PlanActivityRowMetadata(it.timeTrackingMode, it.timerTarget) },
        exactUtcOffset,
    )
}

@Composable
internal fun PlanRows(
    rows: List<PlanReadRow>,
    zone: java.time.ZoneId?,
    isMutating: Boolean,
    onAction: ((PlanAction) -> Unit)?,
    onExecute: (PlanReadRow) -> Unit,
) {
    val executable =
        rows.filter {
            it.plan.status == PlanEntryStatus.PLANNED &&
                !it.engaged &&
                it.plan.target !is PlanTarget.Month
        }
    val management =
        disambiguatePlanDescriptions(
            executable.map {
                stringResource(
                    R.string.plan_management_context,
                    it.title,
                    it.actionTarget().kindDescription(),
                    it.actionTarget().scheduleDescription(),
                )
            },
        )
    val managementById = executable.mapIndexed { index, row -> row.plan.id to management[index] }.toMap()
    val descriptions =
        planExecutionActionDescriptions(
            executable.map { it.actionTarget() },
        )
    val descriptionById = executable.mapIndexed { index, row -> row.plan.id to descriptions[index] }.toMap()
    if (rows.isEmpty()) return
    val repeatedClocks =
        rows
            .filter { it.exactLocalTime != null }
            .groupBy { it.effectiveLocalDate to it.exactLocalTime }
            .filterValues { same -> same.mapNotNull { it.exactUtcOffset }.distinct().size > 1 }
            .keys
    RecordList {
        rows.forEachIndexed { index, row ->
            if (index > 0) HorizontalDivider()
            key(row.plan.id) {
                val overlap =
                    row.exactLocalTime?.let { time ->
                        row.effectiveLocalDate?.atTime(time)?.let { zone?.rules?.getValidOffsets(it)?.size == 2 }
                    } == true ||
                        (row.effectiveLocalDate to row.exactLocalTime) in repeatedClocks
                PlanRow(
                    row,
                    overlap,
                    isMutating,
                    onAction,
                    onExecute,
                    descriptionById[row.plan.id],
                    managementById[row.plan.id],
                )
            }
        }
    }
}

@Composable
@Suppress("LongParameterList")
private fun PlanRow(
    row: PlanReadRow,
    showOffset: Boolean,
    isMutating: Boolean,
    onAction: ((PlanAction) -> Unit)?,
    onExecute: (PlanReadRow) -> Unit,
    executionDescription: String?,
    managementContext: String?,
) {
    var details by rememberSaveable(row.plan.id.value) { mutableStateOf(false) }
    val disclosure = stringResource(if (details) R.string.library_expanded else R.string.library_collapsed)
    Column(
        Modifier.fillMaxWidth().semantics {
            isTraversalGroup = true
            testTag = "plan-row-${row.plan.id.value}"
        },
    ) {
        Column(
            Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(
                    Modifier
                        .weight(1f)
                        .heightIn(min = LocalMinimumInteractiveComponentSize.current)
                        .contextKey(managementContext?.takeIf { onAction != null }?.let { { details = true } })
                        .semantics {
                            testTag = "plan-details-" + row.plan.id.value
                            stateDescription = disclosure
                        }.combinedClickable(
                            onClick = { details = !details },
                            onLongClickLabel = stringResource(R.string.plan_manage_entry),
                            onLongClick = managementContext?.takeIf { onAction != null }?.let { { details = true } },
                        ).padding(vertical = 8.dp),
                ) {
                    PlanRecordLabel(row, row.scheduleLabel(showOffset))
                }
                if (executionDescription != null) {
                    com.alexandr5476.lifetracing.ui.components.PlayButton(
                        executionDescription,
                        { onExecute(row) },
                        markComplete = row.actionTarget().noLive,
                        modifier =
                            if (onAction == null) {
                                Modifier.semantics { testTag = "daily-plan-action-" + row.plan.id.value }
                            } else {
                                planCalendarFocusTarget().semantics {
                                    testTag = "plan-plan-action-" + row.plan.id.value
                                }
                            },
                        enabled = !isMutating,
                    )
                }
            }
            if (details) PlanRecordDetails(row)
            if (details && onAction != null && managementContext != null) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
                    val reschedule =
                        stringResource(
                            R.string.plan_management_action,
                            stringResource(R.string.plan_reschedule),
                            managementContext,
                        )
                    LifeTracingSecondaryButton(
                        enabled = !isMutating,
                        onClick = {
                            onAction(PlanAction.Reschedule(row))
                        },
                        modifier =
                            planCalendarFocusTarget().semantics {
                                testTag = "plan-reschedule-${row.plan.id.value}"
                                contentDescription = reschedule
                            },
                    ) { Text(stringResource(R.string.plan_reschedule), Modifier.describedByParent()) }
                    val cancel =
                        stringResource(
                            R.string.plan_management_action,
                            stringResource(R.string.plan_cancel),
                            managementContext,
                        )
                    LifeTracingTextButton(
                        enabled = !isMutating,
                        onClick = {
                            onAction(PlanAction.Cancel(row))
                        },
                        modifier =
                            planCalendarFocusTarget().semantics {
                                testTag = "plan-cancel-${row.plan.id.value}"
                                contentDescription = cancel
                            },
                    ) { Text(stringResource(R.string.plan_cancel), Modifier.describedByParent()) }
                    if (row.sourceState == PlanSourceState.CHANGED) {
                        val update =
                            stringResource(
                                R.string.plan_management_action,
                                stringResource(R.string.plan_update_template),
                                managementContext,
                            )
                        LifeTracingTextButton(
                            enabled = !isMutating,
                            onClick = {
                                onAction(PlanAction.UpdateFromTemplate(row))
                            },
                            modifier =
                                planCalendarFocusTarget().semantics {
                                    testTag = "plan-update-${row.plan.id.value}"
                                    contentDescription = update
                                },
                        ) { Text(stringResource(R.string.plan_update_template), Modifier.describedByParent()) }
                    }
                }
            }
        }
    }
}

@Composable internal fun PlanScheduleKind.label() =
    when (this) {
        PlanScheduleKind.FLOATING_DAY -> stringResource(R.string.plan_floating_day)
        PlanScheduleKind.EXACT_DAY -> stringResource(R.string.plan_exact_day)
        PlanScheduleKind.WEEK -> stringResource(R.string.plan_week)
    }

@Composable
internal fun PlanRecordLabel(
    row: PlanReadRow,
    schedule: String,
) {
    RecordLabel(row.title, row.shortComment, schedule)
    if (row.hasLifecycleLabel()) Text(row.lifecycleLabel(), style = MaterialTheme.typography.labelSmall)
}

@Composable
internal fun PlanRecordDetails(row: PlanReadRow) {
    val mode = row.activityMetadata?.timeTrackingMode
    Text(mode?.let { stringResource(it.planModeLabel()) } ?: row.actionTarget().kindDescription())
    Text(row.sourceState.sourceLabel())
    row.activityMetadata?.timerTarget?.let { DurationMetric(R.string.plan_timer_target, it) }
}

internal fun TimeTrackingMode.planModeLabel(): Int =
    if (this == TimeTrackingMode.NO_LIVE_TRACKING) R.string.plan_execution_no_live else R.string.plan_execution_timed

private fun PlanReadRow.hasLifecycleLabel() = engaged || overdue || plan.status != PlanEntryStatus.PLANNED

@Composable
private fun PlanReadRow.scheduleLabel(showOffset: Boolean): String =
    when (val target = plan.target) {
        is PlanTarget.FloatingDay -> stringResource(R.string.plan_anytime)
        is PlanTarget.ExactDay -> {
            val locale = LocalConfiguration.current.locales[0]
            val clock = exactLocalTime?.format(listClock(locale))
            if (clock == null) {
                stringResource(R.string.daily_exact_time_unavailable)
            } else {
                stringResource(R.string.plan_exact_at, planClock(clock, exactUtcOffset.takeIf { showOffset }))
            }
        }
        is PlanTarget.Week ->
            stringResource(
                R.string.daily_week_of,
                DateTimeFormatter
                    .ofLocalizedDate(
                        FormatStyle.MEDIUM,
                    ).withLocale(LocalConfiguration.current.locales[0])
                    .format(target.weekStart),
            )
        is PlanTarget.Month -> error("Month Plans are not rendered")
    }

@Composable internal fun PlanMessage.label() =
    stringResource(
        when (this) {
            PlanMessage.LOAD_FAILED -> R.string.plan_load_failed
            PlanMessage.INVALID_SCHEDULE -> R.string.plan_invalid_schedule
            PlanMessage.ACTION_UNAVAILABLE -> R.string.plan_action_unavailable
            PlanMessage.INVALID_DATE -> R.string.plan_invalid_date
            PlanMessage.INVALID_TIME -> R.string.plan_invalid_time
            PlanMessage.UNSUPPORTED_TIME_PRECISION -> R.string.plan_unsupported_time_precision
            PlanMessage.NONEXISTENT_TIME -> R.string.plan_nonexistent_time
            PlanMessage.AMBIGUOUS_TIME -> R.string.plan_ambiguous_time
            PlanMessage.INVALID_OFFSET -> R.string.plan_invalid_offset
            PlanMessage.ZONE_CHANGED -> R.string.plan_zone_changed
            PlanMessage.PERSISTENCE_FAILED -> R.string.plan_persistence_failed
        },
    )

@Composable private fun PlanReadRow.lifecycleLabel() =
    when {
        plan.status == PlanEntryStatus.CANCELLED -> stringResource(R.string.daily_plan_cancelled)
        plan.status == PlanEntryStatus.FULFILLED -> stringResource(R.string.plan_fulfilled)
        engaged -> stringResource(R.string.plan_engaged)
        overdue -> stringResource(R.string.plan_overdue)
        else -> stringResource(R.string.plan_planned)
    }

@Composable internal fun PlanSourceState.sourceLabel() =
    when (this) {
        PlanSourceState.CURRENT -> stringResource(R.string.plan_source_current)
        PlanSourceState.CHANGED -> stringResource(R.string.plan_source_changed)
        PlanSourceState.ARCHIVED -> stringResource(R.string.plan_source_archived)
        PlanSourceState.UNAVAILABLE -> stringResource(R.string.plan_source_unavailable)
    }
