@file:Suppress("ktlint:standard:max-line-length") // SQL remains contiguous for comparison with the Room definition.

package com.alexandr5476.lifetracing.data.persistence

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

internal val MIGRATION_13_14 =
    object : Migration(FLAT_HISTORY_GROUPS_VERSION, PREVIEW_GROUPS_VERSION) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE history_group_members RENAME TO legacy_group_members")
            db.execSQL("DROP INDEX index_history_group_members_group_id")
            db.execSQL(
                """CREATE TABLE history_group_members (execution_id TEXT NOT NULL, group_id TEXT NOT NULL,
                    PRIMARY KEY(execution_id,group_id),
                    FOREIGN KEY(execution_id) REFERENCES activity_executions(id) ON DELETE CASCADE,
                    FOREIGN KEY(group_id) REFERENCES history_groups(id) ON DELETE CASCADE)""",
            )
            db.execSQL("CREATE INDEX index_history_group_members_group_id ON history_group_members(group_id)")
            db.execSQL("INSERT INTO history_group_members SELECT execution_id, group_id FROM legacy_group_members")
            db.execSQL("DROP TABLE legacy_group_members")
            migrateLegacyGroupActivities(db)
            if (db.containsHistoryGroups()) {
                installHistoryGroupTriggers(db)
                refreshAllHistoryGroups(db)
            }
        }
    }

private val groupTables = listOf("activity_executions", "sequence_executions")
private val groupActions = listOf("INSERT", "UPDATE", "DELETE")
private val groupViews = listOf("history_group_state", "history_group_limits", "history_group_leaves")
private val groupTriggers =
    groupTables.flatMap { table ->
        groupActions.map { action -> "refresh_groups_${table}_$action" }
    }
private val installedGroupObjects = (groupViews + groupTriggers).joinToString(",") { "'$it'" }

private fun SupportSQLiteDatabase.containsHistoryGroups(): Boolean =
    query("SELECT EXISTS(SELECT 1 FROM history_groups)").use {
        it.moveToFirst()
        it.getInt(0) != 0
    }

private fun refreshAllHistoryGroups(db: SupportSQLiteDatabase) =
    groupRefreshStatements("id IN (SELECT id FROM history_groups)").forEach(db::execSQL)

/** Old v14 builds installed group maintenance even in databases that had never grouped an Activity. */
internal fun reconcileHistoryGroupHooks(db: SupportSQLiteDatabase) {
    val expected = groupViews.size + groupTriggers.size
    val needsRepair =
        db
            .query(
                "SELECT (SELECT COUNT(*) FROM sqlite_master WHERE name IN ($installedGroupObjects)) " +
                    "!= CASE WHEN EXISTS(SELECT 1 FROM history_groups) THEN $expected ELSE 0 END",
            ).use { row ->
                row.moveToFirst()
                row.getInt(0) != 0
            }
    if (!needsRepair) return

    // A separate open connection may create the first group between the read and acquiring the write lock.
    db.beginTransaction()
    try {
        if (db.containsHistoryGroups()) {
            installHistoryGroupTriggers(db)
            refreshAllHistoryGroups(db)
        } else {
            groupTriggers.forEach { db.execSQL("DROP TRIGGER IF EXISTS $it") }
            groupViews.forEach { db.execSQL("DROP VIEW IF EXISTS $it") }
        }
        db.setTransactionSuccessful()
    } finally {
        db.endTransaction()
    }
}

