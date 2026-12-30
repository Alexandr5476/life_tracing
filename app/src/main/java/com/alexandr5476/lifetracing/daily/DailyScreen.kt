@file:Suppress("FunctionNaming", "LongMethod", "LongParameterList", "MagicNumber", "TooManyFunctions")

package com.alexandr5476.lifetracing.daily

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActiveActivityRuntime
import com.alexandr5476.lifetracing.domain.ActiveSessionState
import com.alexandr5476.lifetracing.domain.ActivityExecutionFieldValue
import com.alexandr5476.lifetracing.domain.ActivityExecutionId
import com.alexandr5476.lifetracing.domain.CategorySequenceExecutionValue
import com.alexandr5476.lifetracing.domain.CompletedActivityHistoryRoot
import com.alexandr5476.lifetracing.domain.CompletedHistoryRoot
import com.alexandr5476.lifetracing.domain.CompletedSequenceHistoryRoot
import com.alexandr5476.lifetracing.domain.DailyActive
import com.alexandr5476.lifetracing.domain.DailyActiveSequenceState
import com.alexandr5476.lifetracing.domain.DailyPlan
import com.alexandr5476.lifetracing.domain.DailyRead
import com.alexandr5476.lifetracing.domain.LiveActivityTimingEdit
import com.alexandr5476.lifetracing.domain.NumberSequenceExecutionValue
import com.alexandr5476.lifetracing.domain.PlanActionIdentity
import com.alexandr5476.lifetracing.domain.PlanEntryStatus
import com.alexandr5476.lifetracing.domain.RuntimeDisplayIdentity
import com.alexandr5476.lifetracing.domain.SequenceExecutionId
import com.alexandr5476.lifetracing.domain.TextSequenceExecutionValue
import com.alexandr5476.lifetracing.domain.actionIdentity
import com.alexandr5476.lifetracing.domain.mainClock
import com.alexandr5476.lifetracing.launcher.formatLauncherNumber
import com.alexandr5476.lifetracing.live.ActivePauseNote
import com.alexandr5476.lifetracing.live.ActivityClock
import com.alexandr5476.lifetracing.live.ActivityHeading
import com.alexandr5476.lifetracing.live.CurrentStep
import com.alexandr5476.lifetracing.live.DisplayTime
import com.alexandr5476.lifetracing.live.SequenceEndConfirmation
import com.alexandr5476.lifetracing.live.SequenceHeading
import com.alexandr5476.lifetracing.live.SequenceStatus
import com.alexandr5476.lifetracing.live.SequenceTimes
import com.alexandr5476.lifetracing.live.StepCommands
import com.alexandr5476.lifetracing.live.StepControls
import com.alexandr5476.lifetracing.live.UpcomingStep
import com.alexandr5476.lifetracing.live.rememberDisplayTime
import com.alexandr5476.lifetracing.live.sequenceStateDescription
import com.alexandr5476.lifetracing.plan.PlanRows
import com.alexandr5476.lifetracing.plan.asPlanRow
import com.alexandr5476.lifetracing.ui.components.AdaptiveActionRow
import com.alexandr5476.lifetracing.ui.components.CompletedContent
import com.alexandr5476.lifetracing.ui.components.LifeTracingAccessibleTargets
import com.alexandr5476.lifetracing.ui.components.LifeTracingIconButton
import com.alexandr5476.lifetracing.ui.components.LifeTracingPrimaryButton
import com.alexandr5476.lifetracing.ui.components.LifeTracingSecondaryButton
import com.alexandr5476.lifetracing.ui.components.LifeTracingTextButton
import com.alexandr5476.lifetracing.ui.components.PendingScreenRead
import com.alexandr5476.lifetracing.ui.components.PeriodButton
import com.alexandr5476.lifetracing.ui.components.PeriodTitleButton
import com.alexandr5476.lifetracing.ui.components.RecordList
import com.alexandr5476.lifetracing.ui.components.RecordStyle
import com.alexandr5476.lifetracing.ui.components.SectionHeading
import com.alexandr5476.lifetracing.ui.components.announceStatus
import com.alexandr5476.lifetracing.ui.components.calendarDateLabel
import com.alexandr5476.lifetracing.ui.components.contextKey
import com.alexandr5476.lifetracing.ui.components.periodHeading
import com.alexandr5476.lifetracing.ui.describedByParent
import com.alexandr5476.lifetracing.ui.theme.spacing
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
private fun LiveEditorIfOpen(
    runtime: ActiveActivityRuntime?,
    daily: DailyRead?,
    save: SaveLiveDetails,
    displayTime: DisplayTime,
    replace: (ActiveActivityRuntime) -> Unit,
    close: () -> Unit,
) {
    if (runtime == null) return
    var remembered by retain(runtime.execution) { mutableStateOf<ActiveActivityRuntime?>(runtime) }
    val latest = if (daily == null) remembered else (daily.active as? DailyActive.Activity)?.runtime
    SideEffect { remembered = latest }
    LiveActivityDialog(LiveEditorTarget(runtime, latest), save, {
        close()
        replace(it)
    }, close, displayTime)
}

