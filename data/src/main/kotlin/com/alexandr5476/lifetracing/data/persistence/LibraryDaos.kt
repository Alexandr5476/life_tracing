package com.alexandr5476.lifetracing.data.persistence

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update

internal data class LibrarySummaryRow(
    val id: String,
    val name: String,
    @ColumnInfo(name = "short_comment") val shortComment: String?,
    @ColumnInfo(name = "folder_id") val folderId: String?,
    @ColumnInfo(name = "pinned_rank") val pinnedRank: Int?,
    @ColumnInfo(name = "last_used_at_ms") val lastUsedAtMs: Long?,
    @ColumnInfo(name = "deleted_at_ms") val deletedAtMs: Long?,
    @ColumnInfo(name = "time_tracking_mode") val timeTrackingMode: String?,
)

internal data class LibraryTagLinkRow(
    @ColumnInfo(name = "template_id") val templateId: String,
    @ColumnInfo(name = "tag_id") val tagId: String,
)

internal data class StepChoiceRow(
    @Embedded val template: TemplateChoiceRow,
    @ColumnInfo(name = "main_value_name") val mainValueName: String?,
    @ColumnInfo(name = "main_value_unit") val mainValueUnit: String?,
    @ColumnInfo(name = "main_value_display_precision") val mainValueDisplayPrecision: Int?,
    @ColumnInfo(name = "main_value_default_number_scaled") val mainValueDefaultNumberScaled: Long?,
)

internal data class TemplateChoiceRow(
    val slot: Long,
    @ColumnInfo(name = "folder_id") val folderId: String?,
    @ColumnInfo(name = "pinned_rank") val pinnedRank: Int?,
    val id: String,
    val name: String,
    @ColumnInfo(name = "short_comment") val shortComment: String?,
    val kind: String,
    @ColumnInfo(name = "time_tracking_mode") val timeTrackingMode: String?,
    @ColumnInfo(name = "timer_target_ms") val timerTargetMs: Long?,
)

@Dao
@Suppress("TooManyFunctions")
internal interface FolderDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    fun insert(folder: FolderEntity)

    @Update(onConflict = OnConflictStrategy.ABORT)
    fun update(folder: FolderEntity)

    @Query("SELECT * FROM folders WHERE id = :id")
    fun getById(id: String): FolderEntity?

    @Query("SELECT * FROM folders")
    fun getAll(): List<FolderEntity>

    @Query("SELECT * FROM folders WHERE parent_folder_id IS NULL ORDER BY name COLLATE NOCASE, id")
    fun getRoots(): List<FolderEntity>

    @Query("SELECT * FROM folders WHERE parent_folder_id = :parentId ORDER BY name COLLATE NOCASE, id")
    fun getChildren(parentId: String): List<FolderEntity>

    @Query("UPDATE folders SET name = :name, updated_at_ms = :updatedAtMs WHERE id = :id")
    fun rename(
        id: String,
        name: String,
        updatedAtMs: Long,
    ): Int

    @Query("UPDATE folders SET parent_folder_id = :parentId, updated_at_ms = :updatedAtMs WHERE id = :id")
    fun move(
        id: String,
        parentId: String?,
        updatedAtMs: Long,
    ): Int

    @Query(
        "UPDATE folders SET parent_folder_id = :destinationId, updated_at_ms = :updatedAtMs " +
            "WHERE parent_folder_id = :sourceId",
    )
    fun moveChildren(
        sourceId: String,
        destinationId: String?,
        updatedAtMs: Long,
    ): Int

    @Query(
        "WITH RECURSIVE subtree(id) AS (" +
            "SELECT id FROM folders WHERE id = :id UNION " +
            "SELECT folders.id FROM folders INNER JOIN subtree ON folders.parent_folder_id = subtree.id" +
            ") SELECT folders.* FROM folders INNER JOIN subtree ON folders.id = subtree.id",
    )
    fun getSubtree(id: String): List<FolderEntity>

    @Query("DELETE FROM folders WHERE id = :id")
    fun deleteById(id: String): Int

    @Query(
        "DELETE FROM folders WHERE id = :id " +
            "AND NOT EXISTS (SELECT 1 FROM folders WHERE parent_folder_id = :id) " +
            "AND NOT EXISTS (SELECT 1 FROM activity_templates WHERE folder_id = :id) " +
            "AND NOT EXISTS (SELECT 1 FROM sequence_templates WHERE folder_id = :id)",
    )
    fun deleteEmptyById(id: String): Int

    @Query(
        "SELECT NOT EXISTS (SELECT 1 FROM folders WHERE parent_folder_id = :id) " +
            "AND NOT EXISTS (SELECT 1 FROM activity_templates WHERE folder_id = :id) " +
            "AND NOT EXISTS (SELECT 1 FROM sequence_templates WHERE folder_id = :id)",
    )
    fun isEmptyForDeletion(id: String): Boolean
}

