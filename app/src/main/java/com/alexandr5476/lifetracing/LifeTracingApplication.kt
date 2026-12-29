@file:Suppress("LongParameterList", "TooManyFunctions")

package com.alexandr5476.lifetracing

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import com.alexandr5476.lifetracing.daily.CoroutineLocalDateBoundaryScheduler
import com.alexandr5476.lifetracing.daily.DailyController
import com.alexandr5476.lifetracing.daily.DailyRuntimeCommand
import com.alexandr5476.lifetracing.daily.SaveLiveDetails
import com.alexandr5476.lifetracing.data.persistence.ActivityCommandRepository
import com.alexandr5476.lifetracing.data.persistence.LibraryRepository
import com.alexandr5476.lifetracing.data.persistence.LifeTracingRepositories
import com.alexandr5476.lifetracing.data.persistence.LiveSessionRepository
import com.alexandr5476.lifetracing.data.persistence.PlanRepository
import com.alexandr5476.lifetracing.domain.ActivityEntryFieldReference
import com.alexandr5476.lifetracing.domain.ActivityEntrySource
import com.alexandr5476.lifetracing.domain.ActivityEntryValueOverride
import com.alexandr5476.lifetracing.domain.ActivityExecution
import com.alexandr5476.lifetracing.domain.ActivityExecutionPauseId
import com.alexandr5476.lifetracing.domain.ActivityTemplate
import com.alexandr5476.lifetracing.domain.PlanActionIdentity
import com.alexandr5476.lifetracing.domain.RuntimeDisplayBaseline
import com.alexandr5476.lifetracing.domain.RuntimeDisplayIdentity
import com.alexandr5476.lifetracing.domain.SequenceExecutionId
import com.alexandr5476.lifetracing.domain.StatisticsPeriod
import com.alexandr5476.lifetracing.domain.StatisticsSeriesId
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.domain.WallMonotonicAnchor
import com.alexandr5476.lifetracing.editor.ActivityTemplateEditorController
import com.alexandr5476.lifetracing.editor.ActivityTemplateEditorTarget
import com.alexandr5476.lifetracing.editor.SequenceEditorActivityChoice
import com.alexandr5476.lifetracing.editor.SequenceTemplateEditorController
import com.alexandr5476.lifetracing.editor.SequenceTemplateEditorTarget
import com.alexandr5476.lifetracing.history.ActivityHistoryMutationController
import com.alexandr5476.lifetracing.history.HistoryController
import com.alexandr5476.lifetracing.history.ManualActivityEntryController
import com.alexandr5476.lifetracing.history.SequenceHistoryMutationController
import com.alexandr5476.lifetracing.launcher.AuthoredLaunch
import com.alexandr5476.lifetracing.launcher.CoroutinePreflightScheduler
import com.alexandr5476.lifetracing.launcher.LauncherCommit
import com.alexandr5476.lifetracing.launcher.LauncherDurableCommand
import com.alexandr5476.lifetracing.launcher.LiveSwitchPreview
import com.alexandr5476.lifetracing.launcher.StartActivityController
import com.alexandr5476.lifetracing.launcher.createLauncherController
import com.alexandr5476.lifetracing.launcher.toEntryValue
import com.alexandr5476.lifetracing.library.LibraryController
import com.alexandr5476.lifetracing.library.LibraryMutation
import com.alexandr5476.lifetracing.library.LibraryOrganization
import com.alexandr5476.lifetracing.live.ExpandedLiveSequenceController
import com.alexandr5476.lifetracing.live.ExpandedSequenceCommand
import com.alexandr5476.lifetracing.live.forRuntime
import com.alexandr5476.lifetracing.plan.PlanController
import com.alexandr5476.lifetracing.plan.PlanExecutionController
import com.alexandr5476.lifetracing.plan.PlanExecutionDurableCommand
import com.alexandr5476.lifetracing.plan.PlanMutation
import com.alexandr5476.lifetracing.runtime.ActivityRuntimeAuthorization
import com.alexandr5476.lifetracing.runtime.AndroidMonotonicClock
import com.alexandr5476.lifetracing.runtime.AndroidRuntimeCoordinator
import com.alexandr5476.lifetracing.runtime.AndroidRuntimeDeadlineScheduler
import com.alexandr5476.lifetracing.runtime.AndroidRuntimeFeedbackDispatcher
import com.alexandr5476.lifetracing.runtime.AndroidRuntimeNotificationPublisher
import com.alexandr5476.lifetracing.runtime.AndroidWallClock
import com.alexandr5476.lifetracing.runtime.CoroutineInProcessRuntimeDeadlineDriver
import com.alexandr5476.lifetracing.runtime.NotificationRequestHistory
import com.alexandr5476.lifetracing.runtime.RuntimeAuthorizationController
import com.alexandr5476.lifetracing.runtime.RuntimeCommands
import com.alexandr5476.lifetracing.runtime.RuntimeNotificationCue
import com.alexandr5476.lifetracing.runtime.TimerNotificationOpportunity
import com.alexandr5476.lifetracing.settings.ArchivedRestoreCoordinator
import com.alexandr5476.lifetracing.settings.SettingsAppearanceMutations
import com.alexandr5476.lifetracing.statistics.StatisticsController
import com.alexandr5476.lifetracing.statistics.StatisticsSeriesDetailController
import com.alexandr5476.lifetracing.ui.appearance.AppLanguageController
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId
import java.util.UUID

open class LifeTracingApplication : Application() {
    internal val notificationRequestHistory by lazy { NotificationRequestHistory.create(this) }

    @Volatile private var timerAuthorizationOwner: StateFlow<TimerNotificationOpportunity.ActivityAccess?>? = null

    @Volatile private var timerActivityCount = 0

    internal val timerAuthorizationAccess: TimerNotificationOpportunity.ActivityAccess?
        get() =
            timerAuthorizationOwner?.value
                ?: TimerNotificationOpportunity.ActivityAccess(null).takeIf { timerActivityCount > 0 }

