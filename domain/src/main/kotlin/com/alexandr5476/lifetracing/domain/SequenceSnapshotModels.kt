@file:Suppress("CyclomaticComplexMethod", "LongMethod") // Explicit snapshot copying keeps identity remapping visible.

package com.alexandr5476.lifetracing.domain

import java.time.Duration
import java.time.Instant

@JvmInline
value class SequenceSnapshotId(
    val value: String,
)

@JvmInline
value class SequenceSnapshotFieldId(
    val value: String,
)

@JvmInline
value class SequenceSnapshotCategoryOptionId(
    val value: String,
)

@JvmInline
value class SequenceSnapshotNodeId(
    val value: String,
)

data class SequenceSnapshotSettings(
    val autoAdvance: Boolean,
    val sequenceStartCountdown: Duration,
    val beforeEachStepCountdown: Duration,
    val transitionSound: Boolean,
    val transitionVibration: Boolean,
    val keepScreenAwake: Boolean,
    val confirmJump: Boolean,
    val confirmEarlyEnd: Boolean,
    val noLiveTimeAccounting: NoLiveTimeAccounting,
)

data class SequenceSnapshotCategoryOption(
    val id: SequenceSnapshotCategoryOptionId,
    val sourceOptionId: SequenceTemplateCategoryOptionId?,
    val position: Int,
    val labelAtCreation: String,
    val localLabelOverride: String? = null,
)

data class SequenceSnapshotField(
    val id: SequenceSnapshotFieldId,
    val sourceFieldId: SequenceTemplateFieldId?,
    val position: Int,
    val nameAtCreation: String,
    val localNameOverride: String? = null,
    val type: CustomFieldType,
    val unit: String? = null,
    val displayPrecision: Int? = null,
    val defaultNumberScaled: Long? = null,
    val defaultCategoryOptionId: SequenceSnapshotCategoryOptionId? = null,
    val defaultText: String? = null,
    val isMainValue: Boolean = false,
    val categoryOptions: List<SequenceSnapshotCategoryOption> = emptyList(),
)

sealed interface SequenceSnapshotNode {
    val id: SequenceSnapshotNodeId
    val position: Int
}

data class SequenceSnapshotActivityStep(
    override val id: SequenceSnapshotNodeId,
    override val position: Int,
    val activitySnapshotId: ActivitySnapshotId,
    val overrides: SequenceStepOverrides = SequenceStepOverrides(),
) : SequenceSnapshotNode

data class SequenceSnapshotRepeatBlock(
    override val id: SequenceSnapshotNodeId,
    override val position: Int,
    val repeatCount: Int,
    val children: List<SequenceSnapshotActivityStep>,
) : SequenceSnapshotNode

data class SequenceConfigSnapshot(
    val id: SequenceSnapshotId,
    val name: String,
    val shortComment: String?,
    val sourceTemplateId: SequenceTemplateId?,
    val sourceRevision: Long?,
    val statisticsSeriesId: StatisticsSeriesId?,
    val createdAt: Instant,
    val settings: SequenceSnapshotSettings,
    val fields: List<SequenceSnapshotField> = emptyList(),
    val nodes: List<SequenceSnapshotNode> = emptyList(),
)

fun SequenceConfigSnapshot.firstEffectiveStep(): SequenceSnapshotActivityStep? =
    nodes
        .sortedBy(SequenceSnapshotNode::position)
        .firstNotNullOfOrNull { node ->
            when (node) {
                is SequenceSnapshotActivityStep -> node
                is SequenceSnapshotRepeatBlock -> node.children.minByOrNull(SequenceSnapshotActivityStep::position)
            }
        }

object SequenceConfigSnapshotValidator {
    fun requireValid(snapshot: SequenceConfigSnapshot) {
        if (snapshot.sourceTemplateId != null) {
            require(snapshot.sourceRevision != null && snapshot.sourceRevision >= 1) {
                "Source-linked snapshot revision must be at least 1"
            }
            require(snapshot.statisticsSeriesId != null) {
                "Source-linked snapshot must retain its Statistics Series"
            }
        }
        require(
            !snapshot.settings.sequenceStartCountdown.isNegative,
        ) { "Sequence start countdown must not be negative" }
        require(!snapshot.settings.beforeEachStepCountdown.isNegative) { "Before-step countdown must not be negative" }
        require(
            snapshot.fields
                .map(SequenceSnapshotField::id)
                .distinct()
                .size == snapshot.fields.size,
        ) {
            "Sequence snapshot field identities must be unique"
        }
        snapshot.fields.forEach(::requireValidField)
        require(
            snapshot.fields
                .flatMap(SequenceSnapshotField::categoryOptions)
                .map(SequenceSnapshotCategoryOption::id)
                .distinct()
                .size == snapshot.fields.sumOf { it.categoryOptions.size },
        ) {
            "Sequence snapshot option identities must be globally unique"
        }
        require(snapshot.fields.count { it.isMainValue } <= 1) { "Sequence snapshot may have at most one Main Value" }
        requireValidNodes(snapshot.nodes)
    }

