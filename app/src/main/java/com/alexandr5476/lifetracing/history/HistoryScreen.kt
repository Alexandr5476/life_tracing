@file:Suppress(
    "ComplexCondition",
    "CyclomaticComplexMethod",
    "FunctionNaming",
    "LongMethod",
    "TooManyFunctions",
    "LongParameterList",
    "MagicNumber",
    "MaxLineLength",
)

package com.alexandr5476.lifetracing.history

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActivityHistoryActualValue
import com.alexandr5476.lifetracing.domain.ActivityHistoryConfiguredValue
import com.alexandr5476.lifetracing.domain.ActivityHistoryDetail
import com.alexandr5476.lifetracing.domain.ActivityHistoryField
import com.alexandr5476.lifetracing.domain.CompletedActivityHistoryRoot
import com.alexandr5476.lifetracing.domain.CompletedHistoryRoot
import com.alexandr5476.lifetracing.domain.CompletedSequenceHistoryRoot
import com.alexandr5476.lifetracing.domain.SequenceExecutionStatus
import com.alexandr5476.lifetracing.domain.SequenceHistoryDetail
import com.alexandr5476.lifetracing.domain.SequenceIntervalKind
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.launcher.formatLauncherNumber
import com.alexandr5476.lifetracing.ui.HistoricalRange
import com.alexandr5476.lifetracing.ui.TimerTarget
import com.alexandr5476.lifetracing.ui.components.CompletedContent
import com.alexandr5476.lifetracing.ui.components.FeedbackLabel
import com.alexandr5476.lifetracing.ui.components.LifeTracingAccessibleTargets
import com.alexandr5476.lifetracing.ui.components.LifeTracingPrimaryButton
import com.alexandr5476.lifetracing.ui.components.LifeTracingSecondaryButton
import com.alexandr5476.lifetracing.ui.components.PendingScreenRead
import com.alexandr5476.lifetracing.ui.components.PeriodButton
import com.alexandr5476.lifetracing.ui.components.RecordList
import com.alexandr5476.lifetracing.ui.components.RecordReading
import com.alexandr5476.lifetracing.ui.components.RecordStyle
import com.alexandr5476.lifetracing.ui.components.ScreenHeading
import com.alexandr5476.lifetracing.ui.components.SectionHeading
import com.alexandr5476.lifetracing.ui.components.additionalTime
import com.alexandr5476.lifetracing.ui.components.announceStatus
import com.alexandr5476.lifetracing.ui.components.displayText
import com.alexandr5476.lifetracing.ui.components.periodHeading
import com.alexandr5476.lifetracing.ui.components.readingFocus
import com.alexandr5476.lifetracing.ui.components.recordedTime
import com.alexandr5476.lifetracing.ui.describedByParent
import com.alexandr5476.lifetracing.ui.spokenDuration
import com.alexandr5476.lifetracing.ui.theme.spacing
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
fun HistoryRoute(
    controller: HistoryController,
    onBack: () -> Unit,
    onAddCompletedActivity: () -> Unit,
    onOpenActivity: (CompletedActivityHistoryRoot) -> Unit,
    onOpenSequence: (CompletedSequenceHistoryRoot) -> Unit,
    isRouteVisible: Boolean = true,
    ownsRoute: () -> Boolean = { isRouteVisible },
) {
    LaunchedEffect(controller, isRouteVisible) {
        if (isRouteVisible && ownsRoute()) controller.onRouteEntered()
    }
    val state by controller.state.collectAsState()
    PendingScreenRead(state.load == HistoryRootsLoad.Loading)
    HistoryScreen(
        state,
        controller::dispatch,
        onBack,
        onAddCompletedActivity,
        onOpenActivity,
        onOpenSequence,
        isRouteVisible,
        readCurrent = { controller.state.value },
        ownsRoute = ownsRoute,
    )
}