@Dao
internal interface TagDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    fun insert(tag: TagEntity)

    @Update(onConflict = OnConflictStrategy.ABORT)
    fun update(tag: TagEntity)

    @Query("SELECT * FROM tags WHERE id = :id")
    fun getById(id: String): TagEntity?

    @Query("SELECT * FROM tags")
    fun getAll(): List<TagEntity>

    @Query("UPDATE tags SET name = :name, updated_at_ms = :updatedAtMs WHERE id = :id")
    fun rename(
        id: String,
        name: String,
        updatedAtMs: Long,
    ): Int

    @Query("DELETE FROM tags WHERE id = :id")
    fun deleteById(id: String): Int
}

@Dao
internal interface StatisticsSeriesDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    fun insert(series: StatisticsSeriesEntity)

    @Update(onConflict = OnConflictStrategy.ABORT)
    fun update(series: StatisticsSeriesEntity)

    @Query("SELECT * FROM statistics_series WHERE id = :id")
    fun getById(id: String): StatisticsSeriesEntity?

    @Query("SELECT * FROM statistics_series")
    fun getAll(): List<StatisticsSeriesEntity>
}

// The keyset starts with all pins at the root. Folder and search results have one
// alphabetic order, independent of pin status. A typed final key separates namesakes.
internal const val UNPINNED_SLOT = 2147483648L
private const val TEMPLATE_PAGE = """
        WITH available AS (
          SELECT t.id, t.name, t.short_comment, 'ACTIVITY' AS kind, t.time_tracking_mode,
            t.timer_target_ms, t.folder_id, s.pinned_rank
          FROM activity_templates t LEFT JOIN activity_template_user_state s ON s.activity_template_id = t.id
          WHERE t.deleted_at_ms IS NULL
          UNION ALL
          SELECT t.id, t.name, t.short_comment, 'SEQUENCE', NULL, NULL, t.folder_id, s.pinned_rank
          FROM sequence_templates t LEFT JOIN sequence_template_user_state s ON s.sequence_template_id = t.id
          WHERE t.deleted_at_ms IS NULL
        ), visible AS (
          SELECT *, CASE WHEN :atRoot THEN coalesce(pinned_rank, $UNPINNED_SLOT) ELSE 0 END AS slot
          FROM available
          WHERE (:kind IS NULL OR kind = :kind)
            AND ((:pattern IS NOT NULL AND name LIKE :pattern ESCAPE '\')
              OR (:pattern IS NULL AND (folder_id IS :folder OR (:atRoot AND pinned_rank IS NOT NULL))))
        )
        SELECT id, name, short_comment, kind, time_tracking_mode, timer_target_ms, folder_id, pinned_rank, slot
        FROM visible WHERE :afterName IS NULL OR slot > :afterSlot OR
          (slot = :afterSlot AND (name COLLATE NOCASE > :afterName COLLATE NOCASE OR
            (name COLLATE NOCASE = :afterName COLLATE NOCASE AND (kind > :afterKind OR
              (kind = :afterKind AND id > :afterId)))))
        ORDER BY slot, name COLLATE NOCASE, kind, id LIMIT :limit
        """

@Dao
@Suppress("TooManyFunctions") // One bounded DAO owns lightweight catalog SQL and metadata-only writes.
internal interface LibraryDao {
    @Query(
        "SELECT EXISTS(SELECT 1 FROM activity_templates WHERE deleted_at_ms IS NULL) " +
            "OR EXISTS(SELECT 1 FROM sequence_templates WHERE deleted_at_ms IS NULL) " +
            "OR EXISTS(SELECT 1 FROM folders)",
    )
    fun hasBrowseableContents(): Boolean

    // Room binds each component of the typed keyset independently, without serializing names or IDs.
    @Suppress("LongParameterList")
    @Query(TEMPLATE_PAGE)
    fun templateChoices(
        pattern: String?,
        kind: String?,
        folder: String?,
        atRoot: Boolean,
        limit: Int,
        afterSlot: Long,
        afterName: String?,
        afterKind: String?,
        afterId: String?,
    ): List<TemplateChoiceRow>

