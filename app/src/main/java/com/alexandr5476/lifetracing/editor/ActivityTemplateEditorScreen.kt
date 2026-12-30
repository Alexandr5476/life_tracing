@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@file:Suppress(
    "CyclomaticComplexMethod",
    "FunctionNaming",
    "LongMethod",
    "MagicNumber",
    "TooManyFunctions",
    "LongParameterList",
)

package com.alexandr5476.lifetracing.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActivityCategoryOptionDraft
import com.alexandr5476.lifetracing.domain.ActivityFieldDraft
import com.alexandr5476.lifetracing.domain.ActivityTemplateDraft
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.DraftIdentity
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.launcher.AuthoredLaunch
import com.alexandr5476.lifetracing.ui.components.LifeTracingAccessibleTargets
import com.alexandr5476.lifetracing.ui.components.LifeTracingChoiceButton
import com.alexandr5476.lifetracing.ui.components.LifeTracingDropdownMenu
import com.alexandr5476.lifetracing.ui.components.LifeTracingMenuItem
import com.alexandr5476.lifetracing.ui.components.LifeTracingOutlinedTextField
import com.alexandr5476.lifetracing.ui.components.LifeTracingPrimaryButton
import com.alexandr5476.lifetracing.ui.components.LifeTracingSecondaryButton
import com.alexandr5476.lifetracing.ui.components.LifeTracingTextButton
import com.alexandr5476.lifetracing.ui.components.PendingScreenRead
import com.alexandr5476.lifetracing.ui.components.RecordList
import com.alexandr5476.lifetracing.ui.components.SectionHeading
import com.alexandr5476.lifetracing.ui.components.readingFocus
import com.alexandr5476.lifetracing.ui.theme.spacing

@Composable
fun ActivityTemplateEditorRoute(
    controller: ActivityTemplateEditorController,
    onCommitted: (() -> Unit)? = null,
    isRouteVisible: Boolean = true,
    onBack: () -> Unit,
) {
    val state by controller.state.collectAsState()
    PendingScreenRead(state.load == ActivityTemplateEditorLoad.Loading)
    var committedDelivered by remember(controller) { mutableStateOf(false) }
    LaunchedEffect(state.save) {
        if (state.save is ActivityTemplateEditorSave.Committed && !committedDelivered) {
            committedDelivered = true
            (onCommitted ?: onBack)()
        }
    }
    BackHandler(enabled = isRouteVisible) { controller.requestBack(onBack) }
    ActivityTemplateEditorScreen(state, controller, onBack, isRouteVisible)
}

@Composable
internal fun ActivityTemplateEditorScreen(
    state: ActivityTemplateEditorState,
    controller: ActivityTemplateEditorController,
    onBack: () -> Unit,
    isRouteVisible: Boolean = true,
) {
    // A newly created activity needs a name. Opening an existing template may only be an inspection.
    val focus =
        rememberEditorFocus(
            state,
            isRouteVisible,
            keyboardOnly = controller.target is ActivityTemplateEditorTarget.Existing,
        )
    val title =
        stringResource(
            if (controller.target is ActivityTemplateEditorTarget.New) {
                R.string.activity_editor_new_context
            } else {
                R.string.activity_editor_existing_context
            },
        )
    val dirty = state.dirty
    val draftDescription =
        stringResource(if (dirty) R.string.activity_editor_modified else R.string.activity_editor_pristine)
    CompositionLocalProvider(LocalEditorFocus provides focus, LocalEditorVisible provides isRouteVisible) {
        LifeTracingAccessibleTargets {
            Surface(
                modifier =
                    focus.root.semantics {
                        paneTitle = title
                        stateDescription = draftDescription
                        isTraversalGroup = true
                    },
                color = MaterialTheme.colorScheme.background,
            ) {
                key(state.generation) {
                    val actions = rememberEditorActions(controller, state)
                    when (val load = state.load) {
                        ActivityTemplateEditorLoad.Loading ->
                            EditorPage {
                                SectionHeading(title, Modifier.focusRequester(focus.landing).readingFocus())
                                EditorStatus(R.string.activity_editor_loading)
                            }
                        is ActivityTemplateEditorLoad.Failure ->
                            EditorPage {
                                SectionHeading(title)
                                EditorStatus(R.string.activity_editor_load_failure)
                                LifeTracingPrimaryButton(
                                    onClick = { actions.invoke(controller::retry) },
                                    modifier = editorFocusTarget().focusRequester(focus.landing),
                                ) { Text(stringResource(R.string.activity_editor_retry)) }
                            }
                        is ActivityTemplateEditorLoad.Ready ->
                            EditorForm(
                                load.draft,
                                state,
                                controller,
                                actions,
                                title,
                            )
                    }
                }
            }
            if (isRouteVisible) {
                state.historyReview?.let { review ->
                    HistoricalFieldDialog(review) { controller.resolveHistory(review, it) }
                }
            }
            if (state.discardConfirmationVisible && isRouteVisible) {
                val lease = rememberEditorActions(controller, state)
                EditorDiscardDialog(
                    title,
                    state.readyDraft()?.name,
                    lease::invoke,
                    controller::dismissDiscard,
                ) { controller.discard(onBack) }
            }
        }
    }
}

