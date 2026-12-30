package com.alexandr5476.lifetracing.data.persistence

import android.database.Cursor
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Query
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.alexandr5476.lifetracing.domain.ActivityConfigSnapshot
import com.alexandr5476.lifetracing.domain.ActivityExecution
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFactory
import com.alexandr5476.lifetracing.domain.ActivitySnapshotField
import com.alexandr5476.lifetracing.domain.ActivityTemplate
import com.alexandr5476.lifetracing.domain.ActivityTemplateDraft
import com.alexandr5476.lifetracing.domain.DraftIdentity
import com.alexandr5476.lifetracing.domain.HistoricalFieldChoiceRequired
import com.alexandr5476.lifetracing.domain.HistoricalFieldReview
import java.security.MessageDigest
import java.time.Instant

internal const val HISTORY_FIELDS_VERSION = 16

internal val MIGRATION_15_16 =
    object : Migration(HISTORY_ENDPOINT_VERSION, HISTORY_FIELDS_VERSION) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS activity_history_field_sets (
               activity_execution_id TEXT NOT NULL, snapshot_id TEXT NOT NULL,
               PRIMARY KEY(activity_execution_id, snapshot_id),
               FOREIGN KEY(activity_execution_id) REFERENCES activity_executions(id) ON DELETE CASCADE,
               FOREIGN KEY(snapshot_id) REFERENCES activity_snapshots(id) ON DELETE RESTRICT)""",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS history_field_sets_snapshot ON activity_history_field_sets(snapshot_id)",
            )
            PlanChronologyV16.migrate(db)
            HistoryGroupEndpoints.upgradeIfNeeded(db)
        }
    }

@Entity(
    tableName = "activity_history_field_sets",
    primaryKeys = ["activity_execution_id", "snapshot_id"],
    foreignKeys = [
        ForeignKey(
            entity = ActivityExecutionEntity::class,
            parentColumns = ["id"],
            childColumns = ["activity_execution_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = ActivitySnapshotEntity::class,
            parentColumns = ["id"],
            childColumns = ["snapshot_id"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [Index(value = ["snapshot_id"], name = "history_field_sets_snapshot")],
)
internal data class HistoryFieldSet(
    @ColumnInfo(name = "activity_execution_id") val executionId: String,
    @ColumnInfo(name = "snapshot_id") val snapshotId: String,
)

private const val ELIGIBLE_HISTORY =
    " FROM activity_executions e JOIN activity_snapshots s ON s.id = e.snapshot_id " +
        "WHERE s.source_template_id = :source AND e.deleted_at_ms IS NULL AND e.status = 'COMPLETED' " +
        "AND (e.context_type = 'STANDALONE' OR EXISTS (SELECT 1 FROM sequence_executions q " +
        "WHERE q.id = e.sequence_execution_id AND q.status IN ('COMPLETED','ENDED_EARLY') AND q.deleted_at_ms IS NULL))"

@Dao
internal interface HistoryFieldDao {
    @Query(
        "SELECT * FROM activity_template_user_state WHERE activity_template_id IN (:ids) " +
            "AND history_field_id IS NOT NULL",
    )
    fun preferences(ids: List<String>): List<ActivityTemplateUserStateEntity>

    // Only the recorded value table participates. Additional fields must be attached to this execution.
    @Query(
        "SELECT e.id AS executionId, COALESCE(f.local_name_override, f.name_at_creation) AS name, " +
            "f.unit, f.display_precision AS precision, v.number_scaled AS number, v.text_value AS textValue, " +
            "v.category_option_id AS optionId, COALESCE(o.local_label_override, o.label_at_creation) AS label " +
            "FROM activity_executions e JOIN activity_snapshots s ON s.id = e.snapshot_id " +
            "LEFT JOIN activity_template_user_state u ON u.activity_template_id = s.source_template_id " +
            "JOIN activity_execution_field_values v ON v.activity_execution_id = e.id " +
            "JOIN activity_snapshot_fields f ON f.id = v.snapshot_field_id " +
            "LEFT JOIN activity_snapshot_category_options o ON o.id = v.category_option_id " +
            "AND o.snapshot_field_id=f.id " +
            "WHERE e.id IN (:ids) AND ((u.history_field_id IS NULL AND f.is_main_value=1 " +
            "AND f.snapshot_id=e.snapshot_id) " +
            "OR (u.history_field_id=f.source_field_id AND (f.snapshot_id=e.snapshot_id OR EXISTS (" +
            "SELECT 1 FROM activity_history_field_sets a WHERE a.activity_execution_id=e.id " +
            "AND a.snapshot_id=f.snapshot_id))))",
    )
    fun highlights(ids: List<String>): List<HighlightRow>

    @Query("SELECT e.id, e.updated_at_ms " + ELIGIBLE_HISTORY + " ORDER BY e.id")
    fun reviewRows(source: String): Cursor

    @Query(
        "INSERT INTO activity_history_field_sets(activity_execution_id, snapshot_id) SELECT e.id, :snapshot " +
            ELIGIBLE_HISTORY,
    )
    fun attach(
        source: String,
        snapshot: String,
    )

    @Query(
        "INSERT INTO activity_execution_field_values(activity_execution_id,snapshot_field_id," +
            "number_scaled,category_option_id,text_value) " +
            "SELECT activity_execution_id, :field, :number, :category, :text FROM activity_history_field_sets " +
            "WHERE snapshot_id = :snapshot",
    )
    fun fill(
        snapshot: String,
        field: String,
        number: Long?,
        category: String?,
        text: String?,
    )

    @Query(
        "UPDATE activity_executions SET updated_at_ms = MAX(updated_at_ms + 1, :at) " +
            "WHERE id IN (SELECT activity_execution_id FROM activity_history_field_sets WHERE snapshot_id = :snapshot)",
    )
    fun markEdited(
        snapshot: String,
        at: Long,
    ): Int

    @Query(
        "UPDATE sequence_executions SET updated_at_ms = MAX(updated_at_ms + 1, :at) " +
            "WHERE id IN (SELECT e.sequence_execution_id FROM activity_history_field_sets h " +
            "JOIN activity_executions e ON e.id = h.activity_execution_id WHERE h.snapshot_id = :snapshot)",
    )
    fun markParentsEdited(
        snapshot: String,
        at: Long,
    )

    @Query(
        "SELECT h.* FROM activity_history_field_sets h JOIN activity_snapshots s ON s.id=h.snapshot_id " +
            "WHERE h.activity_execution_id IN (:ids) ORDER BY h.activity_execution_id, s.source_revision, s.id",
    )
    fun grants(ids: List<String>): List<HistoryFieldSet>

    @Query("DELETE FROM activity_history_field_sets WHERE activity_execution_id = :execution")
    fun detach(execution: String)
}

/** Stream stable identities and versions. Never keep an execution list while the user reviews choices. */
private fun HistoryFieldDao.scope(source: String): Pair<Int, String> =
    reviewRows(source).use { rows ->
        val digest = MessageDigest.getInstance("SHA-256")
        while (rows.moveToNext()) {
            val id = rows.getString(0)
            digest.update(("${id.length}:$id/" + rows.getLong(1) + "/").toByteArray())
        }
        rows.count to
            java.util.Base64
                .getEncoder()
                .encodeToString(digest.digest())
    }

internal fun LifeTracingDatabase.reviewHistoricalFields(
    current: ActivityTemplate,
    draft: ActivityTemplateDraft,
): Int {
    val added = draft.fields.filter { it.identity is DraftIdentity.New }
    val decision = draft.historyDecision
    if (added.isEmpty()) {
        require(decision == null)
        return 0
    }
    val (count, version) = historyFieldDao().scope(current.id.value)
    val hasDefaults =
        added.any {
            it.defaultNumberScaled != null || it.defaultCategoryOption != null || it.defaultText != null
        }
    if (count > 0 && hasDefaults) {
        val review = HistoricalFieldReview(current.id, current.revision, current.name, added, count, version)
        if (decision?.review != review) throw HistoricalFieldChoiceRequired(review)
    } else if (decision != null) {
        throw ConcurrentModificationException("Historical scope changed")
    }
    return count
}

/** Called after field IDs have been allocated, within the author's transaction. */
internal fun LifeTracingDatabase.applyHistoricalFields(
    template: ActivityTemplate,
    draft: ActivityTemplateDraft,
    count: Int,
    factory: ActivitySnapshotFactory,
    at: Instant,
) {
    if (count == 0) return
    val additions =
        draft.fields.mapIndexedNotNull { index, field ->
            val key = (field.identity as? DraftIdentity.New)?.key ?: return@mapIndexedNotNull null
            template.fields[index] to (draft.historyDecision?.fill?.get(key) == true)
        }
    val fieldsById = additions.associate { (field, fill) -> field.id to fill }
    val frozen = factory.fromTemplate(template.copy(fields = additions.map { it.first }), at)
    val supplement =
        frozen.copy(
            fields =
                frozen.fields.map { field ->
                    field.copy(
                        defaultNumberScaled = null,
                        defaultCategoryOptionId = null,
                        defaultText = null,
                        isMainValue = false,
                    )
                },
        )
    activitySnapshotDao().insertAggregate(supplement.toEntityAggregate())
    val dao = historyFieldDao()
    val id = supplement.id.value
    dao.attach(template.id.value, id)
    for (field in frozen.fields) {
        if (fieldsById[requireNotNull(field.sourceFieldId)] == true) {
            dao.fill(
                id,
                field.id.value,
                field.defaultNumberScaled,
                field.defaultCategoryOptionId?.value,
                field.defaultText,
            )
        }
    }
    check(dao.markEdited(id, at.toEpochMilli()) == count)
    dao.markParentsEdited(id, at.toEpochMilli())
}

internal class HistoricalFields(
    private val sets: Map<String, List<ActivityConfigSnapshot>>,
) {
    fun project(
        execution: ActivityExecution,
        original: ActivityConfigSnapshot,
    ): ActivityConfigSnapshot {
        val supplements = sets[execution.id.value] ?: return original
        val seen = original.fields.mapNotNullTo(hashSetOf(), ActivitySnapshotField::sourceFieldId)
        val fields = original.fields.toMutableList()
        for (supplement in supplements) {
            require(original.sourceTemplateId == supplement.sourceTemplateId) { "Activity field source changed" }
            for (field in supplement.fields) {
                require(seen.add(requireNotNull(field.sourceFieldId))) { "Duplicate historical Field" }
                require(
                    !field.isMainValue &&
                        field.defaultText == null &&
                        field.defaultNumberScaled == null &&
                        field.defaultCategoryOptionId == null,
                ) { "Historical fields cannot supply live defaults" }
                fields.add(field.copy(position = fields.size))
            }
        }
        return original.copy(fields = fields)
    }
}

internal fun LifeTracingDatabase.historicalFields(ids: List<String>): HistoricalFields {
    val links = ids.chunked(HISTORY_BIND_LIMIT).flatMap(historyFieldDao()::grants)
    val snapshots =
        links
            .map { it.snapshotId }
            .distinct()
            .chunked(HISTORY_BIND_LIMIT)
            .flatMap(activitySnapshotDao()::getAggregates)
            .associate { it.snapshot.id to it.toDomain() }
    return HistoricalFields(links.groupBy({ it.executionId }, { snapshots.getValue(it.snapshotId) }))
}

private const val HISTORY_BIND_LIMIT = 900
