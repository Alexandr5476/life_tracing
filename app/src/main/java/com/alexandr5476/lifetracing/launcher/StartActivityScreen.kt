@file:Suppress(
    "FunctionNaming",
    "LongMethod",
    "LongParameterList",
    "MagicNumber",
    "MaxLineLength",
    "TooManyFunctions",
    "ComplexCondition",
)

package com.alexandr5476.lifetracing.launcher

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActivityLaunchMainValue
import com.alexandr5476.lifetracing.domain.ActivityTemplateField
import com.alexandr5476.lifetracing.domain.CatalogPrimary
import com.alexandr5476.lifetracing.domain.CategoryOptionId
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.Folder
import com.alexandr5476.lifetracing.domain.FolderId
import com.alexandr5476.lifetracing.domain.LibraryContents
import com.alexandr5476.lifetracing.domain.LibraryKindFilter
import com.alexandr5476.lifetracing.domain.LibraryLaunchTarget
import com.alexandr5476.lifetracing.domain.LibraryTemplateId
import com.alexandr5476.lifetracing.domain.LibraryTrackable
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.domain.catalogActions
import com.alexandr5476.lifetracing.editor.ActivityTemplateEditorRoute
import com.alexandr5476.lifetracing.editor.LocalLauncherCreation
import com.alexandr5476.lifetracing.editor.SequenceTemplateEditorRoute
import com.alexandr5476.lifetracing.history.EntryFieldActions
import com.alexandr5476.lifetracing.history.TemplateEntryField
import com.alexandr5476.lifetracing.history.proposedNumber
import com.alexandr5476.lifetracing.ui.components.CatalogControls
import com.alexandr5476.lifetracing.ui.components.CatalogItemsSection
import com.alexandr5476.lifetracing.ui.components.CatalogKindSelector
import com.alexandr5476.lifetracing.ui.components.CatalogOrderActions
import com.alexandr5476.lifetracing.ui.components.CatalogOrganizationDialog
import com.alexandr5476.lifetracing.ui.components.CatalogRow
import com.alexandr5476.lifetracing.ui.components.CatalogSearchField
import com.alexandr5476.lifetracing.ui.components.CatalogSection
import com.alexandr5476.lifetracing.ui.components.CatalogSections
import com.alexandr5476.lifetracing.ui.components.CatalogTap
import com.alexandr5476.lifetracing.ui.components.ItemHeading
import com.alexandr5476.lifetracing.ui.components.LifeTracingAccessibleTargets
import com.alexandr5476.lifetracing.ui.components.LifeTracingChoiceButton
import com.alexandr5476.lifetracing.ui.components.LifeTracingOutlinedTextField
import com.alexandr5476.lifetracing.ui.components.LifeTracingPrimaryButton
import com.alexandr5476.lifetracing.ui.components.LifeTracingSecondaryButton
import com.alexandr5476.lifetracing.ui.components.LifeTracingTextButton
import com.alexandr5476.lifetracing.ui.components.OffsetChoices
import com.alexandr5476.lifetracing.ui.components.OffsetTarget
import com.alexandr5476.lifetracing.ui.components.PendingScreenRead
import com.alexandr5476.lifetracing.ui.components.PinnedOrder
import com.alexandr5476.lifetracing.ui.components.RecordList
import com.alexandr5476.lifetracing.ui.components.RecordStyle
import com.alexandr5476.lifetracing.ui.components.SectionHeading
import com.alexandr5476.lifetracing.ui.components.TemporalInput
import com.alexandr5476.lifetracing.ui.components.TimeEntryZone
import com.alexandr5476.lifetracing.ui.components.catalogItems
import com.alexandr5476.lifetracing.ui.components.catalogMatches
import com.alexandr5476.lifetracing.ui.components.catalogNeedsKeyboardSpace
import com.alexandr5476.lifetracing.ui.components.catalogPagePadding
import com.alexandr5476.lifetracing.ui.components.clearValueIcon
import com.alexandr5476.lifetracing.ui.components.fieldKeyboard
import com.alexandr5476.lifetracing.ui.components.startOptionsLabel
import com.alexandr5476.lifetracing.ui.describedByParent
import com.alexandr5476.lifetracing.ui.theme.spacing

private val LocalCatalogPin =
    androidx.compose.runtime
        .staticCompositionLocalOf<((LibraryTemplateId, Boolean) -> Unit)?> {
            null
        }
private val LocalReplacingActivity = androidx.compose.runtime.staticCompositionLocalOf { false }

@Composable
internal fun StartActivityRoute(
    session: StartActivityRouteSession,
    onBack: () -> Unit,
    onCommitted: () -> Unit,
    onCreateTemplate: () -> Unit = {},
    onCreateSequence: () -> Unit = {},
    isRouteVisible: Boolean = true,
) {
    val controller = session.controller
    val state = controller.state.collectAsState().value
    PendingScreenRead(state.pending())
    val exitPolicy = session.exitPolicy
    val exitRoute = {
        exitPolicy.requestExit(controller::arbitrateRouteExit, onBack, onCommitted)
    }
    LaunchedEffect(state.command) {
        exitPolicy.onCommand(state.command, onCommitted)
    }
    if (session.activityEditor != null || session.sequenceEditor != null) {
        LauncherCreationRoute(session, state.command, isRouteVisible, exitRoute)
        return
    }
    val replacing = controller.replaceCommand != null
    val hasCatalog = (state.home as? LauncherLoad.Content)?.value?.hasBrowseableContents == true
    LaunchedEffect(controller, hasCatalog, isRouteVisible) {
        if (isRouteVisible && hasCatalog && controller.state.value.browse == LauncherLoad.Idle) {
            controller.dispatch(StartActivityAction.Browse(null))
        }
    }
    androidx.compose.runtime.CompositionLocalProvider(
        LocalReplacingActivity provides replacing,
        LocalCatalogPin provides if (isRouteVisible && !replacing) controller::changeItemPin else null,
    ) {
        StartActivityScreen(
            state,
            { action ->
                val cancel = action == StartActivityAction.CancelPreflight || action == StartActivityAction.CloseOptions
                if (session.fromLibrary && cancel) {
                    if (isRouteVisible && controller.state.value.command === state.command) exitRoute()
                } else {
                    controller.dispatch(action)
                }
            },
            session.interaction,
            onCreateTemplate = onCreateTemplate,
            onCreateSequence = onCreateSequence,
            fromLibrary = session.fromLibrary,
            liveSwitchPreviews = controller.liveSwitchPreviews,
            onRouteBack = exitRoute,
            isRouteVisible = isRouteVisible,
        )
    }
}

