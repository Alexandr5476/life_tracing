package com.alexandr5476.lifetracing.launcher

import com.alexandr5476.lifetracing.data.persistence.LifeTracingRepositories
import com.alexandr5476.lifetracing.domain.WallClock
import com.alexandr5476.lifetracing.executeLauncherCommand
import com.alexandr5476.lifetracing.runtime.AndroidRuntimeCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.time.ZoneId

internal fun LifeTracingRepositories.createLauncherController(
    uiScope: CoroutineScope,
    coordinator: AndroidRuntimeCoordinator,
    wallClock: WallClock,
    liveSwitchPreviews: Flow<LiveSwitchPreview?>,
    onPinnedOrderCommitted: () -> Unit,
): StartActivityController =
    StartActivityController(
        scope = uiScope,
        hasBrowseableContents = { withContext(Dispatchers.IO) { library.hasBrowseableContents() } },
        setPinned = { id, pinned ->
            withContext(Dispatchers.IO) { if (pinned) library.pin(id) else library.unpin(id) }
        },
        readRecent = { limit -> withContext(Dispatchers.IO) { library.getRecent(limit) } },
        readPinned = { withContext(Dispatchers.IO) { library.getPinned() } },
        searchLibrary = { query -> withContext(Dispatchers.IO) { library.search(query) } },
        browseLibrary = { folder ->
            withContext(Dispatchers.IO) { folder?.let(library::getFolderContents) ?: library.getRoot().contents }
        },
        readTarget = { id -> withContext(Dispatchers.IO) { library.getLaunchTarget(id) } },
        reorderPinned = { ids -> withContext(Dispatchers.IO) { library.reorderPinned(ids) } },
        hasLiveSession = { withContext(Dispatchers.IO) { live.getActiveSession() != null } },
        execute = { command ->
            withContext(Dispatchers.IO) { executeLauncherCommand(command, activityCommands, library) }
        },
        coordinateRuntimeStateChanged = { withContext(Dispatchers.IO) { coordinator.onRuntimeStateChanged() } },
        wallClock = wallClock,
        zoneId = ZoneId::systemDefault,
        preflightScheduler = CoroutinePreflightScheduler(uiScope),
        initialLiveConflict = { target ->
            withContext(Dispatchers.IO) { library.hasLiveLaunchConflict(target.id, target.revision) }
        },
        onPinnedOrderCommitted = onPinnedOrderCommitted,
        mutationGate = coordinator.mutationGate,
        readActivityTemplate = { id -> withContext(Dispatchers.IO) { authoring.getActivityTemplate(id) } },
        overlapsCompletedHistory = { start, end ->
            withContext(Dispatchers.IO) { activityCommands.overlapsCompletedHistory(start, end) }
        },
        liveSwitchPreviews = liveSwitchPreviews,
        switchLive = { expected, command ->
            withContext(Dispatchers.IO) {
                live.finishAndStart(expected, command.at) { executeLauncherCommand(command, activityCommands, library) }
            }
        },
    )