    internal fun ownsTimerAuthorization(controller: RuntimeAuthorizationController): Boolean =
        timerAuthorizationOwner === controller.timerAccess

    internal open fun createTimerNotificationOpportunity(): TimerNotificationOpportunity? =
        TimerNotificationOpportunity.create(this)

    internal open fun createRuntimeAuthorization(
        activity: ComponentActivity,
        savedState: Bundle?,
    ): ActivityRuntimeAuthorization = ActivityRuntimeAuthorization(activity, savedState)

    /** Instrumentation may scope acquisition; normal application/process ownership remains shared. */
    internal open val runtimeGraphOwner: RuntimeGraphOwner
        get() = LifeTracingRuntimeGraph.processOwner

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(
            object : ActivityLifecycleCallbacks {
                override fun onActivityStarted(activity: Activity) {
                    if (activity is MainActivity) timerAuthorizationOwner = activity.timerAuthorizationAccess
                    // Capture the current owner once; isolated instrumentation environments can replace it.
                    val graph = LifeTracingRuntimeGraph.from(activity)
                    graph.scope.launch { graph.coordinator.onForeground() }
                }

                override fun onActivityCreated(
                    activity: Activity,
                    state: Bundle?,
                ) {
                    if (activity is MainActivity) timerActivityCount++
                }

                override fun onActivityResumed(activity: Activity) = Unit

                override fun onActivityPaused(activity: Activity) = Unit

                override fun onActivityStopped(activity: Activity) = releaseTimerAuthorizationOwner(activity)

                override fun onActivitySaveInstanceState(
                    activity: Activity,
                    state: Bundle,
                ) = Unit

                override fun onActivityDestroyed(activity: Activity) {
                    releaseTimerAuthorizationOwner(activity)
                    if (activity is MainActivity) timerActivityCount--
                }

                private fun releaseTimerAuthorizationOwner(activity: Activity) {
                    if (activity is MainActivity && timerAuthorizationOwner === activity.timerAuthorizationAccess) {
                        timerAuthorizationOwner = null
                    }
                }
            },
        )
    }
}

