@file:Suppress("FunctionNaming", "LongMethod", "LongParameterList", "TooManyFunctions")

package com.alexandr5476.lifetracing.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActivityTemplateId
import com.alexandr5476.lifetracing.domain.CatalogPrimary
import com.alexandr5476.lifetracing.domain.Folder
import com.alexandr5476.lifetracing.domain.FolderTreeValidator
import com.alexandr5476.lifetracing.domain.LibraryKindFilter
import com.alexandr5476.lifetracing.domain.LibraryTemplateId
import com.alexandr5476.lifetracing.domain.LibraryTrackable
import com.alexandr5476.lifetracing.domain.SequenceTemplateId
import com.alexandr5476.lifetracing.domain.catalogActions
import com.alexandr5476.lifetracing.ui.components.AddIconButton
import com.alexandr5476.lifetracing.ui.components.CatalogControls
import com.alexandr5476.lifetracing.ui.components.CatalogItemsSection
import com.alexandr5476.lifetracing.ui.components.CatalogKindSelector
import com.alexandr5476.lifetracing.ui.components.CatalogMembership
import com.alexandr5476.lifetracing.ui.components.CatalogOrderActions
import com.alexandr5476.lifetracing.ui.components.CatalogOrganizationDialog
import com.alexandr5476.lifetracing.ui.components.CatalogRow
import com.alexandr5476.lifetracing.ui.components.CatalogSearchField
import com.alexandr5476.lifetracing.ui.components.CatalogSection
import com.alexandr5476.lifetracing.ui.components.CatalogSections
import com.alexandr5476.lifetracing.ui.components.CatalogTap
import com.alexandr5476.lifetracing.ui.components.LifeTracingAccessibleTargets
import com.alexandr5476.lifetracing.ui.components.LifeTracingDropdownMenu
import com.alexandr5476.lifetracing.ui.components.LifeTracingMenuItem
import com.alexandr5476.lifetracing.ui.components.LifeTracingPrimaryButton
import com.alexandr5476.lifetracing.ui.components.PendingScreenRead
import com.alexandr5476.lifetracing.ui.components.PinnedOrder
import com.alexandr5476.lifetracing.ui.components.RecordList
import com.alexandr5476.lifetracing.ui.components.RecordStyle
import com.alexandr5476.lifetracing.ui.components.StatusArea
import com.alexandr5476.lifetracing.ui.components.StatusLayout
import com.alexandr5476.lifetracing.ui.components.announceStatus
import com.alexandr5476.lifetracing.ui.components.catalogPagePadding
import com.alexandr5476.lifetracing.ui.components.contextKey
import com.alexandr5476.lifetracing.ui.components.startOptionsLabel
import com.alexandr5476.lifetracing.ui.describedByParent
import com.alexandr5476.lifetracing.ui.theme.spacing

private val LocalStartOptions = androidx.compose.runtime.staticCompositionLocalOf<(LibraryTemplateId) -> Unit> { {} }

@Composable
fun LibraryRoute(
    controller: LibraryController,
    onBack: () -> Unit,
    onCreateActivity: () -> Unit = {},
    onCreateSequence: () -> Unit = {},
    onOpenActivity: (ActivityTemplateId) -> Unit = {},
    onOpenSequence: (SequenceTemplateId) -> Unit = {},
    onQuickStart: (LibraryTemplateId) -> Unit = {},
    onOptions: (LibraryTemplateId) -> Unit = {},
    isRouteVisible: Boolean = true,
    currentRouteVisible: () -> Boolean = { isRouteVisible },
) {
    val state by controller.state.collectAsState()
    PendingScreenRead(state.browse == LibraryLoad.Loading || state.search == LibraryLoad.Loading)
    androidx.compose.runtime.CompositionLocalProvider(LocalStartOptions provides onOptions) {
        LibraryScreen(
            state = state,
            onAction = controller::dispatch,
            onRouteBack = onBack,
            onCreateActivity = onCreateActivity,
            onCreateSequence = onCreateSequence,
            onOpenActivity = onOpenActivity,
            onOpenSequence = onOpenSequence,
            onQuickStart = onQuickStart,
            isRouteVisible = isRouteVisible,
            currentState = { controller.state.value },
            currentRouteVisible = currentRouteVisible,
        )
    }
}