@Composable
private fun EditorForm(
    draft: ActivityTemplateDraft,
    state: ActivityTemplateEditorState,
    controller: ActivityTemplateEditorController,
    actions: ActivityTemplateEditorActions,
    title: String,
) {
    val saving = state.save is ActivityTemplateEditorSave.Saving
    val editable = !saving && state.save !is ActivityTemplateEditorSave.Committed
    val creation = LocalLauncherCreation.current
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    TemplateEditorFrame(
        feedback = { ActivitySaveFeedback(state, controller, actions) },
        actions = {
            val label =
                when {
                    creation == null && controller.target == ActivityTemplateEditorTarget.New -> R.string.creation_save
                    creation == null -> R.string.activity_editor_done
                    draft.timeTrackingMode == TimeTrackingMode.NO_LIVE_TRACKING -> R.string.creation_mark
                    else -> R.string.launcher_one_off_start
                }
            EditorSubmission(
                label,
                enabled = state.allowsSubmission(asDraft = creation != null),
                saving = saving,
                modifier = Modifier.testTag("activity-editor-save"),
            ) {
                actions.invoke {
                    keyboard?.hide()
                    if (creation == null) {
                        controller.save()
                    } else {
                        controller.submit { creation.submit(AuthoredLaunch.Activity(it, creation.saveToLibrary)) }
                    }
                }
            }
        },
    ) {
        EditorPage {
            SectionHeading(title)
            if (creation != null) SaveToLibrarySwitch(creation.saveToLibrary, editable) { creation.saveToLibrary = it }
            ActivityEditorFields(draft, state, controller, actions, editable)
            if (creation?.saveToLibrary != false && draft.fields.isNotEmpty()) {
                HistoryFieldChoice(draft, actions, editable)
            }
        }
    }
}

@Composable
private fun ActivitySaveFeedback(
    state: ActivityTemplateEditorState,
    controller: ActivityTemplateEditorController,
    actions: ActivityTemplateEditorActions,
) {
    when (val save = state.save) {
        is ActivityTemplateEditorSave.Failure ->
            RecordList {
                EditorStatus(
                    if (save.isConflict) R.string.activity_editor_conflict else R.string.activity_editor_save_failure,
                )
                if (save.isConflict) {
                    LifeTracingSecondaryButton(
                        onClick = { actions.invoke(controller::retry) },
                        modifier = editorFocusTarget(),
                    ) {
                        Text(stringResource(R.string.activity_editor_reload))
                    }
                }
            }
        ActivityTemplateEditorSave.Committed -> EditorStatus(R.string.activity_editor_committed)
        ActivityTemplateEditorSave.Saving, ActivityTemplateEditorSave.Idle -> Unit
    }
}

