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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.alexandr5476.lifetracing.LifeTracingRuntimeGraph
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.TimerOfferRoute
import com.alexandr5476.lifetracing.domain.SequenceExecutionId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

@Composable
internal fun TimerNotificationOfferHost(
    graph: LifeTracingRuntimeGraph,
    authorization: RuntimeAuthorizationController,
    route: TimerOfferRoute?,
    onExplanationVisibilityChanged: (Boolean) -> Unit,
    ownsRoute: () -> Boolean,
) {
    val opportunity = graph.timerNotificationOpportunity ?: return
    DisposableEffect(authorization) {
        onDispose { authorization.timerJourney = null }
    }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val resumed = lifecycle.isAtLeast(Lifecycle.State.RESUMED)
    val foreground by authorization.contextualWindowReady.collectAsState()
    val journey = if (route != null) rememberSaveable { UUID.randomUUID().toString() } else null
    SideEffect { authorization.timerJourney = journey.takeIf { foreground } }
    LaunchedEffect(authorization, foreground) {
        if (foreground) graph.scope.launch { opportunity.restore() }
    }
    if (journey != null && route != TimerOfferRoute.Setup) {
        RuntimeTimerOffer(
            graph,
            authorization,
            opportunity,
            journey,
            (route as? TimerOfferRoute.Expanded)?.id,
            resumed = resumed,
            foreground = foreground,
            ownsRoute = ownsRoute,
            onExplanationVisibilityChanged = onExplanationVisibilityChanged,
        )
    }
}

private class TimerExplanation(
    val publication: RuntimeCapabilityPublication,
)

private class TimerOfferPresentation(
    private val graph: LifeTracingRuntimeGraph,
    private val opportunity: TimerNotificationOpportunity,
) {
    var active = true
    var explanation by mutableStateOf<TimerExplanation?>(null)
    var confirming by mutableStateOf<TimerExplanation?>(null)
        private set
    var launchFailed by mutableStateOf(false)
        private set
    var settled by mutableStateOf(false)
        private set

    fun finish() {
        settled = true
        explanation = null
        opportunity.handled()
        graph.scope.launch { opportunity.restore() }
    }

    fun confirm(presented: TimerExplanation) {
        confirming = presented
        explanation = null
    }

    fun leaveForeground() {
        explanation = null
        confirming = null
    }

    fun canAct(
        presented: TimerExplanation,
        authorization: RuntimeAuthorizationController,
        ownsPresentation: () -> Boolean,
    ): Boolean = explanation === presented && ownsPresentation() && authorization.ownsContextualInteraction()

    fun attemptLaunch(
        authorization: RuntimeAuthorizationController,
        ownsPresentation: () -> Boolean,
        confirmed: TimerExplanation,
    ) {
        // Revalidate foreground admission after closing the explanation and before handing the action to Android.
        when (authorization.invokeContextualNotification(confirmed.publication, ownsPresentation)) {
            ContextualNotificationResult.SUBMITTED, ContextualNotificationResult.INAPPLICABLE -> finish()
            ContextualNotificationResult.RETIRED -> Unit
            ContextualNotificationResult.FAILED -> launchFailed = true
        }
        confirming = null
    }

    suspend fun presentWhenEligible(
        authorization: RuntimeAuthorizationController,
        ownsPresentation: () -> Boolean,
        matchesRuntime: suspend () -> Boolean,
    ) {
        if (explanation == null && matchesRuntime() && ownsPresentation()) {
            val expected = authorization.prepareContextualNotification() ?: return
            when {
                expected.facts.notificationRequestRoute == NotificationRequestRoute.REQUEST ->
                    explanation = TimerExplanation(expected)
                !expected.facts.contextualInspectionUnknown -> finish()
            }
        }
    }
}

private suspend fun TimerOffer.matchesRuntimeJourney(
    graph: LifeTracingRuntimeGraph,
    journey: String,
    expandedSequence: SequenceExecutionId?,
): Boolean {
    val acceptedHere =
        foregroundJourney == journey && (expandedSequence == null || start?.sequenceExecutionId == expandedSequence)
    return acceptedHere || graph.hasCurrentTimer(expandedSequence)
}

@Composable
@Suppress("LongParameterList") // The foreground route and the Activity each supply ownership.
private fun RuntimeTimerOffer(
    graph: LifeTracingRuntimeGraph,
    authorization: RuntimeAuthorizationController,
    opportunity: TimerNotificationOpportunity,
    journey: String,
    expandedSequence: SequenceExecutionId?,
    resumed: Boolean,
    foreground: Boolean,
    ownsRoute: () -> Boolean,
    onExplanationVisibilityChanged: (Boolean) -> Unit,
) {
    val offer by opportunity.state.collectAsState()
    val publication by authorization.state.collectAsState()
    val presentation = remember(expandedSequence, authorization) { TimerOfferPresentation(graph, opportunity) }
    DisposableEffect(presentation) {
        onDispose { presentation.active = false }
    }
    val ownsPresentation = { presentation.active && ownsRoute() }

    LaunchedEffect(presentation, resumed) {
        if (!resumed) presentation.leaveForeground()
    }

    LaunchedEffect(presentation, offer, foreground, publication?.busy, presentation.confirming) {
        val candidate = offer ?: return@LaunchedEffect
        if (!foreground || presentation.settled || !ownsPresentation()) return@LaunchedEffect
        // The canonical lookup may suspend on IO. Authorization and presentation belong to the Activity's main thread.
        withContext(Dispatchers.Main.immediate) {
            val confirmed = presentation.confirming
            if (confirmed != null) {
                presentation.attemptLaunch(authorization, ownsPresentation, confirmed)
            } else if (publication?.busy != true) {
                presentation.presentWhenEligible(authorization, ownsPresentation) {
                    candidate.matchesRuntimeJourney(graph, journey, expandedSequence)
                }
            }
        }
    }

    if (offer != null && publication?.busy != true) {
        RenderTimerExplanation(presentation, authorization, ownsPresentation, onExplanationVisibilityChanged)
    }
}

@Composable
private fun RenderTimerExplanation(
    presentation: TimerOfferPresentation,
    authorization: RuntimeAuthorizationController,
    ownsPresentation: () -> Boolean,
    onExplanationVisibilityChanged: (Boolean) -> Unit,
) {
    val presented = presentation.explanation ?: return
    val window = LocalWindowInfo.current

    fun canAct() = window.isWindowFocused && presentation.canAct(presented, authorization, ownsPresentation)

    DisposableEffect(onExplanationVisibilityChanged) {
        onExplanationVisibilityChanged(true)
        onDispose { onExplanationVisibilityChanged(false) }
    }

    TimerNotificationExplanation(
        launchFailed = presentation.launchFailed,
        onDismiss = { if (canAct()) presentation.finish() },
        onConfirm = { if (canAct()) presentation.confirm(presented) },
    )
}

@Composable
private fun TimerNotificationExplanation(
    launchFailed: Boolean,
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
                    .focusProperties { onExit = { cancelFocusChange() } }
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
                TimerExplanationActions(onDismiss, onConfirm)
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
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val declineFocus = remember { FocusRequester() }
    val keyboard = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(keyboard, focused) {
        if (keyboard && focused) declineFocus.requestFocus()
    }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
        TextButton(
            onClick = onDismiss,
            modifier = Modifier.testTag("timer_notification_decline").focusRequester(declineFocus),
        ) {
            Text(stringResource(R.string.timer_notification_decline))
        }
        TextButton(onClick = onConfirm, modifier = Modifier.testTag("timer_notification_allow")) {
            Text(stringResource(R.string.timer_notification_allow))
        }
    }
}
