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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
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
import kotlinx.coroutines.launch

@Composable
internal fun TimerNotificationOfferHost(
    graph: LifeTracingRuntimeGraph,
    authorization: RuntimeAuthorizationController,
    navigation: TimerOfferNavigation,
    visit: TimerOfferVisit,
    onCurrentDay: Boolean,
) {
    val opportunity = graph.timerNotificationOpportunity ?: return
    val window by authorization.contextualWindowReady.collectAsState()
    LaunchedEffect(authorization, window) {
        if (window != null) graph.scope.launch(Dispatchers.IO) { opportunity.restore() }
    }
    if (visit.route is TimerOfferRoute.Expanded || (visit.route == TimerOfferRoute.Daily && onCurrentDay)) {
        RuntimeTimerOffer(graph, authorization, opportunity, navigation, visit, window)
    }
}

private class TimerExplanation(
    val publication: RuntimeCapabilityPublication,
    val window: Any,
    val offerId: String,
)

private class TimerOfferPresentation(
    private val graph: LifeTracingRuntimeGraph,
    private val authorization: RuntimeAuthorizationController,
    private val opportunity: TimerNotificationOpportunity,
    private val navigation: TimerOfferNavigation,
    private val visit: TimerOfferVisit,
) {
    private var active = true
    var explanation by mutableStateOf<TimerExplanation?>(null)
        private set
    var confirming by mutableStateOf<TimerExplanation?>(null)
        private set
    var launchFailed by mutableStateOf(false)
        private set

    fun dispose() {
        active = false
        retire()
    }

    suspend fun admit(
        candidate: TimerOffer,
        window: Any?,
        semantic: Long,
    ) {
        if (!ownsForeground(window) || opportunity.settlementInProgress.value || navigation.admitted(candidate)) return
        val acceptedHere = candidate.matchesRuntimeJourney(visit)
        val sequence = (visit.route as? TimerOfferRoute.Expanded)?.id
        if (acceptedHere || graph.hasCurrentTimer(sequence)) {
            val ownsRuntimeRead = acceptedHere || graph.coordinator.semanticGeneration.value == semantic
            if (ownsRuntimeRead && ownsForeground(window) && opportunity.state.value === candidate) {
                navigation.rememberAdmission(visit, candidate)
            }
        }
    }

    fun revalidate(window: Any?) {
        val candidate = opportunity.state.value
        if (window == null || candidate == null || !ownsForeground(window)) {
            retire()
            return
        }
        if (!navigation.admitted(candidate)) {
            retire()
            return
        }
        if (!opportunity.settlementInProgress.value && confirming == null) {
            val expected = authorization.prepareContextualNotification()
            val current =
                explanation?.let {
                    authorization.ownsContextualRequest(it.publication, it.window)
                } == true
            when {
                expected == null || expected.facts.contextualInspectionUnknown -> retire()
                expected.facts.notificationRequestRoute != NotificationRequestRoute.REQUEST -> {
                    opportunity.settle(graph.scope)
                }
                !current -> {
                    visit.blockInput(true)
                    explanation = TimerExplanation(expected, window, candidate.id)
                }
            }
        }
    }

    fun dismiss(presented: TimerExplanation) {
        if (canAct(presented)) opportunity.settle(graph.scope)
    }

    fun confirm(presented: TimerExplanation) {
        if (canAct(presented)) confirming = presented
    }

    fun submit(confirmed: TimerExplanation) {
        val result =
            authorization.invokeContextualNotification(confirmed.publication) {
                confirming === confirmed && ownsUnsettledOffer(confirmed)
            }
        if (result == ContextualNotificationResult.SUBMITTED || result == ContextualNotificationResult.INAPPLICABLE) {
            opportunity.settle(graph.scope)
        }
        if (result == ContextualNotificationResult.FAILED) launchFailed = true
        confirming = null
    }

    private fun retire() {
        explanation = null
        confirming = null
        visit.blockInput(false)
    }

    private fun canAct(presented: TimerExplanation): Boolean {
        val idleExplanation = explanation === presented && confirming == null
        return idleExplanation &&
            ownsUnsettledOffer(presented) &&
            authorization.ownsContextualRequest(presented.publication, presented.window)
    }

    private fun ownsUnsettledOffer(presented: TimerExplanation): Boolean =
        ownsForeground(presented.window) &&
            !opportunity.settlementInProgress.value &&
            opportunity.state.value?.id == presented.offerId

    private fun ownsForeground(window: Any?): Boolean =
        window?.let { active && navigation.ownsRuntime(visit) && authorization.ownsContextualWindow(it) } == true
}

private fun TimerOffer.matchesRuntimeJourney(visit: TimerOfferVisit): Boolean =
    id == visit.acceptedOfferId ||
        (
            foregroundJourney == visit.journey &&
                (visit.route as? TimerOfferRoute.Expanded)?.let { it.id == start?.sequenceExecutionId } != false
        )

@Composable
@Suppress("LongParameterList") // Eligibility, capability and confirmation have separate effect lifetimes.
private fun RuntimeTimerOffer(
    graph: LifeTracingRuntimeGraph,
    authorization: RuntimeAuthorizationController,
    opportunity: TimerNotificationOpportunity,
    navigation: TimerOfferNavigation,
    visit: TimerOfferVisit,
    window: Any?,
) {
    val offer by opportunity.state.collectAsState()
    val settling by opportunity.settlementInProgress.collectAsState()
    val publication by authorization.state.collectAsState()
    val semantic by graph.coordinator.semanticGeneration.collectAsState()
    val presentation =
        remember(visit, authorization) { TimerOfferPresentation(graph, authorization, opportunity, navigation, visit) }
    DisposableEffect(presentation) { onDispose(presentation::dispose) }

    val bridged = visit.acceptedOfferId
    LaunchedEffect(presentation, offer, window, semantic, bridged) {
        offer?.let { presentation.admit(it, window, semantic) }
    }

    val eligible = offer?.let(navigation::admitted) == true
    val confirmed = presentation.confirming
    LaunchedEffect(
        presentation,
        eligible,
        window,
        publication?.busy,
        publication?.contextualRequestOwner,
        publication?.facts,
        confirmed,
        settling,
    ) {
        presentation.revalidate(window)
    }

    LaunchedEffect(presentation, confirmed) {
        if (confirmed != null) {
            withFrameNanos { }
            presentation.submit(confirmed)
        }
    }

    val presented = presentation.explanation ?: return
    val requestOwner = presented.publication.contextualRequestOwner
    val offersRequest = settling || publication?.contextualRequestOwner === requestOwner
    if (eligible && offersRequest && window === presented.window) {
        key(presented) {
            TimerNotificationExplanation(
                launchFailed = presentation.launchFailed,
                actionsEnabled = !settling && confirmed == null,
                onDismiss = { presentation.dismiss(presented) },
                onConfirm = { presentation.confirm(presented) },
            )
        }
    }
}

/** Also sees pointer streams whose initial hit was before the modal became visible. */
internal fun Modifier.timerOfferInputBoundary(
    covered: Boolean,
    blocksInput: () -> Boolean,
): Modifier {
    val input =
        pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (blocksInput()) event.changes.forEach { it.consume() }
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
