package com.alexandr5476.lifetracing.launcher

import com.alexandr5476.lifetracing.domain.ActivityExecutionId
import com.alexandr5476.lifetracing.domain.ActivityLaunchMainValue
import com.alexandr5476.lifetracing.domain.ActivityTemplate
import com.alexandr5476.lifetracing.domain.ActivityTemplateField
import com.alexandr5476.lifetracing.domain.ActivityTemplateFieldId
import com.alexandr5476.lifetracing.domain.ActivityTemplateId
import com.alexandr5476.lifetracing.domain.ActivityTemplateSettings
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.ExpiredFinishTimerStartException
import com.alexandr5476.lifetracing.domain.Folder
import com.alexandr5476.lifetracing.domain.FolderId
import com.alexandr5476.lifetracing.domain.LibraryContents
import com.alexandr5476.lifetracing.domain.LibraryLaunchTarget
import com.alexandr5476.lifetracing.domain.LibraryTemplateId
import com.alexandr5476.lifetracing.domain.LibraryTrackable
import com.alexandr5476.lifetracing.domain.LiveSessionConflictException
import com.alexandr5476.lifetracing.domain.SequenceExecutionId
import com.alexandr5476.lifetracing.domain.SequenceTemplateId
import com.alexandr5476.lifetracing.domain.StaleLauncherTargetException
import com.alexandr5476.lifetracing.domain.StatisticsSeriesId
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.domain.WallClock
import com.alexandr5476.lifetracing.domain.toAuthoringDraft
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@Suppress("LargeClass", "MaxLineLength") // Launcher boundary scenarios share one focused harness.
class StartActivityControllerTest {
    @Test
    fun authoredCountdownIsCancellableBeforeAnyLibraryOrExecutionWrite() =
        runBlocking {
            val harness = Harness()
            val controller = harness.controller(this)
            val creation =
                AuthoredLaunch.Activity(
                    template("Edited", countdown = Duration.ofSeconds(3)).toAuthoringDraft(),
                    true,
                )
            controller.launchCreation(creation)
            controller.awaitPreflight()
            assertTrue(harness.commands.isEmpty())
            controller.dispatch(StartActivityAction.CancelPreflight)
            harness.scheduler.fireLatestTwice()
            assertTrue(harness.commands.isEmpty())
            controller.launchCreation(creation)
            controller.awaitPreflight()
            harness.scheduler.fireLatestTwice()
            controller.awaitCommitted()
            assertEquals(creation, (harness.commands.single() as LauncherDurableCommand.Authored).creation)
            assertEquals(1, harness.coordinationCalls)
        }

    @Test
    fun authoredLiveConflictCanBeAbandonedWithoutSavingAndMarkCanRunBesideIt() =
        runBlocking {
            val harness = Harness().apply { live = true }
            val controller = harness.controller(this)
            val timed = AuthoredLaunch.Activity(template("Timed").toAuthoringDraft(), true)
            controller.launchCreation(timed)
            controller.awaitConflict()
            assertTrue(harness.commands.isEmpty())
            controller.resetCreation()
            val mark =
                AuthoredLaunch.Activity(
                    template("Note", TimeTrackingMode.NO_LIVE_TRACKING).toAuthoringDraft(),
                    false,
                )
            controller.launchCreation(mark)
            controller.awaitCommitted()
            assertEquals(mark, (harness.commands.single() as LauncherDurableCommand.Authored).creation)
            assertEquals(0, harness.coordinationCalls)
        }

    @Test
    fun homeUsesBoundedRecentOrderedPinnedAndRetryWithoutHydratingTargets() =
        runBlocking {
            val harness = Harness()
            harness.homeFailure = IllegalStateException("read failed")
            val controller = harness.controller(this)
            controller.awaitHomeFailure()

            assertEquals(listOf(12), harness.recentLimits)
            assertEquals(0, harness.targetReads.size)
            harness.homeFailure = null
            controller.dispatch(StartActivityAction.Retry)
            controller.awaitHome()

            val home = (controller.state.value.home as LauncherLoad.Content).value
            assertEquals(listOf("recent"), home.recent.map { it.name })
            assertEquals(listOf("pinned-2", "pinned-1"), home.pinned.map { it.name })
            assertEquals(listOf(12, 12), harness.recentLimits)
            assertEquals(1, harness.pinnedReads)

            controller.dispatch(StartActivityAction.Search("  "))
            assertTrue(controller.state.value.search is LauncherLoad.Idle)
            assertTrue(harness.searchQueries.isEmpty())
            controller.close()
        }

    @Test
    fun staleSearchBrowseAndSelectionReadsCannotReplaceTheLatestRequest() =
        runBlocking {
            val oldSearch = CompletableDeferred<List<LibraryTrackable>>()
            val newSearch = CompletableDeferred<List<LibraryTrackable>>()
            val oldBrowse = CompletableDeferred<LibraryContents>()
            val newBrowse = CompletableDeferred<LibraryContents>()
            val oldTarget = CompletableDeferred<LibraryLaunchTarget>()
            val newTarget = CompletableDeferred<LibraryLaunchTarget>()
            val harness = Harness()
            harness.searcher = { query ->
                harness.searchQueries += query
                if (query == "old") oldSearch.await() else newSearch.await()
            }
            harness.browser = { folder ->
                harness.browseRequests += folder
                if (folder?.value == "old") oldBrowse.await() else newBrowse.await()
            }
            harness.targetReader = { id ->
                harness.targetReads += id
                if (id.value == "old") oldTarget.await() else newTarget.await()
            }
            val controller = harness.controller(this)
            controller.awaitHome()

            controller.dispatch(StartActivityAction.Search("old"))
            controller.dispatch(StartActivityAction.Search("new"))
            newSearch.complete(listOf(trackable("new")))
            controller.awaitSearch("new")
            oldSearch.complete(listOf(trackable("old")))

            controller.dispatch(StartActivityAction.Browse(FolderId("old")))
            controller.dispatch(StartActivityAction.Browse(null))
            newBrowse.complete(contents("new"))
            controller.awaitBrowse("new")
            oldBrowse.complete(contents("old"))

            controller.dispatch(StartActivityAction.Select(activityId("old")))
            controller.dispatch(StartActivityAction.Select(activityId("new")))
            newTarget.complete(activityTarget("new"))
            controller.awaitTarget("new")
            oldTarget.complete(activityTarget("old"))
            kotlinx.coroutines.yield()

            assertEquals("new", controller.loadedTarget().name)
            assertEquals(
                "new",
                controller
                    .loadedBrowse()
                    .folders
                    .single()
                    .name,
            )
            assertEquals("new", controller.loadedSearch().single().name)
            controller.close()
        }

    @Test
    fun searchPublicationCannotReplaceNewQueryAfterItsReadCompletes() =
        runBlocking {
            val newResults = CompletableDeferred<List<LibraryTrackable>>()
            val gate = PublicationGate()
            val harness = Harness()
            harness.searcher = { query ->
                if (query == "old") listOf(trackable("old result")) else newResults.await()
            }
            harness.onReadPublicationChecked = gate::beforeArbitration
            harness.onReadPublicationArbitrated = gate::afterArbitration
            val controller = harness.controller(CoroutineScope(Dispatchers.Default))
            controller.awaitHome()

            gate.arm(LauncherReadChannel.SEARCH)
            controller.dispatch(StartActivityAction.Search("old"))
            gate.awaitEntry()
            controller.dispatch(StartActivityAction.Search("new"))
            assertEquals("new", controller.state.value.searchQuery)
            assertTrue(controller.state.value.search is LauncherLoad.Loading)

            gate.release()
            gate.awaitArbitration()
            assertEquals("new", controller.state.value.searchQuery)
            assertTrue(controller.state.value.search is LauncherLoad.Loading)

            newResults.complete(listOf(trackable("new result")))
            controller.awaitSearch("new result")
            controller.close()
        }

    @Test
    fun sharedReadPublicationArbitrationProtectsHomeBrowseAndSelectedTarget() =
        runBlocking {
            val homeCalls = AtomicInteger()
            val newHome = CompletableDeferred<List<LibraryTrackable>>()
            val newBrowse = CompletableDeferred<LibraryContents>()
            val newTarget = CompletableDeferred<LibraryLaunchTarget>()
            val gate = PublicationGate()
            val harness = Harness()
            harness.recentReader = {
                when (homeCalls.incrementAndGet()) {
                    1 -> listOf(trackable("initial home"))
                    2 -> listOf(trackable("old home"))
                    else -> newHome.await()
                }
            }
            harness.browser = { folder ->
                if (folder?.value == "old") contents("old browse") else newBrowse.await()
            }
            harness.targetReader = { id ->
                if (id.value == "old") activityTarget("old target") else newTarget.await()
            }
            harness.onReadPublicationChecked = gate::beforeArbitration
            harness.onReadPublicationArbitrated = gate::afterArbitration
            val controller = harness.controller(CoroutineScope(Dispatchers.Default))
            controller.awaitHome()
            gate.arm(LauncherReadChannel.HOME)
            controller.onVisible()
            gate.awaitEntry()
            controller.onVisible()
            gate.release()
            gate.awaitArbitration()
            assertTrue(controller.state.value.home is LauncherLoad.Loading)
            newHome.complete(listOf(trackable("new home")))
            controller.awaitHome("new home")
            gate.arm(LauncherReadChannel.BROWSE)
            controller.dispatch(StartActivityAction.Browse(FolderId("old")))
            gate.awaitEntry()
            controller.dispatch(StartActivityAction.Browse(null))
            gate.release()
            gate.awaitArbitration()
            assertEquals(null, controller.state.value.browseFolderId)
            assertTrue(controller.state.value.browse is LauncherLoad.Loading)
            newBrowse.complete(contents("new browse"))
            controller.awaitBrowse("new browse")
            gate.arm(LauncherReadChannel.SELECTED)
            controller.dispatch(StartActivityAction.Select(activityId("old")))
            gate.awaitEntry()
            controller.dispatch(StartActivityAction.Select(activityId("new")))
            gate.release()
            gate.awaitArbitration()
            assertTrue(controller.state.value.selected is LauncherLoad.Loading)
            newTarget.complete(activityTarget("new target"))
            controller.awaitTarget("new target")
            controller.close()
        }

