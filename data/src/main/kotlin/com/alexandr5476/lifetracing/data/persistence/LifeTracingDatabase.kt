package com.alexandr5476.lifetracing.data.persistence

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        PlanActivityReplacement::class,
        HistoryFieldSet::class,
        HistoryGroupEntity::class,
        HistoryGroupMember::class,
        ContinuousState::class,
        FolderEntity::class,
        TagEntity::class,
        StatisticsSeriesEntity::class,
        ActivityTemplateEntity::class,
        ActivityTemplateSettingsEntity::class,
        ActivityTemplateUserStateEntity::class,
        ActivityTemplateFieldEntity::class,
        ActivityTemplateCategoryOptionEntity::class,
        ActivityTemplateTagEntity::class,
        ActivitySnapshotEntity::class,
        ActivitySnapshotSettingsEntity::class,
        ActivitySnapshotFieldEntity::class,
        ActivitySnapshotCategoryOptionEntity::class,
        ActivityExecutionEntity::class,
        ActivityExecutionPauseEntity::class,
        ActivityExecutionFieldValueEntity::class,
        SequenceTemplateEntity::class,
        SequenceTemplateSettingsEntity::class,
        SequenceTemplateUserStateEntity::class,
        SequenceTemplateFieldEntity::class,
        SequenceTemplateCategoryOptionEntity::class,
        SequenceTemplateTagEntity::class,
        SequenceNodeEntity::class,
        SequenceStepOverrideEntity::class,
        SequenceSnapshotEntity::class,
        SequenceSnapshotSettingsEntity::class,
        SequenceSnapshotFieldEntity::class,
        SequenceSnapshotCategoryOptionEntity::class,
        SequenceSnapshotNodeEntity::class,
        SequenceSnapshotStepOverrideEntity::class,
        SequenceExecutionEntity::class,
        SequenceHistoryComment::class,
        SequenceOccurrenceEntity::class,
        SequenceIntervalEntity::class,
        SequenceExecutionFieldValueEntity::class,
        ActiveSessionEntity::class,
        PlanEntryEntity::class,
    ],
    version = HISTORY_DISPLAY_VERSION,
    exportSchema = true,
)
@Suppress("TooManyFunctions")
internal abstract class LifeTracingDatabase : RoomDatabase() {
    abstract fun historyFieldDao(): HistoryFieldDao

    abstract fun previewDao(): PreviewDao

    abstract fun folderDao(): FolderDao

    abstract fun tagDao(): TagDao

    abstract fun statisticsSeriesDao(): StatisticsSeriesDao

    abstract fun statisticsDao(): StatisticsDao

    abstract fun libraryDao(): LibraryDao

    abstract fun activityTemplateDao(): ActivityTemplateDao

    abstract fun activitySnapshotDao(): ActivitySnapshotDao

    abstract fun activityExecutionDao(): ActivityExecutionDao

    abstract fun sequenceTemplateDao(): SequenceTemplateDao

    abstract fun sequenceSnapshotDao(): SequenceSnapshotDao

    abstract fun sequenceExecutionDao(): SequenceExecutionDao

    abstract fun activeSessionDao(): ActiveSessionDao

    abstract fun planEntryDao(): PlanEntryDao

    companion object {
        fun inMemoryBuilder(context: Context): Builder<LifeTracingDatabase> =
            Room
                .inMemoryDatabaseBuilder(context, LifeTracingDatabase::class.java)
                .addCallback(FRESH_SCHEMA_CALLBACK)
                .addMigrations(
                    MIGRATION_1_2,
                    MIGRATION_2_3,
                    MIGRATION_3_4,
                    MIGRATION_4_5,
                    MIGRATION_5_6,
                    MIGRATION_6_7,
                    MIGRATION_7_8,
                    MIGRATION_8_9,
                    MIGRATION_9_10,
                    MIGRATION_10_11,
                    MIGRATION_11_12,
                    MIGRATION_12_13,
                    MIGRATION_13_14,
                    MIGRATION_14_15,
                    MIGRATION_15_16,
                    MIGRATION_16_17,
                    MIGRATION_17_18,
                )

        fun builder(
            context: Context,
            name: String,
        ): Builder<LifeTracingDatabase> =
            Room
                .databaseBuilder(context, LifeTracingDatabase::class.java, name)
                .addCallback(DURABLE_WRITES)
                .addCallback(FRESH_SCHEMA_CALLBACK)
                .addMigrations(
                    MIGRATION_1_2,
                    MIGRATION_2_3,
                    MIGRATION_3_4,
                    MIGRATION_4_5,
                    MIGRATION_5_6,
                    MIGRATION_6_7,
                    MIGRATION_7_8,
                    MIGRATION_8_9,
                    MIGRATION_9_10,
                    MIGRATION_10_11,
                    MIGRATION_11_12,
                    MIGRATION_12_13,
                    MIGRATION_13_14,
                    MIGRATION_14_15,
                    MIGRATION_15_16,
                    MIGRATION_16_17,
                    MIGRATION_17_18,
                )

        // NORMAL can lose a completed transaction on a sudden shutdown, restoring the old live session.
        // Keep WAL and concurrent readers. Ask SQLite to sync the commit before publishing its result.
        private const val SYNC_COMMIT = "PRAGMA synchronous = FULL"
        private val DURABLE_WRITES =
            object : Callback() {
                override fun onOpen(db: SupportSQLiteDatabase) {
                    if (db.isExecPerConnectionSQLSupported) {
                        db.execPerConnectionSQL(SYNC_COMMIT, emptyArray())
                    } else {
                        db.execSQL(SYNC_COMMIT)
                    }
                }
            }

        private val FRESH_SCHEMA_CALLBACK =
            object : Callback() {
                override fun onOpen(db: SupportSQLiteDatabase) {
                    reconcileHistoryGroupHooks(db)
                    HistoryGroupEndpoints.upgradeIfNeeded(db)
                }

                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL("DROP TABLE IF EXISTS plan_activity_replacements")
                    db.execSQL("DROP TABLE IF EXISTS activity_history_field_sets")
                    PlanEntrySchemaV9.dropPlan(db)
                    ActiveSessionSchemaV8.drop(db)
                    SequenceExecutionSchemaV7.drop(db)
                    SequenceSnapshotSchemaV6.drop(db)
                    SequenceTemplateSchemaV5.drop(db)
                    ActivityExecutionSchemaV4.drop(db)
                    ActivitySnapshotSchemaV3.drop(db)
                    ActivityTemplateSchemaV2.recreate(db)
                    ActivitySnapshotSchemaV3.create(db)
                    ActivityExecutionSchemaV4.createAndSeed(db)
                    SequenceTemplateSchemaV5.create(db)
                    SequenceSnapshotSchemaV6.create(db)
                    SequenceExecutionSchemaV7.create(db)
                    ActiveSessionSchemaV8.create(db)
                    PlanEntrySchemaV9.migrate(db)
                    HistoryDiscoveryIndexSchemaV10.create(db)
                    MIGRATION_11_12.migrate(db)
                    MIGRATION_14_15.migrate(db)
                    MIGRATION_15_16.migrate(db)
                    MIGRATION_16_17.migrate(db)
                    MIGRATION_17_18.migrate(db)
                    installContinuousTriggers(db)
                }
            }
    }
}
