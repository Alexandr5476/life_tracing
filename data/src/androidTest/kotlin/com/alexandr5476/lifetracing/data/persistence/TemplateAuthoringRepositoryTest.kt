@file:Suppress("LongMethod", "LongParameterList")

package com.alexandr5476.lifetracing.data.persistence

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.alexandr5476.lifetracing.domain.ActivityConfigSnapshot
import com.alexandr5476.lifetracing.domain.ActivityFieldDraft
import com.alexandr5476.lifetracing.domain.ActivitySnapshotCategoryOptionDraft
import com.alexandr5476.lifetracing.domain.ActivitySnapshotCategoryOptionId
import com.alexandr5476.lifetracing.domain.ActivitySnapshotDisplayResolver
import com.alexandr5476.lifetracing.domain.ActivitySnapshotDraft
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFieldDraft
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFieldId
import com.alexandr5476.lifetracing.domain.ActivitySnapshotId
import com.alexandr5476.lifetracing.domain.ActivityStepDraft
import com.alexandr5476.lifetracing.domain.ActivityTemplateDraft
import com.alexandr5476.lifetracing.domain.ActivityTemplateFieldId
import com.alexandr5476.lifetracing.domain.ActivityTemplateId
import com.alexandr5476.lifetracing.domain.ActivityTemplateSourceStatus
import com.alexandr5476.lifetracing.domain.CatalogLocation
import com.alexandr5476.lifetracing.domain.CatalogRequest
import com.alexandr5476.lifetracing.domain.CategoryOptionId
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.DraftIdentity
import com.alexandr5476.lifetracing.domain.Folder
import com.alexandr5476.lifetracing.domain.FolderId
import com.alexandr5476.lifetracing.domain.LinkedStepPropagationMode
import com.alexandr5476.lifetracing.domain.SequenceCategoryOptionDraft
import com.alexandr5476.lifetracing.domain.SequenceFieldDraft
import com.alexandr5476.lifetracing.domain.SequenceNodeDraft
import com.alexandr5476.lifetracing.domain.SequenceNodeId
import com.alexandr5476.lifetracing.domain.SequenceRepeatBlockDraft
import com.alexandr5476.lifetracing.domain.SequenceStepOverrides
import com.alexandr5476.lifetracing.domain.SequenceTemplateDraft
import com.alexandr5476.lifetracing.domain.SequenceTemplateFieldId
import com.alexandr5476.lifetracing.domain.SequenceTemplateId
import com.alexandr5476.lifetracing.domain.StatisticsSeriesId
import com.alexandr5476.lifetracing.domain.StepActivityDraft
import com.alexandr5476.lifetracing.domain.Tag
import com.alexandr5476.lifetracing.domain.TagId
import com.alexandr5476.lifetracing.domain.TemplateLibraryPlacement
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import com.alexandr5476.lifetracing.domain.toAuthoringDraft
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Duration
import java.time.Instant
import java.util.Collections
import java.util.concurrent.Executor

@RunWith(AndroidJUnit4::class)
class TemplateAuthoringRepositoryTest {
    private lateinit var database: LifeTracingDatabase
    private lateinit var repository: TemplateAuthoringRepository
    private lateinit var baseIds: TemplateAuthoringIds
    private val observedQueries = Collections.synchronizedList(mutableListOf<Pair<String, Int>>())

    @Before
    fun setUp() {
        database =
            LifeTracingDatabase
                .inMemoryBuilder(ApplicationProvider.getApplicationContext<Context>())
                .allowMainThreadQueries()
                .setQueryCallback({ sql, args ->
                    observedQueries += sql to args.size
                }, Executor { it.run() })
                .build()
        baseIds = deterministicIds("test")
        repository = TemplateAuthoringRepository(database, baseIds)
    }

    @After
    fun tearDown() = database.close()

    @Test
    fun runtimeCatalogReadsShareTheAuthoringTransaction() {
        val repositories = LifeTracingRepositories(database)
        database.runInTransaction {
            val created = repositories.authoring.createActivityTemplate(activityDraft(), createdAt = at(1))
            assertEquals(
                created.id,
                repositories.library
                    .stepChoices(CatalogRequest(limit = 1))
                    .items
                    .single()
                    .activityId,
            )
        }
    }

    @Test
    fun activityCreateNoOpPresentationSemanticAndReplacementFollowOneBoundary() {
        database.folderDao().insert(Folder(FolderId("folder"), "Folder", null, at(0), at(0)).toEntity())
        database.tagDao().insert(Tag(TagId("tag"), "Tag", at(0), at(0)).toEntity())
        val created =
            repository.createActivityTemplate(
                activityDraft(),
                TemplateLibraryPlacement(FolderId("folder"), setOf(TagId("tag"))),
                at(1),
            )

        assertEquals(1L, created.revision)
        assertEquals("ACTIVITY", database.statisticsSeriesDao().getById(created.statisticsSeriesId.value)?.kind)
        assertEquals(FolderId("folder"), created.folderId)
        assertEquals(setOf(TagId("tag")), created.tagIds)
        assertNull(database.activityTemplateDao().getUserState(created.id.value)?.pinnedRank)
        assertNull(database.activityTemplateDao().getUserState(created.id.value)?.lastUsedAtMs)
        assertEquals(0, count("activity_snapshots"))

        val unchanged = repository.saveActivityTemplate(created.id, 1, created.toAuthoringDraft(), at(2))
        assertEquals(created.updatedAt, unchanged.updatedAt)
        assertEquals(1L, unchanged.revision)

        val renamedDraft =
            unchanged.toAuthoringDraft().let { draft ->
                draft.copy(fields = listOf(draft.fields.single().copy(name = "Route distance")))
            }
        val presentation = repository.saveActivityTemplate(created.id, 1, renamedDraft, at(3))
        assertEquals(1L, presentation.revision)
        assertEquals(created.updatedAt, presentation.updatedAt)
        assertEquals("Route distance", presentation.fields.single().name)
        assertEquals(at(3), presentation.fields.single().updatedAt)

        val semantic =
            repository.saveActivityTemplate(
                created.id,
                1,
                presentation.toAuthoringDraft().copy(name = "Hiking", shortComment = "New configuration"),
                at(4),
            )
        assertEquals(2L, semantic.revision)
        assertEquals(at(4), semantic.updatedAt)
        assertEquals(created.statisticsSeriesId, semantic.statisticsSeriesId)
        assertEquals("Hiking", database.statisticsSeriesDao().getById(created.statisticsSeriesId.value)?.displayName)
        assertThrows(IllegalArgumentException::class.java) {
            repository.saveActivityTemplate(created.id, 1, semantic.toAuthoringDraft(), at(5))
        }

        val oldFieldId = semantic.fields.single().id
        val replacementDraft =
            semantic.toAuthoringDraft().copy(
                fields =
                    listOf(
                        semantic.toAuthoringDraft().fields.single().copy(
                            identity = DraftIdentity.New("replacement"),
                            unit = "m",
                        ),
                    ),
            )
        val replaced = repository.saveActivityTemplate(created.id, 2, replacementDraft, at(5))
        assertEquals(3L, replaced.revision)
        val unitReplacementId = replaced.fields.single { it.deletedAt == null }.id
        assertNotEquals(oldFieldId, unitReplacementId)
        assertNotNull(replaced.fields.single { it.id == oldFieldId }.deletedAt)

        val typeReplaced =
            repository.saveActivityTemplate(
                created.id,
                3,
                replaced.toAuthoringDraft().let { current ->
                    current.copy(
                        fields =
                            listOf(
                                current.fields.single().copy(
                                    identity = DraftIdentity.New("type-replacement"),
                                    type = CustomFieldType.TEXT,
                                    unit = null,
                                    displayPrecision = null,
                                    defaultNumberScaled = null,
                                    defaultText = "note",
                                    isMainValue = false,
                                ),
                            ),
                    )
                },
                at(6),
            )
        assertEquals(4L, typeReplaced.revision)
        assertNotEquals(unitReplacementId, typeReplaced.fields.single { it.deletedAt == null }.id)
        assertNotNull(typeReplaced.fields.single { it.id == unitReplacementId }.deletedAt)
    }

    @Test
    fun sourceStatusProjectionDeduplicatesChunksAndDoesNotHydrateActivityAggregates() {
        val active = repository.createActivityTemplate(activityDraft(), createdAt = at(1))
        val archived = repository.createActivityTemplate(activityDraft(), createdAt = at(2))
        database.activityTemplateDao().archive(archived.id.value, at(3).toEpochMilli())
        val ids =
            buildList {
                add(active.id)
                add(active.id)
                add(archived.id)
                repeat(899) { add(ActivityTemplateId("missing-$it")) }
            }
        observedQueries.clear()

        val statuses = repository.getActivityTemplateSourceStatuses(ids)
        val queries = observedQueriesSnapshot()

        assertEquals(active.name, statuses.getValue(active.id).name)
        assertEquals(archived.name, statuses.getValue(archived.id).name)
        assertEquals(false, statuses.getValue(active.id).isArchived)
        assertEquals(active.revision, statuses.getValue(active.id).revision)
        assertEquals(true, statuses.getValue(archived.id).isArchived)
        val statusBindCounts =
            queries
                .filter { it.first.startsWith("SELECT id, revision, deleted_at_ms, name FROM activity_templates") }
                .map(Pair<String, Int>::second)
        assertEquals(listOf(900, 1), statusBindCounts)
        assertFalse(queries.any { it.first.contains("activity_template_settings") })
        assertFalse(queries.any { it.first.contains("activity_template_fields") })
    }

    @Test
    fun folderedActivityCatalogSelectionPersistsFrozenSourceProvenanceWithoutPerTemplateReads() {
        database.folderDao().insert(Folder(FolderId("folder"), "Folder", null, at(0), at(0)).toEntity())
        val source =
            repository.createActivityTemplate(
                activityDraft(),
                TemplateLibraryPlacement(folderId = FolderId("folder")),
                at(1),
            )
        observedQueries.clear()

        val choice =
            LibraryRepository
                .create(database)
                .stepChoices(CatalogRequest(CatalogLocation(folderId = FolderId("folder")), limit = 50))
                .items
                .single()
        val catalogSql = observedQueriesSnapshot().map(Pair<String, Int>::first)
        val sequence =
            repository.createSequenceTemplate(
                SequenceTemplateDraft(
                    "From picker",
                    null,
                    nodes = listOf(sourceStep("picked", 0, choice.activityId)),
                ),
                createdAt = at(2),
            )

        val snapshot = repository.getStepSnapshot(sequence.id, sequence.nodes.flatMap { it.stepIds() }.single())!!
        assertEquals(source.id, snapshot.sourceTemplateId)
        assertEquals(source.revision, snapshot.sourceRevision)
        assertEquals(source.statisticsSeriesId, snapshot.statisticsSeriesId)
        assertEquals(
            1,
            catalogSql.count { "LEFT JOIN activity_template_fields" in it },
        )
        assertEquals(0, catalogSql.count { it.startsWith("SELECT * FROM activity_templates WHERE id =") })
    }

