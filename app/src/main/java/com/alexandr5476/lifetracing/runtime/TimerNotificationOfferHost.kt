@file:Suppress("FunctionNaming") // Compose UI functions use PascalCase.

package com.alexandr5476.lifetracing.runtime

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.alexandr5476.lifetracing.LifeTracingRuntimeGraph
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.TimerOfferNavigation
import com.alexandr5476.lifetracing.TimerOfferRoute
import com.alexandr5476.lifetracing.TimerOfferVisit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext

private class TimerExplanation(
    val publication: RuntimeCapabilityPublication,
    val window: Any,
    val offer: TimerOffer,
    // Only an explanation awaiting its first composition depends on the probe generation.
    val probedGeneration: Long?,
) {
    var confirming by mutableStateOf(false)
}

@Suppress("TooManyFunctions") // Admission, actions and input share one explanation owner.
private class TimerOfferPresentation(
    private val graph: LifeTracingRuntimeGraph,
    private val authorization: RuntimeAuthorizationController,
    private val opportunity: TimerNotificationOpportunity,
    private val navigation: TimerOfferNavigation,
    private val visit: TimerOfferVisit,
) {
    var explanation by mutableStateOf<TimerExplanation?>(null)
        private set
    var launchFailed by mutableStateOf(false)
        private set

    suspend fun revalidate(
        candidate: TimerOffer?,
        window: Any?,
    ) {
        if (explanation?.let(::ownsModal) == true) return
        retire()
        if (candidate != null && window != null && authorization.pending == null) admit(candidate, window)
    }

    @Suppress("ReturnCount") // Each check retires a different stale boundary before presentation.
    private suspend fun admit(
        candidate: TimerOffer,
        window: Any,
    ) {
        if (!ownsCandidate(candidate, window)) return

        val restored = navigation.wasPresented(visit, candidate)
        val committed = candidate.matchesRuntimeJourney(visit)
        val semantic = if (restored || committed) null else graph.coordinator.semanticGeneration.value
        if (semantic != null) {
            val sequence = (visit.route as? TimerOfferRoute.Expanded)?.id
            if (!graph.hasCurrentTimer(sequence)) return
        }
        coroutineContext.ensureActive()
        if (!ownsAdmission(candidate, window, semantic)) return

        val expected = authorization.prepareContextualNotification() ?: return
        if (!ownsAdmission(candidate, window, semantic) || expected.facts.contextualInspectionUnknown) return
        if (expected.facts.notificationRequestRoute == NotificationRequestRoute.REQUEST) {
            explanation = TimerExplanation(expected, window, candidate, semantic)
        } else {
            settle()
        }
    }

    fun mount(presented: TimerExplanation) {
        if (explanation !== presented) return
        if (!ownsModal(presented)) {
            retire()
            return
        }
        navigation.rememberPresentation(visit, presented.offer.id)
        visit.coverInput(presented)
    }

    fun dismiss(presented: TimerExplanation) {
        if (canAct(presented)) settle()
    }

    fun confirm(presented: TimerExplanation) {
        if (canAct(presented)) presented.confirming = true
    }

    fun submit(confirmed: TimerExplanation) {
        if (!confirmed.confirming || !ownsModal(confirmed) || !visit.ownsInput(confirmed)) return
        when (authorization.invokeContextualNotification(confirmed.publication) { ownsModal(confirmed) }) {
            ContextualNotificationResult.SUBMITTED, ContextualNotificationResult.INAPPLICABLE -> settle()
            ContextualNotificationResult.RETIRED -> retire()
            ContextualNotificationResult.FAILED -> {
                launchFailed = true
                retire()
            }
        }
    }

    private fun retire() {
        explanation?.let(visit::releaseInput)
        explanation = null
    }

    private fun settle() {
        opportunity.settle(graph.scope)
        retire()
    }

    private fun canAct(presented: TimerExplanation): Boolean =
        !presented.confirming && visit.ownsInput(presented) && ownsModal(presented)

    fun ownsModal(presented: TimerExplanation): Boolean =
        explanation === presented &&
            authorization.ownsContextualRequest(presented.publication, presented.window) &&
            if (visit.ownsInput(presented)) {
                ownsCandidate(presented.offer, presented.window)
            } else {
                ownsAdmission(presented.offer, presented.window, presented.probedGeneration)
            }

    private fun ownsCandidate(
        candidate: TimerOffer,
        window: Any,
    ): Boolean =
        navigation.ownsRuntime(visit) &&
            authorization.ownsContextualWindow(window) &&
            !opportunity.settlementInProgress.value &&
            opportunity.state.value?.id == candidate.id

    private fun ownsAdmission(
        candidate: TimerOffer,
        window: Any,
        semantic: Long?,
    ): Boolean =
        ownsCandidate(candidate, window) &&
            opportunity.state.value === candidate &&
            (semantic == null || graph.coordinator.semanticGeneration.value == semantic)
}

private fun TimerOffer.matchesRuntimeJourney(visit: TimerOfferVisit): Boolean =
    id == visit.acceptedOfferId ||
        (
            foregroundJourney == visit.journey &&
                (visit.route as? TimerOfferRoute.Expanded)?.let { it.id == start?.sequenceExecutionId } != false
        )

