package com.alexandr5476.lifetracing.data.persistence

import androidx.sqlite.db.SupportSQLiteDatabase
import java.util.UUID

/** A v13 folder had no Activity identity. Folders of the same name share a new reusable Activity. */
internal fun migrateLegacyGroupActivities(db: SupportSQLiteDatabase) {
    disambiguateLegacyGroupIds(db)
    val templates = mutableMapOf<String, Pair<String, String>>()
    for (group in readLegacyGroups(db)) {
        val (template, series) = templates.getOrPut(group.name) { createGroupTemplate(db, group) }
        insertGroupPerformance(db, group, template, series)
    }
}

private fun disambiguateLegacyGroupIds(db: SupportSQLiteDatabase) {
    // V13 allocated folder and execution IDs in independent key spaces.
    db.query("SELECT g.id,g.name FROM history_groups g JOIN activity_executions a ON a.id=g.id").use { rows ->
        val conflicts = buildList { while (rows.moveToNext()) add(rows.getString(0) to rows.getString(1)) }
        for ((original, name) in conflicts) {
            val replacement = UUID.randomUUID().toString()
            db.execSQL("INSERT INTO history_groups(id,name) VALUES (?,?)", arrayOf(replacement, name))
            db.execSQL("UPDATE history_group_members SET group_id=? WHERE group_id=?", arrayOf(replacement, original))
            db.execSQL("DELETE FROM history_groups WHERE id=?", arrayOf(original))
        }
    }
}

private fun readLegacyGroups(db: SupportSQLiteDatabase): List<LegacyGroup> =
    buildList {
        db
            .query(
                """SELECT g.id,g.name,MIN(COALESCE(a.started_at_ms,a.completed_at_ms)) AS start,
                    MAX(a.completed_at_ms) AS end
                FROM history_groups g JOIN history_group_members m ON m.group_id=g.id
                JOIN activity_executions a ON a.id=m.execution_id GROUP BY g.id ORDER BY g.id""",
            ).use { rows ->
                while (rows.moveToNext()) {
                    add(
                        LegacyGroup(
                            rows.getString(rows.getColumnIndexOrThrow("id")),
                            rows.getString(rows.getColumnIndexOrThrow("name")),
                            rows.getLong(rows.getColumnIndexOrThrow("start")),
                            rows.getLong(rows.getColumnIndexOrThrow("end")),
                        ),
                    )
                }
            }
    }

private fun createGroupTemplate(
    db: SupportSQLiteDatabase,
    group: LegacyGroup,
): Pair<String, String> {
    val name = group.name
    val end = group.end
    val templateId = UUID.randomUUID().toString()
    val seriesId = UUID.randomUUID().toString()
    db.execSQL(
        "INSERT INTO statistics_series(id,kind,display_name,created_at_ms) VALUES (?,'ACTIVITY',?,?)",
        arrayOf(seriesId, name, end),
    )
    db.execSQL(
        """INSERT INTO activity_templates(id,name,time_tracking_mode,statistics_series_id,
            created_at_ms,updated_at_ms)
        VALUES (?,?,'STOPWATCH',?,?,?)""",
        arrayOf(templateId, name, seriesId, end, end),
    )
    db.execSQL(
        "INSERT INTO activity_template_settings(activity_template_id) VALUES (?)",
        arrayOf(templateId),
    )
    db.execSQL(
        "INSERT INTO activity_template_user_state(activity_template_id) VALUES (?)",
        arrayOf(templateId),
    )
    return templateId to seriesId
}

private fun insertGroupPerformance(
    db: SupportSQLiteDatabase,
    group: LegacyGroup,
    template: String,
    series: String,
) {
    val start = group.start
    val end = group.end
    val snapshot = UUID.randomUUID().toString()
    db.execSQL(
        """INSERT INTO activity_snapshots(id,name,time_tracking_mode,source_template_id,source_revision,
                statistics_series_id,created_at_ms)
                VALUES (?,?,'STOPWATCH',?,1,?,?)""",
        arrayOf(snapshot, group.name, template, series, end),
    )
    db.execSQL(
        """INSERT INTO activity_snapshot_settings(snapshot_id,show_seconds,start_countdown_ms,timer_zero_behavior,
                timer_end_sound,timer_end_vibration,keep_screen_awake,confirm_manual_finish)
                VALUES (?,1,0,'FINISH',1,1,0,0)""",
        arrayOf(snapshot),
    )
    db.execSQL(
        """INSERT INTO activity_executions(id,snapshot_id,context_type,statistics_series_id,status,started_at_ms,
                completed_at_ms,
                active_duration_ms,original_zone_id,original_utc_offset_minutes,primary_local_date,
                completion_reason,created_at_ms,updated_at_ms)
                SELECT ?,?,'STANDALONE',?,'COMPLETED',?,?,?,a.original_zone_id,a.original_utc_offset_minutes,
                a.primary_local_date,
                'MANUAL_HISTORY_ENTRY',?,? FROM history_group_members m
                JOIN activity_executions a ON a.id=m.execution_id
                WHERE m.group_id=? ORDER BY COALESCE(a.started_at_ms,a.completed_at_ms),a.id LIMIT 1""",
        arrayOf(group.id, snapshot, series, start, end, end - start, end, end, group.id),
    )
}

private data class LegacyGroup(
    val id: String,
    val name: String,
    val start: Long,
    val end: Long,
)