    @Test
    fun retainedActivityFieldRejectsTypeAndUnitMutationWithoutPartialPersistence() {
        val number = repository.createActivityTemplate(activityDraft(), createdAt = at(1))
        val numberDraft = number.toAuthoringDraft()

        assertThrows(IllegalArgumentException::class.java) {
            repository.saveActivityTemplate(
                number.id,
                number.revision,
                numberDraft.copy(fields = listOf(numberDraft.fields.single().copy(unit = "m"))),
                at(2),
            )
        }
        assertEquals(number, repository.getActivityTemplate(number.id))

        val unitReplacement =
            repository.saveActivityTemplate(
                number.id,
                number.revision,
                numberDraft.copy(
                    fields =
                        listOf(
                            numberDraft.fields.single().copy(
                                identity = DraftIdentity.New("unit-replacement"),
                                unit = "m",
                            ),
                        ),
                ),
                at(2),
            )
        assertEquals(2L, unitReplacement.revision)
        assertNotEquals(number.fields.single().id, unitReplacement.fields.single { it.deletedAt == null }.id)
        assertNotNull(unitReplacement.fields.single { it.id == number.fields.single().id }.deletedAt)

        val category = repository.createActivityTemplate(categoryActivityDraft(), createdAt = at(10))
        val categoryDraft = category.toAuthoringDraft()
        val retainedTypeMutation =
            categoryDraft.copy(
                fields =
                    listOf(
                        categoryDraft.fields.single().copy(
                            type = CustomFieldType.TEXT,
                            defaultCategoryOption = null,
                            defaultText = "note",
                            categoryOptions = emptyList(),
                        ),
                    ),
            )

        assertThrows(IllegalArgumentException::class.java) {
            repository.saveActivityTemplate(category.id, category.revision, retainedTypeMutation, at(11))
        }
        val afterRejectedType = requireNotNull(repository.getActivityTemplate(category.id))
        assertEquals(category.revision, afterRejectedType.revision)
        assertEquals(category.fields, afterRejectedType.fields)

        val typeReplacement =
            repository.saveActivityTemplate(
                category.id,
                category.revision,
                retainedTypeMutation.copy(
                    fields =
                        listOf(
                            retainedTypeMutation.fields.single().copy(
                                identity = DraftIdentity.New("type-replacement"),
                            ),
                        ),
                ),
                at(11),
            )
        assertEquals(2L, typeReplacement.revision)
        assertEquals(CustomFieldType.TEXT, typeReplacement.fields.single { it.deletedAt == null }.type)
        assertNotEquals(category.fields.single().id, typeReplacement.fields.single { it.deletedAt == null }.id)
        assertNotNull(typeReplacement.fields.single { it.id == category.fields.single().id }.deletedAt)
    }

    @Test
    fun optionLabelRenameIsPresentationOnlyAndCreateCollisionRollsBack() {
        val created = repository.createActivityTemplate(categoryActivityDraft(), createdAt = at(1))
        val draft = created.toAuthoringDraft()
        val renamedOption =
            draft.fields
                .single()
                .categoryOptions
                .single()
                .copy(label = "Hard")
        val renamed =
            repository.saveActivityTemplate(
                created.id,
                1,
                draft.copy(
                    fields = listOf(draft.fields.single().copy(categoryOptions = listOf(renamedOption))),
                ),
                at(2),
            )
        assertEquals(1L, renamed.revision)
        assertEquals(created.updatedAt, renamed.updatedAt)
        assertEquals(
            "Hard",
            renamed.fields
                .single()
                .categoryOptions
                .single()
                .label,
        )
        val renamedOptionId =
            renamed.fields
                .single()
                .categoryOptions
                .single()
                .id
        val added =
            repository.saveActivityTemplate(
                renamed.id,
                1,
                renamed.toAuthoringDraft().let { current ->
                    current.copy(
                        fields =
                            listOf(
                                current.fields.single().copy(
                                    categoryOptions =
                                        current.fields.single().categoryOptions +
                                            com.alexandr5476.lifetracing.domain.ActivityCategoryOptionDraft(
                                                DraftIdentity.New("medium"),
                                                1,
                                                "Medium",
                                            ),
                                ),
                            ),
                    )
                },
                at(3),
            )
        val activeAddedOptions =
            added.fields
                .single()
                .categoryOptions
                .filterNot { it.isArchived }
        assertEquals(renamedOptionId, activeAddedOptions.single { it.label == "Hard" }.id)
        assertNotEquals(renamedOptionId, activeAddedOptions.single { it.label == "Medium" }.id)

        val removedSelected =
            repository.saveActivityTemplate(
                added.id,
                2,
                added.toAuthoringDraft().let { current ->
                    current.copy(
                        fields =
                            listOf(
                                current.fields.single().copy(
                                    defaultCategoryOption = null,
                                    categoryOptions =
                                        current.fields
                                            .single()
                                            .categoryOptions
                                            .filter { it.label == "Medium" },
                                ),
                            ),
                    )
                },
                at(4),
            )
        assertNull(removedSelected.fields.single().defaultCategoryOptionId)
        assertTrue(
            removedSelected.fields
                .single()
                .categoryOptions
                .single { it.id == renamedOptionId }
                .isArchived,
        )
        assertEquals(
            listOf("Medium"),
            removedSelected.fields
                .single()
                .categoryOptions
                .filterNot {
                    it.isArchived
                }.map { it.label },
        )

        // Canonical reads interleave archived options by persisted position; resolution appends them.
        val canonical = requireNotNull(repository.getActivityTemplate(removedSelected.id))
        assertEquals(3L, canonical.revision)
        assertTrue(
            canonical.fields
                .single()
                .categoryOptions
                .first()
                .isArchived,
        )
        val noOp =
            repository.saveActivityTemplate(
                canonical.id,
                canonical.revision,
                canonical.toAuthoringDraft(),
                at(5),
            )
        assertEquals(canonical, noOp)
        assertEquals(canonical, repository.getActivityTemplate(canonical.id))

        val colliding =
            TemplateAuthoringRepository(
                database,
                baseIds.copy(nextStatisticsSeriesId = { created.statisticsSeriesId }),
            )
        val templateCount = count("activity_templates")
        assertThrows(SQLiteConstraintException::class.java) {
            colliding.createActivityTemplate(activityDraft(), createdAt = at(3))
        }
        assertEquals(templateCount, count("activity_templates"))
    }

    @Test
    fun renamingSourceWhileSequenceIsOpenNeverTurnsStructureOnlySaveIntoALocalEdit() {
        val source = repository.createActivityTemplate(activityDraft(), createdAt = at(1))
        val sequence = repository.createSequenceTemplate(sequenceDraft(source.id), createdAt = at(2))
        val original = sequence.nodes.flatMap { it.stepIds() }.first()
        val state = requireNotNull(repository.getSequenceTemplateAuthoringState(sequence.id))
        val draft = state.toAuthoringDraft()
        repository.saveActivityTemplate(
            source.id,
            source.revision,
            source.toAuthoringDraft().copy(name = "Hiking"),
            at(3),
        )
        val moved =
            draft.nodes.reversed().mapIndexed { position, node ->
                when (node) {
                    is SequenceNodeDraft.Step -> SequenceNodeDraft.Step(node.value.copy(position = position))
                    is SequenceNodeDraft.Repeat -> SequenceNodeDraft.Repeat(node.value.copy(position = position))
                }
            }
        val saved = repository.saveSequenceTemplate(sequence.id, sequence.revision, draft.copy(nodes = moved), at(4))
        assertEquals(state.activitySnapshots.keys, snapshots(saved.id).keys)
        val step = requireNotNull(repository.getStepSnapshot(saved.id, original))
        assertFalse(step.locallyModified)
        assertEquals("Hiking", step.name)
        assertEquals(2L, saved.revision)
    }

    @Test
    fun duplicatedStepSurvivesConcurrentRenameWithSourceStillAttached() {
        val source = repository.createActivityTemplate(activityDraft(), createdAt = at(1))
        val sequence = repository.createSequenceTemplate(singleStepSequence(source.id, "walking"), createdAt = at(2))
        val original = sequence.nodes.flatMap { it.stepIds() }.single()
        val draft = requireNotNull(repository.getSequenceTemplateAuthoringState(sequence.id)).toAuthoringDraft()
        val copied = draft.withDuplicate(draft.duplicateActivity(original), "copy")
        repository.saveActivityTemplate(
            source.id,
            source.revision,
            source.toAuthoringDraft().copy(name = "Hiking"),
            at(3),
        )
        val saved = repository.saveSequenceTemplate(sequence.id, sequence.revision, copied, at(4))
        val snapshots = snapshots(saved.id).values
        assertEquals(2, snapshots.size)
        assertTrue(snapshots.all { it.name == "Hiking" && !it.locallyModified && it.sourceTemplateId == source.id })
    }