private fun StartActivityState.pending(): Boolean {
    val reading = listOf(home, browse, search, options, selected).any { it == LauncherLoad.Loading }
    return reading ||
        command is LauncherCommandState.Checking ||
        command is LauncherCommandState.Committing ||
        command is LauncherCommandState.Committed
}

@Composable
private fun LauncherCreationRoute(
    session: StartActivityRouteSession,
    command: LauncherCommandState,
    isRouteVisible: Boolean,
    exitRoute: () -> Unit,
) {
    val controller = session.controller
    val activityEditor = session.activityEditor
    if (command == LauncherCommandState.Idle) {
        androidx.compose.runtime.CompositionLocalProvider(LocalLauncherCreation provides session.creationOptions) {
            if (activityEditor != null) {
                ActivityTemplateEditorRoute(
                    activityEditor,
                    isRouteVisible = isRouteVisible,
                    onBack = session::discardCreation,
                )
            } else {
                SequenceTemplateEditorRoute(
                    requireNotNull(session.sequenceEditor),
                    isRouteVisible = isRouteVisible,
                    onBack = session::discardCreation,
                )
            }
        }
    } else {
        val canReturn =
            command is LauncherCommandState.Conflict ||
                command is LauncherCommandState.Rejected ||
                command is LauncherCommandState.Preflight ||
                command is LauncherCommandState.Checking
        BackHandler(enabled = isRouteVisible) { if (canReturn) controller.resetCreation() else exitRoute() }
        Column(modifier = Modifier.fillMaxSize().padding(MaterialTheme.spacing.xLarge)) {
            CommandPresentation(
                command,
                controller.creationName,
                controller.liveSwitchPreviews,
                controller::dispatch,
                showRetry = false,
            )
            if (command is LauncherCommandState.Rejected || command is LauncherCommandState.Conflict) {
                LifeTracingSecondaryButton(onClick = controller::resetCreation) {
                    Text(stringResource(R.string.creation_edit_draft))
                }
            }
        }
    }
}