    @Test
    fun zeroCountdownCommitsImmediatelyOnceUsingOneBoundaryInstant() =
        runBlocking {
            val harness = Harness()
            harness.target = activityTarget("activity")
            val controller = harness.controller(this)
            controller.awaitHome()
            controller.selectAndAwait(activityId("activity"))

            controller.dispatch(StartActivityAction.Launch())
            controller.dispatch(StartActivityAction.Launch())
            controller.awaitCommitted()

            assertEquals(1, harness.commands.size)
            val command = harness.commands.single() as LauncherDurableCommand.StartActivity
            assertEquals(harness.wall.value, command.at)
            assertEquals(1, harness.coordinationCalls)
            controller.close()
        }

    @Test
    fun positivePreflightIsNonDurableAndCancelHideOrDuplicateBoundaryCannotStartTwice() =
        runBlocking {
            val harness = Harness()
            harness.target = activityTarget("activity", Duration.ofSeconds(3))
            val controller = harness.controller(this)
            controller.awaitHome()
            controller.selectAndAwait(activityId("activity"))

            controller.dispatch(StartActivityAction.Launch())
            controller.awaitPreflight()
            assertTrue(harness.commands.isEmpty())
            controller.dispatch(StartActivityAction.CancelPreflight)
            harness.scheduler.fireAllTwice()
            assertTrue(harness.commands.isEmpty())

            controller.dispatch(StartActivityAction.Launch())
            controller.awaitPreflight()
            harness.scheduler.fireLatestTwice()
            controller.awaitCommitted()
            assertEquals(1, harness.commands.size)

            val hiddenHarness = Harness().apply { target = activityTarget("hidden", Duration.ofSeconds(3)) }
            val hidden = hiddenHarness.controller(this)
            hidden.awaitHome()
            hidden.selectAndAwait(activityId("hidden"))
            hidden.dispatch(StartActivityAction.Launch())
            hidden.awaitPreflight()
            hidden.dispatch(StartActivityAction.Hidden)
            hiddenHarness.scheduler.fireAllTwice()
            assertTrue(hiddenHarness.commands.isEmpty())
            hidden.close()

            val closedHarness = Harness().apply { target = activityTarget("closed", Duration.ofSeconds(3)) }
            val closed = closedHarness.controller(this)
            closed.awaitHome()
            closed.selectAndAwait(activityId("closed"))
            closed.dispatch(StartActivityAction.Launch())
            closed.awaitPreflight()
            closed.close()
            closedHarness.scheduler.fireAllTwice()
            assertTrue(closedHarness.commands.isEmpty())
            controller.close()
        }

    @Test
    fun initialAndBoundaryLiveConflictsAreDistinctWhileNoLiveIgnoresTheSlot() =
        runBlocking {
            listOf(activityTarget("activity"), sequenceTarget("sequence")).forEach { target ->
                val initial =
                    Harness().apply {
                        this.target = target
                        live = true
                    }
                val initialController = initial.controller(this)
                initialController.awaitHome()
                initialController.selectAndAwait(target.id)
                initialController.dispatch(StartActivityAction.Launch())
                initialController.awaitConflict()
                assertTrue(initial.commands.isEmpty())
                initialController.close()
            }

            val race = Harness().apply { target = sequenceTarget("race", Duration.ofSeconds(2)) }
            race.writerFailure = LiveSessionConflictException()
            val raceController = race.controller(this)
            raceController.awaitHome()
            raceController.selectAndAwait(sequenceId("race"))
            raceController.dispatch(StartActivityAction.Launch())
            raceController.awaitPreflight()
            race.scheduler.fireLatestTwice()
            raceController.awaitConflict()
            assertEquals(1, race.commands.size)
            assertEquals(0, race.coordinationCalls)

            val noLive =
                Harness().apply {
                    target = noLiveTarget("quick")
                    live = true
                }
            val noLiveController = noLive.controller(this)
            noLiveController.awaitHome()
            noLiveController.selectAndAwait(activityId("quick"))
            val override = QuickMainValueOverride(ActivityTemplateFieldId("main"), QuickMainValue.Number(0))
            noLiveController.dispatch(StartActivityAction.Launch(override))
            noLiveController.awaitCommitted()
            val command = noLive.commands.single() as LauncherDurableCommand.CompleteNoLive
            assertEquals(override, command.override)
            assertEquals(0, noLive.liveChecks)
            assertEquals(0, noLive.coordinationCalls)

            raceController.close()
            noLiveController.close()
        }

    @Test
    fun committedCoordinationFailureCannotRetryTheWriter() =
        runBlocking {
            val harness =
                Harness().apply {
                    target = activityTarget("activity")
                    coordinationFailure = IllegalStateException("scheduler failed")
                }
            val controller = harness.controller(this)
            controller.awaitHome()
            controller.selectAndAwait(activityId("activity"))
            controller.dispatch(StartActivityAction.Launch())
            controller.awaitCoordinationFailure()

            controller.dispatch(StartActivityAction.Launch())
            controller.dispatch(StartActivityAction.RetryLaunch)
            kotlinx.coroutines.yield()

            assertEquals(1, harness.commands.size)
            val state = controller.state.value.command as LauncherCommandState.CommittedCoordinationFailure
            assertEquals("activity-execution", (state.result as LauncherCommit.Activity).executionId.value)
            controller.close()
        }

    @Test
    fun routeSessionRetainsOnePreflightAcrossHostRecreationAndReleasesOnExit() =
        runBlocking {
            val harness = Harness().apply { target = activityTarget("activity", Duration.ofSeconds(3)) }
            val owner = StartActivityRouteSessionOwner()
            val first = owner.acquire { harness.controller(this) }
            first.controller.awaitHome()
            first.controller.selectAndAwait(activityId("activity"))
            first.controller.dispatch(StartActivityAction.Launch())
            first.controller.awaitPreflight()

            val recreated = owner.acquire { error("A retained route must not create another controller") }
            assertSame(first, recreated)
            owner.release(recreated)
            harness.scheduler.fireAllTwice()
            assertTrue(harness.commands.isEmpty())

            val resumed = owner.acquire { harness.controller(this) }
            resumed.controller.awaitHome()
            resumed.controller.selectAndAwait(activityId("activity"))
            resumed.controller.dispatch(StartActivityAction.Launch())
            resumed.controller.awaitPreflight()
            assertSame(resumed, owner.acquire { error("Host recreation must retain preflight") })
            harness.scheduler.fireLatestTwice()
            resumed.controller.awaitCommitted()
            assertEquals(1, harness.commands.size)

            owner.release(resumed)
            assertNull(owner.activeSession)
            val next = owner.acquire { Harness().controller(this) }
            assertNotSame(resumed, next)
            owner.release(next)
        }

    @Test
    fun libraryPrimingSelectsExactlyOnceOnTheRetainedSession() =
        runBlocking {
            val harness = Harness().apply { target = sequenceTarget("sequence") }
            val owner = StartActivityRouteSessionOwner()
            val session = owner.acquire { harness.controller(this) }
            session.controller.awaitHome()

            session.primeInitialSelection(sequenceId("sequence"))
            session.primeInitialSelection(activityId("ignored"))
            session.controller.awaitTarget("sequence")
            val target = session.controller.loadedTarget()
            session.interaction.resolveSelection(target)?.let(session.controller::dispatch)
            session.controller.awaitCommitted()

            assertEquals(listOf(sequenceId("sequence")), harness.targetReads)
            assertNull(session.interaction.pendingSelectionId)
            assertNull(session.interaction.resolveSelection(target))
            assertEquals(1, harness.commands.size)
            assertSame(session, owner.acquire { error("Library must retain its launcher session") })
            owner.release(session)
        }

    @Test
    fun libraryPrimedNoLiveMainValueUsesTheExistingQuickEditorBeforeLaunch() =
        runBlocking {
            val harness = Harness().apply { target = noLiveTarget("quick") }
            val owner = StartActivityRouteSessionOwner()
            val session = owner.acquire { harness.controller(this) }
            session.controller.awaitHome()

            session.primeInitialSelection(activityId("quick"))
            session.controller.awaitTarget("quick")
            val target = session.controller.loadedTarget()

            assertNull(session.interaction.resolveSelection(target))
            assertEquals(activityId("quick"), session.interaction.quickEditor?.targetId)
            assertTrue(harness.commands.isEmpty())
            owner.release(session)
        }