@Composable
internal fun ActivityHistoryDetailRoute(
    session: ActivityHistoryMutationRouteSession,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onDeleted: () -> Unit,
    isRouteVisible: Boolean = true,
    ownsRoute: () -> Boolean = { isRouteVisible },
) {
    key(session.controller) {
        val controller = session.controller
        val state by controller.state.collectAsState()
        PendingScreenRead(state.load == HistoryDetailLoad.Loading)
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        val lifecycleState by lifecycle.currentStateFlow.collectAsState()
        val interactive = isRouteVisible && lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
        val admission =
            rememberActivityCorrectionAdmission(
                session.executionId,
                state,
                { controller.state.value },
                { ownsRoute() && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) },
                interactive,
                controller::dispatch,
            )
        LaunchedEffect(state.load, interactive) {
            if (interactive && ownsRoute() && state.load is HistoryDetailLoad.Content) controller.enterEditor()
        }
        BackHandler(enabled = interactive && (state.overlapWarning || state.deleteConfirmation || state.isMutating)) {
            if (ownsRoute()) controller.handleBack()
        }
        LaunchedEffect(state.refreshGeneration, state.deleted, interactive) {
            session.deliverRefresh(state.refreshGeneration, onRefresh)
            if (state.deleted && interactive && ownsRoute()) session.deliverDelete(onDeleted)
        }
        val historyAdmission = rememberHistoryAdmission(state, { controller.state.value }, ownsRoute, interactive)
        val focus =
            rememberHistoryFocus(
                interactive,
                state.load is HistoryDetailLoad.Loading,
                state.load is HistoryDetailLoad.Failure,
                ownsRoute,
                backEnabled = !state.isMutating,
            )
        LifeTracingAccessibleTargets {
            CompositionLocalProvider(
                LocalActivityCorrectionAdmission provides admission,
                LocalHistoryAdmission provides historyAdmission,
                LocalHistoryFocus provides focus,
            ) {
                ActivityHistoryMutationSurface(
                    state,
                    controller.replacements,
                    onBack = {
                        if (ownsRoute() &&
                            lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                            !controller.handleBack()
                        ) {
                            onBack()
                        }
                    },
                )
            }
        }
    }
}