class LifeTracingRuntimeGraph internal constructor(
    val scope: kotlinx.coroutines.CoroutineScope,
    val coordinator: AndroidRuntimeCoordinator,
    private val dailyControllerOwner: DailyControllerOwner,
    private val startActivityControllerFactory: (onPinnedOrderCommitted: () -> Unit) -> StartActivityController,
    private val libraryControllerFactory: () -> LibraryController,
    private val activityTemplateEditorControllerFactory: (
        ActivityTemplateEditorTarget,
    ) -> ActivityTemplateEditorController,
    private val sequenceTemplateEditorControllerFactory: (
        SequenceTemplateEditorTarget,
    ) -> SequenceTemplateEditorController = {
        error("Sequence editor is unavailable")
    },
    private val expandedLiveSequenceControllerFactory: (
        com.alexandr5476.lifetracing.domain.SequenceExecutionId,
    ) -> ExpandedLiveSequenceController = {
        error("Expanded live Sequence is unavailable")
    },
    private val planExecutionControllerFactory: (PlanActionIdentity) -> PlanExecutionController = {
        error("Plan execution is unavailable")
    },
    private val planControllerFactory: () -> PlanController = { error("Plan is unavailable") },
    private val historyControllerFactory: () -> HistoryController = { error("History is unavailable") },
    private val manualActivityEntryControllerFactory: (java.time.LocalDate?) -> ManualActivityEntryController = {
        error("Manual History entry is unavailable")
    },
    private val activityHistoryDetailControllerFactory: (
        com.alexandr5476.lifetracing.domain.ActivityExecutionId,
    ) -> ActivityHistoryMutationController = {
        error("Activity History is unavailable")
    },
    private val sequenceHistoryDetailControllerFactory: (
        com.alexandr5476.lifetracing.domain.SequenceExecutionId,
    ) -> SequenceHistoryMutationController = {
        error("Sequence History is unavailable")
    },
    private val statisticsControllerFactory: (StatisticsPeriod) -> StatisticsController = {
        error("Statistics is unavailable")
    },
    private val statisticsSeriesDetailControllerFactory: (
        StatisticsSeriesId,
        StatisticsPeriod,
    ) -> StatisticsSeriesDetailController = { _, _ -> error("Statistics detail is unavailable") },
    internal val timerNotificationOpportunity: TimerNotificationOpportunity? = null,
    internal val hasCurrentTimer: suspend (SequenceExecutionId?) -> Boolean = { false },
    internal val replaceActivity: suspend (
        com.alexandr5476.lifetracing.domain.ActivityExecution,
        LauncherDurableCommand,
    ) -> LauncherCommit = { _, _ -> error("Replacement unavailable") },
    internal val saveLiveDetails: SaveLiveDetails = { _, _, _, _ -> error("Live editing unavailable") },
) {
    internal val appearanceMutations by lazy { SettingsAppearanceMutations(scope) }
    internal val archivedRestores = ArchivedRestoreCoordinator()

    val dailyController: DailyController
        get() = dailyControllerOwner.get()

    fun createStartActivityController(onPinnedOrderCommitted: () -> Unit = {}): StartActivityController =
        startActivityControllerFactory(onPinnedOrderCommitted)

    fun createLibraryController(): LibraryController = libraryControllerFactory()

    fun createActivityTemplateEditorController(
        target: ActivityTemplateEditorTarget,
    ): ActivityTemplateEditorController = activityTemplateEditorControllerFactory(target)

    fun createSequenceTemplateEditorController(
        target: SequenceTemplateEditorTarget,
    ): SequenceTemplateEditorController = sequenceTemplateEditorControllerFactory(target)

    internal fun createExpandedLiveSequenceController(
        executionId: com.alexandr5476.lifetracing.domain.SequenceExecutionId,
    ): ExpandedLiveSequenceController = expandedLiveSequenceControllerFactory(executionId)

    fun createPlanExecutionController(expectedIdentity: PlanActionIdentity): PlanExecutionController =
        planExecutionControllerFactory(expectedIdentity)

    fun createPlanController(): PlanController = planControllerFactory()

    fun createHistoryController(): HistoryController = historyControllerFactory()

    fun createManualActivityEntryController(date: java.time.LocalDate? = null): ManualActivityEntryController =
        manualActivityEntryControllerFactory(date)

    fun createActivityHistoryDetailController(
        executionId: com.alexandr5476.lifetracing.domain.ActivityExecutionId,
    ): ActivityHistoryMutationController = activityHistoryDetailControllerFactory(executionId)

    fun createSequenceHistoryDetailController(
        executionId: com.alexandr5476.lifetracing.domain.SequenceExecutionId,
    ): SequenceHistoryMutationController = sequenceHistoryDetailControllerFactory(executionId)

    fun createStatisticsController(initialPeriod: StatisticsPeriod): StatisticsController =
        statisticsControllerFactory(initialPeriod)

    fun createStatisticsSeriesDetailController(
        seriesId: StatisticsSeriesId,
        initialPeriod: StatisticsPeriod,
    ): StatisticsSeriesDetailController = statisticsSeriesDetailControllerFactory(seriesId, initialPeriod)

    companion object {
        internal val processOwner = RuntimeGraphOwner(::create)

        fun from(context: Context): LifeTracingRuntimeGraph {
            val application = context.applicationContext
            val owner = (application as? LifeTracingApplication)?.runtimeGraphOwner ?: processOwner
            return from(application, owner)
        }

        internal fun from(
            context: Context,
            owner: RuntimeGraphOwner,
        ): LifeTracingRuntimeGraph = owner.get(context.applicationContext)

        private fun create(context: Context): LifeTracingRuntimeGraph = create(context) {}

        /** Instrumentation can observe the real repository owner and control advisory platform boundaries. */
        @Suppress("CyclomaticComplexMethod", "LongMethod") // Runtime graph wiring stays at one composition root.
        internal fun create(
            context: Context,
            notificationCue: RuntimeNotificationCue? = null,
            inspectTimer: suspend (() -> Boolean) -> Boolean = { read -> read() },
            observeRuntimeRepository: (LiveSessionRepository) -> Unit,
        ): LifeTracingRuntimeGraph {
            val exceptionHandler =
                kotlinx.coroutines.CoroutineExceptionHandler { _, error ->
                    Log.e("LifeTracingRuntime", "runtime_recovery_failed", error)
                }
            val scope =
                kotlinx.coroutines.CoroutineScope(
                    kotlinx.coroutines.SupervisorJob() +
                        kotlinx.coroutines.Dispatchers.IO +
                        exceptionHandler,
                )
            val uiScope =
                kotlinx.coroutines.CoroutineScope(
                    kotlinx.coroutines.SupervisorJob() +
                        kotlinx.coroutines.Dispatchers.Main.immediate +
                        exceptionHandler,
                )
            val wallClock = AndroidWallClock()
            val timerOpportunity =
                if (context is LifeTracingApplication) {
                    context.createTimerNotificationOpportunity()
                } else {
                    TimerNotificationOpportunity.create(context)
                }
            val timerObserver = timerOpportunity?.let { it::accepted }
            val repositories = LifeTracingRepositories(context, timerObserver)
            val repository = repositories.live
            observeRuntimeRepository(repository)
            val libraryRepository = repositories.library
            val templateAuthoringRepository = repositories.authoring
            val activityCommandRepository = repositories.activityCommands
            val planReadRepository = repositories.planReads
            val planRepository = repositories.plans
            val historyReadRepository = repositories.history
            val sequenceHistoryCommandRepository = repositories.sequenceHistoryCommands
            val statisticsRepository = repositories.statistics
            val coordinator = runtimeCoordinator(context, repositories, scope, wallClock, notificationCue)
            val liveSwitchPreviews = repositories.liveSwitchPreviews(coordinator, wallClock)

            fun editActivitySource(
                previousName: String?,
                write: () -> ActivityTemplate,
            ): ActivityTemplate {
                val committed = write()
                // A notification refresh may fail independently after the authoring transaction committed.
                if (committed.name != previousName) {
                    scope.launch { coordinator.onActivityRenamed(committed.id) }
                }
                return committed
            }

            // Statistics uses the runtime Room owner. Its reads must drain before that owner closes.
            val statisticsScope =
                kotlinx.coroutines.CoroutineScope(
                    scope.coroutineContext + kotlinx.coroutines.Dispatchers.Main.immediate,
                )
            return LifeTracingRuntimeGraph(
                scope,
                coordinator,
                DailyControllerOwner {
                    val dailyReadRepository = repositories.daily
                    DailyController(
                        uiScope,
                        { query ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                dailyReadRepository.getDaily(query)
                            }
                        },
                        { command ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                repository.withCurrentRuntime(command.expected) {
                                    when (command) {
                                        is DailyRuntimeCommand.PauseActivity ->
                                            repository.pauseActiveActivity(command.pauseId, command.at)
                                        is DailyRuntimeCommand.ResumeActivity ->
                                            repository.resumeActiveActivity(command.at)
                                        is DailyRuntimeCommand.FinishActivity ->
                                            repository.completeActiveActivity(command.at)
                                        is DailyRuntimeCommand.PauseSequence ->
                                            repository.pauseActiveSequence(command.at)
                                        is DailyRuntimeCommand.ResumeSequence ->
                                            repository.resumeActiveSequence(command.at)
                                        is DailyRuntimeCommand.StartNextSequenceStep ->
                                            repository.startNextSequenceStep(command.at)
                                        is DailyRuntimeCommand.CompleteCurrentSequenceStep ->
                                            repository.completeCurrentSequenceStep(command.occurrenceId, command.at)
                                    }
                                }
                            }
                        },
                        {
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                coordinator.onRuntimeStateChanged()
                            }
                        },
                        coordinator.semanticGeneration,
                        { coordinator.displayBaseline },
                        wallClock,
                        ZoneId::systemDefault,
                        { ActivityExecutionPauseId(UUID.randomUUID().toString()) },
                        CoroutineLocalDateBoundaryScheduler(uiScope),
                        mutationGate = coordinator.mutationGate,
                    )
                },
                { onPinnedOrderCommitted ->
                    repositories.createLauncherController(
                        uiScope,
                        coordinator,
                        wallClock,
                        liveSwitchPreviews,
                        onPinnedOrderCommitted,
                    )
                },
                {
                    LibraryController(
                        uiScope,
                        {
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                libraryRepository.getRoot()
                            }
                        },
                        { folderId ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                libraryRepository.getFolderContents(folderId)
                            }
                        },
                        { folderId ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                libraryRepository.getFolderPath(folderId)
                            }
                        },
                        { query, filter ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                libraryRepository.search(query, filter)
                            }
                        },
                        {
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                LibraryOrganization(libraryRepository.getFolders(), libraryRepository.getTags())
                            }
                        },
                        { mutation ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                executeLibraryMutation(mutation, libraryRepository)
                            }
                        },
                        readFolderDeletionIsEmpty = { folderId ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                libraryRepository.isFolderEmptyForDeletion(folderId)
                            }
                        },
                    )
                },
                { target ->
                    ActivityTemplateEditorController(
                        uiScope,
                        target,
                        { id ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                templateAuthoringRepository.getActivityTemplate(id)
                            }
                        },
                        { draft, placement, at ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                templateAuthoringRepository.createActivityTemplate(draft, placement, at)
                            }
                        },
                        { id, expectedRevision, draft, at ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                editActivitySource(draft.expectedName) {
                                    templateAuthoringRepository.saveActivityTemplate(id, expectedRevision, draft, at)
                                }
                            }
                        },
                        java.time.Instant::now,
                    )
                },
                { target ->
                    SequenceTemplateEditorController(
                        uiScope,
                        target,
                        { id ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                templateAuthoringRepository.getSequenceTemplateAuthoringState(id)
                            }
                        },
                        {
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                libraryRepository
                                    .getReusableActivityCatalog(ACTIVITY_PICKER_PAGE_SIZE)
                                    .map { activity ->
                                        SequenceEditorActivityChoice(
                                            activity.id,
                                            activity.name,
                                            activity.timeTrackingMode,
                                            activity.timerTarget,
                                            activity.mainValueName,
                                            activity.mainValueUnit,
                                            activity.mainValueDisplayPrecision,
                                            activity.mainValueDefaultNumberScaled,
                                        )
                                    }
                            }
                        },
                        { draft, placement, at ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                templateAuthoringRepository.createSequenceTemplate(draft, placement, at)
                            }
                        },
                        { id, revision, draft, at ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                templateAuthoringRepository.saveSequenceTemplate(id, revision, draft, at)
                            }
                        },
                        java.time.Instant::now,
                        { ids ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                templateAuthoringRepository.getActivityTemplateSourceStatuses(ids)
                            }
                        },
                        { sequenceId, stepId, revision, at ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                templateAuthoringRepository.updateStepFromSourceTemplate(
                                    sequenceId,
                                    stepId,
                                    revision,
                                    at,
                                )
                            }
                        },
                        { sequenceId, stepId, sequenceRevision, source, at, decision ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                editActivitySource(source.name) {
                                    templateAuthoringRepository.updateSourceTemplateFromStep(
                                        sequenceId,
                                        stepId,
                                        sequenceRevision,
                                        source,
                                        at,
                                        decision,
                                    )
                                }
                            }
                        },
                        { sequenceId, stepId, revision, at ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                templateAuthoringRepository.saveStepAsNewActivityTemplate(
                                    sequenceId,
                                    stepId,
                                    revision,
                                    savedAt = at,
                                )
                            }
                        },
                        loadMoreActivities = { after ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                libraryRepository
                                    .getReusableActivityCatalog(ACTIVITY_PICKER_PAGE_SIZE, after.toCatalogItem())
                                    .map { activity ->
                                        SequenceEditorActivityChoice(
                                            activity.id,
                                            activity.name,
                                            activity.timeTrackingMode,
                                            activity.timerTarget,
                                            activity.mainValueName,
                                            activity.mainValueUnit,
                                            activity.mainValueDisplayPrecision,
                                            activity.mainValueDefaultNumberScaled,
                                        )
                                    }
                            }
                        },
                    )
                },
                { executionId ->
                    ExpandedLiveSequenceController(
                        uiScope,
                        executionId,
                        { id ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                repository.getExpandedSequence(id)
                            }
                        },
                        { command ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                executeExpandedSequenceCommand(command, repository)
                            }
                        },
                        {
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                coordinator.onRuntimeStateChanged()
                            }
                        },
                        coordinator.semanticGeneration,
                        { coordinator.displayBaseline },
                        { after ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                libraryRepository.getReusableActivityCatalog(ACTIVITY_PICKER_PAGE_SIZE, after)
                            }
                        },
                        wallClock,
                        mutationGate = coordinator.mutationGate,
                    )
                },
                { expectedIdentity ->
                    PlanExecutionController(
                        uiScope,
                        expectedIdentity,
                        { id ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                planReadRepository.getFocusedAction(id)
                            }
                        },
                        {
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                repository.getActiveSession() != null
                            }
                        },
                        { command ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                executePlanCommand(command, repository, activityCommandRepository)
                            }
                        },
                        {
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                coordinator.onRuntimeStateChanged()
                            }
                        },
                        wallClock,
                        ZoneId::systemDefault,
                        CoroutinePreflightScheduler(uiScope),
                        mutationGate = coordinator.mutationGate,
                        overlapsCompletedHistory = { startedAt, completedAt ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                activityCommandRepository.overlapsCompletedHistory(startedAt, completedAt)
                            }
                        },
                        liveSwitchPreviews = liveSwitchPreviews,
                        switchLive = repositories::switchPlan,
                    )
                },
                {
                    PlanController(
                        uiScope,
                        { query ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) { planReadRepository.getWeek(query) }
                        },
                        {
                            query,
                            limit,
                            after,
                            ->
                            withContext(
                                kotlinx.coroutines.Dispatchers.IO,
                            ) { libraryRepository.getReusablePlanCatalog(query, limit, after) }
                        },
                        { query ->
                            withContext(
                                kotlinx.coroutines.Dispatchers.IO,
                            ) { planReadRepository.getCancelledPage(query) }
                        },
                        { command ->
                            withContext(
                                kotlinx.coroutines.Dispatchers.IO,
                            ) { executePlanMutation(command, planRepository) }
                        },
                        java.time.Instant::now,
                        ZoneId::systemDefault,
                        coordinator.semanticGeneration,
                        initiallyVisible = false,
                    )
                },
                {
                    HistoryController(
                        uiScope,
                        { query ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                historyReadRepository.getCompletedRoots(query)
                            }
                        },
                        java.time.Instant::now,
                        ZoneId::systemDefault,
                        { timeContext ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                historyReadRepository.getLatestCompletedPrimaryLocalDate(
                                    timeContext.now,
                                    timeContext.zoneId,
                                )
                            }
                        },
                        coordinator.semanticGeneration,
                    )
                },
                { entryDate ->
                    ManualActivityEntryController(
                        uiScope,
                        { after ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                libraryRepository.getReusableActivityCatalog(
                                    com.alexandr5476.lifetracing.history.MANUAL_ACTIVITY_CATALOG_PAGE_SIZE,
                                    after,
                                )
                            }
                        },
                        { id ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                templateAuthoringRepository.getActivityTemplate(id)
                            }
                        },
                        { startedAt, completedAt ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                activityCommandRepository.overlapsCompletedHistory(startedAt, completedAt)
                            }
                        },
                        { proposal ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                activityCommandRepository.addManualTimed(
                                    proposal.source,
                                    requireNotNull(proposal.startedAt),
                                    proposal.completedAt,
                                    proposal.commandAt,
                                    proposal.zoneId,
                                    proposal.values,
                                    proposal.expectedTemplateRevision,
                                    proposal.overlapApproved,
                                )
                            }
                        },
                        { proposal ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                activityCommandRepository.addManualNoLive(
                                    proposal.source,
                                    proposal.completedAt,
                                    proposal.commandAt,
                                    proposal.zoneId,
                                    proposal.values,
                                    proposal.expectedTemplateRevision,
                                )
                            }
                        },
                        java.time.Instant::now,
                        ZoneId::systemDefault,
                        entryDate = entryDate,
                    )
                },
                { executionId ->
                    ActivityHistoryMutationController(
                        uiScope,
                        executionId,
                        { id ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                historyReadRepository.getActivityDetail(id)
                            }
                        },
                        { id, correction, at ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                activityCommandRepository.correctHistory(id, correction, at)
                            }
                        },
                        { id, expectedUpdatedAt, at ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                activityCommandRepository.softDeleteHistory(id, expectedUpdatedAt, at)
                            }
                        },
                        java.time.Instant::now,
                        { startedAt, completedAt, excludingExecutionId ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                activityCommandRepository.overlapsCompletedHistory(
                                    startedAt,
                                    completedAt,
                                    excludingExecutionId,
                                )
                            }
                        },
                        correctPlanDetails = { id, correction, at ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                activityCommandRepository.updateCompletedPlanDetails(id, correction, at)
                            }
                        },
                    )
                },
                { executionId ->
                    SequenceHistoryMutationController(
                        uiScope,
                        executionId,
                        { id ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                historyReadRepository.getSequenceDetail(id)
                            }
                        },
                        { id, correction, at ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                sequenceHistoryCommandRepository.correctTiming(id, correction, at)
                            }
                        },
                        { id, command, at ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                sequenceHistoryCommandRepository.deleteChildHistory(id, command, at)
                            }
                        },
                        { id, command, at ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                sequenceHistoryCommandRepository.removeOccurrenceHistory(id, command, at)
                            }
                        },
                        java.time.Instant::now,
                        previewDraft = { id, expected, edit ->
                            withContext(
                                kotlinx.coroutines.Dispatchers.IO,
                            ) { historyReadRepository.readDraft(id, expected, edit) }
                        },
                        choices = { query, offset ->
                            withContext(
                                kotlinx.coroutines.Dispatchers.IO,
                            ) { sequenceHistoryCommandRepository.replacementChoices(query, offset) }
                        },
                        prepare = { id ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                sequenceHistoryCommandRepository.prepareReplacement(id, java.time.Instant.now())
                            }
                        },
                        deleteRoot = { id, expected, at ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                sequenceHistoryCommandRepository.deleteSequence(id, expected, at)
                            }
                        },
                    )
                },
                { initialPeriod ->
                    StatisticsController(
                        statisticsScope,
                        initialPeriod,
                        { period ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) { statisticsRepository.overview(period) }
                        },
                    )
                },
                { seriesId, initialPeriod ->
                    StatisticsSeriesDetailController(statisticsScope, seriesId, initialPeriod) { id, period ->
                        withContext(kotlinx.coroutines.Dispatchers.IO) { statisticsRepository.seriesDetail(id, period) }
                    }
                },
                timerNotificationOpportunity = timerOpportunity,
                hasCurrentTimer = { sequenceId ->
                    withContext(kotlinx.coroutines.Dispatchers.IO) {
                        inspectTimer { repository.inspectCurrentTimer(sequenceId) }
                    }
                },
                replaceActivity = { expected, command ->
                    withContext(kotlinx.coroutines.Dispatchers.IO) {
                        executeReplacement(expected, command, activityCommandRepository, libraryRepository)
                    }
                },
                saveLiveDetails = { runtime, comment, values, pauseComment ->
                    withContext(kotlinx.coroutines.Dispatchers.IO) {
                        activityCommandRepository.updateLiveDetails(
                            runtime.execution,
                            comment,
                            values,
                            java.time.Instant.now(),
                            pauseComment,
                        )
                    }
                },
            )
        }
    }
}

