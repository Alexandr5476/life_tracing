package com.alexandr5476.lifetracing.launcher

import com.alexandr5476.lifetracing.domain.ActivityTemplateDraft
import com.alexandr5476.lifetracing.domain.SequenceTemplateDraft
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.domain.firstEffectiveStep
import java.time.Duration

internal sealed interface AuthoredLaunch {
    val name: String
    val isLive: Boolean
    val countdown: Duration
    val saveToLibrary: Boolean

    data class Activity(
        val draft: ActivityTemplateDraft,
        override val saveToLibrary: Boolean,
    ) : AuthoredLaunch {
        override val name get() = draft.name
        override val isLive get() = draft.timeTrackingMode != TimeTrackingMode.NO_LIVE_TRACKING
        override val countdown get() = if (isLive) draft.settings.startCountdown else Duration.ZERO
    }

    data class Sequence(
        val draft: SequenceTemplateDraft,
        override val saveToLibrary: Boolean,
    ) : AuthoredLaunch {
        override val name get() = draft.name
        override val isLive = true
        override val countdown: Duration
            get() {
                val first = requireNotNull(draft.firstEffectiveStep()) { "An empty Sequence cannot launch" }
                return first.overrides.startCountdown ?: draft.settings.sequenceStartCountdown
            }
    }
}