@Composable
internal fun SequenceHistoryDetailRoute(
    session: SequenceHistoryMutationRouteSession,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    isRouteVisible: Boolean = true,
    ownsRoute: () -> Boolean = { isRouteVisible },
) {
    key(session) {
        val controller = session.controller
        val state by controller.state.collectAsState()
        PendingScreenRead(state.load == HistoryDetailLoad.Loading)
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        val lifecycleState by lifecycle.currentStateFlow.collectAsState()
        val interactive = isRouteVisible && lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
        val owner = {
            session.executionId == controller.executionId &&
                ownsRoute() &&
                lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        val admission =
            rememberSequenceHistoryAdmission(
                session.executionId,
                state,
                { controller.state.value },
                owner,
                interactive,
                controller::dispatch,
            )
        BackHandler(enabled = interactive && owner() && (state.isMutating || state.hasSequenceTransient())) {
            admission.back { controller.handleBack() }()
        }
        LaunchedEffect(state.refreshGeneration, interactive) {
            session.deliverRefresh(state.refreshGeneration, onRefresh)
            if (state.deleted && interactive && owner()) onBack()
        }
        val focus =
            rememberHistoryFocus(
                interactive,
                state.load is HistoryDetailLoad.Loading,
                state.load is HistoryDetailLoad.Failure,
                remember(admission) { admission::isCurrent },
                backEnabled = !state.isMutating,
            )
        val load =
            state.load.let {
                if (it is HistoryDetailLoad.Content && !it.value.isHistoricalSequence(session.executionId)) {
                    HistoryDetailLoad.Unavailable
                } else {
                    it
                }
            }
        LifeTracingAccessibleTargets {
            CompositionLocalProvider(
                LocalTimelineActions provides
                    TimelineActions(
                        change = {
                            detail,
                            edit,
                            ->
                            if (admission.isShowing(detail)) controller.updateTimeline(detail, edit)
                        },
                        save = { detail -> if (admission.isShowing(detail)) controller.saveTimeline(detail) },
                        stage =
                            if (controller.supportsDraftPreview) {
                                { detail, edit -> if (admission.isShowing(detail)) controller.stageDraft(detail, edit) }
                            } else {
                                null
                            },
                        prepareStepChange = { detail ->
                            if (admission.isShowing(detail)) controller.prepareStepChange(detail)
                        },
                        replacements = controller.replacements,
                        deleteRoot =
                            if (controller.supportsRootDeletion) {
                                { detail -> if (admission.isShowing(detail)) controller.deleteSequence(detail) }
                            } else {
                                null
                            },
                    ),
                LocalSequenceHistoryAdmission provides admission,
                LocalHistoryFocus provides focus,
            ) {
                SequenceHistoryDetailSurface(
                    state = state,
                    onAction = { action -> admission.action(action)() },
                    onBack = { if (owner() && !controller.handleBack()) onBack() },
                    load = load,
                    onRetry = admission.action(SequenceHistoryMutationAction.Retry),
                    backEnabled = admission.isCurrent(),
                    retryEnabled = admission.enabled(SequenceHistoryMutationAction.Retry),
                ) { detail ->
                    SequenceHistoryMutationSurface(detail, state) { action -> admission.action(action)() }
                }
            }
        }
    }
}

@Composable
internal fun HistoryScreen(
    state: HistoryPresentationState,
    onAction: (HistoryAction) -> Unit,
    onBack: () -> Unit = {},
    onAddCompletedActivity: () -> Unit = {},
    onOpenActivity: (CompletedActivityHistoryRoot) -> Unit = {},
    onOpenSequence: (CompletedSequenceHistoryRoot) -> Unit = {},
    isRouteVisible: Boolean = true,
    readCurrent: () -> HistoryPresentationState = { state },
    ownsRoute: () -> Boolean = { isRouteVisible },
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lifecycleState by lifecycle.currentStateFlow.collectAsState()
    val interactive = isRouteVisible && lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
    val owner = { ownsRoute() && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) }
    val admission = rememberHistoryAdmission(state, readCurrent, owner, interactive)
    val focus =
        rememberHistoryFocus(
            interactive,
            state.load is HistoryRootsLoad.Loading,
            state.load is HistoryRootsLoad.Failure || state.discoveryFailure != null,
            owner,
        )
    LifeTracingAccessibleTargets {
        CompositionLocalProvider(LocalHistoryAdmission provides admission, LocalHistoryFocus provides focus) {
            HistoryScreenContent(state, onAction, onBack, onAddCompletedActivity, onOpenActivity, onOpenSequence)
        }
    }
}