    @Test
    fun sequenceCreateReorderLocalSourceRoundTripsAndSaveAsNewPreserveHistory() {
        val source = repository.createActivityTemplate(activityDraft(), createdAt = at(1))
        val sequence = repository.createSequenceTemplate(sequenceDraft(source.id), createdAt = at(2))
        val authoringState = repository.getSequenceTemplateAuthoringState(sequence.id)!!
        val snapshots = authoringState.activitySnapshots
        assertEquals(sequence, authoringState.sequence)
        assertEquals(sequence.toAuthoringDraft(snapshots), authoringState.toAuthoringDraft())
        val originalIds = snapshots.keys
        val sourceStep = sequence.nodes.flatMap { it.stepIds() }.first()
        val sourceSnapshot = repository.getStepSnapshot(sequence.id, sourceStep)!!
        assertEquals(source.id, sourceSnapshot.sourceTemplateId)
        assertEquals(source.statisticsSeriesId, sourceSnapshot.statisticsSeriesId)
        assertFalse(sourceSnapshot.locallyModified)
        val localStep = sequence.nodes.flatMap { it.stepIds() }.last()
        val savedStep = requireNotNull(repository.getStepSnapshot(sequence.id, localStep))
        val localTemplate = requireNotNull(repository.getActivityTemplate(requireNotNull(savedStep.sourceTemplateId)))
        assertEquals(savedStep.name, localTemplate.name)
        assertEquals(localTemplate.statisticsSeriesId, savedStep.statisticsSeriesId)
        val templateCount = count("activity_templates")

        val reorderedDraft =
            sequence.toAuthoringDraft(snapshots).let { draft ->
                draft.copy(
                    nodes =
                        draft.nodes.reversed().mapIndexed { position, node ->
                            when (node) {
                                is SequenceNodeDraft.Step ->
                                    SequenceNodeDraft.Step(node.value.copy(position = position))
                                is SequenceNodeDraft.Repeat ->
                                    SequenceNodeDraft.Repeat(node.value.copy(position = position))
                            }
                        },
                )
            }
        val reordered = repository.saveSequenceTemplate(sequence.id, 1, reorderedDraft, at(3))
        assertEquals(2L, reordered.revision)
        assertEquals(templateCount, count("activity_templates"))
        assertEquals(originalIds, snapshots(reordered.id).keys)
        val noOp =
            repository.saveSequenceTemplate(
                reordered.id,
                2,
                reordered.toAuthoringDraft(snapshots(reordered.id)),
                at(4),
            )
        assertEquals(reordered.updatedAt, noOp.updatedAt)
        assertEquals(2L, noOp.revision)

        val oldSnapshotId = repository.getStepSnapshot(sequence.id, sourceStep)!!.id
        val locallyEdited =
            repository.saveStepConfiguration(
                sequence.id,
                sourceStep,
                2,
                repository
                    .getStepSnapshot(sequence.id, sourceStep)!!
                    .toAuthoringDraft()
                    .copy(
                        name = "Route walk",
                        fields =
                            sourceSnapshot.toAuthoringDraft().fields.map {
                                it.copy(localNameOverride = "Route distance")
                            },
                    ),
                at(4),
            )
        val localSnapshot = repository.getStepSnapshot(sequence.id, sourceStep)!!
        assertEquals(3L, locallyEdited.revision)
        assertTrue(localSnapshot.locallyModified)
        assertEquals(source.id, localSnapshot.sourceTemplateId)
        assertEquals(source.statisticsSeriesId, localSnapshot.statisticsSeriesId)
        assertEquals("Route distance", localSnapshot.fields.single().localNameOverride)
        assertNull(database.activitySnapshotDao().getById(oldSnapshotId.value))
        insertSequenceSnapshotReference("source-action-frozen", localSnapshot.id.value)
        insertSequenceOccurrenceReference("source-action-runtime", localSnapshot.id.value)
        insertExecution("source-action-child", localSnapshot)
        val frozenSnapshot = database.sequenceSnapshotDao().getAggregate("source-action-frozen")
        val frozenOccurrences = database.sequenceExecutionDao().getOccurrences("source-action-runtime")
        val frozenChild = database.activityExecutionDao().getById("source-action-child")

        val updatedSource =
            repository.updateSourceTemplateFromStep(
                sequence.id,
                sourceStep,
                3,
                ActivityTemplateSourceStatus(source.id, 1, false, source.name),
                at(5),
            )
        assertEquals("Route walk", updatedSource.name)
        assertEquals("Route distance", updatedSource.fields.single().name)
        assertEquals(1L, updatedSource.revision)
        assertEquals(localSnapshot.id, repository.getStepSnapshot(sequence.id, sourceStep)?.id)
        assertEquals(3L, repository.getSequenceTemplate(sequence.id)?.revision)

        val refreshed = repository.updateStepFromSourceTemplate(sequence.id, sourceStep, 3, at(6))
        val refreshedSnapshot = repository.getStepSnapshot(sequence.id, sourceStep)!!
        assertEquals(4L, refreshed.revision)
        assertEquals(1L, refreshedSnapshot.sourceRevision)
        assertFalse(refreshedSnapshot.locallyModified)
        assertEquals("Route walk", refreshedSnapshot.name)
        assertNull(refreshedSnapshot.fields.single().localNameOverride)
        assertEquals("Route distance", refreshedSnapshot.fields.single().nameAtCreation)

        val savedAsNew = repository.saveStepAsNewActivityTemplate(sequence.id, sourceStep, 4, savedAt = at(7))
        val relinked = repository.getStepSnapshot(sequence.id, sourceStep)!!
        assertNotEquals(source.id, savedAsNew.id)
        assertNotEquals(source.statisticsSeriesId, savedAsNew.statisticsSeriesId)
        assertEquals(savedAsNew.id, relinked.sourceTemplateId)
        assertEquals(1L, relinked.sourceRevision)
        assertFalse(relinked.locallyModified)
        assertEquals("Route walk", repository.getActivityTemplate(source.id)?.name)
        assertEquals(frozenSnapshot, database.sequenceSnapshotDao().getAggregate("source-action-frozen"))
        assertEquals(frozenOccurrences, database.sequenceExecutionDao().getOccurrences("source-action-runtime"))
        assertEquals(frozenChild, database.activityExecutionDao().getById("source-action-child"))
        assertEquals(localSnapshot, database.activitySnapshotDao().getAggregate(localSnapshot.id.value)?.toDomain())
    }

    @Test
    fun saveStepAsNewCollisionRollsBackCreationAndRelinkCompletely() {
        val source = repository.createActivityTemplate(activityDraft(), createdAt = at(1))
        val sequence = repository.createSequenceTemplate(singleStepSequence(source.id, "collision"), createdAt = at(2))
        val step = sequence.nodes.flatMap { it.stepIds() }.single()
        val before = requireNotNull(repository.getSequenceTemplateAuthoringState(sequence.id))
        val templateCount = count("activity_templates")
        val seriesCount = count("statistics_series")
        val snapshotCount = count("activity_snapshots")
        val colliding =
            TemplateAuthoringRepository(
                database,
                baseIds.copy(nextStatisticsSeriesId = { source.statisticsSeriesId }),
            )

        assertThrows(SQLiteConstraintException::class.java) {
            colliding.saveStepAsNewActivityTemplate(sequence.id, step, 1, savedAt = at(3))
        }

        assertEquals(before, repository.getSequenceTemplateAuthoringState(sequence.id))
        assertEquals(templateCount, count("activity_templates"))
        assertEquals(seriesCount, count("statistics_series"))
        assertEquals(snapshotCount, count("activity_snapshots"))
    }

    @Test
    fun updatingASourceFromALocalStepRejectsAnInterveningRenameAtTheSameRevision() {
        val source = repository.createActivityTemplate(activityDraft(), createdAt = at(1))
        val sequence = repository.createSequenceTemplate(singleStepSequence(source.id, "rename"), createdAt = at(2))
        val step = sequence.nodes.flatMap { it.stepIds() }.single()
        val local =
            requireNotNull(
                repository.getStepSnapshot(sequence.id, step),
            ).toAuthoringDraft().copy(name = "Local")
        val edited = repository.saveStepConfiguration(sequence.id, step, 1, local, at(3))
        val opened = repository.getActivityTemplateSourceStatuses(listOf(source.id)).getValue(source.id)
        val renamed =
            repository.saveActivityTemplate(
                source.id,
                source.revision,
                source.toAuthoringDraft().copy(name = "Renamed"),
                at(4),
            )
        assertEquals(opened.revision, renamed.revision)
        val before = repository.getSequenceTemplateAuthoringState(sequence.id)
        assertThrows(IllegalArgumentException::class.java) {
            repository.updateSourceTemplateFromStep(sequence.id, step, edited.revision, opened, at(5))
        }
        assertEquals(renamed, repository.getActivityTemplate(source.id))
        assertEquals(before, repository.getSequenceTemplateAuthoringState(sequence.id))
    }

    @Test
    fun staleSequenceAndSourceRevisionsLeaveSourceActionStateUntouched() {
        val source = repository.createActivityTemplate(activityDraft(), createdAt = at(1))
        val sequence = repository.createSequenceTemplate(singleStepSequence(source.id, "stale"), createdAt = at(2))
        val step = sequence.nodes.flatMap { it.stepIds() }.single()
        val updatedSource =
            repository.saveActivityTemplate(
                source.id,
                1,
                source.toAuthoringDraft().copy(name = "New source revision", shortComment = "New configuration"),
                at(3),
            )
        val before = requireNotNull(repository.getSequenceTemplateAuthoringState(sequence.id))

        assertThrows(IllegalArgumentException::class.java) {
            repository.updateStepFromSourceTemplate(sequence.id, step, 0, at(4))
        }
        assertThrows(IllegalArgumentException::class.java) {
            repository.updateSourceTemplateFromStep(
                sequence.id,
                step,
                1,
                ActivityTemplateSourceStatus(source.id, 1, false, source.name),
                at(4),
            )
        }

        assertEquals(before, repository.getSequenceTemplateAuthoringState(sequence.id))
        assertEquals(updatedSource, repository.getActivityTemplate(source.id))
    }