    @Test
    fun routeSessionRetainsNoLiveCommitObservationAndTerminalDeliveryAcrossHostRecreation() =
        runBlocking {
            val gate = CompletableDeferred<Unit>()
            val harness =
                Harness().apply {
                    target = noLiveTarget("quick")
                    writerGate = gate
                }
            val owner = StartActivityRouteSessionOwner()
            val first = owner.acquire { harness.controller(this) }
            first.controller.awaitHome()
            first.controller.selectAndAwait(activityId("quick"))
            first.controller.dispatch(StartActivityAction.Launch())
            withTimeout(2_000) { first.controller.state.first { it.command is LauncherCommandState.Committing } }

            val recreated = owner.acquire { error("A retained commit must not create another controller") }
            assertSame(first.controller, recreated.controller)
            gate.complete(Unit)
            recreated.controller.awaitCommitted()
            assertEquals(1, harness.commands.size)

            var deliveries = 0
            recreated.exitPolicy.onCommand(recreated.controller.state.value.command) { deliveries++ }
            owner
                .acquire { error("Terminal route must remain retained until popped") }
                .exitPolicy
                .onCommand(recreated.controller.state.value.command) { deliveries++ }
            assertEquals(1, deliveries)
            owner.release(recreated)
        }

    @Test
    fun routeExitArbitrationBlocksBackWhenTheDurableBoundaryWinsAndDeliversOnce() =
        runBlocking {
            val writerGate = CompletableDeferred<Unit>()
            val harness =
                Harness().apply {
                    target = noLiveTarget("quick").copy(startCountdown = Duration.ofSeconds(3))
                    this.writerGate = writerGate
                }
            val controller = harness.controller(this)
            val policy = LauncherRouteExitPolicy()
            var backs = 0
            var handoffs = 0
            controller.awaitHome()
            controller.selectAndAwait(activityId("quick"))
            controller.dispatch(StartActivityAction.Launch())
            controller.awaitPreflight()
            val renderedExit = {
                policy.requestExit(controller::arbitrateRouteExit, { backs++ }, { handoffs++ })
            }

            harness.scheduler.fireLatestTwice()
            withTimeout(2_000) { controller.state.first { it.command is LauncherCommandState.Committing } }
            renderedExit()
            assertEquals(0, backs)
            assertEquals(0, handoffs)

            writerGate.complete(Unit)
            controller.awaitCommitted()
            renderedExit()
            policy.onCommand(controller.state.value.command) { handoffs++ }
            assertEquals(1, harness.commands.size)
            assertEquals(0, backs)
            assertEquals(1, handoffs)
            controller.close()
        }

    @Test
    fun routeExitArbitrationCancelsPendingAttemptBeforeBackCanCrossTheDurableBoundary() =
        runBlocking {
            val harness =
                Harness().apply {
                    target = noLiveTarget("quick").copy(startCountdown = Duration.ofSeconds(3))
                }
            val controller = harness.controller(this)
            val policy = LauncherRouteExitPolicy()
            var backs = 0
            controller.awaitHome()
            controller.selectAndAwait(activityId("quick"))
            controller.dispatch(StartActivityAction.Launch())
            controller.awaitPreflight()

            policy.requestExit(
                controller::arbitrateRouteExit,
                {
                    // This is the old read-then-pop interleaving point. The cancelled boundary cannot commit.
                    harness.scheduler.fireLatestTwice()
                    backs++
                },
                { error("Cancelled launch must not hand off") },
            )

            assertEquals(1, backs)
            assertEquals(LauncherCommandState.Idle, controller.state.value.command)
            assertTrue(harness.commands.isEmpty())
            controller.close()
        }

    @Test
    fun selectFirstInvalidatesNoLivePreflightBeforeItsDurableBoundaryThenAllowsTheNewTarget() =
        runBlocking {
            val first = noLiveTarget("first").copy(startCountdown = Duration.ofSeconds(3))
            val second = noLiveTarget("second")
            val harness = Harness().apply { targetReader = { if (it == activityId("first")) first else second } }
            val controller = harness.controller(this)
            controller.awaitHome()
            controller.selectAndAwait(activityId("first"))
            controller.dispatch(StartActivityAction.Launch())
            controller.awaitPreflight()

            controller.dispatch(StartActivityAction.Select(activityId("second")))
            harness.scheduler.fireLatestTwice()
            controller.awaitTarget("second")
            assertTrue(harness.commands.isEmpty())

            controller.dispatch(StartActivityAction.Launch())
            controller.awaitCommitted()
            assertEquals(1, harness.commands.size)
            assertEquals(
                "second",
                (harness.commands.single() as LauncherDurableCommand.CompleteNoLive).templateId.value,
            )
            controller.close()
        }

    @Test
    fun durableBoundaryFirstKeepsNoLiveCommitOwnedByTheOriginalSelection() =
        runBlocking {
            val gate = CompletableDeferred<Unit>()
            val first = noLiveTarget("first").copy(startCountdown = Duration.ofSeconds(3))
            val second = noLiveTarget("second")
            val harness =
                Harness().apply {
                    writerGate = gate
                    targetReader = { if (it == activityId("first")) first else second }
                }
            val controller = harness.controller(this)
            controller.awaitHome()
            controller.selectAndAwait(activityId("first"))
            controller.dispatch(StartActivityAction.Launch())
            controller.awaitPreflight()

            harness.scheduler.fireLatestTwice()
            withTimeout(2_000) { controller.state.first { it.command is LauncherCommandState.Committing } }
            controller.dispatch(StartActivityAction.Select(activityId("second")))
            assertEquals("first", controller.loadedTarget().name)
            withTimeout(2_000) { while (harness.commands.isEmpty()) kotlinx.coroutines.yield() }

            gate.complete(Unit)
            controller.awaitCommitted()
            controller.dispatch(StartActivityAction.Select(activityId("second")))
            assertEquals("first", controller.loadedTarget().name)
            assertEquals(1, harness.commands.size)
            controller.close()
        }

    @Test
    fun selectObservationBeforeTheDurableBoundaryCannotResetOrReplaceTheCommittingNoLiveWriter() =
        runBlocking {
            val observed = CountDownLatch(1)
            val releaseSelect = CountDownLatch(1)
            val writerGate = CompletableDeferred<Unit>()
            val first = noLiveTarget("first").copy(startCountdown = Duration.ofSeconds(3))
            val second = noLiveTarget("second")
            val harness =
                Harness().apply {
                    this.writerGate = writerGate
                    targetReader = { if (it == activityId("first")) first else second }
                    onSelectObserved = { command ->
                        if (command is LauncherCommandState.Preflight) {
                            observed.countDown()
                            check(releaseSelect.await(2, TimeUnit.SECONDS))
                        }
                    }
                }
            val controller = harness.controller(this)
            controller.awaitHome()
            controller.selectAndAwait(activityId("first"))
            controller.dispatch(StartActivityAction.Launch())
            controller.awaitPreflight()

            val selecting =
                launch(Dispatchers.Default) {
                    controller.dispatch(StartActivityAction.Select(activityId("second")))
                }
            assertTrue(observed.await(2, TimeUnit.SECONDS))
            harness.scheduler.fireLatestTwice()
            withTimeout(2_000) { controller.state.first { it.command is LauncherCommandState.Committing } }
            releaseSelect.countDown()
            selecting.join()

            assertEquals("first", controller.loadedTarget().name)
            withTimeout(2_000) { while (harness.commands.isEmpty()) kotlinx.coroutines.yield() }
            assertEquals(1, harness.commands.size)
            assertEquals(
                "first",
                (harness.commands.single() as LauncherDurableCommand.CompleteNoLive).templateId.value,
            )
            writerGate.complete(Unit)
            controller.awaitCommitted()
            controller.close()
        }

    @Test
    fun staleDurableRevisionRehydratesBeforeAnotherLaunchCanUseTheNewConfiguration() =
        runBlocking {
            var reads = 0
            val harness =
                Harness().apply {
                    writerFailure = StaleLauncherTargetException()
                    targetReader = {
                        reads++
                        noLiveTarget("quick").copy(revision = reads.toLong())
                    }
                }
            val controller = harness.controller(this)
            controller.awaitHome()
            controller.selectAndAwait(activityId("quick"))
            controller.dispatch(StartActivityAction.Launch())
            withTimeout(2_000) { while (harness.commands.isEmpty()) kotlinx.coroutines.yield() }
            withTimeout(2_000) {
                controller.state.first {
                    (it.selected as? LauncherLoad.Content)?.value?.revision == 2L &&
                        it.command == LauncherCommandState.Idle
                }
            }
            assertEquals(1L, (harness.commands.single() as LauncherDurableCommand.CompleteNoLive).expectedRevision)

            harness.writerFailure = null
            controller.dispatch(StartActivityAction.Launch())
            controller.awaitCommitted()
            assertEquals(2L, (harness.commands.last() as LauncherDurableCommand.CompleteNoLive).expectedRevision)
            controller.close()
        }

    @Test
    fun staleInitialLiveClassificationRehydratesInsteadOfReportingConflict() =
        runBlocking {
            var reads = 0
            val harness =
                Harness().apply {
                    live = true
                    targetReader = {
                        reads++
                        if (reads == 1) {
                            activityTarget("activity").copy(revision = 1)
                        } else {
                            noLiveTarget("activity").copy(revision = 2)
                        }
                    }
                    initialLiveConflict = { throw StaleLauncherTargetException() }
                }
            val controller = harness.controller(this)
            controller.awaitHome()
            controller.selectAndAwait(activityId("activity"))
            controller.dispatch(StartActivityAction.Launch())

            withTimeout(2_000) {
                controller.state.first {
                    (it.selected as? LauncherLoad.Content)?.value?.revision == 2L &&
                        it.command == LauncherCommandState.Idle
                }
            }
            assertEquals(0, harness.commands.size)
            assertTrue(controller.state.value.command !is LauncherCommandState.Conflict)
            controller.close()
        }

