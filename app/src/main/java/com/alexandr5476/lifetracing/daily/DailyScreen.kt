@file:Suppress("FunctionNaming", "LongMethod", "LongParameterList", "MagicNumber", "TooManyFunctions")

package com.alexandr5476.lifetracing.daily

import android.os.SystemClock
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActiveActivityRuntime
import com.alexandr5476.lifetracing.domain.ActiveSessionState
import com.alexandr5476.lifetracing.domain.ActivityExecutionFieldValue
import com.alexandr5476.lifetracing.domain.CategorySequenceExecutionValue
import com.alexandr5476.lifetracing.domain.CompletedActivityHistoryRoot
import com.alexandr5476.lifetracing.domain.CompletedHistoryRoot
import com.alexandr5476.lifetracing.domain.CompletedSequenceHistoryRoot
import com.alexandr5476.lifetracing.domain.DailyActive
import com.alexandr5476.lifetracing.domain.DailyActiveSequenceState
import com.alexandr5476.lifetracing.domain.DailyPlan
import com.alexandr5476.lifetracing.domain.NumberSequenceExecutionValue
import com.alexandr5476.lifetracing.domain.PlanActionIdentity
import com.alexandr5476.lifetracing.domain.PlanEntryStatus
import com.alexandr5476.lifetracing.domain.SequenceExecutionId
import com.alexandr5476.lifetracing.domain.TextSequenceExecutionValue
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.domain.actionIdentity
import com.alexandr5476.lifetracing.domain.wallElapsed
import com.alexandr5476.lifetracing.launcher.formatLauncherNumber
import com.alexandr5476.lifetracing.plan.PlanRows
import com.alexandr5476.lifetracing.plan.asPlanRow
import com.alexandr5476.lifetracing.ui.components.CompletedContent
import com.alexandr5476.lifetracing.ui.components.LifeTracingAccessibleTargets
import com.alexandr5476.lifetracing.ui.components.LifeTracingPrimaryButton
import com.alexandr5476.lifetracing.ui.components.LifeTracingSecondaryButton
import com.alexandr5476.lifetracing.ui.components.PendingScreenRead
import com.alexandr5476.lifetracing.ui.components.PrimaryTab
import com.alexandr5476.lifetracing.ui.components.PrimaryTabs
import com.alexandr5476.lifetracing.ui.components.RecordList
import com.alexandr5476.lifetracing.ui.components.RecordStyle
import com.alexandr5476.lifetracing.ui.components.calendarDateLabel
import com.alexandr5476.lifetracing.ui.components.contextKey
import com.alexandr5476.lifetracing.ui.durationText
import com.alexandr5476.lifetracing.ui.spokenDuration
import com.alexandr5476.lifetracing.ui.theme.spacing
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.math.BigDecimal
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
private fun LiveEditorIfOpen(
    runtime: ActiveActivityRuntime?,
    save: SaveLiveDetails,
    replace: (ActiveActivityRuntime) -> Unit,
    close: () -> Unit,
) {
    runtime?.let {
        LiveActivityDialog(it, save, {
            close()
            replace(it)
        }, close)
    }
}

internal typealias SaveLiveDetails =
    suspend (ActiveActivityRuntime, String?, List<ActivityExecutionFieldValue>, String?) -> Unit

private val LocalOpenCompleted = staticCompositionLocalOf<(CompletedHistoryRoot) -> Unit> { {} }
private val LocalEditActive = staticCompositionLocalOf<(ActiveActivityRuntime) -> Unit> { {} }