    @Suppress("LongParameterList")
    @Query(
        "SELECT page.*, fields.name AS main_value_name, fields.unit AS main_value_unit, " +
            "fields.display_precision AS main_value_display_precision, " +
            "fields.default_number_scaled AS main_value_default_number_scaled " +
            "FROM (" + TEMPLATE_PAGE + ") AS page LEFT JOIN activity_template_fields AS fields " +
            "ON fields.activity_template_id = page.id AND fields.deleted_at_ms IS NULL " +
            "AND fields.is_main_value = 1 AND fields.field_type = 'NUMBER' " +
            "ORDER BY page.slot, page.name COLLATE NOCASE, page.kind, page.id",
    )
    fun stepChoices(
        pattern: String?,
        kind: String?,
        folder: String?,
        atRoot: Boolean,
        limit: Int,
        afterSlot: Long,
        afterName: String?,
        afterKind: String?,
        afterId: String?,
    ): List<StepChoiceRow>

    @Query(
        "SELECT templates.id, templates.name, templates.short_comment, templates.folder_id, " +
            "state.pinned_rank, state.last_used_at_ms, templates.deleted_at_ms, templates.time_tracking_mode " +
            "FROM activity_templates AS templates LEFT JOIN activity_template_user_state AS state " +
            "ON state.activity_template_id = templates.id WHERE templates.deleted_at_ms IS NULL " +
            "ORDER BY templates.name COLLATE NOCASE, templates.id",
    )
    fun getActiveActivities(): List<LibrarySummaryRow>

    @Query(
        "SELECT templates.id, templates.name, templates.short_comment, templates.folder_id, " +
            "state.pinned_rank, state.last_used_at_ms, templates.deleted_at_ms, NULL AS time_tracking_mode " +
            "FROM sequence_templates AS templates LEFT JOIN sequence_template_user_state AS state " +
            "ON state.sequence_template_id = templates.id WHERE templates.deleted_at_ms IS NULL " +
            "ORDER BY templates.name COLLATE NOCASE, templates.id",
    )
    fun getActiveSequences(): List<LibrarySummaryRow>

    @Query(
        "SELECT templates.id, templates.name, templates.short_comment, templates.folder_id, " +
            "state.pinned_rank, state.last_used_at_ms, templates.deleted_at_ms, templates.time_tracking_mode " +
            "FROM activity_templates AS templates LEFT JOIN activity_template_user_state AS state " +
            "ON state.activity_template_id = templates.id WHERE templates.deleted_at_ms IS NULL " +
            "AND ((:folderId IS NULL AND templates.folder_id IS NULL) OR templates.folder_id = :folderId) " +
            "ORDER BY templates.name COLLATE NOCASE, templates.id",
    )
    fun getActivitiesInFolder(folderId: String?): List<LibrarySummaryRow>

    @Query(
        "SELECT templates.id, templates.name, templates.short_comment, templates.folder_id, " +
            "state.pinned_rank, state.last_used_at_ms, templates.deleted_at_ms, NULL AS time_tracking_mode " +
            "FROM sequence_templates AS templates LEFT JOIN sequence_template_user_state AS state " +
            "ON state.sequence_template_id = templates.id WHERE templates.deleted_at_ms IS NULL " +
            "AND ((:folderId IS NULL AND templates.folder_id IS NULL) OR templates.folder_id = :folderId) " +
            "ORDER BY templates.name COLLATE NOCASE, templates.id",
    )
    fun getSequencesInFolder(folderId: String?): List<LibrarySummaryRow>

    @Query(
        "SELECT templates.id, templates.name, templates.short_comment, templates.folder_id, " +
            "state.pinned_rank, state.last_used_at_ms, templates.deleted_at_ms, templates.time_tracking_mode " +
            "FROM activity_templates AS templates LEFT JOIN activity_template_user_state AS state " +
            "ON state.activity_template_id = templates.id WHERE templates.deleted_at_ms IS NULL " +
            "AND templates.name LIKE :pattern ESCAPE '\\' COLLATE NOCASE " +
            "ORDER BY templates.name COLLATE NOCASE, templates.id",
    )
    fun searchActivities(pattern: String): List<LibrarySummaryRow>

    @Query(
        "SELECT templates.id, templates.name, templates.short_comment, templates.folder_id, " +
            "state.pinned_rank, state.last_used_at_ms, templates.deleted_at_ms, NULL AS time_tracking_mode " +
            "FROM sequence_templates AS templates LEFT JOIN sequence_template_user_state AS state " +
            "ON state.sequence_template_id = templates.id WHERE templates.deleted_at_ms IS NULL " +
            "AND templates.name LIKE :pattern ESCAPE '\\' COLLATE NOCASE " +
            "ORDER BY templates.name COLLATE NOCASE, templates.id",
    )
    fun searchSequences(pattern: String): List<LibrarySummaryRow>