    @Test
    fun supersededInitialStaleOutcomeCannotReplaceOrPublishOverTheCurrentNoLiveCommit() =
        runBlocking {
            val releaseStaleAttempt = CompletableDeferred<Unit>()
            val staleAttemptEntered = CompletableDeferred<Unit>()
            val writerGate = CompletableDeferred<Unit>()
            val first = noLiveTarget("first")
            val second = noLiveTarget("second")
            val harness =
                Harness().apply {
                    this.writerGate = writerGate
                    targetReader = { if (it == activityId("first")) first else second }
                    initialLiveConflict = { target ->
                        if (target.id == activityId("first")) {
                            staleAttemptEntered.complete(Unit)
                            withContext(NonCancellable) { releaseStaleAttempt.await() }
                            throw StaleLauncherTargetException()
                        }
                        false
                    }
                }
            val controller = harness.controller(this)
            controller.awaitHome()
            controller.selectAndAwait(activityId("first"))
            controller.dispatch(StartActivityAction.Launch())
            staleAttemptEntered.await()

            controller.selectAndAwait(activityId("second"))
            controller.dispatch(StartActivityAction.Launch())
            withTimeout(2_000) { controller.state.first { it.command is LauncherCommandState.Committing } }
            withTimeout(2_000) { while (harness.commands.isEmpty()) kotlinx.coroutines.yield() }
            releaseStaleAttempt.complete(Unit)
            kotlinx.coroutines.yield()

            assertEquals("second", controller.loadedTarget().name)
            assertTrue(controller.state.value.command is LauncherCommandState.Committing)
            assertEquals(1, harness.commands.size)
            assertEquals(
                "second",
                (harness.commands.single() as LauncherDurableCommand.CompleteNoLive).templateId.value,
            )
            writerGate.complete(Unit)
            controller.awaitCommitted()
            assertEquals(1, harness.commands.size)
            controller.close()
        }

    @Test
    fun pinningFromCatalogRefreshesResultsAndCannotChangeAHiddenRoute() =
        runBlocking {
            val harness = Harness()
            val controller = harness.controller(this)
            controller.awaitHome()
            controller.dispatch(StartActivityAction.Search("walk"))
            withTimeout(2_000) { controller.state.first { it.search is LauncherLoad.Content } }

            val id = activityId("walk")
            controller.changeItemPin(id, true)
            withTimeout(
                2_000,
            ) { controller.state.first { harness.pinnedReads == 2 && it.home is LauncherLoad.Content } }
            assertEquals(listOf(id to true), harness.pinChanges)
            assertEquals(listOf("walk", "walk"), harness.searchQueries)
            controller.onHidden()
            controller.changeItemPin(id, false)
            assertEquals(listOf(id to true), harness.pinChanges)
            controller.close()
        }

    @Test
    fun hiddenLauncherCannotReorderFromARetainedMenu() =
        runBlocking {
            val harness = Harness()
            val controller = harness.controller(this)
            controller.awaitHome()
            val fromMenu = controller.retainedMove()
            controller.onHidden()
            controller.dispatch(fromMenu)
            kotlinx.coroutines.yield()
            assertTrue(harness.reorders.isEmpty())
            assertEquals(0, harness.pinnedOrderCommits)
            controller.close()
        }

    @Test
    fun replacementPickerCannotOrganizePins() =
        runBlocking {
            val harness = Harness()
            val controller = harness.controller(this)
            controller.useForReplacement { error("No launch") }
            controller.awaitHome()
            controller.dispatch(controller.retainedMove())
            kotlinx.coroutines.yield()
            controller.changeItemPin(activityId("pinned-2"), false)
            kotlinx.coroutines.yield()
            assertTrue(harness.reorders.isEmpty())
            assertTrue(harness.pinChanges.isEmpty())
            assertEquals(0, harness.pinnedOrderCommits)
            controller.close()
        }

    private fun StartActivityController.retainedMove(): StartActivityAction.ReorderPinned {
        val original = (state.value.home as LauncherLoad.Content).value.pinned
        return StartActivityAction.ReorderPinned(original.reversed().map { it.id })
    }

    @Test
    fun reorderPassesTheCompleteIdentityOrderAndRefreshesPinned() =
        runBlocking {
            val harness = Harness()
            val controller = harness.controller(this)
            controller.awaitHome()
            val order = listOf(sequenceId("sequence"), activityId("activity"))

            controller.dispatch(StartActivityAction.ReorderPinned(order))
            withTimeout(2_000) {
                controller.state.first {
                    !it.organizationInFlight && harness.reorders.isNotEmpty() && harness.pinnedReads == 2
                }
            }

            assertEquals(order, harness.reorders.single())
            assertEquals(2, harness.pinnedReads)
            assertEquals(1, harness.pinnedOrderCommits)
            controller.close()
        }

    @Test
    fun reorderRejectsOverlapAndFailureKeepsTheCanonicalPinnedOrder() =
        runBlocking {
            val gate = CompletableDeferred<Unit>()
            val harness =
                Harness().apply {
                    reorderGate = gate
                    reorderFailure = IllegalStateException("failed")
                }
            val controller = harness.controller(this)
            controller.awaitHome()
            val first = listOf(sequenceId("sequence"), activityId("activity"))

            controller.dispatch(StartActivityAction.ReorderPinned(first))
            controller.dispatch(StartActivityAction.ReorderPinned(first.reversed()))
            withTimeout(2_000) {
                while (harness.reorders.isEmpty()) kotlinx.coroutines.yield()
            }
            assertTrue(controller.state.value.organizationInFlight)
            assertEquals(listOf(first), harness.reorders)
            gate.complete(Unit)
            withTimeout(2_000) { controller.state.first { it.organizationFailure == "failed" } }

            assertEquals(
                listOf("pinned-2", "pinned-1"),
                (controller.state.value.home as LauncherLoad.Content).value.pinned.map { it.name },
            )
            assertEquals(1, harness.pinnedReads)
            assertEquals(0, harness.pinnedOrderCommits)
            controller.close()
        }

    @Test
    fun replacementRejectsSequenceSelectionAndAllOptionsAtTheCommandBoundary() =
        runBlocking {
            val harness = Harness()
            val controller = harness.controller(this)
            controller.useForReplacement { error("Unsupported target") }
            controller.awaitHome()
            val sequence = sequenceTarget("replacement").id
            controller.dispatch(StartActivityAction.Select(sequence))
            controller.dispatch(StartActivityAction.OpenOptions(sequence))
            controller.dispatch(
                StartActivityAction.OpenOptions(LibraryTemplateId.Activity(ActivityTemplateId("activity"))),
            )
            assertEquals(LauncherLoad.Idle, controller.state.value.selected)
            assertFalse(controller.state.value.hasOptions)
            assertTrue(harness.commands.isEmpty())
            controller.close()
        }

    @Test
    fun sequenceOptionsKeepASingleInstantAcrossConfirmationAndRejectStaleSources() =
        runBlocking {
            val harness = Harness()
            val target = sequenceTarget("routine", countdown = Duration.ofSeconds(20))
            harness.target = target
            val controller = harness.controller(this)
            controller.awaitHome()
            controller.dispatch(StartActivityAction.OpenOptions(target.id))
            withTimeout(2_000) { controller.state.first { it.sequenceOptions != null } }
            controller.dispatch(StartActivityAction.EditElapsed("7"))
            harness.wall.value = NOW.plusSeconds(5)
            harness.writerFailure = StaleLauncherTargetException()
            controller.dispatch(StartActivityAction.SaveOptions)
            withTimeout(
                2_000,
            ) { controller.state.first { it.sequenceOptions?.issue == StartOptionsIssue.STALE_TEMPLATE } }
            val command = harness.commands.single() as LauncherDurableCommand.StartSequence
            assertEquals(NOW.minusSeconds(420), command.startedAt)
            assertEquals(NOW.plusSeconds(5), command.at)
            assertEquals(target.revision, command.expectedRevision)
            controller.dispatch(StartActivityAction.SaveOptions)
            assertEquals(1, harness.commands.size)
            harness.target = target.copy(revision = 2)
            harness.writerFailure = null
            controller.dispatch(StartActivityAction.ReviewOptionsTemplate)
            withTimeout(2_000) { controller.state.first { it.sequenceOptions?.target?.revision == 2L } }
            controller.dispatch(StartActivityAction.EditOptionStart("2026-08-20T09:53"))
            harness.live = true
            controller.dispatch(StartActivityAction.SaveOptions)
            controller.awaitConflict()
            assertEquals(1, harness.commands.size)
            harness.live = false
            controller.dispatch(StartActivityAction.ConfirmSwitch(null))
            controller.dispatch(StartActivityAction.SaveOptions)
            controller.awaitCommitted()
            assertEquals(2, harness.commands.size)
            assertEquals(
                NOW.minusSeconds(420),
                (harness.commands.last() as LauncherDurableCommand.StartSequence).startedAt,
            )
            assertTrue(harness.scheduler.scheduled.isEmpty())
            assertEquals(1, harness.coordinationCalls)
            controller.close()
        }

