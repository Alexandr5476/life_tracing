@file:Suppress("LongParameterList", "MaxLineLength", "TooManyFunctions")

package com.alexandr5476.lifetracing

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.alexandr5476.lifetracing.daily.DailyAction
import com.alexandr5476.lifetracing.daily.DailyRoute
import com.alexandr5476.lifetracing.daily.SaveLiveDetails
import com.alexandr5476.lifetracing.domain.ActivityExecutionStatistics
import com.alexandr5476.lifetracing.domain.CompletedActivityHistoryRoot
import com.alexandr5476.lifetracing.domain.CompletedSequenceHistoryRoot
import com.alexandr5476.lifetracing.domain.PlanActionIdentity
import com.alexandr5476.lifetracing.domain.PlanTarget
import com.alexandr5476.lifetracing.domain.SequenceExecutionId
import com.alexandr5476.lifetracing.domain.StatisticsPeriod
import com.alexandr5476.lifetracing.domain.StatisticsSeriesId
import com.alexandr5476.lifetracing.editor.ActivityTemplateEditorRoute
import com.alexandr5476.lifetracing.editor.ActivityTemplateEditorRouteSessionOwner
import com.alexandr5476.lifetracing.editor.ActivityTemplateEditorTarget
import com.alexandr5476.lifetracing.editor.SequenceTemplateEditorRoute
import com.alexandr5476.lifetracing.editor.SequenceTemplateEditorRouteSessionOwner
import com.alexandr5476.lifetracing.editor.SequenceTemplateEditorTarget
import com.alexandr5476.lifetracing.history.ActivityHistoryDetailRoute
import com.alexandr5476.lifetracing.history.ActivityHistoryMutationRouteSessionOwner
import com.alexandr5476.lifetracing.history.HistoryAction
import com.alexandr5476.lifetracing.history.HistoryControllerOwner
import com.alexandr5476.lifetracing.history.HistoryRoute
import com.alexandr5476.lifetracing.history.ManualActivityEntryRoute
import com.alexandr5476.lifetracing.history.ManualActivityEntryRouteSession
import com.alexandr5476.lifetracing.history.ManualActivityEntryRouteSessionOwner
import com.alexandr5476.lifetracing.history.ManualEntryCommand
import com.alexandr5476.lifetracing.history.SequenceHistoryDetailRoute
import com.alexandr5476.lifetracing.history.SequenceHistoryMutationRouteSessionOwner
import com.alexandr5476.lifetracing.launcher.LauncherCommandState
import com.alexandr5476.lifetracing.launcher.LauncherCommit
import com.alexandr5476.lifetracing.launcher.StartActivityRoute
import com.alexandr5476.lifetracing.launcher.StartActivityRouteSessionOwner
import com.alexandr5476.lifetracing.library.LibraryControllerOwner
import com.alexandr5476.lifetracing.library.LibraryRoute
import com.alexandr5476.lifetracing.live.ExpandedLiveSequenceRoute
import com.alexandr5476.lifetracing.live.ExpandedLiveSequenceRouteSessionOwner
import com.alexandr5476.lifetracing.plan.PlanControllerOwner
import com.alexandr5476.lifetracing.plan.PlanExecutionCommandState
import com.alexandr5476.lifetracing.plan.PlanExecutionOrigin
import com.alexandr5476.lifetracing.plan.PlanExecutionRoute
import com.alexandr5476.lifetracing.plan.PlanExecutionRouteSession
import com.alexandr5476.lifetracing.plan.PlanExecutionRouteSessionOwner
import com.alexandr5476.lifetracing.plan.PlanRoute
import com.alexandr5476.lifetracing.runtime.ActivityRuntimeAuthorization
import com.alexandr5476.lifetracing.runtime.RuntimeAuthorizationController
import com.alexandr5476.lifetracing.runtime.RuntimeNotificationIntents
import com.alexandr5476.lifetracing.runtime.TimerNotificationOfferHost
import com.alexandr5476.lifetracing.runtime.timerOfferInputBoundary
import com.alexandr5476.lifetracing.settings.ArchivedTemplatesRoute
import com.alexandr5476.lifetracing.settings.SettingsRoute
import com.alexandr5476.lifetracing.settings.rememberSettingsBackGesture
import com.alexandr5476.lifetracing.settings.rememberSettingsPresentation
import com.alexandr5476.lifetracing.statistics.StatisticsControllerOwner
import com.alexandr5476.lifetracing.statistics.StatisticsIdentityKey
import com.alexandr5476.lifetracing.statistics.StatisticsRoute
import com.alexandr5476.lifetracing.statistics.StatisticsSeriesDetailController
import com.alexandr5476.lifetracing.statistics.StatisticsSeriesDetailRoute
import com.alexandr5476.lifetracing.statistics.StatisticsSeriesDetailRouteSession
import com.alexandr5476.lifetracing.statistics.StatisticsSeriesDetailRouteSessionOwner
import com.alexandr5476.lifetracing.ui.appearance.AppearancePreferences
import com.alexandr5476.lifetracing.ui.appearance.AppearancePreferencesRepository
import com.alexandr5476.lifetracing.ui.appearance.LifeTracingAppearance
import com.alexandr5476.lifetracing.ui.components.PrimaryTab
import com.alexandr5476.lifetracing.ui.components.PrimaryTabs
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

class MainActivity : AppCompatActivity() {
    private val appearancePreferences by lazy { AppearancePreferencesRepository(applicationContext) }
    internal val startActivityRouteSessions by lazy {
        ViewModelProvider(this)[StartActivityRouteSessionOwner::class.java]
    }
    internal val activityTemplateEditorRouteSessions by lazy {
        ViewModelProvider(this)[ActivityTemplateEditorRouteSessionOwner::class.java]
    }
    internal val sequenceTemplateEditorRouteSessions by lazy {
        ViewModelProvider(this)[SequenceTemplateEditorRouteSessionOwner::class.java]
    }
    internal val libraryControllerOwner by lazy {
        ViewModelProvider(this)[LibraryControllerOwner::class.java]
    }
    internal val expandedLiveSequenceRouteSessions by lazy {
        ViewModelProvider(this)[ExpandedLiveSequenceRouteSessionOwner::class.java]
    }
    internal val planControllerOwner by lazy { ViewModelProvider(this)[PlanControllerOwner::class.java] }
    internal val planExecutionRouteSessions by lazy {
        ViewModelProvider(this)[PlanExecutionRouteSessionOwner::class.java]
    }
    internal val historyControllerOwner by lazy { ViewModelProvider(this)[HistoryControllerOwner::class.java] }
    internal val statisticsControllerOwner by lazy { ViewModelProvider(this)[StatisticsControllerOwner::class.java] }
    internal val statisticsSeriesDetailRouteSessions by lazy {
        ViewModelProvider(this)[StatisticsSeriesDetailRouteSessionOwner::class.java]
    }
    internal val manualActivityEntryRouteSessions by lazy {
        ViewModelProvider(this)[ManualActivityEntryRouteSessionOwner::class.java]
    }
    internal val activityHistoryMutationRouteSessions by lazy {
        ViewModelProvider(this)[ActivityHistoryMutationRouteSessionOwner::class.java]
    }
    internal val sequenceHistoryMutationRouteSessions by lazy {
        ViewModelProvider(this)[SequenceHistoryMutationRouteSessionOwner::class.java]
    }

