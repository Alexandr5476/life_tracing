package com.alexandr5476.lifetracing.domain

enum class GroupRestriction { TOO_FEW, CROSSING, DUPLICATE, DEPTH, NON_CONTIGUOUS }

object GroupComposition {
    private const val MAX_DEPTH = 3

    fun restriction(
        size: Int,
        paths: Collection<List<CompletedActivityGroup>>,
    ): GroupRestriction? {
        val counts =
            paths
                .asSequence()
                .flatten()
                .groupingBy { it }
                .eachCount()
        val invalid =
            counts.firstNotNullOfOrNull { (group, count) ->
                when {
                    count == size && count == group.memberCount -> GroupRestriction.DUPLICATE
                    count != size && count != group.memberCount -> GroupRestriction.CROSSING
                    else -> null
                }
            }
        return when {
            size < 2 -> GroupRestriction.TOO_FEW
            invalid != null -> invalid
            paths.any { it.size >= MAX_DEPTH } -> GroupRestriction.DEPTH
            else -> null
        }
    }
}

/** Temporary field identities belong to the editor only. Nothing is written before group confirmation. */
data class GroupActivityDraft(
    val snapshot: ActivityConfigSnapshot,
    val creation: ActivityTemplateDraft? = null,
    val comment: String? = snapshot.shortComment,
    val values: List<ActivityExecutionFieldValue> = snapshot.materializedDefaults(),
    val saveToLibrary: Boolean = true,
) {
    fun actualsFor(frozen: ActivityConfigSnapshot): List<ActivityExecutionFieldValue> {
        ActivityExecutionValidator.requireValidValues(values, snapshot)
        val creating = creation != null
        require(creating == (snapshot.sourceTemplateId == null))
        if (!creating) {
            require(
                snapshot.sourceTemplateId == frozen.sourceTemplateId &&
                    snapshot.sourceRevision == frozen.sourceRevision,
            )
        }
        val byId = snapshot.fields.associateBy { it.id }
        // A new draft and its freshly materialized template share the same ordered field/option list.
        // For existing objects, only stable source IDs are authoritative.
        val targets =
            if (creating) {
                require(snapshot.fields.size == frozen.fields.size)
                snapshot.fields.zip(frozen.fields).associate { (from, to) -> from.id to to }
            } else {
                val sources = frozen.fields.associateBy { requireNotNull(it.sourceFieldId) }
                snapshot.fields.associate { it.id to sources.getValue(requireNotNull(it.sourceFieldId)) }
            }
        return values
            .map { value ->
                val field = targets.getValue(value.snapshotFieldId)
                when (value) {
                    is NumberExecutionValue -> value.copy(snapshotFieldId = field.id)
                    is TextExecutionValue -> value.copy(snapshotFieldId = field.id)
                    is CategoryExecutionValue -> {
                        val options = byId.getValue(value.snapshotFieldId).categoryOptions
                        val selected = options.single { it.id == value.optionId }
                        val option =
                            if (creating) {
                                field.categoryOptions[options.indexOf(selected)]
                            } else {
                                field.categoryOptions.single {
                                    it.sourceOptionId ==
                                        requireNotNull(selected.sourceOptionId)
                                }
                            }
                        CategoryExecutionValue(field.id, option.id)
                    }
                }
            }.also { ActivityExecutionValidator.requireValidValues(it, frozen) }
    }
}