@Composable
internal fun TimerNotificationOfferHost(
    graph: LifeTracingRuntimeGraph,
    authorization: RuntimeAuthorizationController,
    navigation: TimerOfferNavigation,
    visit: TimerOfferVisit,
) {
    val opportunity = graph.timerNotificationOpportunity ?: return
    val window by authorization.contextualWindowReady.collectAsState()
    LaunchedEffect(authorization, window) {
        if (window != null) graph.scope.launch(Dispatchers.IO) { opportunity.restore() }
    }
    if (visit.route !is TimerOfferRoute.Expanded && visit.route != TimerOfferRoute.Daily) return

    val offer by opportunity.state.collectAsState()
    val settling by opportunity.settlementInProgress.collectAsState()
    val publication by authorization.state.collectAsState()
    val semantic by graph.coordinator.semanticGeneration.collectAsState()
    val presentation =
        remember(visit, authorization) { TimerOfferPresentation(graph, authorization, opportunity, navigation, visit) }
    val bridged = visit.acceptedOfferId
    LaunchedEffect(
        presentation,
        offer,
        window,
        semantic,
        bridged,
        publication?.busy,
        publication?.contextualRequestOwner,
        publication?.facts,
        settling,
    ) {
        presentation.revalidate(offer, window)
    }

    val presented = presentation.explanation?.takeIf(presentation::ownsModal)
    if (presented != null) {
        key(presented) {
            val confirming = presented.confirming
            LaunchedEffect(confirming) {
                if (!confirming) return@LaunchedEffect
                withFrameNanos { }
                presentation.submit(presented)
            }
            TimerNotificationExplanation(
                launchFailed = presentation.launchFailed,
                actionsEnabled = !confirming,
                onDismiss = { presentation.dismiss(presented) },
                onConfirm = { presentation.confirm(presented) },
            )
            DisposableEffect(presented) {
                presentation.mount(presented)
                onDispose { visit.releaseInput(presented) }
            }
        }
    }
}

/** Also sees pointer streams whose initial hit was before the modal became visible. */
@Composable
internal fun Modifier.timerOfferInputBoundary(
    covered: Boolean,
    navigation: TimerOfferNavigation,
): Modifier {
    var currentNavigation by remember { mutableStateOf(navigation, referentialEqualityPolicy()) }
    SideEffect { currentNavigation = navigation }
    val blocksInput = { currentNavigation.visit.blockingInput }
    val input =
        pointerInput(Unit) {
            awaitPointerEventScope {
                var admitsGesture: (() -> Boolean)? = null
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (admitsGesture == null && event.changes.any { it.pressed }) {
                        val owner = currentNavigation
                        val visit = owner.visit
                        admitsGesture = visit.inputAdmission { currentNavigation === owner && owner.owns(visit) }
                    }
                    if (blocksInput() || admitsGesture?.invoke() == false) event.changes.forEach { it.consume() }
                    if (event.changes.none { it.pressed }) admitsGesture = null
                }
            }
        }.onPreviewKeyEvent { blocksInput() }
            .focusProperties { onEnter = { if (blocksInput()) cancelFocusChange() } }
            .focusGroup()
    return if (covered) input.clearAndSetSemantics { hideFromAccessibility() } else input
}

@Composable
private fun TimerNotificationExplanation(
    launchFailed: Boolean,
    actionsEnabled: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val dismiss = rememberUpdatedState(onDismiss)
    val title = stringResource(R.string.timer_notification_title)
    BackHandler(onBack = onDismiss)
    // Keep the explanation in the Activity window so a replaced Activity can recover native input focus.
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .matchParentSize()
                .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f))
                .pointerInput(Unit) { detectTapGestures { dismiss.value() } },
        )
        Surface(
            modifier =
                Modifier
                    .safeDrawingPadding()
                    .padding(24.dp)
                    .widthIn(min = 280.dp, max = 560.dp)
                    .testTag("timer_notification_explanation")
                    .semantics { paneTitle = title }
                    .onPreviewKeyEvent {
                        if (it.key != Key.Escape) {
                            false
                        } else {
                            if (it.type == KeyEventType.KeyUp) dismiss.value()
                            true
                        }
                    }.focusProperties { onExit = { cancelFocusChange() } }
                    .focusGroup(),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                TimerExplanationText(
                    title,
                    launchFailed,
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                )
                TimerExplanationActions(actionsEnabled, onDismiss, onConfirm)
            }
        }
    }
}

@Composable
private fun TimerExplanationText(
    title: String,
    launchFailed: Boolean,
    modifier: Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.timer_notification_body), style = MaterialTheme.typography.bodyMedium)
        if (launchFailed) Text(stringResource(R.string.settings_notification_request_failed))
    }
}

@Composable
private fun TimerExplanationActions(
    enabled: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val declineFocus = remember { FocusRequester() }
    val allowFocus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(keyboard, focused, enabled) {
        if (focused && enabled) {
            if (keyboard) declineFocus.requestFocus() else focusManager.clearFocus(force = true)
        }
    }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
        TextButton(
            onClick = onDismiss,
            enabled = enabled,
            modifier =
                Modifier
                    .testTag("timer_notification_decline")
                    .focusRequester(declineFocus)
                    .focusProperties {
                        next = allowFocus
                        previous = allowFocus
                    },
        ) {
            Text(stringResource(R.string.timer_notification_decline))
        }
        TextButton(
            onClick = onConfirm,
            enabled = enabled,
            modifier =
                Modifier
                    .testTag("timer_notification_allow")
                    .focusRequester(allowFocus)
                    .focusProperties {
                        next = declineFocus
                        previous = declineFocus
                    },
        ) {
            Text(stringResource(R.string.timer_notification_allow))
        }
    }
}