@Composable
private fun HistoryScreenContent(
    state: HistoryPresentationState,
    onAction: (HistoryAction) -> Unit,
    onBack: () -> Unit,
    onAddCompletedActivity: () -> Unit,
    onOpenActivity: (CompletedActivityHistoryRoot) -> Unit,
    onOpenSequence: (CompletedSequenceHistoryRoot) -> Unit,
) {
    val admission = LocalHistoryAdmission.current
    val enabled = admission.canFocus()
    val focus = LocalHistoryFocus.current
    val back = admission.callback(block = onBack)
    val add = admission.callback(block = onAddCompletedActivity)
    val older = admission.callback { onAction(HistoryAction.Older) }
    val newer = admission.callback(state.canNavigateNewer) { onAction(HistoryAction.Newer) }
    val retry =
        admission.callback(state.load is HistoryRootsLoad.Failure || state.discoveryFailure != null) {
            onAction(HistoryAction.Retry)
        }
    val more = admission.callback(state.canLoadMore) { onAction(HistoryAction.LoadMore) }
    val olderWindow = state.window.older()
    val newerWindow = state.window.newer(state.newestDate)
    val olderLabel =
        stringResource(
            R.string.history_older_period,
            historyDateRange(olderWindow.startDate, olderWindow.endDate),
        )
    val newerLabel =
        newerWindow?.let {
            stringResource(R.string.history_newer_period, historyDateRange(it.startDate, it.endDate))
        } ?: stringResource(R.string.history_newer)
    Surface(color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(MaterialTheme.spacing.large),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.medium),
        ) {
            ScreenHeading(
                stringResource(R.string.history_title),
                historyFocusTarget(focus.back, enabled).testTag("history-heading").readingFocus(),
            )
            LifeTracingPrimaryButton(
                onClick = add,
                enabled = enabled,
                modifier =
                    historyFocusTarget(enabled = enabled)
                        .historyActionSemantics(add)
                        .testTag("history-add-completed-activity"),
            ) { Text(stringResource(R.string.manual_history_title)) }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                PeriodButton(
                    previous = true,
                    label = stringResource(R.string.history_older),
                    onClick = older,
                    enabled = enabled,
                    modifier =
                        historyFocusTarget(enabled = enabled)
                            .historyActionSemantics(older, olderLabel)
                            .testTag("history-older"),
                )
                Text(
                    historyDateRange(state.window.startDate, state.window.endDate),
                    modifier = Modifier.weight(1f).periodHeading(),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.titleMedium,
                )
                PeriodButton(
                    previous = false,
                    label = stringResource(R.string.history_newer),
                    onClick = newer,
                    enabled = enabled && state.canNavigateNewer,
                    modifier =
                        historyFocusTarget(enabled = enabled && state.canNavigateNewer)
                            .historyActionSemantics(newer, newerLabel)
                            .testTag("history-newer"),
                )
            }
            when (val load = state.load) {
                HistoryRootsLoad.Loading -> RecordList { HistoryReadStatus(R.string.history_loading) }
                HistoryRootsLoad.Empty -> {
                    state.discoveryFailure?.let { FailureCard(onRetry = retry, enabled = enabled) }
                        ?: RecordList { HistoryReadStatus(R.string.history_empty) }
                }
                is HistoryRootsLoad.Failure -> FailureCard(onRetry = retry, enabled = enabled)
                is HistoryRootsLoad.Content ->
                    {
                        state.discoveryFailure?.let { FailureCard(onRetry = retry, enabled = enabled) }
                        FeedbackLabel(
                            stringResource(R.string.history_results, load.roots.size),
                        )
                        // Canonical page order already groups dates newest first. No UI sorting or history reads.
                        load.roots.groupBy(CompletedHistoryRoot::primaryLocalDate).forEach { (date, roots) ->
                            key(date) {
                                SectionHeading(historyDate(date))
                            }
                            roots.forEach { root ->
                                key(root.identity()) { HistoryRootRow(root, onOpenActivity, onOpenSequence) }
                            }
                        }
                        if (state.canLoadMore) {
                            LifeTracingSecondaryButton(
                                onClick = more,
                                enabled = enabled,
                                modifier =
                                    historyFocusTarget(enabled = enabled)
                                        .historyActionSemantics(
                                            more,
                                        ).testTag("history-load-more"),
                            ) {
                                Text(stringResource(R.string.manual_history_load_more))
                            }
                        }
                    }
            }
        }
    }
}

@Composable
private fun HistoryRootRow(
    root: CompletedHistoryRoot,
    onOpenActivity: (CompletedActivityHistoryRoot) -> Unit,
    onOpenSequence: (CompletedSequenceHistoryRoot) -> Unit,
) {
    val enabled = LocalHistoryAdmission.current.canFocus()
    val record =
        stringResource(
            if (root is CompletedActivityHistoryRoot) {
                R.string.history_activity_record
            } else {
                R.string.history_sequence_record
            },
            root.primaryLocalDate.toString(),
        )
    val open =
        LocalHistoryAdmission.current.callback {
            when (root) {
                is CompletedActivityHistoryRoot -> onOpenActivity(root)
                is CompletedSequenceHistoryRoot -> onOpenSequence(root)
            }
        }
    val description = historyRootDescription(root, record)
    val openLabel = stringResource(R.string.history_open_record, record)
    RecordList(
        modifier =
            historyFocusTarget(enabled = enabled)
                .semantics { contentDescription = description }
                .historyActionSemantics(open, openLabel)
                .testTag(
                    when (root) {
                        is CompletedActivityHistoryRoot -> "history-activity-${root.executionId.value}"
                        is CompletedSequenceHistoryRoot -> "history-sequence-${root.executionId.value}"
                    },
                ),
        onClick = open,
        enabled = enabled,
    ) { CompletedContent(root, reading = RecordReading.ON_PARENT) }
}

