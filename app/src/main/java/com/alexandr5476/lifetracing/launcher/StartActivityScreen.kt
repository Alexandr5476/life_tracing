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

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActivityLaunchMainValue
import com.alexandr5476.lifetracing.domain.ActivityTemplateField
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.Folder
import com.alexandr5476.lifetracing.domain.LibraryLaunchTarget
import com.alexandr5476.lifetracing.domain.LibraryTemplateId
import com.alexandr5476.lifetracing.domain.LibraryTrackable
import com.alexandr5476.lifetracing.domain.LibraryTrackableKind
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.editor.ActivityTemplateEditorRoute
import com.alexandr5476.lifetracing.editor.LocalLauncherCreation
import com.alexandr5476.lifetracing.editor.SequenceTemplateEditorRoute
import com.alexandr5476.lifetracing.history.proposedNumber
import com.alexandr5476.lifetracing.ui.components.CatalogSearchField
import com.alexandr5476.lifetracing.ui.components.CategoryCheckbox
import com.alexandr5476.lifetracing.ui.components.LifeTracingAccessibleTargets
import com.alexandr5476.lifetracing.ui.components.LifeTracingLinearProgressIndicator
import com.alexandr5476.lifetracing.ui.components.LifeTracingOutlinedTextField
import com.alexandr5476.lifetracing.ui.components.LifeTracingPrimaryButton
import com.alexandr5476.lifetracing.ui.components.LifeTracingSecondaryButton
import com.alexandr5476.lifetracing.ui.components.PendingScreenRead
import com.alexandr5476.lifetracing.ui.components.TemporalInput
import com.alexandr5476.lifetracing.ui.components.asCheckboxOptions
import com.alexandr5476.lifetracing.ui.theme.spacing
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.Instant

private val LocalCatalogPin =
    androidx.compose.runtime
        .staticCompositionLocalOf<((LibraryTemplateId, Boolean) -> Unit)?> {
            null
        }
private val LocalReplacingActivity = androidx.compose.runtime.staticCompositionLocalOf { false }

private fun <T> LauncherLoad<T>.mapLoaded(change: (T) -> T): LauncherLoad<T> =
    if (this is LauncherLoad.Content) LauncherLoad.Content(change(value)) else this