/** The first/last ids break equal-time ties in the same order as completed history (activities before sequences). */
internal fun installHistoryGroupTriggers(db: SupportSQLiteDatabase) {
    db.execSQL(
        """CREATE VIEW IF NOT EXISTS history_group_leaves AS
            SELECT m.group_id,a.id,a.primary_local_date AS day,COALESCE(a.started_at_ms,a.completed_at_ms) AS start,
                a.completed_at_ms AS end,a.original_zone_id AS zone,a.original_utc_offset_minutes AS offset
            FROM history_group_members m JOIN activity_executions a ON a.id=m.execution_id
            WHERE a.deleted_at_ms IS NULL""",
    )
    db.execSQL(
        """CREATE VIEW IF NOT EXISTS history_group_limits AS SELECT g.id,
            (SELECT id FROM history_group_leaves WHERE group_id=g.id ORDER BY end DESC,id ASC LIMIT 1) AS newest,
            (SELECT id FROM history_group_leaves WHERE group_id=g.id ORDER BY end ASC,id DESC LIMIT 1) AS oldest,
            (SELECT id FROM history_group_leaves WHERE group_id=g.id ORDER BY start ASC,id ASC LIMIT 1) AS earliest,
            (SELECT COUNT(*) FROM history_group_leaves WHERE group_id=g.id) AS members FROM history_groups g""",
    )
    db.execSQL(
        """CREATE VIEW IF NOT EXISTS history_group_state AS SELECT b.id,s.day,s.start,n.end,s.zone,s.offset,
            (b.members>=2 AND NOT EXISTS (SELECT 1 FROM history_group_leaves l WHERE l.group_id=b.id AND l.day<>s.day)
            AND NOT EXISTS (SELECT 1 FROM activity_executions a WHERE a.primary_local_date=s.day
            AND a.context_type='STANDALONE' AND a.status='COMPLETED' AND a.deleted_at_ms IS NULL
            AND a.completed_at_ms BETWEEN o.end AND n.end
            AND (a.completed_at_ms<n.end OR a.id>=n.id) AND (a.completed_at_ms>o.end OR a.id<=o.id)
            AND a.id NOT IN (SELECT id FROM history_groups)
            AND NOT EXISTS (SELECT 1 FROM history_group_members m WHERE m.execution_id=a.id AND m.group_id=b.id))
            AND NOT EXISTS (SELECT 1 FROM sequence_executions q WHERE q.primary_local_date=s.day
            AND q.status IN ('COMPLETED','ENDED_EARLY') AND q.ended_at_ms>o.end AND q.ended_at_ms<=n.end)) AS valid
            FROM history_group_limits b
            JOIN history_group_leaves n ON n.group_id=b.id AND n.id=b.newest
            JOIN history_group_leaves o ON o.group_id=b.id AND o.id=b.oldest
            JOIN history_group_leaves s ON s.group_id=b.id AND s.id=b.earliest""",
    )
    for (table in groupTables) {
        for (action in groupActions) installGroupRefreshTrigger(db, table, action)
    }
}

private fun installGroupRefreshTrigger(
    db: SupportSQLiteDatabase,
    table: String,
    action: String,
) {
    val dates =
        when (action) {
            "INSERT" -> "NEW.primary_local_date"
            "DELETE" -> "OLD.primary_local_date"
            else -> "OLD.primary_local_date,NEW.primary_local_date"
        }
    val activity = table == "activity_executions"
    val timingColumns =
        if (activity) {
            listOf(
                "status",
                "started_at_ms",
                "completed_at_ms",
                "deleted_at_ms",
                "primary_local_date",
                "original_zone_id",
                "original_utc_offset_minutes",
            )
        } else {
            listOf("status", "ended_at_ms", "primary_local_date")
        }
    val changedColumns = if (action == "UPDATE") " OF " + timingColumns.joinToString(",") else ""

    fun eligible(row: String): String =
        if (activity) {
            "($row.context_type='STANDALONE' AND $row.status='COMPLETED' " +
                "AND $row.id NOT IN (SELECT id FROM history_groups))"
        } else {
            "$row.status IN ('COMPLETED','ENDED_EARLY')"
        }
    val refresh =
        when (action) {
            "INSERT" -> eligible("NEW")
            "DELETE" -> eligible("OLD")
            else -> {
                val changes = timingColumns.joinToString(" OR ") { "OLD.$it IS NOT NEW.$it" }
                "((${eligible("OLD")} OR ${eligible("NEW")}) AND ($changes))"
            }
        }
    // Limit work to groups belonging to the affected history day, also covering deletion of the final visible member.
    val affected = "id IN (SELECT id FROM history_groups) AND primary_local_date IN ($dates)"
    val updates = groupRefreshStatements(affected).joinToString(";")
    db.execSQL(
        """CREATE TRIGGER IF NOT EXISTS refresh_groups_${table}_$action AFTER $action$changedColumns ON $table
            WHEN $refresh AND EXISTS (SELECT 1 FROM history_groups)
            BEGIN $updates; END""",
    )
}

private fun groupRefreshStatements(affected: String): List<String> {
    val state = "FROM history_group_state WHERE history_group_state.id=activity_executions.id"
    return listOf(
        """UPDATE activity_executions SET (started_at_ms,completed_at_ms,active_duration_ms,original_zone_id,
            original_utc_offset_minutes,primary_local_date) =
            (SELECT start,end,end-start,zone,offset,day $state)
            WHERE $affected AND EXISTS (SELECT 1 $state AND valid)""",
        """UPDATE activity_executions SET deleted_at_ms=
            CASE WHEN EXISTS (SELECT 1 $state AND valid) THEN NULL ELSE 0 END WHERE $affected""",
    )
}