@Composable
internal fun historyRootDescription(
    root: CompletedHistoryRoot,
    record: String,
): String {
    val timing = historyRootTimingInZone(root.startedAt, root.completedAt, root.originalZoneId, root.endZoneId)
    val facts =
        when (root) {
            is CompletedActivityHistoryRoot ->
                listOf(stringResource(R.string.history_completed)) +
                    recordMetrics(root.activeDuration).map { it.spoken() } +
                    historyTracking(root.timeTrackingMode, root.timerTarget)
            is CompletedSequenceHistoryRoot ->
                listOf(stringResource(sequenceStatusResource(root.status))) +
                    recordMetrics(root.activeDuration, root.pauseDuration, root.wallDuration).map { it.spoken() }
        }
    val highlight = (root as? CompletedActivityHistoryRoot)?.highlight?.displayText()
    val additional =
        root.recordedTime().additionalTime(spoken = true, includePauses = root is CompletedActivityHistoryRoot)
    return (listOfNotNull(record, root.title, highlight, timing, additional) + facts + root.shortComment.orEmpty())
        .filter(String::isNotBlank)
        .joinToString(". ")
}

@Composable
internal fun ActivityDetail(
    detail: ActivityHistoryDetail,
    showTitle: Boolean = true,
) {
    if (showTitle) {
        ScreenHeading(detail.root.title)
    }
    detail.root.shortComment
        ?.takeIf(String::isNotBlank)
        ?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
    val range =
        HistoricalRange(detail.root.startedAt, detail.root.completedAt, detail.originalZoneId, detail.root.endZoneId)
    RecordTiming(
        range,
        range.activityMetrics(detail.root.activeDuration, detail.pauses),
        between = { ActivitySections(detail.pauseDrafts(), range, editable = null) },
    )
    detail.PauseComments()
    HistoryTrackingLabel(detail.root.timeTrackingMode, detail.root.timerTarget, MaterialTheme.typography.labelLarge)
    if (detail.fields.isNotEmpty()) {
        SectionHeading(stringResource(R.string.history_fields))
    }
    detail.fields.forEach { HistoryField(it) }
}

@Composable
private fun ActivityHistoryMutationSurface(
    state: ActivityHistoryMutationState,
    replacements: HistoryReplacementSource?,
    onBack: () -> Unit,
) {
    val deleteFocus =
        remember {
            androidx.compose.ui.focus
                .FocusRequester()
        }
    BackHandler(enabled = LocalActivityCorrectionAdmission.current.canFocus(), onBack = onBack)
    ActivityDeletionReturnFocus(state, deleteFocus)
    val scroll = rememberScrollState()
    val saveFocus =
        remember {
            androidx.compose.ui.focus
                .FocusRequester()
        }
    Surface(color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().padding(MaterialTheme.spacing.large)) {
            Column(
                Modifier.weight(1f).verticalScroll(scroll),
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.medium),
            ) {
                ActivityEditorHeading(state, replacements)
                when (val load = state.load) {
                    HistoryDetailLoad.Loading, HistoryDetailLoad.Unavailable, is HistoryDetailLoad.Failure -> {
                        if (load != HistoryDetailLoad.Loading) state.issue?.let { MutationIssue(it) }
                        if (state.deleted) {
                            RecordList { HistoryReadStatus(R.string.history_deleted_returning) }
                        } else {
                            HistoryReadFeedback(
                                load,
                                R.string.history_changes_saved.takeIf { state.correctionCommitted },
                                LocalActivityCorrectionAdmission.current.action(ActivityHistoryMutationAction.Retry),
                                LocalActivityCorrectionAdmission.current.canFocus(),
                            )
                        }
                    }
                    is HistoryDetailLoad.Content -> {
                        when {
                            state.overlapWarning ->
                                CorrectionOverlapWarning(state)
                            state.draft != null -> {
                                ActivityCorrectionEditor(load.value, state, saveFocus)
                            }
                            else -> {
                                if (!state.deleteConfirmation) state.issue?.let { MutationIssue(it) }
                                ActivityDetail(load.value, showTitle = false)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
                                    if (load.value.root.planEntryId == null || state.supportsPlanDetails) {
                                        CorrectionButton(
                                            ActivityHistoryMutationAction.BeginCorrection,
                                            stringResource(R.string.history_correct),
                                            "history-correct",
                                            enabled = !state.isMutating && !state.deleteConfirmation,
                                        )
                                    } else {
                                        Text(stringResource(R.string.history_correction_plan_unavailable))
                                    }
                                    ActivityDeletionButton(load.value, state, deleteFocus)
                                }
                            }
                        }
                    }
                }
            }
            val detail = (state.load as? HistoryDetailLoad.Content)?.value
            if (detail != null && state.draft != null && !state.overlapWarning) {
                ActivityEditActions(detail, state, deleteFocus, saveFocus)
            }
            if (detail != null && state.deleteConfirmation) ActivityDeletionConfirmation(detail, state)
        }
    }
}

