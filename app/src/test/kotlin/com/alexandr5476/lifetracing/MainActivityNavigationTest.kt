package com.alexandr5476.lifetracing

import androidx.navigation3.runtime.NavKey
import com.alexandr5476.lifetracing.daily.LocalDateBoundaryScheduler
import com.alexandr5476.lifetracing.domain.ActivityExecutionStatistics
import com.alexandr5476.lifetracing.domain.ActivitySnapshotId
import com.alexandr5476.lifetracing.domain.CalendarTemporalContext
import com.alexandr5476.lifetracing.domain.CancelledPlanPage
import com.alexandr5476.lifetracing.domain.CatalogPage
import com.alexandr5476.lifetracing.domain.CompletedSequenceHistoryRoot
import com.alexandr5476.lifetracing.domain.NoLiveTimeAccounting
import com.alexandr5476.lifetracing.domain.PlanActionIdentity
import com.alexandr5476.lifetracing.domain.PlanEntryId
import com.alexandr5476.lifetracing.domain.PlanEntryStatus
import com.alexandr5476.lifetracing.domain.PlanTarget
import com.alexandr5476.lifetracing.domain.PlanTrackableKind
import com.alexandr5476.lifetracing.domain.SequenceExecutionId
import com.alexandr5476.lifetracing.domain.SequenceExecutionStatus
import com.alexandr5476.lifetracing.domain.SequenceHistoryDetail
import com.alexandr5476.lifetracing.domain.SequenceSnapshotId
import com.alexandr5476.lifetracing.domain.SequenceSnapshotSettings
import com.alexandr5476.lifetracing.domain.StatisticsPeriod
import com.alexandr5476.lifetracing.domain.StatisticsSeriesId
import com.alexandr5476.lifetracing.domain.WeekPlanQuery
import com.alexandr5476.lifetracing.domain.WeekPlanRead
import com.alexandr5476.lifetracing.history.HistoryDetailLoad
import com.alexandr5476.lifetracing.history.SequenceHistoryMutationAction
import com.alexandr5476.lifetracing.history.SequenceHistoryMutationController
import com.alexandr5476.lifetracing.history.SequenceHistoryMutationRouteSessionOwner
import com.alexandr5476.lifetracing.history.SequenceHistoryTimestampTarget
import com.alexandr5476.lifetracing.plan.PlanController
import com.alexandr5476.lifetracing.plan.PlanControllerOwner
import com.alexandr5476.lifetracing.plan.PlanExecutionOrigin
import com.alexandr5476.lifetracing.plan.PlanLoad
import com.alexandr5476.lifetracing.statistics.StatisticsController
import com.alexandr5476.lifetracing.statistics.StatisticsControllerOwner
import com.alexandr5476.lifetracing.statistics.StatisticsSeriesDetailController
import com.alexandr5476.lifetracing.statistics.StatisticsSeriesDetailRouteSessionOwner
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class MainActivityNavigationTest {
    @Test
    @Suppress("LongMethod")
    fun planExecutionNavigationInvalidatesDeferredReadsAndBoundariesAcrossEveryReturnPath() =
        runBlocking {
            for (returnPath in listOf("back", "normalize", "complete", "live")) {
                val stack: MutableList<NavKey> = mutableListOf(DailyRoot, PlanRoot)
                val owner = PlanControllerOwner()
                val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
                val semantic = MutableStateFlow(0L)
                var zone = ZoneId.of("Europe/Berlin")
                var now = Instant.parse("2026-10-25T00:30:00Z")
                val queries = mutableListOf<WeekPlanQuery>()
                val pending =
                    Channel<CompletableDeferred<Unit>>(
                        Channel.UNLIMITED,
                    )
                var arms = 0
                var cancels = 0
                var boundary: (() -> Unit)? = null
                val scheduler =
                    object : LocalDateBoundaryScheduler {
                        override fun arm(
                            now: Instant,
                            zoneId: ZoneId,
                            exactBoundary: Instant?,
                            onBoundary: () -> Unit,
                        ) {
                            arms++
                            boundary = onBoundary
                        }

                        override fun cancel() {
                            cancels++
                        }
                    }
                val controller =
                    owner.get {
                        PlanController(
                            scope,
                            { query ->
                                queries += query
                                val release = CompletableDeferred<Unit>()
                                pending.send(release)
                                release.await()
                                WeekPlanRead(
                                    query.weekStart,
                                    query.selectedDate,
                                    emptyList(),
                                    emptyList(),
                                    emptyList(),
                                    CalendarTemporalContext(
                                        query.now,
                                        requireNotNull(query.zoneId),
                                    ),
                                )
                            },
                            { CatalogPage() },
                            { CancelledPlanPage(emptyList(), false) },
                            {},
                            { now },
                            { zone },
                            semantic,
                            scheduler,
                            initiallyVisible = false,
                        )
                    }
                try {
                    owner.onRouteVisibilityChanged(stack.lastOrNull() is PlanRoot)
                    owner.onRouteVisibilityChanged(stack.lastOrNull() is PlanRoot)
                    val obsolete = withTimeout(2_000) { pending.receive() }
                    assertEquals(1, queries.size)
                    val selected = controller.state.value.selectedDate
                    val captured = requireNotNull(boundary)
                    stack.add(PlanExecutionRoot(emptyList(), "PLAN"))
                    owner.onRouteVisibilityChanged(stack.lastOrNull() is PlanRoot)
                    owner.onRouteVisibilityChanged(stack.lastOrNull() is PlanRoot)
                    assertEquals(1, cancels)
                    val hiddenArms = arms
                    zone = ZoneId.of("Pacific/Auckland")
                    now = now.plusSeconds(86_400)
                    semantic.value++
                    obsolete.complete(Unit)
                    captured()
                    assertEquals(1, queries.size)
                    assertEquals(hiddenArms, arms)
                    assertTrue(controller.state.value.week is PlanLoad.Loading)
                    when (returnPath) {
                        "normalize" -> stack.normalizeRestoredPlanExecution()
                        "live" -> {
                            stack.removeAt(stack.lastIndex)
                            stack.removePlan()
                        }
                        else -> stack.removeAt(stack.lastIndex)
                    }
                    owner.onRouteVisibilityChanged(stack.lastOrNull() is PlanRoot)
                    if (returnPath == "live") {
                        assertEquals(1, queries.size)
                    } else {
                        val fresh = withTimeout(2_000) { pending.receive() }
                        owner.onRouteVisibilityChanged(true)
                        assertEquals(2, queries.size)
                        assertEquals(zone, queries.last().zoneId)
                        assertEquals(selected, queries.last().selectedDate)
                        fresh.complete(Unit)
                        assertTrue(controller.state.value.week is PlanLoad.Content)
                        assertEquals(selected, controller.state.value.selectedDate)
                        stack.removePlan()
                        owner.onRouteVisibilityChanged(false)
                        semantic.value++
                        captured()
                        assertEquals(2, queries.size)
                    }
                } finally {
                    controller.close()
                    scope.cancel()
                }
            }
        }

    @Test
    fun archives_is_a_secondary_settings_entry_and_back_preserves_the_surrounding_stack() {
        val stack: MutableList<NavKey> = mutableListOf(DailyRoot, LibraryRoot, SettingsRoot)
        stack.openArchivedTemplates()
        stack.openArchivedTemplates()
        assertEquals(listOf(DailyRoot, LibraryRoot, SettingsRoot, ArchivedTemplatesRoot), stack)
        stack.removeArchivedTemplates()
        stack.removeArchivedTemplates()
        assertEquals(listOf(DailyRoot, LibraryRoot, SettingsRoot), stack)
        stack.removeSettings()
        assertEquals(listOf(DailyRoot, LibraryRoot), stack)
        stack.openArchivedTemplates()
        assertEquals(listOf(DailyRoot, LibraryRoot), stack)
    }

    @Test
    fun settings_uses_the_daily_stack_and_back_removes_only_its_current_entry() {
        val stack: MutableList<NavKey> = mutableListOf(DailyRoot, LibraryRoot)
        stack.openSettings()
        stack.openSettings()
        assertEquals(listOf(DailyRoot, LibraryRoot, SettingsRoot), stack)
        stack.removeSettings()
        assertEquals(listOf(DailyRoot, LibraryRoot), stack)
        stack.removeSettings()
        assertEquals(listOf(DailyRoot, LibraryRoot), stack)
    }

    @Test
    fun restored_settings_identity_needs_no_session_normalization() {
        val restored: MutableList<NavKey> = mutableListOf(DailyRoot, SettingsRoot)
        restored.normalizeRestoredStartActivity()
        restored.normalizeRestoredPlanExecution()
        restored.normalizeRestoredActivityTemplateEditor()
        restored.normalizeRestoredManualActivityEntry()
        restored.normalizeRestoredStatisticsSeriesDetail(
            StatisticsSeriesDetailRoot("unrelated"),
            StatisticsSeriesDetailRouteSessionOwner(),
            null,
        )
        assertEquals(listOf(DailyRoot, SettingsRoot), restored)
        restored.removeSettings()
        assertEquals(dailyInitialBackStack, restored)
    }

    @Test
    fun launcherUsesTheSingleDailyBackStackAndOnlyPopsItsOwnEntry() {
        val backStack = dailyInitialBackStack.toMutableList()

        backStack.openStartActivity()
        backStack.openStartActivity()

        assertEquals(listOf(DailyRoot, StartActivityRoot), backStack)
        backStack.removeStartActivity()
        assertEquals(listOf(DailyRoot), backStack)
    }

    @Test
    fun committedReturnSelectsTodayBeforeRemovingOnlyTheLauncher() {
        val backStack: MutableList<NavKey> = mutableListOf(DailyRoot, StartActivityRoot)
        val events = mutableListOf<String>()

        backStack.completeStartActivity { events += "today" }

        assertEquals(listOf("today"), events)
        assertEquals(listOf(DailyRoot), backStack)
    }

    @Test
    fun restoredLauncherWithoutItsRetainedSessionReturnsToCanonicalDaily() {
        val backStack: MutableList<NavKey> = mutableListOf(DailyRoot, StartActivityRoot)

        backStack.normalizeRestoredStartActivity()

        assertEquals(listOf(DailyRoot), backStack)
    }

    @Test
    fun libraryUsesTheExistingDailyBackStackWithoutChangingLauncherSemantics() {
        val backStack = dailyInitialBackStack.toMutableList()

        backStack.openLibrary()
        backStack.openLibrary()

        assertEquals(listOf(DailyRoot, LibraryRoot), backStack)
        backStack.removeLibrary()
        assertEquals(listOf(DailyRoot), backStack)
    }

    @Test
    fun planUsesOneDailyOwnedDestinationAndBackOnlyPopsPlan() {
        val backStack = dailyInitialBackStack.toMutableList()

        backStack.openPlan()
        backStack.openPlan()

        assertEquals(listOf(DailyRoot, PlanRoot), backStack)
        backStack.removePlan()
        assertEquals(listOf(DailyRoot), backStack)
    }

    @Test
    fun historyAndDurableDetailRoutesUseTheExistingDailyBackStack() {
        val backStack = dailyInitialBackStack.toMutableList()

        backStack.openHistory()
        backStack.openHistory()
        backStack.openActivityHistoryDetail("activity")
        backStack.openActivityHistoryDetail("other")
        backStack.removeActivityHistoryDetail("stale")
        assertEquals(listOf(DailyRoot, HistoryRoot, ActivityHistoryDetailRoot("activity")), backStack)
        backStack.removeActivityHistoryDetail("activity")
        assertEquals(listOf(DailyRoot, HistoryRoot), backStack)
        backStack.openSequenceHistoryDetail("sequence")
        backStack.openSequenceHistoryDetail("other")
        backStack.removeSequenceHistoryDetail("other")

        assertEquals(listOf(DailyRoot, HistoryRoot, SequenceHistoryDetailRoot("sequence")), backStack)
        backStack.removeSequenceHistoryDetail("sequence")
        backStack.removeHistory()
        assertEquals(listOf(DailyRoot), backStack)
    }

    @Test
    fun statisticsUsesDailyStackOpenIsIdempotentAndBackRemovesOnlyStatistics() {
        val backStack = dailyInitialBackStack.toMutableList()
        backStack.openLibrary()
        backStack.openStatistics()
        backStack.openStatistics()
        assertEquals(listOf(DailyRoot, LibraryRoot, StatisticsRoot), backStack)

        backStack.removeStatistics()
        assertEquals(listOf(DailyRoot, LibraryRoot), backStack)
        backStack.removeLibrary()
        backStack.openPlan()
        backStack.openStatistics()
        backStack.removeStatistics()
        assertEquals(listOf(DailyRoot, PlanRoot), backStack)
        backStack.removePlan()
        backStack.openHistory()
        backStack.openStatistics()
        backStack.removeStatistics()
        assertEquals(listOf(DailyRoot, HistoryRoot), backStack)
    }

    @Test
    fun statisticsDetailAcquiresOnlyFromOverviewAndBackRetainsItsControllerAndPeriod() =
        runBlocking {
            val stack: MutableList<NavKey> = mutableListOf(DailyRoot, StatisticsRoot)
            val overview = StatisticsControllerOwner()
            val overviewFactory = { period: StatisticsPeriod ->
                StatisticsController(this, period) { error("Read failure") }
            }
            val controller = requireNotNull(overview.controllerForRoute(true, overviewFactory))
            val selected = StatisticsPeriod.Day(LocalDate.parse("2026-08-20"))
            controller.selectPeriod(selected)
            val sessions = StatisticsSeriesDetailRouteSessionOwner()
            val acquired = mutableListOf<Pair<StatisticsSeriesId, StatisticsPeriod>>()
            val create = { id: StatisticsSeriesId, period: StatisticsPeriod ->
                acquired += id to period
                StatisticsSeriesDetailController(this, id, period) { _, _ -> error("Read failure") }
            }

            stack.openStatisticsSeriesDetail(ActivityExecutionStatistics.ONE_OFF_BUCKET_ID, selected, sessions, create)
            assertEquals(listOf(DailyRoot, StatisticsRoot), stack)
            assertNull(sessions.activeSession)

            val id = StatisticsSeriesId("series-a")
            stack.openStatisticsSeriesDetail(id, controller.state.value.selectedPeriod, sessions, create)
            overview.returnFocus.series = id
            val session = requireNotNull(sessions.activeSession)
            val route = stack.last() as StatisticsSeriesDetailRoot
            stack.openStatisticsSeriesDetail(id, StatisticsPeriod.AllTime, sessions, create)
            stack.openStatisticsSeriesDetail(StatisticsSeriesId("other"), StatisticsPeriod.AllTime, sessions, create)
            assertEquals(listOf(id to selected), acquired)
            assertEquals(listOf(DailyRoot, StatisticsRoot, StatisticsSeriesDetailRoot(id.value)), stack)
            assertSame(controller, overview.controllerForRoute(false) { error("Unexpected overview acquisition") })
            assertSame(session, sessions.activeSession)

            stack.handleStatisticsSeriesDetailBack(route, session, sessions)
            assertEquals(listOf(DailyRoot, StatisticsRoot), stack)
            assertSame(controller, overview.controllerForRoute(true) { error("Unexpected overview acquisition") })
            assertEquals(selected, controller.state.value.selectedPeriod)
            assertEquals(id, overview.returnFocus.series)
            assertNull(sessions.activeSession)
            assertEquals(listOf(id to selected), acquired)

            overview.onRouteExited()
            assertNull(overview.returnFocus.series)
            stack.removeStatistics()
            assertNull(overview.controllerForRoute(false) { error("Outgoing entry tried to create a controller") })
            assertEquals(listOf(DailyRoot), stack)
        }

    @Test
    fun restoredStatisticsSeriesDetailWithoutSessionReturnsToOverview() {
        val route = StatisticsSeriesDetailRoot("series")
        val stack: MutableList<NavKey> = mutableListOf(DailyRoot, StatisticsRoot, route)
        stack.normalizeRestoredStatisticsSeriesDetail(route, StatisticsSeriesDetailRouteSessionOwner(), null)
        assertEquals(listOf(DailyRoot, StatisticsRoot), stack)
    }

    @Test
    fun staleStatisticsBackCannotCloseReplacementWithTheSameSeriesId() =
        runBlocking {
            val id = StatisticsSeriesId("series")
            val stack: MutableList<NavKey> = mutableListOf(DailyRoot, StatisticsRoot)
            val sessions = StatisticsSeriesDetailRouteSessionOwner()
            val create = { seriesId: StatisticsSeriesId, period: StatisticsPeriod ->
                StatisticsSeriesDetailController(this, seriesId, period) { _, _ -> error("Read failure") }
            }
            val first = sessions.acquire(id, StatisticsPeriod.AllTime, create)
            val route = StatisticsSeriesDetailRoot(id.value)
            stack.add(route)
            val staleBack = { stack.handleStatisticsSeriesDetailBack(route, first, sessions) }
            sessions.release(first)
            val replacement = sessions.acquire(id, StatisticsPeriod.AllTime, create)
            staleBack()
            assertSame(replacement, sessions.activeSession)
            assertSame(route, stack.last())
            stack.handleStatisticsSeriesDetailBack(route, replacement, sessions)
            assertNull(sessions.activeSession)
            assertEquals(listOf(DailyRoot, StatisticsRoot), stack)
        }

    @Test
    fun restoredStatisticsNormalizationRejectsAnOutgoingRouteEvenWithIdenticalSeriesId() =
        runBlocking {
            val id = StatisticsSeriesId("series")
            val outgoing = StatisticsSeriesDetailRoot(id.value)
            val current = StatisticsSeriesDetailRoot(id.value)
            val stack: MutableList<NavKey> = mutableListOf(DailyRoot, StatisticsRoot, current)
            val sessions = StatisticsSeriesDetailRouteSessionOwner()
            stack.normalizeRestoredStatisticsSeriesDetail(outgoing, sessions, null)
            assertSame(current, stack.last())

            val retained =
                sessions.acquire(id, StatisticsPeriod.AllTime) { seriesId, period ->
                    StatisticsSeriesDetailController(this, seriesId, period) { _, _ -> error("Read failure") }
                }
            stack.normalizeRestoredStatisticsSeriesDetail(current, sessions, null)
            stack.normalizeRestoredStatisticsSeriesDetail(current, sessions, retained)
            assertSame(current, stack.last())
            assertSame(retained, sessions.activeSession)
            assertTrue(stack.ownsStatisticsSeriesDetail(current, retained, sessions))
        }

    @Test
    fun sequenceHistoryBackConsumesTransientThenReleasesIdleSessionAndReopensFresh() =
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
            val detail = sequenceDetail()
            val owner = SequenceHistoryMutationRouteSessionOwner()
            val executionId = detail.root.executionId
            var created = 0

            fun acquire() =
                owner.acquire(executionId) {
                    created++
                    sequenceController(scope, detail)
                }
            val first = acquire()
            withTimeout(2_000) { first.controller.state.first { it.load is HistoryDetailLoad.Content } }
            val backStack: MutableList<NavKey> =
                mutableListOf(DailyRoot, HistoryRoot, SequenceHistoryDetailRoot(executionId.value))

            first.controller.dispatch(SequenceHistoryMutationAction.BeginTiming)
            backStack.handleSequenceHistoryDetailBack(executionId.value, owner)
            assertEquals(3, backStack.size)
            assertTrue(owner.activeSession === first)
            assertNull(first.controller.state.value.timingDraft)

            backStack.handleSequenceHistoryDetailBack(executionId.value, owner)
            assertEquals(listOf(DailyRoot, HistoryRoot), backStack)
            assertNull(owner.activeSession)
            backStack.handleSequenceHistoryDetailBack(executionId.value, owner)
            assertEquals(listOf(DailyRoot, HistoryRoot), backStack)
            assertNull(owner.activeSession)
            backStack.openSequenceHistoryDetail(executionId.value)
            val reopened = acquire()
            assertFalse(reopened === first)
            assertEquals(2, created)
            owner.release(reopened)
            scope.cancel()
        }

    @Test
    fun sequenceHistoryBackDoesNotPopOrReleaseWhileMutationIsInFlight() =
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
            val detail = sequenceDetail()
            val gate = CompletableDeferred<Unit>()
            val owner = SequenceHistoryMutationRouteSessionOwner()
            val session =
                owner.acquire(detail.root.executionId) {
                    sequenceController(scope, detail) { gate.await() }
                }
            withTimeout(2_000) { session.controller.state.first { it.load is HistoryDetailLoad.Content } }
            val backStack: MutableList<NavKey> =
                mutableListOf(DailyRoot, HistoryRoot, SequenceHistoryDetailRoot(detail.root.executionId.value))
            session.controller.dispatch(SequenceHistoryMutationAction.BeginTiming)
            session.controller.dispatch(
                SequenceHistoryMutationAction.EditTimestamp(
                    SequenceHistoryTimestampTarget.RootEndedAt,
                    "2026-01-01T00:11:00",
                ),
            )
            session.controller.dispatch(SequenceHistoryMutationAction.ReviewTiming)
            session.controller.dispatch(SequenceHistoryMutationAction.ConfirmTiming)
            assertTrue(session.controller.state.value.isMutating)

            backStack.handleSequenceHistoryDetailBack(detail.root.executionId.value, owner)

            assertEquals(3, backStack.size)
            assertTrue(owner.activeSession === session)
            gate.complete(Unit)
            withTimeout(2_000) { session.controller.state.first { !it.isMutating } }
            owner.release(session)
            scope.cancel()
        }

    @Test
    fun manualHistoryRouteBackRestoreAndSuccessfulDeliveryAreExactlyOnce() {
        val backStack: MutableList<NavKey> = mutableListOf(DailyRoot, HistoryRoot)
        var reloads = 0

        backStack.openManualActivityEntry()
        backStack.openManualActivityEntry()
        assertEquals(listOf(DailyRoot, HistoryRoot, ManualActivityEntryRoot), backStack)
        backStack.completeManualActivityEntry { reloads++ }
        backStack.completeManualActivityEntry { reloads++ }
        assertEquals(1, reloads)
        assertEquals(listOf(DailyRoot, HistoryRoot), backStack)

        backStack.openManualActivityEntry()
        backStack.normalizeRestoredManualActivityEntry()
        assertEquals(listOf(DailyRoot, HistoryRoot), backStack)
        assertEquals(1, reloads)
    }

    @Test
    fun planExecutionKeepsOneExactRouteAndRestoredRouteNormalizesToItsOrigin() {
        val backStack: MutableList<NavKey> = mutableListOf(DailyRoot, PlanRoot)
        val first = planIdentity("plan-a")
        val second = planIdentity("plan-b")

        backStack.openPlanExecution(first, PlanExecutionOrigin.PLAN)
        backStack.openPlanExecution(second, PlanExecutionOrigin.PLAN)
        assertEquals(
            listOf(DailyRoot, PlanRoot, PlanExecutionRoot(first.routeIdentity(), PlanExecutionOrigin.PLAN.name)),
            backStack,
        )

        backStack.removePlanExecution(second, PlanExecutionOrigin.PLAN)
        assertEquals(
            listOf(DailyRoot, PlanRoot, PlanExecutionRoot(first.routeIdentity(), PlanExecutionOrigin.PLAN.name)),
            backStack,
        )
        backStack.normalizeRestoredPlanExecution()
        assertEquals(listOf(DailyRoot, PlanRoot), backStack)
    }

    @Test
    fun planExecutionRouteMatchesTheFullIdentityAndOrigin() {
        val identity = planIdentity("plan")
        val route = PlanExecutionRoot(identity.routeIdentity(), PlanExecutionOrigin.DAILY.name)

        assertTrue(route.matches(identity, PlanExecutionOrigin.DAILY))
        assertFalse(
            route.matches(identity.copy(updatedAt = identity.updatedAt.plusSeconds(1)), PlanExecutionOrigin.DAILY),
        )
        assertFalse(
            route.matches(
                identity.copy(target = PlanTarget.Week(LocalDate.parse("2026-09-14"))),
                PlanExecutionOrigin.DAILY,
            ),
        )
        assertFalse(route.matches(identity, PlanExecutionOrigin.PLAN))
    }

    @Test
    fun restoredPlanExecutionWithoutRetainedSessionNormalizesWithoutAcquisition() {
        val identity = planIdentity("restored")
        val backStack: MutableList<NavKey> =
            mutableListOf(
                DailyRoot,
                PlanExecutionRoot(identity.routeIdentity(), PlanExecutionOrigin.DAILY.name),
            )

        backStack.normalizeRestoredPlanExecution()

        assertEquals(listOf(DailyRoot), backStack)
    }

    @Test
    fun planAndCatalogShareLiveDestinationsButAnInstantCompletionKeepsTheExactOrigin() {
        val source = PlanExecutionRoot(planIdentity("plan-a").routeIdentity(), PlanExecutionOrigin.PLAN.name)
        val unrelated = PlanExecutionRoot(planIdentity("plan-b").routeIdentity(), PlanExecutionOrigin.PLAN.name)
        for (live in listOf(false, true)) {
            val stack: MutableList<NavKey> = mutableListOf(DailyRoot, PlanRoot, source)
            var refreshes = 0
            stack.completeStartActivity(live, unrelated) { refreshes++ }
            assertEquals(listOf(DailyRoot, PlanRoot, source), stack)
            repeat(2) { stack.completeStartActivity(live, source) { refreshes++ } }
            assertEquals(1, refreshes)
            assertEquals(if (live) listOf(DailyRoot) else listOf(DailyRoot, PlanRoot), stack)
        }
    }

    @Test
    fun confirmedHistoryEntryKeepsItsLibraryOriginAndRefreshesOnlyOnce() {
        val stack: MutableList<NavKey> = mutableListOf(DailyRoot, LibraryRoot, StartActivityRoot)
        var refreshes = 0
        repeat(2) { stack.completeStartActivity(isLive = false) { refreshes++ } }
        assertEquals(listOf(DailyRoot, LibraryRoot), stack)
        assertEquals(1, refreshes)
    }

    @Test
    fun confirmedLibraryStartReturnsToASingleDayAndRejectsReplayedCompletion() {
        val backStack: MutableList<NavKey> = mutableListOf(DailyRoot, LibraryRoot)

        backStack.openStartActivity()
        var refreshes = 0
        backStack.completeStartActivity { refreshes++ }
        backStack.completeStartActivity { refreshes++ }

        assertEquals(listOf(DailyRoot), backStack)
        assertEquals(1, refreshes)
    }

    @Test
    fun committedEditorRefreshesAndPopsExactlyOnce() {
        val backStack: MutableList<NavKey> =
            mutableListOf(DailyRoot, LibraryRoot, ExistingActivityTemplateEditor("activity"))
        var refreshes = 0

        backStack.completeActivityTemplateEditor { refreshes++ }

        assertEquals(1, refreshes)
        assertEquals(listOf(DailyRoot, LibraryRoot), backStack)
        backStack.completeActivityTemplateEditor { refreshes++ }
        assertEquals(1, refreshes)
        assertEquals(listOf(DailyRoot, LibraryRoot), backStack)
    }

    @Test
    fun restoredEditorWithoutAnInMemorySessionReturnsToLibraryInsteadOfCreatingABlankDraft() {
        val backStack: MutableList<NavKey> = mutableListOf(DailyRoot, LibraryRoot, NewActivityTemplateEditor)

        backStack.normalizeRestoredActivityTemplateEditor()

        assertEquals(listOf(DailyRoot, LibraryRoot), backStack)
    }

    @Test
    fun sequenceEditorUsesDistinctRoutesAndRestoresToLibraryWithoutADraft() {
        val backStack: MutableList<NavKey> = mutableListOf(DailyRoot, LibraryRoot)

        backStack.openNewSequenceTemplateEditor()
        assertEquals(listOf(DailyRoot, LibraryRoot, NewSequenceTemplateEditor), backStack)
        backStack.normalizeRestoredSequenceTemplateEditor()
        backStack.openExistingSequenceTemplateEditor("sequence")
        assertEquals(listOf(DailyRoot, LibraryRoot, ExistingSequenceTemplateEditor("sequence")), backStack)
        backStack.normalizeRestoredSequenceTemplateEditor()
        assertEquals(listOf(DailyRoot, LibraryRoot), backStack)
    }

    @Test
    fun committedSequenceEditorRefreshesAndPopsOnce() {
        val backStack: MutableList<NavKey> =
            mutableListOf(DailyRoot, LibraryRoot, ExistingSequenceTemplateEditor("sequence"))
        var refreshes = 0

        backStack.completeSequenceTemplateEditor { refreshes++ }
        backStack.completeSequenceTemplateEditor { refreshes++ }

        assertEquals(1, refreshes)
        assertEquals(listOf(DailyRoot, LibraryRoot), backStack)
    }

    @Test
    fun expandedSequenceRouteRetainsItsConcreteExecutionIdentity() {
        val backStack = dailyInitialBackStack.toMutableList()

        backStack.openExpandedLiveSequence("sequence-a")
        backStack.openExpandedLiveSequence("sequence-b")

        assertEquals(listOf(DailyRoot, ExpandedLiveSequenceRoot("sequence-a")), backStack)
    }

    @Test
    fun staleExpandedRouteCanOnlyRemoveItsOwnExecutionEntry() {
        val backStack: MutableList<NavKey> = mutableListOf(DailyRoot, ExpandedLiveSequenceRoot("sequence-b"))

        backStack.removeExpandedLiveSequence("sequence-a")
        assertEquals(listOf(DailyRoot, ExpandedLiveSequenceRoot("sequence-b")), backStack)

        backStack.removeExpandedLiveSequence("sequence-b")
        assertEquals(listOf(DailyRoot), backStack)
    }

    private fun planIdentity(id: String) =
        PlanActionIdentity(
            PlanEntryId(id),
            PlanTrackableKind.ACTIVITY,
            ActivitySnapshotId("snapshot-$id"),
            null,
            PlanTarget.FloatingDay(LocalDate.parse("2026-09-15")),
            PlanEntryStatus.PLANNED,
            1,
            Instant.parse("2026-09-15T10:00:00Z"),
        )

    private fun sequenceController(
        scope: CoroutineScope,
        detail: SequenceHistoryDetail,
        correctTiming: suspend () -> Unit = {},
    ) = SequenceHistoryMutationController(
        scope,
        detail.root.executionId,
        { detail },
        { _, _, _ -> correctTiming() },
        { _, _, _ -> error("unexpected") },
        { _, _, _ -> error("unexpected") },
    )

    private fun sequenceDetail() =
        SequenceHistoryDetail(
            CompletedSequenceHistoryRoot(
                SequenceExecutionId("sequence-history"),
                SequenceSnapshotId("snapshot"),
                LocalDate.parse("2026-01-01"),
                Instant.parse("2026-01-01T00:10:00Z"),
                Instant.parse("2026-01-01T00:00:00Z"),
                SequenceExecutionStatus.COMPLETED,
                Duration.ofMinutes(10),
                Duration.ZERO,
                Duration.ofMinutes(10),
                null,
                "Sequence",
                null,
                java.time.ZoneOffset.UTC,
                null,
            ),
            Instant.parse("2026-01-01T01:00:00Z"),
            ZoneOffset.UTC,
            SequenceSnapshotSettings(
                true,
                Duration.ZERO,
                Duration.ZERO,
                true,
                true,
                false,
                true,
                true,
                NoLiveTimeAccounting.ACTIVE,
            ),
            emptyList(),
            emptyList(),
            emptyList(),
        )
}