private fun LifeTracingRepositories.liveSwitchPreviews(
    coordinator: AndroidRuntimeCoordinator,
    wallClock: AndroidWallClock,
) = coordinator.semanticGeneration
    .map {
        daily.getActive()?.let { active ->
            val elapsed = AndroidMonotonicClock.elapsedRealtimeMillis()
            val baseline =
                coordinator.displayBaseline.forRuntime(active.runtime)
                    ?: RuntimeDisplayBaseline.capture(
                        active.runtime,
                        WallMonotonicAnchor(wallClock.now(), elapsed),
                        elapsed,
                    )
            LiveSwitchPreview(active, baseline)
        }
    }.flowOn(kotlinx.coroutines.Dispatchers.IO)

private suspend fun LifeTracingRepositories.switchPlan(
    expected: RuntimeDisplayIdentity,
    command: PlanExecutionDurableCommand,
): LauncherCommit =
    withContext(kotlinx.coroutines.Dispatchers.IO) {
        live.finishAndStart(expected, command.at) { executePlanCommand(command, live, activityCommands) }
    }

@Suppress("TooGenericExceptionCaught") // The presentation probe is independent of canonical writes.
private fun LiveSessionRepository.inspectCurrentTimer(expectedSequence: SequenceExecutionId?): Boolean =
    try {
        hasCurrentTimer(expectedSequence)
    } catch (failure: RuntimeException) {
        Log.w("LifeTracingRuntime", "Could not inspect the foreground Timer", failure)
        false
    }

