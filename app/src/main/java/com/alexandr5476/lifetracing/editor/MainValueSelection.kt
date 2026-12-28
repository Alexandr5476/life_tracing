package com.alexandr5476.lifetracing.editor

/** An uncheck clears the exclusive selection only if its target is still selected. */
internal inline fun <Field> List<Field>.withMainValue(
    checked: Boolean,
    matches: (Field) -> Boolean,
    isMain: (Field) -> Boolean,
    assign: (Field, Boolean) -> Field,
): List<Field> {
    val target = indices.singleOrNull { matches(this[it]) }
    if (target == null || (!checked && !isMain(this[target]))) return this
    return mapIndexed { index, field -> assign(field, checked && index == target) }
}