    private var heldTouch = false

    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
            heldTouch =
                com.alexandr5476.lifetracing.ui.components.ScreenReadFrames
                    .holding(window.decorView)
        }
        return heldTouch || super.dispatchTouchEvent(event)
    }

    internal val notificationVisits by lazy { ViewModelProvider(this)[NotificationVisits::class.java] }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == RuntimeNotificationIntents.OPEN) notificationVisits.request()
    }

    private lateinit var runtimeAuthorization: ActivityRuntimeAuthorization
    private val timerOfferContinuity by lazy { ViewModelProvider(this)[TimerOfferContinuity::class.java] }

    internal val timerAuthorizationAccess
        get() = runtimeAuthorization.controller.timerAccess

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null &&
            intent?.action == RuntimeNotificationIntents.OPEN
        ) {
            notificationVisits.request()
        }
        runtimeAuthorization =
            (application as? LifeTracingApplication)?.createRuntimeAuthorization(this, savedInstanceState)
                ?: ActivityRuntimeAuthorization(this, savedInstanceState)
        showContent(runtimeAuthorization.controller)
    }

    internal fun showContent(authorization: RuntimeAuthorizationController) {
        setContent {
            val stored by appearancePreferences.preferences
                .collectAsState<AppearancePreferences, AppearancePreferences?>(
                    initial = null,
                )
            com.alexandr5476.lifetracing.ui.components
                .PendingScreenRead(stored == null)
            val appearance = stored ?: return@setContent
            val lightBars =
                !com.alexandr5476.lifetracing.ui.appearance.resolveDarkTheme(
                    appearance.themeMode,
                    isSystemInDarkTheme(),
                )
            androidx.compose.runtime.SideEffect {
                androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = lightBars
                    isAppearanceLightNavigationBars = lightBars
                }
            }
            LifeTracingApp(
                appearance,
                appearanceRepository = appearancePreferences,
                runtimeAuthorization = authorization,
                startActivityRouteSessions = startActivityRouteSessions,
                activityTemplateEditorRouteSessions = activityTemplateEditorRouteSessions,
                sequenceTemplateEditorRouteSessions = sequenceTemplateEditorRouteSessions,
                libraryControllerOwner = libraryControllerOwner,
                expandedLiveSequenceRouteSessions = expandedLiveSequenceRouteSessions,
                planControllerOwner = planControllerOwner,
                planExecutionRouteSessions = planExecutionRouteSessions,
                historyControllerOwner = historyControllerOwner,
                statisticsControllerOwner = statisticsControllerOwner,
                statisticsSeriesDetailRouteSessions = statisticsSeriesDetailRouteSessions,
                manualActivityEntryRouteSessions = manualActivityEntryRouteSessions,
                activityHistoryMutationRouteSessions = activityHistoryMutationRouteSessions,
                sequenceHistoryMutationRouteSessions = sequenceHistoryMutationRouteSessions,
                timerOfferContinuity = timerOfferContinuity,
            )
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        runtimeAuthorization.saveState(outState)
    }
}

// The data transaction has committed. Report a scheduling failure without resubmitting the edit.
@Suppress("TooGenericExceptionCaught")
private suspend fun notifyEditedRuntime(
    graph: LifeTracingRuntimeGraph,
    controller: com.alexandr5476.lifetracing.daily.DailyController,
) {
    try {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { graph.coordinator.onRuntimeStateChanged() }
    } catch (cancel: kotlinx.coroutines.CancellationException) {
        throw cancel
    } catch (failure: Exception) {
        controller.onCommittedCoordinationFailure(failure.message.orEmpty())
    }
}

/** Navigation identity only: Daily has no domain identifier. */
@Serializable
data object DailyRoot : NavKey

internal sealed interface TimerOfferRoute {
    data object Setup : TimerOfferRoute

    data object Daily : TimerOfferRoute

    data class Expanded(
        val id: SequenceExecutionId,
    ) : TimerOfferRoute
}

/** Navigation identity only: one launcher exists for one entry on the Daily-owned stack. */
@Serializable
data object StartActivityRoot : NavKey

/** Navigation identity only: Library reads its canonical catalog on entry. */
@Serializable
data object LibraryRoot : NavKey

@Serializable
data object SettingsRoot : NavKey

@Serializable
data object ArchivedTemplatesRoot : NavKey

@Serializable
data object PlanRoot : NavKey

@Serializable data object HistoryRoot : NavKey

@Serializable data object StatisticsRoot : NavKey

@Serializable data class StatisticsSeriesDetailRoot(
    val seriesId: String,
) : NavKey

@Serializable data object ManualActivityEntryRoot : NavKey

@Serializable data class ActivityHistoryDetailRoot(
    val executionId: String,
) : NavKey

@Serializable data class SequenceHistoryDetailRoot(
    val executionId: String,
) : NavKey

@Serializable
data class PlanExecutionRoot(
    val identity: List<String?>,
    val origin: String,
) : NavKey

@Serializable
data object NewActivityTemplateEditor : NavKey

@Serializable
data class ExistingActivityTemplateEditor(
    val id: String,
) : NavKey

@Serializable data object NewSequenceTemplateEditor : NavKey

@Serializable data class ExistingSequenceTemplateEditor(
    val id: String,
) : NavKey

@Serializable data class ExpandedLiveSequenceRoot(
    val executionId: String,
) : NavKey

internal val dailyInitialBackStack: List<NavKey> = listOf(DailyRoot)