    fun requireValid(
        snapshot: SequenceConfigSnapshot,
        activitySnapshotModes: Map<ActivitySnapshotId, TimeTrackingMode>,
    ) {
        requireValid(snapshot)
        snapshot.nodes
            .flatMap { node ->
                when (node) {
                    is SequenceSnapshotActivityStep -> listOf(node)
                    is SequenceSnapshotRepeatBlock -> node.children
                }
            }.forEach { step ->
                val mode =
                    requireNotNull(activitySnapshotModes[step.activitySnapshotId]) {
                        "ActivitySnapshot metadata is missing for Step ${step.id.value}"
                    }
                require(step.overrides.timerZeroBehavior == null || mode == TimeTrackingMode.TIMER) {
                    "Timer zero behavior override requires a TIMER Step"
                }
            }
    }

    fun requireValidField(field: SequenceSnapshotField) {
        require(
            field.categoryOptions
                .map(SequenceSnapshotCategoryOption::id)
                .distinct()
                .size == field.categoryOptions.size,
        ) {
            "Sequence snapshot option identities must be unique"
        }
        when (field.type) {
            CustomFieldType.NUMBER ->
                require(
                    field.defaultCategoryOptionId == null &&
                        field.defaultText == null &&
                        field.categoryOptions.isEmpty(),
                ) { "NUMBER snapshot field has incompatible payload" }
            CustomFieldType.CATEGORY -> {
                require(
                    field.unit == null &&
                        field.displayPrecision == null &&
                        field.defaultNumberScaled == null &&
                        field.defaultText == null,
                ) { "CATEGORY snapshot field has incompatible payload" }
                field.defaultCategoryOptionId?.let { id ->
                    require(
                        field.categoryOptions.any { it.id == id },
                    ) { "Category default must belong to the same snapshot field" }
                }
            }
            CustomFieldType.TEXT ->
                require(
                    field.unit == null &&
                        field.displayPrecision == null &&
                        field.defaultNumberScaled == null &&
                        field.defaultCategoryOptionId == null &&
                        field.categoryOptions.isEmpty(),
                ) { "TEXT snapshot field has incompatible payload" }
        }
        require(
            !field.isMainValue || field.type == CustomFieldType.NUMBER,
        ) { "Main Value must be a NUMBER snapshot field" }
    }

    private fun requireValidNodes(nodes: List<SequenceSnapshotNode>) {
        val all =
            nodes + nodes.filterIsInstance<SequenceSnapshotRepeatBlock>().flatMap(SequenceSnapshotRepeatBlock::children)
        require(all.map(SequenceSnapshotNode::id).distinct().size == all.size) {
            "Sequence snapshot node identities must be unique"
        }
        requireUniquePositions(nodes, "top-level")
        nodes.filterIsInstance<SequenceSnapshotRepeatBlock>().forEach { repeat ->
            require(repeat.repeatCount > 0) { "Repeat count must be positive" }
            requireUniquePositions(repeat.children, "Repeat ${repeat.id.value}")
        }
        all.filterIsInstance<SequenceSnapshotActivityStep>().forEach { step ->
            require(step.overrides.startCountdown?.isNegative != true) { "Step start countdown must not be negative" }
        }
    }

    private fun requireUniquePositions(
        nodes: List<SequenceSnapshotNode>,
        label: String,
    ) {
        require(nodes.map(SequenceSnapshotNode::position).distinct().size == nodes.size) {
            "$label node positions must be unique"
        }
    }
}

