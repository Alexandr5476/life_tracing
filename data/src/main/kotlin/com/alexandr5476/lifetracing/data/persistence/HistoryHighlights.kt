package com.alexandr5476.lifetracing.data.persistence

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.alexandr5476.lifetracing.domain.ActivityConfigSnapshot
import com.alexandr5476.lifetracing.domain.ActivityHistoryActualValue
import com.alexandr5476.lifetracing.domain.ActivitySnapshotCategoryOptionId
import com.alexandr5476.lifetracing.domain.ActivityTemplateFieldId
import com.alexandr5476.lifetracing.domain.ActivityTemplateId
import com.alexandr5476.lifetracing.domain.HistoryHighlight

internal const val HISTORY_DISPLAY_VERSION = 18

internal val MIGRATION_17_18 =
    object : Migration(HISTORY_REPLACEMENT_VERSION, HISTORY_DISPLAY_VERSION) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE activity_template_user_state ADD COLUMN history_field_id TEXT")
        }
    }

private const val FIELD_BATCH = 800

internal data class HighlightRow(
    val executionId: String,
    val name: String,
    val unit: String?,
    val precision: Int?,
    val number: Long?,
    val textValue: String?,
    val optionId: String?,
    val label: String?,
) {
    fun toDomain(): HistoryHighlight {
        val actual =
            when {
                number != null -> ActivityHistoryActualValue.Number(number)
                optionId != null ->
                    ActivityHistoryActualValue.Category(
                        ActivitySnapshotCategoryOptionId(optionId),
                        requireNotNull(label),
                    )
                else -> ActivityHistoryActualValue.Text(requireNotNull(textValue))
            }
        return HistoryHighlight(name, actual, unit, precision)
    }
}

internal fun LifeTracingDatabase.highlights(ids: List<String>): Map<String, HistoryHighlight> =
    ids
        .chunked(FIELD_BATCH)
        .flatMap { historyFieldDao().highlights(it) }
        .associate { it.executionId to it.toDomain() }

internal fun LifeTracingDatabase.historyPreferences(
    activities: Collection<ActivityConfigSnapshot>,
): Map<ActivityTemplateId, ActivityTemplateFieldId> =
    activities
        .mapNotNull { it.sourceTemplateId?.value }
        .distinct()
        .chunked(FIELD_BATCH)
        .flatMap { historyFieldDao().preferences(it) }
        .associate {
            ActivityTemplateId(it.activityTemplateId) to ActivityTemplateFieldId(checkNotNull(it.historyFieldId))
        }