@Composable
@Suppress("CyclomaticComplexMethod", "FunctionNaming", "LongMethod")
internal fun LifeTracingApp(
    appearance: AppearancePreferences = AppearancePreferences(),
    systemIsDark: Boolean = isSystemInDarkTheme(),
    appearanceRepository: AppearancePreferencesRepository? = null,
    startActivityRouteSessions: StartActivityRouteSessionOwner? = null,
    activityTemplateEditorRouteSessions: ActivityTemplateEditorRouteSessionOwner? = null,
    sequenceTemplateEditorRouteSessions: SequenceTemplateEditorRouteSessionOwner? = null,
    libraryControllerOwner: LibraryControllerOwner? = null,
    expandedLiveSequenceRouteSessions: ExpandedLiveSequenceRouteSessionOwner? = null,
    planControllerOwner: PlanControllerOwner? = null,
    planExecutionRouteSessions: PlanExecutionRouteSessionOwner? = null,
    historyControllerOwner: HistoryControllerOwner? = null,
    statisticsControllerOwner: StatisticsControllerOwner? = null,
    statisticsSeriesDetailRouteSessions: StatisticsSeriesDetailRouteSessionOwner? = null,
    manualActivityEntryRouteSessions: ManualActivityEntryRouteSessionOwner? = null,
    activityHistoryMutationRouteSessions: ActivityHistoryMutationRouteSessionOwner? = null,
    sequenceHistoryMutationRouteSessions: SequenceHistoryMutationRouteSessionOwner? = null,
    runtimeAuthorization: RuntimeAuthorizationController? = null,
    timerOfferContinuity: TimerOfferContinuity = remember { TimerOfferContinuity() },
) {
    LifeTracingAppearance(
        appearance = appearance,
        systemIsDark = systemIsDark,
    ) {
        NavigationColumn {
            val context = LocalContext.current
            // This is the sole production acquisition point for the lazily-owned controller.
            val runtimeGraph =
                remember(context.applicationContext) {
                    LifeTracingRuntimeGraph.from(context.applicationContext)
                }
            val controller = runtimeGraph.dailyController
            val feedback = remember { SnackbarHostState() }
            val feedbackScope = rememberCoroutineScope()
            val recorded = stringResource(R.string.history_recorded)

            fun confirmHistory() {
                feedbackScope.launch { feedback.showSnackbar(recorded) }
            }
            val savedBackStack = rememberNavBackStack(dailyInitialBackStack.single())
            val backStack =
                remember(savedBackStack, runtimeAuthorization, timerOfferContinuity) {
                    val app = context.applicationContext as? LifeTracingApplication
                    val authorization = runtimeAuthorization
                    TimerOfferNavigation(
                        savedBackStack,
                        runtimeAuthorization,
                        timerOfferContinuity,
                        dailyDateContext = { controller.dateContext },
                        ownsActivity = { authorization != null && app?.ownsTimerAuthorization(authorization) == true },
                        refreshDailyDateContext = controller::refreshDateContext,
                    )
                }
            val navigationLifecycle = LocalLifecycleOwner.current.lifecycle
            val activity = LocalActivity.current
            // The replacement wrapper can have equal destinations while owning a different controller.
            DisposableEffect(backStack, runtimeAuthorization, navigationLifecycle, activity) {
                backStack.attach { (activity as? MainActivity)?.notificationVisits?.cancelPending() }
                val stopObservingDate = controller.observeDateContext(backStack::dailyDateChanged)
                val observer =
                    LifecycleEventObserver { _, event ->
                        when (event) {
                            Lifecycle.Event.ON_STOP -> {
                                if (activity?.isChangingConfigurations != true) backStack.endForegroundVisit()
                            }
                            Lifecycle.Event.ON_START -> {
                                if (backStack.visit.route == TimerOfferRoute.Daily) controller.refreshDateContext()
                            }
                            else -> Unit
                        }
                    }
                navigationLifecycle.addObserver(observer)
                onDispose {
                    stopObservingDate()
                    navigationLifecycle.removeObserver(observer)
                    backStack.detach(recreating = activity?.isChangingConfigurations == true)
                }
            }
            LaunchedEffect(backStack) { backStack.removeAll { it === HistoryRoot } }
            val libraryOwner = libraryControllerOwner ?: remember { LibraryControllerOwner() }
            val launcherSessions = startActivityRouteSessions ?: remember { StartActivityRouteSessionOwner() }
            val editorSessions =
                activityTemplateEditorRouteSessions ?: remember { ActivityTemplateEditorRouteSessionOwner() }
            val sequenceEditorSessions =
                sequenceTemplateEditorRouteSessions ?: remember { SequenceTemplateEditorRouteSessionOwner() }
            val expandedSequenceSessions =
                expandedLiveSequenceRouteSessions ?: remember { ExpandedLiveSequenceRouteSessionOwner() }
            val planOwner = planControllerOwner ?: remember { PlanControllerOwner() }
            val planExecutionSessions =
                planExecutionRouteSessions ?: remember { PlanExecutionRouteSessionOwner() }
            val historyOwner = historyControllerOwner ?: remember { HistoryControllerOwner() }
            val statisticsOwner = statisticsControllerOwner ?: remember { StatisticsControllerOwner() }
            val statisticsDetailSessions =
                statisticsSeriesDetailRouteSessions ?: remember { StatisticsSeriesDetailRouteSessionOwner() }
            val manualEntrySessions =
                manualActivityEntryRouteSessions ?: remember { ManualActivityEntryRouteSessionOwner() }
            val activityHistorySessions =
                activityHistoryMutationRouteSessions ?: remember { ActivityHistoryMutationRouteSessionOwner() }
            val sequenceHistorySessions =
                sequenceHistoryMutationRouteSessions ?: remember { SequenceHistoryMutationRouteSessionOwner() }
            val refreshActivityHistory: () -> Unit = {
                historyOwner.get(runtimeGraph::createHistoryController).dispatch(HistoryAction.Refresh)
                controller.dispatch(com.alexandr5476.lifetracing.daily.DailyAction.Retry)
            }

            fun ownsManualEntry(session: ManualActivityEntryRouteSession): Boolean =
                backStack.lastOrNull() == ManualActivityEntryRoot && manualEntrySessions.activeSession === session

            fun completeManualEntry(session: ManualActivityEntryRouteSession) {
                if (!ownsManualEntry(session)) return
                session.deliverCommitted {
                    manualEntrySessions.release(session)
                    backStack.completeManualActivityEntry {
                        refreshActivityHistory()
                        confirmHistory()
                    }
                }
            }

            val planVisible = backStack.lastOrNull() is PlanRoot
            DisposableEffect(planOwner, planVisible) {
                planOwner.onRouteVisibilityChanged(planVisible)
                onDispose { planOwner.onRouteVisibilityChanged(false) }
            }
            val closeExpanded: (String) -> Unit = { expectedExecutionId ->
                expandedSequenceSessions.release(
                    com.alexandr5476.lifetracing.domain
                        .SequenceExecutionId(expectedExecutionId),
                )
                backStack.removeExpandedLiveSequence(expectedExecutionId)
            }
            val closePlanExecution: (PlanExecutionRouteSession) -> Unit = { session ->
                planExecutionSessions.release(session)
                backStack.removePlanExecution(session.expectedIdentity, session.origin)
            }
            val reloadPlanExecutionOrigin: (PlanExecutionRouteSession) -> Unit = { session ->
                when (session.origin) {
                    PlanExecutionOrigin.DAILY ->
                        controller.dispatch(com.alexandr5476.lifetracing.daily.DailyAction.Retry)
                    PlanExecutionOrigin.PLAN -> Unit // Returning to Plan admits one fresh visible read.
                }
                closePlanExecution(session)
            }

            // Durability is established by the route controller. Only a matching live result
            // may carry a timer permission opportunity across the transition to Day.
            fun finishStart(
                setup: TimerOfferVisit,
                result: LauncherCommit,
                restoreMismatch: Boolean = false,
                release: () -> Unit,
            ) {
                val source = setup.destination ?: return
                val offer =
                    runtimeGraph.timerNotificationOpportunity?.state?.value?.takeIf {
                        val start = it.start
                        !restoreMismatch &&
                            result.isLive &&
                            when (result) {
                                is LauncherCommit.Activity -> start?.activityExecutionId == result.executionId
                                is LauncherCommit.Sequence -> start?.sequenceExecutionId == result.executionId
                            }
                    }
                backStack.bridgeAcceptedStart(setup, offer) {
                    backStack.completeStartActivity(result.isLive, source) {
                        release()
                        if (result.isLive) {
                            controller.revealActiveToday()
                        } else {
                            controller.dispatch(
                                if (source is PlanExecutionRoot) DailyAction.Retry else DailyAction.Today,
                            )
                            confirmHistory()
                        }
                        if (source === StartActivityRoot) libraryOwner.refreshIfInitialized()
                    }
                }
            }

            fun completePlanExecution(
                session: PlanExecutionRouteSession,
                result: LauncherCommit,
                restoring: Boolean = false,
            ) {
                val setup = backStack.visit
                if (!backStack.owns(setup) || planExecutionSessions.activeSession !== session) return
                val route = setup.destination as? PlanExecutionRoot
                if (route == null || (!restoring && !route.matches(session))) return
                (
                    session.controller.state.value.command as?
                        PlanExecutionCommandState.CommittedCoordinationFailure
                )?.let { controller.onCommittedCoordinationFailure(it.message) }
                finishStart(setup, result, restoreMismatch = restoring) { planExecutionSessions.release(session) }
            }
            val normalizeMismatchedPlanExecution: (PlanExecutionRouteSession) -> Unit = { session ->
                session.exitPolicy.requestExit(
                    session.controller,
                    {
                        planExecutionSessions.release(session)
                        backStack.normalizeRestoredPlanExecution()
                    },
                    { completePlanExecution(session, it, restoring = true) },
                )
            }
            val saveLive: SaveLiveDetails = { runtime, comment, values, pauseComment ->
                runtimeGraph.saveLiveDetails(runtime, comment, values, pauseComment)
                controller.dispatch(DailyAction.Retry)
                notifyEditedRuntime(runtimeGraph, controller)
            }
            val displayedRoute = backStack.lastOrNull()
            val timerVisit = backStack.visit
            val displayingSettings = displayedRoute.isSettingsRoute()
            val ownsSettingsRoute = remember(displayedRoute) { { backStack.lastOrNull() === displayedRoute } }
            val settingsPresentation = rememberSettingsPresentation(displayingSettings, ownsSettingsRoute)
            val settingsBackGesture = rememberSettingsBackGesture(settingsPresentation, displayingSettings)
            var settingsVisit by rememberSaveable { mutableStateOf(0) }
            var archiveVisit by rememberSaveable { mutableStateOf(0) }
            val settingsFocus = remember { FocusRequester() }
            var returnToDailySettings by rememberSaveable { mutableStateOf(false) }
            val settingsBack: () -> Unit = {
                settingsPresentation.leave {
                    when (displayedRoute) {
                        SettingsRoot -> backStack.removeSettings()
                        ArchivedTemplatesRoot -> backStack.removeArchivedTemplates()
                        else -> Unit
                    }
                }
            }
            val displayedStatisticsSession = statisticsDetailSessions.activeSession
            val handleBack: () -> Unit = back@{
                if (backStack.visit.blockingInput) return@back
                val currentRoute = backStack.lastOrNull()
                if (displayingSettings || currentRoute.isSettingsRoute()) {
                    if (settingsBackGesture.allows(settingsPresentation)) settingsBack()
                    return@back
                }
                if (settingsBackGesture.startedOnSettings) {
                    settingsBackGesture.end()
                    return@back
                }
                if (displayedRoute !== currentRoute &&
                    (displayedRoute.isStatisticsRoute() || currentRoute.isStatisticsRoute())
                ) {
                    return@back
                }
                val expanded = backStack.lastOrNull() as? ExpandedLiveSequenceRoot
                val planExecution = backStack.lastOrNull() as? PlanExecutionRoot
                when {
                    backStack.lastOrNull() is ManualActivityEntryRoot -> {
                        val session = manualEntrySessions.activeSession
                        when (
                            session
                                ?.controller
                                ?.state
                                ?.value
                                ?.command
                        ) {
                            ManualEntryCommand.Committing -> Unit
                            is ManualEntryCommand.Committed -> completeManualEntry(session)
                            else -> {
                                session?.let(manualEntrySessions::release)
                                backStack.removeManualActivityEntry()
                            }
                        }
                    }
                    expanded != null -> closeExpanded(expanded.executionId)
                    planExecution != null -> {
                        val session = planExecutionSessions.activeSession
                        if (session == null) {
                            backStack.normalizeRestoredPlanExecution()
                        } else if (!planExecution.matches(session)) {
                            normalizeMismatchedPlanExecution(session)
                        } else if (session.controller.state.value.command ==
                            com.alexandr5476.lifetracing.plan.PlanExecutionCommandState.Stale
                        ) {
                            reloadPlanExecutionOrigin(session)
                        } else {
                            session.exitPolicy.requestExit(
                                session.controller,
                                { closePlanExecution(session) },
                                { completePlanExecution(session, it) },
                            )
                        }
                    }
                    backStack.lastOrNull() is PlanRoot -> backStack.removePlan()
                    backStack.lastOrNull() is HistoryRoot -> {
                        historyOwner.onRouteExited()
                        backStack.removeHistory()
                    }
                    backStack.lastOrNull() is StatisticsRoot -> {
                        if (displayedRoute === StatisticsRoot &&
                            navigationLifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                        ) {
                            statisticsOwner.onRouteExited()
                            backStack.removeStatistics()
                        }
                    }
                    backStack.lastOrNull() is StatisticsSeriesDetailRoot -> {
                        if (displayedRoute is StatisticsSeriesDetailRoot &&
                            navigationLifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                        ) {
                            if (displayedStatisticsSession?.expectedSeriesId?.value == displayedRoute.seriesId) {
                                backStack.handleStatisticsSeriesDetailBack(
                                    displayedRoute,
                                    displayedStatisticsSession,
                                    statisticsDetailSessions,
                                )
                            } else {
                                backStack.normalizeRestoredStatisticsSeriesDetail(
                                    displayedRoute,
                                    statisticsDetailSessions,
                                    displayedStatisticsSession,
                                )
                            }
                        }
                    }
                    backStack.lastOrNull() is ActivityHistoryDetailRoot -> {
                        backStack.handleActivityHistoryDetailBack(
                            (backStack.last() as ActivityHistoryDetailRoot).executionId,
                            activityHistorySessions,
                            refreshActivityHistory,
                        )
                    }
                    backStack.lastOrNull() is SequenceHistoryDetailRoot -> {
                        val route = backStack.last() as SequenceHistoryDetailRoot
                        backStack.handleSequenceHistoryDetailBack(
                            route.executionId,
                            sequenceHistorySessions,
                            refreshActivityHistory,
                        )
                    }
                    else -> backStack.removeLastOrNull()
                }
            }
            val entries =
                rememberDecoratedNavEntries(
                    backStack = backStack,
                    entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator()),
                    entryProvider =
                        entryProvider {
                            entry<DailyRoot> {
                                val foreground = LocalWindowInfo.current.isWindowFocused
                                val keyboard = LocalInputModeManager.current.inputMode == InputMode.Keyboard
                                val lifecycleState by navigationLifecycle.currentStateAsState()
                                val resumed = lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
                                val visible = backStack.lastOrNull() === DailyRoot
                                val activeVisit =
                                    remember {
                                        java.util.concurrent.atomic
                                            .AtomicBoolean(true)
                                    }
                                DisposableEffect(Unit) { onDispose { activeVisit.set(false) } }

                                fun ownsDay() =
                                    activeVisit.get() &&
                                        backStack.lastOrNull() === DailyRoot &&
                                        navigationLifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                                val covered = timerVisit.blockingInput
                                val inputAllowed =
                                    remember(timerVisit, timerVisit.inputGeneration, visible) {
                                        timerVisit.inputAdmission { visible && backStack.owns(timerVisit) }
                                    }
                                val canReturnFocus = visible && foreground && resumed && !covered
                                LaunchedEffect(canReturnFocus, returnToDailySettings, keyboard) {
                                    if (canReturnFocus && returnToDailySettings) {
                                        withFrameNanos { }
                                        if (backStack.lastOrNull() === DailyRoot) {
                                            if (!keyboard || settingsFocus.requestFocus()) returnToDailySettings = false
                                        }
                                    }
                                }
                                DailyRoute(
                                    controller = controller,
                                    isRouteVisible = visible,
                                    inputAllowed = inputAllowed,
                                    inputCovered = covered,
                                    onStartActivity = onStartActivity@{
                                        if (!ownsDay()) return@onStartActivity
                                        launcherSessions.acquire {
                                            runtimeGraph.createStartActivityController(
                                                libraryOwner::refreshIfInitialized,
                                            )
                                        }
                                        backStack.openStartActivity()
                                    },
                                    onAddRecord = { date ->
                                        if (ownsDay() && controller.dateContext.selectedDate == date) {
                                            manualEntrySessions.acquire {
                                                runtimeGraph
                                                    .createManualActivityEntryController(
                                                        date,
                                                    )
                                            }
                                            backStack.openManualActivityEntry()
                                        }
                                    },
                                    onSchedule = { date ->
                                        if (ownsDay() && controller.dateContext.selectedDate == date) {
                                            planOwner.scheduleOnNextEntry(date, runtimeGraph::createPlanController)
                                            backStack.openPlan()
                                        }
                                    },
                                    onOpenCompleted = onOpenCompleted@{ root ->
                                        if (!ownsDay()) return@onOpenCompleted
                                        when (root) {
                                            is CompletedActivityHistoryRoot ->
                                                backStack
                                                    .openActivityHistoryDetail(
                                                        root.executionId.value,
                                                    )
                                            is CompletedSequenceHistoryRoot ->
                                                backStack
                                                    .openSequenceHistoryDetail(
                                                        root.executionId.value,
                                                    )
                                        }
                                    },
                                    onReplace = onReplace@{ runtime ->
                                        if (!ownsDay()) return@onReplace
                                        launcherSessions.acquire {
                                            runtimeGraph
                                                .createStartActivityController(
                                                    libraryOwner::refreshIfInitialized,
                                                ).apply {
                                                    useForReplacement { command ->
                                                        runtimeGraph.replaceActivity(runtime.execution, command)
                                                    }
                                                }
                                        }
                                        backStack.openStartActivity()
                                    },
                                    onSaveLive = saveLive,
                                    onExpandSequence = onExpandSequence@{ executionId ->
                                        if (!ownsDay()) return@onExpandSequence
                                        expandedSequenceSessions.acquire(executionId) {
                                            runtimeGraph.createExpandedLiveSequenceController(executionId)
                                        }
                                        backStack.openExpandedLiveSequence(executionId.value)
                                    },
                                    onExecutePlan = onExecutePlan@{ identity ->
                                        if (!ownsDay()) return@onExecutePlan
                                        planExecutionSessions
                                            .acquire(identity, PlanExecutionOrigin.DAILY) {
                                                runtimeGraph.createPlanExecutionController(identity)
                                            }?.let { backStack.openPlanExecution(it.expectedIdentity, it.origin) }
                                    },
                                )
                            }
                            entry<SettingsRoot> {
                                val repository =
                                    appearanceRepository ?: remember(context.applicationContext) {
                                        AppearancePreferencesRepository(context.applicationContext)
                                    }
                                key(settingsVisit) {
                                    SettingsRoute(
                                        repository,
                                        runtimeAuthorization = runtimeAuthorization,
                                        appearanceMutations = runtimeGraph.appearanceMutations,
                                        isRouteVisible = displayedRoute === SettingsRoot,
                                        ownsRoute = settingsPresentation::isCurrent,
                                        onBack = settingsBack,
                                        onArchivedTemplates = {
                                            settingsPresentation.leave {
                                                archiveVisit += 1
                                                backStack.openArchivedTemplates()
                                            }
                                        },
                                    )
                                }
                            }
                            entry<ArchivedTemplatesRoot> {
                                // Re-entry may reuse the outgoing Navigation3 content for this singleton key.
                                key(archiveVisit) {
                                    ArchivedTemplatesRoute(
                                        restores = runtimeGraph.archivedRestores,
                                        isRouteVisible = displayedRoute === ArchivedTemplatesRoot,
                                        ownsRoute = settingsPresentation::isCurrent,
                                        onBack = settingsBack,
                                        onRestored = libraryOwner::refreshIfInitialized,
                                    )
                                }
                            }
                            entry<StartActivityRoot> {
                                val session = launcherSessions.activeSession
                                if (session == null) {
                                    LaunchedEffect(Unit) { backStack.normalizeRestoredStartActivity() }
                                } else {
                                    StartActivityRoute(
                                        session = session,
                                        isRouteVisible = backStack.lastOrNull() == StartActivityRoot,
                                        onCreateTemplate = {
                                            if (backStack.lastOrNull() === StartActivityRoot) {
                                                session.openActivity {
                                                    runtimeGraph.createActivityTemplateEditorController(
                                                        ActivityTemplateEditorTarget.New,
                                                    )
                                                }
                                            }
                                        },
                                        onCreateSequence = {
                                            if (backStack.lastOrNull() === StartActivityRoot) {
                                                session.openSequence {
                                                    runtimeGraph.createSequenceTemplateEditorController(
                                                        SequenceTemplateEditorTarget.New,
                                                    )
                                                }
                                            }
                                        },
                                        onBack = {
                                            if (backStack.lastOrNull() === StartActivityRoot &&
                                                launcherSessions.activeSession === session
                                            ) {
                                                launcherSessions.release(session)
                                                backStack.removeStartActivity()
                                            }
                                        },
                                        onCommitted = committed@{
                                            val setup = backStack.visit
                                            if (!backStack.owns(setup) ||
                                                setup.destination !== StartActivityRoot ||
                                                launcherSessions.activeSession !== session
                                            ) {
                                                return@committed
                                            }
                                            val result =
                                                when (val command = session.controller.state.value.command) {
                                                    is LauncherCommandState.Committed -> command.result
                                                    is LauncherCommandState.CommittedCoordinationFailure -> {
                                                        controller.onCommittedCoordinationFailure(command.message)
                                                        command.result
                                                    }
                                                    else -> return@committed
                                                }
                                            finishStart(setup, result) { launcherSessions.release(session) }
                                        },
                                    )
                                }
                            }
                            entry<LibraryRoot> {
                                val activeLibraryController = libraryOwner.get(runtimeGraph::createLibraryController)
                                LibraryRoute(
                                    controller = activeLibraryController,
                                    isRouteVisible = backStack.lastOrNull() == LibraryRoot,
                                    currentRouteVisible = { backStack.lastOrNull() == LibraryRoot },
                                    onBack = backStack::removeLibrary,
                                    onCreateActivity = {
                                        if (backStack.lastOrNull() == LibraryRoot) {
                                            editorSessions.acquire(ActivityTemplateEditorTarget.New) {
                                                runtimeGraph.createActivityTemplateEditorController(
                                                    ActivityTemplateEditorTarget.New,
                                                )
                                            }
                                            backStack.openNewActivityTemplateEditor()
                                        }
                                    },
                                    onCreateSequence = {
                                        if (backStack.lastOrNull() == LibraryRoot) {
                                            sequenceEditorSessions.acquire(SequenceTemplateEditorTarget.New) {
                                                runtimeGraph.createSequenceTemplateEditorController(
                                                    SequenceTemplateEditorTarget.New,
                                                )
                                            }
                                            backStack.openNewSequenceTemplateEditor()
                                        }
                                    },
                                    onOpenActivity = { id ->
                                        if (backStack.lastOrNull() == LibraryRoot) {
                                            val target = ActivityTemplateEditorTarget.Existing(id)
                                            editorSessions.acquire(target) {
                                                runtimeGraph.createActivityTemplateEditorController(target)
                                            }
                                            backStack.openExistingActivityTemplateEditor(id.value)
                                        }
                                    },
                                    onOpenSequence = { id ->
                                        if (backStack.lastOrNull() == LibraryRoot) {
                                            val target = SequenceTemplateEditorTarget.Existing(id)
                                            sequenceEditorSessions.acquire(target) {
                                                runtimeGraph.createSequenceTemplateEditorController(target)
                                            }
                                            backStack.openExistingSequenceTemplateEditor(id.value)
                                        }
                                    },
                                    onOptions = { id ->
                                        if (backStack.lastOrNull() === LibraryRoot) {
                                            val session =
                                                launcherSessions.acquire {
                                                    runtimeGraph.createStartActivityController(
                                                        libraryOwner::refreshIfInitialized,
                                                    )
                                                }
                                            session.openOptions(id)
                                            backStack.openStartActivity()
                                        }
                                    },
                                    onQuickStart = { id ->
                                        if (backStack.lastOrNull() == LibraryRoot) {
                                            val session =
                                                launcherSessions.acquire {
                                                    runtimeGraph.createStartActivityController(
                                                        libraryOwner::refreshIfInitialized,
                                                    )
                                                }
                                            session.primeInitialSelection(id)
                                            backStack.openStartActivity()
                                        }
                                    },
                                )
                            }
                            entry<PlanRoot> {
                                val planController = planOwner.get(runtimeGraph::createPlanController)
                                PlanRoute(
                                    planController,
                                    isRouteVisible = backStack.lastOrNull() == PlanRoot,
                                    ownsRoute = { backStack.lastOrNull() == PlanRoot },
                                    onBack = backStack::removePlan,
                                    onExecute = { identity ->
                                        planExecutionSessions
                                            .acquire(identity, PlanExecutionOrigin.PLAN) {
                                                runtimeGraph.createPlanExecutionController(identity)
                                            }?.let { backStack.openPlanExecution(it.expectedIdentity, it.origin) }
                                    },
                                )
                            }
                            entry<HistoryRoot> {
                                val historyController = historyOwner.get(runtimeGraph::createHistoryController)
                                HistoryRoute(
                                    historyController,
                                    isRouteVisible = backStack.lastOrNull() == HistoryRoot,
                                    ownsRoute = { backStack.lastOrNull() == HistoryRoot },
                                    onBack = {
                                        historyOwner.onRouteExited()
                                        backStack.removeHistory()
                                    },
                                    onAddCompletedActivity = {
                                        manualEntrySessions.acquire(runtimeGraph::createManualActivityEntryController)
                                        backStack.openManualActivityEntry()
                                    },
                                    onOpenActivity = { root ->
                                        backStack.openActivityHistoryDetail(root.executionId.value)
                                    },
                                    onOpenSequence = { root ->
                                        backStack.openSequenceHistoryDetail(root.executionId.value)
                                    },
                                )
                            }
                            entry<StatisticsRoot> {
                                val visible = backStack.lastOrNull() === StatisticsRoot
                                val statisticsController =
                                    statisticsOwner.controllerForRoute(
                                        visible,
                                        runtimeGraph::createStatisticsController,
                                    )
                                        ?: return@entry
                                val ownsRoute = {
                                    backStack.lastOrNull() === StatisticsRoot &&
                                        statisticsOwner.owns(statisticsController)
                                }
                                StatisticsRoute(
                                    controller = statisticsController,
                                    isRouteVisible = visible,
                                    ownsRoute = ownsRoute,
                                    returnFocus = statisticsOwner.returnFocus,
                                    onOpenSeries = { seriesId, initialPeriod ->
                                        if (ownsRoute()) {
                                            backStack.openStatisticsSeriesDetail(
                                                seriesId,
                                                initialPeriod,
                                                statisticsDetailSessions,
                                                runtimeGraph::createStatisticsSeriesDetailController,
                                            )
                                        }
                                    },
                                    onBack = {
                                        if (ownsRoute()) {
                                            statisticsOwner.onRouteExited()
                                            backStack.removeStatistics()
                                        }
                                    },
                                )
                            }
                            entry<StatisticsSeriesDetailRoot> { route ->
                                val visible = backStack.lastOrNull() === route
                                val retainedSession = statisticsDetailSessions.activeSession
                                val session = retainedSession?.takeIf { it.expectedSeriesId.value == route.seriesId }
                                if (session == null) {
                                    if (visible) {
                                        LaunchedEffect(StatisticsIdentityKey(route), retainedSession) {
                                            backStack.normalizeRestoredStatisticsSeriesDetail(
                                                route,
                                                statisticsDetailSessions,
                                                retainedSession,
                                            )
                                        }
                                    }
                                } else {
                                    StatisticsSeriesDetailRoute(
                                        session.controller,
                                        isRouteVisible = visible,
                                        ownsRoute = {
                                            backStack.ownsStatisticsSeriesDetail(
                                                route,
                                                session,
                                                statisticsDetailSessions,
                                            )
                                        },
                                    ) {
                                        backStack.handleStatisticsSeriesDetailBack(
                                            route,
                                            session,
                                            statisticsDetailSessions,
                                        )
                                    }
                                }
                            }
                            entry<ActivityHistoryDetailRoot> { route ->
                                // NavDisplay can recompose an outgoing entry after Back released its session.
                                if (route !in backStack) return@entry
                                val executionId =
                                    com.alexandr5476.lifetracing.domain
                                        .ActivityExecutionId(route.executionId)
                                val session =
                                    activityHistorySessions.acquire(executionId) {
                                        runtimeGraph.createActivityHistoryDetailController(
                                            executionId,
                                        )
                                    }
                                ActivityHistoryDetailRoute(
                                    session,
                                    isRouteVisible = backStack.lastOrNull() == route,
                                    ownsRoute = {
                                        backStack.lastOrNull() == route &&
                                            activityHistorySessions.activeSession === session
                                    },
                                    onBack = {
                                        backStack.handleActivityHistoryDetailBack(
                                            route.executionId,
                                            activityHistorySessions,
                                            refreshActivityHistory,
                                        )
                                    },
                                    onRefresh = refreshActivityHistory,
                                    onDeleted = {
                                        if (backStack.lastOrNull() == route &&
                                            activityHistorySessions.activeSession === session
                                        ) {
                                            activityHistorySessions.release(session)
                                            backStack.removeActivityHistoryDetail(route.executionId)
                                        }
                                    },
                                )
                            }
                            entry<ManualActivityEntryRoot> {
                                if (ManualActivityEntryRoot !in backStack) return@entry
                                val session = manualEntrySessions.activeSession
                                if (session == null) {
                                    LaunchedEffect(Unit) { backStack.normalizeRestoredManualActivityEntry() }
                                } else {
                                    ManualActivityEntryRoute(
                                        session.controller,
                                        isRouteVisible = backStack.lastOrNull() == ManualActivityEntryRoot,
                                        ownsRoute = { ownsManualEntry(session) },
                                        onBack = {
                                            if (ownsManualEntry(session) &&
                                                !session.controller.state.value.blocksExit
                                            ) {
                                                manualEntrySessions.release(session)
                                                backStack.removeManualActivityEntry()
                                            }
                                        },
                                        onCommitted = { completeManualEntry(session) },
                                    )
                                }
                            }
                            entry<SequenceHistoryDetailRoot> { route ->
                                if (route !in backStack) return@entry
                                val executionId =
                                    com.alexandr5476.lifetracing.domain
                                        .SequenceExecutionId(route.executionId)
                                val session =
                                    sequenceHistorySessions.acquire(executionId) {
                                        runtimeGraph.createSequenceHistoryDetailController(
                                            executionId,
                                        )
                                    }
                                SequenceHistoryDetailRoute(
                                    session,
                                    isRouteVisible = backStack.lastOrNull() == route,
                                    ownsRoute = {
                                        backStack.lastOrNull() == route &&
                                            sequenceHistorySessions.activeSession === session
                                    },
                                    onBack = {
                                        backStack.handleSequenceHistoryDetailBack(
                                            route.executionId,
                                            sequenceHistorySessions,
                                            refreshActivityHistory,
                                            expectedSession = session,
                                        )
                                    },
                                    onRefresh = refreshActivityHistory,
                                )
                            }
                            entry<PlanExecutionRoot> { route ->
                                val session = planExecutionSessions.activeSession
                                if (session == null) {
                                    LaunchedEffect(Unit) { backStack.normalizeRestoredPlanExecution() }
                                } else if (!route.matches(session)) {
                                    LaunchedEffect(
                                        session.controller.state
                                            .collectAsState()
                                            .value,
                                    ) {
                                        normalizeMismatchedPlanExecution(session)
                                    }
                                } else {
                                    PlanExecutionRoute(
                                        session,
                                        isRouteVisible = backStack.lastOrNull() == route,
                                        onBack = { closePlanExecution(session) },
                                        onReloadOrigin = { reloadPlanExecutionOrigin(session) },
                                        onCommitted = { completePlanExecution(session, it) },
                                    )
                                }
                            }
                            entry<NewActivityTemplateEditor> {
                                val session = editorSessions.activeSession
                                if (session?.target != ActivityTemplateEditorTarget.New) {
                                    LaunchedEffect(Unit) { backStack.normalizeRestoredActivityTemplateEditor() }
                                } else {
                                    ActivityTemplateEditorRoute(
                                        session.controller,
                                        isRouteVisible = backStack.lastOrNull() == NewActivityTemplateEditor,
                                        onBack = {
                                            editorSessions.release(session)
                                            backStack.removeActivityTemplateEditor()
                                        },
                                        onCommitted = {
                                            session.exitPolicy.deliverCommitted {
                                                editorSessions.release(session)
                                                backStack.completeActivityTemplateEditor(
                                                    libraryOwner::refreshIfInitialized,
                                                )
                                            }
                                        },
                                    )
                                }
                            }
                            entry<ExistingActivityTemplateEditor> { route ->
                                val session = editorSessions.activeSession
                                val target =
                                    ActivityTemplateEditorTarget.Existing(
                                        com.alexandr5476.lifetracing.domain
                                            .ActivityTemplateId(route.id),
                                    )
                                if (session?.target != target) {
                                    LaunchedEffect(Unit) { backStack.normalizeRestoredActivityTemplateEditor() }
                                } else {
                                    ActivityTemplateEditorRoute(
                                        session.controller,
                                        isRouteVisible = backStack.lastOrNull() == route,
                                        onBack = {
                                            editorSessions.release(session)
                                            backStack.removeActivityTemplateEditor()
                                        },
                                        onCommitted = {
                                            session.exitPolicy.deliverCommitted {
                                                editorSessions.release(session)
                                                backStack.completeActivityTemplateEditor(
                                                    libraryOwner::refreshIfInitialized,
                                                )
                                            }
                                        },
                                    )
                                }
                            }
                            entry<NewSequenceTemplateEditor> {
                                val session = sequenceEditorSessions.activeSession
                                if (session?.target != SequenceTemplateEditorTarget.New) {
                                    LaunchedEffect(Unit) { backStack.normalizeRestoredSequenceTemplateEditor() }
                                } else {
                                    SequenceTemplateEditorRoute(
                                        session.controller,
                                        isRouteVisible =
                                            backStack.lastOrNull() == NewSequenceTemplateEditor,
                                        onBack = {
                                            sequenceEditorSessions.release(session)
                                            backStack.removeSequenceTemplateEditor()
                                        },
                                        onApplied = { generation ->
                                            session.deliverApplied(generation, libraryOwner::refreshIfInitialized)
                                        },
                                        onCommitted = {
                                            session.exitPolicy.deliverCommitted {
                                                sequenceEditorSessions.release(session)
                                                backStack.completeSequenceTemplateEditor(
                                                    libraryOwner::refreshIfInitialized,
                                                )
                                            }
                                        },
                                    )
                                }
                            }
                            entry<ExistingSequenceTemplateEditor> { route ->
                                val session = sequenceEditorSessions.activeSession
                                val target =
                                    SequenceTemplateEditorTarget.Existing(
                                        com.alexandr5476.lifetracing.domain
                                            .SequenceTemplateId(route.id),
                                    )
                                if (session?.target != target) {
                                    LaunchedEffect(Unit) { backStack.normalizeRestoredSequenceTemplateEditor() }
                                } else {
                                    SequenceTemplateEditorRoute(
                                        session.controller,
                                        isRouteVisible =
                                            backStack.lastOrNull() == route,
                                        onBack = {
                                            sequenceEditorSessions.release(session)
                                            backStack.removeSequenceTemplateEditor()
                                        },
                                        onApplied = { generation ->
                                            session.deliverApplied(generation, libraryOwner::refreshIfInitialized)
                                        },
                                        onCommitted = {
                                            session.exitPolicy.deliverCommitted {
                                                sequenceEditorSessions.release(session)
                                                backStack.completeSequenceTemplateEditor(
                                                    libraryOwner::refreshIfInitialized,
                                                )
                                            }
                                        },
                                    )
                                }
                            }
                            entry<ExpandedLiveSequenceRoot> { route ->
                                val executionId =
                                    com.alexandr5476.lifetracing.domain
                                        .SequenceExecutionId(route.executionId)
                                val session =
                                    remember(route.executionId) {
                                        expandedSequenceSessions.acquire(executionId) {
                                            runtimeGraph.createExpandedLiveSequenceController(executionId)
                                        }
                                    }
                                val close = { closeExpanded(route.executionId) }
                                val ownsExpandedRoute = {
                                    val ownsVisit = timerVisit.destination === route && backStack.owns(timerVisit)
                                    ownsVisit && expandedSequenceSessions.activeSession === session
                                }
                                val covered = timerVisit.blockingInput
                                val inputAllowed =
                                    remember(timerVisit, timerVisit.inputGeneration, route, session) {
                                        timerVisit.inputAdmission(ownsExpandedRoute)
                                    }
                                ExpandedLiveSequenceRoute(
                                    session.controller,
                                    onBack = close,
                                    onStale = {
                                        if (ownsExpandedRoute()) {
                                            val offer =
                                                runtimeGraph.timerNotificationOpportunity?.state?.value?.takeIf {
                                                    it.start?.sequenceExecutionId == executionId
                                                }
                                            backStack.bridgeAcceptedStart(timerVisit, offer, close)
                                        }
                                    },
                                    isRouteVisible = backStack.lastOrNull() === route,
                                    inputAllowed = inputAllowed,
                                    inputCovered = covered,
                                )
                            }
                        },
                )
            // All destinations share one input boundary and one tab bar. Replacing the bar on a
            // Day transition would invalidate the virtual node still focused by a screen reader.
            Column(
                Modifier.weight(1f).fillMaxSize().timerOfferInputBoundary(timerVisit.blockingInput, backStack),
            ) {
                // Keep saveable entries across navigation. A committed switch replaces the scene
                // immediately, before a released, outgoing editor or launcher can draw an empty frame.
                key(if (displayingSettings) SettingsRoot else displayedRoute) {
                    androidx.compose.runtime.CompositionLocalProvider(
                        com.alexandr5476.lifetracing.daily.LocalPreviewRuntime provides runtimeGraph.coordinator,
                        com.alexandr5476.lifetracing.daily.LocalGroupRepository provides
                            runtimeGraph.coordinator.preview,
                    ) {
                        Box(Modifier.weight(1f).fillMaxSize()) {
                            NavDisplay(
                                entries = entries,
                                modifier = Modifier.fillMaxSize(),
                                onBack = handleBack,
                                transitionSpec = { lifeTracingNavigationTransition() },
                                popTransitionSpec = { lifeTracingNavigationTransition() },
                                predictivePopTransitionSpec = { _ -> lifeTracingNavigationTransition() },
                            )
                            SnackbarHost(feedback, Modifier.align(Alignment.BottomCenter))
                        }
                    }
                }
                val tab =
                    when (displayedRoute) {
                        DailyRoot -> PrimaryTab.DAY
                        SettingsRoot -> PrimaryTab.SETTINGS
                        PlanRoot -> PrimaryTab.PLAN
                        StatisticsRoot -> PrimaryTab.STATISTICS
                        LibraryRoot -> PrimaryTab.LIBRARY
                        else -> null
                    }
                val conflictLauncher = launcherSessions.activeSession?.takeIf { displayedRoute === StartActivityRoot }
                val conflictPlan =
                    planExecutionSessions.activeSession?.takeIf {
                        (displayedRoute as? PlanExecutionRoot)?.matches(it) == true
                    }
                val conflictVisible =
                    conflictLauncher
                        ?.controller
                        ?.state
                        ?.collectAsState()
                        ?.value
                        ?.command is LauncherCommandState.Conflict ||
                        conflictPlan
                            ?.controller
                            ?.state
                            ?.collectAsState()
                            ?.value
                            ?.command is
                            PlanExecutionCommandState.Conflict
                if (tab != null || conflictVisible) {
                    val allowed =
                        timerVisit.inputAdmission {
                            backStack.lastOrNull() === displayedRoute &&
                                backStack.owns(timerVisit) &&
                                navigationLifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                        }
                    PrimaryTabs(tab, Modifier.focusRequester(settingsFocus)) { next ->
                        if (!allowed()) return@PrimaryTabs
                        if (conflictLauncher != null) {
                            if (launcherSessions.activeSession !== conflictLauncher ||
                                conflictLauncher.controller.state.value.command !is LauncherCommandState.Conflict
                            ) {
                                return@PrimaryTabs
                            }
                            launcherSessions.release(conflictLauncher)
                        }
                        if (conflictPlan != null) {
                            if (planExecutionSessions.activeSession !== conflictPlan ||
                                conflictPlan.controller.state.value.command !is PlanExecutionCommandState.Conflict
                            ) {
                                return@PrimaryTabs
                            }
                            planExecutionSessions.release(conflictPlan)
                        }
                        if (displayedRoute === StatisticsRoot) statisticsOwner.onRouteExited()
                        if (displayedRoute !== DailyRoot) backStack.removeAt(backStack.lastIndex)
                        if (conflictVisible) {
                            while (backStack.size > 1 && backStack.lastOrNull() !== DailyRoot) {
                                backStack.removeAt(backStack.lastIndex)
                            }
                        }
                        returnToDailySettings = next == PrimaryTab.SETTINGS && displayedRoute === DailyRoot
                        when (next) {
                            PrimaryTab.SETTINGS -> {
                                settingsVisit += 1
                                backStack.openSettings()
                            }
                            PrimaryTab.DAY -> Unit
                            PrimaryTab.PLAN -> backStack.openPlan()
                            PrimaryTab.LIBRARY -> backStack.openLibrary()
                            PrimaryTab.STATISTICS -> backStack.openStatistics()
                        }
                    }
                }
            }
            NotificationDestination(
                runtimeGraph,
                backStack,
                closeExpanded,
                statisticsOwner::onRouteExited,
                saveLive,
            )
            if (runtimeAuthorization != null) {
                TimerNotificationOfferHost(runtimeGraph, runtimeAuthorization, backStack, timerVisit)
            }
        }
    }
}

