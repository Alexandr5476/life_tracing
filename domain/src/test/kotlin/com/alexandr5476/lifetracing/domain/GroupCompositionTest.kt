package com.alexandr5476.lifetracing.domain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.time.Instant

class GroupCompositionTest {
    private val start = Instant.parse("2026-09-15T07:00:00.001Z")

    private fun group(
        id: String,
        size: Int,
    ) = CompletedActivityGroup(id, "Walk", start, start.plusSeconds(100), size)

    @Test
    fun rangeCanNestWithinOrContainWholeGroupsButCannotCrossOrDuplicateThem() {
        val inner = group("one", 2)
        val outer = group("two", 5)
        val paired = listOf(outer, inner)
        val onlyOuter = listOf(outer)

        assertEquals(GroupRestriction.TOO_FEW, GroupComposition.restriction(1, listOf(paired)))
        assertEquals(GroupRestriction.DUPLICATE, GroupComposition.restriction(2, listOf(paired, paired)))
        assertEquals(GroupRestriction.CROSSING, GroupComposition.restriction(2, listOf(paired, onlyOuter)))
        assertNull(GroupComposition.restriction(3, listOf(paired, paired, onlyOuter)))
        assertNull(GroupComposition.restriction(2, listOf(onlyOuter, onlyOuter)))
        assertNull(GroupComposition.restriction(3, listOf(listOf(inner), listOf(inner), emptyList())))
        val full = listOf(group("three", 6)) + paired
        assertEquals(GroupRestriction.DEPTH, GroupComposition.restriction(3, listOf(full, full, full.dropLast(1))))
    }

    @Test
    fun actualsOfAnExistingSourceFollowFieldAndOptionIdentityEvenWithReorderedHomonyms() {
        val draft = snapshot("editor")
        val choice = draft.fields[2]
        val selected = choice.categoryOptions[1]
        val group =
            GroupActivityDraft(
                draft,
                values =
                    listOf(
                        NumberExecutionValue(draft.fields[0].id, 0L),
                        TextExecutionValue(draft.fields[1].id, "group text"),
                        CategoryExecutionValue(choice.id, selected.id),
                    ),
            )
        val saved = snapshot("saved")
        val category = saved.fields[2]
        val reordered =
            saved.copy(
                fields =
                    listOf(
                        category.copy(
                            position = 0,
                            categoryOptions =
                                category.categoryOptions
                                    .reversed()
                                    .mapIndexed { position, option -> option.copy(position = position) },
                        ),
                        saved.fields[1],
                        saved.fields[0].copy(position = 2),
                    ),
            )
        assertEquals(
            listOf(
                NumberExecutionValue(saved.fields[0].id, 0L),
                TextExecutionValue(saved.fields[1].id, "group text"),
                CategoryExecutionValue(category.id, category.categoryOptions[1].id),
            ),
            group.actualsFor(reordered),
        )
        assertThrows(IllegalArgumentException::class.java) { group.actualsFor(saved.copy(sourceRevision = 2)) }
        assertThrows(IllegalArgumentException::class.java) {
            group.actualsFor(saved.copy(sourceTemplateId = ActivityTemplateId("homonym")))
        }
    }

    @Test
    fun newTemplateMapsProvisionalOptionsByDraftPositionAndRejectsPartialMaterialization() {
        val fields =
            snapshot("new").fields.map { field ->
                field.copy(
                    sourceFieldId = null,
                    categoryOptions = field.categoryOptions.map { it.copy(sourceOptionId = null) },
                )
            }
        val provisional = snapshot("new").copy(fields = fields, sourceTemplateId = null, sourceRevision = null)
        val creating =
            GroupActivityDraft(
                provisional,
                creation = ActivityTemplateDraft("Walk", null, TimeTrackingMode.NO_LIVE_TRACKING, null),
            )
        val target = snapshot("saved")
        assertEquals(
            listOf(
                CategoryExecutionValue(
                    target.fields.last().id,
                    target.fields
                        .last()
                        .categoryOptions
                        .last()
                        .id,
                ),
            ),
            creating.actualsFor(target),
        )
        assertThrows(IllegalArgumentException::class.java) {
            creating.actualsFor(target.copy(fields = target.fields.dropLast(1)))
        }
        assertThrows(IllegalArgumentException::class.java) { creating.copy(creation = null).actualsFor(target) }
    }

    private fun snapshot(key: String): ActivityConfigSnapshot {
        val options =
            (0..1).map { index ->
                ActivitySnapshotCategoryOption(
                    ActivitySnapshotCategoryOptionId("$key-$index"),
                    CategoryOptionId("option-$index"),
                    index,
                    "Same",
                )
            }
        return ActivityConfigSnapshot(
            ActivitySnapshotId(key),
            "Walk",
            null,
            TimeTrackingMode.NO_LIVE_TRACKING,
            null,
            ActivityTemplateId("walk"),
            1,
            StatisticsSeriesId("walk-series"),
            false,
            start,
            fields =
                listOf(
                    ActivitySnapshotField(
                        ActivitySnapshotFieldId("$key-number"),
                        ActivityTemplateFieldId("number"),
                        0,
                        "Count",
                        type = CustomFieldType.NUMBER,
                    ),
                    ActivitySnapshotField(
                        ActivitySnapshotFieldId("$key-text"),
                        ActivityTemplateFieldId("text"),
                        1,
                        "Note",
                        type = CustomFieldType.TEXT,
                    ),
                    ActivitySnapshotField(
                        ActivitySnapshotFieldId("$key-category"),
                        ActivityTemplateFieldId("category"),
                        2,
                        "Route",
                        type = CustomFieldType.CATEGORY,
                        defaultCategoryOptionId = options.last().id,
                        categoryOptions = options,
                    ),
                ),
        )
    }
}
