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

import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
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
import com.alexandr5476.lifetracing.domain.RuntimeOccurrenceStatus
import com.alexandr5476.lifetracing.domain.SequenceExecutionStatus
import com.alexandr5476.lifetracing.domain.SequenceHistoryActualValue
import com.alexandr5476.lifetracing.domain.SequenceHistoryConfiguredValue
import com.alexandr5476.lifetracing.domain.SequenceHistoryDetail
import com.alexandr5476.lifetracing.domain.SequenceIntervalKind
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.launcher.formatLauncherNumber
import com.alexandr5476.lifetracing.ui.components.LifeTracingAccessibleTargets
import com.alexandr5476.lifetracing.ui.components.LifeTracingPrimaryButton
import com.alexandr5476.lifetracing.ui.components.LifeTracingSecondaryButton
import com.alexandr5476.lifetracing.ui.components.PendingScreenRead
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
                        choices = controller.choices,
                        prepare = controller.prepare,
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
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.medium),
            ) {
                Text(
                    stringResource(R.string.history_title),
                    modifier =
                        historyFocusTarget(
                            focus.back,
                            enabled,
                        ).testTag("history-heading").focusable().semantics { heading() },
                    style = MaterialTheme.typography.headlineSmall,
                )
            }
            LifeTracingPrimaryButton(
                onClick = add,
                enabled = enabled,
                modifier =
                    historyFocusTarget(enabled = enabled)
                        .historyActionSemantics(add)
                        .testTag("history-add-completed-activity"),
            ) { Text(stringResource(R.string.manual_history_title)) }
            Text(
                historyDateRange(state.window.startDate, state.window.endDate),
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.labelLarge,
            )
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
            ) {
                LifeTracingSecondaryButton(
                    onClick = older,
                    enabled = enabled,
                    modifier =
                        historyFocusTarget(enabled = enabled)
                            .historyActionSemantics(older, olderLabel)
                            .testTag("history-older"),
                ) { Text(olderLabel) }
                LifeTracingSecondaryButton(
                    onClick = newer,
                    enabled = enabled && state.canNavigateNewer,
                    modifier =
                        historyFocusTarget(enabled = enabled && state.canNavigateNewer)
                            .historyActionSemantics(newer, newerLabel)
                            .testTag("history-newer"),
                ) { Text(newerLabel) }
            }
            when (val load = state.load) {
                HistoryRootsLoad.Loading -> HistoryCard { HistoryReadStatus(R.string.history_loading) }
                HistoryRootsLoad.Empty -> {
                    state.discoveryFailure?.let { FailureCard(onRetry = retry, enabled = enabled) }
                        ?: HistoryCard { HistoryReadStatus(R.string.history_empty) }
                }
                is HistoryRootsLoad.Failure -> FailureCard(onRetry = retry, enabled = enabled)
                is HistoryRootsLoad.Content ->
                    {
                        state.discoveryFailure?.let { FailureCard(onRetry = retry, enabled = enabled) }
                        Text(
                            stringResource(R.string.history_results, load.roots.size),
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                        // Canonical page order already groups dates newest first. No UI sorting or history reads.
                        load.roots.groupBy(CompletedHistoryRoot::primaryLocalDate).forEach { (date, roots) ->
                            key(date) {
                                Text(
                                    historyDate(date),
                                    modifier = Modifier.semantics { heading() },
                                    style = MaterialTheme.typography.titleMedium,
                                )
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
    HistoryCard(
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
    ) {
        when (root) {
            is CompletedActivityHistoryRoot -> {
                Text(root.title, style = MaterialTheme.typography.titleMedium)
                root.shortComment?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                Text(historyRootTimingInZone(root.startedAt, root.completedAt, root.originalZoneId, root.endZoneId))
                Text(
                    stringResource(R.string.history_active_duration, durationOrMissing(root.activeDuration)),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    historyTracking(root.timeTrackingMode, root.timerTarget),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            is CompletedSequenceHistoryRoot -> {
                Text(root.title, style = MaterialTheme.typography.titleMedium)
                root.shortComment?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                Text(historyRootTimingInZone(root.startedAt, root.completedAt, root.originalZoneId, root.endZoneId))
                Text(
                    stringResource(R.string.history_active_duration, durationText(root.activeDuration)),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(stringResource(R.string.history_pause_duration, durationText(root.pauseDuration)))
                Text(stringResource(R.string.history_wall_duration, durationText(root.wallDuration)))
                Text(
                    stringResource(sequenceStatusResource(root.status)),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
internal fun historyRootDescription(
    root: CompletedHistoryRoot,
    record: String,
): String {
    val title =
        when (root) {
            is CompletedActivityHistoryRoot -> root.title
            is CompletedSequenceHistoryRoot -> root.title
        }
    val timing =
        when (root) {
            is CompletedActivityHistoryRoot ->
                historyRootTimingInZone(
                    root.startedAt,
                    root.completedAt,
                    root.originalZoneId,
                    root.endZoneId,
                )
            is CompletedSequenceHistoryRoot ->
                historyRootTimingInZone(
                    root.startedAt,
                    root.completedAt,
                    root.originalZoneId,
                    root.endZoneId,
                )
        }
    val facts =
        when (root) {
            is CompletedActivityHistoryRoot ->
                listOf(
                    stringResource(R.string.history_completed),
                    stringResource(R.string.history_active_duration, durationOrMissing(root.activeDuration)),
                    historyTracking(root.timeTrackingMode, root.timerTarget),
                    root.shortComment.orEmpty(),
                )
            is CompletedSequenceHistoryRoot ->
                listOf(
                    stringResource(sequenceStatusResource(root.status)),
                    stringResource(R.string.history_active_duration, durationText(root.activeDuration)),
                    stringResource(R.string.history_pause_duration, durationText(root.pauseDuration)),
                    stringResource(R.string.history_wall_duration, durationText(root.wallDuration)),
                    root.shortComment.orEmpty(),
                )
        }
    return (listOf(record, title, timing) + facts).filter(String::isNotBlank).joinToString(". ")
}

@Composable
internal fun ActivityDetail(
    detail: ActivityHistoryDetail,
    showTitle: Boolean = true,
) {
    if (showTitle) {
        Text(
            detail.root.title,
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineSmall,
        )
    }
    detail.root.shortComment?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
    Text(
        historyRootTimingInZone(
            detail.root.startedAt,
            detail.root.completedAt,
            detail.originalZoneId,
        ),
    )
    Text(detail.originalZoneId.id, style = MaterialTheme.typography.bodySmall)
    detail.root.activeDuration?.let { Text(stringResource(R.string.history_active_duration, durationText(it))) }
    Text(
        historyTracking(detail.root.timeTrackingMode, detail.root.timerTarget),
        style = MaterialTheme.typography.labelLarge,
    )
    if (detail.fields.isNotEmpty()) {
        Text(
            stringResource(R.string.history_fields),
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
        )
    }
    detail.pauses.forEach { pause ->
        pause.comment?.let { text ->
            Text(
                stringResource(
                    R.string.live_pause_detail,
                    compactHistoryRange(
                        pause.startedAt,
                        pause.endedAt ?: pause.startedAt,
                        detail.originalZoneId,
                        LocalConfiguration.current.locales[0],
                        includeDate = false,
                        includeZone = false,
                    ),
                    text,
                ),
            )
        }
    }
    detail.fields.forEach { HistoryField(it) }
}

@Composable
private fun ActivityHistoryMutationSurface(
    state: ActivityHistoryMutationState,
    onBack: () -> Unit,
) {
    val deleteFocus =
        remember {
            androidx.compose.ui.focus
                .FocusRequester()
        }
    BackHandler(enabled = LocalActivityCorrectionAdmission.current.canFocus(), onBack = onBack)
    ActivityDeletionReturnFocus(state, deleteFocus)
    Surface(color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(MaterialTheme.spacing.large),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.medium),
        ) {
            Text(
                (state.load as? HistoryDetailLoad.Content)?.value?.root?.title
                    ?: stringResource(R.string.daily_completed),
                historyFocusTarget(
                    LocalHistoryFocus.current.back,
                    !state.isMutating,
                ).testTag("history-heading").focusable().semantics {
                    heading()
                },
                style = MaterialTheme.typography.headlineSmall,
            )
            when (val load = state.load) {
                HistoryDetailLoad.Loading ->
                    HistoryCard {
                        HistoryReadStatus(
                            if (state.correctionCommitted) {
                                R.string.history_correction_reloading
                            } else {
                                R.string.history_detail_loading
                            },
                        )
                    }
                HistoryDetailLoad.Unavailable ->
                    HistoryCard {
                        state.issue?.let { MutationIssue(it) }
                        HistoryReadStatus(
                            if (state.deleted) R.string.history_deleted_returning else R.string.history_unavailable,
                        )
                    }
                is HistoryDetailLoad.Failure -> {
                    state.issue?.let { MutationIssue(it) }
                    if (state.correctionCommitted) HistoryReadStatus(R.string.history_correction_reload_failure)
                    FailureCard(
                        LocalActivityCorrectionAdmission.current.action(ActivityHistoryMutationAction.Retry),
                        enabled = LocalActivityCorrectionAdmission.current.canFocus(),
                    )
                }
                is HistoryDetailLoad.Content -> {
                    when {
                        state.overlapWarning ->
                            CorrectionOverlapWarning(state)
                        state.deleteConfirmation ->
                            ActivityDeletionConfirmation(load.value, state)
                        state.draft != null -> {
                            ActivityCorrectionEditor(load.value, state)
                            ActivityDeletionButton(load.value, state, deleteFocus)
                        }
                        else -> {
                            state.issue?.let { MutationIssue(it) }
                            if (state.correctionCommitted) HistoryReadStatus(R.string.history_correction_reloaded)
                            ActivityDetail(load.value, showTitle = false)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
                                if (load.value.root.planEntryId == null || state.supportsPlanDetails) {
                                    CorrectionButton(
                                        ActivityHistoryMutationAction.BeginCorrection,
                                        stringResource(R.string.history_correct),
                                        "history-correct",
                                        enabled = !state.isMutating,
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
    Text(
        stringResource(resource),
        Modifier.semantics {
            liveRegion = LiveRegionMode.Polite
        },
        color = MaterialTheme.colorScheme.error,
    )
}

internal fun ActivityHistoryMutationIssue.correctionMessage(): Int =
    when (this) {
        ActivityHistoryMutationIssue.INVALID_DATE_TIME -> R.string.manual_history_invalid_datetime
        ActivityHistoryMutationIssue.NONEXISTENT_LOCAL_TIME -> R.string.manual_history_nonexistent_time
        ActivityHistoryMutationIssue.AMBIGUOUS_LOCAL_TIME -> R.string.manual_history_ambiguous_time
        ActivityHistoryMutationIssue.FUTURE_COMPLETION -> R.string.manual_history_future_completion
        ActivityHistoryMutationIssue.REVERSED_INTERVAL -> R.string.manual_history_reversed_interval
        ActivityHistoryMutationIssue.INVALID_NUMBER -> R.string.manual_history_invalid_number
        ActivityHistoryMutationIssue.INVALID_CATEGORY -> R.string.manual_history_invalid_category
        ActivityHistoryMutationIssue.STALE -> R.string.history_changed_review
        ActivityHistoryMutationIssue.SAVE_FAILURE -> R.string.history_correction_failure
        ActivityHistoryMutationIssue.DELETE_FAILURE -> R.string.history_delete_failure
    }

@Composable
internal fun MutationIssue(issue: ActivityHistoryMutationIssue) {
    Text(
        stringResource(issue.correctionMessage()),
        Modifier.semantics {
            liveRegion = LiveRegionMode.Polite
        },
        color = MaterialTheme.colorScheme.error,
    )
}

@Composable
private fun HistoryField(field: ActivityHistoryField) =
    HistoryFieldContent(
        field.name,
        field.unit,
        field.displayPrecision,
        field.categoryOptions.associate {
            it.id to
                it.label
        },
        field.configuredValue,
        field.actualValue,
    )

@Composable
private fun HistoryFieldContent(
    name: String,
    unit: String?,
    precision: Int?,
    labels: Map<*, String>,
    configured: Any,
    actual: Any,
) {
    val configuredText = historyConfigured(configured, labels, precision, unit)
    val actualText = historyActual(actual, precision, unit)
    val actualAccessible = historyAccessibleValue(actual, actualText)
    val configuredAccessible = historyAccessibleValue(configured, configuredText)
    val actualDescription = stringResource(R.string.history_actual_field, name, actualAccessible)
    val configuredDescription = stringResource(R.string.history_configured_value, configuredAccessible)
    Column(
        Modifier.semantics(mergeDescendants = true) {
            contentDescription = "$actualDescription. $configuredDescription"
        },
    ) {
        Text(
            stringResource(R.string.history_field_value, name, actualText),
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(
            stringResource(R.string.history_configured_value, configuredText),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
internal fun historyConfigured(
    value: Any,
    labels: Map<*, String>,
    precision: Int?,
    unit: String?,
): String =
    when (value) {
        ActivityHistoryConfiguredValue.Missing,
        SequenceHistoryConfiguredValue.Missing,
        -> stringResource(R.string.history_missing_value)
        is ActivityHistoryConfiguredValue.Number -> numberText(value.scaledValue, precision, unit)
        is SequenceHistoryConfiguredValue.Number -> numberText(value.scaledValue, precision, unit)
        is ActivityHistoryConfiguredValue.Category ->
            labels[value.optionId] ?: stringResource(R.string.history_missing_value)
        is SequenceHistoryConfiguredValue.Category ->
            labels[value.optionId] ?: stringResource(R.string.history_missing_value)
        is ActivityHistoryConfiguredValue.Text -> value.value
        is SequenceHistoryConfiguredValue.Text -> value.value
        else -> stringResource(R.string.history_missing_value)
    }

@Composable
internal fun historyActual(
    value: Any,
    precision: Int?,
    unit: String?,
): String =
    when (value) {
        ActivityHistoryActualValue.Missing,
        SequenceHistoryActualValue.Missing,
        -> stringResource(R.string.history_missing_value)
        is ActivityHistoryActualValue.Number -> numberText(value.scaledValue, precision, unit)
        is SequenceHistoryActualValue.Number -> numberText(value.scaledValue, precision, unit)
        is ActivityHistoryActualValue.Category -> value.label
        is SequenceHistoryActualValue.Category -> value.label
        is ActivityHistoryActualValue.Text -> value.value
        is SequenceHistoryActualValue.Text -> value.value
        else -> stringResource(R.string.history_missing_value)
    }

@Composable
internal fun historyAccessibleValue(
    value: Any,
    formatted: String,
): String =
    if (value is ActivityHistoryConfiguredValue.Text &&
        value.value.isEmpty() ||
        value is ActivityHistoryActualValue.Text &&
        value.value.isEmpty() ||
        value is SequenceHistoryConfiguredValue.Text &&
        value.value.isEmpty() ||
        value is SequenceHistoryActualValue.Text &&
        value.value.isEmpty()
    ) {
        stringResource(R.string.manual_history_present_empty)
    } else {
        formatted
    }

@Composable
internal fun HistoryReadStatus(resource: Int) {
    Text(stringResource(resource), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
}

@Composable
internal fun FailureCard(
    onRetry: () -> Unit,
    enabled: Boolean = true,
) {
    HistoryCard(container = MaterialTheme.colorScheme.errorContainer) {
        Text(
            stringResource(R.string.history_read_failure),
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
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
internal fun HistoryCard(
    modifier: Modifier = Modifier,
    container: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.surfaceContainerLow,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    val cardModifier = modifier.fillMaxWidth()
    val border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    val colors = CardDefaults.cardColors(containerColor = container)
    if (onClick == null) {
        Card(cardModifier, border = border, colors = colors, elevation = CardDefaults.cardElevation(0.dp)) {
            HistoryCardContent(content)
        }
    } else {
        Card(
            onClick = onClick,
            enabled = enabled,
            modifier = cardModifier,
            border = border,
            colors = colors,
            elevation = CardDefaults.cardElevation(0.dp),
        ) { HistoryCardContent(content) }
    }
}

@Composable
private fun HistoryCardContent(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(
        Modifier.padding(MaterialTheme.spacing.large),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
        content = content,
    )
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
): String =
    compactHistoryRange(
        start,
        end,
        zoneId,
        LocalConfiguration.current.locales[0],
        endZoneId =
            endZoneId ?: zoneId,
    )

internal fun compactHistoryRange(
    start: Instant?,
    end: Instant,
    zoneId: ZoneId,
    locale: java.util.Locale,
    includeDate: Boolean = true,
    includeZone: Boolean = true,
    endZoneId: ZoneId = zoneId,
): String {
    val first = start?.atZone(zoneId)
    val last = end.atZone(endZoneId)
    val date = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
    val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale)
    val offsetChange = first != null && first.offset != last.offset

    fun offsetText(offset: java.time.ZoneOffset) = if (offset.totalSeconds == 0) "+00:00" else offset.id

    fun endpoint(
        at: java.time.ZonedDateTime,
        withDate: Boolean,
    ): String =
        (if (withDate) date.format(at) + " · " else "") + time.format(at) +
            (if (offsetChange) " (UTC" + offsetText(at.offset) + ")" else "") +
            (if (includeZone && first != null && zoneId != endZoneId) " · " + at.zone.id else "")
    val times =
        if (first == null) {
            endpoint(last, includeDate)
        } else {
            endpoint(first, includeDate) + " – " + endpoint(last, first.toLocalDate() != last.toLocalDate())
        }
    if (!includeZone) return times
    val ambiguous =
        listOfNotNull(first, last).any {
            it.zone.rules
                .getValidOffsets(it.toLocalDateTime())
                .size > 1
        }
    return if (ambiguous && !offsetChange) "$times · UTC" + offsetText(last.offset) else times
}

@Suppress("UnusedParameter")
internal fun mutationPreviewInstantText(
    instant: Instant,
    zoneId: ZoneId,
    locale: java.util.Locale,
): String {
    // Exact, reversible endpoint text includes seconds, fractions, actual offset and ZoneId.
    // locale remains in this API for existing structural callers.
    return com.alexandr5476.lifetracing.ui
        .exactHistoricalTimestamp(instant, zoneId)
}

@Composable
internal fun historyTracking(
    mode: TimeTrackingMode,
    target: Duration?,
): String =
    when (mode) {
        TimeTrackingMode.NO_LIVE_TRACKING -> stringResource(R.string.history_no_live)
        TimeTrackingMode.TIMER -> stringResource(R.string.history_timer_target, durationOrMissing(target))
        TimeTrackingMode.STOPWATCH -> stringResource(R.string.history_stopwatch)
    }

@Composable
internal fun durationOrMissing(value: Duration?): String =
    value?.let(::durationText) ?: stringResource(R.string.history_missing_value)

internal fun sequenceStatusResource(status: SequenceExecutionStatus): Int =
    when (status) {
        SequenceExecutionStatus.COMPLETED -> R.string.history_completed
        SequenceExecutionStatus.ENDED_EARLY -> R.string.history_ended_early
        SequenceExecutionStatus.RUNNING,
        SequenceExecutionStatus.PAUSED,
        -> error("Only terminal Sequence status is representable in History")
    }

internal fun occurrenceStatusResource(status: RuntimeOccurrenceStatus): Int =
    when (status) {
        RuntimeOccurrenceStatus.NOT_STARTED -> R.string.history_occurrence_not_started
        RuntimeOccurrenceStatus.CURRENT -> R.string.history_occurrence_current
        RuntimeOccurrenceStatus.COMPLETED -> R.string.history_occurrence_performed
        RuntimeOccurrenceStatus.SKIPPED -> R.string.history_occurrence_skipped
        RuntimeOccurrenceStatus.DELETED_EXECUTION -> R.string.history_occurrence_deleted_execution
    }

internal fun intervalKindResource(kind: SequenceIntervalKind): Int =
    when (kind) {
        SequenceIntervalKind.ACTIVE_STEP -> R.string.history_interval_active_step
        SequenceIntervalKind.STEP_PAUSE -> R.string.history_interval_step_pause
        SequenceIntervalKind.EXPLICIT_PAUSE -> R.string.history_interval_explicit_pause
        SequenceIntervalKind.IMPLICIT_IDLE -> R.string.history_interval_implicit_idle
        SequenceIntervalKind.TRANSITION_COUNTDOWN -> R.string.history_interval_transition_countdown
    }

internal fun durationText(value: Duration): String = DateUtils.formatElapsedTime(value.seconds.coerceAtLeast(0))

internal fun numberText(
    value: Long,
    precision: Int?,
    unit: String?,
): String = formatLauncherNumber(value, precision) + unit?.let { " $it" }.orEmpty()