@Composable
@Suppress("FunctionNaming")
private fun NavigationColumn(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = androidx.compose.material3.MaterialTheme.colorScheme.background,
    ) {
        Column(Modifier.fillMaxSize().safeDrawingPadding(), content = content)
    }
}

internal fun MutableList<NavKey>.openStartActivity() {
    if (lastOrNull() !is StartActivityRoot) add(StartActivityRoot)
}

internal fun MutableList<NavKey>.removeStartActivity() {
    if (lastOrNull() is StartActivityRoot) removeAt(lastIndex)
}

internal fun MutableList<NavKey>.openSettings() {
    if (lastOrNull() !is SettingsRoot) add(SettingsRoot)
}

internal fun MutableList<NavKey>.removeSettings() {
    if (lastOrNull() is SettingsRoot) removeAt(lastIndex)
}

internal fun MutableList<NavKey>.openArchivedTemplates() {
    if (lastOrNull() is SettingsRoot) add(ArchivedTemplatesRoot)
}

internal fun MutableList<NavKey>.removeArchivedTemplates() {
    if (lastOrNull() is ArchivedTemplatesRoot) removeAt(lastIndex)
}

internal fun MutableList<NavKey>.openLibrary() {
    if (lastOrNull() !is LibraryRoot) add(LibraryRoot)
}