    @Test
    fun representativeSequenceFieldEvolutionAndExplicitZeroOverrideRoundTripInOneRevision() {
        val source = repository.createActivityTemplate(activityDraft(), createdAt = at(1))
        val initial =
            SequenceTemplateDraft(
                "Representative",
                "Initial",
                settings =
                    com.alexandr5476.lifetracing.domain.SequenceTemplateSettings(
                        sequenceStartCountdown = Duration.ofSeconds(3),
                        beforeEachStepCountdown = Duration.ofSeconds(4),
                    ),
                fields =
                    listOf(
                        SequenceFieldDraft(DraftIdentity.New("discard-sequence"), 0, "Discard", CustomFieldType.TEXT),
                        SequenceFieldDraft(
                            DraftIdentity.New("sequence-category"),
                            1,
                            "Mood",
                            CustomFieldType.CATEGORY,
                            defaultCategoryOption = DraftIdentity.New("calm"),
                            categoryOptions =
                                listOf(
                                    SequenceCategoryOptionDraft(DraftIdentity.New("calm"), 0, "Calm"),
                                    SequenceCategoryOptionDraft(DraftIdentity.New("focused"), 1, "Focused"),
                                ),
                        ),
                        SequenceFieldDraft(
                            DraftIdentity.New("main"),
                            2,
                            "Volume",
                            CustomFieldType.NUMBER,
                            unit = "reps",
                            defaultNumberScaled = 12,
                            isMainValue = true,
                        ),
                    ),
                nodes =
                    listOf(
                        SequenceNodeDraft.Step(
                            ActivityStepDraft(
                                DraftIdentity.New("source"),
                                0,
                                StepActivityDraft.FromTemplate(source.id),
                                SequenceStepOverrides(startCountdown = Duration.ZERO),
                            ),
                        ),
                        SequenceNodeDraft.Repeat(
                            SequenceRepeatBlockDraft(
                                DraftIdentity.New("repeat"),
                                1,
                                2,
                                listOf(
                                    ActivityStepDraft(
                                        DraftIdentity.New("local"),
                                        0,
                                        StepActivityDraft.Local(
                                            ActivitySnapshotDraft(
                                                "Local",
                                                null,
                                                TimeTrackingMode.NO_LIVE_TRACKING,
                                                null,
                                                fields =
                                                    listOf(
                                                        ActivitySnapshotFieldDraft(
                                                            DraftIdentity.New("discard-local"),
                                                            null,
                                                            0,
                                                            "Discard",
                                                            type = CustomFieldType.TEXT,
                                                        ),
                                                        ActivitySnapshotFieldDraft(
                                                            DraftIdentity.New("local-category"),
                                                            null,
                                                            1,
                                                            "Difficulty",
                                                            type = CustomFieldType.CATEGORY,
                                                            defaultCategoryOption = DraftIdentity.New("easy"),
                                                            categoryOptions =
                                                                listOf(
                                                                    ActivitySnapshotCategoryOptionDraft(
                                                                        DraftIdentity.New("easy"),
                                                                        null,
                                                                        0,
                                                                        "Easy",
                                                                    ),
                                                                    ActivitySnapshotCategoryOptionDraft(
                                                                        DraftIdentity.New("hard"),
                                                                        null,
                                                                        1,
                                                                        "Hard",
                                                                    ),
                                                                ),
                                                        ),
                                                    ),
                                            ),
                                        ),
                                        SequenceStepOverrides(startCountdown = Duration.ofSeconds(5)),
                                    ),
                                    ActivityStepDraft(
                                        DraftIdentity.New("inherited"),
                                        1,
                                        StepActivityDraft.FromTemplate(source.id),
                                    ),
                                ),
                            ),
                        ),
                    ),
            )
        val created = repository.createSequenceTemplate(initial, createdAt = at(2))
        val loaded = repository.getSequenceTemplateAuthoringState(created.id)!!.toAuthoringDraft()
        val category = loaded.fields[1]
        val main = loaded.fields[2]
        val sourceStep = loaded.nodes[0] as SequenceNodeDraft.Step
        val repeat = loaded.nodes[1] as SequenceNodeDraft.Repeat
        val step = repeat.value.children.first()
        val existing = step.activity as StepActivityDraft.Existing
        val localCategory = existing.configuration.fields[1]
        val saved =
            repository.saveSequenceTemplate(
                created.id,
                1,
                loaded.copy(
                    name = "Representative edited",
                    shortComment = "Edited",
                    fields =
                        listOf(
                            category.copy(
                                position = 0,
                                categoryOptions =
                                    listOf(
                                        category.categoryOptions[1].copy(position = 0),
                                        SequenceCategoryOptionDraft(DraftIdentity.New("energized"), 1, "Energized"),
                                    ),
                                defaultCategoryOption = DraftIdentity.New("energized"),
                            ),
                            main.copy(position = 1),
                            SequenceFieldDraft(DraftIdentity.New("notes"), 2, "Notes", CustomFieldType.TEXT),
                        ),
                    nodes =
                        listOf(
                            sourceStep,
                            SequenceNodeDraft.Repeat(
                                repeat.value.copy(
                                    children =
                                        listOf(
                                            step.copy(
                                                activity =
                                                    existing.copy(
                                                        configuration =
                                                            existing.configuration.copy(
                                                                fields =
                                                                    listOf(
                                                                        localCategory.copy(
                                                                            position = 0,
                                                                            categoryOptions =
                                                                                listOf(
                                                                                    localCategory
                                                                                        .categoryOptions[1]
                                                                                        .copy(position = 0),
                                                                                    ActivitySnapshotCategoryOptionDraft(
                                                                                        DraftIdentity.New("medium"),
                                                                                        null,
                                                                                        1,
                                                                                        "Medium",
                                                                                    ),
                                                                                ),
                                                                            defaultCategoryOption =
                                                                                DraftIdentity.New("medium"),
                                                                        ),
                                                                        ActivitySnapshotFieldDraft(
                                                                            DraftIdentity.New("local-notes"),
                                                                            null,
                                                                            1,
                                                                            "Notes",
                                                                            type = CustomFieldType.TEXT,
                                                                        ),
                                                                    ),
                                                            ),
                                                    ),
                                            ),
                                            repeat.value.children[1],
                                        ),
                                ),
                            ),
                        ),
                ),
                at(3),
            )

        val reloaded = repository.getSequenceTemplateAuthoringState(created.id)!!.toAuthoringDraft()
        assertEquals(2L, saved.revision)
        assertEquals(listOf(0, 1, 2), reloaded.fields.map(SequenceFieldDraft::position))
        assertEquals(listOf("Mood", "Volume", "Notes"), reloaded.fields.map(SequenceFieldDraft::name))
        assertTrue(reloaded.fields[1].isMainValue)
        assertEquals(
            listOf(0, 1),
            reloaded.fields
                .first()
                .categoryOptions
                .map(SequenceCategoryOptionDraft::position),
        )
        assertEquals(
            "Energized",
            reloaded.fields
                .first()
                .categoryOptions
                .single {
                    it.identity ==
                        reloaded.fields.first().defaultCategoryOption
                }.label,
        )
        val reloadedSourceStep = (reloaded.nodes[0] as SequenceNodeDraft.Step).value
        val reloadedRepeat = reloaded.nodes[1] as SequenceNodeDraft.Repeat
        val reloadedStep = reloadedRepeat.value.children.first()
        val reloadedActivity = (reloadedStep.activity as StepActivityDraft.Existing).configuration
        assertEquals(listOf(0, 1), reloadedActivity.fields.map(ActivitySnapshotFieldDraft::position))
        assertEquals(
            listOf("Difficulty", "Notes"),
            reloadedActivity.fields.map(ActivitySnapshotFieldDraft::nameAtCreation),
        )
        assertEquals(
            listOf(0, 1),
            reloadedActivity.fields
                .first()
                .categoryOptions
                .map(ActivitySnapshotCategoryOptionDraft::position),
        )
        assertEquals(Duration.ZERO, reloadedSourceStep.overrides.startCountdown)
        assertEquals(Duration.ofSeconds(5), reloadedStep.overrides.startCountdown)
        assertNull(
            reloadedRepeat.value.children[1]
                .overrides.startCountdown,
        )
        assertEquals(2, reloadedRepeat.value.repeatCount)
        assertEquals(Duration.ofSeconds(3), reloaded.settings.sequenceStartCountdown)
        val linkedSnapshot = (reloadedSourceStep.activity as StepActivityDraft.Existing).snapshotId
        val sourceNodeId = (reloadedSourceStep.identity as DraftIdentity.Existing).id
        assertEquals(
            source.id,
            repository.getStepSnapshot(created.id, sourceNodeId)?.sourceTemplateId,
        )
        assertTrue(
            repository.getSequenceTemplateAuthoringState(created.id)!!.activitySnapshots.containsKey(linkedSnapshot),
        )
        // Include the retained deleted Field and archived option in exact no-op timestamp/provenance checks.
        val canonical = requireNotNull(repository.getSequenceTemplateAuthoringState(created.id))
        assertTrue(canonical.sequence.fields.any { it.deletedAt != null })
        assertTrue(canonical.sequence.fields.any { field -> field.categoryOptions.any { it.isArchived } })
        val noOp =
            repository.saveSequenceTemplate(
                created.id,
                canonical.sequence.revision,
                canonical.toAuthoringDraft(),
                at(4),
            )
        assertEquals(canonical.sequence, noOp)
        assertEquals(canonical, repository.getSequenceTemplateAuthoringState(created.id))
    }

    @Test
    fun canonicalAuthoringReadHydratesSnapshotsByBindChunksRatherThanSteps() {
        val source = repository.createActivityTemplate(activityDraft(), createdAt = at(1))
        val sequence =
            repository.createSequenceTemplate(
                SequenceTemplateDraft(
                    "Large",
                    null,
                    nodes = List(901) { index -> sourceStep("step-$index", index, source.id) },
                ),
                createdAt = at(2),
            )

        observedQueries.clear()
        val state = repository.getSequenceTemplateAuthoringState(sequence.id)!!
        val queries = observedQueriesSnapshot()

        assertEquals(901, state.activitySnapshots.size)
        assertEquals(901, state.toAuthoringDraft().nodes.size)
        assertEquals(
            2,
            queries.count { "FROM activity_snapshots AS s" in it.first && "WHERE s.id IN" in it.first },
        )
    }

    @Test
    fun duplicateAndMoveCopiesFrozenSnapshotWithFreshPhysicalIdentitiesAndOverrides() {
        val source = repository.createActivityTemplate(categoryActivityDraft(), createdAt = at(1))
        val sequence =
            repository.createSequenceTemplate(
                SequenceTemplateDraft(
                    "Duplicate",
                    null,
                    nodes =
                        listOf(
                            SequenceNodeDraft.Step(
                                ActivityStepDraft(
                                    DraftIdentity.New("source"),
                                    0,
                                    StepActivityDraft.FromTemplate(source.id),
                                    SequenceStepOverrides(startCountdown = Duration.ofSeconds(3)),
                                ),
                            ),
                        ),
                ),
                createdAt = at(2),
            )
        val sourceStep = sequence.nodes.flatMap { it.stepIds() }.single()
        val frozen = repository.getStepSnapshot(sequence.id, sourceStep)!!
        repository.saveActivityTemplate(
            source.id,
            1,
            source.toAuthoringDraft().copy(name = "New template value"),
            at(3),
        )
        val draft = repository.getSequenceTemplateAuthoringState(sequence.id)!!.toAuthoringDraft()
        val sourceDraft = (draft.nodes.single() as SequenceNodeDraft.Step).value
        val sourceActivity = sourceDraft.activity as StepActivityDraft.Existing
        val atDuplicate = sourceActivity.configuration.copy(name = "At duplicate")
        val captured =
            StepActivityDraft.Duplicate(
                sourceStep,
                atDuplicate,
                sourceActivity.sourceTemplateId,
                sourceActivity.sourceRevision,
                sourceActivity.statisticsSeriesId,
                locallyModified = true,
            )
        val duplicate =
            ActivityStepDraft(
                DraftIdentity.New("duplicate"),
                0,
                captured,
                SequenceStepOverrides(startCountdown = Duration.ofSeconds(4)),
            )
        val saved =
            repository.saveSequenceTemplate(
                sequence.id,
                1,
                draft.copy(
                    nodes =
                        listOf(
                            SequenceNodeDraft.Repeat(
                                SequenceRepeatBlockDraft(DraftIdentity.New("repeat"), 0, 2, listOf(duplicate)),
                            ),
                            SequenceNodeDraft.Step(
                                sourceDraft.copy(
                                    position = 1,
                                    activity =
                                        sourceActivity.copy(
                                            configuration = sourceActivity.configuration.copy(name = "Later original"),
                                        ),
                                ),
                            ),
                        ),
                ),
                at(4),
            )

        val copiedStep =
            (saved.nodes.first() as com.alexandr5476.lifetracing.domain.SequenceRepeatBlock)
                .children
                .single()
        val copied = repository.getStepSnapshot(saved.id, copiedStep.id)!!
        assertEquals(2L, saved.revision)
        assertNotEquals(sourceStep, copiedStep.id)
        assertNotEquals(frozen.id, copied.id)
        assertEquals("At duplicate", copied.name)
        assertEquals(frozen.sourceTemplateId, copied.sourceTemplateId)
        assertEquals(frozen.sourceRevision, copied.sourceRevision)
        assertEquals(frozen.statisticsSeriesId, copied.statisticsSeriesId)
        assertTrue(copied.locallyModified)
        assertEquals(frozen.settings, copied.settings)
        assertEquals(frozen.fields.map { it.sourceFieldId }, copied.fields.map { it.sourceFieldId })
        assertEquals(
            frozen.fields.flatMap { it.categoryOptions }.map { it.sourceOptionId },
            copied.fields.flatMap { it.categoryOptions }.map { it.sourceOptionId },
        )
        assertNotEquals(frozen.fields.single().id, copied.fields.single().id)
        assertNotEquals(
            frozen.fields
                .single()
                .categoryOptions
                .single()
                .id,
            copied.fields
                .single()
                .categoryOptions
                .single()
                .id,
        )
        assertEquals(duplicate.overrides, copiedStep.overrides)
        val original = repository.getStepSnapshot(saved.id, sourceStep)!!
        assertEquals("Later original", original.name)
        assertNotEquals(original.id, copied.id)
    }