@Composable
private fun SequenceHistoryMutationSurface(
    detail: SequenceHistoryDetail,
    state: SequenceHistoryMutationState,
    onAction: (SequenceHistoryMutationAction) -> Unit,
) {
    when {
        state.childDeletionProposal != null -> SequenceChildDeletionConfirmation(detail, state, onAction)
        state.structuralTarget != null ->
            Column(Modifier.fillMaxSize()) {
                SequenceStructuralSurface(detail, state, onAction)
            }
        else -> state.issue?.let { SequenceMutationIssue(it) }
    }
}

internal fun timestampTargetKey(target: SequenceHistoryTimestampTarget): String =
    when (target) {
        SequenceHistoryTimestampTarget.RootStartedAt -> "root-started"
        SequenceHistoryTimestampTarget.RootEndedAt -> "root-ended"
        is SequenceHistoryTimestampTarget.OccurrenceEnteredAt -> "occurrence-${target.occurrenceId.value}-entered"
        is SequenceHistoryTimestampTarget.OccurrenceCompletedAt -> "occurrence-${target.occurrenceId.value}-completed"
        is SequenceHistoryTimestampTarget.ChildStartedAt -> "child-${target.occurrenceId.value}-started"
        is SequenceHistoryTimestampTarget.ChildCompletedAt -> "child-${target.occurrenceId.value}-completed"
        is SequenceHistoryTimestampTarget.IntervalStartedAt -> "interval-${target.intervalId.value}-started"
        is SequenceHistoryTimestampTarget.IntervalEndedAt -> "interval-${target.intervalId.value}-ended"
    }

@Composable
internal fun SequenceMutationIssue(issue: SequenceHistoryMutationIssue) {
    val resource =
        when (issue) {
            SequenceHistoryMutationIssue.INVALID_DATE_TIME -> R.string.manual_history_invalid_datetime
            SequenceHistoryMutationIssue.NONEXISTENT_LOCAL_TIME -> R.string.manual_history_nonexistent_time
            SequenceHistoryMutationIssue.AMBIGUOUS_LOCAL_TIME -> R.string.manual_history_ambiguous_time
            SequenceHistoryMutationIssue.TIMELINE_OVERLAP -> R.string.timeline_overlap
            SequenceHistoryMutationIssue.INVALID_PROPOSAL -> R.string.sequence_history_invalid_proposal
            SequenceHistoryMutationIssue.STALE -> R.string.history_changed_review
            SequenceHistoryMutationIssue.READ_FAILURE -> R.string.history_read_failure
            SequenceHistoryMutationIssue.TIMING_FAILURE -> R.string.sequence_history_timing_failure
            SequenceHistoryMutationIssue.CHILD_DELETION_FAILURE -> R.string.sequence_history_child_deletion_failure
            SequenceHistoryMutationIssue.STRUCTURAL_FAILURE -> R.string.sequence_history_structural_failure
        }
    FeedbackLabel(stringResource(resource), error = true)
}

