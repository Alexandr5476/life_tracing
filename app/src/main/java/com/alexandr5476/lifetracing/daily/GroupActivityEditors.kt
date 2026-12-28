@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.daily

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.data.persistence.PreviewRepository
import com.alexandr5476.lifetracing.domain.ActivityConfigSnapshot
import com.alexandr5476.lifetracing.domain.ActivityExecutionFieldValue
import com.alexandr5476.lifetracing.domain.ActivityExecutionId
import com.alexandr5476.lifetracing.domain.ActivityHistoryItem
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFieldId
import com.alexandr5476.lifetracing.domain.ActivityTemplateId
import com.alexandr5476.lifetracing.domain.CompletedActivityGroup
import com.alexandr5476.lifetracing.domain.CompletedActivityHistoryRoot
import com.alexandr5476.lifetracing.domain.GroupActivityDraft
import com.alexandr5476.lifetracing.domain.GroupRestriction
import com.alexandr5476.lifetracing.editor.ActivityTemplateEditorController
import com.alexandr5476.lifetracing.editor.ActivityTemplateEditorSave
import com.alexandr5476.lifetracing.editor.ActivityTemplateEditorTarget
import com.alexandr5476.lifetracing.editor.EmbeddedActivityEditor
import com.alexandr5476.lifetracing.history.HistoryActivityPicker
import com.alexandr5476.lifetracing.ui.components.CompletedContent
import com.alexandr5476.lifetracing.ui.components.DisclosureIndicator
import com.alexandr5476.lifetracing.ui.components.LifeTracingOutlinedTextField
import com.alexandr5476.lifetracing.ui.components.RecordDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

@Composable
internal fun GroupSelection(
    proposal: GroupProposal,
    date: LocalDate,
    onCancel: () -> Unit,
    onSaved: () -> Unit,
) {
    val repo = LocalGroupRepository.current ?: return
    val pending = LocalDayGroups.current.pendingId != null
    var choosing by rememberSaveable(date) { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (!pending && proposal.members.isNotEmpty()) {
            Text(
                stringResource(R.string.group_count, proposal.members.size),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.titleSmall,
            )
        }
        proposal.blocker?.let { GroupWarning(it) }
        FlowRow {
            Button(onClick = {
                choosing = true
            }, enabled = proposal.blocker == null, modifier = Modifier.testTag("group-merge")) {
                Text(stringResource(R.string.group_merge))
            }
            TextButton(onClick = onCancel) { Text(stringResource(R.string.manual_history_cancel)) }
        }
    }
    if (choosing) {
        GroupCreation(repo, proposal, date, { choosing = false }, onSaved)
    }
}

internal fun GroupRestriction.messageId(): Int =
    when (this) {
        GroupRestriction.TOO_FEW -> R.string.group_select_second
        GroupRestriction.DEPTH -> R.string.group_too_deep
        GroupRestriction.CROSSING -> R.string.group_crossing
        GroupRestriction.DUPLICATE -> R.string.group_duplicate
        GroupRestriction.NON_CONTIGUOUS -> R.string.group_non_contiguous
    }

@Composable
private fun GroupWarning(label: Int) {
    Text(
        stringResource(label),
        Modifier.semantics {
            liveRegion = LiveRegionMode.Polite
        },
        style = MaterialTheme.typography.bodySmall,
    )
}

/** One submission guard for creating a group and correcting its own independent facts. */
private class GroupSubmission(
    private val scope: CoroutineScope,
    val failureText: Int = R.string.group_save_failed,
) {
    var saving by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)

    fun submit(
        saved: () -> Unit,
        write: () -> Unit,
    ) {
        if (saving) return
        saving = true
        failed = false
        scope.launch {
            try {
                withContext(Dispatchers.IO) { write() }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                failed = true
                saving = false
                return@launch
            }
            saved()
        }
    }
}

private class GroupCreator(
    scope: CoroutineScope,
) {
    var creating by mutableStateOf(false)
    var chosen by mutableStateOf<GroupActivityDraft?>(null)
    val submission = GroupSubmission(scope)
    val editor =
        ActivityTemplateEditorController(
            scope,
            ActivityTemplateEditorTarget.New,
            { null },
            { _, _, _ -> error("Submitted as a draft") },
            { _, _, _, _ -> error("Submitted as a draft") },
            java.time.Instant::now,
        )

    fun back(dismiss: () -> Unit) {
        if (submission.saving) return
        when {
            chosen != null -> chosen = null
            creating -> creating = false
            else -> dismiss()
        }
        submission.failed = false
    }
}

@Composable
private fun GroupCreation(
    repo: PreviewRepository,
    proposal: GroupProposal,
    date: LocalDate,
    dismiss: () -> Unit,
    saved: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val current by rememberUpdatedState(proposal)
    val creator = remember { GroupCreator(scope) }
    DisposableEffect(creator) { onDispose { creator.editor.close() } }
    val selected = creator.chosen
    val draft = remember(selected) { GroupDetailsDraft(selected?.comment, selected?.values.orEmpty()) }
    val submission = creator.submission
    val title =
        selected?.snapshot?.name
            ?: stringResource(if (creator.creating) R.string.group_create_activity else R.string.group_pick_activity)
    val backLabel =
        if (selected != null ||
            creator.creating
        ) {
            R.string.group_reselect
        } else {
            R.string.manual_history_cancel
        }
    submission.GroupDialog(title, backLabel, { creator.back(dismiss) }, confirm = {
        if (selected != null) {
            Button(
                enabled = !submission.saving && draft.valid && proposal.blocker == null,
                onClick = confirm@{
                    if (current.blocker != null || creator.chosen !== selected) return@confirm
                    val ids = current.members.map { it.executionId }
                    val request = selected.copy(comment = draft.comment, values = draft.values.values.toList())
                    submission.submit(saved) { repo.group(request, ids, date) }
                },
                modifier = Modifier.testTag("group-confirm"),
            ) { Text(stringResource(R.string.group_merge)) }
        } else if (creator.creating) {
            TextButton(onClick = { creator.editor.submit { creator.chosen = repo.groupActivities.prepare(it) } }) {
                Text(stringResource(R.string.activity_editor_done))
            }
        }
    }) {
        if (selected == null) {
            GroupActivityPicker(repo, creator)
        } else {
            if (proposal.blocker == null) GroupMemberList(proposal.members) else GroupWarning(proposal.blocker)
            GroupDetailsFields(selected.snapshot, draft, !submission.saving)
        }
    }
}