internal typealias SaveLiveDetails =
    suspend (ActiveActivityRuntime, String?, List<ActivityExecutionFieldValue>, LiveActivityTimingEdit) -> Unit

internal val LocalOpenCompletedActivity = staticCompositionLocalOf<(ActivityExecutionId) -> Unit> { {} }
private val LocalOpenCompletedSequence = staticCompositionLocalOf<(SequenceExecutionId) -> Unit> { {} }
private val LocalEditActive = staticCompositionLocalOf<(ActiveActivityRuntime) -> Unit> { {} }

@Composable
fun DailyRoute(
    controller: DailyController,
    onStartActivity: () -> Unit = {},
    onOpenCompletedActivity: (ActivityExecutionId) -> Unit = {},
    onOpenCompletedSequence: (SequenceExecutionId) -> Unit = {},
    onSaveLive: SaveLiveDetails = { _, _, _, _ -> },
    onReplace: (ActiveActivityRuntime) -> Unit = {},
    onAddRecord: (LocalDate) -> Unit = {},
    onSchedule: (LocalDate) -> Unit = {},
    onExpandSequence: (SequenceExecutionId) -> Unit = {},
    onExecutePlan: (PlanActionIdentity) -> Unit = {},
    isRouteVisible: Boolean = true,
    inputAllowed: () -> Boolean = { true },
    inputCovered: Boolean = false,
) {
    DisposableEffect(controller, isRouteVisible) {
        val owner = Any()
        if (isRouteVisible) controller.onRouteEntered(owner)
        onDispose { controller.onRouteLeft(owner) }
    }

    fun admit(callback: () -> Unit) {
        if (inputAllowed()) callback()
    }
    val state by controller.state.collectAsState()
    PendingScreenRead(state.load == DailyLoadState.Loading)
    DailyScreen(
        state = state,
        onAction = { action -> admit { controller.dispatch(action) } },
        onStartActivity = { admit(onStartActivity) },
        onOpenCompletedActivity = { id -> admit { onOpenCompletedActivity(id) } },
        onOpenCompletedSequence = { id -> admit { onOpenCompletedSequence(id) } },
        onSaveLive = onSaveLive,
        onAddRecord = { value -> admit { onAddRecord(value) } },
        onSchedule = { value -> admit { onSchedule(value) } },
        onReplace = { value -> admit { onReplace(value) } },
        onExpandSequence = { value -> admit { onExpandSequence(value) } },
        onExecutePlan = { value -> admit { onExecutePlan(value) } },
        isRouteVisible = isRouteVisible && !inputCovered,
    )
}

internal fun DailyLoadState.dailyOrNull() =
    when (this) {
        is DailyLoadState.Content -> daily
        is DailyLoadState.Empty -> daily
        else -> null
    }