    @Test
    fun secondaryOptionsOpenWithoutWritingAndBackdatedLiveSkipsCountdown() =
        runBlocking {
            val harness = Harness()
            harness.templateReader = { template(it.value, countdown = Duration.ofSeconds(30)) }
            val controller = harness.controller(this)
            controller.awaitHome()

            controller.dispatch(StartActivityAction.OpenOptions(ActivityTemplateId("activity")))
            controller.awaitOptions()
            assertTrue(harness.commands.isEmpty())
            assertTrue(harness.scheduler.scheduled.isEmpty())

            controller.dispatch(StartActivityAction.EditOptionStart("2026-08-20T09:00"))
            controller.dispatch(StartActivityAction.SaveOptions)
            controller.awaitCommitted()
            val command = harness.commands.single() as LauncherDurableCommand.StartOptionsLive
            assertEquals(Instant.parse("2026-08-20T09:00:00Z"), command.proposal.startedAt)
            assertEquals(NOW, command.proposal.commandAt)
            assertEquals(ZoneOffset.UTC, command.proposal.zoneId)
            assertEquals(1, command.proposal.expectedRevision)
            assertTrue(harness.scheduler.scheduled.isEmpty())
            assertEquals(1, harness.coordinationCalls)
            controller.dispatch(StartActivityAction.SaveOptions)
            assertEquals(1, harness.commands.size)
            controller.close()
        }

    @Test
    fun overlapAppearingAfterOptionsPreflightReturnsToConfirmation() =
        runBlocking {
            val harness = Harness()
            harness.writerFailure =
                com.alexandr5476.lifetracing.domain
                    .PlanHistoricalOverlapException()
            val controller = harness.controller(this)
            controller.awaitHome()
            controller.dispatch(StartActivityAction.OpenOptions(ActivityTemplateId("activity")))
            controller.awaitOptions()
            controller.dispatch(StartActivityAction.EditOptionStart("2026-08-20T08:00"))
            controller.dispatch(StartActivityAction.EditOptionEnd("2026-08-20T09:00"))
            controller.dispatch(StartActivityAction.SaveOptions)
            withTimeout(2_000) {
                controller.state.first { (it.options as? LauncherLoad.Content)?.value?.overlap != null }
            }
            assertEquals(1, harness.commands.size)
            assertTrue(!(harness.commands.single() as LauncherDurableCommand.StartOptionsTimed).overlapApproved)
            harness.writerFailure = null
            controller.dispatch(StartActivityAction.ConfirmOptionsOverlap)
            controller.awaitCommitted()
            assertEquals(2, harness.commands.size)
            assertTrue((harness.commands.last() as LauncherDurableCommand.StartOptionsTimed).overlapApproved)
            controller.close()
        }

    @Test
    fun completedOptionsUseExactOverlapConfirmationWithoutLiveAdmission() =
        runBlocking {
            val harness = Harness()
            harness.live = true
            harness.overlaps = { _, _ -> true }
            val controller = harness.controller(this)
            controller.awaitHome()
            controller.dispatch(StartActivityAction.OpenOptions(ActivityTemplateId("activity")))
            controller.awaitOptions()
            controller.dispatch(StartActivityAction.EditOptionStart("2026-08-20T08:00"))
            controller.dispatch(StartActivityAction.EditOptionEnd("2026-08-20T09:00"))
            controller.dispatch(StartActivityAction.SaveOptions)
            withTimeout(
                2_000,
            ) { controller.state.first { (it.options as? LauncherLoad.Content)?.value?.overlap != null } }
            assertTrue(harness.commands.isEmpty())
            assertEquals(0, harness.liveChecks)
            controller.dispatch(StartActivityAction.ConfirmOptionsOverlap)
            controller.awaitCommitted()
            val proposal = (harness.commands.single() as LauncherDurableCommand.StartOptionsTimed).proposal
            assertEquals(Instant.parse("2026-08-20T08:00:00Z"), proposal.startedAt)
            assertEquals(Instant.parse("2026-08-20T09:00:00Z"), proposal.completedAt)
            assertEquals(0, harness.coordinationCalls)
            controller.close()
        }

    @Test
    fun noLiveOptionsCompleteWithMissingStartEvenDuringAnotherLiveSession() =
        runBlocking {
            val harness = Harness()
            harness.live = true
            harness.templateReader = { template(it.value, TimeTrackingMode.NO_LIVE_TRACKING) }
            val controller = harness.controller(this)
            controller.awaitHome()
            controller.dispatch(StartActivityAction.OpenOptions(ActivityTemplateId("activity")))
            controller.awaitOptions()
            controller.dispatch(StartActivityAction.EditOptionEnd("2026-08-19T18:30"))
            controller.dispatch(StartActivityAction.SaveOptions)
            controller.awaitCommitted()
            val proposal = (harness.commands.single() as LauncherDurableCommand.StartOptionsNoLive).proposal
            assertNull(proposal.startedAt)
            assertEquals(Instant.parse("2026-08-19T18:30:00Z"), proposal.completedAt)
            assertEquals(0, harness.liveChecks)
            controller.close()
        }

    @Test
    fun expiredFinishOptionsRetainDraftAndCanRecoverWithExplicitEnd() =
        runBlocking {
            val harness = Harness()
            harness.templateReader = { template(it.value, TimeTrackingMode.TIMER) }
            harness.writerFailure = ExpiredFinishTimerStartException()
            val controller = harness.controller(this)
            controller.awaitHome()
            controller.dispatch(StartActivityAction.OpenOptions(ActivityTemplateId("activity")))
            controller.awaitOptions()
            controller.dispatch(StartActivityAction.EditOptionStart("2026-08-20T08:00"))
            controller.dispatch(StartActivityAction.SaveOptions)
            withTimeout(2_000) {
                controller.state.first {
                    (it.options as? LauncherLoad.Content)?.value?.issue ==
                        StartOptionsIssue.EXPIRED_FINISH
                }
            }
            assertEquals("2026-08-20T08:00", (controller.state.value.options as LauncherLoad.Content).value.startedText)
            harness.writerFailure = null
            controller.dispatch(StartActivityAction.EditOptionEnd("2026-08-20T09:00"))
            controller.dispatch(StartActivityAction.SaveOptions)
            controller.awaitCommitted()
            assertTrue(harness.commands.last() is LauncherDurableCommand.StartOptionsTimed)
            controller.close()
        }

    @Test
    @Suppress("LongMethod") // Each transition establishes its own source, draft and command prerequisites.
    fun startOptionsPreserveExactDefaultsUntilNumberIsMateriallyEdited() =
        runBlocking {
            for (transition in listOf("passive", "restore", "edit", "missing-input", "max", "min")) {
                val harness = Harness()
                val fieldId = ActivityTemplateFieldId("exact-number")
                harness.templateReader = { id ->
                    template(id.value).copy(
                        fields =
                            listOf(
                                ActivityTemplateField(
                                    fieldId,
                                    0,
                                    "Number",
                                    CustomFieldType.NUMBER,
                                    displayPrecision = if (transition in listOf("max", "min")) 0 else 1,
                                    defaultNumberScaled =
                                        when (transition) {
                                            "max" -> Long.MAX_VALUE
                                            "min" -> Long.MIN_VALUE
                                            else -> 12555
                                        },
                                    createdAt = NOW,
                                    updatedAt = NOW,
                                ),
                            ),
                    )
                }
                val controller = harness.controller(this)
                try {
                    controller.awaitHome()
                    controller.dispatch(StartActivityAction.OpenOptions(ActivityTemplateId("activity")))
                    controller.awaitOptions()
                    controller.dispatch(StartActivityAction.EditOptionStart("2026-08-20T08:00"))
                    controller.dispatch(StartActivityAction.EditOptionEnd("2026-08-20T09:00"))
                    val displayed =
                        (controller.state.value.options as LauncherLoad.Content)
                            .value.values
                            .getValue(
                                fieldId,
                            ).numberText
                    if (transition == "edit") {
                        controller.dispatch(StartActivityAction.EditOptionNumber(fieldId, "12"))
                    }
                    if (transition != "passive") {
                        controller.dispatch(StartActivityAction.SetOptionMissing(fieldId, true))
                    }
                    if (transition in listOf("restore", "edit")) {
                        controller.dispatch(StartActivityAction.SetOptionMissing(fieldId, false))
                    }
                    controller.dispatch(StartActivityAction.EditOptionNumber(fieldId, displayed))
                    controller.dispatch(StartActivityAction.SaveOptions)
                    if (transition in listOf("max", "min")) {
                        withTimeout(2_000) {
                            controller.state.first {
                                (it.options as? LauncherLoad.Content)?.value?.issue == StartOptionsIssue.INVALID_NUMBER
                            }
                        }

                        fun options() = (controller.state.value.options as LauncherLoad.Content).value
                        assertEquals(fieldId, options().issueFieldId)
                        controller.dispatch(StartActivityAction.EditOptionNumber(fieldId, "0"))
                        assertNull(options().issue)
                        assertNull(options().issueFieldId)
                        assertTrue(harness.commands.isEmpty())
                        continue
                    }
                    controller.awaitCommitted()
                    val proposal = (harness.commands.single() as LauncherDurableCommand.StartOptionsTimed).proposal
                    assertEquals(
                        com.alexandr5476.lifetracing.domain.ActivityEntryValue
                            .Number(if (transition in listOf("edit", "missing-input")) 12600 else 12555),
                        proposal.values.single().value,
                    )
                } finally {
                    controller.close()
                }
            }
        }