@Suppress("CyclomaticComplexMethod") // Launcher sections remain in their product order.
@Composable
internal fun StartActivityScreen(
    state: StartActivityState,
    onAction: (StartActivityAction) -> Unit,
    interaction: StartActivityRouteInteraction,
    isRouteVisible: Boolean = true,
    fromLibrary: Boolean = false,
    liveSwitchPreviews: kotlinx.coroutines.flow.Flow<LiveSwitchPreview?> = emptyLiveSwitchPreviews,
    onCreateTemplate: () -> Unit = {},
    onCreateSequence: () -> Unit = {},
    onRouteBack: () -> Unit = {},
) {
    val replacementMode = LocalReplacingActivity.current
    var chosenType by rememberSaveable { mutableStateOf(LibraryKindFilter.ALL) }
    val filter = if (replacementMode) LibraryKindFilter.ACTIVITIES else chosenType
    val home = (state.home as? LauncherLoad.Content)?.value
    val order = remember(home?.pinned, filter) { PinnedOrder(home?.pinned.orEmpty(), filter) }
    val selected = state.selected
    val quickEditor = interaction.quickEditor
    val quickTarget =
        ((selected as? LauncherLoad.Content)?.value as? LibraryLaunchTarget.Activity)
            ?.takeIf { it.id == quickEditor?.targetId && it.mainValue?.fieldId == quickEditor.fieldId }
    val options: (LibraryTemplateId) -> Unit = { id ->
        onAction(StartActivityAction.OpenOptions(id))
    }
    val select: (LibraryTemplateId) -> Unit = { id ->
        interaction.select(id)
        onAction(StartActivityAction.Select(id))
    }
    LaunchedEffect(selected, interaction.pendingSelectionId) {
        if (state.oneOff != null) return@LaunchedEffect
        val target = (selected as? LauncherLoad.Content)?.value ?: return@LaunchedEffect
        interaction.resolveSelection(target)?.let(onAction)
    }
    val cancelQuick = if (fromLibrary) onRouteBack else interaction::cancelQuickEditor
    val navigateBack = {
        when {
            state.command is LauncherCommandState.Committing ||
                state.command is LauncherCommandState.Committed ||
                state.command is LauncherCommandState.CommittedCoordinationFailure -> onRouteBack()
            state.oneOff != null -> onAction(StartActivityAction.CloseOneOff)
            state.hasOptions -> onAction(StartActivityAction.CloseOptions)
            state.command != LauncherCommandState.Idle -> onRouteBack()
            quickEditor != null -> cancelQuick()
            interaction.browsePath.isNotEmpty() ->
                onAction(StartActivityAction.Browse(interaction.browseBack()))
            else -> onRouteBack()
        }
    }
    BackHandler(enabled = isRouteVisible, onBack = navigateBack)
    val listState = rememberLazyListState()
    val editorKind =
        when {
            quickTarget != null -> "quick"
            state.oneOff != null -> "one-off"
            state.hasOptions -> "options"
            else -> null
        }
    val searchFocus = remember { FocusRequester() }
    var searchHasFocus by remember { mutableStateOf(false) }
    val keyboardNavigation =
        androidx.compose.ui.platform.LocalInputModeManager.current.inputMode ==
            androidx.compose.ui.input.InputMode.Keyboard
    LaunchedEffect(interaction, isRouteVisible, keyboardNavigation) {
        if (isRouteVisible && !searchHasFocus && editorKind == null && state.command == LauncherCommandState.Idle) {
            listState.scrollToItem(0)
            if (keyboardNavigation) searchFocus.requestFocus()
        }
    }
    var editorWasOpen by remember { mutableStateOf(false) }
    var preflightWasOpen by remember { mutableStateOf(false) }
    val conflictOpen = state.command is LauncherCommandState.Conflict
    LaunchedEffect(conflictOpen) { if (conflictOpen) listState.scrollToItem(0) }
    val preflightOpen = state.command is LauncherCommandState.Preflight
    LaunchedEffect(editorKind, preflightOpen) {
        val returning = (editorWasOpen && editorKind == null) || (preflightWasOpen && !preflightOpen)
        if (editorKind != null || (returning && state.command == LauncherCommandState.Idle)) {
            listState.scrollToItem(0)
            if (isRouteVisible && editorKind == null && keyboardNavigation) searchFocus.requestFocus()
        }
        editorWasOpen = editorKind != null
        preflightWasOpen = preflightOpen
    }
    LifeTracingAccessibleTargets {
        CatalogSections {
            Surface(color = MaterialTheme.colorScheme.background) {
                LauncherColumn { compact ->
                    val showCreation = editorKind == null && state.command == LauncherCommandState.Idle
                    val inline = compact && state.searchQuery.isNotBlank()
                    val create: @Composable () -> Unit = {
                        CreationFooter(
                            enabled = isRouteVisible && state.canSelect(quickEditor != null),
                            replacing = replacementMode,
                            newActivity = onCreateTemplate,
                            newSequence = onCreateSequence,
                            modifier = if (inline) Modifier else Modifier.padding(catalogPagePadding()),
                        )
                    }
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth().semantics { isTraversalGroup = true },
                        state = listState,
                        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
                        contentPadding = catalogPagePadding(),
                    ) {
                        val showSearch = editorKind == null && !conflictOpen && !preflightOpen
                        if (showSearch) {
                            item {
                                SearchSection(
                                    query = state.searchQuery,
                                    state = state.search,
                                    searchModifier =
                                        Modifier
                                            .testTag("launcher-search")
                                            .focusRequester(searchFocus)
                                            .onFocusChanged { searchHasFocus = it.hasFocus },
                                    filter = filter,
                                    onFilter = if (replacementMode) null else { kind -> chosenType = kind },
                                    enabled = state.canSelect(quickEditor != null),
                                    onSearch = { onAction(StartActivityAction.Search(it)) },
                                    onSelect = select,
                                    onOptions = options,
                                    onRetry = { onAction(StartActivityAction.Retry) },
                                )
                            }
                        }
                        if (interaction.browsePath.isNotEmpty() && state.searchQuery.isBlank() && showSearch) {
                            item {
                                Text(
                                    interaction.browsePath.joinToString(" / ") { it.name },
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                        }
                        if (state.command != LauncherCommandState.Idle) {
                            item {
                                CommandPresentation(
                                    state.command,
                                    state.oneOff?.name ?: state.sequenceOptions?.target?.name
                                        ?: (state.options as? LauncherLoad.Content)?.value?.template?.name
                                        ?: (selected as? LauncherLoad.Content)?.value?.name,
                                    liveSwitchPreviews,
                                    onAction,
                                    showRetry = state.oneOff == null,
                                )
                            }
                        }
                        if (conflictOpen || preflightOpen) return@LazyColumn
                        state.sequenceOptions?.let { draft ->
                            item { RecordList { SequenceStartForm(draft, state.command, onAction) } }
                            return@LazyColumn
                        }
                        if (state.options != LauncherLoad.Idle) {
                            item { StartOptionsPanel(state.options, state.command, onAction) }
                            return@LazyColumn
                        }
                        state.oneOff?.let { draft -> item { OneOffPanel(draft, state.command, onAction) } }
                        if (state.organizationFailure != null) item { OrganizationFailure(state.organizationFailure) }
                        if (selected == LauncherLoad.Loading || selected is LauncherLoad.Failure) {
                            item { TargetLoading(selected, onAction) }
                        }
                        quickTarget?.let { target ->
                            item {
                                QuickMainValueCard(
                                    target = target,
                                    editor = requireNotNull(quickEditor),
                                    onValueChange = interaction::editQuickValue,
                                    onCancel = cancelQuick,
                                    onComplete = { interaction.completeQuickEditor(target)?.let(onAction) },
                                    enabled = state.command == LauncherCommandState.Idle && !state.organizationInFlight,
                                )
                            }
                        }
                        if (inline && showCreation) item { create() }
                        if (state.searchQuery.isNotBlank() || editorKind != null) return@LazyColumn
                        val enabled = state.canSelect(quickEditor != null)
                        val root = interaction.browsePath.isEmpty()
                        if (root) {
                            when (state.home) {
                                LauncherLoad.Loading -> item { LauncherLoading() }
                                is LauncherLoad.Failure ->
                                    item {
                                        LauncherFailure(
                                            R.string.launcher_home_failure,
                                            onAction,
                                        )
                                    }
                                else -> Unit
                            }
                            if (order.visible.isNotEmpty()) {
                                item(key = "pinned") {
                                    TrackableSection(
                                        title = R.string.library_pinned,
                                        items = order.visible,
                                        enabled = enabled,
                                        onSelect = select,
                                        onOptions = options,
                                        order = order,
                                        onReorder = { onAction(StartActivityAction.ReorderPinned(it)) },
                                    )
                                }
                            }
                            val recent = home?.recent.orEmpty().catalogMatches(filter)
                            if (recent.isNotEmpty()) {
                                item(key = "recent") {
                                    TrackableSection(R.string.launcher_recent, recent, enabled, select, options)
                                }
                            }
                        }
                        item(key = "browse") {
                            BrowseSection(
                                state = state.browse,
                                folder = interaction.browsePath.lastOrNull()?.id,
                                order = order,
                                enabled = enabled,
                                onFolder = { folder ->
                                    interaction.openFolder(folder)
                                    onAction(StartActivityAction.Browse(folder.id))
                                },
                                onSelect = select,
                                onOptions = options,
                                onRetry = { onAction(StartActivityAction.Retry) },
                            )
                        }
                    }
                    if (!inline && showCreation) create()
                }
            }
        }
    }
}

@Composable
private fun LauncherColumn(content: @Composable ColumnScope.(Boolean) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = catalogNeedsKeyboardSpace(maxHeight)
        Column(Modifier.fillMaxSize()) { content(compact) }
    }
}

