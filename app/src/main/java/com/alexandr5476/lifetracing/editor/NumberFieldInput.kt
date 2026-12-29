package com.alexandr5476.lifetracing.editor

import com.alexandr5476.lifetracing.launcher.formatLauncherNumber
import com.alexandr5476.lifetracing.launcher.parseLauncherNumber

private const val MAX_NUMBER_FIELD_PRECISION = 3

data class EditorTextInput(
    val text: String,
    val originalText: String,
    val isValid: Boolean,
)

internal data class NumberFieldValue(
    val number: Long?,
    val precision: Int?,
    val valid: Boolean,
)

internal data class NumberFieldEdit(
    val value: NumberFieldValue,
    val inputs: Map<String, EditorTextInput>,
)

/** All template and step editors preserve the literal, revalidate, never round a proposed default. */
@Suppress("LongParameterList") // Both identity-scoped controls share one atomic raw/semantic edit.
internal fun numberFieldEdit(
    inputs: Map<String, EditorTextInput>,
    defaultKey: String,
    precisionKey: String,
    number: Long?,
    currentPrecision: Int?,
    text: String,
    editingPrecision: Boolean,
): NumberFieldEdit {
    val originalDefault = formatLauncherNumber(number, currentPrecision)

    fun input(
        key: String,
        literal: String,
        original: String,
        valid: Boolean,
    ) = EditorTextInput(literal, inputs[key]?.originalText ?: original, valid)
    val proposedPrecision =
        if (editingPrecision) {
            text.toIntOrNull()?.takeIf {
                it in 0..MAX_NUMBER_FIELD_PRECISION
            }
        } else {
            currentPrecision
        }
    if (editingPrecision && text.isNotBlank() && proposedPrecision == null) {
        return NumberFieldEdit(
            NumberFieldValue(number, currentPrecision, false),
            mapOf(precisionKey to input(precisionKey, text, currentPrecision?.toString().orEmpty(), false)),
        )
    }
    val visibleDefault = if (editingPrecision) inputs[defaultKey]?.text ?: originalDefault else text
    val parsed = visibleDefault.takeUnless(String::isBlank)?.let { parseLauncherNumber(it, proposedPrecision) }
    val valid = visibleDefault.isBlank() || parsed != null
    return NumberFieldEdit(
        NumberFieldValue(if (valid) parsed else number, proposedPrecision, valid),
        buildMap {
            put(defaultKey, input(defaultKey, visibleDefault, originalDefault, valid))
            if (editingPrecision) {
                put(precisionKey, input(precisionKey, text, currentPrecision?.toString().orEmpty(), true))
            }
        },
    )
}
