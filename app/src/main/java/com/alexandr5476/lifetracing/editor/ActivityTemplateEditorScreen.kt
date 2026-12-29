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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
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
import com.alexandr5476.lifetracing.ui.components.CategoryCheckbox
import com.alexandr5476.lifetracing.ui.components.LabeledCheckbox
import com.alexandr5476.lifetracing.ui.components.LifeTracingAccessibleTargets
import com.alexandr5476.lifetracing.ui.components.LifeTracingChoiceButton
import com.alexandr5476.lifetracing.ui.components.LifeTracingOutlinedTextField
import com.alexandr5476.lifetracing.ui.components.LifeTracingPrimaryButton
import com.alexandr5476.lifetracing.ui.components.LifeTracingSecondaryButton
import com.alexandr5476.lifetracing.ui.components.LifeTracingTextButton
import com.alexandr5476.lifetracing.ui.components.PendingScreenRead
import com.alexandr5476.lifetracing.ui.components.RecordList
import com.alexandr5476.lifetracing.ui.components.SectionHeading
import com.alexandr5476.lifetracing.ui.components.asCheckboxOptions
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
        label = { Text(stringResource(R.string.activity_editor_name)) },
        enabled = editable,
    )
    LifeTracingOutlinedTextField(
        value = draft.shortComment.orEmpty(),
        onValueChange = { value -> actions.update { it.copy(shortComment = value.ifBlank { null }) } },
        modifier = editorInputFocusTarget().fillMaxWidth(),
        label = { Text(stringResource(R.string.activity_editor_short_comment)) },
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
                label = { Text(stringResource(R.string.activity_editor_timer_seconds)) },
                enabled = editable,
                isError = state.timerTargetError,
                supportingText =
                    if (state.timerTargetError) {
                        { Text(stringResource(R.string.activity_editor_timer_guidance)) }
                    } else {
                        null
                    },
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
    RecordList {
        SectionHeading(stringResource(R.string.activity_editor_fields))
        draft.fields.forEachIndexed { index, field ->
            key(field.identity) { FieldEditor(index, field, state, controller, actions, editable) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
            val yes = stringResource(R.string.field_yes)
            val no = stringResource(R.string.field_no)
            LifeTracingSecondaryButton(
                onClick = {
                    actions.update {
                        val field =
                            newCheckboxField(nextEditorPosition(it.fields.map(ActivityFieldDraft::position)), yes, no)
                        it.copy(fields = it.fields + field)
                    }
                },
                modifier = editorFocusTarget().testTag("editor-add-checkbox"),
                enabled = editable,
            ) { Text(stringResource(R.string.field_checkbox)) }
            CustomFieldType.entries.forEach { type ->
                val description =
                    stringResource(R.string.activity_editor_add_field_context, stringResource(fieldTypeLabel(type)))
                LifeTracingSecondaryButton(
                    onClick = {
                        actions.update {
                            it.copy(
                                fields =
                                    it.fields +
                                        newField(type, nextEditorPosition(it.fields.map(ActivityFieldDraft::position))),
                            )
                        }
                    },
                    modifier = editorFocusTarget(description),
                    enabled = editable,
                ) { Text(stringResource(fieldTypeLabel(type))) }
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
) = RecordList {
    val context =
        stringResource(
            R.string.activity_editor_field_context,
            stringResource(fieldTypeLabel(field.type)),
            index + 1,
            field.name,
        )
    SectionHeading(context)
    val remove = editorDescription(R.string.activity_editor_remove, context)
    LifeTracingTextButton(
        onClick = {
            actions.update {
                it.copy(
                    fields =
                        it.fields.filterNot { candidate ->
                            candidate.identity ==
                                field.identity
                        },
                )
            }
        },
        modifier = editorFocusTarget(remove),
        enabled = editable,
    ) { Text(stringResource(R.string.activity_editor_remove)) }
    EditorInput(field.name, R.string.activity_editor_field_name, context, editable) { value ->
        actions.field(field) { it.copy(name = value) }
    }
    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
        CustomFieldType.entries.forEach { type ->
            val change =
                stringResource(
                    R.string.activity_editor_change_type_context,
                    stringResource(fieldTypeLabel(type)),
                    context,
                )
            LifeTracingChoiceButton(
                selected = field.type == type,
                onClick = { actions.field(field) { it.copy(type = type) } },
                modifier = editorFocusTarget(change),
                enabled = editable,
            ) { Text(stringResource(fieldTypeLabel(type))) }
        }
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

@Composable
private fun NumberFieldEditor(
    field: ActivityFieldDraft,
    context: String,
    state: ActivityTemplateEditorState,
    controller: ActivityTemplateEditorController,
    actions: ActivityTemplateEditorActions,
    editable: Boolean,
) {
    EditorInput(field.unit.orEmpty(), R.string.activity_editor_unit, context, editable) { value ->
        actions.field(field) { it.copy(unit = value.ifBlank { null }) }
    }
    NumberEditorInputs(
        NumberEditorValues(
            field.defaultNumberScaled,
            field.displayPrecision,
            state.numberInputs[field.identity.editorKey()],
            state.numberInputs[field.precisionKey()],
        ),
        context,
        editable,
        onPrecision = { value -> actions.invoke { controller.setDisplayPrecision(field, value) } },
        onDefault = { value -> actions.invoke { controller.setNumberDefault(field, value) } },
    )
    LabeledCheckbox(
        label = stringResource(R.string.activity_editor_main_value),
        checked = field.isMainValue,
        modifier = editorFocusTarget(editorDescription(R.string.activity_editor_main_value, context)).fillMaxWidth(),
        enabled = editable,
    ) { checked ->
        actions.update { draft ->
            val fields =
                draft.fields.withMainValue(
                    checked,
                    { it.identity == field.identity && it.type == CustomFieldType.NUMBER },
                    { it.isMainValue },
                ) { target, main -> target.copy(isMainValue = main) }
            draft.copy(fields = fields)
        }
    }
}

@Composable
private fun CategoryFieldEditor(
    field: ActivityFieldDraft,
    context: String,
    actions: ActivityTemplateEditorActions,
    editable: Boolean,
) {
    val checkbox = field.categoryOptions.asCheckboxOptions { it.label }
    if (checkbox != null) {
        val selected = field.defaultCategoryOption
        CategoryCheckbox(
            stringResource(R.string.field_checkbox_default),
            selected?.let {
                it == checkbox.yes.identity
            },
            editable,
        ) { checked ->
            actions.field(
                field,
            ) { it.copy(defaultCategoryOption = if (checked) checkbox.yes.identity else checkbox.no.identity) }
        }
        LifeTracingTextButton(onClick = {
            actions.field(field) { it.copy(defaultCategoryOption = null) }
        }, enabled = editable) {
            Text(stringResource(R.string.field_unanswered))
        }
        var showOptions by remember(field.identity) { mutableStateOf(false) }
        LifeTracingTextButton(onClick = {
            showOptions = !showOptions
        }) { Text(stringResource(R.string.field_category_options)) }
        if (!showOptions) return
    }
    field.categoryOptions.forEachIndexed { ordinal, option ->
        key(option.identity) {
            val optionContext =
                stringResource(R.string.activity_editor_option_context, context, ordinal + 1, option.label)
            EditorInput(option.label, R.string.activity_editor_option, optionContext, editable) { value ->
                actions.field(field) { current ->
                    current.copy(
                        categoryOptions =
                            current.categoryOptions.map {
                                if (it.identity == option.identity) it.copy(label = value) else it
                            },
                    )
                }
            }
            LifeTracingTextButton(
                onClick = {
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
                modifier = editorFocusTarget(editorDescription(R.string.activity_editor_remove, optionContext)),
                enabled = editable,
            ) { Text(stringResource(R.string.activity_editor_remove)) }
            val selected = field.defaultCategoryOption == option.identity
            val label = if (selected) R.string.activity_editor_clear_default else R.string.activity_editor_make_default
            LifeTracingChoiceButton(
                selected = selected,
                onClick = {
                    actions.field(field) { current ->
                        if (current.categoryOptions.none { it.identity == option.identity }) {
                            current
                        } else {
                            current.copy(
                                defaultCategoryOption =
                                    option.identity.takeUnless {
                                        it ==
                                            current.defaultCategoryOption
                                    },
                            )
                        }
                    }
                },
                modifier =
                    editorFocusTarget(editorDescription(label, optionContext)).semantics {
                        // This action can also clear the default.
                        role = Role.Button
                    },
                enabled = editable,
            ) { Text(stringResource(label)) }
        }
    }
    LifeTracingSecondaryButton(
        onClick = {
            actions.field(field) { current ->
                val position = nextEditorPosition(current.categoryOptions.map(ActivityCategoryOptionDraft::position))
                current.copy(
                    categoryOptions =
                        current.categoryOptions +
                            ActivityCategoryOptionDraft(DraftIdentity.New("option-${System.nanoTime()}"), position, ""),
                )
            }
        },
        modifier = editorFocusTarget(editorDescription(R.string.activity_editor_add_option, context)),
        enabled = editable,
    ) { Text(stringResource(R.string.activity_editor_add_option)) }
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

private fun fieldTypeLabel(type: CustomFieldType) =
    when (type) {
        CustomFieldType.NUMBER -> R.string.activity_editor_number
        CustomFieldType.CATEGORY -> R.string.activity_editor_category
        CustomFieldType.TEXT -> R.string.activity_editor_text
    }