@Composable
internal fun EmbeddedActivityEditor(
    state: ActivityTemplateEditorState,
    controller: ActivityTemplateEditorController,
    enabled: Boolean,
    inputFocus: @Composable (String) -> Modifier,
) {
    val ready = state.load as? ActivityTemplateEditorLoad.Ready ?: return
    val focus = rememberEditorFocus(state, visible = false)
    CompositionLocalProvider(LocalEditorFocus provides focus, LocalEditorVisible provides enabled) {
        val actions = rememberEditorActions(controller, state)
        ActivityEditorFields(ready.draft, state, controller, actions, enabled, inputFocus)
        if (state.save is ActivityTemplateEditorSave.Failure) EditorStatus(R.string.activity_editor_check_draft)
    }
}

@Composable
private fun ActivityEditorFields(
    draft: ActivityTemplateDraft,
    state: ActivityTemplateEditorState,
    controller: ActivityTemplateEditorController,
    actions: ActivityTemplateEditorActions,
    editable: Boolean,
    inputFocus: @Composable (String) -> Modifier = { Modifier },
) {
    LifeTracingOutlinedTextField(
        value = draft.name,
        onValueChange = { value -> actions.update { it.copy(name = value) } },
        modifier =
            editorInputFocusTarget()
                .then(inputFocus("name"))
                .testTag(
                    "activity-editor-name",
                ).focusRequester(LocalEditorFocus.current.landing)
                .fillMaxWidth(),
        label = stringResource(R.string.activity_editor_name),
        enabled = editable,
    )
    LifeTracingOutlinedTextField(
        value = draft.shortComment.orEmpty(),
        onValueChange = { value -> actions.update { it.copy(shortComment = value.ifBlank { null }) } },
        modifier = editorInputFocusTarget().fillMaxWidth(),
        label = stringResource(R.string.activity_editor_short_comment),
        enabled = editable,
    )
    RecordList {
        FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
            TimeTrackingMode.entries.forEach { mode ->
                val label =
                    stringResource(
                        when (mode) {
                            TimeTrackingMode.STOPWATCH -> R.string.activity_editor_stopwatch
                            TimeTrackingMode.TIMER -> R.string.activity_editor_timer
                            TimeTrackingMode.NO_LIVE_TRACKING -> R.string.activity_editor_none
                        },
                    )
                LifeTracingChoiceButton(
                    selected = draft.timeTrackingMode == mode,
                    onClick = { actions.invoke { controller.setTimeTrackingMode(mode) } },
                    modifier = editorFocusTarget(),
                    enabled = editable,
                ) { Text(label) }
            }
        }
        if (draft.timeTrackingMode == TimeTrackingMode.TIMER) {
            LifeTracingOutlinedTextField(
                value = state.timerTargetText,
                onValueChange = { value -> actions.invoke { controller.setTimerTargetSeconds(value) } },
                modifier = editorInputFocusTarget().then(inputFocus("timer")).fillMaxWidth(),
                label = stringResource(R.string.activity_editor_timer_seconds),
                enabled = editable,
                errorMessage =
                    stringResource(R.string.activity_editor_timer_guidance).takeIf { state.timerTargetError },
            )
        }
        TimerAlertOptions(
            draft.timeTrackingMode,
            draft.settings,
            editable,
            sound = { value -> actions.update { it.copy(settings = it.settings.copy(timerEndSound = value)) } },
            vibration = { value -> actions.update { it.copy(settings = it.settings.copy(timerEndVibration = value)) } },
        )
    }
    FieldSection {
        draft.fields.forEachIndexed { index, field ->
            key(field.identity) { FieldEditor(index, field, state, controller, actions, editable) }
        }
        AddFieldActions(
            editable,
            checkbox = { yes, no ->
                actions.update {
                    val field =
                        newCheckboxField(nextEditorPosition(it.fields.map(ActivityFieldDraft::position)), yes, no)
                    it.copy(fields = it.fields + field)
                }
            },
        ) { type ->
            actions.update {
                it.copy(
                    fields =
                        it.fields +
                            newField(type, nextEditorPosition(it.fields.map(ActivityFieldDraft::position))),
                )
            }
        }
    }
}