class SequenceSnapshotFactory(
    private val nextSnapshotId: () -> SequenceSnapshotId,
    private val nextFieldId: () -> SequenceSnapshotFieldId,
    private val nextOptionId: () -> SequenceSnapshotCategoryOptionId,
    private val nextNodeId: () -> SequenceSnapshotNodeId,
) {
    fun fromTemplate(
        template: SequenceTemplate,
        activitySnapshotModes: Map<ActivitySnapshotId, TimeTrackingMode>,
        createdAt: Instant,
    ): SequenceConfigSnapshot {
        SequenceTemplateValidator.requireValid(template)
        return freeze(
            template.name,
            template.shortComment,
            template.id,
            template.revision,
            template.statisticsSeriesId,
            template.settings,
            template.noLiveTimeAccounting,
            template.fields,
            template.nodes,
            activitySnapshotModes,
            createdAt,
        )
    }

    fun fromDraft(
        draft: SequenceTemplateDraft,
        fields: List<SequenceTemplateField>,
        nodes: List<SequenceNode>,
        activitySnapshotModes: Map<ActivitySnapshotId, TimeTrackingMode>,
        createdAt: Instant,
    ): SequenceConfigSnapshot =
        freeze(
            draft.name,
            draft.shortComment,
            null,
            null,
            null,
            draft.settings,
            draft.noLiveTimeAccounting,
            fields,
            nodes,
            activitySnapshotModes,
            createdAt,
        )

    private fun freezeFields(
        fields: List<SequenceTemplateField>,
        linked: Boolean,
    ): List<SequenceSnapshotField> =
        fields.filter { it.deletedAt == null }.map { field ->
            val activeOptions = field.categoryOptions.filterNot { it.isArchived }
            val options =
                activeOptions.map { option ->
                    SequenceSnapshotCategoryOption(
                        nextOptionId(),
                        option.id.takeIf { linked },
                        option.position,
                        option.label,
                    )
                }
            SequenceSnapshotField(
                id = nextFieldId(),
                sourceFieldId = field.id.takeIf { linked },
                position = field.position,
                nameAtCreation = field.name,
                type = field.type,
                unit = field.unit,
                displayPrecision = field.displayPrecision,
                defaultNumberScaled = field.defaultNumberScaled,
                defaultCategoryOptionId =
                    field.defaultCategoryOptionId?.let { source ->
                        options[activeOptions.indexOfFirst { it.id == source }].id
                    },
                defaultText = field.defaultText,
                isMainValue = field.isMainValue,
                categoryOptions = options,
            )
        }

    @Suppress("LongParameterList")
    private fun freeze(
        name: String,
        shortComment: String?,
        templateId: SequenceTemplateId?,
        revision: Long?,
        seriesId: StatisticsSeriesId?,
        settings: SequenceTemplateSettings,
        accounting: NoLiveTimeAccounting,
        fields: List<SequenceTemplateField>,
        sequenceNodes: List<SequenceNode>,
        activitySnapshotModes: Map<ActivitySnapshotId, TimeTrackingMode>,
        createdAt: Instant,
    ): SequenceConfigSnapshot {
        val nodes =
            sequenceNodes.map { node ->
                when (node) {
                    is ActivityStep ->
                        SequenceSnapshotActivityStep(
                            nextNodeId(),
                            node.position,
                            node.activitySnapshotId,
                            node.overrides,
                        )
                    is SequenceRepeatBlock -> {
                        val repeatId = nextNodeId()
                        SequenceSnapshotRepeatBlock(
                            repeatId,
                            node.position,
                            node.repeatCount,
                            node.children.map { step ->
                                SequenceSnapshotActivityStep(
                                    nextNodeId(),
                                    step.position,
                                    step.activitySnapshotId,
                                    step.overrides,
                                )
                            },
                        )
                    }
                }
            }
        return SequenceConfigSnapshot(
            nextSnapshotId(),
            name,
            shortComment,
            templateId,
            revision,
            seriesId,
            createdAt,
            SequenceSnapshotSettings(
                settings.autoAdvance,
                settings.sequenceStartCountdown,
                settings.beforeEachStepCountdown,
                settings.transitionSound,
                settings.transitionVibration,
                settings.keepScreenAwake,
                settings.confirmJump,
                settings.confirmEarlyEnd,
                accounting,
            ),
            freezeFields(fields, templateId != null),
            nodes,
        ).also { snapshot ->
            SequenceConfigSnapshotValidator.requireValid(snapshot, activitySnapshotModes)
        }
    }
}

object SequenceSnapshotDisplayResolver {
    fun fieldName(
        field: SequenceSnapshotField,
        currentSourceName: String?,
    ): String = field.localNameOverride ?: currentSourceName ?: field.nameAtCreation

    fun optionLabel(
        option: SequenceSnapshotCategoryOption,
        currentSourceLabel: String?,
    ): String = option.localLabelOverride ?: currentSourceLabel ?: option.labelAtCreation
}
