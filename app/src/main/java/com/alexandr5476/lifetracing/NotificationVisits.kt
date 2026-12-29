package com.alexandr5476.lifetracing

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.alexandr5476.lifetracing.daily.LiveActivityDialog
import com.alexandr5476.lifetracing.daily.LiveEditorTarget
import com.alexandr5476.lifetracing.daily.SaveLiveDetails
import com.alexandr5476.lifetracing.domain.ActiveActivityRuntime
import com.alexandr5476.lifetracing.domain.ActiveSequenceRuntime
import com.alexandr5476.lifetracing.live.rememberDisplayTime
import kotlinx.coroutines.CancellationException

/** Consumption survives configuration changes. An old launch Intent cannot repeat a navigation. */
internal class NotificationVisits : ViewModel() {
    var pending by mutableStateOf<Any?>(null)
        private set
    var overlay by mutableStateOf<ActiveActivityRuntime?>(null)

    fun request() {
        pending = Any()
    }

    // A navigation can win before the effect even sees a tap. Cancel at the stack mutation,
    // not only when the pending read returns to an already different destination.
    fun cancelPending() {
        pending = null
    }

    fun consume(ticket: Any): Boolean {
        if (pending !== ticket) return false
        pending = null
        return true
    }
}

@Composable
@Suppress("FunctionNaming")
internal fun NotificationDestination(
    graph: LifeTracingRuntimeGraph,
    stack: TimerOfferNavigation,
    closeExpanded: (String) -> Unit,
    exitStatistics: () -> Unit,
    save: SaveLiveDetails,
) {
    val visits = (LocalActivity.current as? MainActivity)?.notificationVisits ?: return
    val ticket = visits.pending
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val eligible = lifecycle == Lifecycle.State.RESUMED && !stack.visit.blockingInput
    LaunchedEffect(ticket, eligible) {
        if (ticket == null || !eligible) return@LaunchedEffect
        val origin = stack.visit
        val runtime =
            try {
                graph.coordinator.currentForNavigation()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        // A second tap can still be reading Room when Back has already closed this visit.
        if (!visits.consume(ticket) || !stack.owns(origin)) return@LaunchedEffect
        val sequence = (runtime as? ActiveSequenceRuntime)?.execution?.id?.value
        val expanded = stack.lastOrNull() as? ExpandedLiveSequenceRoot
        if (expanded != null && expanded.executionId != sequence) closeExpanded(expanded.executionId)
        if (sequence != null) {
            visits.overlay = null
            stack.openExpandedLiveSequence(sequence)
        } else if (stack.revealDay(exitStatistics)) {
            visits.overlay = null
            graph.dailyController.revealActiveToday()
        } else {
            // Keep the nested editor and any pending draft in place. Never start a second launcher.
            visits.overlay = runtime as? ActiveActivityRuntime
        }
    }
    OpenedActivity(visits, graph, save)
}

@Composable
@Suppress("FunctionNaming")
private fun OpenedActivity(
    visits: NotificationVisits,
    graph: LifeTracingRuntimeGraph,
    save: SaveLiveDetails,
) {
    val opened = visits.overlay ?: return
    var latest by retain(opened) { mutableStateOf<ActiveActivityRuntime?>(opened) }
    val generation by graph.coordinator.semanticGeneration.collectAsState()
    LaunchedEffect(generation, opened) {
        val current =
            try {
                graph.coordinator.currentForNavigation() as? ActiveActivityRuntime
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                return@LaunchedEffect
            }
        if (visits.overlay === opened) latest = current
    }
    LiveActivityDialog(
        target = LiveEditorTarget(opened, latest),
        save = save,
        onReplace = null,
        onDismiss = { visits.overlay = null },
        displayTime = rememberDisplayTime(graph.coordinator.displayBaseline),
    )
}

private fun TimerOfferNavigation.revealDay(exitStatistics: () -> Unit): Boolean {
    val top = lastOrNull()
    if (size == 2 &&
        firstOrNull() === DailyRoot &&
        top in listOf(PlanRoot, StatisticsRoot, LibraryRoot, SettingsRoot)
    ) {
        if (top === StatisticsRoot) exitStatistics()
        removeAt(lastIndex)
    }
    return lastOrNull() === DailyRoot
}
