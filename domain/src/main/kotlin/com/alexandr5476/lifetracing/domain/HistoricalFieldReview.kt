package com.alexandr5476.lifetracing.domain

/** A decision belongs only to this source, draft and set of already completed facts. */
data class HistoricalFieldReview(
    val templateId: ActivityTemplateId,
    val revision: Long,
    val originalName: String,
    val addedFields: List<ActivityFieldDraft>,
    val executionCount: Int,
    val historyVersion: String,
) {
    val defaults: List<ActivityFieldDraft> =
        addedFields.filter {
            it.defaultNumberScaled != null || it.defaultCategoryOption != null || it.defaultText != null
        }

    init {
        require(executionCount > 0 && defaults.isNotEmpty())
        require(addedFields.all { it.identity is DraftIdentity.New })
    }
}

data class HistoricalFieldDecision(
    val review: HistoricalFieldReview,
    val fill: Map<String, Boolean>,
) {
    init {
        require(fill.keys == review.defaults.map { (it.identity as DraftIdentity.New).key }.toSet()) {
            "Every new default needs an explicit decision"
        }
    }
}

class HistoricalFieldChoiceRequired(
    val review: HistoricalFieldReview,
) : IllegalStateException("Choose how new fields apply to completed activities")