@Composable
private fun HistoryFieldChoice(
    draft: ActivityTemplateDraft,
    actions: ActivityTemplateEditorActions,
    editable: Boolean,
) {
    var open by remember(actions, editable) { mutableStateOf(false) }
    val selected = draft.fields.firstOrNull { it.identity == draft.historyField }
    val standard = stringResource(R.string.activity_editor_main_value)
    val label = selected?.name?.takeIf(String::isNotBlank) ?: standard
    Box {
        LifeTracingTextButton(
            onClick = { actions.invoke { open = true } },
            enabled = editable,
            modifier = editorFocusTarget().testTag("activity-history-field"),
        ) { Text(stringResource(R.string.activity_editor_history_choice, label)) }
        LifeTracingDropdownMenu(open, { open = false }) {
            LifeTracingMenuItem(
                standard,
                onClick = {
                    open = false
                    actions.update { it.copy(historyField = null) }
                },
                checked = draft.historyField == null,
            )
            draft.fields.forEachIndexed { index, field ->
                val name = fieldLabel(index + 1, field.type, field.name)
                LifeTracingMenuItem(
                    if (field.name.isBlank()) name.visible else name.spoken,
                    onClick = {
                        open = false
                        actions.update { current ->
                            if (current.fields.any { it.identity == field.identity }) {
                                current.copy(historyField = field.identity)
                            } else {
                                current
                            }
                        }
                    },
                    checked = draft.historyField == field.identity,
                )
            }
        }
    }
}

@Composable
private fun FieldEditor(
    index: Int,
    field: ActivityFieldDraft,
    state: ActivityTemplateEditorState,
    controller: ActivityTemplateEditorController,
    actions: ActivityTemplateEditorActions,
    editable: Boolean,
) {
    val heading = fieldLabel(index + 1, field.type, field.name)
    val context = heading.spoken
    FieldGroup(
        heading,
        editable,
        remove = {
            actions.update { draft ->
                draft.copy(
                    fields = draft.fields.filterNot { it.identity == field.identity },
                    historyField = draft.historyField.takeUnless { it == field.identity },
                )
            }
        },
    ) {
        EditorInput(field.name, R.string.activity_editor_field_name, context, editable) { value ->
            actions.field(field) { it.copy(name = value) }
        }
        FieldTypeChoices(field.type, context, editable) { type ->
            actions.field(field) { it.copy(type = type) }
        }
        when (field.type) {
            CustomFieldType.NUMBER -> NumberFieldEditor(field, context, state, controller, actions, editable)
            CustomFieldType.CATEGORY -> CategoryFieldEditor(field, context, actions, editable)
            CustomFieldType.TEXT ->
                EditorInput(field.defaultText.orEmpty(), R.string.activity_editor_default, context, editable) { value ->
                    actions.field(field) { it.copy(defaultText = value.ifBlank { null }) }
                }
        }
    }
}

@Composable
private fun NumberFieldEditor(
    field: ActivityFieldDraft,
    context: String,
    state: ActivityTemplateEditorState,
    controller: ActivityTemplateEditorController,
    actions: ActivityTemplateEditorActions,
    editable: Boolean,
) {
    NumberEditorInputs(
        NumberEditorValues(
            field.defaultNumberScaled,
            field.displayPrecision,
            state.numberInputs[field.identity.editorKey()],
            state.numberInputs[field.precisionKey()],
            field.unit,
            field.isMainValue,
        ),
        context,
        editable,
        NumberEditorActions(
            onUnit = { value ->
                actions.field(field) { it.copy(unit = value.ifBlank { null }) }
            },
            onPrecision = { value -> actions.invoke { controller.setDisplayPrecision(field, value) } },
            onDefault = { value -> actions.invoke { controller.setNumberDefault(field, value) } },
            onMainValue = { checked ->
                actions.update { draft ->
                    val fields =
                        draft.fields.withMainValue(
                            checked,
                            { it.identity == field.identity && it.type == CustomFieldType.NUMBER },
                            { it.isMainValue },
                        ) { target, main -> target.copy(isMainValue = main) }
                    draft.copy(fields = fields)
                }
            },
        ),
    )
}

