package com.alexandr5476.lifetracing.data.persistence

import androidx.sqlite.db.SupportSQLiteDatabase

/** v16 keeps the v14 membership and ordering views. Both endpoint facts follow the current leaves. */
internal object HistoryGroupEndpoints {
    private const val GROUPS = "id IN (SELECT id FROM history_groups)"
    private const val STATE = "FROM history_group_state WHERE history_group_state.id = activity_executions.id"

    // A missing hook may have been repaired from the original v14 definition when opening a database.
    fun upgradeIfNeeded(db: SupportSQLiteDatabase) {
        val stale =
            db
                .query(
                    "SELECT EXISTS (SELECT 1 FROM history_groups) AND (NOT EXISTS " +
                        "(SELECT 1 FROM sqlite_master WHERE name='history_group_state' " +
                        "AND sql LIKE '%end_zone_id%') OR " +
                        "(SELECT COUNT(*) FROM sqlite_master WHERE name GLOB 'refresh_groups_*' " +
                        "AND sql LIKE '%end_zone_id%') <> 6)",
                ).use { row ->
                    row.moveToFirst()
                    row.getInt(0) != 0
                }
        if (!stale) return
        val ownTransaction = !db.inTransaction()
        if (ownTransaction) db.beginTransaction()
        try {
            install(db)
            db.execSQL(refresh(GROUPS))
            if (ownTransaction) db.setTransactionSuccessful()
        } finally {
            if (ownTransaction) db.endTransaction()
        }
    }

    fun install(db: SupportSQLiteDatabase) {
        installHistoryGroupTriggers(db)
        db.execSQL("DROP VIEW IF EXISTS history_group_state")
        db.execSQL(
            """CREATE VIEW history_group_state AS
                SELECT b.id,s.day,s.start,n.end,s.zone,s.offset,COALESCE(last.end_zone_id,n.zone) AS endZone,
                (b.members>=2 AND NOT EXISTS (SELECT 1 FROM history_group_leaves l
                    WHERE l.group_id=b.id AND l.day<>s.day)
                AND NOT EXISTS (SELECT 1 FROM activity_executions a WHERE a.primary_local_date=s.day
                    AND a.context_type='STANDALONE' AND a.status='COMPLETED' AND a.deleted_at_ms IS NULL
                    AND a.completed_at_ms BETWEEN o.end AND n.end
                    AND (a.completed_at_ms<n.end OR a.id>=n.id) AND (a.completed_at_ms>o.end OR a.id<=o.id)
                    AND a.id NOT IN (SELECT id FROM history_groups)
                    AND NOT EXISTS (SELECT 1 FROM history_group_members m
                        WHERE m.execution_id=a.id AND m.group_id=b.id))
                AND NOT EXISTS (SELECT 1 FROM sequence_executions q WHERE q.primary_local_date=s.day
                    AND q.status IN ('COMPLETED','ENDED_EARLY') AND q.deleted_at_ms IS NULL
                    AND q.ended_at_ms>o.end AND q.ended_at_ms<=n.end)) AS valid
                FROM history_group_limits b
                JOIN history_group_leaves n ON n.group_id=b.id AND n.id=b.newest
                JOIN history_group_leaves o ON o.group_id=b.id AND o.id=b.oldest
                JOIN history_group_leaves s ON s.group_id=b.id AND s.id=b.earliest
                JOIN activity_executions last ON last.id=n.id""",
        )
        for (table in listOf("activity_executions", "sequence_executions")) {
            for (action in listOf("INSERT", "UPDATE", "DELETE")) installTrigger(db, table, action)
        }
    }

    private fun installTrigger(
        db: SupportSQLiteDatabase,
        table: String,
        action: String,
    ) {
        val name = "refresh_groups_${table}_$action"
        db.execSQL("DROP TRIGGER IF EXISTS $name")
        val activity = table == "activity_executions"
        val columns =
            listOf("status", "primary_local_date", "deleted_at_ms") +
                if (activity) {
                    listOf(
                        "started_at_ms",
                        "completed_at_ms",
                        "original_zone_id",
                        "original_utc_offset_minutes",
                        "end_zone_id",
                    )
                } else {
                    listOf("ended_at_ms")
                }
        val rows =
            when (action) {
                "INSERT" -> listOf("NEW")
                "DELETE" -> listOf("OLD")
                else -> listOf("OLD", "NEW")
            }
        val eligible =
            rows.joinToString(" OR ") { row ->
                if (activity) {
                    "($row.context_type='STANDALONE' AND $row.status='COMPLETED' AND " +
                        "$row.id NOT IN (SELECT id FROM history_groups))"
                } else {
                    "$row.status IN ('COMPLETED','ENDED_EARLY')"
                }
            }
        val changed = if (action == "UPDATE") columns.joinToString(" OR ") { "OLD.$it IS NOT NEW.$it" } else "1"
        val updateOf = if (action == "UPDATE") " OF " + columns.joinToString(",") else ""
        val dates = rows.joinToString(",") { "$it.primary_local_date" }
        val update = refresh("$GROUPS AND primary_local_date IN ($dates)")
        db.execSQL(
            """CREATE TRIGGER $name AFTER $action$updateOf ON $table
               WHEN ($eligible) AND ($changed)
               BEGIN $update; END""",
        )
    }

    private fun refresh(affected: String) =
        """UPDATE activity_executions SET (started_at_ms, completed_at_ms, active_duration_ms,
            original_zone_id, original_utc_offset_minutes, end_zone_id, primary_local_date, deleted_at_ms) =
            (SELECT CASE WHEN valid THEN start ELSE started_at_ms END,
                    CASE WHEN valid THEN end ELSE completed_at_ms END,
                    CASE WHEN valid THEN end-start ELSE active_duration_ms END,
                    CASE WHEN valid THEN zone ELSE original_zone_id END,
                    CASE WHEN valid THEN offset ELSE original_utc_offset_minutes END,
                    CASE WHEN valid THEN endZone ELSE end_zone_id END,
                    CASE WHEN valid THEN day ELSE primary_local_date END,
                    CASE WHEN valid THEN NULL ELSE 0 END $STATE)
            WHERE $affected AND EXISTS (SELECT 1 $STATE)"""
}