private fun SequenceEditorActivityChoice.toCatalogItem() =
    com.alexandr5476.lifetracing.domain.ReusableActivityCatalogItem(
        id,
        name,
        timeTrackingMode,
        timerTarget,
        mainValueName,
        mainValueUnit,
        mainValueDisplayPrecision,
        mainValueDefaultNumberScaled,
    )

private const val ACTIVITY_PICKER_PAGE_SIZE = 50

internal fun executePlanMutation(
    command: PlanMutation,
    repository: PlanRepository,
) {
    when (command) {
        is PlanMutation.CreateActivity ->
            repository.createActivityPlanFromTemplate(
                command.id,
                command.schedule,
                command.at,
            )
        is PlanMutation.CreateSequence ->
            repository.createSequencePlanFromTemplate(
                command.id,
                command.schedule,
                command.at,
            )
        is PlanMutation.Reschedule -> repository.reschedulePlanEntry(command.identity, command.schedule, command.at)
        is PlanMutation.PreserveSchedule -> repository.preservePlanSchedule(command.identity, command.at)
        is PlanMutation.Cancel -> repository.cancelPlan(command.identity, command.at)
        is PlanMutation.Restore -> repository.restoreCancelledPlan(command.identity, command.at)
        is PlanMutation.Update -> repository.updatePlanFromTemplate(command.identity, command.at)
    }
}