private fun StartActivityState.activitiesOnly() =
    copy(
        home =
            home.mapLoaded {
                it.copy(
                    recent = it.recent.filter { item -> item.id is LibraryTemplateId.Activity },
                    pinned = it.pinned.filter { item -> item.id is LibraryTemplateId.Activity },
                )
            },
        search = search.mapLoaded { it.filter { item -> item.id is LibraryTemplateId.Activity } },
        browse = browse.mapLoaded { it.copy(sequences = emptyList()) },
    )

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
    val state by controller.state.collectAsState()
    PendingScreenRead(
        state.home == LauncherLoad.Loading ||
            state.browse == LauncherLoad.Loading ||
            state.search == LauncherLoad.Loading ||
            state.options == LauncherLoad.Loading ||
            state.selected == LauncherLoad.Loading ||
            state.command is LauncherCommandState.Checking ||
            state.command is LauncherCommandState.Committing ||
            state.command is LauncherCommandState.Committed,
    )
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
    androidx.compose.runtime.CompositionLocalProvider(
        LocalReplacingActivity provides replacing,
        LocalCatalogPin provides if (isRouteVisible && !replacing) controller::changeItemPin else null,
    ) {
        StartActivityScreen(
            if (replacing) state.activitiesOnly() else state,
            controller::dispatch,
            session.interaction,
            onCreateTemplate = onCreateTemplate,
            onCreateSequence = onCreateSequence,
            optionsFromLibrary = session.optionsFromLibrary,
            liveSwitchPreviews = controller.liveSwitchPreviews,
            onRouteBack = exitRoute,
            isRouteVisible = isRouteVisible,
        )
    }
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
    optionsFromLibrary: Boolean = false,
    liveSwitchPreviews: kotlinx.coroutines.flow.Flow<LiveSwitchPreview?> = emptyLiveSwitchPreviews,
    onCreateTemplate: () -> Unit = {},
    onCreateSequence: () -> Unit = {},
    onRouteBack: () -> Unit = {},
) {
    val replacementMode = LocalReplacingActivity.current
    val selected = state.selected
    val quickEditor = interaction.quickEditor
    val quickTarget =
        ((selected as? LauncherLoad.Content)?.value as? LibraryLaunchTarget.Activity)
            ?.takeIf { it.id == quickEditor?.targetId && it.mainValue?.fieldId == quickEditor.fieldId }
    val options: (LibraryTemplateId) -> Unit = { id ->
        if (id is LibraryTemplateId.Activity) onAction(StartActivityAction.OpenOptions(id.id))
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
    val navigateBack = {
        when {
            state.command is LauncherCommandState.Committing ||
                state.command is LauncherCommandState.Committed ||
                state.command is LauncherCommandState.CommittedCoordinationFailure -> onRouteBack()
            state.oneOff != null -> onAction(StartActivityAction.CloseOneOff)
            state.options != LauncherLoad.Idle ->
                if (optionsFromLibrary) {
                    onRouteBack()
                } else {
                    onAction(
                        StartActivityAction.CloseOptions,
                    )
                }
            state.command != LauncherCommandState.Idle -> onRouteBack()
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
            state.options != LauncherLoad.Idle -> "options"
            else -> null
        }
    val backFocus = remember { FocusRequester() }
    var searchHasFocus by remember { mutableStateOf(false) }
    val keyboardNavigation =
        androidx.compose.ui.platform.LocalInputModeManager.current.inputMode ==
            androidx.compose.ui.input.InputMode.Keyboard
    LaunchedEffect(interaction, isRouteVisible, keyboardNavigation) {
        if (isRouteVisible && !searchHasFocus && editorKind == null && state.command == LauncherCommandState.Idle) {
            listState.scrollToItem(0)
            if (keyboardNavigation) backFocus.requestFocus()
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
            if (isRouteVisible && editorKind == null && keyboardNavigation) backFocus.requestFocus()
        }
        editorWasOpen = editorKind != null
        preflightWasOpen = preflightOpen
    }
    LifeTracingAccessibleTargets {
        Surface(color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize()) {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth().semantics { isTraversalGroup = true },
                    state = listState,
                    verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
                    contentPadding =
                        androidx.compose.foundation.layout
                            .PaddingValues(MaterialTheme.spacing.xLarge),
                ) {
                    val showSearch = editorKind == null && !conflictOpen && !preflightOpen
                    if (showSearch) {
                        item {
                            SearchSection(
                                query = state.searchQuery,
                                state = state.search,
                                searchModifier = Modifier.onFocusChanged { searchHasFocus = it.hasFocus },
                                backModifier = Modifier.testTag("launcher-heading").focusRequester(backFocus),
                                onBack = navigateBack,
                                backEnabled = isRouteVisible,
                                enabled = state.canSelect(quickEditor != null),
                                onSearch = { onAction(StartActivityAction.Search(it)) },
                                onSelect = select,
                                onOptions = options,
                                onRetry = { onAction(StartActivityAction.Retry) },
                            )
                        }
                    }
                    if (!showSearch &&
                        (interaction.browsePath.isNotEmpty() || state.command != LauncherCommandState.Idle)
                    ) {
                        item {
                            TextButton(onClick = navigateBack, enabled = isRouteVisible) {
                                Text(stringResource(R.string.launcher_browse_back))
                            }
                        }
                    }
                    if (interaction.browsePath.isNotEmpty()) {
                        item {
                            Text(
                                interaction.browsePath.joinToString(" / ") { it.name },
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                    item {
                        CommandPresentation(
                            state.command,
                            state.oneOff?.name ?: (state.options as? LauncherLoad.Content)?.value?.template?.name
                                ?: (selected as? LauncherLoad.Content)?.value?.name,
                            liveSwitchPreviews,
                            onAction,
                            showRetry = state.oneOff == null,
                        )
                    }
                    if (conflictOpen || preflightOpen) return@LazyColumn
                    if (state.options !=
                        LauncherLoad.Idle
                    ) {
                        item { StartOptionsPanel(state.options, state.command, onAction) }
                        return@LazyColumn
                    }
                    state.oneOff?.let { draft -> item { OneOffPanel(draft, state.command, onAction) } }
                    item { OrganizationFailure(state.organizationFailure) }
                    item { TargetLoading(selected, onAction) }
                    quickTarget?.let { target ->
                        item {
                            QuickMainValueCard(
                                target = target,
                                editor = requireNotNull(quickEditor),
                                onValueChange = interaction::editQuickValue,
                                onCancel = interaction::cancelQuickEditor,
                                onComplete = { interaction.completeQuickEditor(target)?.let(onAction) },
                                enabled = state.command == LauncherCommandState.Idle && !state.organizationInFlight,
                            )
                        }
                    }
                    if (state.searchQuery.isNotBlank() || editorKind != null) return@LazyColumn
                    when (val home = state.home) {
                        LauncherLoad.Loading -> item { LauncherLoading() }
                        is LauncherLoad.Failure -> item { LauncherFailure(R.string.launcher_home_failure, onAction) }
                        is LauncherLoad.Content -> {
                            if (home.value.recent.isNotEmpty()) {
                                item {
                                    TrackableSection(
                                        title = R.string.launcher_recent,
                                        items = home.value.recent,
                                        enabled = state.canSelect(quickEditor != null),
                                        onSelect = select,
                                        onOptions = options,
                                    )
                                }
                            }
                            if (home.value.pinned.isNotEmpty()) {
                                item {
                                    PinnedSection(
                                        canonical = home.value.pinned,
                                        organizationInFlight = state.organizationInFlight,
                                        organizationFailure = state.organizationFailure,
                                        enabled = state.canSelect(quickEditor != null),
                                        onSelect = select,
                                        onOptions = options,
                                        onReorder = { onAction(StartActivityAction.ReorderPinned(it)) },
                                    )
                                }
                            }
                        }
                        LauncherLoad.Idle -> Unit
                    }
                    val hasCatalog = (state.home as? LauncherLoad.Content)?.value?.hasBrowseableContents == true
                    if (!hasCatalog && state.browse == LauncherLoad.Idle) return@LazyColumn
                    item {
                        BrowseSection(
                            state = state.browse,
                            breadcrumbs = interaction.browsePath,
                            enabled = state.canSelect(quickEditor != null),
                            onBrowse = { folder ->
                                if (folder == null) interaction.openRoot()
                                onAction(StartActivityAction.Browse(folder))
                            },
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
                if (editorKind == null && state.command == LauncherCommandState.Idle) {
                    CreationFooter(
                        enabled = isRouteVisible && state.canSelect(quickEditor != null),
                        replacing = replacementMode,
                        newActivity = onCreateTemplate,
                        newSequence = onCreateSequence,
                    )
                }
            }
        }
    }
}

@Composable
private fun CreationFooter(
    enabled: Boolean,
    replacing: Boolean,
    newActivity: () -> Unit,
    newSequence: () -> Unit,
) {
    val spacing = MaterialTheme.spacing
    androidx.compose.foundation.layout.BoxWithConstraints(
        Modifier.fillMaxWidth().padding(horizontal = spacing.xLarge, vertical = spacing.small),
    ) {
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

private fun StartActivityState.canSelect(quickEditorOpen: Boolean): Boolean =
    !organizationInFlight &&
        !quickEditorOpen &&
        options == LauncherLoad.Idle &&
        oneOff == null &&
        selected !is LauncherLoad.Loading &&
        command == LauncherCommandState.Idle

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
    LauncherCard {
        Text(
            stringResource(R.string.launcher_new_one_off),
            modifier =
                Modifier.semantics {
                    heading()
                },
            style = MaterialTheme.typography.titleLarge,
        )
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
        Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
            listOf(
                TimeTrackingMode.STOPWATCH to R.string.launcher_one_off_stopwatch,
                TimeTrackingMode.TIMER to R.string.launcher_one_off_timer,
                TimeTrackingMode.NO_LIVE_TRACKING to R.string.launcher_one_off_no_live,
            ).forEach { (mode, label) ->
                LifeTracingSecondaryButton(
                    onClick = { onAction(StartActivityAction.EditOneOffMode(mode)) },
                    modifier = Modifier.semantics { selected = draft.mode == mode },
                    enabled = enabled,
                ) {
                    Text(stringResource(label) + if (draft.mode == mode) " \u2713" else "")
                }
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
private fun LauncherLoading() = LauncherCard { LauncherStatus(stringResource(R.string.launcher_loading)) }

@Composable
private fun LauncherFailure(
    message: Int,
    onAction: (StartActivityAction) -> Unit,
) = LauncherCard(container = MaterialTheme.colorScheme.errorContainer) {
    LauncherStatus(stringResource(message))
    LifeTracingPrimaryButton(onClick = { onAction(StartActivityAction.Retry) }) {
        Text(stringResource(R.string.launcher_retry))
    }
}

@Composable
private fun OrganizationFailure(failure: String?) {
    if (failure != null) {
        LauncherCard(container = MaterialTheme.colorScheme.errorContainer) {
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
        LauncherLoad.Loading -> LauncherCard { LauncherStatus(stringResource(R.string.launcher_target_loading)) }
        is LauncherLoad.Failure ->
            LauncherCard(container = MaterialTheme.colorScheme.errorContainer) {
                LauncherStatus(stringResource(R.string.launcher_target_failure))
                LifeTracingSecondaryButton(onClick = { onAction(StartActivityAction.Retry) }) {
                    Text(stringResource(R.string.launcher_retry))
                }
            }
        is LauncherLoad.Content ->
            LauncherCard {
                val kind =
                    stringResource(
                        if (selected.value is LibraryLaunchTarget.Activity) {
                            R.string.launcher_activity
                        } else {
                            R.string.launcher_sequence
                        },
                    )
                Text(stringResource(R.string.launcher_target_ready, kind, selected.value.name))
            }
        LauncherLoad.Idle -> Unit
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
        is LauncherCommandState.Checking -> LauncherCard { LauncherStatus(stringResource(R.string.launcher_checking)) }
        is LauncherCommandState.Committing ->
            LauncherCard {
                LauncherStatus(
                    stringResource(R.string.launcher_committing),
                )
            }
        is LauncherCommandState.Preflight -> PreflightCard(command, selectedTargetName, onAction)
        is LauncherCommandState.Conflict ->
            LiveSwitchCard(liveSwitchPreviews, selectedTargetName) {
                onAction(StartActivityAction.ConfirmSwitch(it))
            }
        is LauncherCommandState.Rejected ->
            LauncherCard(container = MaterialTheme.colorScheme.errorContainer) {
                LauncherStatus(stringResource(R.string.launcher_rejected))
                if (showRetry) {
                    LifeTracingSecondaryButton(onClick = { onAction(StartActivityAction.RetryLaunch) }) {
                        Text(stringResource(R.string.launcher_retry))
                    }
                }
            }
        is LauncherCommandState.Committed ->
            LauncherCard {
                LauncherStatus(
                    stringResource(R.string.launcher_committed),
                )
            }
        is LauncherCommandState.CommittedCoordinationFailure ->
            LauncherCard {
                LauncherStatus(stringResource(R.string.launcher_committed_coordination))
            }
    }
}

@Composable
private fun PreflightCard(
    preflight: LauncherCommandState.Preflight,
    targetName: String?,
    onAction: (StartActivityAction) -> Unit,
) {
    var elapsedNow by remember(preflight.attemptId) { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    val elapsedAtStart = remember(preflight.attemptId) { elapsedNow }
    val wallAtStart = remember(preflight.attemptId) { Instant.now() }
    LaunchedEffect(preflight.attemptId) {
        while (true) {
            delay(250)
            elapsedNow = SystemClock.elapsedRealtime()
        }
    }
    LauncherCard(container = MaterialTheme.colorScheme.primaryContainer) {
        targetName?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
        LauncherStatus(stringResource(R.string.launcher_preflight))
        PreflightCountdown(preflight, wallAtStart.plusMillis(elapsedNow - elapsedAtStart))
        LifeTracingSecondaryButton(onClick = { onAction(StartActivityAction.CancelPreflight) }) {
            Text(stringResource(R.string.launcher_cancel))
        }
    }
}

/** Passive timing presentation; the existing display loop supplies its only clock. */
@Composable
internal fun PreflightCountdown(
    preflight: LauncherCommandState.Preflight,
    now: Instant,
) {
    val remaining = preflightCountdownRemaining(preflight, now)
    val formatted = formatLauncherCountdown(remaining)
    val remainingLabel = stringResource(R.string.launcher_countdown_remaining, formatted)
    Text(
        stringResource(R.string.launcher_countdown, formatted),
        modifier = Modifier.semantics { contentDescription = remainingLabel },
    )
    val progress = 1f - remaining.toMillis().toFloat() / preflight.duration.toMillis().coerceAtLeast(1L)
    LifeTracingLinearProgressIndicator(
        progress = { progress.coerceIn(0f, 1f) },
        modifier = Modifier.clearAndSetSemantics { hideFromAccessibility() },
    )
}

internal fun preflightCountdownRemaining(
    preflight: LauncherCommandState.Preflight,
    now: Instant,
): Duration = Duration.between(now, preflight.endsAt).coerceAtLeast(Duration.ZERO)

internal fun formatLauncherCountdown(value: Duration): String {
    val seconds = value.seconds.coerceAtLeast(0)
    return "%d:%02d".format(seconds / 60, seconds % 60)
}

@Composable
private fun TrackableSection(
    title: Int,
    items: List<LibraryTrackable>,
    enabled: Boolean,
    onSelect: (LibraryTemplateId) -> Unit,
    onOptions: (LibraryTemplateId) -> Unit,
) {
    LauncherCard {
        SectionTitle(title)
        items.forEachIndexed { index, item ->
            if (index > 0) androidx.compose.material3.HorizontalDivider()
            key(
                item.key(),
            ) { TrackableRow(item, enabled, onSelect = { onSelect(item.id) }, onOptions = { onOptions(item.id) }) }
        }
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
    onBack: () -> Unit,
    backEnabled: Boolean,
    searchModifier: Modifier,
    backModifier: Modifier = Modifier,
) {
    Column {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            TextButton(onClick = onBack, enabled = backEnabled, modifier = backModifier) {
                Text(stringResource(R.string.launcher_browse_back))
            }
            CatalogSearchField(query, onSearch, modifier = searchModifier.weight(1f), enabled = enabled)
        }
        when (state) {
            LauncherLoad.Idle -> Unit
            LauncherLoad.Loading -> LauncherStatus(stringResource(R.string.launcher_search_loading))
            is LauncherLoad.Failure -> LauncherFailure(R.string.launcher_search_failure) { onRetry() }
            is LauncherLoad.Content -> {
                if (state.value.isEmpty()) LauncherStatus(stringResource(R.string.launcher_search_empty))
                state.value.forEach { item ->
                    key(
                        item.key(),
                    ) {
                        TrackableRow(
                            item,
                            enabled,
                            onSelect = { onSelect(item.id) },
                            onOptions = { onOptions(item.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BrowseSection(
    state: LauncherLoad<com.alexandr5476.lifetracing.domain.LibraryContents>,
    breadcrumbs: List<LauncherBreadcrumb>,
    enabled: Boolean,
    onBrowse: (com.alexandr5476.lifetracing.domain.FolderId?) -> Unit,
    onFolder: (Folder) -> Unit,
    onSelect: (LibraryTemplateId) -> Unit,
    onOptions: (LibraryTemplateId) -> Unit,
    onRetry: () -> Unit,
) {
    Column {
        if (breadcrumbs.isEmpty()) {
            TextButton(onClick = { onBrowse(null) }, enabled = enabled) {
                Text(stringResource(R.string.launcher_browse_open))
            }
        }
        when (state) {
            LauncherLoad.Idle -> Unit
            LauncherLoad.Loading -> LauncherStatus(stringResource(R.string.launcher_browse_loading))
            is LauncherLoad.Failure -> LauncherFailure(R.string.launcher_browse_failure) { onRetry() }
            is LauncherLoad.Content -> {
                val contents = state.value
                if (contents.folders.isEmpty() && contents.activities.isEmpty() && contents.sequences.isEmpty()) {
                    LauncherStatus(stringResource(R.string.launcher_browse_empty))
                }
                contents.folders.forEach { folder ->
                    TextButton(onClick = { onFolder(folder) }, enabled = enabled) { Text(folder.name) }
                }
                (contents.activities + contents.sequences).forEach { item ->
                    key(
                        item.key(),
                    ) {
                        TrackableRow(
                            item,
                            enabled,
                            onSelect = { onSelect(item.id) },
                            onOptions = { onOptions(item.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PinnedSection(
    canonical: List<LibraryTrackable>,
    organizationInFlight: Boolean,
    organizationFailure: String?,
    enabled: Boolean,
    onSelect: (LibraryTemplateId) -> Unit,
    onOptions: (LibraryTemplateId) -> Unit,
    onReorder: (List<LibraryTemplateId>) -> Unit,
) {
    var order by remember { mutableStateOf(canonical) }
    var draggedId by remember { mutableStateOf<LibraryTemplateId?>(null) }
    var dragStartOrder by remember { mutableStateOf<List<LibraryTrackable>?>(null) }
    LaunchedEffect(canonical) { order = canonical }
    LaunchedEffect(organizationFailure) { if (organizationFailure != null) order = canonical }
    LauncherCard(modifier = Modifier.testTag("launcher-pinned")) {
        SectionTitle(R.string.launcher_pinned)
        order.forEachIndexed { index, item ->
            key(item.key()) {
                PinnedRow(
                    item = item,
                    enabled = enabled && !organizationInFlight,
                    canMoveUp = index > 0,
                    canMoveDown = index < order.lastIndex,
                    onSelect = { onSelect(item.id) },
                    onOptions = { onOptions(item.id) },
                    onMove = { delta ->
                        val next = (index + delta).coerceIn(0, order.lastIndex)
                        if (next != index) {
                            order = order.move(index, next)
                            onReorder(order.map(LibraryTrackable::id))
                        }
                    },
                    onDrag = { delta ->
                        if (organizationInFlight) return@PinnedRow
                        val current = order.indexOfFirst { it.id == draggedId }
                        if (current >= 0) {
                            val next = (current + if (delta > 0f) 1 else -1).coerceIn(0, order.lastIndex)
                            if (next != current) order = order.move(current, next)
                        }
                    },
                    onDragStart = {
                        draggedId = item.id
                        dragStartOrder = order
                    },
                    onDragEnd = {
                        if (draggedId != null && order != dragStartOrder) {
                            onReorder(order.map(LibraryTrackable::id))
                        }
                        draggedId = null
                        dragStartOrder = null
                    },
                    onDragCancel = {
                        order = dragStartOrder ?: canonical
                        draggedId = null
                        dragStartOrder = null
                    },
                )
            }
        }
    }
}

private fun List<LibraryTrackable>.move(
    from: Int,
    to: Int,
): List<LibraryTrackable> = toMutableList().also { items -> items.add(to, items.removeAt(from)) }

private fun LibraryTrackable.key(): String = "${kind.name}:${id.value}"

@Composable
private fun PinnedRow(
    item: LibraryTrackable,
    enabled: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onSelect: () -> Unit,
    onOptions: () -> Unit,
    onMove: (Int) -> Unit,
    onDrag: (Float) -> Unit,
    onDragStart: () -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
) {
    val moveUp = stringResource(R.string.launcher_move_up, item.name)
    val moveDown = stringResource(R.string.launcher_move_down, item.name)
    Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
        TrackableRow(item, enabled, onSelect, onOptions)
        if (LocalReplacingActivity.current) return@Column
        FlowRow(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
            TextButton(
                onClick = { onMove(-1) },
                modifier = Modifier.semantics { contentDescription = moveUp },
                enabled = enabled && canMoveUp,
            ) { Text("\u2191") }
            TextButton(
                onClick = { onMove(1) },
                modifier = Modifier.semantics { contentDescription = moveDown },
                enabled = enabled && canMoveDown,
            ) { Text("\u2193") }
            val handle = stringResource(R.string.launcher_drag_handle)
            Text(
                "\u2195",
                modifier =
                    Modifier
                        .semantics {
                            contentDescription = handle
                            hideFromAccessibility()
                        }.testTag("launcher-drag-${item.key()}")
                        .pointerInput(item.id, enabled) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { if (enabled) onDragStart() },
                                onDrag = { change, amount ->
                                    if (enabled) {
                                        change.consume()
                                        onDrag(amount.y)
                                    }
                                },
                                onDragEnd = { if (enabled) onDragEnd() },
                                onDragCancel = onDragCancel,
                            )
                        },
            )
        }
    }
}

@Composable
private fun TrackableRow(
    item: LibraryTrackable,
    enabled: Boolean,
    onSelect: () -> Unit,
    onOptions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = MaterialTheme.shapes.small
    val selectLabel = stringResource(R.string.launcher_select_template, item.name)
    val optionsLabel = stringResource(R.string.launcher_options_for, item.name)
    val changePin = LocalCatalogPin.current
    var menuOpen by remember(item.id) { mutableStateOf(false) }
    val menuLabel = stringResource(R.string.library_organize_template, item.name)
    androidx.compose.foundation.layout.Row(
        modifier.fillMaxWidth(),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        Column(
            Modifier
                .weight(1f)
                .clip(shape)
                .combinedClickable(
                    enabled = enabled,
                    role = Role.Button,
                    onClickLabel = selectLabel,
                    onClick = onSelect,
                    onLongClickLabel = menuLabel.takeIf { changePin != null },
                    onLongClick = changePin?.let { { menuOpen = true } },
                ).heightIn(min = LocalMinimumInteractiveComponentSize.current)
                .padding(vertical = 6.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(item.name, style = MaterialTheme.typography.titleSmall)
            Text(
                item.shortComment
                    ?: stringResource(
                        if (item.kind ==
                            LibraryTrackableKind.ACTIVITY
                        ) {
                            R.string.launcher_activity
                        } else {
                            R.string.launcher_sequence
                        },
                    ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (menuOpen && changePin != null) {
            androidx.compose.material3.DropdownMenu(
                expanded = true,
                onDismissRequest = { menuOpen = false },
            ) {
                val pin = item.pinnedRank == null
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(stringResource(if (pin) R.string.library_pin else R.string.library_unpin)) },
                    onClick = {
                        menuOpen = false
                        if (enabled) changePin(item.id, pin)
                    },
                )
            }
        }
        if (item.kind == LibraryTrackableKind.ACTIVITY && !LocalReplacingActivity.current) {
            androidx.compose.material3.IconButton(
                onClick = onOptions,
                enabled = enabled,
                modifier =
                    Modifier.semantics { contentDescription = optionsLabel }.testTag(
                        "launcher-options-${item.id.value}",
                    ),
            ) {
                Text("⋯", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        com.alexandr5476.lifetracing.ui.components
            .PlayButton(
                when {
                    LocalReplacingActivity.current -> selectLabel
                    item.timeTrackingMode == TimeTrackingMode.NO_LIVE_TRACKING ->
                        stringResource(
                            R.string.quick_mark_named,
                            item.name,
                        )
                    else -> stringResource(R.string.creation_start_named, item.name)
                },
                onSelect,
                enabled = enabled,
                markComplete =
                    item.timeTrackingMode == TimeTrackingMode.NO_LIVE_TRACKING && !LocalReplacingActivity.current,
            )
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
    LauncherCard(container = MaterialTheme.colorScheme.secondaryContainer) {
        Text(target.name, modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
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
        )
        LifeTracingSecondaryButton(onClick = { onValueChange("") }, enabled = enabled) {
            Text(stringResource(R.string.manual_history_set_missing))
        }
        if (!valid) Text(stringResource(R.string.launcher_invalid_number), color = MaterialTheme.colorScheme.error)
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
private fun SectionTitle(id: Int) =
    Text(stringResource(id), modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)

@Composable
internal fun LauncherCard(
    modifier: Modifier = Modifier,
    container: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.surfaceContainerLow,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) = Card(
    modifier = modifier.fillMaxWidth(),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    colors = CardDefaults.cardColors(containerColor = container),
    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
) {
    Column(
        modifier = Modifier.padding(MaterialTheme.spacing.large),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
        content = content,
    )
}

@Composable
private fun StartOptionsPanel(
    options: LauncherLoad<StartOptionsDraft>,
    command: LauncherCommandState,
    onAction: (StartActivityAction) -> Unit,
) {
    LauncherCard {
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
private fun StartOptionsForm(
    draft: StartOptionsDraft,
    command: LauncherCommandState,
    onAction: (StartActivityAction) -> Unit,
) {
    val enabled = command == LauncherCommandState.Idle
    Text(draft.template.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
    val initialFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { initialFocus.requestFocus() }
    if (draft.template.timeTrackingMode != TimeTrackingMode.NO_LIVE_TRACKING) {
        TemporalInput(
            value = draft.startedText,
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
        StartOptionsField(field, draft, enabled, onAction)
    }
    draft.issue?.let { issue ->
        LauncherStatus(stringResource(issue.resource()))
    }
    if (draft.stale) {
        LifeTracingSecondaryButton(
            onClick = { onAction(StartActivityAction.ReviewOptionsTemplate) },
            enabled = enabled,
        ) {
            Text(stringResource(R.string.manual_history_review_current))
        }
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
    } else if (!draft.stale) {
        LifeTracingPrimaryButton(
            onClick = { onAction(StartActivityAction.SaveOptions) },
            enabled = enabled,
            modifier = Modifier.testTag("launcher-options-save"),
        ) {
            Text(
                stringResource(
                    if (draft.completedText.isBlank() &&
                        draft.template.timeTrackingMode != TimeTrackingMode.NO_LIVE_TRACKING
                    ) {
                        R.string.launcher_one_off_start
                    } else {
                        R.string.activity_editor_done
                    },
                ),
            )
        }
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
    offsets.forEachIndexed { index, offset ->
        val context = stringResource(timestampLabel)
        val occurrence =
            stringResource(
                if (index == 0) R.string.manual_history_first_occurrence else R.string.manual_history_second_occurrence,
                offset.id,
            )
        val accessibleLabel = stringResource(R.string.launcher_offset_choice, context, occurrence)
        LifeTracingSecondaryButton(
            onClick = { choose(offset) },
            enabled = enabled,
            modifier =
                Modifier.semantics {
                    this.selected = selected == offset
                    contentDescription = accessibleLabel
                },
        ) {
            val label =
                if (index ==
                    0
                ) {
                    R.string.manual_history_first_occurrence
                } else {
                    R.string.manual_history_second_occurrence
                }
            Text(stringResource(label, offset.id) + if (selected == offset) " \u2713" else "")
        }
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
    val missingLabel =
        stringResource(
            if (draft.missing) R.string.manual_history_restore_value else R.string.manual_history_set_missing,
        )
    val missingAction = stringResource(R.string.launcher_field_action, field.name, missingLabel)
    val valueState =
        stringResource(if (draft.missing) R.string.launcher_value_missing else R.string.launcher_value_present)
    if (field.type == CustomFieldType.CATEGORY &&
        field.categoryOptions.filterNot { it.isArchived }.asCheckboxOptions { it.label } != null
    ) {
        FlowRow(verticalArrangement = Arrangement.Center) {
            StartCategoryOptions(field, draft, enabled, onAction)
            TextButton(
                enabled = enabled,
                onClick = { onAction(StartActivityAction.SetOptionMissing(field.id, !draft.missing)) },
                modifier = Modifier.semantics { contentDescription = missingAction },
            ) { Text(missingLabel) }
        }
        return
    }
    Text(field.name, style = MaterialTheme.typography.titleSmall)
    when (field.type) {
        CustomFieldType.NUMBER ->
            LifeTracingOutlinedTextField(
                value = draft.numberText,
                onValueChange = { onAction(StartActivityAction.EditOptionNumber(field.id, it)) },
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .semantics { stateDescription = valueState }
                        .testTag("launcher-options-field-${field.id.value}"),
                enabled = enabled,
                isError = invalidNumber,
                label = { Text(stringResource(R.string.launcher_field_actual, field.name)) },
            )
        CustomFieldType.TEXT ->
            LifeTracingOutlinedTextField(
                value = draft.text,
                onValueChange = { onAction(StartActivityAction.EditOptionText(field.id, it)) },
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .semantics { stateDescription = valueState }
                        .testTag("launcher-options-field-${field.id.value}"),
                enabled = enabled,
                isError = invalidNumber,
                label = { Text(stringResource(R.string.launcher_field_actual, field.name)) },
            )
        CustomFieldType.CATEGORY -> StartCategoryOptions(field, draft, enabled, onAction)
    }
    LifeTracingSecondaryButton(
        onClick = { onAction(StartActivityAction.SetOptionMissing(field.id, !draft.missing)) },
        modifier =
            Modifier.semantics {
                contentDescription = missingAction
                stateDescription = valueState
            },
        enabled = enabled,
    ) {
        Text(
            stringResource(
                if (draft.missing) R.string.manual_history_restore_value else R.string.manual_history_set_missing,
            ),
        )
    }
}

@Composable
private fun StartCategoryOptions(
    field: ActivityTemplateField,
    draft: com.alexandr5476.lifetracing.history.ManualEntryFieldDraft,
    enabled: Boolean,
    onAction: (StartActivityAction) -> Unit,
) {
    val options = field.categoryOptions.filterNot { it.isArchived }
    val checkbox = options.asCheckboxOptions { it.label }
    if (checkbox != null) {
        val answer = draft.selectedOptionId?.takeUnless { draft.missing }?.let { it == checkbox.yes.id }
        CategoryCheckbox(field.name, answer, enabled) {
            onAction(
                StartActivityAction.ChooseOptionCategory(field.id, if (it) checkbox.yes.id else checkbox.no.id),
            )
        }
    } else {
        options.forEach { option ->
            val optionLabel = stringResource(R.string.launcher_field_action, field.name, option.label)
            TextButton(
                onClick = { onAction(StartActivityAction.ChooseOptionCategory(field.id, option.id)) },
                modifier =
                    Modifier.semantics {
                        selected = !draft.missing && draft.selectedOptionId == option.id
                        contentDescription = optionLabel
                    },
                enabled = enabled,
            ) {
                Text(
                    option.label +
                        if (!draft.missing &&
                            draft.selectedOptionId == option.id
                        ) {
                            " \u2713"
                        } else {
                            ""
                        },
                )
            }
        }
    }
}

@Suppress("CyclomaticComplexMethod")
private fun StartOptionsIssue.resource(): Int =
    when (this) {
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