    @Test
    fun staleOptionsRequireReloadBeforeNewTemplateRevisionCanCommit() =
        runBlocking {
            val harness = Harness()
            var revision = 1L
            harness.templateReader = { id ->
                template(id.value, revision = revision).copy(
                    fields =
                        listOf(
                            ActivityTemplateField(
                                ActivityTemplateFieldId(if (revision == 1L) "old-field" else "new-field"),
                                0,
                                "Count",
                                CustomFieldType.NUMBER,
                                displayPrecision = 0,
                                defaultNumberScaled = 5,
                                createdAt = NOW,
                                updatedAt = NOW,
                            ),
                        ),
                )
            }
            harness.writerFailure = StaleLauncherTargetException()
            val controller = harness.controller(this)
            controller.awaitHome()
            controller.dispatch(StartActivityAction.OpenOptions(ActivityTemplateId("activity")))
            controller.awaitOptions()
            controller.dispatch(StartActivityAction.EditOptionStart("2026-08-20T09:00"))
            controller.dispatch(StartActivityAction.SaveOptions)
            withTimeout(
                2_000,
            ) { controller.state.first { (it.options as? LauncherLoad.Content)?.value?.stale == true } }
            assertEquals(1, harness.commands.size)
            harness.writerFailure = null
            controller.dispatch(StartActivityAction.EditOptionStart("2026-08-20T09:30"))
            controller.dispatch(StartActivityAction.SaveOptions)
            assertEquals(1, harness.commands.size)
            revision = 2
            controller.dispatch(StartActivityAction.ReviewOptionsTemplate)
            withTimeout(2_000) {
                controller.state.first {
                    (it.options as? LauncherLoad.Content)?.value?.template?.revision ==
                        2L
                }
            }
            controller.dispatch(StartActivityAction.EditOptionStart("2026-08-20T09:30"))
            controller.dispatch(StartActivityAction.SaveOptions)
            controller.awaitCommitted()
            assertEquals(
                2L,
                (harness.commands.last() as LauncherDurableCommand.StartOptionsLive).proposal.expectedRevision,
            )
            controller.close()
        }

    @Test
    fun optionsCoordinationFailureDoesNotRetrySuccessfulWriter() =
        runBlocking {
            val harness = Harness()
            harness.coordinationFailure = IllegalStateException("runtime unavailable")
            val controller = harness.controller(this)
            controller.awaitHome()
            controller.dispatch(StartActivityAction.OpenOptions(ActivityTemplateId("activity")))
            controller.awaitOptions()
            controller.dispatch(StartActivityAction.EditOptionStart("2026-08-20T09:00"))
            controller.dispatch(StartActivityAction.SaveOptions)
            controller.awaitCoordinationFailure()
            controller.dispatch(StartActivityAction.SaveOptions)
            controller.dispatch(StartActivityAction.RetryLaunch)
            assertEquals(1, harness.commands.size)
            assertEquals(LauncherRouteExitDecision.DELIVER_COMMIT, controller.arbitrateRouteExit())
            controller.close()
        }

    @Test
    fun zoneChangedSinceOpeningRequiresReviewBeforeActivityOptionsCanWrite() =
        runBlocking {
            val harness = Harness()
            val controller = harness.controller(this)
            try {
                controller.awaitHome()
                controller.dispatch(StartActivityAction.OpenOptions(ActivityTemplateId("activity")))
                controller.awaitOptions()
                controller.dispatch(StartActivityAction.EditOptionStart("2026-08-20T09:00"))
                harness.zone = ZoneId.of("Europe/Moscow")
                controller.dispatch(StartActivityAction.SaveOptions)
                val result =
                    withTimeout(2_000) {
                        controller.state.first {
                            (it.options as? LauncherLoad.Content)?.value?.issue != null ||
                                it.command is LauncherCommandState.Committed
                        }
                    }
                assertTrue(harness.commands.isEmpty())
                val reviewed = (result.options as LauncherLoad.Content).value
                assertEquals(StartOptionsIssue.ZONE_CHANGED, reviewed.issue)
                assertEquals("2026-08-20T09:00", reviewed.startedText)
                assertEquals(null, reviewed.startedOffset)
                assertEquals(null, reviewed.overlap)
                controller.dispatch(StartActivityAction.SaveOptions)
                controller.awaitCommitted()
                val proposal = (harness.commands.single() as LauncherDurableCommand.StartOptionsLive).proposal
                assertEquals(Instant.parse("2026-08-20T06:00:00Z"), proposal.startedAt)
                assertEquals(harness.zone, proposal.zoneId)
            } finally {
                controller.close()
            }
        }

    @Test
    fun invalidAndDstStartOptionsNeedExplicitOffsetBeforeWriter() =
        runBlocking {
            val harness = Harness()
            harness.zone = ZoneId.of("Europe/Berlin")
            harness.wall.value = Instant.parse("2026-11-01T12:00:00Z")
            val controller = harness.controller(this)
            controller.awaitHome()
            controller.dispatch(StartActivityAction.OpenOptions(ActivityTemplateId("activity")))
            controller.awaitOptions()
            controller.dispatch(StartActivityAction.EditOptionStart("bad"))
            controller.dispatch(StartActivityAction.SaveOptions)
            withTimeout(2_000) {
                controller.state.first {
                    (it.options as? LauncherLoad.Content)?.value?.issue ==
                        StartOptionsIssue.INVALID_START
                }
            }
            assertTrue(harness.commands.isEmpty())
            controller.dispatch(StartActivityAction.EditOptionStart("2026-03-29T02:30"))
            controller.dispatch(StartActivityAction.SaveOptions)
            withTimeout(2_000) {
                controller.state.first {
                    (it.options as? LauncherLoad.Content)?.value?.issue ==
                        StartOptionsIssue.NONEXISTENT_START
                }
            }
            assertTrue(harness.commands.isEmpty())
            controller.dispatch(StartActivityAction.EditOptionStart("2026-10-25T02:30"))
            controller.dispatch(StartActivityAction.SaveOptions)
            withTimeout(2_000) {
                controller.state.first {
                    (it.options as? LauncherLoad.Content)?.value?.issue ==
                        StartOptionsIssue.AMBIGUOUS_START
                }
            }
            val draft = (controller.state.value.options as LauncherLoad.Content).value
            assertEquals(2, draft.startedOffsets.size)
            assertTrue(harness.commands.isEmpty())
            controller.dispatch(StartActivityAction.ChooseOptionStartOffset(draft.startedOffsets.last()))
            controller.dispatch(StartActivityAction.SaveOptions)
            controller.awaitCommitted()
            assertEquals(
                Instant.parse("2026-10-25T01:30:00Z"),
                (harness.commands.single() as LauncherDurableCommand.StartOptionsLive).proposal.startedAt,
            )
            controller.close()
        }

    @Test
    fun expiredFinishOptionsCanRecoverByChoosingNonExpiredStart() =
        runBlocking {
            val harness = Harness()
            harness.templateReader = { template(it.value, TimeTrackingMode.TIMER) }
            harness.writerFailure = ExpiredFinishTimerStartException()
            val controller = harness.controller(this)
            controller.awaitHome()
            controller.dispatch(StartActivityAction.OpenOptions(ActivityTemplateId("activity")))
            controller.awaitOptions()
            controller.dispatch(StartActivityAction.EditOptionStart("2026-08-20T08:00"))
            controller.dispatch(StartActivityAction.SaveOptions)
            withTimeout(2_000) {
                controller.state.first {
                    (it.options as? LauncherLoad.Content)?.value?.issue ==
                        StartOptionsIssue.EXPIRED_FINISH
                }
            }
            harness.writerFailure = null
            controller.dispatch(StartActivityAction.EditOptionStart("2026-08-20T09:55"))
            controller.dispatch(StartActivityAction.SaveOptions)
            controller.awaitCommitted()
            assertEquals(
                Instant.parse("2026-08-20T09:55:00Z"),
                (harness.commands.last() as LauncherDurableCommand.StartOptionsLive).proposal.startedAt,
            )
            controller.close()
        }

    @Test
    fun oneOffDraftIsNonDurableAndNoLiveCommitsWithoutCoordination() =
        runBlocking {
            val harness = Harness()
            val controller = harness.controller(this)
            controller.awaitHome()
            controller.dispatch(StartActivityAction.OpenOneOff)
            controller.dispatch(StartActivityAction.EditOneOffName("Quick note"))
            controller.dispatch(StartActivityAction.EditOneOffComment("Now"))
            controller.dispatch(StartActivityAction.EditOneOffMode(TimeTrackingMode.NO_LIVE_TRACKING))
            assertTrue(harness.commands.isEmpty())
            controller.dispatch(StartActivityAction.ExecuteOneOff)
            controller.awaitCommitted()
            val command = harness.commands.single() as LauncherDurableCommand.OneOff
            assertEquals("Quick note", command.draft.name)
            assertEquals("Now", command.draft.shortComment)
            assertEquals(TimeTrackingMode.NO_LIVE_TRACKING, command.draft.timeTrackingMode)
            assertEquals(command.at, harness.wall.now())
            assertEquals(0, harness.coordinationCalls)
            controller.dispatch(StartActivityAction.ExecuteOneOff)
            assertEquals(1, harness.commands.size)
            controller.close()
        }

