package com.alexandr5476.lifetracing.data.persistence

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.alexandr5476.lifetracing.domain.ActiveActivityRuntime
import com.alexandr5476.lifetracing.domain.ActivityEntrySource
import com.alexandr5476.lifetracing.domain.ActivityExecutionPauseId
import com.alexandr5476.lifetracing.domain.ActivitySnapshotDraft
import com.alexandr5476.lifetracing.domain.CompletedActivityHistoryRoot
import com.alexandr5476.lifetracing.domain.CurrentZoneIdProvider
import com.alexandr5476.lifetracing.domain.DailyQuery
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.ZoneOffset

@RunWith(AndroidJUnit4::class)
class PreviewRepositoryTest {
    private val db =
        LifeTracingDatabase
            .inMemoryBuilder(
                ApplicationProvider.getApplicationContext<Context>(),
            ).allowMainThreadQueries()
            .build()
    private val repo = PreviewRepository(db)
    private val activities = ActivityCommandRepository.create(db)
    private val live = LiveSessionRepository.create(db)
    private val zone = ZoneOffset.UTC
    private val day = at(0).atZone(zone).toLocalDate()

    private fun at(seconds: Long) = Instant.ofEpochSecond(seconds)

    private fun reconcile(seconds: Long) = repo.reconcileMeasurement(at(seconds), "Потеря времени", zone)

    private fun toggle(
        value: Boolean,
        seconds: Long,
    ) = repo.setMeasurement(value, at(seconds), "Потеря времени", zone)

    private fun source(name: String) =
        ActivityEntrySource.OneOff(ActivitySnapshotDraft(name, null, TimeTrackingMode.STOPWATCH, null))

    private fun manual(
        name: String,
        start: Long,
        end: Long,
    ) = activities.addManualTimed(source(name), at(start), at(end), at(end), zone).id

    private fun daily(limit: Int = 50) =
        DailyReadRepository(
            db,
            CurrentZoneIdProvider {
                zone
            },
        ).getDaily(DailyQuery(day, at(80000), limit, zone)).completedHistory

    @After fun close() = db.close()

    @Test fun graceIncludesIdleMinuteAndManualFinishRestartsGrace() {
        assertFalse(repo.measurementEnabled())
        toggle(true, 10)
        reconcile(69)
        assertNull(live.getActiveRuntime())
        reconcile(70)
        val loss = live.getActiveRuntime() as ActiveActivityRuntime
        assertEquals(at(10), loss.execution.startedAt)
        assertEquals("Потеря времени", loss.snapshot.name)
        reconcile(71)
        assertEquals(loss.execution.id, (live.getActiveRuntime() as ActiveActivityRuntime).execution.id)
        live.completeActiveActivity(at(90))
        reconcile(149)
        assertNull(live.getActiveRuntime())
        reconcile(150)
        toggle(false, 160)
        assertNull(live.getActiveRuntime())
        assertFalse(repo.measurementEnabled())
        assertEquals(listOf(at(160), at(90)), daily().map { it.completedAt })
    }

    @Test fun recoveryAfterFiveHoursStopsAtLogicalDeadlineOnce() {
        toggle(true, 0)
        reconcile(25000)
        reconcile(26000)
        val fact = daily().single() as CompletedActivityHistoryRoot
        assertEquals(at(0), fact.startedAt)
        assertEquals(at(18000), fact.completedAt)
        assertNull(repo.measurementDeadline())
        assertFalse(repo.measurementEnabled())
    }

    @Test fun ordinaryPausedActivityAndReplacementNeverGetStoppedAsAutomatic() {
        toggle(true, 0)
        activities.startLive(source("A"), at(30), at(30), zone)
        live.pauseActiveActivity(ActivityExecutionPauseId("p"), at(40))
        reconcile(19000)
        assertEquals("A", (live.getActiveRuntime() as ActiveActivityRuntime).snapshot.name)
        toggle(false, 19001)
        assertNotNull(live.getActiveRuntime())
        live.completeActiveActivity(at(19010))
        toggle(true, 19020)
        reconcile(19081)
        val current = (live.getActiveRuntime() as ActiveActivityRuntime).execution
        activities.replaceLive(current, source("B"), at(19085))
        toggle(false, 19090)
        assertEquals("B", (live.getActiveRuntime() as ActiveActivityRuntime).snapshot.name)
    }

    @Test fun groupsRequireAdjacentUnownedFactsAndSummarizeFullSpanOnPartialPage() {
        val a = manual("A", 100, 130)
        val b = manual("B", 150, 190)
        val c = manual("C", 220, 230)
        assertThrows(IllegalArgumentException::class.java) { repo.group("skip", listOf(c, a), day) }
        repo.group("Trip", listOf(c, b), day)
        val root = daily(1).single() as CompletedActivityHistoryRoot
        assertEquals(at(150), root.group?.start)
        assertEquals(at(230), root.group?.end)
        assertEquals("Trip", root.group?.name)
        assertThrows(IllegalArgumentException::class.java) { repo.group("overlap", listOf(b, a), day) }
        assertEquals(3, daily().size)
        assertNull((daily().last() as CompletedActivityHistoryRoot).group)
        manual("Intervening", 200, 210)
        assertTrue(daily().filterIsInstance<CompletedActivityHistoryRoot>().all { it.group == null })
    }
}