    @Test
    fun movingExistingStepIntoAndOutOfRepeatPreservesItsFrozenIdentityAndOverrides() {
        val source = repository.createActivityTemplate(activityDraft(), createdAt = at(1))
        val sequence = repository.createSequenceTemplate(sequenceDraft(source.id), createdAt = at(2))
        val sourceStep = sequence.nodes.filterIsInstance<com.alexandr5476.lifetracing.domain.ActivityStep>().single()
        val sourceSnapshot = repository.getStepSnapshot(sequence.id, sourceStep.id)!!
        val initial = repository.getSequenceTemplateAuthoringState(sequence.id)!!.toAuthoringDraft()
        val top = (initial.nodes.filterIsInstance<SequenceNodeDraft.Step>().single()).value
        val repeat = (initial.nodes.filterIsInstance<SequenceNodeDraft.Repeat>().single()).value
        val intoRepeat =
            initial.copy(
                nodes =
                    listOf(
                        SequenceNodeDraft.Repeat(
                            repeat.copy(
                                position = 0,
                                children = listOf(top.copy(position = 0), repeat.children.single().copy(position = 1)),
                            ),
                        ),
                    ),
            )
        val movedInto = repository.saveSequenceTemplate(sequence.id, 1, intoRepeat, at(3))
        val movedSource =
            (movedInto.nodes.single() as com.alexandr5476.lifetracing.domain.SequenceRepeatBlock)
                .children
                .single { it.id == sourceStep.id }
        assertEquals(sourceSnapshot.id, movedSource.activitySnapshotId)
        assertEquals(sourceStep.overrides, movedSource.overrides)

        val inside = repository.getSequenceTemplateAuthoringState(sequence.id)!!.toAuthoringDraft()
        val insideRepeat = (inside.nodes.single() as SequenceNodeDraft.Repeat).value
        val sourceInside = insideRepeat.children.single { (it.identity as DraftIdentity.Existing).id == sourceStep.id }
        val localInside = insideRepeat.children.single { it !== sourceInside }
        val movedOut =
            repository.saveSequenceTemplate(
                sequence.id,
                2,
                inside.copy(
                    nodes =
                        listOf(
                            SequenceNodeDraft.Step(sourceInside.copy(position = 0)),
                            SequenceNodeDraft.Repeat(
                                insideRepeat.copy(position = 1, children = listOf(localInside.copy(position = 0))),
                            ),
                        ),
                ),
                at(4),
            )
        val movedOutSource =
            movedOut.nodes
                .filterIsInstance<com.alexandr5476.lifetracing.domain.ActivityStep>()
                .single()
        assertEquals(3L, movedOut.revision)
        assertEquals(sourceStep.id, movedOutSource.id)
        assertEquals(sourceSnapshot.id, movedOutSource.activitySnapshotId)
        assertEquals(sourceStep.overrides, movedOutSource.overrides)
        assertEquals(sourceSnapshot, repository.getStepSnapshot(sequence.id, sourceStep.id))
    }

    @Test
    fun duplicatePropagationAndLaterEditsKeepBothPhysicalOwnersIndependent() {
        val source = repository.createActivityTemplate(activityDraft(), createdAt = at(1))
        val sequence = repository.createSequenceTemplate(singleStepSequence(source.id, "duplicate"), createdAt = at(2))
        val originalStep = sequence.nodes.flatMap { it.stepIds() }.single()
        val draft = repository.getSequenceTemplateAuthoringState(sequence.id)!!.toAuthoringDraft()
        val duplicated =
            repository.saveSequenceTemplate(
                sequence.id,
                1,
                draft.copy(
                    nodes =
                        draft.nodes +
                            SequenceNodeDraft.Step(
                                ActivityStepDraft(
                                    DraftIdentity.New("duplicate"),
                                    1,
                                    draft.duplicateActivity(originalStep),
                                ),
                            ),
                ),
                at(3),
            )
        val duplicateStep = duplicated.nodes.flatMap { it.stepIds() }.single { it != originalStep }
        repository.saveActivityTemplate(
            source.id,
            1,
            source.toAuthoringDraft().copy(name = "Propagated", shortComment = "New configuration"),
            at(4),
        )
        val propagation =
            repository.propagateActivityTemplateToLinkedSteps(
                source.id,
                2,
                LinkedStepPropagationMode.ONLY_UNMODIFIED,
                at(5),
            )
        assertEquals(2, propagation.updatedSteps)
        val original = repository.getStepSnapshot(sequence.id, originalStep)!!
        val duplicate = repository.getStepSnapshot(sequence.id, duplicateStep)!!
        assertEquals("Propagated", original.name)
        assertEquals("Propagated", duplicate.name)
        assertNotEquals(original.id, duplicate.id)

        repository.saveStepConfiguration(
            sequence.id,
            duplicateStep,
            3,
            duplicate.toAuthoringDraft().copy(name = "Duplicate only"),
            at(6),
        )
        assertEquals("Propagated", repository.getStepSnapshot(sequence.id, originalStep)?.name)
        assertEquals("Duplicate only", repository.getStepSnapshot(sequence.id, duplicateStep)?.name)
    }

    @Test
    fun locallyModifiedDuplicateIsSkippedByOnlyUnmodifiedPropagation() {
        val source = repository.createActivityTemplate(activityDraft(), createdAt = at(1))
        val sequence =
            repository.createSequenceTemplate(
                singleStepSequence(source.id, "local duplicate"),
                createdAt = at(2),
            )
        val originalStep = sequence.nodes.flatMap { it.stepIds() }.single()
        val local = repository.getStepSnapshot(sequence.id, originalStep)!!
        repository.saveStepConfiguration(
            sequence.id,
            originalStep,
            1,
            local.toAuthoringDraft().copy(name = "Local source"),
            at(3),
        )
        val draft = repository.getSequenceTemplateAuthoringState(sequence.id)!!.toAuthoringDraft()
        val duplicated =
            repository.saveSequenceTemplate(
                sequence.id,
                2,
                draft.copy(
                    nodes =
                        draft.nodes +
                            SequenceNodeDraft.Step(
                                ActivityStepDraft(
                                    DraftIdentity.New("duplicate"),
                                    1,
                                    draft.duplicateActivity(originalStep),
                                ),
                            ),
                ),
                at(4),
            )
        val duplicateStep = duplicated.nodes.flatMap { it.stepIds() }.single { it != originalStep }
        val duplicate = repository.getStepSnapshot(sequence.id, duplicateStep)!!
        assertTrue(duplicate.locallyModified)
        assertEquals("Local source", duplicate.name)
        assertEquals(local.sourceTemplateId, duplicate.sourceTemplateId)
        assertEquals(local.statisticsSeriesId, duplicate.statisticsSeriesId)

        repository.saveActivityTemplate(
            source.id,
            1,
            source.toAuthoringDraft().copy(name = "Template update", shortComment = "New configuration"),
            at(5),
        )
        val result =
            repository.propagateActivityTemplateToLinkedSteps(
                source.id,
                2,
                LinkedStepPropagationMode.ONLY_UNMODIFIED,
                at(6),
            )
        assertEquals(0, result.updatedSteps)
        assertEquals(2, result.skippedLocallyModified)
    }

    @Test
    fun duplicateRejectsForgedCanonicalProvenanceWithoutMutatingTheSequence() {
        val source = repository.createActivityTemplate(categoryActivityDraft(), createdAt = at(1))
        val foreign =
            repository.createActivityTemplate(
                categoryActivityDraft().copy(name = "Foreign"),
                createdAt = at(2),
            )
        val sequence =
            repository.createSequenceTemplate(
                singleStepSequence(source.id, "provenance"),
                createdAt = at(3),
            )
        val sourceStep = sequence.nodes.flatMap { it.stepIds() }.single()
        val draft = repository.getSequenceTemplateAuthoringState(sequence.id)!!.toAuthoringDraft()
        val valid = draft.duplicateActivity(sourceStep)
        val foreignSequence =
            repository.createSequenceTemplate(
                singleStepSequence(foreign.id, "foreign"),
                createdAt = at(4),
            )
        val foreignStep = foreignSequence.nodes.flatMap { it.stepIds() }.single()
        val foreignSnapshot =
            requireNotNull(repository.getStepSnapshot(foreignSequence.id, foreignStep))
        val originalNodes = database.sequenceTemplateDao().getNodes(sequence.id.value)
        val originalSnapshots = count("activity_snapshots")

        listOf(
            valid.copy(sourceTemplateId = null, sourceRevision = null, statisticsSeriesId = null),
            valid.copy(
                sourceTemplateId = foreign.id,
                sourceRevision = foreign.revision,
                statisticsSeriesId = foreign.statisticsSeriesId,
                configuration =
                    valid.configuration.copy(
                        fields =
                            valid.configuration.fields.map { field ->
                                field.copy(
                                    sourceFieldId = foreignSnapshot.fields.single().sourceFieldId,
                                    categoryOptions =
                                        field.categoryOptions.map { option ->
                                            option.copy(
                                                sourceOptionId =
                                                    foreignSnapshot.fields
                                                        .single()
                                                        .categoryOptions
                                                        .single()
                                                        .sourceOptionId,
                                            )
                                        },
                                )
                            },
                    ),
            ),
            valid.copy(configuration = valid.configuration.copy(name = "Edited capture"), locallyModified = false),
        ).forEachIndexed { index, invalid ->
            assertThrows(IllegalArgumentException::class.java) {
                repository.saveSequenceTemplate(
                    sequence.id,
                    1,
                    draft.withDuplicate(invalid, "invalid-$index"),
                    at(5L + index),
                )
            }
            assertEquals(1L, repository.getSequenceTemplate(sequence.id)?.revision)
            assertEquals(originalNodes, database.sequenceTemplateDao().getNodes(sequence.id.value))
            assertEquals(originalSnapshots, count("activity_snapshots"))
        }
    }

    @Test
    fun duplicateStaleRevisionAndSnapshotCollisionLeaveNoOrphan() {
        val source = repository.createActivityTemplate(activityDraft(), createdAt = at(1))
        val sequence = repository.createSequenceTemplate(singleStepSequence(source.id, "collision"), createdAt = at(2))
        val originalStep = sequence.nodes.flatMap { it.stepIds() }.single()
        val originalSnapshot = repository.getStepSnapshot(sequence.id, originalStep)!!
        val draft = repository.getSequenceTemplateAuthoringState(sequence.id)!!.toAuthoringDraft()
        val validDuplicateDraft =
            draft.copy(
                nodes =
                    draft.nodes +
                        SequenceNodeDraft.Step(
                            ActivityStepDraft(
                                DraftIdentity.New("duplicate"),
                                1,
                                draft.duplicateActivity(originalStep),
                            ),
                        ),
            )
        val beforeNodes = database.sequenceTemplateDao().getNodes(sequence.id.value)
        val beforeSnapshots = count("activity_snapshots")

        assertThrows(IllegalArgumentException::class.java) {
            repository.saveSequenceTemplate(sequence.id, 0, validDuplicateDraft, at(3))
        }
        val colliding =
            TemplateAuthoringRepository(
                database,
                baseIds.copy(nextActivitySnapshotId = { originalSnapshot.id }),
            )
        assertThrows(SQLiteConstraintException::class.java) {
            colliding.saveSequenceTemplate(sequence.id, 1, validDuplicateDraft, at(3))
        }
        assertEquals(1L, repository.getSequenceTemplate(sequence.id)?.revision)
        assertEquals(beforeNodes, database.sequenceTemplateDao().getNodes(sequence.id.value))
        assertEquals(beforeSnapshots, count("activity_snapshots"))
        assertEquals(originalSnapshot, repository.getStepSnapshot(sequence.id, originalStep))
    }