    @Test
    fun oneOffTimerValidationConflictRetryAndCoordinationFailureKeepSingleWriter() =
        runBlocking {
            val harness = Harness()
            val controller = harness.controller(this)
            controller.awaitHome()
            controller.dispatch(StartActivityAction.OpenOneOff)
            controller.dispatch(StartActivityAction.EditOneOffName("Quick timer"))
            controller.dispatch(StartActivityAction.EditOneOffMode(TimeTrackingMode.TIMER))
            controller.dispatch(StartActivityAction.ExecuteOneOff)
            assertTrue(harness.commands.isEmpty())
            controller.dispatch(StartActivityAction.EditOneOffTimerMinutes("0"))
            controller.dispatch(StartActivityAction.ExecuteOneOff)
            assertTrue(harness.commands.isEmpty())
            controller.dispatch(StartActivityAction.EditOneOffTimerMinutes("7"))
            harness.writerFailure = LiveSessionConflictException()
            controller.dispatch(StartActivityAction.ExecuteOneOff)
            controller.awaitConflict()
            assertEquals(
                "Quick timer",
                controller.state.value.oneOff
                    ?.name,
            )
            harness.writerFailure = null
            harness.coordinationFailure = IllegalStateException("coordination")
            controller.dispatch(StartActivityAction.RetryLaunch)
            controller.awaitCoordinationFailure()
            assertEquals(2, harness.commands.size)
            assertEquals(
                Duration.ofMinutes(7),
                (harness.commands.last() as LauncherDurableCommand.OneOff).draft.timerTarget,
            )
            controller.dispatch(StartActivityAction.RetryLaunch)
            assertEquals(2, harness.commands.size)
            controller.close()
        }

    @Test
    fun oneOffAdmissionSurvivesBackAndDuplicateAction() =
        runBlocking {
            val harness = Harness()
            val writerGate = CompletableDeferred<Unit>()
            harness.writerGate = writerGate
            val controller = harness.controller(this)
            controller.awaitHome()
            controller.dispatch(StartActivityAction.OpenOneOff)
            controller.dispatch(StartActivityAction.EditOneOffName("Retained"))
            controller.dispatch(StartActivityAction.ExecuteOneOff)
            withTimeout(2_000) { controller.state.first { it.command is LauncherCommandState.Committing } }
            assertEquals(LauncherRouteExitDecision.WAIT_FOR_COMMIT, controller.arbitrateRouteExit())
            controller.dispatch(StartActivityAction.CloseOneOff)
            controller.dispatch(StartActivityAction.ExecuteOneOff)
            writerGate.complete(Unit)
            controller.awaitCommitted()
            assertEquals(LauncherRouteExitDecision.DELIVER_COMMIT, controller.arbitrateRouteExit())
            assertEquals(1, harness.commands.size)
            controller.close()
        }

    @Test
    fun oneOffBackBeforeAdmissionDropsDraftWithoutWriter() =
        runBlocking {
            val harness = Harness()
            val controller = harness.controller(this)
            controller.awaitHome()
            controller.dispatch(StartActivityAction.OpenOneOff)
            controller.dispatch(StartActivityAction.EditOneOffName("Draft"))
            controller.dispatch(StartActivityAction.CloseOneOff)
            assertNull(controller.state.value.oneOff)
            assertTrue(harness.commands.isEmpty())
            controller.close()
        }

    @Test
    fun timedOneOffCoordinationFailureCannotRetryCommittedWriter() =
        runBlocking {
            val harness = Harness().apply { coordinationFailure = IllegalStateException("scheduler failed") }
            val controller = harness.controller(this)
            controller.awaitHome()
            controller.dispatch(StartActivityAction.OpenOneOff)
            controller.dispatch(StartActivityAction.EditOneOffName("Committed timer"))
            controller.dispatch(StartActivityAction.EditOneOffMode(TimeTrackingMode.TIMER))
            controller.dispatch(StartActivityAction.EditOneOffTimerMinutes("4"))
            controller.dispatch(StartActivityAction.ExecuteOneOff)
            controller.awaitCoordinationFailure()

            controller.dispatch(StartActivityAction.ExecuteOneOff)
            controller.dispatch(StartActivityAction.RetryLaunch)
            kotlinx.coroutines.yield()

            assertEquals(1, harness.commands.size)
            assertTrue(harness.commands.single() is LauncherDurableCommand.OneOff)
            assertTrue(controller.state.value.command is LauncherCommandState.CommittedCoordinationFailure)
            controller.close()
        }

    @Test
    fun routeSessionRetainsOneOffDraftAcrossHostReacquisition() =
        runBlocking {
            val harness = Harness()
            val owner = StartActivityRouteSessionOwner()
            val first = owner.acquire { harness.controller(this) }
            first.controller.awaitHome()
            first.controller.dispatch(StartActivityAction.OpenOneOff)
            first.controller.dispatch(StartActivityAction.EditOneOffName("Retained one-off"))
            first.controller.dispatch(StartActivityAction.EditOneOffComment("draft comment"))
            first.controller.dispatch(StartActivityAction.EditOneOffMode(TimeTrackingMode.TIMER))
            first.controller.dispatch(StartActivityAction.EditOneOffTimerMinutes("9"))
            val draft = requireNotNull(first.controller.state.value.oneOff)

            first.controller.dispatch(StartActivityAction.Select(activityId("ignored while authoring")))
            val recreated = owner.acquire { error("Reacquisition must retain the route controller") }

            assertSame(first, recreated)
            assertSame(first.controller, recreated.controller)
            assertEquals(draft, recreated.controller.state.value.oneOff)
            assertTrue(recreated.controller.state.value.selected !is LauncherLoad.Content)
            assertTrue(harness.commands.isEmpty())

            recreated.controller.dispatch(StartActivityAction.CloseOneOff)
            assertNull(recreated.controller.state.value.oneOff)
            assertTrue(harness.commands.isEmpty())
            owner.release(recreated)
            assertNull(owner.activeSession)
        }

    @Test
    fun routeSessionRetainsOneOffWriterAdmissionAndDeliversTerminalOnce() =
        runBlocking {
            val gate = CompletableDeferred<Unit>()
            val harness = Harness().apply { writerGate = gate }
            val owner = StartActivityRouteSessionOwner()
            val first = owner.acquire { harness.controller(this) }
            first.controller.awaitHome()
            first.controller.dispatch(StartActivityAction.OpenOneOff)
            first.controller.dispatch(StartActivityAction.EditOneOffName("Admitted one-off"))
            first.controller.dispatch(StartActivityAction.ExecuteOneOff)
            withTimeout(2_000) {
                first.controller.state.first { it.command is LauncherCommandState.Committing }
            }

            val recreated = owner.acquire { error("Admitted writer must keep its original controller") }
            assertSame(first, recreated)
            assertSame(first.controller, recreated.controller)
            recreated.controller.dispatch(StartActivityAction.ExecuteOneOff)
            recreated.controller.dispatch(StartActivityAction.Select(activityId("ignored during commit")))
            gate.complete(Unit)
            recreated.controller.awaitCommitted()

            var deliveries = 0
            recreated.exitPolicy.onCommand(recreated.controller.state.value.command) { deliveries++ }
            owner
                .acquire { error("Committed route remains retained until release") }
                .exitPolicy
                .onCommand(recreated.controller.state.value.command) { deliveries++ }
            assertEquals(1, harness.commands.size)
            assertEquals(1, deliveries)

            owner.release(recreated)
            assertNull(owner.activeSession)
        }

    private class Harness {
        val wall = MutableWallClock(NOW)
        val scheduler = FakePreflightScheduler()
        val recentLimits = mutableListOf<Int>()
        val searchQueries = mutableListOf<String>()
        val browseRequests = mutableListOf<FolderId?>()
        val targetReads = mutableListOf<LibraryTemplateId>()
        val pinChanges = mutableListOf<Pair<LibraryTemplateId, Boolean>>()
        val reorders = mutableListOf<List<LibraryTemplateId>>()
        val commands = mutableListOf<LauncherDurableCommand>()
        var pinnedReads = 0
        var pinnedOrderCommits = 0
        var coordinationCalls = 0
        var liveChecks = 0
        var homeFailure: Exception? = null
        var recentReader: suspend () -> List<LibraryTrackable> = { listOf(trackable("recent")) }
        var writerFailure: Exception? = null
        var writerGate: CompletableDeferred<Unit>? = null
        var reorderGate: CompletableDeferred<Unit>? = null
        var reorderFailure: Exception? = null
        var coordinationFailure: Exception? = null
        var live = false
        var zone: ZoneId = ZoneOffset.UTC
        var initialLiveConflict: (suspend (LibraryLaunchTarget) -> Boolean)? = null
        var onSelectObserved: (LauncherCommandState) -> Unit = {}
        var onReadPublicationChecked: (LauncherReadChannel) -> Unit = {}
        var onReadPublicationArbitrated: (LauncherReadChannel) -> Unit = {}
        var target: LibraryLaunchTarget = activityTarget("activity")
        var templateReader: suspend (ActivityTemplateId) -> ActivityTemplate? = { id -> template(id.value) }
        var overlaps: suspend (Instant, Instant) -> Boolean = { _, _ -> false }
        var searcher: suspend (String) -> List<LibraryTrackable> = { query ->
            searchQueries += query
            listOf(trackable(query))
        }
        var browser: suspend (FolderId?) -> LibraryContents = { folder ->
            browseRequests += folder
            contents(folder?.value ?: "root")
        }
        var targetReader: suspend (LibraryTemplateId) -> LibraryLaunchTarget = { id ->
            targetReads += id
            target
        }