@Composable
fun DailyRoute(
    controller: DailyController,
    onStartActivity: () -> Unit = {},
    onLibrary: () -> Unit = {},
    onPlan: () -> Unit = {},
    onOpenCompleted: (CompletedHistoryRoot) -> Unit = {},
    onSaveLive: SaveLiveDetails = { _, _, _, _ -> },
    onReplace: (ActiveActivityRuntime) -> Unit = {},
    onStatistics: () -> Unit = {},
    onSettings: () -> Unit = {},
    onAddRecord: (LocalDate) -> Unit = {},
    onSchedule: (LocalDate) -> Unit = {},
    onExpandSequence: (SequenceExecutionId) -> Unit = {},
    onExecutePlan: (PlanActionIdentity) -> Unit = {},
    isRouteVisible: Boolean = true,
    settingsModifier: Modifier = Modifier,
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
        onLibrary = { admit(onLibrary) },
        onPlan = { admit(onPlan) },
        onOpenCompleted = { value -> admit { onOpenCompleted(value) } },
        onSaveLive = onSaveLive,
        onAddRecord = { value -> admit { onAddRecord(value) } },
        onSchedule = { value -> admit { onSchedule(value) } },
        onReplace = { value -> admit { onReplace(value) } },
        onStatistics = { admit(onStatistics) },
        onSettings = { admit(onSettings) },
        onExpandSequence = { value -> admit { onExpandSequence(value) } },
        onExecutePlan = { value -> admit { onExecutePlan(value) } },
        isRouteVisible = isRouteVisible && !inputCovered,
        settingsModifier = settingsModifier,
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
    onLibrary: () -> Unit = {},
    onPlan: () -> Unit = {},
    onOpenCompleted: (CompletedHistoryRoot) -> Unit = {},
    onSaveLive: SaveLiveDetails = { _, _, _, _ -> },
    onReplace: (ActiveActivityRuntime) -> Unit = {},
    onStatistics: () -> Unit = {},
    onSettings: () -> Unit = {},
    onAddRecord: (LocalDate) -> Unit = {},
    onSchedule: (LocalDate) -> Unit = {},
    onExpandSequence: (SequenceExecutionId) -> Unit = {},
    onExecutePlan: (PlanActionIdentity) -> Unit = {},
    isRouteVisible: Boolean = true,
    settingsModifier: Modifier = Modifier,
) {
    var editing by remember { mutableStateOf<ActiveActivityRuntime?>(null) }
    LiveEditorIfOpen(editing, onSaveLive, onReplace) { editing = null }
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
    val groups = rememberDayGroups(state.selectedDate)
    androidx.activity.compose.BackHandler(isRouteVisible && groups.selecting, groups::reset)
    val focusRecovery = rememberDailyFocusRecovery(state.selectedDate, isRouteVisible, canonical)
    CompositionLocalProvider(
        LocalDayGroups provides groups,
        LocalOpenCompleted provides onOpenCompleted,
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
                                    displayElapsedRealtimeMs,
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
                    PrimaryTabs(PrimaryTab.DAY, settingsModifier) { tab ->
                        when (tab) {
                            PrimaryTab.DAY -> Unit
                            PrimaryTab.SETTINGS -> onSettings()
                            PrimaryTab.PLAN -> onPlan()
                            PrimaryTab.STATISTICS -> onStatistics()
                            PrimaryTab.LIBRARY -> onLibrary()
                        }
                    }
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
    GroupEditor(groups) { onAction(DailyAction.HistoryChanged) }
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
        TextButton(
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
            IconButton(
                onClick = { onAction(DailyAction.PreviousDay) },
                modifier =
                    Modifier.focusRequester(landingFocus).semantics {
                        contentDescription = previous
                        traversalIndex = 1f
                    },
            ) { Text("\u2039", modifier = Modifier.clearAndSetSemantics {}) }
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
                    modifier =
                        Modifier
                            .heightIn(min = LocalMinimumInteractiveComponentSize.current)
                            .clickable(onClickLabel = chooseDate) { choosingDate = true }
                            .padding(vertical = MaterialTheme.spacing.medium)
                            .semantics {
                                heading()
                                contentDescription = dateContext
                            },
                )
            }
            IconButton(
                onClick = { onAction(DailyAction.NextDay) },
                modifier =
                    Modifier.semantics {
                        contentDescription = next
                        traversalIndex = 2f
                    },
            ) { Text("\u203A", modifier = Modifier.clearAndSetSemantics {}) }
            if (relation != DailyDateRelation.TODAY) {
                IconButton(onClick = { onAction(DailyAction.Today) }) {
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
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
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
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.onTertiaryContainer,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun DailyContent(
    state: DailyPresentationState,
    daily: com.alexandr5476.lifetracing.domain.DailyRead,
    onAction: (DailyAction) -> Unit,
    displayElapsedRealtimeMs: Long?,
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
                    ActiveSection(it, state, onAction, displayElapsedRealtimeMs, onExpandSequence)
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
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.day_empty),
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    AddRecordButton { onAddRecord(state.selectedDate) }
                }
            } else {
                if (plans.isNotEmpty()) planned()
                completed()
            }
        }
        DailyDateRelation.FUTURE -> {
            planned()
            TextButton(onClick = { onSchedule(state.selectedDate) }) { Text(stringResource(R.string.plan_add)) }
        }
    }
}