@Composable
internal fun DailyScreen(
    state: DailyPresentationState,
    onAction: (DailyAction) -> Unit,
    displayElapsedRealtimeMs: Long? = null,
    onStartActivity: () -> Unit = {},
    onOpenCompletedActivity: (ActivityExecutionId) -> Unit = {},
    onOpenCompletedSequence: (SequenceExecutionId) -> Unit = {},
    onSaveLive: SaveLiveDetails = { _, _, _, _ -> },
    onReplace: (ActiveActivityRuntime) -> Unit = {},
    onAddRecord: (LocalDate) -> Unit = {},
    onSchedule: (LocalDate) -> Unit = {},
    onExpandSequence: (SequenceExecutionId) -> Unit = {},
    onExecutePlan: (PlanActionIdentity) -> Unit = {},
    isRouteVisible: Boolean = true,
) {
    var editing by retain { mutableStateOf<ActiveActivityRuntime?>(null) }
    val displayTime = rememberDisplayTime(state.runtimeDisplayBaseline, displayElapsedRealtimeMs)
    // Measuring a temporary loading message must not clamp a long day's position to zero.
    val scrollState = androidx.compose.runtime.key(state.selectedDate) { rememberScrollState() }
    val statusScroll = rememberScrollState()
    var revealed by androidx.compose.runtime.saveable
        .rememberSaveable { mutableLongStateOf(0L) }
    LaunchedEffect(state.revealGeneration, isRouteVisible) {
        if (isRouteVisible && revealed != state.revealGeneration) {
            scrollState.scrollTo(0)
            revealed = state.revealGeneration
        }
    }
    val canonical = state.load.dailyOrNull()
    LiveEditorIfOpen(editing, canonical, onSaveLive, displayTime, onReplace) { editing = null }
    val groups = rememberDayGroups(state.selectedDate)
    androidx.activity.compose.BackHandler(isRouteVisible && groups.selecting, groups::reset)
    val focusRecovery = rememberDailyFocusRecovery(state.selectedDate, isRouteVisible, canonical)
    CompositionLocalProvider(
        LocalDayGroups provides groups,
        LocalOpenCompletedActivity provides onOpenCompletedActivity,
        LocalOpenCompletedSequence provides onOpenCompletedSequence,
        LocalEditActive provides { editing = it },
    ) {
        LifeTracingAccessibleTargets {
            Surface(color = MaterialTheme.colorScheme.background) {
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Column(
                        modifier =
                            Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .semantics { isTraversalGroup = true }
                                .verticalScroll(if (canonical == null) statusScroll else scrollState)
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.large),
                    ) {
                        Column(
                            focusRecovery.surviving,
                            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.large),
                        ) {
                            DateHeader(
                                state.selectedDate,
                                state.dateRelation,
                                onAction,
                                focusRecovery.landing,
                            )
                        }
                        CommandFailure(state.commandFailure)
                        when {
                            canonical != null ->
                                DailyContent(
                                    state,
                                    canonical,
                                    onAction,
                                    displayTime,
                                    onExpandSequence,
                                    onExecutePlan,
                                    focusRecovery.runtime,
                                    focusRecovery.surviving,
                                    onAddRecord,
                                    onSchedule,
                                )
                            state.load is DailyLoadState.Failure ->
                                Column(
                                    focusRecovery.surviving,
                                ) { FailureContent(onAction) }
                            else -> LoadingContent()
                        }
                        DailyHistoryActions(state, onAction)
                    }
                    DayMainAction(state, groups, onStartActivity, onAction)
                }
            }
        }
    }
}

@Composable
private fun DayMainAction(
    state: DailyPresentationState,
    groups: DayGroups,
    onStartActivity: () -> Unit,
    onAction: (DailyAction) -> Unit,
) {
    if (state.dateRelation == DailyDateRelation.FUTURE) return
    if (groups.selecting) {
        DaySelectionBar(state.load, state.selectedDate) { onAction(DailyAction.HistoryChanged) }
    } else if (state.dateRelation == DailyDateRelation.TODAY) {
        LifeTracingPrimaryButton(onClick = onStartActivity) { Text(stringResource(R.string.daily_start_activity)) }
    }
}

@Composable
private fun DailyHistoryActions(
    state: DailyPresentationState,
    onAction: (DailyAction) -> Unit,
) {
    if (state.mayHaveMoreHistory) {
        LifeTracingTextButton(
            onClick = { onAction(DailyAction.MoreHistory()) },
        ) { Text(stringResource(R.string.daily_more_records)) }
    }
}