@Composable
private fun CreationFooter(
    enabled: Boolean,
    replacing: Boolean,
    newActivity: () -> Unit,
    newSequence: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = MaterialTheme.spacing
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val first = stringResource(R.string.library_new_activity)
        val second = stringResource(R.string.library_new_sequence)
        val measurer =
            androidx.compose.ui.text
                .rememberTextMeasurer()
        val half =
            with(androidx.compose.ui.platform.LocalDensity.current) {
                ((maxWidth - spacing.small) / 2 - 32.dp).roundToPx()
            }
        val style = MaterialTheme.typography.labelLarge
        val stack = !replacing && listOf(first, second).any { measurer.measure(it, style = style).size.width > half }
        FlowRow(
            Modifier.fillMaxWidth(),
            maxItemsInEachRow = if (stack) 1 else 2,
            horizontalArrangement = Arrangement.spacedBy(spacing.small),
            verticalArrangement = Arrangement.spacedBy(spacing.small),
        ) {
            LifeTracingPrimaryButton(
                onClick = newActivity,
                enabled = enabled,
                modifier = Modifier.weight(1f).testTag("launcher-create-template"),
            ) { Text(first) }
            if (!replacing) {
                LifeTracingSecondaryButton(
                    onClick = newSequence,
                    enabled = enabled,
                    modifier = Modifier.weight(1f).testTag("launcher-create-sequence"),
                ) { Text(second) }
            }
        }
    }
}

@Composable
private fun OneOffPanel(
    draft: OneOffDraft,
    command: LauncherCommandState,
    onAction: (StartActivityAction) -> Unit,
) {
    val enabled =
        command == LauncherCommandState.Idle ||
            command is LauncherCommandState.Conflict ||
            command is LauncherCommandState.Rejected
    val valid = runCatching { draft.configuration() }.isSuccess
    RecordList {
        ItemHeading(stringResource(R.string.launcher_new_one_off))
        val initialFocus = remember { FocusRequester() }
        LaunchedEffect(Unit) { initialFocus.requestFocus() }
        LifeTracingOutlinedTextField(
            value = draft.name,
            onValueChange = { onAction(StartActivityAction.EditOneOffName(it)) },
            modifier = Modifier.fillMaxWidth().focusRequester(initialFocus).testTag("launcher-one-off-name"),
            enabled = enabled,
            label = { Text(stringResource(R.string.launcher_one_off_name)) },
            isError = draft.name.isBlank(),
        )
        LifeTracingOutlinedTextField(
            value = draft.shortComment,
            onValueChange = { onAction(StartActivityAction.EditOneOffComment(it)) },
            modifier = Modifier.fillMaxWidth().testTag("launcher-one-off-comment"),
            enabled = enabled,
            label = { Text(stringResource(R.string.launcher_one_off_comment)) },
        )
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
            listOf(
                TimeTrackingMode.STOPWATCH to R.string.launcher_one_off_stopwatch,
                TimeTrackingMode.TIMER to R.string.launcher_one_off_timer,
                TimeTrackingMode.NO_LIVE_TRACKING to R.string.launcher_one_off_no_live,
            ).forEach { (mode, label) ->
                LifeTracingChoiceButton(
                    selected = draft.mode == mode,
                    onClick = { onAction(StartActivityAction.EditOneOffMode(mode)) },
                    enabled = enabled,
                ) { Text(stringResource(label)) }
            }
        }
        if (draft.mode == TimeTrackingMode.TIMER) {
            LifeTracingOutlinedTextField(
                value = draft.timerMinutes,
                onValueChange = { onAction(StartActivityAction.EditOneOffTimerMinutes(it)) },
                modifier = Modifier.fillMaxWidth().testTag("launcher-one-off-timer"),
                enabled = enabled,
                label = { Text(stringResource(R.string.launcher_one_off_timer_minutes)) },
                isError = !valid && draft.name.isNotBlank(),
            )
        }
        if (!valid) LauncherStatus(stringResource(R.string.launcher_one_off_invalid))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
            LifeTracingSecondaryButton(
                onClick = { onAction(StartActivityAction.CloseOneOff) },
                enabled = enabled,
            ) { Text(stringResource(R.string.launcher_cancel)) }
            LifeTracingPrimaryButton(
                onClick = {
                    onAction(
                        if (command == LauncherCommandState.Idle) {
                            StartActivityAction.ExecuteOneOff
                        } else {
                            StartActivityAction.RetryLaunch
                        },
                    )
                },
                enabled = enabled && valid,
                modifier = Modifier.testTag("launcher-one-off-execute"),
            ) {
                Text(
                    stringResource(
                        if (draft.mode == TimeTrackingMode.NO_LIVE_TRACKING) {
                            R.string.launcher_complete
                        } else {
                            R.string.launcher_one_off_start
                        },
                    ),
                )
            }
        }
    }
}

