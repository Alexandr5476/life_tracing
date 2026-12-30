@file:Suppress("ComplexCondition", "CyclomaticComplexMethod", "ReturnCount", "TooManyFunctions")

package com.alexandr5476.lifetracing.plan

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.alexandr5476.lifetracing.domain.ActivityConfigSnapshot
import com.alexandr5476.lifetracing.domain.ActivityExecutionFieldValue
import com.alexandr5476.lifetracing.domain.ActivityExecutionValueOverride
import com.alexandr5476.lifetracing.domain.ActivitySnapshotCategoryOptionId
import com.alexandr5476.lifetracing.domain.ActivitySnapshotField
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFieldId
import com.alexandr5476.lifetracing.domain.ActivitySnapshotId
import com.alexandr5476.lifetracing.domain.CategoryExecutionValue
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.NumberExecutionValue
import com.alexandr5476.lifetracing.domain.PlanActionIdentity
import com.alexandr5476.lifetracing.domain.TextExecutionValue
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.domain.TimerZeroBehavior
import com.alexandr5476.lifetracing.history.HistoricalLocalDateTime
import com.alexandr5476.lifetracing.launcher.LaunchTimeResult
import com.alexandr5476.lifetracing.launcher.LaunchTimes
import com.alexandr5476.lifetracing.launcher.LauncherCommit
import com.alexandr5476.lifetracing.launcher.SequenceStartDraft
import com.alexandr5476.lifetracing.launcher.StartOptionsIssue
import com.alexandr5476.lifetracing.launcher.candidateOffsets
import com.alexandr5476.lifetracing.launcher.formatLauncherNumber
import com.alexandr5476.lifetracing.launcher.initialLaunchTimes
import com.alexandr5476.lifetracing.launcher.parseLauncherNumber
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

internal enum class PlanExecutionOrigin {
    DAILY,
    PLAN,
}

internal enum class PlanExecutionRouteExitDecision {
    BACK,
    WAIT_FOR_COMMIT,
    DELIVER_COMMIT,
}

internal fun PlanExecutionController.arbitrateRouteExit(): PlanExecutionRouteExitDecision =
    when (state.value.command) {
        is PlanExecutionCommandState.Committing -> PlanExecutionRouteExitDecision.WAIT_FOR_COMMIT
        is PlanExecutionCommandState.Committed,
        is PlanExecutionCommandState.CommittedCoordinationFailure,
        -> PlanExecutionRouteExitDecision.DELIVER_COMMIT
        else -> PlanExecutionRouteExitDecision.BACK
    }

internal class PlanExecutionRouteExitPolicy {
    private var delivered = false

    fun requestExit(
        controller: PlanExecutionController,
        onBack: () -> Unit,
        onCommitted: (LauncherCommit) -> Unit,
    ) {
        when (controller.arbitrateRouteExit()) {
            PlanExecutionRouteExitDecision.BACK -> onBack()
            PlanExecutionRouteExitDecision.WAIT_FOR_COMMIT -> Unit
            PlanExecutionRouteExitDecision.DELIVER_COMMIT ->
                controller.state.value.command
                    .commitOrNull()
                    ?.let { deliver(it, onCommitted) }
        }
    }

    fun onCommand(
        command: PlanExecutionCommandState,
        onCommitted: (LauncherCommit) -> Unit,
    ) {
        command.commitOrNull()?.let { deliver(it, onCommitted) }
    }

    private fun deliver(
        result: LauncherCommit,
        onCommitted: (LauncherCommit) -> Unit,
    ) {
        if (delivered) return
        delivered = true
        onCommitted(result)
    }
}

private fun PlanExecutionCommandState.commitOrNull(): LauncherCommit? =
    when (this) {
        is PlanExecutionCommandState.Committed -> result
        is PlanExecutionCommandState.CommittedCoordinationFailure -> result
        else -> null
    }

internal class PlanExecutionRouteSessionOwner : ViewModel() {
    private var session: PlanExecutionRouteSession? = null

    val activeSession: PlanExecutionRouteSession?
        get() = session

    fun acquire(
        expectedIdentity: PlanActionIdentity,
        origin: PlanExecutionOrigin,
        createController: () -> PlanExecutionController,
    ): PlanExecutionRouteSession? {
        session?.let {
            return it.takeIf { retained ->
                retained.expectedIdentity == expectedIdentity && retained.origin == origin
            }
        }
        return PlanExecutionRouteSession(
            expectedIdentity,
            origin,
            createController(),
        ).also { session = it }
    }

    fun release(expected: PlanExecutionRouteSession) {
        if (session !== expected) return
        expected.controller.close()
        session = null
    }

    override fun onCleared() {
        session?.controller?.close()
        session = null
    }
}