internal fun MutableList<NavKey>.removeLibrary() {
    if (lastOrNull() is LibraryRoot) removeAt(lastIndex)
}

internal fun MutableList<NavKey>.openPlan() {
    if (lastOrNull() !is PlanRoot) add(PlanRoot)
}

internal fun MutableList<NavKey>.removePlan() {
    if (lastOrNull() is PlanRoot) removeAt(lastIndex)
}

internal fun MutableList<NavKey>.openHistory() {
    if (lastOrNull() !is HistoryRoot) add(HistoryRoot)
}

internal fun MutableList<NavKey>.removeHistory() {
    if (lastOrNull() is HistoryRoot) removeAt(lastIndex)
}

internal fun MutableList<NavKey>.openStatistics() {
    if (lastOrNull() !is StatisticsRoot) add(StatisticsRoot)
}

private fun NavKey?.isStatisticsRoute(): Boolean = this is StatisticsRoot || this is StatisticsSeriesDetailRoot

private fun NavKey?.isSettingsRoute(): Boolean = this === SettingsRoot || this === ArchivedTemplatesRoot

internal fun MutableList<NavKey>.removeStatistics() {
    if (lastOrNull() is StatisticsRoot) removeAt(lastIndex)
}

internal fun MutableList<NavKey>.openStatisticsSeriesDetail(
    seriesId: StatisticsSeriesId,
    initialPeriod: StatisticsPeriod,
    sessions: StatisticsSeriesDetailRouteSessionOwner,
    create: (StatisticsSeriesId, StatisticsPeriod) -> StatisticsSeriesDetailController,
) {
    if (lastOrNull() !== StatisticsRoot || seriesId == ActivityExecutionStatistics.ONE_OFF_BUCKET_ID) return
    sessions.acquire(seriesId, initialPeriod, create)
    add(StatisticsSeriesDetailRoot(seriesId.value))
}

