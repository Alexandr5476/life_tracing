package com.alexandr5476.lifetracing.launcher

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.alexandr5476.lifetracing.domain.ActivityTemplateFieldId
import com.alexandr5476.lifetracing.domain.CatalogPrimary
import com.alexandr5476.lifetracing.domain.Folder
import com.alexandr5476.lifetracing.domain.FolderId
import com.alexandr5476.lifetracing.domain.LibraryLaunchTarget
import com.alexandr5476.lifetracing.domain.LibraryTemplateId
import com.alexandr5476.lifetracing.domain.catalogActions
import com.alexandr5476.lifetracing.editor.ActivityTemplateEditorController
import com.alexandr5476.lifetracing.editor.LauncherCreationEditor
import com.alexandr5476.lifetracing.editor.SequenceTemplateEditorController

/** Keeps route disposal outside the durable transaction's unresolved boundary. */
internal class LauncherRouteExitPolicy {
    private var committedResultHandled = false

    fun requestExit(
        arbitrateExit: () -> LauncherRouteExitDecision,
        onBack: () -> Unit,
        onCommitted: () -> Unit,
    ) {
        when (arbitrateExit()) {
            LauncherRouteExitDecision.BACK -> onBack()
            LauncherRouteExitDecision.DELIVER_COMMIT -> deliverCommittedResult(onCommitted)
            LauncherRouteExitDecision.WAIT_FOR_COMMIT -> Unit
        }
    }

    fun onCommand(
        command: LauncherCommandState,
        onCommitted: () -> Unit,
    ) {
        if (command.isCommittedResult()) deliverCommittedResult(onCommitted)
    }

    private fun deliverCommittedResult(onCommitted: () -> Unit) {
        if (committedResultHandled) return
        committedResultHandled = true
        onCommitted()
    }
}

internal class StartActivityRouteSessionOwner : ViewModel() {
    private var session: StartActivityRouteSession? = null

    val activeSession: StartActivityRouteSession?
        get() = session

    fun acquire(createController: () -> StartActivityController): StartActivityRouteSession =
        session ?: StartActivityRouteSession(createController(), LauncherRouteExitPolicy()).also { session = it }

    fun release(expected: StartActivityRouteSession) {
        if (session !== expected) return
        expected.close()
        session = null
    }

    override fun onCleared() {
        session?.close()
        session = null
    }
}

internal class StartActivityRouteSession(
    val controller: StartActivityController,
    val exitPolicy: LauncherRouteExitPolicy,
    val interaction: StartActivityRouteInteraction = StartActivityRouteInteraction(),
) {
    var activityEditor by mutableStateOf<ActivityTemplateEditorController?>(null)
        private set
    var sequenceEditor by mutableStateOf<SequenceTemplateEditorController?>(null)
        private set
    var creationOptions = LauncherCreationEditor { controller.launchCreation(it) }
        private set

    fun openActivity(factory: () -> ActivityTemplateEditorController) {
        if (activityEditor == null && sequenceEditor == null) activityEditor = factory()
    }

    fun openSequence(factory: () -> SequenceTemplateEditorController) {
        if (activityEditor == null && sequenceEditor == null) sequenceEditor = factory()
    }

    fun discardCreation() {
        controller.resetCreation()
        closeEditors()
    }

    fun close() {
        closeEditors()
        controller.close()
    }

    private fun closeEditors() {
        activityEditor?.close()
        sequenceEditor?.close()
        activityEditor = null
        sequenceEditor = null
        creationOptions = LauncherCreationEditor { controller.launchCreation(it) }
    }

    var fromLibrary = false
        private set

    fun openOptions(id: LibraryTemplateId) {
        fromLibrary = true
        controller.dispatch(StartActivityAction.OpenOptions(id))
    }

    private var initialSelectionPrimed = false

    /** A Library entry gets one selection dispatch before its route is composed. */
    fun primeInitialSelection(id: LibraryTemplateId) {
        if (initialSelectionPrimed) return
        initialSelectionPrimed = true
        fromLibrary = true
        interaction.select(id)
        controller.dispatch(StartActivityAction.Select(id))
    }
}

internal data class LauncherBreadcrumb(
    val id: FolderId,
    val name: String,
)

internal data class QuickMainValueEditorState(
    val targetId: LibraryTemplateId.Activity,
    val fieldId: ActivityTemplateFieldId,
    val text: String,
    val changed: Boolean,
)

/** Bounded, non-durable interaction state for one launcher route entry. */
@Suppress("ReturnCount")
internal class StartActivityRouteInteraction {
    var pendingSelectionId by mutableStateOf<LibraryTemplateId?>(null)
        private set

    var quickEditor by mutableStateOf<QuickMainValueEditorState?>(null)
        private set

    var browsePath by mutableStateOf<List<LauncherBreadcrumb>>(emptyList())
        private set

    fun select(id: LibraryTemplateId) {
        pendingSelectionId = id
    }

    fun resolveSelection(target: LibraryLaunchTarget): StartActivityAction.Launch? {
        if (target.id != pendingSelectionId) return null
        pendingSelectionId = null
        val activity = target as? LibraryLaunchTarget.Activity
        val mainValue = activity?.mainValue
        if (activity != null && activity.catalogActions().primary == CatalogPrimary.MARK && mainValue != null) {
            quickEditor =
                QuickMainValueEditorState(
                    activity.id,
                    mainValue.fieldId,
                    formatLauncherNumber(mainValue.defaultNumberScaled, mainValue.displayPrecision),
                    changed = false,
                )
            return null
        }
        return StartActivityAction.Launch()
    }

    fun editQuickValue(text: String) {
        quickEditor = quickEditor?.copy(text = text, changed = true)
    }

    fun cancelQuickEditor() {
        quickEditor = null
    }

    fun completeQuickEditor(target: LibraryLaunchTarget.Activity): StartActivityAction.Launch? {
        val editor = quickEditor ?: return null
        val mainValue = target.mainValue ?: return null
        if (target.id != editor.targetId || mainValue.fieldId != editor.fieldId) return null
        val action = StartActivityAction.Launch(quickMainValueOverride(mainValue, editor.text, editor.changed))
        quickEditor = null
        return action
    }

    fun openRoot() {
        browsePath = emptyList()
    }

    fun openFolder(folder: Folder) {
        browsePath = browsePath + LauncherBreadcrumb(folder.id, folder.name)
    }

    fun browseBack(): FolderId? {
        browsePath = browsePath.dropLast(1)
        return browsePath.lastOrNull()?.id
    }
}

internal fun LauncherCommandState.isCommittedResult(): Boolean =
    this is LauncherCommandState.Committed || this is LauncherCommandState.CommittedCoordinationFailure