internal fun executePlanCommand(
    command: PlanExecutionDurableCommand,
    repository: LiveSessionRepository,
    activityCommands: ActivityCommandRepository? = null,
): LauncherCommit =
    when (command.identity.kind) {
        com.alexandr5476.lifetracing.domain.PlanTrackableKind.ACTIVITY ->
            executeActivityPlanCommand(command, repository, activityCommands)
        com.alexandr5476.lifetracing.domain.PlanTrackableKind.SEQUENCE -> {
            val entry = command.timeEntry
            require(!command.noLive && command.values.isEmpty()) { "Sequence start cannot attach Activity fields" }
            require(entry == null || (entry.isSequenceStart && entry.zoneId == command.zoneId))
            val start = entry?.startedAt ?: command.at
            require(start <= command.at)
            val state = repository.startSequenceFromPlan(command.identity, start, command.at, command.zoneId)
            LauncherCommit.Sequence(state.execution.id, state.execution.endedAt == null)
        }
    }

private fun executeActivityPlanCommand(
    command: PlanExecutionDurableCommand,
    repository: LiveSessionRepository,
    activityCommands: ActivityCommandRepository?,
): LauncherCommit.Activity {
    val execution =
        when {
            command.timeEntry != null -> executePlanTimeEntry(command, requireNotNull(activityCommands))
            command.noLive ->
                repository.completeNoLiveActivityFromPlan(
                    command.identity,
                    command.at,
                    command.zoneId,
                    valueOverrides = command.values,
                )
            else ->
                repository.startActivityFromPlan(
                    command.identity,
                    command.at,
                    command.at,
                    command.zoneId,
                    command.values,
                )
        }
    return LauncherCommit.Activity(execution.id, command.timeEntry?.completedAt == null && !command.noLive)
}

private fun executePlanTimeEntry(
    command: PlanExecutionDurableCommand,
    writer: ActivityCommandRepository,
): ActivityExecution {
    val entry = requireNotNull(command.timeEntry)
    return when {
        entry.startedAt != null && entry.completedAt == null ->
            writer.startLiveFromPlan(command.identity, entry.startedAt, command.at, entry.zoneId, entry.values)
        entry.startedAt != null && entry.completedAt != null ->
            writer.addManualTimedFromPlan(
                command.identity,
                entry.startedAt,
                entry.completedAt,
                command.at,
                entry.zoneId,
                entry.values,
                entry.overlapApproved,
            )
        entry.startedAt == null && entry.completedAt != null ->
            writer.addManualNoLiveFromPlan(command.identity, entry.completedAt, command.at, entry.zoneId, entry.values)
        else -> error("Invalid Plan time entry")
    }
}

internal fun executeExpandedSequenceCommand(
    command: ExpandedSequenceCommand,
    repository: LiveSessionRepository,
) {
    repository.withCurrentRuntime(command.expected) {
        applyExpandedSequenceCommand(command, repository)
    }
}