@Composable
internal fun LibraryScreen(
    state: LibraryPresentationState,
    onAction: (LibraryAction) -> Unit,
    onCreateActivity: () -> Unit = {},
    onCreateSequence: () -> Unit = {},
    onOpenActivity: (ActivityTemplateId) -> Unit = {},
    onOpenSequence: (SequenceTemplateId) -> Unit = {},
    onQuickStart: (LibraryTemplateId) -> Unit = {},
    isRouteVisible: Boolean = true,
    currentState: (() -> LibraryPresentationState)? = null,
    currentRouteVisible: (() -> Boolean)? = null,
    onRouteBack: () -> Unit,
) {
    BackHandler(enabled = isRouteVisible) {
        if (state.folderId != null) onAction(LibraryAction.Back) else onRouteBack()
    }
    val focus = rememberLibraryFocusRecovery(isRouteVisible)
    val feedback = key(isRouteVisible) { rememberLibraryRetryFeedback(state) }
    // Match callback publication ownership even when a caller supplies an equal new state object.
    val latestState = remember { mutableStateOf(state, referentialEqualityPolicy()) }
    latestState.value = state
    val latestVisible = rememberUpdatedState(isRouteVisible)
    val path = (state.browse as? LibraryLoad.Content)?.value?.path.orEmpty()
    val location = (listOf(stringResource(R.string.library_root)) + path.map(Folder::name)).joinToString(" / ")
    val scope =
        LibraryOrganizationScope(
            state,
            currentState ?: { latestState.value },
            currentRouteVisible ?: { latestVisible.value },
            location,
        )
    val dispatch: (LibraryAction) -> Unit = {
        if (it == LibraryAction.Retry) feedback.request(state)
        onAction(it)
    }
    LifeTracingAccessibleTargets {
        CatalogSections {
            CompositionLocalProvider(
                LocalLibraryFocus provides focus,
                LocalLibraryVisible provides isRouteVisible,
                LocalLibraryOrganization provides scope,
            ) {
                LibraryContent(
                    state,
                    dispatch,
                    onCreateActivity,
                    onCreateSequence,
                    onOpenActivity,
                    onOpenSequence,
                    onQuickStart,
                    feedback.succeeded,
                )
            }
        }
    }
}