@Composable
private fun ActiveSection(
    active: DailyActive,
    state: DailyPresentationState,
    onAction: (DailyAction) -> Unit,
    displayElapsedRealtimeMs: Long?,
    onExpandSequence: (SequenceExecutionId) -> Unit,
) {
    when (active) {
        is DailyActive.Activity -> ActiveActivityCard(active, state, onAction, displayElapsedRealtimeMs)
        is DailyActive.Sequence ->
            ActiveSequenceCard(active, state, onAction, displayElapsedRealtimeMs, onExpandSequence)
    }
}

@Composable
private fun ActiveActivityCard(
    active: DailyActive.Activity,
    state: DailyPresentationState,
    onAction: (DailyAction) -> Unit,
    displayElapsedRealtimeMs: Long?,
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
        LiveCardHeader(runtime.snapshot.name, runtime.execution.startedAt, runtime.execution.originalZoneId)
        if (runtime.snapshot.timeTrackingMode == TimeTrackingMode.STOPWATCH) {
            Text(stringResource(R.string.day_active_time), style = MaterialTheme.typography.labelMedium)
        }
        val baseline = state.runtimeDisplayBaseline
        val tick = displayTick(baseline, displayElapsedRealtimeMs)
        LiveActivityValue(runtime.snapshot, baseline, tick)
        if (runtime.execution.pauses.isNotEmpty()) {
            baseline?.let {
                val wall = it.wallElapsed(tick)
                if (wall != it.activeElapsed(tick)) WallTime(wall)
            }
        }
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
        runtime.snapshot.shortComment?.let {
            Text(it, color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.bodyMedium)
        }
        LiveFieldSummary(runtime)
        ActivityPauseTimeline(runtime, state.runtimeDisplayBaseline?.currentPauseElapsed(tick))
    }
}

@Composable
internal fun LiveActivityTiming(
    active: DailyActive.Activity,
    baseline: com.alexandr5476.lifetracing.domain.RuntimeDisplayBaseline?,
    displayElapsedRealtimeMs: Long? = null,
) {
    val runtime = active.runtime
    LiveCardHeader(runtime.snapshot.name, runtime.execution.startedAt, runtime.execution.originalZoneId)
    if (runtime.session.state == ActiveSessionState.PAUSED) {
        val now = displayTick(baseline, displayElapsedRealtimeMs)
        CurrentPauseClock(baseline, now)
    }
    LiveActivityValue(
        runtime.snapshot,
        baseline,
        displayElapsedRealtimeMs,
    )
}

