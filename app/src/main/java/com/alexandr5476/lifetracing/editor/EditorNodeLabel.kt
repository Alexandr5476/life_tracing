package com.alexandr5476.lifetracing.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import com.alexandr5476.lifetracing.R
import com.alexandr5476.lifetracing.domain.ActivityStepDraft
import com.alexandr5476.lifetracing.domain.ActivityTemplateId
import com.alexandr5476.lifetracing.domain.ActivityTemplateSourceStatus
import com.alexandr5476.lifetracing.domain.DraftIdentity
import com.alexandr5476.lifetracing.domain.SequenceNodeDraft
import com.alexandr5476.lifetracing.domain.SequenceNodeId
import com.alexandr5476.lifetracing.domain.SequenceTemplateDraft
import com.alexandr5476.lifetracing.domain.StepActivityDraft
import com.alexandr5476.lifetracing.domain.TemplateChoice
import com.alexandr5476.lifetracing.ui.DisplayValue

internal data class EditorNodeLabel(
    val name: String,
    val label: DisplayValue,
)

internal typealias EditorNodeLabels = Map<DraftIdentity<SequenceNodeId>, EditorNodeLabel>

/** Computed once per draft presentation, with O(1) row/context lookup during traversal. */
@Composable
internal fun sequenceManipulationContexts(
    draft: SequenceTemplateDraft,
    choices: Map<ActivityTemplateId, TemplateChoice>,
    sources: Map<ActivityTemplateId, ActivityTemplateSourceStatus>,
): EditorNodeLabels {
    val resources = LocalResources.current
    val configuration = LocalConfiguration.current
    return remember(draft.nodes, choices, sources, resources, configuration) {
        buildMap {
            fun stepName(step: ActivityStepDraft): String {
                val pending = step.activity as? StepActivityDraft.FromTemplate
                return step.activity.displayName(sources, choices[pending?.templateId])
                    ?: resources.getString(R.string.sequence_editor_unavailable_activity)
            }

            fun label(
                name: String,
                path: String,
                spoken: String,
            ): EditorNodeLabel {
                val short = resources.getString(R.string.sequence_manipulation_indexed, path, name)
                return EditorNodeLabel(name, DisplayValue(short, spoken))
            }
            draft.nodes.forEach { node ->
                val index = node.position + 1
                when (node) {
                    is SequenceNodeDraft.Step -> {
                        val name = stepName(node.value)
                        val spoken = resources.getString(R.string.sequence_manipulation_top_step, name, index)
                        put(node.identity, label(name, index.toString(), spoken))
                    }
                    is SequenceNodeDraft.Repeat -> {
                        val repeat = resources.getString(R.string.sequence_editor_repeat_label, node.value.repeatCount)
                        val parent =
                            resources.getString(R.string.sequence_manipulation_repeat, node.value.repeatCount, index)
                        put(node.identity, label(repeat, index.toString(), parent))
                        node.value.children.forEach { child ->
                            val name = stepName(child)
                            val number = child.position + 1
                            val spoken = resources.getString(R.string.sequence_manipulation_child, name, number, parent)
                            put(child.identity, label(name, "$index.$number", spoken))
                        }
                    }
                }
            }
        }
    }
}