@Composable
private fun LibraryContent(
    state: LibraryPresentationState,
    onAction: (LibraryAction) -> Unit,
    onCreateActivity: () -> Unit,
    onCreateSequence: () -> Unit,
    onOpenActivity: (ActivityTemplateId) -> Unit,
    onOpenSequence: (SequenceTemplateId) -> Unit,
    onQuickStart: (LibraryTemplateId) -> Unit,
    retrySucceeded: Boolean,
) {
    val focus = LocalLibraryFocus.current
    val searchDescription =
        stringResource(
            if (state.query.isBlank()) R.string.library_search_inactive else R.string.library_search_active,
        )
    Surface(color = MaterialTheme.colorScheme.background) {
        StatusLayout(
            Modifier.fillMaxSize().then(focus.root).semantics { isTraversalGroup = true },
            visible = LocalLibraryVisible.current,
            status = { area -> CatalogStatus(state, retrySucceeded, area, onAction) },
        ) { list ->
            Column(
                modifier = list.fillMaxWidth().verticalScroll(rememberScrollState()).padding(catalogPagePadding()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val createActivity = libraryPresentationCallback(block = onCreateActivity)
                val createSequence = libraryPresentationCallback(block = onCreateSequence)
                val browse = (state.browse as? LibraryLoad.Content)?.value
                if (state.folderId != null) Breadcrumb(browse?.path, true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CatalogSearchField(
                        state.query,
                        { onAction(LibraryAction.Search(it)) },
                        libraryFocusTarget()
                            .weight(
                                1f,
                            ).testTag("library-search")
                            .focusRequester(LocalLibraryFocus.current.landing)
                            .semantics { stateDescription = searchDescription },
                    )
                    LibraryCreateMenu(createActivity, createSequence, state, onAction)
                }
                CatalogKindSelector(
                    state.filter,
                    target = { libraryFocusTarget() },
                ) { onAction(LibraryAction.SetFilter(it)) }
                if (state.query.isBlank()) {
                    BrowseContent(
                        state.browse,
                        state.filter,
                        state.organization,
                        state.isMutating,
                        onAction,
                        onOpenActivity,
                        onOpenSequence,
                        onQuickStart,
                    )
                } else {
                    SearchContent(
                        state.search ?: LibraryLoad.Loading,
                        state.organization,
                        state.isMutating,
                        onAction,
                        onOpenActivity,
                        onOpenSequence,
                        onQuickStart,
                    )
                }
            }
        }
        FolderDeletionHost(state.folderDeletion, onAction)
    }
}

@Composable
private fun CatalogStatus(
    state: LibraryPresentationState,
    retrySucceeded: Boolean,
    area: StatusArea,
    onAction: (LibraryAction) -> Unit,
) {
    val visible = LocalLibraryVisible.current
    val outcome = libraryLifecycleOutcome(state)
    val succeeded = key(visible, state.folderId, state.query, state.filter) { rememberLibraryMutationFeedback(state) }
    if (!visible) return
    when {
        state.mutationFailure != null -> CatalogError(R.string.library_mutation_failure, area, onAction)
        state.organization is LibraryLoad.Failure ->
            CatalogError(
                R.string.library_organization_failure,
                area,
                onAction,
            )
        state.isMutating -> area.Message(stringResource(R.string.library_organization_busy), error = false)
        succeeded ->
            key(state.mutationSuccessGeneration) {
                CatalogConfirmation(
                    outcome?.message ?: stringResource(R.string.library_organization_updated),
                    outcome?.description,
                )
            }
        retrySucceeded -> CatalogConfirmation(stringResource(R.string.library_retry_success))
    }
}

@Composable
private fun CatalogError(
    message: Int,
    area: StatusArea,
    onAction: (LibraryAction) -> Unit,
) {
    val failure = stringResource(message)
    val reload = message == R.string.library_mutation_failure
    val label = stringResource(if (reload) R.string.library_reload else R.string.library_retry)
    val description = if (reload) label else stringResource(R.string.library_retry_for, failure)
    area.Message(failure, error = true) {
        LifeTracingPrimaryButton(
            onClick = { onAction(LibraryAction.Retry) },
            modifier = libraryFocusTarget().semantics { contentDescription = description },
        ) { Text(label, Modifier.describedByParent()) }
    }
}

@Composable
private fun CatalogConfirmation(
    message: String,
    description: String? = null,
) {
    val host = remember { SnackbarHostState() }
    LaunchedEffect(message) { host.showSnackbar(message) }
    SnackbarHost(host) {
        Snackbar {
            Text(
                message,
                modifier = Modifier.semantics { description?.let { contentDescription = it } },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun LibraryCreateMenu(
    activity: () -> Unit,
    sequence: () -> Unit,
    state: LibraryPresentationState,
    onAction: (LibraryAction) -> Unit,
) {
    var menu by remember { mutableStateOf<Any?>(null) }
    val context = stringResource(R.string.library_create_folder_here, LocalLibraryOrganization.current.location)
    FolderNameAction(
        label = R.string.library_create_folder,
        confirm = R.string.library_create,
        isMutating = state.isMutating,
        context = context,
        requiresOrganization = false,
        trigger = { target, enabled, openFolder ->
            Box {
                val add = stringResource(R.string.library_create)
                val show = libraryPresentationCallback(consume = false) { menu = Any() }
                AddIconButton(
                    label = add,
                    onClick = show,
                    modifier = target.libraryActionSemantics(show, add),
                )
                val owner = menu
                LifeTracingDropdownMenu(expanded = owner != null, onDismissRequest = { menu = null }) {
                    val entries =
                        buildList {
                            if (state.folderId == null) {
                                add(R.string.library_new_activity to activity)
                                add(R.string.library_new_sequence to sequence)
                            }
                            add(R.string.library_create_folder to openFolder)
                        }
                    for ((labelId, create) in entries) {
                        val folder = labelId == R.string.library_create_folder
                        val available = !folder || enabled
                        val select = {
                            if (owner != null && menu === owner && available) {
                                menu = null
                                create()
                            }
                        }
                        LifeTracingMenuItem(
                            label = stringResource(labelId),
                            enabled = available,
                            modifier =
                                Modifier.libraryActionSemantics(select).semantics {
                                    if (folder) contentDescription = context
                                },
                            onClick = select,
                        )
                    }
                }
            }
        },
    ) { onAction(LibraryAction.CreateFolder(it)) }
}

@Composable
private fun Breadcrumb(
    path: List<Folder>?,
    nested: Boolean,
) {
    val root = stringResource(R.string.library_root)
    val location =
        if (path == null && nested) {
            stringResource(R.string.library_nested_location)
        } else {
            (listOf(root) + path.orEmpty().map(Folder::name)).joinToString(" / ")
        }
    val description = stringResource(R.string.library_location, location)
    Text(
        text = location,
        modifier = Modifier.semantics { contentDescription = description },
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.labelLarge,
    )
}

@Composable
private fun BrowseContent(
    load: LibraryLoad<LibraryBrowse>,
    filter: LibraryKindFilter,
    organization: LibraryLoad<LibraryOrganization>,
    isMutating: Boolean,
    onAction: (LibraryAction) -> Unit,
    onOpenActivity: (ActivityTemplateId) -> Unit,
    onOpenSequence: (SequenceTemplateId) -> Unit,
    onQuickStart: (LibraryTemplateId) -> Unit,
) {
    when (load) {
        LibraryLoad.Loading -> RecordList { Text(stringResource(R.string.library_loading)) }
        is LibraryLoad.Failure -> FailureCard(R.string.library_load_failure, onAction)
        is LibraryLoad.Content -> {
            val browse = load.value
            val catalog = CatalogMembership(browse.pinned, browse.recent, filter)
            val order = catalog.pins
            val items = catalog.remaining(browse.contents, browse.folderId)
            val folders = browse.contents.folders
            if (order.visible.isNotEmpty()) {
                TrackableSection(
                    R.string.library_pinned,
                    order.visible,
                    organization,
                    isMutating,
                    onAction,
                    onOpenActivity,
                    onOpenSequence,
                    onQuickStart,
                    order,
                )
            }
            if (catalog.recent.isNotEmpty()) {
                TrackableSection(
                    R.string.launcher_recent,
                    catalog.recent,
                    organization,
                    isMutating,
                    onAction,
                    onOpenActivity,
                    onOpenSequence,
                    onQuickStart,
                )
            }
            if (folders.isNotEmpty()) {
                CatalogSection(R.string.library_folders, location = browse.folderId?.value) {
                    folders.forEachIndexed { index, folder ->
                        key(folder.id) { FolderRow(folder, index + 1, organization, isMutating, onAction) }
                    }
                }
            }
            if (items.isNotEmpty()) {
                TrackableSection(
                    if (browse.folderId == null) R.string.library_all else R.string.catalog_contents,
                    items,
                    organization,
                    isMutating,
                    onAction,
                    onOpenActivity,
                    onOpenSequence,
                    onQuickStart,
                    location = browse.folderId?.value,
                )
            }
            val noRows = order.visible.isEmpty() && catalog.recent.isEmpty() && items.isEmpty()
            if (noRows && folders.isEmpty()) {
                RecordList { Text(stringResource(R.string.library_empty)) }
            }
        }
    }
}

@Composable
private fun SearchContent(
    load: LibraryLoad<List<LibraryTrackable>>,
    organization: LibraryLoad<LibraryOrganization>,
    isMutating: Boolean,
    onAction: (LibraryAction) -> Unit,
    onOpenActivity: (ActivityTemplateId) -> Unit,
    onOpenSequence: (SequenceTemplateId) -> Unit,
    onQuickStart: (LibraryTemplateId) -> Unit,
) {
    when (load) {
        LibraryLoad.Loading -> RecordList { Text(stringResource(R.string.library_search_loading)) }
        is LibraryLoad.Failure -> FailureCard(R.string.library_search_failure, onAction)
        is LibraryLoad.Content -> {
            if (load.value.isEmpty()) {
                RecordList { Text(stringResource(R.string.library_search_empty)) }
            } else {
                TrackableSection(
                    R.string.library_search_results,
                    load.value,
                    organization,
                    isMutating,
                    onAction,
                    onOpenActivity,
                    onOpenSequence,
                    onQuickStart,
                )
            }
        }
    }
}

@Composable
private fun FailureCard(
    message: Int,
    onAction: (LibraryAction) -> Unit,
) = RecordList(style = RecordStyle.ERROR) {
    val visible = LocalLibraryVisible.current
    Text(
        stringResource(message),
        color = MaterialTheme.colorScheme.onErrorContainer,
        modifier = Modifier.semantics { announceStatus(visible) },
    )
    val retryLabel = stringResource(R.string.library_retry_for, stringResource(message))
    LifeTracingPrimaryButton(
        onClick = { onAction(LibraryAction.Retry) },
        modifier = libraryFocusTarget().semantics { contentDescription = retryLabel },
    ) {
        Text(stringResource(R.string.library_retry), Modifier.describedByParent())
    }
}

@Composable
private fun TrackableSection(
    title: Int,
    items: List<LibraryTrackable>,
    organization: LibraryLoad<LibraryOrganization>,
    isMutating: Boolean,
    onAction: (LibraryAction) -> Unit,
    onOpenActivity: (ActivityTemplateId) -> Unit,
    onOpenSequence: (SequenceTemplateId) -> Unit,
    onQuickStart: (LibraryTemplateId) -> Unit,
    order: PinnedOrder? = null,
    location: String? = null,
) = CatalogItemsSection(title, items, location = location) { item, context ->
    TrackableRow(
        item,
        context.full,
        organization,
        isMutating,
        onAction,
        onOpenActivity,
        onOpenSequence,
        onQuickStart,
        order,
    )
}

@Composable
private fun TrackableRow(
    item: LibraryTrackable,
    context: String,
    organization: LibraryLoad<LibraryOrganization>,
    isMutating: Boolean,
    onAction: (LibraryAction) -> Unit,
    onOpenActivity: (ActivityTemplateId) -> Unit,
    onOpenSequence: (SequenceTemplateId) -> Unit,
    onQuickStart: (LibraryTemplateId) -> Unit,
    order: PinnedOrder?,
) {
    val open =
        libraryPresentationCallback {
            when (val id = item.id) {
                is LibraryTemplateId.Activity -> onOpenActivity(id.id)
                is LibraryTemplateId.Sequence -> onOpenSequence(id.id)
            }
        }
    val quickStart = libraryPresentationCallback { onQuickStart(item.id) }
    val openLabel = stringResource(R.string.library_open_template, context)
    val actions = item.catalogActions(replacing = false)
    val quickLabel =
        stringResource(
            if (actions.primary ==
                CatalogPrimary.MARK
            ) {
                R.string.quick_mark_named
            } else {
                R.string.library_quick_start_template
            },
            context,
        )
    val options = LocalStartOptions.current
    val optionsLabel = item.startOptionsLabel()
    val openOptions = libraryPresentationCallback { options(item.id) }
    val canOrganize = organization is LibraryLoad.Content || (order?.visible?.size ?: 0) > 1
    val organizeLabel = stringResource(R.string.library_organize_template, context)
    var showOrganization by remember(item.id) { mutableStateOf(false) }
    val organize = libraryPresentationCallback(consume = false) { showOrganization = true }
    CatalogRow(
        item,
        actions,
        controls =
            CatalogControls(
                open = CatalogTap(openLabel, open, libraryFocusTarget().libraryActionSemantics(open, openLabel)),
                play =
                    CatalogTap(
                        quickLabel,
                        quickStart,
                        libraryFocusTarget()
                            .libraryActionSemantics(
                                quickStart,
                                quickLabel,
                            ).testTag("library-quick-start"),
                    ),
                options =
                    CatalogTap(
                        optionsLabel,
                        openOptions,
                        libraryFocusTarget().libraryActionSemantics(openOptions, optionsLabel),
                    ),
                organize = CatalogTap(organizeLabel, organize).takeIf { canOrganize },
            ),
    )
    androidx.compose.runtime.LaunchedEffect(canOrganize) {
        if (!canOrganize) showOrganization = false
    }
    if (showOrganization && canOrganize) {
        LibraryOrganizationDialog(item.name, { showOrganization = false }) {
            androidx.compose.foundation.layout.FlowRow {
                CatalogOrderActions(order, item.id, context) { label, description, ids ->
                    OrganizationButton(
                        label,
                        description,
                        !isMutating && ids != null,
                        requiresOrganization = false,
                    ) {
                        showOrganization = false
                        if (ids != null) onAction(LibraryAction.ReorderPinned(ids))
                    }
                }
            }
            OrganizationActions(item, context, organization, isMutating) { action ->
                showOrganization = false
                onAction(action)
            }
        }
    }
}

@Composable
private fun LibraryOrganizationDialog(
    name: String,
    close: () -> Unit,
    content: @Composable () -> Unit,
) = CatalogOrganizationDialog(name, close) {
    RestoreLibraryInvoker(LocalLibraryFocus.current, LocalLibraryVisible.current)
    content()
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun OrganizationActions(
    item: LibraryTrackable,
    context: String,
    organization: LibraryLoad<LibraryOrganization>,
    isMutating: Boolean,
    onAction: (LibraryAction) -> Unit,
) {
    val catalog = (organization as? LibraryLoad.Content)?.value ?: return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
    ) {
        val pinned = item.pinnedRank != null
        OrganizationButton(
            stringResource(if (pinned) R.string.library_unpin else R.string.library_pin),
            stringResource(if (pinned) R.string.library_unpin_target else R.string.library_pin_target, context),
            !isMutating,
            selected = pinned,
        ) { onAction(LibraryAction.SetPinned(item.id, !pinned)) }
        if (item.folderId != null) {
            OrganizationButton(
                stringResource(R.string.library_move_to_root),
                stringResource(R.string.library_move_target_root, context),
                !isMutating,
            ) {
                onAction(LibraryAction.MoveTemplate(item.id, null))
            }
        }
    }
    catalog.folders.forEachIndexed { index, folder ->
        key(folder.id) {
            if (folder.id != item.folderId) {
                OrganizationButton(
                    stringResource(R.string.library_move_to_folder, folder.name),
                    stringResource(
                        R.string.library_move_target_folder,
                        context,
                        libraryFolderContext(folder, index + 1),
                    ),
                    !isMutating,
                ) { onAction(LibraryAction.MoveTemplate(item.id, folder.id)) }
            }
        }
    }
    FolderNameAction(
        R.string.library_create_tag,
        R.string.library_create,
        isMutating = isMutating,
        context = stringResource(R.string.library_create_tag_target, context),
    ) {
        onAction(LibraryAction.CreateAndAssignTag(item.id, it))
    }
    catalog.tags.forEachIndexed { index, tag ->
        key(tag.id) {
            val assigned = tag.id in item.tagIds
            val tagContext = stringResource(R.string.library_tag_context, tag.name, index + 1)
            OrganizationButton(
                stringResource(if (assigned) R.string.library_remove_tag else R.string.library_add_tag, tag.name),
                stringResource(
                    if (assigned) R.string.library_unassign_target_tag else R.string.library_assign_target_tag,
                    context,
                    tagContext,
                ),
                !isMutating,
                selected = assigned,
            ) {
                onAction(
                    if (assigned) {
                        LibraryAction.UnassignTag(
                            item.id,
                            tag.id,
                        )
                    } else {
                        LibraryAction.AssignTag(item.id, tag.id)
                    },
                )
            }
        }
    }
    TemplateArchiveAction(item, context, isMutating, onAction)
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun FolderRow(
    folder: Folder,
    position: Int,
    organization: LibraryLoad<LibraryOrganization>,
    isMutating: Boolean,
    onAction: (LibraryAction) -> Unit,
) {
    var showOrganization by remember(folder.id) { mutableStateOf(false) }
    val focus = LocalLibraryFocus.current
    val folderFocus = rememberLibraryFocusHandle(!isMutating)
    val context = libraryFolderContext(folder, position)
    val openLabel = stringResource(R.string.library_open_folder, folder.name, position)
    val organizeLabel = stringResource(R.string.library_organize_folder, folder.name, position)
    val open = libraryPresentationCallback { onAction(LibraryAction.OpenFolder(folder.id)) }
    val organize = libraryPresentationCallback(consume = false) { showOrganization = !showOrganization }
    Text(
        folder.name,
        libraryFocusTarget()
            .focusRequester(folderFocus.requester)
            .fillMaxWidth()
            .contextKey(organize)
            .libraryActionSemantics(open, openLabel)
            .combinedClickable(
                onClick = open,
                onClickLabel = openLabel,
                onLongClick = organize,
                onLongClickLabel = organizeLabel,
            ).semantics { contentDescription = openLabel }
            .padding(vertical = 12.dp),
        style = MaterialTheme.typography.titleSmall,
    )
    if (!showOrganization) return
    val folders = (organization as? LibraryLoad.Content)?.value?.folders ?: return
    LibraryOrganizationDialog(folder.name, { showOrganization = false }) {
        FolderOrganizationActions(folder, folders, context, isMutating) { action ->
            if (action is LibraryAction.RequestFolderDeletion) {
                focus.deletionOrigin = LibraryDeletionOrigin(folder.id, context, folderFocus)
            }
            showOrganization = false
            onAction(action)
        }
    }
}

@Composable
private fun FolderOrganizationActions(
    folder: Folder,
    folders: List<Folder>,
    context: String,
    isMutating: Boolean,
    onAction: (LibraryAction) -> Unit,
) {
    val forbidden =
        FolderTreeValidator.forbiddenDestinations(
            folder.id,
            folders.associate { it.id to it.parentFolderId },
        )
    FolderNameAction(
        R.string.library_rename_folder,
        R.string.library_rename,
        initialValue = folder.name,
        isMutating = isMutating,
        context = stringResource(R.string.library_rename_folder_target, context),
    ) {
        onAction(LibraryAction.RenameFolder(folder.id, it))
    }
    OrganizationButton(
        stringResource(R.string.library_move_to_root),
        stringResource(R.string.library_move_target_root, context),
        !isMutating,
    ) {
        onAction(LibraryAction.MoveFolder(folder.id, null))
    }
    folders.forEachIndexed { index, destination ->
        key(destination.id) {
            if (destination.id !in forbidden) {
                OrganizationButton(
                    stringResource(R.string.library_move_to_folder, destination.name),
                    stringResource(
                        R.string.library_move_target_folder,
                        context,
                        libraryFolderContext(
                            destination,
                            index + 1,
                        ),
                    ),
                    !isMutating,
                ) { onAction(LibraryAction.MoveFolder(folder.id, destination.id)) }
            }
        }
    }
    FolderDeleteAction(folder, context, isMutating, onAction)
}