internal fun MutableList<NavKey>.normalizeRestoredStatisticsSeriesDetail(
    expectedRoute: StatisticsSeriesDetailRoot,
    sessions: StatisticsSeriesDetailRouteSessionOwner,
    observedSession: StatisticsSeriesDetailRouteSession?,
) {
    if (lastOrNull() !== expectedRoute || sessions.activeSession !== observedSession) return
    if (observedSession?.expectedSeriesId?.value == expectedRoute.seriesId) return
    observedSession?.let(sessions::release)
    removeAt(lastIndex)
}

internal fun List<NavKey>.ownsStatisticsSeriesDetail(
    expectedRoute: StatisticsSeriesDetailRoot,
    expectedSession: StatisticsSeriesDetailRouteSession,
    sessions: StatisticsSeriesDetailRouteSessionOwner,
): Boolean =
    lastOrNull() === expectedRoute &&
        sessions.activeSession === expectedSession &&
        expectedSession.expectedSeriesId.value == expectedRoute.seriesId

internal fun MutableList<NavKey>.handleStatisticsSeriesDetailBack(
    expectedRoute: StatisticsSeriesDetailRoot,
    expectedSession: StatisticsSeriesDetailRouteSession,
    sessions: StatisticsSeriesDetailRouteSessionOwner,
) {
    if (!ownsStatisticsSeriesDetail(expectedRoute, expectedSession, sessions)) return
    sessions.release(expectedSession)
    removeAt(lastIndex)
}