    @Query(
        "SELECT templates.id, templates.name, templates.short_comment, templates.folder_id, " +
            "state.pinned_rank, state.last_used_at_ms, templates.deleted_at_ms, templates.time_tracking_mode " +
            "FROM activity_templates AS templates INNER JOIN activity_template_tags AS tags " +
            "ON tags.activity_template_id = templates.id LEFT JOIN activity_template_user_state AS state " +
            "ON state.activity_template_id = templates.id WHERE templates.deleted_at_ms IS NULL " +
            "AND tags.tag_id = :tagId " +
            "ORDER BY templates.name COLLATE NOCASE, templates.id",
    )
    fun getActivitiesByTag(tagId: String): List<LibrarySummaryRow>

    @Query(
        "SELECT templates.id, templates.name, templates.short_comment, templates.folder_id, " +
            "state.pinned_rank, state.last_used_at_ms, templates.deleted_at_ms, NULL AS time_tracking_mode " +
            "FROM sequence_templates AS templates INNER JOIN sequence_template_tags AS tags " +
            "ON tags.sequence_template_id = templates.id LEFT JOIN sequence_template_user_state AS state " +
            "ON state.sequence_template_id = templates.id WHERE templates.deleted_at_ms IS NULL " +
            "AND tags.tag_id = :tagId " +
            "ORDER BY templates.name COLLATE NOCASE, templates.id",
    )
    fun getSequencesByTag(tagId: String): List<LibrarySummaryRow>

    @Query(
        "SELECT templates.id, templates.name, templates.short_comment, templates.folder_id, " +
            "state.pinned_rank, state.last_used_at_ms, templates.deleted_at_ms, templates.time_tracking_mode " +
            "FROM activity_templates AS templates LEFT JOIN activity_template_user_state AS state " +
            "ON state.activity_template_id = templates.id WHERE templates.deleted_at_ms IS NOT NULL " +
            "ORDER BY templates.name COLLATE NOCASE, templates.id",
    )
    fun getArchivedActivities(): List<LibrarySummaryRow>

    @Query(
        "SELECT templates.id, templates.name, templates.short_comment, templates.folder_id, " +
            "state.pinned_rank, state.last_used_at_ms, templates.deleted_at_ms, NULL AS time_tracking_mode " +
            "FROM sequence_templates AS templates LEFT JOIN sequence_template_user_state AS state " +
            "ON state.sequence_template_id = templates.id WHERE templates.deleted_at_ms IS NOT NULL " +
            "ORDER BY templates.name COLLATE NOCASE, templates.id",
    )
    fun getArchivedSequences(): List<LibrarySummaryRow>

    @Query(
        "SELECT templates.id, templates.name, templates.short_comment, templates.folder_id, " +
            "state.pinned_rank, state.last_used_at_ms, templates.deleted_at_ms, templates.time_tracking_mode " +
            "FROM activity_templates AS templates INNER JOIN activity_template_user_state AS state " +
            "ON state.activity_template_id = templates.id WHERE templates.deleted_at_ms IS NULL " +
            "AND state.pinned_rank IS NOT NULL ORDER BY state.pinned_rank, templates.name COLLATE NOCASE, templates.id",
    )
    fun getPinnedActivities(): List<LibrarySummaryRow>

    @Query(
        "SELECT templates.id, templates.name, templates.short_comment, templates.folder_id, " +
            "state.pinned_rank, state.last_used_at_ms, templates.deleted_at_ms, NULL AS time_tracking_mode " +
            "FROM sequence_templates AS templates INNER JOIN sequence_template_user_state AS state " +
            "ON state.sequence_template_id = templates.id WHERE templates.deleted_at_ms IS NULL " +
            "AND state.pinned_rank IS NOT NULL ORDER BY state.pinned_rank, templates.name COLLATE NOCASE, templates.id",
    )
    fun getPinnedSequences(): List<LibrarySummaryRow>

    @Query(
        "SELECT templates.id, templates.name, templates.short_comment, templates.folder_id, " +
            "state.pinned_rank, state.last_used_at_ms, templates.deleted_at_ms, templates.time_tracking_mode " +
            "FROM activity_templates AS templates INNER JOIN activity_template_user_state AS state " +
            "ON state.activity_template_id = templates.id WHERE templates.deleted_at_ms IS NULL " +
            "AND state.last_used_at_ms IS NOT NULL ORDER BY state.last_used_at_ms DESC, " +
            "templates.name COLLATE NOCASE, templates.id LIMIT :limit",
    )
    fun getRecentActivities(limit: Int): List<LibrarySummaryRow>

