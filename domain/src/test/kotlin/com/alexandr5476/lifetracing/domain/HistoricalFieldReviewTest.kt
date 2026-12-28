package com.alexandr5476.lifetracing.domain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class HistoricalFieldReviewTest {
    private val amount =
        ActivityFieldDraft(
            DraftIdentity.New("n"),
            0,
            "Count",
            CustomFieldType.NUMBER,
            defaultNumberScaled = 0L,
        )
    private val color =
        ActivityFieldDraft(
            DraftIdentity.New("c"),
            1,
            "Color",
            CustomFieldType.CATEGORY,
            defaultCategoryOption = DraftIdentity.New("blue"),
            categoryOptions = listOf(ActivityCategoryOptionDraft(DraftIdentity.New("blue"), 0, "Blue")),
        )
    private val note =
        ActivityFieldDraft(
            DraftIdentity.New("t"),
            2,
            "Note",
            CustomFieldType.TEXT,
            defaultText = "reviewed",
        )
    private val missing = amount.copy(identity = DraftIdentity.New("missing"), position = 3, defaultNumberScaled = null)
    private val review =
        HistoricalFieldReview(
            ActivityTemplateId("source"),
            1,
            "Walk",
            listOf(amount, color, note, missing),
            2,
            "version",
        )

    @Test
    fun explicitChoiceRequiredForEveryNewDefaultIncludingZeroButNeverForUnconfiguredValues() {
        assertEquals(listOf(amount, color, note), review.defaults)
        val choices = mapOf("c" to false, "t" to true, "n" to true)
        HistoricalFieldDecision(review, choices)
        for (invalid in listOf(choices - "n", choices + ("missing" to true), choices - "c" + ("renamed" to false))) {
            assertThrows(IllegalArgumentException::class.java) { HistoricalFieldDecision(review, invalid) }
        }
    }

    @Test
    fun staleOrIrrelevantReviewCannotTargetAnExistingFieldOrAnEmptyScope() {
        val existing = amount.copy(identity = DraftIdentity.Existing(ActivityTemplateFieldId("n")))
        assertThrows(IllegalArgumentException::class.java) { review.copy(addedFields = listOf(existing, note)) }
        assertThrows(IllegalArgumentException::class.java) { review.copy(executionCount = 0) }
        assertThrows(IllegalArgumentException::class.java) { review.copy(addedFields = listOf(missing)) }
    }
}