@Composable
private fun CategoryFieldEditor(
    field: ActivityFieldDraft,
    context: String,
    actions: ActivityTemplateEditorActions,
    editable: Boolean,
) {
    val options = CategoryOptions(field.categoryOptions, field.defaultCategoryOption, { it.identity }, { it.label })

    fun choose(requested: ActivityCategoryOptionDraft?) {
        actions.field(field) { current ->
            val id = options.selection(requested, current.defaultCategoryOption, current.categoryOptions)
            current.copy(defaultCategoryOption = id)
        }
    }

    options.CategoryFields(
        context,
        editable,
        choose = ::choose,
        add = {
            actions.field(field) { current ->
                val position = nextEditorPosition(current.categoryOptions.map(ActivityCategoryOptionDraft::position))
                current.copy(
                    categoryOptions =
                        current.categoryOptions +
                            ActivityCategoryOptionDraft(DraftIdentity.New("option-${System.nanoTime()}"), position, ""),
                )
            }
        },
    ) { option, row ->
        CategoryOptionEditor(
            row,
            editable,
            rename = { value ->
                actions.field(field) { current ->
                    current.copy(
                        categoryOptions =
                            current.categoryOptions.map {
                                if (it.identity == option.identity) it.copy(label = value) else it
                            },
                    )
                }
            },
            remove = {
                actions.field(field) { current ->
                    if (current.categoryOptions.none { it.identity == option.identity }) return@field current
                    current.copy(
                        categoryOptions =
                            current.categoryOptions
                                .filterNot { it.identity == option.identity }
                                .mapIndexed { position, candidate -> candidate.copy(position = position) },
                        defaultCategoryOption = current.defaultCategoryOption.takeUnless { it == option.identity },
                    )
                }
            },
            select = ::choose,
        )
    }
}

@Composable
private fun rememberEditorActions(
    controller: ActivityTemplateEditorController,
    state: ActivityTemplateEditorState,
): ActivityTemplateEditorActions {
    val actions = remember(controller, state.generation) { ActivityTemplateEditorActions(controller, state.generation) }
    actions.visible = LocalEditorVisible.current
    DisposableEffect(actions) { onDispose { actions.attached = false } }
    return actions
}

@Composable
private fun EditorPage(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) =
    Column(
        modifier = Modifier.fillMaxSize().editorPageInsets().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.large),
        content = content,
    )

private fun newField(
    type: CustomFieldType,
    position: Int,
) = ActivityFieldDraft(DraftIdentity.New("field-${System.nanoTime()}"), position, "", type)

internal fun newCheckboxField(
    position: Int,
    yes: String,
    no: String,
): ActivityFieldDraft {
    val field = newField(CustomFieldType.CATEGORY, position)
    val key = java.util.UUID.randomUUID()
    val checked = ActivityCategoryOptionDraft(DraftIdentity.New("$key-yes"), 0, yes)
    val unchecked = ActivityCategoryOptionDraft(DraftIdentity.New("$key-no"), 1, no)
    return field.copy(categoryOptions = listOf(checked, unchecked), defaultCategoryOption = unchecked.identity)
}

internal fun nextEditorPosition(positions: Iterable<Int>): Int {
    val used = positions.toSet()
    val last = used.maxOrNull()
    if (last == null || last < Int.MAX_VALUE) return (last ?: -1) + 1
    return generateSequence(0) { value -> value.takeUnless { it == Int.MAX_VALUE }?.plus(1) }
        .first { it !in used }
}