internal class PlanExecutionRouteSession(
    val expectedIdentity: PlanActionIdentity,
    val origin: PlanExecutionOrigin,
    val controller: PlanExecutionController,
    val exitPolicy: PlanExecutionRouteExitPolicy = PlanExecutionRouteExitPolicy(),
    private val now: () -> Instant = Instant::now,
    private val deviceZone: () -> ZoneId = ZoneId::systemDefault,
) {
    var timeDraft by mutableStateOf<PlanTimeEntryDraft?>(null)
        private set

    var sequenceDraft by mutableStateOf<SequenceStartDraft<PlanActionIdentity>?>(null)
        private set

    val editingTime get() = timeDraft != null || sequenceDraft != null

    fun openSequenceOptions() {
        if (!editingTime && controller.state.value.command == PlanExecutionCommandState.Idle) {
            sequenceDraft = SequenceStartDraft.initial(expectedIdentity, now(), deviceZone())
        }
    }

    fun editSequenceStart(text: String) = editSequence { it.withLocal(text) }

    fun editSequenceElapsed(text: String) = editSequence { it.withElapsed(text, now()) }

    fun chooseSequenceOffset(offset: ZoneOffset) = editSequence { it.choose(offset) }

    private fun editSequence(
        transform: (SequenceStartDraft<PlanActionIdentity>) -> SequenceStartDraft<PlanActionIdentity>,
    ) {
        val current = sequenceDraft ?: return
        controller.resetTimeEntryIssue()
        if (controller.state.value.command == PlanExecutionCommandState.Idle) {
            sequenceDraft = transform(current)
        }
    }

    fun submitSequence(draft: SequenceStartDraft<PlanActionIdentity>) {
        if (draft !== sequenceDraft || draft.target != expectedIdentity) return
        val zone = deviceZone()
        val resolved = draft.resolve(now(), zone)
        if (resolved.issue != null) {
            controller.resetTimeEntryIssue()
            sequenceDraft = draft.reviewIssue(resolved, zone)
            return
        }
        val start = requireNotNull(resolved.instant)
        controller.launchTimeEntry(PlanTimeEntryRequest(start, null, draft.zone, emptyList()))
    }

    fun openTimeEntry(snapshot: ActivityConfigSnapshot) {
        prepareQuickDraft(snapshot)
        if (timeDraft?.snapshotId == snapshot.id) return
        val zone = deviceZone()
        val times = snapshot.timeTrackingMode.initialLaunchTimes(now(), zone)
        val completion = requireNotNull(times.end)
        timeDraft =
            PlanTimeEntryDraft(
                snapshot.id,
                zone,
                times.start?.text.orEmpty(),
                completion.text,
                times.start?.selectedOffset,
                completion.selectedOffset,
            )
    }

    fun closeTimeEntry() {
        sequenceDraft = null
        timeDraft = null
        controller.resetTimeEntryIssue()
    }

    fun editStarted(text: String) {
        val current = requireNotNull(timeDraft)
        if (current.startedText == text) return
        timeDraft = current.copy(startedText = text, startedOffset = null, issue = null)
        controller.resetTimeEntryIssue()
    }

    fun editCompleted(text: String) {
        val current = requireNotNull(timeDraft)
        if (current.completedText == text) return
        timeDraft = current.copy(completedText = text, completedOffset = null, issue = null)
        controller.resetTimeEntryIssue()
    }

    fun selectStartedOffset(offset: ZoneOffset) {
        timeDraft = requireNotNull(timeDraft).copy(startedOffset = offset, issue = null)
        controller.resetTimeEntryIssue()
    }

    fun selectCompletedOffset(offset: ZoneOffset) {
        timeDraft = requireNotNull(timeDraft).copy(completedOffset = offset, issue = null)
        controller.resetTimeEntryIssue()
    }

    fun reviewDeviceZone() {
        timeDraft =
            requireNotNull(timeDraft).copy(
                zoneId = deviceZone(),
                startedOffset = null,
                completedOffset = null,
                issue = null,
            )
        controller.resetTimeEntryIssue()
    }

    fun submitTimeEntry(
        snapshot: ActivityConfigSnapshot,
        confirmOverlap: Boolean = false,
    ) {
        val draft = timeDraft ?: return
        val values = quickDraft ?: return
        if (values.invalid.isNotEmpty()) return
        if (deviceZone() != draft.zoneId) {
            timeDraft = draft.copy(issue = StartOptionsIssue.ZONE_CHANGED)
            return
        }
        val commandAt = now()
        val input = draft.launchTimes(snapshot.timeTrackingMode)
        val (started, completed) =
            when (val times = input.resolve(commandAt, allowClockPrecision = false)) {
                is LaunchTimeResult.Valid -> times
                is LaunchTimeResult.Invalid -> {
                    timeDraft = draft.copy(issue = times.issue)
                    return
                }
            }
        if (started != null &&
            completed == null &&
            snapshot.timeTrackingMode == TimeTrackingMode.TIMER &&
            snapshot.settings.timerZeroBehavior == TimerZeroBehavior.FINISH &&
            started.plus(requireNotNull(snapshot.timerTarget)) <= commandAt
        ) {
            timeDraft = draft.copy(issue = StartOptionsIssue.EXPIRED_FINISH)
            return
        }
        timeDraft = draft.copy(issue = null)
        controller.launchTimeEntry(
            PlanTimeEntryRequest(started, completed, draft.zoneId, values.overrides(snapshot.fields)),
            confirmOverlap,
        )
    }

    var quickDraft by mutableStateOf<PlanQuickCompletionDraft?>(null)
        private set

    fun prepareQuickDraft(snapshot: ActivityConfigSnapshot) {
        if (quickDraft?.snapshotId == snapshot.id) return
        quickDraft = PlanQuickCompletionDraft.from(snapshot)
    }

    fun editNumber(
        field: ActivitySnapshotField,
        text: String,
    ) {
        require(field.type == CustomFieldType.NUMBER)
        val parsed = parseLauncherNumber(text, field.displayPrecision)
        controller.resetTimeEntryIssue()
        quickDraft =
            requireNotNull(quickDraft).edit(
                field.id,
                if (text.isBlank()) null else parsed?.let { NumberExecutionValue(field.id, it) },
                numberText = text,
                valid = text.isBlank() || parsed != null,
            )
    }

    fun editText(
        field: ActivitySnapshotField,
        text: String,
    ) {
        require(field.type == CustomFieldType.TEXT)
        controller.resetTimeEntryIssue()
        quickDraft =
            requireNotNull(quickDraft).edit(
                field.id,
                text
                    .takeIf(String::isNotBlank)
                    ?.let { TextExecutionValue(field.id, it) },
            )
    }

    fun editCategory(
        field: ActivitySnapshotField,
        optionId: ActivitySnapshotCategoryOptionId,
    ) {
        require(field.type == CustomFieldType.CATEGORY && field.categoryOptions.any { it.id == optionId })
        controller.resetTimeEntryIssue()
        quickDraft = requireNotNull(quickDraft).edit(field.id, CategoryExecutionValue(field.id, optionId))
    }

    fun markMissing(field: ActivitySnapshotField) {
        controller.resetTimeEntryIssue()
        quickDraft = requireNotNull(quickDraft).edit(field.id, null, numberText = "")
    }
}