    @Query(
        "SELECT templates.id, templates.name, templates.short_comment, templates.folder_id, " +
            "state.pinned_rank, state.last_used_at_ms, templates.deleted_at_ms, NULL AS time_tracking_mode " +
            "FROM sequence_templates AS templates INNER JOIN sequence_template_user_state AS state " +
            "ON state.sequence_template_id = templates.id WHERE templates.deleted_at_ms IS NULL " +
            "AND state.last_used_at_ms IS NOT NULL ORDER BY state.last_used_at_ms DESC, " +
            "templates.name COLLATE NOCASE, templates.id LIMIT :limit",
    )
    fun getRecentSequences(limit: Int): List<LibrarySummaryRow>

    @Query(
        "SELECT activity_template_id AS template_id, tag_id FROM activity_template_tags " +
            "WHERE activity_template_id IN (:templateIds)",
    )
    fun getActivityTagLinks(templateIds: List<String>): List<LibraryTagLinkRow>

    @Query(
        "SELECT sequence_template_id AS template_id, tag_id FROM sequence_template_tags " +
            "WHERE sequence_template_id IN (:templateIds)",
    )
    fun getSequenceTagLinks(templateIds: List<String>): List<LibraryTagLinkRow>

    @Query("SELECT id FROM activity_templates WHERE id IN (:ids)")
    fun getExistingActivityIds(ids: List<String>): List<String>

    @Query("SELECT id FROM sequence_templates WHERE id IN (:ids)")
    fun getExistingSequenceIds(ids: List<String>): List<String>

    @Query("UPDATE activity_templates SET folder_id = :folderId WHERE id IN (:ids)")
    fun moveActivities(
        ids: List<String>,
        folderId: String?,
    ): Int

    @Query("UPDATE sequence_templates SET folder_id = :folderId WHERE id IN (:ids)")
    fun moveSequences(
        ids: List<String>,
        folderId: String?,
    ): Int

    @Query("UPDATE activity_templates SET folder_id = :destinationId WHERE folder_id = :sourceId")
    fun moveDirectActivities(
        sourceId: String,
        destinationId: String?,
    ): Int

    @Query("UPDATE sequence_templates SET folder_id = :destinationId WHERE folder_id = :sourceId")
    fun moveDirectSequences(
        sourceId: String,
        destinationId: String?,
    ): Int

    @Query(
        "UPDATE activity_templates SET deleted_at_ms = COALESCE(deleted_at_ms, :deletedAtMs), folder_id = NULL " +
            "WHERE folder_id IN (:folderIds)",
    )
    fun archiveActivitiesInFolders(
        folderIds: List<String>,
        deletedAtMs: Long,
    ): Int

    @Query(
        "UPDATE sequence_templates SET deleted_at_ms = COALESCE(deleted_at_ms, :deletedAtMs), folder_id = NULL " +
            "WHERE folder_id IN (:folderIds)",
    )
    fun archiveSequencesInFolders(
        folderIds: List<String>,
        deletedAtMs: Long,
    ): Int

    @Query("UPDATE activity_template_user_state SET pinned_rank = :rank WHERE activity_template_id = :id")
    fun setActivityPinnedRank(
        id: String,
        rank: Int?,
    ): Int

    @Query("UPDATE sequence_template_user_state SET pinned_rank = :rank WHERE sequence_template_id = :id")
    fun setSequencePinnedRank(
        id: String,
        rank: Int?,
    ): Int

    @Query(
        "UPDATE activity_template_user_state SET last_used_at_ms = " +
            "CASE WHEN last_used_at_ms IS NULL OR last_used_at_ms < :atMs THEN :atMs ELSE last_used_at_ms END " +
            "WHERE activity_template_id = :id",
    )
    fun touchActivity(
        id: String,
        atMs: Long,
    ): Int

    @Query(
        "UPDATE sequence_template_user_state SET last_used_at_ms = " +
            "CASE WHEN last_used_at_ms IS NULL OR last_used_at_ms < :atMs THEN :atMs ELSE last_used_at_ms END " +
            "WHERE sequence_template_id = :id",
    )
    fun touchSequence(
        id: String,
        atMs: Long,
    ): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun addActivityTag(link: ActivityTemplateTagEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun addSequenceTag(link: SequenceTemplateTagEntity): Long

    @Query("DELETE FROM activity_template_tags WHERE activity_template_id = :templateId AND tag_id = :tagId")
    fun removeActivityTag(
        templateId: String,
        tagId: String,
    ): Int

    @Query("DELETE FROM sequence_template_tags WHERE sequence_template_id = :templateId AND tag_id = :tagId")
    fun removeSequenceTag(
        templateId: String,
        tagId: String,
    ): Int
}