        @Suppress("LongMethod") // The launcher harness supplies every dependency explicitly.
        fun controller(scope: CoroutineScope) =
            StartActivityController(
                scope,
                { limit ->
                    recentLimits += limit
                    homeFailure?.let { throw it }
                    recentReader()
                },
                {
                    pinnedReads++
                    listOf(trackable("pinned-2"), trackable("pinned-1"))
                },
                searcher,
                browser,
                targetReader,
                {
                    reorders += it
                    reorderGate?.await()
                    reorderFailure?.let { throw it }
                },
                {
                    liveChecks++
                    live
                },
                { command ->
                    commands += command
                    writerGate?.await()
                    writerFailure?.let { throw it }
                    when (command) {
                        is LauncherDurableCommand.StartActivity ->
                            LauncherCommit.Activity(ActivityExecutionId("activity-execution"), true)
                        is LauncherDurableCommand.CompleteNoLive ->
                            LauncherCommit.Activity(ActivityExecutionId("no-live-execution"), false)
                        is LauncherDurableCommand.Authored ->
                            when (val creation = command.creation) {
                                is AuthoredLaunch.Activity ->
                                    LauncherCommit.Activity(
                                        ActivityExecutionId("created"),
                                        creation.isLive,
                                    )
                                is AuthoredLaunch.Sequence -> LauncherCommit.Sequence(SequenceExecutionId("created"))
                            }
                        is LauncherDurableCommand.OneOff ->
                            LauncherCommit.Activity(
                                ActivityExecutionId("one-off-execution"),
                                command.draft.timeTrackingMode != TimeTrackingMode.NO_LIVE_TRACKING,
                            )
                        is LauncherDurableCommand.StartSequence ->
                            LauncherCommit.Sequence(SequenceExecutionId("sequence-execution"))
                        is LauncherDurableCommand.StartOptionsLive ->
                            LauncherCommit.Activity(ActivityExecutionId("options-live"), true)
                        is LauncherDurableCommand.StartOptionsTimed,
                        is LauncherDurableCommand.StartOptionsNoLive,
                        ->
                            LauncherCommit.Activity(ActivityExecutionId("options-history"), false)
                    }
                },
                {
                    coordinationCalls++
                    coordinationFailure?.let { throw it }
                },
                wall,
                { zone },
                scheduler,
                initialLiveConflict = initialLiveConflict,
                onSelectObserved = onSelectObserved,
                onReadPublicationChecked = onReadPublicationChecked,
                onReadPublicationArbitrated = onReadPublicationArbitrated,
                onPinnedOrderCommitted = { pinnedOrderCommits++ },
                setPinned = { id, pinned -> pinChanges += id to pinned },
                readActivityTemplate = templateReader,
                overlapsCompletedHistory = overlaps,
            )
    }

    private class FakePreflightScheduler : PreflightScheduler {
        data class Scheduled(
            val duration: Duration,
            val callback: () -> Unit,
            var cancelled: Boolean = false,
        )

        val scheduled = mutableListOf<Scheduled>()

        override fun schedule(
            duration: Duration,
            onBoundary: () -> Unit,
        ): PreflightHandle {
            val item = Scheduled(duration, onBoundary)
            scheduled += item
            return PreflightHandle { item.cancelled = true }
        }

        fun fireLatestTwice() {
            scheduled.last().let { item ->
                item.callback()
                item.callback()
            }
        }

        fun fireAllTwice() =
            scheduled.forEach { item ->
                if (!item.cancelled) item.callback()
                if (!item.cancelled) item.callback()
            }
    }

    private class MutableWallClock(
        var value: Instant,
    ) : WallClock {
        override fun now(): Instant = value
    }

    private class PublicationGate {
        private var channel: LauncherReadChannel? = null
        private var entered = CountDownLatch(0)
        private var released = CountDownLatch(0)
        private var arbitrated = CountDownLatch(0)
        private val armed = AtomicBoolean(false)

        fun arm(channel: LauncherReadChannel) {
            this.channel = channel
            entered = CountDownLatch(1)
            released = CountDownLatch(1)
            arbitrated = CountDownLatch(1)
            armed.set(true)
        }

        fun beforeArbitration(channel: LauncherReadChannel) {
            if (channel == this.channel && armed.compareAndSet(true, false)) {
                entered.countDown()
                check(released.await(2, TimeUnit.SECONDS)) { "Publication gate timed out" }
            }
        }

        fun afterArbitration(channel: LauncherReadChannel) {
            if (channel == this.channel && !armed.get()) arbitrated.countDown()
        }

        fun awaitEntry() = check(entered.await(2, TimeUnit.SECONDS)) { "Publication did not reach the gate" }

        fun release() = released.countDown()

        fun awaitArbitration() = check(arbitrated.await(2, TimeUnit.SECONDS)) { "Publication did not arbitrate" }
    }

    private suspend fun StartActivityController.awaitOptions() =
        withTimeout(2_000) { state.first { it.options is LauncherLoad.Content } }

    private suspend fun StartActivityController.awaitHome() =
        withTimeout(2_000) { state.first { it.home is LauncherLoad.Content } }

    private suspend fun StartActivityController.awaitHome(name: String) =
        withTimeout(2_000) {
            state.first {
                (it.home as? LauncherLoad.Content)
                    ?.value
                    ?.recent
                    ?.single()
                    ?.name == name
            }
        }

    private suspend fun StartActivityController.awaitHomeFailure() =
        withTimeout(2_000) { state.first { it.home is LauncherLoad.Failure } }

    private suspend fun StartActivityController.awaitSearch(name: String) =
        withTimeout(2_000) { state.first { (it.search as? LauncherLoad.Content)?.value?.single()?.name == name } }

    private suspend fun StartActivityController.awaitBrowse(name: String) =
        withTimeout(
            2_000,
        ) {
            state.first {
                (it.browse as? LauncherLoad.Content)
                    ?.value
                    ?.folders
                    ?.single()
                    ?.name == name
            }
        }

    private suspend fun StartActivityController.awaitTarget(name: String) =
        withTimeout(2_000) { state.first { (it.selected as? LauncherLoad.Content)?.value?.name == name } }

    private suspend fun StartActivityController.selectAndAwait(id: LibraryTemplateId) {
        dispatch(StartActivityAction.Select(id))
        awaitTarget(id.value)
    }

    private suspend fun StartActivityController.awaitPreflight() =
        withTimeout(2_000) { state.first { it.command is LauncherCommandState.Preflight } }

    private suspend fun StartActivityController.awaitCommitted() =
        withTimeout(2_000) { state.first { it.command is LauncherCommandState.Committed } }

    private suspend fun StartActivityController.awaitConflict() =
        withTimeout(2_000) { state.first { it.command is LauncherCommandState.Conflict } }

    private suspend fun StartActivityController.awaitCoordinationFailure() =
        withTimeout(2_000) { state.first { it.command is LauncherCommandState.CommittedCoordinationFailure } }

    private fun StartActivityController.loadedTarget() = (state.value.selected as LauncherLoad.Content).value

    private fun StartActivityController.loadedSearch() = (state.value.search as LauncherLoad.Content).value

    private fun StartActivityController.loadedBrowse() = (state.value.browse as LauncherLoad.Content).value

    private companion object {
        val NOW: Instant = Instant.parse("2026-08-20T10:00:00Z")

        fun activityId(id: String) = LibraryTemplateId.Activity(ActivityTemplateId(id))

        fun sequenceId(id: String) = LibraryTemplateId.Sequence(SequenceTemplateId(id))

        fun template(
            id: String,
            mode: TimeTrackingMode = TimeTrackingMode.STOPWATCH,
            revision: Long = 1,
            countdown: Duration = Duration.ZERO,
        ) = ActivityTemplate(
            ActivityTemplateId(id),
            id,
            null,
            mode,
            if (mode == TimeTrackingMode.TIMER) Duration.ofMinutes(10) else null,
            StatisticsSeriesId("$id-series"),
            revision,
            NOW,
            NOW,
            settings = ActivityTemplateSettings(startCountdown = countdown),
        )

        fun activityTarget(
            id: String,
            countdown: Duration = Duration.ZERO,
        ) = LibraryLaunchTarget.Activity(activityId(id), id, countdown, TimeTrackingMode.STOPWATCH, null)

        fun noLiveTarget(id: String) =
            LibraryLaunchTarget.Activity(
                activityId(id),
                id,
                Duration.ZERO,
                TimeTrackingMode.NO_LIVE_TRACKING,
                ActivityLaunchMainValue(ActivityTemplateFieldId("main"), "Value", "reps", 0, 5),
            )

        fun sequenceTarget(
            id: String,
            countdown: Duration = Duration.ZERO,
        ) = LibraryLaunchTarget.Sequence(sequenceId(id), id, countdown)

        fun trackable(name: String) = LibraryTrackable(activityId(name), name, null, null, emptySet(), null, null, null)

        fun contents(name: String) =
            LibraryContents(
                listOf(Folder(FolderId(name), name, null, NOW, NOW)),
                emptyList(),
                emptyList(),
            )
    }
}