private fun applyExpandedSequenceCommand(
    command: ExpandedSequenceCommand,
    repository: LiveSessionRepository,
) {
    when (command) {
        is ExpandedSequenceCommand.Pause -> repository.pauseActiveSequence(command.executionId, command.at)
        is ExpandedSequenceCommand.Resume -> repository.resumeActiveSequence(command.executionId, command.at)
        is ExpandedSequenceCommand.Previous ->
            repository.returnToPrevious(
                command.executionId,
                command.previous,
                command.current,
                command.expectedUpdate,
                command.at,
            )
        is ExpandedSequenceCommand.PauseComment ->
            repository.setSequencePauseComment(
                command.executionId,
                command.pause,
                command.text,
            )
        is ExpandedSequenceCommand.StartNext -> repository.startNextSequenceStep(command.executionId, command.at)
        is ExpandedSequenceCommand.Complete ->
            repository.completeCurrentSequenceStep(
                command.executionId,
                command.occurrenceId,
                command.values,
                command.at,
            )
        is ExpandedSequenceCommand.GoNow ->
            repository.goNow(command.executionId, command.occurrenceId, command.at)
        is ExpandedSequenceCommand.MakeNext ->
            repository.makeNext(command.executionId, command.occurrenceId, command.at)
        is ExpandedSequenceCommand.DoAgain ->
            repository.doAgain(command.executionId, command.occurrenceId, command.placement, command.at)
        is ExpandedSequenceCommand.RuntimeAddAuthored ->
            repository.runtimeAddNewActivity(
                command.executionId,
                command.draft,
                command.saveToLibrary,
                command.placement,
                command.at,
            )
        is ExpandedSequenceCommand.RuntimeAdd ->
            repository.runtimeAdd(command.executionId, command.source, command.placement, command.at)
        is ExpandedSequenceCommand.SaveValues ->
            repository.updateCurrentSequenceStepValues(
                command.executionId,
                command.occurrenceId,
                command.values,
                command.at,
            )
        is ExpandedSequenceCommand.EndEarly -> repository.endSequenceEarly(command.executionId, command.at)
    }
}

// Keep each canonical repository call visible at the composition boundary.
@Suppress("LongMethod")
internal fun executeLauncherCommand(
    command: LauncherDurableCommand,
    activityCommandRepository: ActivityCommandRepository,
    libraryRepository: LibraryRepository,
): LauncherCommit =
    when (command) {
        is LauncherDurableCommand.StartActivity -> {
            val execution =
                activityCommandRepository.startLive(
                    ActivityEntrySource.Template(command.templateId),
                    command.at,
                    command.at,
                    command.zoneId,
                    expectedTemplateRevision = command.expectedRevision,
                )
            LauncherCommit.Activity(execution.id, true)
        }
        is LauncherDurableCommand.CompleteNoLive -> {
            val overrides =
                command.override
                    ?.let { override ->
                        listOf(
                            ActivityEntryValueOverride(
                                ActivityEntryFieldReference.Template(override.fieldId),
                                override.toEntryValue(),
                            ),
                        )
                    }.orEmpty()
            val execution =
                libraryRepository.completeNoLiveActivityFromTemplate(
                    command.templateId,
                    command.at,
                    command.at,
                    command.zoneId,
                    overrides,
                    command.expectedRevision,
                )
            LauncherCommit.Activity(execution.id, false)
        }
        is LauncherDurableCommand.StartOptionsLive -> {
            val proposal = command.proposal
            val execution =
                activityCommandRepository.startLive(
                    proposal.source,
                    requireNotNull(proposal.startedAt),
                    proposal.commandAt,
                    proposal.zoneId,
                    proposal.values,
                    proposal.expectedRevision,
                    overlapApproved = command.overlapApproved,
                    comment = proposal.comment,
                )
            LauncherCommit.Activity(execution.id, true)
        }
        is LauncherDurableCommand.StartOptionsTimed -> {
            val proposal = command.proposal
            val execution =
                activityCommandRepository.addManualTimed(
                    proposal.source,
                    requireNotNull(proposal.startedAt),
                    requireNotNull(proposal.completedAt),
                    proposal.commandAt,
                    proposal.zoneId,
                    proposal.values,
                    proposal.expectedRevision,
                    command.overlapApproved,
                    comment = proposal.comment,
                )
            LauncherCommit.Activity(execution.id, false)
        }
        is LauncherDurableCommand.StartOptionsNoLive -> {
            val proposal = command.proposal
            val execution =
                activityCommandRepository.addManualNoLive(
                    proposal.source,
                    requireNotNull(proposal.completedAt),
                    proposal.commandAt,
                    proposal.zoneId,
                    proposal.values,
                    proposal.expectedRevision,
                    comment = proposal.comment,
                )
            LauncherCommit.Activity(execution.id, false)
        }
        is LauncherDurableCommand.Authored ->
            when (val creation = command.creation) {
                is AuthoredLaunch.Activity -> {
                    val execution =
                        libraryRepository.executeNewActivity(
                            creation.draft,
                            creation.saveToLibrary,
                            command.at,
                            command.zoneId,
                        )
                    LauncherCommit.Activity(execution.id, creation.isLive)
                }
                is AuthoredLaunch.Sequence -> {
                    val state =
                        libraryRepository.startNewSequence(
                            creation.draft,
                            creation.saveToLibrary,
                            command.at,
                            command.zoneId,
                        )
                    LauncherCommit.Sequence(state.execution.id)
                }
            }
        is LauncherDurableCommand.OneOff -> {
            val source = ActivityEntrySource.OneOff(command.draft)
            val execution =
                if (command.draft.timeTrackingMode == TimeTrackingMode.NO_LIVE_TRACKING) {
                    activityCommandRepository.completeOneOffNoLiveNow(command.draft, command.at, command.zoneId)
                } else {
                    activityCommandRepository.startLive(source, command.at, command.at, command.zoneId)
                }
            LauncherCommit.Activity(
                execution.id,
                command.draft.timeTrackingMode != TimeTrackingMode.NO_LIVE_TRACKING,
            )
        } is LauncherDurableCommand.StartSequence -> {
            val state =
                libraryRepository.startSequenceFromTemplate(
                    command.templateId,
                    command.startedAt,
                    command.at,
                    command.zoneId,
                    command.expectedRevision,
                )
            LauncherCommit.Sequence(state.execution.id, isLive = state.execution.endedAt == null)
        }
    }