@Composable
private fun DateHeader(
    selectedDate: LocalDate,
    relation: DailyDateRelation,
    onAction: (DailyAction) -> Unit,
    landingFocus: FocusRequester,
) {
    var choosingDate by androidx.compose.runtime.saveable
        .rememberSaveable(selectedDate) { mutableStateOf(false) }
    if (choosingDate) {
        DayCalendar(selectedDate, onDismiss = { choosingDate = false }) {
            choosingDate = false
            onAction(DailyAction.SelectDate(it))
        }
    }
    val chooseDate = stringResource(R.string.day_choose_date)
    val previous = stringResource(R.string.daily_previous_day)
    val next = stringResource(R.string.daily_next_day)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val compact = maxWidth < 360.dp * LocalDensity.current.fontScale
        Row(
            modifier = Modifier.fillMaxWidth().semantics { isTraversalGroup = true },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
        ) {
            PeriodButton(
                previous = true,
                label = previous,
                onClick = { onAction(DailyAction.PreviousDay) },
                modifier = Modifier.focusRequester(landingFocus).semantics { traversalIndex = 1f },
            )
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier =
                    Modifier.weight(1f).semantics {
                        isTraversalGroup = true
                        traversalIndex = 0f
                    },
            ) {
                val dateContext =
                    stringResource(
                        when (relation) {
                            DailyDateRelation.TODAY -> R.string.daily_date_today
                            DailyDateRelation.PAST -> R.string.daily_date_past
                            DailyDateRelation.FUTURE -> R.string.daily_date_future
                        },
                        calendarDateLabel(selectedDate),
                    )
                PeriodTitleButton(label = chooseDate, onClick = { choosingDate = true }) {
                    Text(
                        text =
                            selectedDate.format(
                                DateTimeFormatter.ofPattern(
                                    android.text.format.DateFormat.getBestDateTimePattern(
                                        LocalConfiguration.current.locales[0],
                                        if (compact) "EEEMMMd" else "EEEEMMMMd",
                                    ),
                                    LocalConfiguration.current.locales[0],
                                ),
                            ),
                        style = MaterialTheme.typography.titleLarge,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.periodHeading(dateContext),
                    )
                }
            }
            PeriodButton(
                previous = false,
                label = next,
                onClick = { onAction(DailyAction.NextDay) },
                modifier = Modifier.semantics { traversalIndex = 2f },
            )
            if (relation != DailyDateRelation.TODAY) {
                LifeTracingIconButton(onClick = { onAction(DailyAction.Today) }) {
                    androidx.compose.material3.Icon(
                        androidx.compose.ui.res
                            .painterResource(R.drawable.ic_today),
                        stringResource(R.string.daily_return_today),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            } else {
                androidx.compose.foundation.layout
                    .Spacer(Modifier.size(LocalMinimumInteractiveComponentSize.current))
            }
        }
    }
}

