package com.alexandr5476.lifetracing.data.persistence

import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Reconciliation may finish a Sequence before its Plan was created. Rebuild just that table.
 * Dropping the parent can SET NULL both kinds of execution links while foreign keys are enabled.
 * Save only linked keys and restore them in this transaction, with or without FK actions.
 */
internal object PlanChronologyV16 {
    private const val PREVIOUS = "`fulfilled_at_ms` >= `created_at_ms`"
    private val executions = listOf("activity_executions", "sequence_executions")
    private const val COLUMNS =
        "id,trackable_kind,source_activity_template_id,source_sequence_template_id,source_revision," +
            "activity_snapshot_id,sequence_plan_snapshot_id,precision,planned_day,planned_week_start," +
            "planned_month,scheduled_instant_ms,creation_zone_id,status,fulfilled_activity_execution_id," +
            "fulfilled_sequence_execution_id,created_at_ms,updated_at_ms,cancelled_at_ms,fulfilled_at_ms"

    fun migrate(db: SupportSQLiteDatabase) {
        val original = PlanEntrySchemaV9.planStatements
        check(PREVIOUS in original.first())
        db.execSQL("CREATE TEMP TABLE plans_v15 AS SELECT $COLUMNS FROM plan_entries")
        for (table in executions) {
            db.execSQL("CREATE TEMP TABLE links_$table (id TEXT PRIMARY KEY, plan TEXT NOT NULL)")
            db.execSQL("INSERT INTO links_$table SELECT id, plan_entry_id FROM $table WHERE plan_entry_id IS NOT NULL")
        }
        PlanEntrySchemaV9.dropPlan(db)
        db.execSQL(original.first().replace(PREVIOUS, "$PREVIOUS OR `trackable_kind` = 'SEQUENCE'"))
        db.execSQL("INSERT INTO plan_entries ($COLUMNS) SELECT $COLUMNS FROM plans_v15")
        original.drop(1).forEach(db::execSQL)
        for (table in executions) {
            db.execSQL(
                "UPDATE $table SET plan_entry_id = (SELECT plan FROM links_$table l WHERE l.id = $table.id) " +
                    "WHERE id IN (SELECT id FROM links_$table) AND plan_entry_id IS NULL",
            )
            db.execSQL("DROP TABLE links_$table")
        }
        db.execSQL("DROP TABLE plans_v15")
    }
}