internal fun ActivityHistoryMutationIssue.correctionMessage(): Int =
    when (this) {
        ActivityHistoryMutationIssue.INVALID_DATE_TIME -> R.string.manual_history_invalid_datetime
        ActivityHistoryMutationIssue.NONEXISTENT_LOCAL_TIME -> R.string.manual_history_nonexistent_time
        ActivityHistoryMutationIssue.AMBIGUOUS_LOCAL_TIME -> R.string.manual_history_ambiguous_time
        ActivityHistoryMutationIssue.FUTURE_COMPLETION -> R.string.manual_history_future_completion
        ActivityHistoryMutationIssue.REVERSED_INTERVAL -> R.string.manual_history_reversed_interval
        ActivityHistoryMutationIssue.INVALID_PAUSE -> R.string.pause_order_error
        ActivityHistoryMutationIssue.INVALID_NUMBER -> R.string.field_invalid_number
        ActivityHistoryMutationIssue.INVALID_CATEGORY -> R.string.manual_history_invalid_category
        ActivityHistoryMutationIssue.STALE -> R.string.history_changed_review
        ActivityHistoryMutationIssue.SAVE_FAILURE -> R.string.history_correction_failure
        ActivityHistoryMutationIssue.DELETE_FAILURE -> R.string.history_delete_failure
    }

@Composable
internal fun MutationIssue(issue: ActivityHistoryMutationIssue) {
    FeedbackLabel(stringResource(issue.correctionMessage()), error = true)
}