@Composable
internal fun LiveSequenceTiming(
    active: DailyActive.Sequence,
    baseline: com.alexandr5476.lifetracing.domain.RuntimeDisplayBaseline?,
    displayElapsedRealtimeMs: Long? = null,
) {
    val runtime = active.runtime
    val elapsedNow = displayTick(baseline, displayElapsedRealtimeMs)
    LiveCardHeader(runtime.snapshot.name, runtime.execution.startedAt, runtime.execution.originalZoneId) {
        baseline?.wallElapsed(elapsedNow)?.let { duration ->
            val description = stringResource(R.string.daily_sequence_total, spokenDuration(duration))
            Text(
                durationText(duration),
                Modifier.semantics {
                    contentDescription = description
                },
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
    when (active.state) {
        DailyActiveSequenceState.RUNNING_CURRENT,
        DailyActiveSequenceState.PAUSED_CURRENT,
        -> {
            CurrentSequenceContent(active, baseline, elapsedNow)
            active.current?.let { current ->
                (runtime.stepComments[current.occurrence.id] ?: current.activity.shortComment)?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium)
                }
            }
            NextStep(active)
        }
        DailyActiveSequenceState.WAITING_NEXT -> {
            NextStep(active)
        }
        DailyActiveSequenceState.RUNNING_TRANSITION_COUNTDOWN,
        DailyActiveSequenceState.PAUSED_TRANSITION_COUNTDOWN,
        -> {
            TransitionSequenceContent(baseline, elapsedNow)
            NextStep(active)
        }
    }
    SequencePauseInfo(runtime, baseline, elapsedNow)
}

@Composable
private fun LiveActivityValue(
    snapshot: com.alexandr5476.lifetracing.domain.ActivityConfigSnapshot,
    baseline: com.alexandr5476.lifetracing.domain.RuntimeDisplayBaseline?,
    displayElapsedRealtimeMs: Long?,
) {
    val elapsedNow = displayTick(baseline, displayElapsedRealtimeMs)
    val value =
        when {
            baseline == null -> stringResource(R.string.daily_timing_unavailable)
            snapshot.timeTrackingMode == TimeTrackingMode.STOPWATCH ->
                stopwatchText(baseline.activeElapsed(elapsedNow), snapshot.settings.showSeconds)
            else -> timerText(baseline, elapsedNow)
        }
    val description = activityTimingDescription(snapshot, baseline, elapsedNow, currentStep = false)
    Text(
        text = value,
        style = MaterialTheme.typography.displaySmall,
        textAlign = androidx.compose.ui.text.style.TextAlign.Start,
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = description },
    )
}

@Composable
private fun ActiveSequenceCard(
    active: DailyActive.Sequence,
    state: DailyPresentationState,
    onAction: (DailyAction) -> Unit,
    displayElapsedRealtimeMs: Long?,
    onExpandSequence: (SequenceExecutionId) -> Unit,
) {
    val runtime = active.runtime
    var editNote by remember(runtime.execution.id) { mutableStateOf(false) }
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
        val baseline = state.runtimeDisplayBaseline
        val tick = displayTick(baseline, displayElapsedRealtimeMs)
        LiveCardHeader(runtime.snapshot.name, runtime.execution.startedAt, runtime.execution.originalZoneId)
        val showTotal = remember(active) { active.showSeparateWallClock() }
        if (showTotal) {
            baseline?.wallElapsed(tick)?.let { WallTime(it) }
        }
        SequenceControls(active, state.commandInFlight, onAction)
        if (active.current == null &&
            (
                active.state == DailyActiveSequenceState.RUNNING_CURRENT ||
                    active.state == DailyActiveSequenceState.PAUSED_CURRENT
            )
        ) {
            Text(stringResource(R.string.daily_timing_unavailable))
        }
        if (active.state == DailyActiveSequenceState.RUNNING_TRANSITION_COUNTDOWN ||
            active.state == DailyActiveSequenceState.PAUSED_TRANSITION_COUNTDOWN
        ) {
            TransitionSequenceContent(baseline, tick)
        }
        SequenceDayTimeline(active, baseline?.currentPauseElapsed(tick)) {
            CurrentSequenceContent(active, baseline, tick, labelActiveTime = true)
            active.current?.let { current ->
                val comment = runtime.stepComments[current.occurrence.id] ?: current.activity.shortComment
                comment?.takeIf(String::isNotBlank)?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                runtime.currentChild?.let {
                    LiveFieldSummary(
                        ActiveActivityRuntime(runtime.session, it, current.activity),
                    )
                }
            }
        }
        runtime.snapshot.shortComment
            ?.takeIf(
                String::isNotBlank,
            )?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        SequenceFields(runtime)
    }
}