@Composable
private fun LoadingContent() {
    RecordList {
        Text(stringResource(R.string.daily_loading), style = MaterialTheme.typography.bodyLarge)
        Text(
            stringResource(R.string.daily_loading_detail),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun FailureContent(onAction: (DailyAction) -> Unit) {
    RecordList(style = RecordStyle.ERROR) {
        Text(
            stringResource(R.string.daily_read_failure),
            modifier = Modifier.semantics { announceStatus() },
            color = MaterialTheme.colorScheme.onErrorContainer,
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            stringResource(R.string.daily_read_failure_detail),
            color = MaterialTheme.colorScheme.onErrorContainer,
            style = MaterialTheme.typography.bodyMedium,
        )
        LifeTracingPrimaryButton(onClick = { onAction(DailyAction.Retry) }) {
            Text(stringResource(R.string.daily_retry))
        }
    }
}

@Composable
private fun CommandFailure(failure: DailyCommandFailure?) {
    if (failure == null) return
    val message =
        when (failure) {
            is DailyCommandFailure.Rejected -> stringResource(R.string.daily_command_rejected)
            is DailyCommandFailure.Coordination -> stringResource(R.string.daily_command_coordinating)
        }
    RecordList(style = RecordStyle.NOTICE) {
        Text(
            message,
            modifier = Modifier.semantics { announceStatus() },
            color = MaterialTheme.colorScheme.onTertiaryContainer,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun DailyContent(
    state: DailyPresentationState,
    daily: DailyRead,
    onAction: (DailyAction) -> Unit,
    displayTime: DisplayTime,
    onExpandSequence: (SequenceExecutionId) -> Unit,
    onExecutePlan: (PlanActionIdentity) -> Unit,
    activeFocusModifier: Modifier,
    survivingFocusModifier: Modifier,
    onAddRecord: (LocalDate) -> Unit,
    onSchedule: (LocalDate) -> Unit,
) {
    val plans = (daily.dayPlans + daily.weekPlans).filter { it.plan.status == PlanEntryStatus.PLANNED && !it.engaged }
    val active: @Composable () -> Unit = {
        if (state.dateRelation == DailyDateRelation.TODAY) {
            daily.active?.let {
                Column(activeFocusModifier, verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.large)) {
                    ActiveSection(it, state, onAction, displayTime, onExpandSequence)
                }
            }
        }
    }
    val planned: @Composable () -> Unit = {
        Column(survivingFocusModifier, verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.large)) {
            PlannedSection(plans, daily.temporalContext?.zoneId, onExecutePlan)
        }
    }
    val completed: @Composable () -> Unit = {
        CompletedSection(
            daily.completedHistory,
            onAdd = { onAddRecord(state.selectedDate) },
            onMore = { onAction(DailyAction.MoreHistory(it)) },
        )
    }
    when (state.dateRelation) {
        DailyDateRelation.PAST -> completed()
        DailyDateRelation.TODAY -> {
            active()
            if (daily.active == null && plans.isEmpty() && daily.completedHistory.isEmpty()) {
                AdaptiveActionRow(
                    label = {
                        Text(
                            stringResource(R.string.day_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                ) { AddRecordButton { onAddRecord(state.selectedDate) } }
            } else {
                if (plans.isNotEmpty()) planned()
                completed()
            }
        }
        DailyDateRelation.FUTURE -> {
            planned()
            LifeTracingTextButton(
                onClick = { onSchedule(state.selectedDate) },
            ) { Text(stringResource(R.string.plan_add)) }
        }
    }
}

@Composable
private fun ActiveSection(
    active: DailyActive,
    state: DailyPresentationState,
    onAction: (DailyAction) -> Unit,
    displayTime: DisplayTime,
    onExpandSequence: (SequenceExecutionId) -> Unit,
) {
    when (active) {
        is DailyActive.Activity -> ActiveActivityCard(active, state, onAction, displayTime)
        is DailyActive.Sequence ->
            ActiveSequenceCard(active, state, onAction, displayTime, onExpandSequence)
    }
}

@Composable
private fun ActiveActivityCard(
    active: DailyActive.Activity,
    state: DailyPresentationState,
    onAction: (DailyAction) -> Unit,
    displayTime: DisplayTime,
) {
    val runtime = active.runtime
    val paused = runtime.session.state == ActiveSessionState.PAUSED
    val open = LocalEditActive.current
    val status = stringResource(if (paused) R.string.daily_paused else R.string.daily_running)
    RecordList(
        modifier =
            Modifier
                .clip(CardDefaults.shape)
                .semantics {
                    stateDescription = status
                }.clickable(enabled = !state.commandInFlight) {
                    open(runtime)
                },
        style = RecordStyle.ACTIVE,
    ) {
        LiveActivityTiming(active, displayTime)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
            LifeTracingSecondaryButton(
                onClick = { onAction(if (paused) DailyAction.ResumeActivity else DailyAction.PauseActivity) },
                enabled = !state.commandInFlight,
            ) { Text(stringResource(if (paused) R.string.daily_resume else R.string.daily_pause)) }
            LifeTracingPrimaryButton(
                onClick = { onAction(DailyAction.FinishActivity) },
                enabled = !state.commandInFlight,
            ) { Text(stringResource(R.string.daily_finish)) }
        }
        runtime.snapshot.shortComment?.takeIf(String::isNotBlank)?.let {
            Text(it, color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.bodyMedium)
        }
        LiveFieldSummary(runtime)
        ActivityPauseTimeline(runtime)
    }
}

@Composable
internal fun LiveActivityTiming(
    active: DailyActive.Activity,
    displayTime: DisplayTime,
) {
    val runtime = active.runtime
    ActivityHeading(runtime)
    ActivityClock(runtime, displayTime.forRuntime(runtime), displayTime.now)
}

@Composable
internal fun LiveSequenceTiming(
    active: DailyActive.Sequence,
    displayTime: DisplayTime,
) {
    SequenceReadout(active, displayTime)
    SequenceTimes(active.runtime, displayTime)
    CurrentNotes(active)
    NextStep(active)
}

@Composable
private fun SequenceReadout(
    active: DailyActive.Sequence,
    displayTime: DisplayTime,
    modifier: Modifier = Modifier,
) {
    val runtime = active.runtime
    SequenceHeading(runtime)
    SequenceStatus(runtime, active.state, displayTime, modifier) {
        active.next?.let { UpcomingStep(it.occurrence, it.activity.name) }
    }
    val current = active.current
    if (current != null) {
        CurrentStep(
            runtime,
            current.occurrence,
            current.activity,
            displayTime.forRuntime(runtime)?.mainClock(displayTime.now),
        )
    } else if (active.state == DailyActiveSequenceState.RUNNING_CURRENT ||
        active.state == DailyActiveSequenceState.PAUSED_CURRENT
    ) {
        Text(stringResource(R.string.daily_timing_unavailable))
    }
}

@Composable
private fun CurrentNotes(active: DailyActive.Sequence) {
    val runtime = active.runtime
    ActivePauseNote(runtime)
    active.current?.let { current ->
        val comment = runtime.stepComments[current.occurrence.id] ?: current.activity.shortComment
        comment?.takeIf(String::isNotBlank)?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
    }
}

@Composable
private fun ActiveSequenceCard(
    active: DailyActive.Sequence,
    state: DailyPresentationState,
    onAction: (DailyAction) -> Unit,
    displayTime: DisplayTime,
    onExpandSequence: (SequenceExecutionId) -> Unit,
) {
    val runtime = active.runtime
    var editNote by remember(runtime.execution.id) { mutableStateOf(false) }
    val finish = rememberPausedEnd(active, state.commandInFlight, onAction)
    val status = sequenceStateDescription(active.state)
    val editComment = { editNote = true }
    if (editNote) SequenceNote(runtime) { editNote = false }
    RecordList(
        modifier =
            Modifier
                .clip(CardDefaults.shape)
                .testTag("daily-expand-sequence")
                .semantics {
                    stateDescription = status
                }.contextKey(editComment.takeUnless { state.commandInFlight })
                .combinedClickable(
                    enabled = !state.commandInFlight,
                    onClick = { onExpandSequence(runtime.execution.id) },
                    onLongClickLabel = stringResource(R.string.live_comment),
                    onLongClick = editComment,
                ),
        style = RecordStyle.ACTIVE,
    ) {
        SequenceReadout(active, displayTime, modifier = Modifier.describedByParent())
        val current = active.current
        val id = current?.occurrence?.id
        StepControls(
            active.state,
            id,
            !state.commandInFlight,
            StepCommands(
                pause = { onAction(DailyAction.PauseSequence) },
                resume = { onAction(DailyAction.ResumeSequence) },
                finish = finish,
                next = { onAction(DailyAction.StartNextSequenceStep) },
                complete = { if (id != null) onAction(DailyAction.CompleteCurrentSequenceStep(id)) },
            ),
        )
        SequenceTimes(runtime, displayTime)
        CurrentNotes(active)
        if (current != null) {
            runtime.currentChild?.let {
                LiveFieldSummary(ActiveActivityRuntime(runtime.session, it, current.activity))
            }
        }
        NextStep(active)
        SequenceDayTimeline(active)
        runtime.snapshot.shortComment
            ?.takeIf(
                String::isNotBlank,
            )?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        SequenceFields(runtime)
    }
}

@Composable
private fun rememberPausedEnd(
    active: DailyActive.Sequence,
    busy: Boolean,
    onAction: (DailyAction) -> Unit,
): () -> Unit {
    val runtime = active.runtime
    val target = RuntimeDisplayIdentity.capture(runtime)
    var confirming by remember(target) { mutableStateOf(false) }
    val finish = { onAction(DailyAction.EndPausedSequence(target)) }
    if (confirming && !busy) {
        SequenceEndConfirmation(runtime.snapshot.name, true, { confirming = false }) {
            if (confirming) {
                confirming = false
                finish()
            }
        }
    }
    return {
        if (runtime.snapshot.settings.confirmEarlyEnd) confirming = true else finish()
    }
}

@Composable
private fun NextStep(active: DailyActive.Sequence) {
    if (active.current == null) return
    active.next?.let { UpcomingStep(it.occurrence, it.activity.name, afterCurrent = true) }
}

@Composable
private fun PlannedSection(
    plans: List<DailyPlan>,
    zone: java.time.ZoneId?,
    onExecute: (PlanActionIdentity) -> Unit,
) {
    SectionHeading(stringResource(R.string.daily_planned))
    if (plans.isEmpty()) {
        EmptySection(R.string.daily_no_plans)
    } else {
        PlanRows(
            plans.map { it.asPlanRow() },
            zone,
            isMutating = false,
            onAction = null,
            onExecute = { onExecute(it.plan.actionIdentity()) },
        )
    }
}

@Composable
private fun CompletedSection(
    completed: List<CompletedHistoryRoot>,
    onAdd: () -> Unit,
    onMore: (Int) -> Unit,
) {
    AdaptiveActionRow(label = { SectionHeading(stringResource(R.string.daily_completed)) }) {
        if (!LocalDayGroups.current.selecting) AddRecordButton(onAdd)
    }
    if (completed.isNotEmpty()) {
        RecordList {
            androidx.compose.runtime.key(
                completed.firstOrNull()?.primaryLocalDate,
            ) { GroupedHistory(completed, onMore) }
        }
    }
}

@Composable
private fun AddRecordButton(onClick: () -> Unit) {
    LifeTracingTextButton(onClick) { Text(stringResource(R.string.day_add_record)) }
}

@Composable
internal fun CompletedRow(
    root: CompletedHistoryRoot,
    modifier: Modifier = Modifier,
    select: (() -> Unit)? = null,
    hold: (() -> Unit)? = null,
    check: ToggleableState? = null,
) {
    val openActivity = LocalOpenCompletedActivity.current
    val openSequence = LocalOpenCompletedSequence.current
    val tag =
        when (root) {
            is CompletedActivityHistoryRoot -> "daily-history-activity-" + root.executionId.value
            is CompletedSequenceHistoryRoot -> "daily-history-sequence-" + root.executionId.value
        }
    Row(
        modifier.fillMaxWidth().testTag(tag).contextKey(hold).combinedClickable(
            onClick =
                select ?: {
                    when (root) {
                        is CompletedActivityHistoryRoot -> openActivity(root.executionId)
                        is CompletedSequenceHistoryRoot -> openSequence(root.executionId)
                    }
                },
            onLongClickLabel = hold?.let { stringResource(R.string.record_group_select) },
            onLongClick = hold,
        ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HistoryCheck(check)
        val padding = if (check == null) Modifier else Modifier.padding(end = MaterialTheme.spacing.small)
        CompletedContent(root, padding)
    }
}

@Composable
private fun EmptySection(id: Int) =
    Text(
        stringResource(id),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )

@Composable
private fun SequenceFields(runtime: com.alexandr5476.lifetracing.domain.ActiveSequenceRuntime) {
    val values = runtime.execution.values.associateBy { it.snapshotFieldId }
    runtime.snapshot.fields.sortedBy { it.position }.forEach { field ->
        val display =
            when (val value = values[field.id]) {
                is NumberSequenceExecutionValue ->
                    listOfNotNull(
                        formatLauncherNumber(value.scaledValue, field.displayPrecision),
                        field.unit,
                    ).joinToString(" ")
                is TextSequenceExecutionValue -> value.value
                is CategorySequenceExecutionValue ->
                    field.categoryOptions.single { it.id == value.optionId }.let {
                        it.localLabelOverride
                            ?: it.labelAtCreation
                    }
                null -> return@forEach
            }
        Text(
            "${field.localNameOverride ?: field.nameAtCreation} · $display",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
