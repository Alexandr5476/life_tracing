package com.alexandr5476.lifetracing.data.persistence

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.alexandr5476.lifetracing.domain.ActiveSession

@Dao
internal abstract class ActiveSessionDao {
    @Query("SELECT * FROM active_session WHERE singleton_id = 1")
    protected abstract fun getSingletonRow(): ActiveSessionEntity?

    // Singleton -> root -> current occurrence/child -> frozen snapshot. All joins use keys.
    // an expanded Sequence visit never reads another live root or loads its occurrence history.
    @Query(
        """
        SELECT EXISTS (
            SELECT 1 FROM active_session AS session
            JOIN activity_executions AS child ON child.id = session.activity_execution_id
            JOIN activity_snapshots AS snapshot ON snapshot.id = child.snapshot_id
            WHERE session.singleton_id = 1 AND :sequenceId IS NULL AND session.session_kind = 'ACTIVITY'
                AND session.state IN ('RUNNING', 'PAUSED') AND child.status = session.state
                AND child.context_type = 'STANDALONE' AND child.deleted_at_ms IS NULL
                AND snapshot.time_tracking_mode = 'TIMER'
            UNION ALL
            SELECT 1 FROM active_session AS session
            JOIN sequence_executions AS root ON root.id = session.sequence_execution_id
            JOIN sequence_occurrences AS occurrence ON occurrence.id = root.current_occurrence_id
            JOIN activity_executions AS child ON child.sequence_occurrence_id = occurrence.id
            JOIN activity_snapshots AS snapshot ON snapshot.id = child.snapshot_id
            WHERE session.singleton_id = 1 AND session.session_kind = 'SEQUENCE'
                AND (:sequenceId IS NULL OR root.id = :sequenceId)
                AND session.state IN ('RUNNING', 'PAUSED') AND root.status = session.state
                AND occurrence.sequence_execution_id = root.id AND occurrence.status = 'CURRENT'
                AND child.sequence_execution_id = root.id AND child.context_type = 'SEQUENCE_CHILD'
                AND child.status = session.state AND child.deleted_at_ms IS NULL
                AND occurrence.activity_snapshot_id = snapshot.id AND snapshot.time_tracking_mode = 'TIMER'
        )
        """,
    )
    abstract fun hasCurrentTimer(sequenceId: String?): Boolean

    @Insert(onConflict = OnConflictStrategy.ABORT)
    protected abstract fun insertSingletonRow(session: ActiveSessionEntity)

    @Query(
        "UPDATE active_session SET state = :state, updated_at_ms = :updatedAtMs " +
            "WHERE singleton_id = 1",
    )
    abstract fun updateState(
        state: String,
        updatedAtMs: Long,
    ): Int

    @Query("DELETE FROM active_session WHERE singleton_id = 1")
    abstract fun clear(): Int

    fun get(): ActiveSession? = getSingletonRow()?.toDomain()

    fun insert(session: ActiveSession) {
        insertSingletonRow(session.toEntity())
    }
}