@Composable
internal fun LauncherStatus(message: String) {
    Text(message, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
}

@Composable
private fun LauncherLoading() = RecordList { LauncherStatus(stringResource(R.string.launcher_loading)) }

@Composable
private fun LauncherFailure(
    message: Int,
    onAction: (StartActivityAction) -> Unit,
) = RecordList(style = RecordStyle.ERROR) {
    LauncherStatus(stringResource(message))
    LifeTracingPrimaryButton(onClick = { onAction(StartActivityAction.Retry) }) {
        Text(stringResource(R.string.launcher_retry))
    }
}

@Composable
private fun OrganizationFailure(failure: String?) {
    if (failure != null) {
        RecordList(style = RecordStyle.ERROR) {
            LauncherStatus(stringResource(R.string.launcher_pinned_failure))
        }
    }
}

@Composable
private fun TargetLoading(
    selected: LauncherLoad<LibraryLaunchTarget>,
    onAction: (StartActivityAction) -> Unit,
) {
    when (selected) {
        LauncherLoad.Loading -> RecordList { LauncherStatus(stringResource(R.string.launcher_target_loading)) }
        is LauncherLoad.Failure ->
            RecordList(style = RecordStyle.ERROR) {
                LauncherStatus(stringResource(R.string.launcher_target_failure))
                LifeTracingSecondaryButton(onClick = { onAction(StartActivityAction.Retry) }) {
                    Text(stringResource(R.string.launcher_retry))
                }
            }
        is LauncherLoad.Content,
        LauncherLoad.Idle,
        -> Unit
    }
}

@Composable
private fun CommandPresentation(
    command: LauncherCommandState,
    selectedTargetName: String?,
    liveSwitchPreviews: kotlinx.coroutines.flow.Flow<LiveSwitchPreview?>,
    onAction: (StartActivityAction) -> Unit,
    showRetry: Boolean,
) {
    when (command) {
        LauncherCommandState.Idle -> Unit
        is LauncherCommandState.Checking -> RecordList { LauncherStatus(stringResource(R.string.launcher_checking)) }
        is LauncherCommandState.Committing ->
            RecordList {
                LauncherStatus(
                    stringResource(R.string.launcher_committing),
                )
            }
        is LauncherCommandState.Preflight ->
            PreflightCard(command, selectedTargetName) {
                onAction(StartActivityAction.CancelPreflight)
            }
        is LauncherCommandState.Conflict ->
            LiveSwitchCard(liveSwitchPreviews, selectedTargetName) {
                onAction(StartActivityAction.ConfirmSwitch(it))
            }
        is LauncherCommandState.Rejected ->
            RecordList(style = RecordStyle.ERROR) {
                LauncherStatus(stringResource(R.string.launcher_rejected))
                if (showRetry) {
                    LifeTracingSecondaryButton(onClick = { onAction(StartActivityAction.RetryLaunch) }) {
                        Text(stringResource(R.string.launcher_retry))
                    }
                }
            }
        is LauncherCommandState.Committed ->
            RecordList {
                LauncherStatus(
                    stringResource(R.string.launcher_committed),
                )
            }
        is LauncherCommandState.CommittedCoordinationFailure ->
            RecordList {
                LauncherStatus(stringResource(R.string.launcher_committed_coordination))
            }
    }
}

@Composable
private fun TrackableSection(
    title: Int,
    items: List<LibraryTrackable>,
    enabled: Boolean,
    onSelect: (LibraryTemplateId) -> Unit,
    onOptions: (LibraryTemplateId) -> Unit,
    order: PinnedOrder? = null,
    onReorder: ((List<LibraryTemplateId>) -> Unit)? = null,
    location: String? = null,
) {
    val section = if (order != null) Modifier.testTag("launcher-pinned") else Modifier
    CatalogItemsSection(title, items, section, location) { item, context ->
        LauncherItem(item, context.placement, enabled, onSelect, onOptions, order, onReorder)
    }
}

@Composable
private fun SearchSection(
    query: String,
    state: LauncherLoad<List<LibraryTrackable>>,
    enabled: Boolean,
    onSearch: (String) -> Unit,
    onSelect: (LibraryTemplateId) -> Unit,
    onOptions: (LibraryTemplateId) -> Unit,
    onRetry: () -> Unit,
    filter: LibraryKindFilter,
    onFilter: ((LibraryKindFilter) -> Unit)?,
    searchModifier: Modifier,
) {
    Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
        CatalogSearchField(query, onSearch, modifier = searchModifier, enabled = enabled)
        if (onFilter != null) CatalogKindSelector(filter, enabled = enabled, onSelect = onFilter)
        when (state) {
            LauncherLoad.Idle -> Unit
            LauncherLoad.Loading -> LauncherStatus(stringResource(R.string.launcher_search_loading))
            is LauncherLoad.Failure -> LauncherFailure(R.string.launcher_search_failure) { onRetry() }
            is LauncherLoad.Content -> {
                val results = state.value.catalogMatches(filter)
                if (results.isEmpty()) {
                    LauncherStatus(stringResource(R.string.launcher_search_empty))
                } else {
                    TrackableSection(R.string.library_search_results, results, enabled, onSelect, onOptions)
                }
            }
        }
    }
}