@Composable
internal fun HistoryField(field: ActivityHistoryField) {
    val actual = historyActual(field.actualValue, field.displayPrecision, field.unit)
    val actualDescription = stringResource(R.string.history_actual_field, field.name, actual)
    val configured =
        if (field.configuredValue.differsFrom(field.actualValue)) {
            stringResource(R.string.history_configured_value, field.configuredText())
        } else {
            null
        }
    val description = if (configured == null) actualDescription else "$actualDescription. $configured"
    Column(Modifier.semantics(mergeDescendants = true) { contentDescription = description }) {
        Text(
            stringResource(R.string.history_field_value, field.name, actual),
            Modifier.describedByParent(),
            style = MaterialTheme.typography.bodyLarge,
        )
        if (configured != null) {
            Text(configured, Modifier.describedByParent(), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
internal fun ActivityHistoryField.configuredText(): String =
    when (val value = configuredValue) {
        ActivityHistoryConfiguredValue.Missing -> stringResource(R.string.history_missing_value)
        is ActivityHistoryConfiguredValue.Number -> numberText(value.scaledValue, displayPrecision, unit)
        is ActivityHistoryConfiguredValue.Category ->
            categoryOptions
                .firstOrNull { it.id == value.optionId }
                ?.label
                ?: stringResource(R.string.history_missing_value)
        is ActivityHistoryConfiguredValue.Text ->
            value.value.ifEmpty {
                stringResource(
                    R.string.manual_history_present_empty,
                )
            }
    }

@Composable
internal fun historyActual(
    value: ActivityHistoryActualValue,
    precision: Int?,
    unit: String?,
): String =
    when (value) {
        ActivityHistoryActualValue.Missing -> stringResource(R.string.history_missing_value)
        is ActivityHistoryActualValue.Number -> numberText(value.scaledValue, precision, unit)
        is ActivityHistoryActualValue.Category -> value.label
        is ActivityHistoryActualValue.Text ->
            value.value.ifEmpty {
                stringResource(
                    R.string.manual_history_present_empty,
                )
            }
    }

// A committed change survives read failures. One announcement per state keeps Retry unambiguous.
// The loaded record replaces the transient status, including after a read-only retry.
@Composable
internal fun HistoryReadFeedback(
    load: HistoryDetailLoad<*>,
    @StringRes saved: Int?,
    onRetry: () -> Unit,
    retryEnabled: Boolean,
) {
    val confirmation = saved?.let { stringResource(it) }
    when (load) {
        HistoryDetailLoad.Loading ->
            RecordList {
                HistoryReadStatus(
                    confirmation?.let { stringResource(R.string.history_correction_reloading, it) }
                        ?: stringResource(R.string.history_detail_loading),
                )
            }
        HistoryDetailLoad.Unavailable ->
            RecordList {
                HistoryReadStatus(
                    confirmation?.let { stringResource(R.string.history_saved_unavailable, it) }
                        ?: stringResource(R.string.history_unavailable),
                )
            }
        is HistoryDetailLoad.Failure ->
            FailureCard(
                onRetry,
                retryEnabled,
                confirmation?.let { stringResource(R.string.history_correction_reload_failure, it) }
                    ?: stringResource(R.string.history_read_failure),
            )
        is HistoryDetailLoad.Content -> Unit
    }
}

@Composable
internal fun HistoryReadStatus(
    @StringRes resource: Int,
) = HistoryReadStatus(stringResource(resource))

@Composable
private fun HistoryReadStatus(message: String) {
    FeedbackLabel(message)
}

@Composable
internal fun FailureCard(
    onRetry: () -> Unit,
    enabled: Boolean = true,
    message: String = stringResource(R.string.history_read_failure),
) {
    RecordList(style = RecordStyle.ERROR) {
        Text(
            message,
            modifier = Modifier.semantics { announceStatus() },
            color = MaterialTheme.colorScheme.onErrorContainer,
        )
        LifeTracingPrimaryButton(
            onClick = onRetry,
            enabled = enabled,
            modifier =
                historyFocusTarget(LocalHistoryFocus.current.retry, enabled)
                    .then(if (enabled) Modifier.historyActionSemantics(onRetry) else Modifier)
                    .testTag("history-retry"),
        ) { Text(stringResource(R.string.history_retry)) }
    }
}

@Composable
private fun historyDateRange(
    start: LocalDate,
    end: LocalDate,
): String = "${historyDate(start)} – ${historyDate(end)}"

@Composable
private fun historyDate(date: LocalDate): String {
    val locale = LocalConfiguration.current.locales[0]
    return DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(date)
}

@Composable
internal fun historyRootTimingInZone(
    start: Instant?,
    end: Instant,
    zoneId: ZoneId,
    endZoneId: ZoneId? = null,
): String = HistoricalRange(start, end, zoneId, endZoneId).details(LocalConfiguration.current.locales[0])

@Composable
internal fun HistoryTrackingLabel(
    mode: TimeTrackingMode,
    target: Duration?,
    style: TextStyle = LocalTextStyle.current,
) {
    if (mode == TimeTrackingMode.TIMER && target != null) {
        TimerTarget(target, style)
    } else {
        Text(historyTracking(mode, target), style = style)
    }
}

@Composable
private fun historyTracking(
    mode: TimeTrackingMode,
    target: Duration?,
): String =
    when (mode) {
        TimeTrackingMode.NO_LIVE_TRACKING -> stringResource(R.string.history_no_live)
        TimeTrackingMode.TIMER ->
            stringResource(
                R.string.record_timer_target,
                target?.let { spokenDuration(it) } ?: stringResource(R.string.history_missing_value),
            )
        TimeTrackingMode.STOPWATCH -> stringResource(R.string.history_stopwatch)
    }

internal fun sequenceStatusResource(status: SequenceExecutionStatus): Int =
    when (status) {
        SequenceExecutionStatus.COMPLETED -> R.string.history_completed
        SequenceExecutionStatus.ENDED_EARLY -> R.string.history_ended_early
        SequenceExecutionStatus.RUNNING,
        SequenceExecutionStatus.PAUSED,
        -> error("Only terminal Sequence status is representable in History")
    }

internal fun intervalKindResource(kind: SequenceIntervalKind): Int =
    when (kind) {
        SequenceIntervalKind.ACTIVE_STEP -> R.string.history_interval_active_step
        SequenceIntervalKind.STEP_PAUSE -> R.string.history_interval_step_pause
        SequenceIntervalKind.EXPLICIT_PAUSE -> R.string.history_interval_explicit_pause
        SequenceIntervalKind.IMPLICIT_IDLE -> R.string.history_interval_implicit_idle
        SequenceIntervalKind.TRANSITION_COUNTDOWN -> R.string.history_interval_transition_countdown
    }

internal fun numberText(
    value: Long,
    precision: Int?,
    unit: String?,
): String = formatLauncherNumber(value, precision) + unit?.let { " $it" }.orEmpty()