internal fun MutableList<NavKey>.openManualActivityEntry() {
    if (lastOrNull() !is ManualActivityEntryRoot) add(ManualActivityEntryRoot)
}

internal fun MutableList<NavKey>.removeManualActivityEntry() {
    if (lastOrNull() is ManualActivityEntryRoot) removeAt(lastIndex)
}

internal fun MutableList<NavKey>.completeManualActivityEntry(reloadHistory: () -> Unit) {
    if (lastOrNull() is ManualActivityEntryRoot) {
        reloadHistory()
        removeManualActivityEntry()
    }
}

internal fun MutableList<NavKey>.normalizeRestoredManualActivityEntry() = removeManualActivityEntry()

internal fun MutableList<NavKey>.openActivityHistoryDetail(executionId: String) {
    if (lastOrNull() !is ActivityHistoryDetailRoot) add(ActivityHistoryDetailRoot(executionId))
}

internal fun MutableList<NavKey>.removeActivityHistoryDetail(expectedExecutionId: String) {
    if ((lastOrNull() as? ActivityHistoryDetailRoot)?.executionId == expectedExecutionId) removeAt(lastIndex)
}

internal fun MutableList<NavKey>.handleActivityHistoryDetailBack(
    expectedExecutionId: String,
    sessions: ActivityHistoryMutationRouteSessionOwner,
    refresh: () -> Unit,
) {
    val session = sessions.activeSession
    val routeMatches = (lastOrNull() as? ActivityHistoryDetailRoot)?.executionId == expectedExecutionId
    val sessionMatches = session == null || session.executionId.value == expectedExecutionId
    if (!routeMatches || !sessionMatches) return
    if (session?.controller?.handleBack() == true) return
    if (session != null) {
        // Back can precede the next composition after the writer has already committed.
        session.deliverRefresh(session.controller.state.value.refreshGeneration, refresh)
        sessions.release(session)
    }
    removeActivityHistoryDetail(expectedExecutionId)
}