@Composable
private fun BrowseSection(
    state: LauncherLoad<LibraryContents>,
    folder: FolderId?,
    order: PinnedOrder,
    enabled: Boolean,
    onFolder: (Folder) -> Unit,
    onSelect: (LibraryTemplateId) -> Unit,
    onOptions: (LibraryTemplateId) -> Unit,
    onRetry: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
        when (state) {
            LauncherLoad.Idle -> Unit
            LauncherLoad.Loading -> LauncherStatus(stringResource(R.string.launcher_browse_loading))
            is LauncherLoad.Failure -> LauncherFailure(R.string.launcher_browse_failure) { onRetry() }
            is LauncherLoad.Content -> {
                val contents = state.value
                val items = contents.catalogItems(folder, order)
                if (folder != null && contents.folders.isEmpty() && items.isEmpty()) {
                    LauncherStatus(stringResource(R.string.launcher_browse_empty))
                }
                if (contents.folders.isNotEmpty()) {
                    CatalogSection(R.string.library_folders, location = folder?.value) {
                        contents.folders.forEach { child ->
                            key(child.id) {
                                LifeTracingTextButton(
                                    onClick = { onFolder(child) },
                                    enabled = enabled,
                                ) { Text(child.name) }
                            }
                        }
                    }
                }
                if (items.isNotEmpty()) {
                    TrackableSection(
                        if (folder == null) R.string.library_all else R.string.catalog_contents,
                        items,
                        enabled,
                        onSelect,
                        onOptions,
                        location = folder?.value,
                    )
                }
            }
        }
    }
}

@Composable
private fun LauncherItem(
    item: LibraryTrackable,
    placement: String,
    enabled: Boolean,
    onSelect: (LibraryTemplateId) -> Unit,
    onOptions: (LibraryTemplateId) -> Unit,
    order: PinnedOrder?,
    onReorder: ((List<LibraryTemplateId>) -> Unit)?,
) {
    val targetContext = Modifier.semantics { stateDescription = placement }
    val actions = item.catalogActions(LocalReplacingActivity.current)
    val selectLabel = stringResource(R.string.launcher_select_template, item.name)
    val select = { onSelect(item.id) }
    val options = item.startOptionsLabel()
    val changePin = LocalCatalogPin.current
    var menuOpen by remember(item.id) { mutableStateOf(false) }
    val menuLabel = stringResource(R.string.library_organize_template, item.name)
    val playLabel =
        when (actions.primary) {
            CatalogPrimary.REPLACE -> selectLabel
            CatalogPrimary.MARK -> stringResource(R.string.quick_mark_named, item.name)
            else -> stringResource(R.string.creation_start_named, item.name)
        }
    androidx.compose.foundation.layout.Box {
        CatalogRow(
            item,
            actions,
            controls =
                CatalogControls(
                    open = CatalogTap(selectLabel, select, targetContext),
                    play = CatalogTap(playLabel, select, targetContext),
                    options =
                        CatalogTap(
                            options,
                            { onOptions(item.id) },
                            targetContext.testTag("launcher-options-" + item.id.value),
                        ),
                    organize =
                        if (changePin != null || onReorder != null) {
                            CatalogTap(
                                menuLabel,
                                { menuOpen = true },
                            )
                        } else {
                            null
                        },
                ),
            enabled = enabled,
        )
        if (menuOpen && enabled && actions.canOrganize) {
            CatalogOrganizationDialog(item.name, { menuOpen = false }) {
                FlowRow {
                    CatalogOrderActions(order, item.id, item.name) { label, description, ids ->
                        LifeTracingTextButton(
                            modifier = Modifier.semantics { contentDescription = description },
                            enabled = ids != null && onReorder != null,
                            onClick = {
                                menuOpen = false
                                if (ids != null) onReorder?.invoke(ids)
                            },
                        ) { Text(label, Modifier.describedByParent()) }
                    }
                }
                if (changePin != null) {
                    val pin = item.pinnedRank == null && order == null
                    LifeTracingTextButton(onClick = {
                        menuOpen = false
                        changePin(item.id, pin)
                    }) { Text(stringResource(if (pin) R.string.library_pin else R.string.library_unpin)) }
                }
            }
        }
    }
}

@Composable
private fun QuickMainValueCard(
    target: LibraryLaunchTarget.Activity,
    editor: QuickMainValueEditorState,
    onValueChange: (String) -> Unit,
    onCancel: () -> Unit,
    onComplete: () -> Unit,
    enabled: Boolean,
) {
    val mainValue = requireNotNull(target.mainValue)
    val parsed = parseLauncherNumber(editor.text, mainValue.displayPrecision)
    val valid = !editor.changed || editor.text.isBlank() || parsed != null
    RecordList(style = RecordStyle.INFO) {
        SectionHeading(target.name)
        val initialFocus = remember { FocusRequester() }
        LaunchedEffect(Unit) { initialFocus.requestFocus() }
        val valueState =
            stringResource(
                when {
                    !editor.changed -> R.string.launcher_value_default
                    editor.text.isBlank() -> R.string.launcher_value_missing
                    !valid -> R.string.launcher_invalid_number
                    else -> R.string.launcher_value_edited
                },
            )
        LifeTracingOutlinedTextField(
            value = editor.text,
            onValueChange = onValueChange,
            modifier =
                Modifier.widthIn(max = 360.dp).focusRequester(initialFocus).semantics {
                    stateDescription =
                        valueState
                },
            label = { Text(mainValue.label()) },
            enabled = enabled,
            isError = !valid,
            supportingText = { Text(valueState) },
            singleLine = true,
            keyboardOptions = fieldKeyboard(true),
            trailingIcon = clearValueIcon(editor.text.isNotEmpty(), mainValue.label(), enabled) { onValueChange("") },
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
            LifeTracingSecondaryButton(
                onClick = onCancel,
                enabled = enabled,
            ) { Text(stringResource(R.string.launcher_cancel)) }
            LifeTracingPrimaryButton(
                enabled = enabled && valid,
                onClick = onComplete,
            ) { Text(stringResource(R.string.launcher_complete)) }
        }
    }
}