    @Test
    fun sourceLinkedLocalFieldRejectsIdentityCorruptionAndAllowsExplicitReplacement() {
        val source = repository.createActivityTemplate(activityDraft(), createdAt = at(1))
        val sequence = repository.createSequenceTemplate(singleStepSequence(source.id, "field"), createdAt = at(2))
        val step = sequence.nodes.flatMap { it.stepIds() }.single()
        val original = repository.getStepSnapshot(sequence.id, step)!!
        val field = original.toAuthoringDraft().fields.single()
        val snapshotCount = count("activity_snapshots")

        assertThrows(IllegalArgumentException::class.java) {
            repository.saveStepConfiguration(
                sequence.id,
                step,
                1,
                original.toAuthoringDraft().copy(fields = listOf(field.copy(unit = "m"))),
                at(3),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            repository.saveStepConfiguration(
                sequence.id,
                step,
                1,
                original.toAuthoringDraft().copy(fields = listOf(field.copy(type = CustomFieldType.TEXT, unit = null))),
                at(3),
            )
        }
        assertEquals(snapshotCount, count("activity_snapshots"))
        assertEquals(1L, repository.getSequenceTemplate(sequence.id)?.revision)
        assertEquals(original, repository.getStepSnapshot(sequence.id, step))

        val saved =
            repository.saveStepConfiguration(
                sequence.id,
                step,
                1,
                original.toAuthoringDraft().copy(
                    fields =
                        listOf(
                            field.copy(
                                identity = DraftIdentity.New("distance-metres"),
                                sourceFieldId = null,
                                unit = "m",
                            ),
                        ),
                ),
                at(3),
            )
        val replacement = repository.getStepSnapshot(sequence.id, step)!!
        assertEquals(2L, saved.revision)
        assertNotEquals(original.id, replacement.id)
        assertNull(replacement.fields.single().sourceFieldId)
        assertEquals("m", replacement.fields.single().unit)
        assertEquals(source.statisticsSeriesId, replacement.statisticsSeriesId)
    }

    @Test
    fun saveAsNewUsesEffectiveSourceLabelsAndLocalOverridePrecedence() {
        val typoDraft =
            categoryActivityDraft().let { draft ->
                draft.copy(
                    fields =
                        listOf(
                            draft.fields.single().copy(
                                name = "Distnace",
                                categoryOptions =
                                    listOf(
                                        draft.fields
                                            .single()
                                            .categoryOptions
                                            .single()
                                            .copy(label = "Tempoo"),
                                    ),
                            ),
                        ),
                )
            }
        val source = repository.createActivityTemplate(typoDraft, createdAt = at(1))
        val first = repository.createSequenceTemplate(singleStepSequence(source.id, "effective"), createdAt = at(2))
        val firstStep = first.nodes.flatMap { it.stepIds() }.single()
        val physical = repository.getStepSnapshot(first.id, firstStep)!!
        val sourceDraft = source.toAuthoringDraft()
        val corrected =
            repository.saveActivityTemplate(
                source.id,
                1,
                sourceDraft.copy(
                    fields =
                        listOf(
                            sourceDraft.fields.single().copy(
                                name = "Distance",
                                categoryOptions =
                                    listOf(
                                        sourceDraft.fields
                                            .single()
                                            .categoryOptions
                                            .single()
                                            .copy(label = "Tempo"),
                                    ),
                            ),
                        ),
                ),
                at(3),
            )
        assertEquals(1L, corrected.revision)
        assertEquals("Distnace", physical.fields.single().nameAtCreation)
        assertEquals(
            "Tempoo",
            physical.fields
                .single()
                .categoryOptions
                .single()
                .labelAtCreation,
        )

        val copied = repository.saveStepAsNewActivityTemplate(first.id, firstStep, 1, savedAt = at(4))
        assertEquals("Distance", copied.fields.single().name)
        assertEquals(
            "Tempo",
            copied.fields
                .single()
                .categoryOptions
                .single()
                .label,
        )
        assertNotEquals(corrected.fields.single().id, copied.fields.single().id)
        assertNotEquals(
            corrected.fields
                .single()
                .categoryOptions
                .single()
                .id,
            copied.fields
                .single()
                .categoryOptions
                .single()
                .id,
        )

        val second = repository.createSequenceTemplate(singleStepSequence(source.id, "override"), createdAt = at(4))
        val secondStep = second.nodes.flatMap { it.stepIds() }.single()
        val secondSnapshot = repository.getStepSnapshot(second.id, secondStep)!!
        repository.saveStepConfiguration(
            second.id,
            secondStep,
            1,
            secondSnapshot.toAuthoringDraft().copy(
                fields =
                    listOf(
                        secondSnapshot
                            .toAuthoringDraft()
                            .fields
                            .single()
                            .copy(localNameOverride = "Route distance"),
                    ),
            ),
            at(5),
        )
        database.activityTemplateDao().archive(source.id.value, at(6).toEpochMilli())
        val overridden = repository.saveStepAsNewActivityTemplate(second.id, secondStep, 2, savedAt = at(7))
        assertEquals("Route distance", overridden.fields.single().name)
        assertEquals(
            "Tempo",
            overridden.fields
                .single()
                .categoryOptions
                .single()
                .label,
        )
    }

    @Test
    fun sequenceNodeExistingIdentityRequiresPersistedOwnerAndKind() {
        val source = repository.createActivityTemplate(activityDraft(), createdAt = at(1))
        val sequenceCount = count("sequence_templates")
        val seriesCount = count("statistics_series")
        val snapshotCount = count("activity_snapshots")
        assertThrows(IllegalArgumentException::class.java) {
            repository.createSequenceTemplate(
                SequenceTemplateDraft(
                    "Fake Step",
                    null,
                    nodes =
                        listOf(
                            SequenceNodeDraft.Step(
                                ActivityStepDraft(
                                    DraftIdentity.Existing(SequenceNodeId("fake-step")),
                                    0,
                                    StepActivityDraft.FromTemplate(source.id),
                                ),
                            ),
                        ),
                ),
                createdAt = at(2),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            repository.createSequenceTemplate(
                SequenceTemplateDraft(
                    "Fake Repeat",
                    null,
                    nodes =
                        listOf(
                            SequenceNodeDraft.Repeat(
                                SequenceRepeatBlockDraft(
                                    DraftIdentity.Existing(SequenceNodeId("fake-repeat")),
                                    0,
                                    2,
                                    listOf(
                                        ActivityStepDraft(
                                            DraftIdentity.New("child"),
                                            0,
                                            StepActivityDraft.FromTemplate(source.id),
                                        ),
                                    ),
                                ),
                            ),
                        ),
                ),
                createdAt = at(2),
            )
        }
        assertEquals(sequenceCount, count("sequence_templates"))
        assertEquals(seriesCount, count("statistics_series"))
        assertEquals(snapshotCount, count("activity_snapshots"))

        val created = repository.createSequenceTemplate(singleStepSequence(source.id, "valid"), createdAt = at(2))
        val beforeNodes = database.sequenceTemplateDao().getNodes(created.id.value)
        val beforeSnapshots = count("activity_snapshots")
        val currentDraft = created.toAuthoringDraft(snapshots(created.id))
        val unknownStep =
            SequenceNodeDraft.Step(
                ActivityStepDraft(
                    DraftIdentity.Existing(SequenceNodeId("unknown-step")),
                    1,
                    StepActivityDraft.FromTemplate(source.id),
                ),
            )
        assertThrows(IllegalArgumentException::class.java) {
            repository.saveSequenceTemplate(
                created.id,
                1,
                currentDraft.copy(nodes = currentDraft.nodes + unknownStep),
                at(3),
            )
        }
        val unknownRepeat =
            SequenceNodeDraft.Repeat(
                SequenceRepeatBlockDraft(
                    DraftIdentity.Existing(SequenceNodeId("unknown-repeat")),
                    1,
                    2,
                    listOf(
                        ActivityStepDraft(
                            DraftIdentity.New("new-child"),
                            0,
                            StepActivityDraft.FromTemplate(source.id),
                        ),
                    ),
                ),
            )
        assertThrows(IllegalArgumentException::class.java) {
            repository.saveSequenceTemplate(
                created.id,
                1,
                currentDraft.copy(nodes = currentDraft.nodes + unknownRepeat),
                at(3),
            )
        }
        assertEquals(1L, repository.getSequenceTemplate(created.id)?.revision)
        assertEquals(beforeNodes, database.sequenceTemplateDao().getNodes(created.id.value))
        assertEquals(beforeSnapshots, count("activity_snapshots"))
        assertTrue(created.nodes.flatMap { it.stepIds() }.none { it.value == "step-valid" })
    }

    @Test
    fun archivedSourceBlocksBothUpdateDirectionsButLocalEditAndSaveAsNewRemainAvailable() {
        val source = repository.createActivityTemplate(activityDraft(), createdAt = at(1))
        val sequence = repository.createSequenceTemplate(singleStepSequence(source.id, "orphan"), createdAt = at(2))
        val step = sequence.nodes.flatMap { it.stepIds() }.single()
        database.activityTemplateDao().archive(source.id.value, at(3).toEpochMilli())

        repository.saveStepConfiguration(
            sequence.id,
            step,
            1,
            repository.getStepSnapshot(sequence.id, step)!!.toAuthoringDraft().copy(name = "Orphan local"),
            at(4),
        )
        assertThrows(IllegalArgumentException::class.java) {
            repository.updateStepFromSourceTemplate(sequence.id, step, 2, at(5))
        }
        assertThrows(IllegalArgumentException::class.java) {
            repository.updateSourceTemplateFromStep(
                sequence.id,
                step,
                2,
                ActivityTemplateSourceStatus(source.id, 1, false, source.name),
                at(5),
            )
        }
        val replacement = repository.saveStepAsNewActivityTemplate(sequence.id, step, 2, savedAt = at(5))
        assertEquals(replacement.id, repository.getStepSnapshot(sequence.id, step)?.sourceTemplateId)
        assertEquals("Orphan local", replacement.name)
    }

    @Test
    fun presentationRenamesDoNotPropagateCurrentSnapshotsButAllStillReplacesModified() {
        val source = repository.createActivityTemplate(categoryActivityDraft(), createdAt = at(1))
        val sequence = repository.createSequenceTemplate(singleStepSequence(source.id, "labels"), createdAt = at(2))
        val step = sequence.nodes.flatMap { it.stepIds() }.single()
        val original = repository.getStepSnapshot(sequence.id, step)!!
        val draft = source.toAuthoringDraft()
        val renamed =
            repository.saveActivityTemplate(
                source.id,
                1,
                draft.copy(
                    fields =
                        listOf(
                            draft.fields.single().copy(
                                name = "Effort",
                                categoryOptions =
                                    listOf(
                                        draft.fields
                                            .single()
                                            .categoryOptions
                                            .single()
                                            .copy(label = "Comfortable"),
                                    ),
                            ),
                        ),
                ),
                at(3),
            )
        assertEquals(1L, renamed.revision)
        assertEquals(
            "Effort",
            ActivitySnapshotDisplayResolver.fieldName(original.fields.single(), renamed.fields.single().name),
        )
        assertEquals(
            "Comfortable",
            ActivitySnapshotDisplayResolver.optionLabel(
                original.fields
                    .single()
                    .categoryOptions
                    .single(),
                renamed.fields
                    .single()
                    .categoryOptions
                    .single()
                    .label,
            ),
        )

        val only =
            repository.propagateActivityTemplateToLinkedSteps(
                source.id,
                1,
                LinkedStepPropagationMode.ONLY_UNMODIFIED,
                at(4),
            )
        val allCurrent =
            repository.propagateActivityTemplateToLinkedSteps(
                source.id,
                1,
                LinkedStepPropagationMode.ALL,
                at(5),
            )
        assertEquals(0, only.updatedSteps)
        assertEquals(0, only.updatedSequences)
        assertEquals(0, allCurrent.updatedSteps)
        assertEquals(original.id, repository.getStepSnapshot(sequence.id, step)?.id)
        assertEquals(1L, repository.getSequenceTemplate(sequence.id)?.revision)

        repository.saveStepConfiguration(
            sequence.id,
            step,
            1,
            original.toAuthoringDraft().copy(name = "Local"),
            at(6),
        )
        val local = repository.getStepSnapshot(sequence.id, step)!!
        val replaced =
            repository.propagateActivityTemplateToLinkedSteps(
                source.id,
                1,
                LinkedStepPropagationMode.ALL,
                at(7),
            )
        assertEquals(1, replaced.updatedSteps)
        assertEquals(1, replaced.updatedSequences)
        assertNotEquals(local.id, repository.getStepSnapshot(sequence.id, step)?.id)
        assertFalse(repository.getStepSnapshot(sequence.id, step)!!.locallyModified)
        assertEquals(3L, repository.getSequenceTemplate(sequence.id)?.revision)
    }

    @Test
    fun simpleSequenceSaveDoesNotRewriteNodesButReorderDoes() {
        val source = repository.createActivityTemplate(activityDraft(), createdAt = at(1))
        val sequence =
            repository.createSequenceTemplate(
                SequenceTemplateDraft(
                    "Many Steps",
                    null,
                    nodes = List(10) { sourceStep("node-$it", it, source.id) },
                ),
                createdAt = at(2),
            )
        val originalSnapshots = snapshots(sequence.id).keys
        installNodeWriteCounters()

        val renamed =
            repository.saveSequenceTemplate(
                sequence.id,
                1,
                sequence.toAuthoringDraft(snapshots(sequence.id)).let { draft ->
                    draft.copy(
                        name = "Renamed",
                        settings = draft.settings.copy(autoAdvance = false),
                    )
                },
                at(3),
            )
        assertEquals(2L, renamed.revision)
        assertEquals(0, nodeWrites("insert"))
        assertEquals(0, nodeWrites("delete"))

        val reorderedDraft =
            renamed.toAuthoringDraft(snapshots(sequence.id)).let { draft ->
                draft.copy(
                    nodes =
                        draft.nodes.reversed().mapIndexed { position, node ->
                            val stepNode = node as SequenceNodeDraft.Step
                            SequenceNodeDraft.Step(stepNode.value.copy(position = position))
                        },
                )
            }
        val reordered = repository.saveSequenceTemplate(sequence.id, 2, reorderedDraft, at(4))
        assertEquals(3L, reordered.revision)
        assertTrue(nodeWrites("insert") > 0)
        assertTrue(nodeWrites("delete") > 0)
        assertEquals(originalSnapshots, snapshots(sequence.id).keys)
    }

    @Test
    fun propagationTargetsOnlyMutableStepsAndPruningRetainsPlanAndExecutionReferences() {
        val source = repository.createActivityTemplate(activityDraft(), createdAt = at(1))
        val sequenceA = repository.createSequenceTemplate(singleStepSequence(source.id, "A"), createdAt = at(2))
        val sequenceB = repository.createSequenceTemplate(singleStepSequence(source.id, "B"), createdAt = at(2))
        val stepA = sequenceA.nodes.flatMap { it.stepIds() }.single()
        val stepB = sequenceB.nodes.flatMap { it.stepIds() }.single()
        val oldA = repository.getStepSnapshot(sequenceA.id, stepA)!!
        val oldB = repository.getStepSnapshot(sequenceB.id, stepB)!!
        repository.saveStepConfiguration(
            sequenceA.id,
            stepA,
            1,
            oldA.toAuthoringDraft().copy(name = "Local A"),
            at(3),
        )
        val localA = repository.getStepSnapshot(sequenceA.id, stepA)!!
        insertPlan("plan", oldB.id.value)
        insertExecution("execution", localA)
        repository.saveActivityTemplate(
            source.id,
            1,
            source.toAuthoringDraft().copy(name = "Walking updated", shortComment = "New configuration"),
            at(4),
        )
        StatisticsRepository(database) { StatisticsSeriesId("split-series") }
            .startNewActivityStatisticsSeries(source.id, at(5))

        val onlyUnmodified =
            repository.propagateActivityTemplateToLinkedSteps(
                source.id,
                3,
                LinkedStepPropagationMode.ONLY_UNMODIFIED,
                at(6),
            )
        assertEquals(1, onlyUnmodified.updatedSteps)
        assertEquals(1, onlyUnmodified.updatedSequences)
        assertEquals(1, onlyUnmodified.skippedLocallyModified)
        assertEquals(localA.id, repository.getStepSnapshot(sequenceA.id, stepA)?.id)
        assertNotEquals(oldB.id, repository.getStepSnapshot(sequenceB.id, stepB)?.id)
        assertEquals(
            StatisticsSeriesId("split-series"),
            repository.getStepSnapshot(sequenceB.id, stepB)?.statisticsSeriesId,
        )
        assertNotNull(database.activitySnapshotDao().getById(oldB.id.value))
        assertEquals(
            source.statisticsSeriesId.value,
            database.activitySnapshotDao().getById(oldB.id.value)?.statisticsSeriesId,
        )
        assertEquals(oldB.id.value, database.planEntryDao().getById("plan")?.activitySnapshotId)

        val all =
            repository.propagateActivityTemplateToLinkedSteps(
                source.id,
                3,
                LinkedStepPropagationMode.ALL,
                at(7),
            )
        assertEquals(1, all.updatedSteps)
        assertEquals(1, all.updatedSequences)
        assertFalse(repository.getStepSnapshot(sequenceA.id, stepA)!!.locallyModified)
        assertNotNull(database.activitySnapshotDao().getById(localA.id.value))
        assertEquals(
            source.statisticsSeriesId.value,
            database.activitySnapshotDao().getById(localA.id.value)?.statisticsSeriesId,
        )
        assertEquals(localA.id.value, database.activityExecutionDao().getById("execution")?.snapshotId)
        assertEquals(3L, repository.getSequenceTemplate(sequenceA.id)?.revision)
        assertEquals(2L, repository.getSequenceTemplate(sequenceB.id)?.revision)
    }

    @Test
    fun bulkPruningRetainsSequenceSnapshotAndOccurrenceReferences() {
        val source = repository.createActivityTemplate(activityDraft(), createdAt = at(1))
        val sequenceA = repository.createSequenceTemplate(singleStepSequence(source.id, "frozen"), createdAt = at(2))
        val sequenceB =
            repository.createSequenceTemplate(
                singleStepSequence(source.id, "occurrence"),
                createdAt = at(2),
            )
        val oldA = repository.getStepSnapshot(sequenceA.id, sequenceA.nodes.flatMap { it.stepIds() }.single())!!
        val oldB = repository.getStepSnapshot(sequenceB.id, sequenceB.nodes.flatMap { it.stepIds() }.single())!!
        insertSequenceSnapshotReference("frozen-sequence", oldA.id.value)
        insertSequenceOccurrenceReference("occurrence-sequence", oldB.id.value)
        repository.saveActivityTemplate(
            source.id,
            1,
            source.toAuthoringDraft().copy(shortComment = "Changed"),
            at(3),
        )

        val result =
            repository.propagateActivityTemplateToLinkedSteps(
                source.id,
                2,
                LinkedStepPropagationMode.ALL,
                at(4),
            )
        assertEquals(2, result.updatedSteps)
        assertNotNull(database.activitySnapshotDao().getById(oldA.id.value))
        assertNotNull(database.activitySnapshotDao().getById(oldB.id.value))
    }

    @Test
    fun replacementRetainsSnapshotUntilEveryMutableStepReferenceMoves() {
        val source = repository.createActivityTemplate(activityDraft(), createdAt = at(1))
        val sequence =
            repository.createSequenceTemplate(
                SequenceTemplateDraft(
                    "Shared snapshot",
                    null,
                    nodes = listOf(sourceStep("one", 0, source.id), sourceStep("two", 1, source.id)),
                ),
                createdAt = at(2),
            )
        val steps = sequence.nodes.flatMap { it.stepIds() }
        val shared = repository.getStepSnapshot(sequence.id, steps.first())!!
        database.openHelper.writableDatabase.execSQL(
            "UPDATE sequence_nodes SET activity_snapshot_id = ? WHERE id = ?",
            arrayOf(shared.id.value, steps.last().value),
        )

        repository.saveStepConfiguration(
            sequence.id,
            steps.first(),
            1,
            shared.toAuthoringDraft().copy(name = "First local"),
            at(3),
        )
        assertNotNull(database.activitySnapshotDao().getById(shared.id.value))
        assertEquals(shared.id, repository.getStepSnapshot(sequence.id, steps.last())?.id)

        repository.saveStepConfiguration(
            sequence.id,
            steps.last(),
            2,
            shared.toAuthoringDraft().copy(name = "Second local"),
            at(4),
        )
        assertNull(database.activitySnapshotDao().getById(shared.id.value))
    }

    @Test
    fun bulkCollisionRollsBackSnapshotsNodeRepointsAndSequenceRevisions() {
        val source = repository.createActivityTemplate(activityDraft(), createdAt = at(1))
        val sequence =
            repository.createSequenceTemplate(
                SequenceTemplateDraft(
                    "Collision",
                    null,
                    nodes =
                        listOf(
                            sourceStep("one", 0, source.id),
                            sourceStep("two", 1, source.id),
                        ),
                ),
                createdAt = at(2),
            )
        val before = snapshots(sequence.id).keys
        repository.saveActivityTemplate(
            source.id,
            1,
            source.toAuthoringDraft().copy(name = "Collision updated", shortComment = "New configuration"),
            at(3),
        )
        var calls = 0
        val colliding =
            TemplateAuthoringRepository(
                database,
                baseIds.copy(
                    nextActivitySnapshotId = {
                        calls++
                        ActivitySnapshotId("bulk-collision")
                    },
                ),
            )

        assertThrows(SQLiteConstraintException::class.java) {
            colliding.propagateActivityTemplateToLinkedSteps(
                source.id,
                2,
                LinkedStepPropagationMode.ALL,
                at(4),
            )
        }
        assertEquals(2, calls)
        assertEquals(before, snapshots(sequence.id).keys)
        assertEquals(1L, repository.getSequenceTemplate(sequence.id)?.revision)
        assertNull(database.activitySnapshotDao().getById("bulk-collision"))
    }

    @Test
    fun largePropagationUpdatesOneThousandStepsAndEachSequenceRevisionOnce() {
        val source = repository.createActivityTemplate(activityDraft(), createdAt = at(1))
        repeat(20) { sequenceIndex ->
            repository.createSequenceTemplate(
                SequenceTemplateDraft(
                    "Sequence $sequenceIndex",
                    null,
                    nodes =
                        List(50) { stepIndex ->
                            sourceStep("$sequenceIndex-$stepIndex", stepIndex, source.id)
                        },
                ),
                createdAt = at(2),
            )
        }
        repository.saveActivityTemplate(
            source.id,
            1,
            source.toAuthoringDraft().copy(shortComment = "Updated"),
            at(3),
        )

        val result =
            repository.propagateActivityTemplateToLinkedSteps(
                source.id,
                2,
                LinkedStepPropagationMode.ALL,
                at(4),
            )
        assertEquals(1_000, result.updatedSteps)
        assertEquals(20, result.updatedSequences)
        assertEquals(
            20,
            database
                .sequenceTemplateDao()
                .getLinkedStepOwners(source.id.value)
                .map {
                    it.sequenceTemplateId
                }.distinct()
                .size,
        )
        assertTrue(
            database.sequenceTemplateDao().getLinkedStepOwners(source.id.value).all { it.sequenceRevision == 2L },
        )
    }

    private fun activityDraft() =
        ActivityTemplateDraft(
            "Walking",
            "Outside",
            TimeTrackingMode.STOPWATCH,
            null,
            fields =
                listOf(
                    ActivityFieldDraft(
                        DraftIdentity.New("distance"),
                        0,
                        "Distance",
                        CustomFieldType.NUMBER,
                        "km",
                        3,
                        1_000,
                        isMainValue = true,
                    ),
                ),
        )

    private fun categoryActivityDraft() =
        ActivityTemplateDraft(
            "Rating",
            null,
            TimeTrackingMode.NO_LIVE_TRACKING,
            null,
            fields =
                listOf(
                    ActivityFieldDraft(
                        DraftIdentity.New("difficulty"),
                        0,
                        "Difficulty",
                        CustomFieldType.CATEGORY,
                        defaultCategoryOption = DraftIdentity.New("easy"),
                        categoryOptions =
                            listOf(
                                com.alexandr5476.lifetracing.domain.ActivityCategoryOptionDraft(
                                    DraftIdentity.New("easy"),
                                    0,
                                    "Easy",
                                ),
                            ),
                    ),
                ),
        )

    private fun sequenceDraft(sourceId: ActivityTemplateId) =
        SequenceTemplateDraft(
            "Morning",
            null,
            nodes =
                listOf(
                    sourceStep("source-step", 0, sourceId),
                    SequenceNodeDraft.Repeat(
                        SequenceRepeatBlockDraft(
                            DraftIdentity.New("repeat"),
                            1,
                            2,
                            listOf(
                                ActivityStepDraft(
                                    DraftIdentity.New("local-step"),
                                    0,
                                    StepActivityDraft.Local(
                                        ActivitySnapshotDraft(
                                            "Local",
                                            null,
                                            TimeTrackingMode.NO_LIVE_TRACKING,
                                            null,
                                        ),
                                    ),
                                ),
                            ),
                        ),
                    ),
                ),
        )

    private fun singleStepSequence(
        sourceId: ActivityTemplateId,
        suffix: String,
    ) = SequenceTemplateDraft("Sequence $suffix", null, nodes = listOf(sourceStep("step-$suffix", 0, sourceId)))

    private fun sourceStep(
        key: String,
        position: Int,
        sourceId: ActivityTemplateId,
    ) = SequenceNodeDraft.Step(
        ActivityStepDraft(DraftIdentity.New(key), position, StepActivityDraft.FromTemplate(sourceId)),
    )

    private fun snapshots(sequenceId: SequenceTemplateId): Map<ActivitySnapshotId, ActivityConfigSnapshot> {
        val sequence = repository.getSequenceTemplate(sequenceId)!!
        return sequence.nodes.flatMap { it.stepIds() }.associate { stepId ->
            val snapshot = repository.getStepSnapshot(sequenceId, stepId)!!
            snapshot.id to snapshot
        }
    }

    private fun com.alexandr5476.lifetracing.domain.SequenceNode.stepIds(): List<SequenceNodeId> =
        when (this) {
            is com.alexandr5476.lifetracing.domain.ActivityStep -> listOf(id)
            is com.alexandr5476.lifetracing.domain.SequenceRepeatBlock -> children.map { it.id }
        }

    private fun insertPlan(
        id: String,
        snapshotId: String,
    ) {
        database.planEntryDao().insert(
            PlanEntryEntity(
                id,
                "ACTIVITY",
                null,
                null,
                null,
                snapshotId,
                null,
                "DAY",
                "2026-08-23",
                null,
                null,
                null,
                null,
                "PLANNED",
                null,
                null,
                0,
                0,
                null,
                null,
            ),
        )
    }

    private fun insertExecution(
        id: String,
        snapshot: ActivityConfigSnapshot,
    ) {
        database.activityExecutionDao().insertAggregate(
            ActivityExecutionAggregateEntity(
                ActivityExecutionEntity(
                    id,
                    snapshot.id.value,
                    "STANDALONE",
                    null,
                    null,
                    null,
                    snapshot.statisticsSeriesId?.value,
                    "COMPLETED",
                    1_000,
                    2_000,
                    1_000,
                    "UTC",
                    0,
                    "1970-01-01",
                    null,
                    null,
                    1_000,
                    2_000,
                ),
            ),
        )
    }

    private fun insertSequenceSnapshotReference(
        id: String,
        activitySnapshotId: String,
    ) {
        database.sequenceSnapshotDao().insertAggregate(
            SequenceSnapshotAggregateEntity(
                SequenceSnapshotEntity(id, id, null, null, null, null, 1_000),
                SequenceSnapshotSettingsEntity(id, true, 0, 0, true, true, false, true, true, "ACTIVE"),
                nodes =
                    listOf(
                        SequenceSnapshotNodeEntity("$id-step", id, "STEP", null, 0, activitySnapshotId, null),
                    ),
            ),
        )
    }

    private fun insertSequenceOccurrenceReference(
        id: String,
        activitySnapshotId: String,
    ) {
        val snapshotId = "$id-snapshot"
        database.sequenceSnapshotDao().insertAggregate(
            SequenceSnapshotAggregateEntity(
                SequenceSnapshotEntity(snapshotId, id, null, null, null, null, 1_000),
                SequenceSnapshotSettingsEntity(snapshotId, true, 0, 0, true, true, false, true, true, "ACTIVE"),
            ),
        )
        database.sequenceExecutionDao().insertAggregate(
            SequenceExecutionAggregateEntity(
                SequenceExecutionEntity(
                    id,
                    snapshotId,
                    null,
                    null,
                    "ENDED_EARLY",
                    1_000,
                    2_000,
                    1_000,
                    0,
                    1_000,
                    "UTC",
                    0,
                    "1970-01-01",
                    null,
                    1_000,
                    2_000,
                ),
                occurrences =
                    listOf(
                        SequenceOccurrenceEntity(
                            "$id-occurrence",
                            id,
                            null,
                            activitySnapshotId,
                            0,
                            null,
                            null,
                            "COMPLETED",
                            1_000,
                            2_000,
                            "SEQUENCE_ENDED_EARLY",
                            true,
                            false,
                        ),
                    ),
                intervals =
                    listOf(
                        SequenceIntervalEntity("$id-active", id, "ACTIVE_STEP", 1_000, 2_000, "$id-occurrence"),
                    ),
            ),
        )
    }

    private fun installNodeWriteCounters() {
        val sql = database.openHelper.writableDatabase
        sql.execSQL("CREATE TABLE node_write_counter(kind TEXT PRIMARY KEY, writes INTEGER NOT NULL)")
        sql.execSQL("INSERT INTO node_write_counter VALUES ('insert', 0), ('delete', 0)")
        sql.execSQL(
            "CREATE TRIGGER count_node_insert AFTER INSERT ON sequence_nodes " +
                "BEGIN UPDATE node_write_counter SET writes = writes + 1 WHERE kind = 'insert'; END",
        )
        sql.execSQL(
            "CREATE TRIGGER count_node_delete AFTER DELETE ON sequence_nodes " +
                "BEGIN UPDATE node_write_counter SET writes = writes + 1 WHERE kind = 'delete'; END",
        )
    }

    private fun nodeWrites(kind: String): Int =
        database.openHelper.readableDatabase
            .query(
                "SELECT writes FROM node_write_counter WHERE kind = ?",
                arrayOf(kind),
            ).use {
                check(it.moveToFirst())
                it.getInt(0)
            }

    private fun count(table: String): Int =
        database.openHelper.readableDatabase.query("SELECT COUNT(*) FROM `$table`").use {
            check(it.moveToFirst())
            it.getInt(0)
        }

    private fun deterministicIds(prefix: String): TemplateAuthoringIds {
        var next = 0

        fun id(kind: String) = "$prefix-$kind-${next++}"
        return TemplateAuthoringIds(
            { ActivityTemplateId(id("activity")) },
            { SequenceTemplateId(id("sequence")) },
            { StatisticsSeriesId(id("series")) },
            { ActivityTemplateFieldId(id("activity-field")) },
            { CategoryOptionId(id("activity-option")) },
            { SequenceTemplateFieldId(id("sequence-field")) },
            {
                com.alexandr5476.lifetracing.domain
                    .SequenceTemplateCategoryOptionId(id("sequence-option"))
            },
            { SequenceNodeId(id("node")) },
            { ActivitySnapshotId(id("snapshot")) },
            { ActivitySnapshotFieldId(id("snapshot-field")) },
            { ActivitySnapshotCategoryOptionId(id("snapshot-option")) },
        )
    }

    private fun observedQueriesSnapshot() = synchronized(observedQueries) { observedQueries.toList() }

    private fun SequenceTemplateDraft.duplicateActivity(sourceStep: SequenceNodeId): StepActivityDraft.Duplicate {
        val source =
            nodes
                .flatMap { node ->
                    when (node) {
                        is SequenceNodeDraft.Step -> listOf(node.value)
                        is SequenceNodeDraft.Repeat -> node.value.children
                    }
                }.single { (it.identity as? DraftIdentity.Existing)?.id == sourceStep }
                .activity as StepActivityDraft.Existing
        return StepActivityDraft.Duplicate(
            sourceStep,
            source.configuration,
            source.sourceTemplateId,
            source.sourceRevision,
            source.statisticsSeriesId,
            source.locallyModified,
        )
    }

    private fun SequenceTemplateDraft.withDuplicate(
        activity: StepActivityDraft.Duplicate,
        key: String,
    ) = copy(
        nodes = nodes + SequenceNodeDraft.Step(ActivityStepDraft(DraftIdentity.New(key), nodes.size, activity)),
    )

    private fun at(second: Long): Instant = Instant.ofEpochSecond(second)
}