internal fun MutableList<NavKey>.openSequenceHistoryDetail(executionId: String) {
    if (lastOrNull() !is SequenceHistoryDetailRoot) add(SequenceHistoryDetailRoot(executionId))
}

internal fun MutableList<NavKey>.removeSequenceHistoryDetail(expectedExecutionId: String) {
    if ((lastOrNull() as? SequenceHistoryDetailRoot)?.executionId == expectedExecutionId) removeAt(lastIndex)
}

@Suppress("ReturnCount")
internal fun MutableList<NavKey>.handleSequenceHistoryDetailBack(
    expectedExecutionId: String,
    sessions: SequenceHistoryMutationRouteSessionOwner,
    refresh: () -> Unit = {},
    expectedSession: com.alexandr5476.lifetracing.history.SequenceHistoryMutationRouteSession? = sessions.activeSession,
) {
    if ((lastOrNull() as? SequenceHistoryDetailRoot)?.executionId != expectedExecutionId) return
    val session = sessions.activeSession
    if (session !== expectedSession || session != null && session.executionId.value != expectedExecutionId) return
    if (session?.controller?.handleBack() == true) return
    if (session != null) {
        session.deliverRefresh(session.controller.state.value.refreshGeneration, refresh)
        sessions.release(session)
    }
    removeSequenceHistoryDetail(expectedExecutionId)
}

internal fun MutableList<NavKey>.openPlanExecution(
    identity: PlanActionIdentity,
    origin: PlanExecutionOrigin,
) {
    if (lastOrNull() !is PlanExecutionRoot) {
        add(PlanExecutionRoot(identity.routeIdentity(), origin.name))
    }
}

internal fun MutableList<NavKey>.removePlanExecution(
    expectedIdentity: PlanActionIdentity,
    expectedOrigin: PlanExecutionOrigin,
) {
    if ((lastOrNull() as? PlanExecutionRoot)?.matches(expectedIdentity, expectedOrigin) == true) {
        removeAt(lastIndex)
    }
}

/** Serialized identity cannot recreate the transient controller, countdown, or editor. */
internal fun MutableList<NavKey>.normalizeRestoredPlanExecution() {
    if (lastOrNull() is PlanExecutionRoot) removeAt(lastIndex)
}

internal fun PlanExecutionRoot.matches(session: PlanExecutionRouteSession): Boolean =
    matches(session.expectedIdentity, session.origin)

internal fun PlanExecutionRoot.matches(
    expectedIdentity: PlanActionIdentity,
    expectedOrigin: PlanExecutionOrigin,
): Boolean = identity == expectedIdentity.routeIdentity() && origin == expectedOrigin.name

internal fun PlanActionIdentity.routeIdentity(): List<String?> =
    listOf(
        planEntryId.value,
        kind.name,
        activitySnapshotId?.value,
        sequenceSnapshotId?.value,
    ) + target.routeIdentity() +
        listOf(status.name, sourceRevision?.toString(), updatedAt.toString())

private fun PlanTarget.routeIdentity(): List<String?> =
    when (this) {
        is PlanTarget.FloatingDay -> listOf("day", date.toString())
        is PlanTarget.ExactDay -> listOf("exact", scheduledAt.toString(), creationZoneId?.id)
        is PlanTarget.Week -> listOf("week", weekStart.toString())
        is PlanTarget.Month -> listOf("month", month.toString())
    }

internal fun MutableList<NavKey>.openNewActivityTemplateEditor() {
    if (lastOrNull() !is NewActivityTemplateEditor) add(NewActivityTemplateEditor)
}

internal fun MutableList<NavKey>.openExistingActivityTemplateEditor(id: String) {
    if (lastOrNull() !is ExistingActivityTemplateEditor) add(ExistingActivityTemplateEditor(id))
}

internal fun MutableList<NavKey>.removeActivityTemplateEditor() {
    if (lastOrNull() is NewActivityTemplateEditor || lastOrNull() is ExistingActivityTemplateEditor) removeAt(lastIndex)
}

internal fun MutableList<NavKey>.completeActivityTemplateEditor(refreshLibrary: () -> Unit) {
    if (lastOrNull() !is NewActivityTemplateEditor && lastOrNull() !is ExistingActivityTemplateEditor) return
    refreshLibrary()
    removeActivityTemplateEditor()
}

/** No draft is durable; a process-restored editor must not manufacture a new authoring session. */
internal fun MutableList<NavKey>.normalizeRestoredActivityTemplateEditor() {
    removeActivityTemplateEditor()
}

internal fun MutableList<NavKey>.openNewSequenceTemplateEditor() {
    if (lastOrNull() !is NewSequenceTemplateEditor) add(NewSequenceTemplateEditor)
}

internal fun MutableList<NavKey>.openExistingSequenceTemplateEditor(id: String) {
    if (lastOrNull() !is ExistingSequenceTemplateEditor) add(ExistingSequenceTemplateEditor(id))
}

internal fun MutableList<NavKey>.removeSequenceTemplateEditor() {
    if (lastOrNull() is NewSequenceTemplateEditor || lastOrNull() is ExistingSequenceTemplateEditor) removeAt(lastIndex)
}

internal fun MutableList<NavKey>.completeSequenceTemplateEditor(refreshLibrary: () -> Unit) {
    if (lastOrNull() is NewSequenceTemplateEditor || lastOrNull() is ExistingSequenceTemplateEditor) {
        refreshLibrary()
        removeSequenceTemplateEditor()
    }
}

internal fun MutableList<NavKey>.normalizeRestoredSequenceTemplateEditor() {
    removeSequenceTemplateEditor()
}

/** A restored launcher route has no durable command state and must never acquire a new controller. */
internal fun MutableList<NavKey>.normalizeRestoredStartActivity() {
    removeStartActivity()
}

internal fun MutableList<NavKey>.completeStartActivity(
    isLive: Boolean = true,
    source: NavKey = StartActivityRoot,
    refresh: () -> Unit,
) {
    if (source !== StartActivityRoot && source !is PlanExecutionRoot) return
    if (lastOrNull() != source) return
    refresh()
    if (isLive) {
        // Every normal app stack is rooted at Day. Resolve its destination once, independently of the origin.
        val day = indexOf(DailyRoot)
        if (day < 0) add(0, DailyRoot)
        subList(day.coerceAtLeast(0) + 1, size).clear()
    } else {
        removeAt(lastIndex)
    }
}

internal fun MutableList<NavKey>.openExpandedLiveSequence(executionId: String) {
    if (lastOrNull() !is ExpandedLiveSequenceRoot) add(ExpandedLiveSequenceRoot(executionId))
}

internal fun MutableList<NavKey>.removeExpandedLiveSequence(expectedExecutionId: String) {
    if ((lastOrNull() as? ExpandedLiveSequenceRoot)?.executionId == expectedExecutionId) removeAt(lastIndex)
}

internal fun lifeTracingNavigationTransition(): ContentTransform = EnterTransition.None togetherWith ExitTransition.None