private fun ActivityLaunchMainValue.label(): String = listOfNotNull(name, unit).joinToString(" ")

internal fun quickMainValueOverride(
    mainValue: ActivityLaunchMainValue,
    text: String,
    changed: Boolean,
): QuickMainValueOverride? {
    if (!changed) return null
    val value =
        if (text.isBlank()) {
            QuickMainValue.Missing
        } else {
            QuickMainValue.Number(
                requireNotNull(parseLauncherNumber(text, mainValue.displayPrecision)),
            )
        }
    return QuickMainValueOverride(mainValue.fieldId, value)
}

@Composable
private fun StartOptionsPanel(
    options: LauncherLoad<StartOptionsDraft>,
    command: LauncherCommandState,
    onAction: (StartActivityAction) -> Unit,
) {
    RecordList {
        when (options) {
            LauncherLoad.Idle -> Unit
            LauncherLoad.Loading -> LauncherStatus(stringResource(R.string.launcher_target_loading))
            is LauncherLoad.Failure -> {
                LauncherStatus(stringResource(R.string.manual_history_template_unavailable))
                LifeTracingSecondaryButton(
                    onClick = { onAction(StartActivityAction.CloseOptions) },
                    enabled = command == LauncherCommandState.Idle,
                ) {
                    Text(stringResource(R.string.launcher_cancel))
                }
            }
            is LauncherLoad.Content -> StartOptionsForm(options.value, command, onAction)
        }
    }
}

@Composable
private fun SequenceStartForm(
    draft: CatalogSequenceStart,
    command: LauncherCommandState,
    onAction: (StartActivityAction) -> Unit,
) {
    val stale = draft.issue == StartOptionsIssue.STALE_TEMPLATE
    val enabled = command == LauncherCommandState.Idle && !stale
    ItemHeading(draft.target.name)
    SequenceStartInputs(
        draft,
        enabled,
        { onAction(StartActivityAction.EditOptionStart(it)) },
        { onAction(StartActivityAction.EditElapsed(it)) },
        { onAction(StartActivityAction.ChooseOptionStartOffset(it)) },
    )
    OptionsActions(command, stale, R.string.launcher_one_off_start, onAction)
}

@Composable
private fun OptionsActions(
    command: LauncherCommandState,
    stale: Boolean,
    confirmLabel: Int,
    onAction: (StartActivityAction) -> Unit,
) {
    val enabled = command == LauncherCommandState.Idle
    FlowRow(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
        LifeTracingSecondaryButton(
            onClick = { onAction(StartActivityAction.CloseOptions) },
            enabled = enabled,
        ) { Text(stringResource(R.string.launcher_cancel)) }
        if (stale) {
            LifeTracingSecondaryButton(
                onClick = { onAction(StartActivityAction.ReviewOptionsTemplate) },
                enabled = enabled,
            ) { Text(stringResource(R.string.manual_history_review_current)) }
        } else {
            LifeTracingPrimaryButton(
                onClick = { onAction(StartActivityAction.SaveOptions) },
                enabled = enabled,
                modifier = Modifier.testTag("launcher-options-save"),
            ) { Text(stringResource(confirmLabel)) }
        }
    }
}

@Composable
internal fun SequenceStartInputs(
    draft: SequenceStartDraft<*>,
    enabled: Boolean,
    onStart: (String) -> Unit,
    onElapsed: (String) -> Unit,
    onOffset: (java.time.ZoneOffset) -> Unit,
) {
    TimeEntryZone(draft.zone)
    val initialFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { initialFocus.requestFocus() }
    TemporalInput(
        value = draft.startedText,
        onValueChange = onStart,
        modifier = Modifier.focusRequester(initialFocus).testTag("launcher-options-start"),
        enabled = enabled,
        zone = draft.zone,
        label = { Text(stringResource(R.string.manual_history_started)) },
    )
    StartOptionsOffsets(R.string.manual_history_started, draft.offsets, draft.startedOffset, enabled, onOffset)
    LifeTracingOutlinedTextField(
        value = draft.elapsed.orEmpty(),
        onValueChange = onElapsed,
        enabled = enabled,
        label = { Text(stringResource(R.string.sequence_elapsed)) },
        supportingText = { Text(stringResource(R.string.sequence_elapsed_format)) },
        modifier = Modifier.fillMaxWidth().testTag("launcher-elapsed"),
        singleLine = true,
    )
    draft.issue?.let { LauncherStatus(stringResource(it.resource())) }
}