internal data class PlanTimeEntryDraft(
    val snapshotId: ActivitySnapshotId,
    val zoneId: ZoneId,
    val startedText: String,
    val completedText: String,
    val startedOffset: ZoneOffset? = null,
    val completedOffset: ZoneOffset? = null,
    val issue: StartOptionsIssue? = null,
) {
    fun launchTimes(mode: TimeTrackingMode): LaunchTimes {
        fun boundary(
            text: String,
            offset: ZoneOffset?,
        ) = HistoricalLocalDateTime(text, offset, candidateOffsets(text, zoneId))

        return LaunchTimes(
            zoneId,
            if (mode == TimeTrackingMode.NO_LIVE_TRACKING) null else boundary(startedText, startedOffset),
            boundary(completedText, completedOffset),
            issue,
        )
    }
}

internal data class PlanQuickCompletionDraft(
    val snapshotId: ActivitySnapshotId,
    val values: Map<ActivitySnapshotFieldId, ActivityExecutionFieldValue?>,
    val numberTexts: Map<ActivitySnapshotFieldId, String>,
    val changed: Set<ActivitySnapshotFieldId> = emptySet(),
    val invalid: Set<ActivitySnapshotFieldId> = emptySet(),
) {
    fun overrides(fields: List<ActivitySnapshotField>): List<ActivityExecutionValueOverride> =
        fields.filter { it.id in changed }.map { ActivityExecutionValueOverride(it.id, values[it.id]) }

    fun edit(
        id: ActivitySnapshotFieldId,
        value: ActivityExecutionFieldValue?,
        numberText: String? = null,
        valid: Boolean = true,
    ) = copy(
        values = values + (id to value),
        numberTexts = if (numberText == null) numberTexts else numberTexts + (id to numberText),
        changed = changed + id,
        invalid = if (valid) invalid - id else invalid + id,
    )

    companion object {
        fun from(snapshot: ActivityConfigSnapshot): PlanQuickCompletionDraft {
            val values = snapshot.fields.associate { it.id to it.defaultValue() }
            return PlanQuickCompletionDraft(
                snapshot.id,
                values,
                snapshot.fields.filter { it.type == CustomFieldType.NUMBER }.associate {
                    val number = values[it.id] as? NumberExecutionValue
                    it.id to formatLauncherNumber(number?.scaledValue, it.displayPrecision)
                },
            )
        }
    }
}

private fun ActivitySnapshotField.defaultValue(): ActivityExecutionFieldValue? =
    when (type) {
        CustomFieldType.NUMBER -> defaultNumberScaled?.let { NumberExecutionValue(id, it) }
        CustomFieldType.CATEGORY -> defaultCategoryOptionId?.let { CategoryExecutionValue(id, it) }
        CustomFieldType.TEXT -> defaultText?.let { TextExecutionValue(id, it) }
    }
