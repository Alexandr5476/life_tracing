@file:Suppress("FunctionNaming")

package com.alexandr5476.lifetracing.daily

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.data.persistence.PreviewRepository
import com.alexandr5476.lifetracing.domain.ActivityExecutionFieldValue
import com.alexandr5476.lifetracing.domain.ActivityExecutionId
import com.alexandr5476.lifetracing.domain.ActivityHistoryItem
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFieldId
import com.alexandr5476.lifetracing.domain.CompletedActivityGroup
import com.alexandr5476.lifetracing.domain.ReusableActivityCatalogItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

@Composable
internal fun GroupNameEditor(
    repo: PreviewRepository,
    ids: List<ActivityExecutionId>,
    date: LocalDate,
    onCancel: () -> Unit,
    onSaved: () -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var template by remember { mutableStateOf<ReusableActivityCatalogItem?>(null) }
    var picker by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var failed by remember(ids) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    OutlinedTextField(
        name,
        {
            name = it
            template = null
        },
        Modifier.fillMaxWidth(),
        enabled = !saving,
        singleLine = true,
        label = {
            Text(
                stringResource(
                    if (template ==
                        null
                    ) {
                        R.string.group_create_activity
                    } else {
                        R.string.group_title
                    },
                ),
            )
        },
    )
    TextButton(onClick = { picker = true }, enabled = !saving) { Text(stringResource(R.string.group_pick_activity)) }
    Row {
        TextButton(onClick = onCancel, enabled = !saving) { Text(stringResource(android.R.string.cancel)) }
        TextButton(enabled = !saving && ids.size > 1 && name.isNotBlank(), onClick = {
            saving = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) { repo.group(name, ids, date, template?.id) }
                    onSaved()
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    failed = true
                } finally {
                    saving = false
                }
            }
        }) { Text(stringResource(R.string.activity_editor_done)) }
    }
    if (failed) Text(stringResource(R.string.group_failed), color = MaterialTheme.colorScheme.error)
    if (picker) {
        GroupActivityPicker(repo, { picker = false }) {
            template = it
            name = it.name
            picker = false
        }
    }
}

@Composable
private fun GroupActivityPicker(
    repo: PreviewRepository,
    onDismiss: () -> Unit,
    onSelect: (ReusableActivityCatalogItem) -> Unit,
) {
    val choices = remember { mutableStateListOf<ReusableActivityCatalogItem>() }
    var page by remember { mutableStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var more by remember { mutableStateOf(true) }
    var failure by remember { mutableStateOf(false) }
    LaunchedEffect(page) {
        loading = true
        try {
            val after = choices.lastOrNull()
            val next = withContext(Dispatchers.IO) { repo.groupTemplates(after) }
            choices.addAll(next)
            more = next.isNotEmpty()
            failure = false
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            failure = true
        } finally {
            loading = false
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.group_pick_activity)) },
        text = {
            LazyColumn(Modifier.heightIn(max = 400.dp)) {
                items(choices, key = { it.id.value }) { activity ->
                    TextButton(onClick = { onSelect(activity) }) { Text(activity.name) }
                }
                if (failure) item { Text(stringResource(R.string.live_edit_failed)) }
                if (more) {
                    item {
                        TextButton(
                            enabled = !loading,
                            onClick = { page++ },
                        ) { Text(stringResource(R.string.plan_load_more)) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

@Composable
internal fun GroupDetailsEditor(
    repo: PreviewRepository,
    group: CompletedActivityGroup,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    var item by remember { mutableStateOf<ActivityHistoryItem?>(null) }
    var failure by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val draft = remember { GroupDetailsDraft() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(group.id) {
        try {
            val loaded =
                withContext(Dispatchers.IO) { requireNotNull(repo.groupDetails(ActivityExecutionId(group.id))) }
            item = loaded
            draft.comment = loaded.snapshot.shortComment.orEmpty()
            draft.values.putAll(loaded.execution.values.associateBy { it.snapshotFieldId })
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            failure = true
        }
    }
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(group.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                GroupDetailsFields(item, draft, !saving)
                if (failure) Text(stringResource(R.string.live_edit_failed), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(enabled = item != null && !saving && draft.invalid.values.none { it }, onClick = {
                val loaded = requireNotNull(item)
                val values = draft.values.values.toList()
                val note = draft.comment
                saving = true
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) { repo.saveGroupDetails(loaded, note, values) }
                        onSaved()
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (_: Exception) {
                        failure = true
                    } finally {
                        saving = false
                    }
                }
            }) { Text(stringResource(R.string.activity_editor_done)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}

private class GroupDetailsDraft {
    var comment by mutableStateOf("")
    val values = mutableStateMapOf<ActivitySnapshotFieldId, ActivityExecutionFieldValue>()
    val invalid = mutableStateMapOf<ActivitySnapshotFieldId, Boolean>()
}

@Composable
private fun GroupDetailsFields(
    item: ActivityHistoryItem?,
    draft: GroupDetailsDraft,
    enabled: Boolean,
) {
    OutlinedTextField(
        draft.comment,
        { draft.comment = it },
        Modifier.fillMaxWidth(),
        enabled = item != null && enabled,
        label = { Text(stringResource(R.string.live_comment)) },
    )
    item?.snapshot?.fields?.sortedBy { it.position }?.forEach { field ->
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