@Suppress("CyclomaticComplexMethod") // Exhaustive routing stays at the composition boundary.
internal fun executeLibraryMutation(
    mutation: LibraryMutation,
    libraryRepository: LibraryRepository,
) {
    when (mutation) {
        is LibraryMutation.CreateFolder ->
            libraryRepository.createFolder(mutation.id, mutation.name, mutation.parentId, mutation.at)
        is LibraryMutation.RenameFolder ->
            libraryRepository.renameFolder(mutation.id, mutation.name, mutation.at)
        is LibraryMutation.MoveFolder ->
            libraryRepository.moveFolder(mutation.id, mutation.parentId, mutation.at)
        is LibraryMutation.MoveTemplate ->
            libraryRepository.moveTemplatesToFolder(listOf(mutation.id), mutation.folderId, mutation.at)
        is LibraryMutation.CreateAndAssignTag ->
            libraryRepository.createTagAndAssign(mutation.id, mutation.name, mutation.templateId, mutation.at)
        is LibraryMutation.AssignTag -> libraryRepository.addTag(mutation.templateId, mutation.tagId)
        is LibraryMutation.UnassignTag -> libraryRepository.removeTag(mutation.templateId, mutation.tagId)
        is LibraryMutation.SetPinned ->
            if (mutation.pinned) {
                libraryRepository.pin(mutation.templateId)
            } else {
                libraryRepository.unpin(mutation.templateId)
            }
        is LibraryMutation.ReorderPinned -> libraryRepository.reorderPinned(mutation.ids)
        is LibraryMutation.ArchiveTemplate ->
            when (val id = mutation.id) {
                is com.alexandr5476.lifetracing.domain.LibraryTemplateId.Activity ->
                    libraryRepository.archiveActivityTemplate(id.id, mutation.at)
                is com.alexandr5476.lifetracing.domain.LibraryTemplateId.Sequence ->
                    libraryRepository.archiveSequenceTemplate(id.id, mutation.at)
            }
        is LibraryMutation.DeleteEmptyFolder ->
            libraryRepository.deleteEmptyFolder(mutation.id, mutation.at)
        is LibraryMutation.DeleteFolderMovingContents ->
            libraryRepository.deleteFolderMovingContents(mutation.id, mutation.destinationId, mutation.at)
        is LibraryMutation.DeleteFolderAndArchiveContents ->
            libraryRepository.deleteFolderAndArchiveContents(mutation.id, mutation.at)
    }
}

internal class DailyControllerOwner(
    factory: () -> DailyController,
) {
    private val controller = lazy(LazyThreadSafetyMode.SYNCHRONIZED, factory)

    fun get(): DailyController = controller.value
}

/** Process-local lazy ownership; instrumentation can discard an isolated owner without global resets. */
internal class RuntimeGraphOwner(
    private val create: (Context) -> LifeTracingRuntimeGraph,
) {
    @Volatile
    private var instance: LifeTracingRuntimeGraph? = null

    fun get(context: Context): LifeTracingRuntimeGraph =
        instance ?: synchronized(this) {
            instance ?: create(context).also { instance = it }
        }
}

private fun executeReplacement(
    expected: com.alexandr5476.lifetracing.domain.ActivityExecution,
    command: LauncherDurableCommand,
    repo: ActivityCommandRepository,
    library: LibraryRepository,
): LauncherCommit.Activity {
    val result =
        when (command) {
            is LauncherDurableCommand.StartActivity ->
                repo.replaceLive(
                    expected,
                    ActivityEntrySource.Template(command.templateId),
                    command.at,
                    command.expectedRevision,
                )
            is LauncherDurableCommand.Authored -> {
                val creation = command.creation as AuthoredLaunch.Activity
                library.executeNewActivity(creation.draft, creation.saveToLibrary, command.at, command.zoneId, expected)
            }
            is LauncherDurableCommand.OneOff ->
                repo.replaceLive(
                    expected,
                    ActivityEntrySource.OneOff(command.draft),
                    command.at,
                )
            is LauncherDurableCommand.CompleteNoLive -> {
                val values =
                    command.override
                        ?.let {
                            listOf(
                                ActivityEntryValueOverride(
                                    ActivityEntryFieldReference.Template(it.fieldId),
                                    it.toEntryValue(),
                                ),
                            )
                        }.orEmpty()
                repo.replaceLive(
                    expected,
                    ActivityEntrySource.Template(command.templateId),
                    command.at,
                    command.expectedRevision,
                    values,
                )
            }
            else -> error("Select an activity to replace the current one")
        }
    return LauncherCommit.Activity(result.id, result.completedAt == null)
}

private fun runtimeCoordinator(
    context: Context,
    repositories: LifeTracingRepositories,
    scope: kotlinx.coroutines.CoroutineScope,
    wallClock: AndroidWallClock,
    notificationCue: RuntimeNotificationCue?,
): AndroidRuntimeCoordinator =
    AndroidRuntimeCoordinator(
        repositories.live,
        wallClock,
        AndroidMonotonicClock,
        AndroidRuntimeDeadlineScheduler(context),
        CoroutineInProcessRuntimeDeadlineDriver(scope, AndroidMonotonicClock),
        AndroidRuntimeFeedbackDispatcher.create(context, scope, notificationCue),
        AndroidRuntimeNotificationPublisher(context),
        RuntimeCommands(repositories.preview) {
            AppLanguageController.forBackground(context).getString(R.string.continuous_loss)
        },
    )