@Composable
private fun WallTime(total: Duration) {
    val description = stringResource(R.string.daily_sequence_total, spokenDuration(total))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
        Text(stringResource(R.string.day_wall_time), style = MaterialTheme.typography.labelMedium)
        Text(
            durationText(total),
            Modifier.semantics { contentDescription = description },
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

@Composable
private fun sequenceStateDescription(state: DailyActiveSequenceState): String =
    stringResource(
        when (state) {
            DailyActiveSequenceState.RUNNING_CURRENT -> R.string.daily_sequence_running_current
            DailyActiveSequenceState.PAUSED_CURRENT -> R.string.daily_sequence_paused_current
            DailyActiveSequenceState.WAITING_NEXT -> R.string.daily_waiting
            DailyActiveSequenceState.RUNNING_TRANSITION_COUNTDOWN -> R.string.daily_sequence_running_transition
            DailyActiveSequenceState.PAUSED_TRANSITION_COUNTDOWN -> R.string.daily_sequence_paused_transition
        },
    )

@Composable
private fun CurrentSequenceContent(
    active: DailyActive.Sequence,
    baseline: com.alexandr5476.lifetracing.domain.RuntimeDisplayBaseline?,
    elapsedNow: Long,
    labelActiveTime: Boolean = false,
) {
    val current = active.current
    if (current == null) {
        Text(stringResource(R.string.daily_timing_unavailable), style = MaterialTheme.typography.headlineSmall)
        return
    }
    val currentDescription =
        stringResource(
            R.string.daily_current_occurrence,
            current.occurrence.runtimePosition.toLong() + 1,
            current.activity.name,
        )
    Text(
        current.activity.name,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.semantics { contentDescription = currentDescription },
    )

    if (labelActiveTime && current.activity.timeTrackingMode == TimeTrackingMode.STOPWATCH) {
        Text(stringResource(R.string.day_active_time), style = MaterialTheme.typography.labelMedium)
    }
    val value =
        when {
            current.activity.timeTrackingMode == TimeTrackingMode.NO_LIVE_TRACKING ->
                current.activity.mainValueText() ?: stringResource(R.string.daily_no_live_current_step)
            baseline == null -> stringResource(R.string.daily_timing_unavailable)
            current.activity.timeTrackingMode == TimeTrackingMode.STOPWATCH ->
                baseline.currentStepStopwatchElapsed(elapsedNow)?.let {
                    stopwatchText(it, current.activity.settings.showSeconds)
                }
                    ?: stringResource(R.string.daily_timing_unavailable)
            active.runtime.currentChild == null -> stringResource(R.string.daily_timing_unavailable)
            else -> timerText(baseline, elapsedNow)
        }
    val description =
        activityTimingDescription(
            current.activity,
            baseline.takeIf {
                current.activity.timeTrackingMode != TimeTrackingMode.TIMER || active.runtime.currentChild != null
            },
            elapsedNow,
            currentStep = true,
        )
    Text(
        value,
        style = MaterialTheme.typography.headlineSmall,
        modifier = Modifier.semantics { contentDescription = description },
    )
}

@Composable
private fun TransitionSequenceContent(
    baseline: com.alexandr5476.lifetracing.domain.RuntimeDisplayBaseline?,
    elapsedNow: Long,
) {
    Text(stringResource(R.string.daily_transition_countdown), style = MaterialTheme.typography.labelLarge)
    val description =
        stringResource(
            R.string.daily_countdown_remaining,
            baseline?.transitionCountdownRemaining(elapsedNow)?.let { spokenDuration(it) }
                ?: stringResource(R.string.daily_timing_unavailable),
        )
    Text(
        baseline?.transitionCountdownRemaining(elapsedNow)?.let(::durationText)
            ?: stringResource(R.string.daily_timing_unavailable),
        modifier = Modifier.semantics { contentDescription = description },
        style = MaterialTheme.typography.headlineSmall,
    )
}

@Composable
private fun NextStep(active: DailyActive.Sequence) {
    active.next?.let {
        Text(
            stringResource(R.string.daily_next_step, it.activity.name),
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun SequenceControls(
    active: DailyActive.Sequence,
    commandInFlight: Boolean,
    onAction: (DailyAction) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
        when (active.state) {
            DailyActiveSequenceState.RUNNING_CURRENT -> {
                LifeTracingSecondaryButton(
                    onClick = { onAction(DailyAction.PauseSequence) },
                    enabled = !commandInFlight,
                ) { Text(stringResource(R.string.daily_pause)) }
                active.current?.let { current ->
                    LifeTracingPrimaryButton(
                        onClick = {
                            onAction(DailyAction.CompleteCurrentSequenceStep(current.occurrence.id))
                        },
                        enabled = !commandInFlight,
                    ) { Text(stringResource(R.string.daily_complete_step)) }
                }
            }
            DailyActiveSequenceState.PAUSED_CURRENT,
            DailyActiveSequenceState.PAUSED_TRANSITION_COUNTDOWN,
            ->
                LifeTracingPrimaryButton(
                    onClick = { onAction(DailyAction.ResumeSequence) },
                    enabled = !commandInFlight,
                ) { Text(stringResource(R.string.daily_resume)) }
            DailyActiveSequenceState.WAITING_NEXT ->
                LifeTracingPrimaryButton(
                    onClick = { onAction(DailyAction.StartNextSequenceStep) },
                    enabled = !commandInFlight,
                ) { Text(stringResource(R.string.daily_start_next)) }
            DailyActiveSequenceState.RUNNING_TRANSITION_COUNTDOWN ->
                LifeTracingSecondaryButton(
                    onClick = { onAction(DailyAction.PauseSequence) },
                    enabled = !commandInFlight,
                ) { Text(stringResource(R.string.daily_pause)) }
        }
    }
}

@Composable
private fun PlannedSection(
    plans: List<DailyPlan>,
    zone: java.time.ZoneId?,
    onExecute: (PlanActionIdentity) -> Unit,
) {
    SectionTitle(R.string.daily_planned)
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
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SectionTitle(R.string.daily_completed)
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
    TextButton(onClick) { Text(stringResource(R.string.day_add_record)) }
}

@Composable
internal fun CompletedRow(
    root: CompletedHistoryRoot,
    modifier: Modifier = Modifier,
    select: (() -> Unit)? = null,
    hold: (() -> Unit)? = null,
    check: ToggleableState? = null,
) {
    val open = LocalOpenCompleted.current
    val tag =
        when (root) {
            is CompletedActivityHistoryRoot -> "daily-history-activity-" + root.executionId.value
            is CompletedSequenceHistoryRoot -> "daily-history-sequence-" + root.executionId.value
        }
    Row(
        modifier.fillMaxWidth().testTag(tag).contextKey(hold).combinedClickable(
            onClick = select ?: { open(root) },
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
private fun SectionTitle(id: Int) =
    Text(
        text = stringResource(id),
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.semantics { heading() },
    )

@Composable
private fun EmptySection(id: Int) =
    Text(
        stringResource(id),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )

@Composable
private fun activityTimingDescription(
    snapshot: com.alexandr5476.lifetracing.domain.ActivityConfigSnapshot,
    baseline: com.alexandr5476.lifetracing.domain.RuntimeDisplayBaseline?,
    elapsedNow: Long,
    currentStep: Boolean,
): String {
    val unavailable = stringResource(R.string.daily_timing_unavailable)
    val value =
        when (snapshot.timeTrackingMode) {
            TimeTrackingMode.NO_LIVE_TRACKING ->
                stringResource(
                    R.string.daily_no_live_value,
                    snapshot.mainValueText() ?: stringResource(R.string.daily_no_main_value),
                )
            TimeTrackingMode.STOPWATCH -> {
                val elapsed =
                    if (currentStep) {
                        baseline?.currentStepStopwatchElapsed(elapsedNow)
                    } else {
                        baseline?.activeElapsed(elapsedNow)
                    }
                stringResource(
                    R.string.daily_stopwatch_elapsed,
                    elapsed?.let { spokenDuration(it, snapshot.settings.showSeconds) } ?: unavailable,
                )
            }
            TimeTrackingMode.TIMER -> stringResource(R.string.daily_timer_value, spokenTimerValue(baseline, elapsedNow))
        }

    return if (currentStep) stringResource(R.string.daily_current_step, value) else value
}

@Composable
private fun spokenTimerValue(
    baseline: com.alexandr5476.lifetracing.domain.RuntimeDisplayBaseline?,
    elapsedNow: Long,
): String {
    if (baseline == null) return stringResource(R.string.daily_timing_unavailable)
    val remaining = baseline.timerRemaining(elapsedNow)
    val overtime = baseline.timerOvertime(elapsedNow)
    return when {
        remaining != null && !remaining.isZero ->
            stringResource(R.string.daily_remaining, spokenDuration(remaining))
        overtime != null && !overtime.isZero -> stringResource(R.string.daily_overtime, spokenDuration(overtime))
        remaining == null && overtime == null -> stringResource(R.string.daily_timing_unavailable)
        else -> stringResource(R.string.daily_timer_complete)
    }
}

@Composable
private fun displayTick(
    baseline: com.alexandr5476.lifetracing.domain.RuntimeDisplayBaseline?,
    displayElapsedRealtimeMs: Long?,
): Long {
    if (displayElapsedRealtimeMs != null) return displayElapsedRealtimeMs
    var now by remember(baseline) { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(baseline) {
        if (baseline != null) {
            while (isActive) {
                delay(1_000)
                now = SystemClock.elapsedRealtime()
            }
        }
    }
    return now
}

@Composable
private fun timerText(
    baseline: com.alexandr5476.lifetracing.domain.RuntimeDisplayBaseline,
    elapsedNow: Long,
): String {
    val remaining = baseline.timerRemaining(elapsedNow)
    if (remaining != null && !remaining.isZero) return stringResource(R.string.daily_remaining, durationText(remaining))
    val overtime = baseline.timerOvertime(elapsedNow)
    return if (overtime != null && !overtime.isZero) {
        stringResource(R.string.daily_overtime, durationText(overtime))
    } else {
        stringResource(R.string.daily_timer_complete)
    }
}

@Composable
internal fun localizedTime(time: LocalTime): String {
    val locale = LocalConfiguration.current.locales[0]
    return remember(time, locale) {
        DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).format(time)
    }
}

private fun stopwatchText(
    value: Duration,
    showSeconds: Boolean,
): String =
    if (showSeconds) {
        durationText(value)
    } else {
        val minutes = value.seconds.coerceAtLeast(0) / 60
        "%d:%02d".format(minutes / 60, minutes % 60)
    }

private fun com.alexandr5476.lifetracing.domain.ActivityConfigSnapshot.mainValueText(): String? =
    fields
        .singleOrNull { it.isMainValue }
        ?.let { field ->
            field.defaultNumberScaled?.let { value ->
                BigDecimal.valueOf(value, 3).stripTrailingZeros().toPlainString() +
                    field.unit?.let { " $it" }.orEmpty()
            }
        }

@Composable
private fun CurrentPauseClock(
    baseline: com.alexandr5476.lifetracing.domain.RuntimeDisplayBaseline?,
    now: Long,
) {
    baseline?.currentPauseElapsed(now)?.let {
        Text(stringResource(R.string.live_pause_clock, durationText(it)), style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun SequencePauseInfo(
    runtime: com.alexandr5476.lifetracing.domain.ActiveSequenceRuntime,
    baseline: com.alexandr5476.lifetracing.domain.RuntimeDisplayBaseline?,
    elapsedNow: Long,
) {
    if (runtime.session.state == ActiveSessionState.PAUSED) {
        CurrentPauseClock(baseline, elapsedNow)
        runtime.execution.intervals.singleOrNull { it.endedAt == null }?.comment?.let {
            Text(stringResource(R.string.live_pause_comment) + " · " + it)
        }
    }
}

@Composable
private fun LiveCardHeader(
    title: String,
    start: java.time.Instant?,
    zone: java.time.ZoneId,
    trailing: @Composable () -> Unit = {},
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        trailing()
    }
    start?.let {
        Surface(
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.09f),
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ) {
            Text(
                stringResource(R.string.day_started_at, localizedTime(it.atZone(zone).toLocalTime())),
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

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
                null -> stringResource(R.string.field_unanswered)
            }
        Text(
            "${field.localNameOverride ?: field.nameAtCreation} · $display",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