@Composable
private fun GroupActivityPicker(
    repo: PreviewRepository,
    creator: GroupCreator,
) {
    if (creator.creating) {
        val state by creator.editor.state.collectAsState()
        EmbeddedActivityEditor(state, creator.editor, !creator.submission.saving) { Modifier }
        if (state.save is ActivityTemplateEditorSave.Failure) {
            Text(stringResource(R.string.group_check_fields), color = MaterialTheme.colorScheme.error)
        }
    } else {
        TextButton(onClick = { creator.creating = true }) { Text(stringResource(R.string.group_create_activity)) }
        HistoryActivityPicker(
            { query, offset -> withContext(Dispatchers.IO) { repo.groupActivities.choices(query, offset) } },
            { id -> withContext(Dispatchers.IO) { repo.groupActivities.prepare(ActivityTemplateId(id)) } },
            { creator.chosen = it },
        )
    }
}

@Composable
private fun GroupMemberList(members: List<CompletedActivityHistoryRoot>) {
    Text(stringResource(R.string.group_count, members.size))
    var show by rememberSaveable { mutableStateOf(false) }
    val state = stringResource(if (show) R.string.library_expanded else R.string.library_collapsed)
    TextButton(onClick = { show = !show }, modifier = Modifier.semantics { stateDescription = state }) {
        Text(stringResource(R.string.group_members))
        DisclosureIndicator(show)
    }
    if (show) members.forEach { member -> CompletedContent(member) }
}

@Composable
private fun GroupSubmission.GroupDialog(
    title: String,
    backLabel: Int,
    back: () -> Unit,
    confirm: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    RecordDialog(
        title = title,
        onDismissRequest = { if (!saving) back() },
        confirmButton = confirm,
        dismissButton = {
            TextButton(onClick = back, enabled = !saving) { Text(stringResource(backLabel)) }
        },
    ) {
        content()
        if (failed) {
            Text(
                stringResource(failureText),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
internal fun GroupDetailsEditor(
    repo: PreviewRepository,
    group: CompletedActivityGroup,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val submission = remember { GroupSubmission(scope, R.string.group_edit_failed) }
    var item by remember { mutableStateOf<ActivityHistoryItem?>(null) }
    LaunchedEffect(group.id) {
        try {
            item = withContext(Dispatchers.IO) { requireNotNull(repo.groupDetails(ActivityExecutionId(group.id))) }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            submission.failed = true
        }
    }
    val loaded = item
    val draft =
        remember(loaded) {
            GroupDetailsDraft(loaded?.snapshot?.shortComment, loaded?.execution?.values.orEmpty())
        }
    submission
        .GroupDialog(
            loaded?.snapshot?.name ?: group.name,
            R.string.manual_history_cancel,
            onDismiss,
            confirm = {
                TextButton(
                    enabled = loaded != null && !submission.saving && draft.valid,
                    onClick = {
                        val values = draft.values.values.toList()
                        val note = draft.comment
                        submission.submit(onSaved) { repo.saveGroupDetails(requireNotNull(loaded), note, values) }
                    },
                ) { Text(stringResource(R.string.activity_editor_done)) }
            },
        ) {
            if (loaded != null) {
                GroupDetailsFields(loaded.snapshot, draft, !submission.saving)
            } else if (!submission.failed) {
                Text(stringResource(R.string.group_loading))
            }
        }
}

private class GroupDetailsDraft(
    initialComment: String?,
    initialValues: List<ActivityExecutionFieldValue>,
) {
    var comment by mutableStateOf(initialComment.orEmpty())
    val valid get() = invalid.values.none { it }
    val values =
        mutableStateMapOf<ActivitySnapshotFieldId, ActivityExecutionFieldValue>().apply {
            putAll(initialValues.associateBy { it.snapshotFieldId })
        }
    val invalid = mutableStateMapOf<ActivitySnapshotFieldId, Boolean>()
}

@Composable
private fun GroupDetailsFields(
    item: ActivityConfigSnapshot,
    draft: GroupDetailsDraft,
    enabled: Boolean,
) {
    LifeTracingOutlinedTextField(
        draft.comment,
        { draft.comment = it },
        Modifier.fillMaxWidth(),
        enabled = enabled,
        label = { Text(stringResource(R.string.live_comment)) },
    )
    item.fields.sortedBy { it.position }.forEach { field ->
        key(field.id) {
            LiveValueField(
                field,
                draft.values[field.id],
                enabled,
                { draft.invalid[field.id] = it },
            ) { value ->
                if (value == null) draft.values.remove(field.id) else draft.values[field.id] = value
            }
        }
    }
}