@Composable
private fun StartOptionsForm(
    draft: StartOptionsDraft,
    command: LauncherCommandState,
    onAction: (StartActivityAction) -> Unit,
) {
    val enabled = command == LauncherCommandState.Idle
    ItemHeading(draft.template.name)
    TimeEntryZone(draft.zoneId)
    val initialFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { initialFocus.requestFocus() }
    if (draft.template.timeTrackingMode != TimeTrackingMode.NO_LIVE_TRACKING) {
        TemporalInput(
            value = draft.startedText,
            zone = draft.zoneId,
            onValueChange = { onAction(StartActivityAction.EditOptionStart(it)) },
            modifier = Modifier.fillMaxWidth().focusRequester(initialFocus).testTag("launcher-options-start"),
            enabled = enabled,
            label = { Text(stringResource(R.string.manual_history_started)) },
        )
        StartOptionsOffsets(R.string.manual_history_started, draft.startedOffsets, draft.startedOffset, enabled) {
            onAction(StartActivityAction.ChooseOptionStartOffset(it))
        }
    }
    TemporalInput(
        value = draft.completedText,
        zone = draft.zoneId,
        onValueChange = { onAction(StartActivityAction.EditOptionEnd(it)) },
        modifier =
            Modifier
                .fillMaxWidth()
                .then(
                    if (draft.template.timeTrackingMode ==
                        TimeTrackingMode.NO_LIVE_TRACKING
                    ) {
                        Modifier.focusRequester(initialFocus)
                    } else {
                        Modifier
                    },
                ).testTag("launcher-options-end"),
        enabled = enabled,
        label = {
            Text(
                stringResource(
                    if (draft.template.timeTrackingMode ==
                        TimeTrackingMode.NO_LIVE_TRACKING
                    ) {
                        R.string.manual_history_completed
                    } else {
                        R.string.launcher_optional_end
                    },
                ),
            )
        },
        optional = draft.template.timeTrackingMode != TimeTrackingMode.NO_LIVE_TRACKING,
    )
    StartOptionsOffsets(R.string.manual_history_completed, draft.completedOffsets, draft.completedOffset, enabled) {
        onAction(StartActivityAction.ChooseOptionEndOffset(it))
    }
    LifeTracingOutlinedTextField(
        value = draft.comment,
        onValueChange = { onAction(StartActivityAction.EditOptionComment(it)) },
        label = { Text(stringResource(R.string.live_comment)) },
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
    )
    draft.template.fields.filter { it.deletedAt == null }.forEach { field ->
        key(field.id) { StartOptionsField(field, draft, enabled, onAction) }
    }
    draft.issue?.let { issue ->
        LauncherStatus(stringResource(issue.resource()))
    }
    if (draft.overlap != null) {
        LauncherStatus(stringResource(R.string.manual_history_overlap))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
            LifeTracingSecondaryButton(
                onClick = { onAction(StartActivityAction.CancelOptionsOverlap) },
                enabled = enabled,
            ) {
                Text(stringResource(R.string.launcher_cancel_overlap))
            }
            LifeTracingPrimaryButton(
                onClick = { onAction(StartActivityAction.ConfirmOptionsOverlap) },
                enabled = enabled,
            ) {
                Text(stringResource(R.string.manual_history_proceed))
            }
        }
    } else {
        val start =
            draft.completedText.isBlank() && draft.template.timeTrackingMode != TimeTrackingMode.NO_LIVE_TRACKING
        val label = if (start) R.string.launcher_one_off_start else R.string.activity_editor_done
        OptionsActions(command, draft.stale, label, onAction)
    }
}

@Composable
private fun StartOptionsOffsets(
    timestampLabel: Int,
    offsets: List<java.time.ZoneOffset>,
    selected: java.time.ZoneOffset?,
    enabled: Boolean,
    choose: (java.time.ZoneOffset) -> Unit,
) {
    OffsetChoices(stringResource(timestampLabel), offsets, selected, enabled) { _, offset, _ ->
        OffsetTarget(Modifier) { choose(offset) }
    }
}

@Composable
private fun StartOptionsField(
    field: ActivityTemplateField,
    state: StartOptionsDraft,
    enabled: Boolean,
    onAction: (StartActivityAction) -> Unit,
) {
    val draft = state.values.getValue(field.id)
    val invalidNumber =
        field.type == CustomFieldType.NUMBER &&
            !draft.missing &&
            draft.proposedNumber(field.displayPrecision) == null
    val actions =
        EntryFieldActions<CategoryOptionId>(
            enabled,
            input = { text ->
                onAction(
                    if (field.type == CustomFieldType.NUMBER) {
                        StartActivityAction.EditOptionNumber(field.id, text)
                    } else {
                        StartActivityAction.EditOptionText(field.id, text)
                    },
                )
                true
            },
            choose = { onAction(StartActivityAction.ChooseOptionCategory(field.id, it)) },
            toggleMissing = { onAction(StartActivityAction.SetOptionMissing(field.id, !draft.missing)) },
        )
    TemplateEntryField(field, draft, actions, R.string.manual_history_invalid_number.takeIf { invalidNumber })
}

@Suppress("CyclomaticComplexMethod")
private fun StartOptionsIssue.resource(): Int =
    when (this) {
        StartOptionsIssue.INVALID_ELAPSED -> R.string.sequence_elapsed_invalid
        StartOptionsIssue.INVALID_START, StartOptionsIssue.INVALID_END -> R.string.manual_history_invalid_datetime
        StartOptionsIssue.NONEXISTENT_START,
        StartOptionsIssue.NONEXISTENT_END,
        -> R.string.manual_history_nonexistent_time
        StartOptionsIssue.AMBIGUOUS_START, StartOptionsIssue.AMBIGUOUS_END -> R.string.manual_history_ambiguous_time
        StartOptionsIssue.FUTURE_START -> R.string.launcher_options_future_start
        StartOptionsIssue.FUTURE_END -> R.string.manual_history_future_completion
        StartOptionsIssue.REVERSED_INTERVAL -> R.string.manual_history_reversed_interval
        StartOptionsIssue.INVALID_NUMBER -> R.string.manual_history_invalid_number
        StartOptionsIssue.INVALID_CATEGORY -> R.string.manual_history_invalid_category
        StartOptionsIssue.EXPIRED_FINISH -> R.string.launcher_options_expired_finish
        StartOptionsIssue.STALE_TEMPLATE -> R.string.manual_history_template_stale
        StartOptionsIssue.ZONE_CHANGED -> R.string.launcher_options_zone_changed
        StartOptionsIssue.READ_FAILURE -> R.string.manual_history_template_failure
        StartOptionsIssue.SAVE_FAILURE -> R.string.manual_history_save_failure
    }
