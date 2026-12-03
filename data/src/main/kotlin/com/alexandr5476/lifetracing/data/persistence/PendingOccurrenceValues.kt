package com.alexandr5476.lifetracing.data.persistence

import com.alexandr5476.lifetracing.domain.ActivityExecutionFieldValue
import com.alexandr5476.lifetracing.domain.ActivitySnapshotCategoryOptionId
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFieldId
import com.alexandr5476.lifetracing.domain.CategoryExecutionValue
import com.alexandr5476.lifetracing.domain.NumberExecutionValue
import com.alexandr5476.lifetracing.domain.TextExecutionValue
import org.json.JSONArray

// A current no-live step has no child row yet. Null means use the frozen defaults;
// an empty array means that all actual values were explicitly cleared.
internal fun encodePendingValues(values: List<ActivityExecutionFieldValue>): String {
    val array = JSONArray()
    values.forEach { value ->
        val row = JSONArray().put(value.snapshotFieldId.value)
        when (value) {
            is NumberExecutionValue -> row.put("number").put(value.scaledValue)
            is TextExecutionValue -> row.put("text").put(value.value)
            is CategoryExecutionValue -> row.put("category").put(value.optionId.value)
        }
        array.put(row)
    }
    return array.toString()
}

internal fun decodePendingValues(encoded: String): List<ActivityExecutionFieldValue> {
    val array = JSONArray(encoded)
    return List(array.length()) { index ->
        val row = array.getJSONArray(index)
        val id = ActivitySnapshotFieldId(row.getString(0))
        when (row.getString(1)) {
            "number" -> NumberExecutionValue(id, row.getLong(2))
            "text" -> TextExecutionValue(id, row.getString(2))
            "category" -> CategoryExecutionValue(id, ActivitySnapshotCategoryOptionId(row.getString(2)))
            else -> error("Unknown pending field type")
        }
    }
}
