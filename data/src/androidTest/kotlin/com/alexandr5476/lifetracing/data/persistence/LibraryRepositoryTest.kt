package com.alexandr5476.lifetracing.data.persistence

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteException
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.alexandr5476.lifetracing.domain.ActiveSequenceRuntime
import com.alexandr5476.lifetracing.domain.ActivityEntryFieldReference
import com.alexandr5476.lifetracing.domain.ActivityEntrySource
import com.alexandr5476.lifetracing.domain.ActivityEntryValue
import com.alexandr5476.lifetracing.domain.ActivityEntryValueOverride
import com.alexandr5476.lifetracing.domain.ActivityExecutionContext
import com.alexandr5476.lifetracing.domain.ActivityExecutionId
import com.alexandr5476.lifetracing.domain.ActivityExecutionPauseId
import com.alexandr5476.lifetracing.domain.ActivityExecutionStatistics
import com.alexandr5476.lifetracing.domain.ActivityExecutionStatus
import com.alexandr5476.lifetracing.domain.ActivityFieldDraft
import com.alexandr5476.lifetracing.domain.ActivityHistoryActualValue
import com.alexandr5476.lifetracing.domain.ActivitySnapshotCategoryOptionId
import com.alexandr5476.lifetracing.domain.ActivitySnapshotDraft
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFactory
import com.alexandr5476.lifetracing.domain.ActivitySnapshotFieldId
import com.alexandr5476.lifetracing.domain.ActivitySnapshotId
import com.alexandr5476.lifetracing.domain.ActivityStep
import com.alexandr5476.lifetracing.domain.ActivityStepDraft
import com.alexandr5476.lifetracing.domain.ActivityTemplateDraft
import com.alexandr5476.lifetracing.domain.ActivityTemplateFieldId
import com.alexandr5476.lifetracing.domain.ActivityTemplateId
import com.alexandr5476.lifetracing.domain.ActivityTemplateSettings
import com.alexandr5476.lifetracing.domain.CatalogLocation
import com.alexandr5476.lifetracing.domain.CatalogRequest
import com.alexandr5476.lifetracing.domain.CategoryOptionId
import com.alexandr5476.lifetracing.domain.CompletedActivityHistoryRoot
import com.alexandr5476.lifetracing.domain.CurrentZoneIdProvider
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.DailyActive
import com.alexandr5476.lifetracing.domain.DailyQuery
import com.alexandr5476.lifetracing.domain.DraftIdentity
import com.alexandr5476.lifetracing.domain.FolderId
import com.alexandr5476.lifetracing.domain.LibraryKindFilter
import com.alexandr5476.lifetracing.domain.LibraryLaunchTarget
import com.alexandr5476.lifetracing.domain.LibraryTemplateId
import com.alexandr5476.lifetracing.domain.LiveSessionConflictException
import com.alexandr5476.lifetracing.domain.NumberExecutionValue
import com.alexandr5476.lifetracing.domain.RECENT_TEMPLATE_LIMIT
import com.alexandr5476.lifetracing.domain.SequenceExecutionId
import com.alexandr5476.lifetracing.domain.SequenceIntervalId
import com.alexandr5476.lifetracing.domain.SequenceNodeDraft
import com.alexandr5476.lifetracing.domain.SequenceNodeId
import com.alexandr5476.lifetracing.domain.SequenceOccurrenceId
import com.alexandr5476.lifetracing.domain.SequenceSnapshotActivityStep
import com.alexandr5476.lifetracing.domain.SequenceSnapshotCategoryOptionId
import com.alexandr5476.lifetracing.domain.SequenceSnapshotFactory
import com.alexandr5476.lifetracing.domain.SequenceSnapshotFieldId
import com.alexandr5476.lifetracing.domain.SequenceSnapshotId
import com.alexandr5476.lifetracing.domain.SequenceSnapshotNodeId
import com.alexandr5476.lifetracing.domain.SequenceStepOverrides
import com.alexandr5476.lifetracing.domain.SequenceTemplateCategoryOptionId
import com.alexandr5476.lifetracing.domain.SequenceTemplateDraft
import com.alexandr5476.lifetracing.domain.SequenceTemplateFieldId
import com.alexandr5476.lifetracing.domain.SequenceTemplateId
import com.alexandr5476.lifetracing.domain.StaleLauncherTargetException
import com.alexandr5476.lifetracing.domain.StatisticsSeriesId
import com.alexandr5476.lifetracing.domain.StepActivityDraft
import com.alexandr5476.lifetracing.domain.TagId
import com.alexandr5476.lifetracing.domain.TemplateChoice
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
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Collections
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executor

@RunWith(AndroidJUnit4::class)
class LibraryRepositoryTest {
    private lateinit var database: LifeTracingDatabase

    @Before
    fun setUp() {
        database =
            LifeTracingDatabase
                .inMemoryBuilder(ApplicationProvider.getApplicationContext<Context>())
                .allowMainThreadQueries()
                .build()
    }

    @After
    fun tearDown() = database.close()

    @Test
    fun authoredSequenceRetainsOnlyTheSelectedStepSourcesAndRollsBackAnOccupiedStart() {
        val store = LifeTracingRepositories(database)
        val draft =
            SequenceTemplateDraft(
                "Morning",
                null,
                nodes =
                    listOf(true, false).mapIndexed { index, save ->
                        val name = if (save) "Reusable" else "Local"
                        val config = ActivitySnapshotDraft(name, "step comment", TimeTrackingMode.STOPWATCH, null)
                        SequenceNodeDraft.Step(
                            ActivityStepDraft(DraftIdentity.New(name), index, StepActivityDraft.Local(config, save)),
                        )
                    },
            )
        val result = store.library.startNewSequence(draft, false, instant(1), ZoneOffset.UTC)
        val snapshot =
            requireNotNull(
                database.sequenceSnapshotDao().getAggregate(result.execution.snapshotId.value),
            ).toDomain()
        assertNull(snapshot.sourceTemplateId)
        assertNull(result.execution.statisticsSeriesId)
        val steps =
            snapshot.nodes.filterIsInstance<SequenceSnapshotActivityStep>().map {
                requireNotNull(database.activitySnapshotDao().getAggregate(it.activitySnapshotId.value)).toDomain()
            }
        val saved = store.library.getAll().single()
        assertEquals("Reusable", saved.name)
        assertEquals(saved.id.value, steps.first().sourceTemplateId?.value)
        assertFalse(steps.first().locallyModified)
        assertTrue(steps.last().locallyModified)
        assertNull(steps.last().sourceTemplateId)
        assertNull(steps.last().statisticsSeriesId)
        val counts = listOf("sequence_snapshots", "activity_snapshots", "statistics_series").associateWith(::count)
        assertThrows(LiveSessionConflictException::class.java) {
            store.library.startNewSequence(draft, true, instant(2), ZoneOffset.UTC)
        }
        assertEquals(counts, counts.keys.associateWith(::count))
        assertEquals(listOf(saved), store.library.getAll())
    }

    @Test
    fun insertingNewLiveStepsSavesOnlySelectedActivitiesWithTheirFullConfiguration() {
        val store = LifeTracingRepositories(database)
        val local =
            StepActivityDraft.Local(
                ActivitySnapshotDraft("First", null, TimeTrackingMode.STOPWATCH, null),
                false,
            )
        val draft =
            SequenceTemplateDraft(
                "Sequence",
                null,
                nodes =
                    listOf(
                        SequenceNodeDraft.Step(ActivityStepDraft(DraftIdentity.New("first"), 0, local)),
                    ),
            )
        val running = store.library.startNewSequence(draft, false, instant(1), ZoneOffset.UTC)
        val atEnd = com.alexandr5476.lifetracing.domain.RuntimeInsertionPlacement.TO_END
        val authored = ActivityTemplateDraft("Added", "comment", TimeTrackingMode.TIMER, Duration.ofSeconds(12))
        listOf(false, true).forEachIndexed { index, save ->
            val result =
                store.live.runtimeAddNewActivity(
                    running.execution.id,
                    authored,
                    save,
                    atEnd,
                    instant(
                        2 + index.toLong(),
                    ),
                )
            val snapshot =
                requireNotNull(
                    database.activitySnapshotDao().getAggregate(
                        result.execution.occurrences
                            .last()
                            .activitySnapshotId.value,
                    ),
                ).toDomain()
            assertEquals("comment", snapshot.shortComment)
            assertEquals(authored.timerTarget, snapshot.timerTarget)
            assertEquals(save, snapshot.sourceTemplateId != null)
            assertEquals(if (save) 1 else 0, store.library.getAll().size)
        }
        store.live.endSequenceEarly(running.execution.id, instant(4))
        assertThrows(RuntimeException::class.java) {
            store.live.runtimeAddNewActivity(running.execution.id, authored, true, atEnd, instant(5))
        }
        assertEquals(1, store.library.getAll().size)
    }

    @Test
    fun markingAuthoredActivitiesKeepsDefaultsAndUsesOnlyChosenLibraryIdentity() {
        val store = LifeTracingRepositories(database)
        val field =
            ActivityFieldDraft(DraftIdentity.New("note"), 0, "Notes", CustomFieldType.TEXT, defaultText = "draft")
        val draft =
            ActivityTemplateDraft("Note", "comment", TimeTrackingMode.NO_LIVE_TRACKING, null, fields = listOf(field))
        val local = store.library.executeNewActivity(draft, false, instant(1), ZoneOffset.UTC)
        val localSnapshot = requireNotNull(store.activityCommands.getHistory(local.id)).snapshot
        assertNull(localSnapshot.sourceTemplateId)
        assertNull(localSnapshot.fields.single().sourceFieldId)
        assertEquals(ActivityExecutionStatistics.ONE_OFF_BUCKET_ID, local.statisticsSeriesId)
        assertEquals(1, local.values.size)
        assertNull(local.startedAt)
        assertTrue(store.library.getAll().isEmpty())
        val saved = store.library.executeNewActivity(draft, true, instant(2), ZoneOffset.UTC)
        val savedSnapshot = requireNotNull(store.activityCommands.getHistory(saved.id)).snapshot
        assertEquals(
            store.library
                .getRecent(1)
                .single()
                .id.value,
            savedSnapshot.sourceTemplateId?.value,
        )
        assertEquals("draft", savedSnapshot.fields.single().defaultText)
        assertEquals(1, saved.values.size)
        assertNull(store.live.getActiveSession())
    }

    @Test
    fun markActionIsAvailableFromEveryLauncherListWithoutLoadingIndividualItems() {
        activity("water", "Water", mode = "NO_LIVE_TRACKING", pinned = 1, recent = 100)
        val catalog = repository()
        val items =
            listOf(
                catalog.getRoot().contents.activities,
                catalog.getPinned(),
                catalog.getRecent(1),
                catalog.search("Water"),
            )
        for (result in items) assertEquals(TimeTrackingMode.NO_LIVE_TRACKING, result.single().timeTrackingMode)
    }

    @Test
    fun browseAvailabilityIncludesUnusedTemplatesAndEmptyFoldersButExcludesArchivedTemplates() {
        val library = repository()
        assertTrue(!library.hasBrowseableContents())
        sequence("archived", "Past", deleted = 50)
        assertTrue(!library.hasBrowseableContents())
        library.createFolder(FolderId("unfiled"), "Folder", null, instant(1))
        assertTrue(library.hasBrowseableContents())
        library.deleteEmptyFolder(FolderId("unfiled"), instant(2))
        assertTrue(!library.hasBrowseableContents())
        activity("unused", "Unused")
        assertTrue(library.hasBrowseableContents())
    }

    @Test
    fun sameRecentWindowFeedsFoldersPinsPickersAndKeysetPagesWithoutHidingDroppedRows() {
        val repo = repository()
        val folder = FolderId("leaf")
        repo.createFolder(folder, "Side", null, instant(1))
        activity("same", "Book", folder = "leaf", recent = 500, pinned = 4)
        sequence("same", "Book", recent = 500)
        activity("archived", "Book", recent = 999, deleted = 1000)
        val extras = RECENT_TEMPLATE_LIMIT - 2
        repeat(extras) { activity("used-$it", "Book", recent = 100L + it) }
        activity("extra", "Book")
        val mixed = CatalogRequest(filter = LibraryKindFilter.ALL)
        val window = repo.getRoot().recent.map { it.id }
        assertEquals(RECENT_TEMPLATE_LIMIT, window.size)
        assertEquals(LibraryTemplateId.Activity(ActivityTemplateId("same")), window[0])
        assertEquals(LibraryTemplateId.Sequence(SequenceTemplateId("same")), window[1])
        assertEquals(window, repo.getRecent(RECENT_TEMPLATE_LIMIT).map { it.id })
        val page = repo.choices(mixed)
        assertEquals(window, page.items.filter { it.recentRank != null }.map { it.id })
        assertEquals(listOf("extra"), page.items.filter { it.recentRank == null }.map { it.id.value })
        assertEquals(4, page.items.first().pinnedRank)
        val activities = repo.stepChoices(CatalogRequest()).items
        assertEquals(window.filterIsInstance<LibraryTemplateId.Activity>(), activities.dropLast(1).map { it.id })
        val nested = repo.choices(mixed.copy(location = CatalogLocation(folderId = folder))).items.single()
        assertEquals(window.first(), nested.id)
        assertNull(nested.recentRank)
        val search = repo.choices(mixed.copy(location = CatalogLocation("Book", folder))).items
        assertEquals(page.items.map { it.id }.toSet(), search.map { it.id }.toSet())
        assertEquals(search.distinctBy { it.id }, search)
        var cursor: TemplateChoice? = null
        for (item in page.items) {
            val single = repo.choices(mixed.copy(limit = 1, after = cursor)).items.single()
            assertEquals(item, single)
            cursor = single
        }
        assertTrue(repo.choices(mixed.copy(limit = 1, after = cursor)).empty)
        activity("new", "Book", recent = 700)
        val updated = repository().choices(mixed).items
        assertEquals("new", updated.first().id.value)
        assertEquals(listOf("extra", "used-0"), updated.filter { it.recentRank == null }.map { it.id.value })
    }

    @Test
    fun catalogQueriesAreLightweightMixedDeterministicAndBounded() {
        val repository = repository()
        repository.createFolder(FolderId("folder"), "Folder", null, instant(1))
        repository.createFolder(FolderId("nested"), "Nested", FolderId("folder"), instant(2))
        repository.createTag(TagId("focus"), "Focus", instant(1))
        activity("activity-root", "Alpha", pinned = 7, recent = 100)
        activity("activity-folder", "100% Focus", folder = "folder")
        sequence("sequence-root", "Alpha", pinned = 7, recent = 100)
        sequence("sequence-archived", "Archived", deleted = 50)
        repository.addTag(LibraryTemplateId.Activity(ActivityTemplateId("activity-root")), TagId("focus"))
        repository.addTag(LibraryTemplateId.Sequence(SequenceTemplateId("sequence-root")), TagId("focus"))

        val root = repository.getRoot()
        assertEquals(listOf("folder"), root.contents.folders.map { it.id.value })
        assertEquals(listOf("activity-root"), root.contents.activities.map { it.id.value })
        assertEquals(listOf("sequence-root"), root.contents.sequences.map { it.id.value })
        assertEquals(
            listOf("activity-root", "sequence-root"),
            root.pinned.map { it.id.value },
        )
        assertEquals(
            listOf("activity-folder", "activity-root", "sequence-root"),
            repository.getAll().map { it.id.value },
        )
        assertEquals(
            listOf("activity-folder", "activity-root"),
            repository.getAll(LibraryKindFilter.ACTIVITIES).map { it.id.value },
        )
        assertEquals(
            listOf("activity-folder", "activity-root"),
            (
                repository.stepChoices(CatalogRequest(CatalogLocation(folderId = FolderId("folder")))).items +
                    repository.stepChoices(CatalogRequest()).items
            ).map { it.id.value },
        )
        assertEquals(listOf("activity-folder"), repository.search("%").map { it.id.value })
        assertEquals(
            setOf("activity-root", "sequence-root"),
            repository.getByTag(TagId("focus")).mapTo(hashSetOf()) { it.id.value },
        )
        assertEquals(listOf("sequence-archived"), repository.getArchived().map { it.id.value })
        assertEquals(listOf("activity-root"), repository.getRecent(1).map { it.id.value })
        assertThrows(IllegalArgumentException::class.java) { repository.getRecent(0) }

        val folder = repository.getFolderContents(FolderId("folder"))
        assertEquals(listOf("nested"), folder.folders.map { it.id.value })
        assertEquals(listOf("activity-folder"), folder.activities.map { it.id.value })
        assertTrue(folder.sequences.isEmpty())
    }

    @Test
    fun reusableActivityCatalogIncludesFolderedTemplatesInOneBoundedProjection() {
        val queries = CopyOnWriteArrayList<Pair<String, List<Any?>>>()
        rebuildDatabaseWithQueryCallback(queries)
        database.folderDao().insert(FolderEntity("folder", "Folder", null, 0, 0))
        activity("root", "Root")
        activity("foldered", "Foldered", mode = "TIMER", folder = "folder")
        val repository = repository()
        queries.clear()

        val catalog = repository.stepChoices(CatalogRequest(CatalogLocation("o"), limit = 50)).items

        assertEquals(listOf("foldered", "root"), catalog.map { it.id.value })
        assertEquals(Duration.ofMinutes(1), catalog.first().activityMetadata?.timerTarget)
        assertEquals(
            1,
            queries.count {
                "LEFT JOIN activity_template_fields" in
                    it.first
            },
        )
    }

    @Test
    fun reusableActivityCatalogUsesBoundedKeysetPages() {
        (1..51).forEach { index -> activity("page-$index", "Page %03d".format(index)) }
        val repository = repository()

        val first = repository.stepChoices(CatalogRequest(limit = 50)).items
        val second = repository.stepChoices(CatalogRequest(limit = 50, after = first.last())).items

        assertEquals(50, first.size)
        assertEquals(listOf("page-51"), second.map { it.id.value })
    }

    @Test
    fun reusablePlanCatalogUsesTypedDeterministicBoundedKeysetWithoutGraphHydration() {
        val queries = CopyOnWriteArrayList<Pair<String, List<Any?>>>()
        rebuildDatabaseWithQueryCallback(queries)
        activity("a-lower", "alpha")
        activity("a-upper", "ALPHA")
        activity("same", "Same")
        sequence("s-lower", "alpha")
        sequence("same", "Same")
        sequence("zeta", "Zeta")
        activity("archived", "Archived", deleted = 1)
        val repository = repository()
        queries.clear()

        val pages = mutableListOf<List<com.alexandr5476.lifetracing.domain.TemplateChoice>>()
        var after: com.alexandr5476.lifetracing.domain.TemplateChoice? = null
        do {
            val page =
                repository
                    .choices(
                        CatalogRequest(filter = LibraryKindFilter.ALL, limit = 2, after = after),
                    ).items
            pages += page
            after = page.lastOrNull()
        } while (page.size == 2)
        val items = pages.flatten()

        val expected =
            listOf(
                LibraryTemplateId.Activity(ActivityTemplateId("a-lower")),
                LibraryTemplateId.Activity(ActivityTemplateId("a-upper")),
                LibraryTemplateId.Sequence(SequenceTemplateId("s-lower")),
                LibraryTemplateId.Activity(ActivityTemplateId("same")),
                LibraryTemplateId.Sequence(SequenceTemplateId("same")),
                LibraryTemplateId.Sequence(SequenceTemplateId("zeta")),
            )
        assertEquals(expected, items.map { it.id })
        assertTrue(expected.all { expectedId -> items.count { it.id == expectedId } == 1 })
        assertTrue(items.none { it.id.value == "archived" })
        assertEquals(
            expected.take(
                3,
            ),
            repository.choices(CatalogRequest(CatalogLocation("alp"), LibraryKindFilter.ALL, 10)).items.map {
                it.id
            },
        )
        assertThrows(IllegalArgumentException::class.java) {
            repository.choices(CatalogRequest(limit = LibraryRepository.CATALOG_MAX_PAGE_SIZE + 1))
        }
        val catalogQueries = queries.filter { "UNION ALL" in it.first }
        assertEquals(pages.size + 1, catalogQueries.size)
        assertTrue(
            catalogQueries.all {
                "activity_template_fields" !in it.first &&
                    "activity_template_category_options" !in it.first &&
                    "sequence_nodes" !in it.first
            },
        )
    }

    @Test
    fun activeSequenceKeepsItsFrozenGraphAfterTheSourceEditorCommits() {
        val authoring = TemplateAuthoringRepository(database, deterministicAuthoringIds("frozen"))
        val source =
            authoring.createActivityTemplate(
                ActivityTemplateDraft("Original step", null, TimeTrackingMode.STOPWATCH, null),
                createdAt = instant(1),
            )
        val sequence =
            authoring.createSequenceTemplate(
                SequenceTemplateDraft(
                    "Original sequence",
                    null,
                    nodes =
                        listOf(
                            SequenceNodeDraft.Step(
                                ActivityStepDraft(
                                    DraftIdentity.New("step"),
                                    0,
                                    StepActivityDraft.FromTemplate(source.id),
                                ),
                            ),
                        ),
                ),
                createdAt = instant(2),
            )
        val library = repository()
        val started =
            library.startSequenceFromTemplate(
                sequence.id,
                instant(3),
                instant(3),
                ZoneOffset.UTC,
                sequence.revision,
            )
        val edit = authoring.getSequenceTemplateAuthoringState(sequence.id)!!.toAuthoringDraft()
        val step = (edit.nodes.single() as SequenceNodeDraft.Step).value
        val existing = step.activity as StepActivityDraft.Existing
        authoring.saveSequenceTemplate(
            sequence.id,
            sequence.revision,
            edit.copy(
                name = "Edited sequence",
                nodes =
                    listOf(
                        SequenceNodeDraft.Step(
                            step.copy(
                                activity =
                                    existing.copy(
                                        configuration = existing.configuration.copy(name = "Edited step"),
                                    ),
                            ),
                        ),
                    ),
            ),
            instant(4),
        )

        val recovered = liveForExistingDatabase().getActiveRuntime() as ActiveSequenceRuntime
        assertEquals(started.execution.snapshotId, recovered.snapshot.id)
        assertEquals("Original sequence", recovered.snapshot.name)
        assertEquals(
            "Original step",
            recovered.activitySnapshots.values
                .single()
                .name,
        )
        assertEquals("Edited sequence", authoring.getSequenceTemplate(sequence.id)?.name)
    }

    @Test
    fun selectionPagesKeepPinnedOrderFolderMembershipAndGlobalSearchAcrossTypedCursors() {
        val repo = repository()
        val first = FolderId("first")
        val leaf = FolderId("leaf")
        repo.createFolder(first, "First", null, instant(1))
        repo.createFolder(leaf, "Leaf", first, instant(2))
        activity("free", "Book")
        activity("pinned", "Book", pinned = 20)
        activity("inside", "Book", folder = "leaf")
        activity("both", "Book", folder = "leaf", pinned = 10)
        sequence("both", "Book", folder = "leaf", pinned = 15)
        activity("old", "Book", deleted = 1)
        val root = CatalogRequest(filter = LibraryKindFilter.ALL, limit = 2)
        val top = repo.choices(root)
        assertEquals(listOf(first), top.folders.map { it.id })
        assertEquals(
            listOf(
                LibraryTemplateId.Activity(ActivityTemplateId("both")),
                LibraryTemplateId.Sequence(SequenceTemplateId("both")),
            ),
            top.items.map { it.id },
        )
        val next = repo.choices(root.copy(after = top.items.last()))
        assertEquals(listOf("pinned", "free"), next.items.map { it.id.value })
        assertTrue(repo.choices(root.copy(after = next.items.last())).items.isEmpty())
        assertEquals(listOf("both", "pinned", "free"), repo.choices(CatalogRequest()).items.map { it.id.value })
        val parent = repo.choices(CatalogRequest(CatalogLocation(folderId = first)))
        assertEquals(listOf(leaf), parent.folders.map { it.id })
        val child = repo.choices(CatalogRequest(CatalogLocation(folderId = leaf)))
        assertEquals(first, child.folder?.parentFolderId)
        assertEquals(listOf("both", "inside"), child.items.map { it.id.value })
        assertEquals(
            listOf("both", "free", "inside", "pinned"),
            repo.choices(CatalogRequest(CatalogLocation("book", leaf))).items.map { it.id.value },
        )
        repo.unpin(LibraryTemplateId.Activity(ActivityTemplateId("both")))
        assertEquals(listOf("pinned", "free"), repo.choices(CatalogRequest()).items.map { it.id.value })
    }

    @Test
    fun freshCanonicalRepositoryReadKeepsActiveCatalogFolderPathAndPinnedRanks() {
        val writer = repository()
        writer.createFolder(FolderId("root"), "Root", null, instant(1))
        writer.createFolder(FolderId("nested"), "Nested", FolderId("root"), instant(2))
        activity("activity-root", "Activity root", pinned = 20)
        sequence("sequence-root", "Sequence root", pinned = 10)
        activity("activity-nested", "Activity nested", folder = "nested")
        sequence("sequence-archived", "Archived", deleted = 3)

        val reloaded = repository()
        val root = reloaded.getRoot()
        val nested = reloaded.getFolderContents(FolderId("nested"))

        assertEquals(listOf("sequence-root", "activity-root"), root.pinned.map { it.id.value })
        assertEquals(listOf("root"), root.contents.folders.map { it.id.value })
        assertEquals(listOf("activity-root"), root.contents.activities.map { it.id.value })
        assertEquals(listOf("sequence-root"), root.contents.sequences.map { it.id.value })
        assertEquals(listOf("root", "nested"), reloaded.getFolderPath(FolderId("nested")).map { it.id.value })
        assertEquals(listOf("activity-nested"), nested.activities.map { it.id.value })
        assertTrue(reloaded.search("Archived").isEmpty())
    }

    @Test
    fun organizationCatalogsAndCreatedTagAssignmentSurviveFreshRepositoryAcquisition() {
        val writer = repository()
        writer.createFolder(FolderId("parent"), "Parent", null, instant(1))
        writer.createFolder(FolderId("child"), "Child", FolderId("parent"), instant(2))
        activity("activity", "Activity", folder = "child")
        val activity = LibraryTemplateId.Activity(ActivityTemplateId("activity"))

        writer.createTagAndAssign(TagId("focus"), "Focus", activity, instant(3))

        val reloaded = repository()
        assertEquals(listOf("child", "parent"), reloaded.getFolders().map { it.id.value }.sorted())
        assertEquals(listOf("focus"), reloaded.getTags().map { it.id.value })
        assertEquals(setOf(TagId("focus")), reloaded.getAll().single().tagIds)
        assertEquals(FolderId("child"), reloaded.getAll().single().folderId)
    }

    @Test
    fun catalogTagHydrationChunksBothKindsAboveTheSafeBindCount() {
        val tagQueries = Collections.synchronizedList(mutableListOf<Pair<String, List<Any?>>>())
        database.close()
        database =
            LifeTracingDatabase
                .inMemoryBuilder(ApplicationProvider.getApplicationContext<Context>())
                .setQueryCallback(
                    RoomDatabase.QueryCallback { sql, bindArgs -> tagQueries += sql to bindArgs },
                    Executor { command -> command.run() },
                ).allowMainThreadQueries()
                .build()
        val repository = repository()
        repository.createTag(TagId("tag"), "Tag", instant(0))
        val itemCount = 901

        repeat(itemCount) { index ->
            activity("activity-$index", "Activity $index")
            sequence("sequence-$index", "Sequence $index")
            database.libraryDao().addActivityTag(ActivityTemplateTagEntity("activity-$index", "tag"))
            database.libraryDao().addSequenceTag(SequenceTemplateTagEntity("sequence-$index", "tag"))
        }

        val all = repository.getAll()
        val observedTagQueries = synchronized(tagQueries) { tagQueries.toList() }
        assertEquals(itemCount, all.count { it.id is LibraryTemplateId.Activity })
        assertEquals(itemCount, all.count { it.id is LibraryTemplateId.Sequence })
        assertTrue(all.all { TagId("tag") in it.tagIds })
        assertEquals(
            listOf(900, 1),
            observedTagQueries.filter { "FROM activity_template_tags" in it.first }.map { it.second.size },
        )
        assertEquals(
            listOf(900, 1),
            observedTagQueries.filter { "FROM sequence_template_tags" in it.first }.map { it.second.size },
        )

        repeat(itemCount) { index ->
            repository.archiveActivityTemplate(ActivityTemplateId("activity-$index"), instant(1))
            repository.archiveSequenceTemplate(SequenceTemplateId("sequence-$index"), instant(1))
        }
        tagQueries.clear()
        val archived = repository.getArchived()
        val archivedQueries = synchronized(tagQueries) { tagQueries.toList() }
        assertEquals(itemCount * 2, archived.size)
        assertTrue(archived.all { TagId("tag") in it.tagIds && it.isArchived })
        assertEquals(
            listOf(900, 1),
            archivedQueries.filter { "FROM activity_template_tags" in it.first }.map { it.second.size },
        )
        assertEquals(
            listOf(900, 1),
            archivedQueries.filter { "FROM sequence_template_tags" in it.first }.map { it.second.size },
        )
        // Only two summary reads and two Tag-link chunks per kind are allowed. This rejects
        // all aggregate hydration, including sequence_nodes, even if a new table is introduced.
        val normalizedQueries =
            archivedQueries.map {
                it.first
                    .lowercase()
                    .trim()
                    .trimEnd(';')
                    .replace(Regex("\\s+"), " ")
            }
        // Room may finish asynchronous invalidation bookkeeping from the fixture's archive writes.
        // Its fixed-table maintenance read is separate from catalog hydration; no other SELECT is excluded.
        val selects =
            normalizedQueries.filter {
                it.startsWith("select") && it != "select * from room_table_modification_log where invalidated = 1"
            }
        val catalogShapes = selects.map { it.replace(Regex("\\?(?:\\s*,\\s*\\?)*"), "?") }
        val allowedSelects =
            listOf("activity", "sequence").flatMap { kind ->
                val mode = if (kind == "activity") "templates.time_tracking_mode" else "null as time_tracking_mode"
                val summary =
                    "select templates.id, templates.name, templates.short_comment, templates.folder_id, " +
                        "state.pinned_rank, state.last_used_at_ms, templates.deleted_at_ms, $mode " +
                        "from ${kind}_templates as templates left join ${kind}_template_user_state as state " +
                        "on state.${kind}_template_id = templates.id where templates.deleted_at_ms is not null " +
                        "order by templates.name collate nocase, templates.id"
                val tags =
                    "select ${kind}_template_id as template_id, tag_id from ${kind}_template_tags " +
                        "where ${kind}_template_id in (?)"
                listOf(summary, tags, tags)
            }
        assertEquals(allowedSelects.sorted(), catalogShapes.sorted())
    }

    @Test
    fun failedRestoreTransactionsKeepBothKindsArchivedAndRetryOnlyClearsTheLifecycleMarker() {
        activity("restore-failed-activity", "Activity", deleted = 2, revision = 7)
        sequence("restore-failed-sequence", "Sequence", deleted = 2, revision = 9)
        val activityId = ActivityTemplateId("restore-failed-activity")
        val sequenceId = SequenceTemplateId("restore-failed-sequence")
        val beforeActivity = requireNotNull(database.activityTemplateDao().getById(activityId.value))
        val beforeSequence = requireNotNull(database.sequenceTemplateDao().getById(sequenceId.value))
        val repository = repository()
        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER reject_activity_restore BEFORE UPDATE OF deleted_at_ms ON activity_templates " +
                "WHEN OLD.id = 'restore-failed-activity' AND NEW.deleted_at_ms IS NULL " +
                "BEGIN SELECT RAISE(ABORT, 'forced Restore failure'); END",
        )
        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER reject_sequence_restore BEFORE UPDATE OF deleted_at_ms ON sequence_templates " +
                "WHEN OLD.id = 'restore-failed-sequence' AND NEW.deleted_at_ms IS NULL " +
                "BEGIN SELECT RAISE(ABORT, 'forced Restore failure'); END",
        )

        assertThrows(SQLiteException::class.java) { repository.restoreActivityTemplate(activityId) }
        assertThrows(SQLiteException::class.java) { repository.restoreSequenceTemplate(sequenceId) }
        assertEquals(beforeActivity, database.activityTemplateDao().getById(activityId.value))
        assertEquals(beforeSequence, database.sequenceTemplateDao().getById(sequenceId.value))
        assertEquals(2, repository.getArchived().size)
        assertTrue(repository.getAll().isEmpty())

        database.openHelper.writableDatabase.execSQL("DROP TRIGGER reject_activity_restore")
        database.openHelper.writableDatabase.execSQL("DROP TRIGGER reject_sequence_restore")
        repository.restoreActivityTemplate(activityId)
        repository.restoreSequenceTemplate(sequenceId)
        assertEquals(beforeActivity.copy(deletedAtMs = null), database.activityTemplateDao().getById(activityId.value))
        assertEquals(beforeSequence.copy(deletedAtMs = null), database.sequenceTemplateDao().getById(sequenceId.value))
        assertTrue(repository.getArchived().isEmpty())
        assertEquals(2, repository.getAll().size)
    }

    @Test
    fun completeThreeItemPinnedOrderPersists() {
        val repository = repository()
        activity("activity-a", "A")
        activity("activity-b", "B")
        sequence("sequence-c", "C")
        val a = LibraryTemplateId.Activity(ActivityTemplateId("activity-a"))
        val b = LibraryTemplateId.Activity(ActivityTemplateId("activity-b"))
        val c = LibraryTemplateId.Sequence(SequenceTemplateId("sequence-c"))

        listOf(a, b, c).forEach(repository::pin)
        repository.reorderPinned(listOf(b, c, a))

        assertEquals(listOf(b, c, a), repository.getPinned().map { it.id })
    }

    @Test
    fun launchTargetLoadsOnlySelectedConfigurationAndUsesFirstEffectiveRepeatStepOverride() {
        val repository = repository()
        activity(
            "activity",
            "Activity",
            mode = "NO_LIVE_TRACKING",
            fields = listOf(activityField("main", "activity", null)),
            settings = ActivityTemplateSettingsEntity("activity", startCountdownMs = 2_000),
        )
        seedSnapshot("repeat-step", "STOPWATCH")
        sequence(
            "sequence",
            "Sequence",
            nodes =
                listOf(
                    SequenceNodeEntity("empty", "sequence", "REPEAT", null, 0, null, 2),
                    SequenceNodeEntity("repeat", "sequence", "REPEAT", null, 1, null, 3),
                    SequenceNodeEntity("first", "sequence", "STEP", "repeat", 0, "repeat-step", null),
                ),
            settings = SequenceTemplateSettingsEntity("sequence", sequenceStartCountdownMs = 5_000),
            stepOverrides = listOf(SequenceStepOverrideEntity("first", 7_000, null, null, null, null)),
        )

        val activity = repository.getLaunchTarget(LibraryTemplateId.Activity(ActivityTemplateId("activity")))
        val sequence = repository.getLaunchTarget(LibraryTemplateId.Sequence(SequenceTemplateId("sequence")))

        assertEquals(2_000L, activity.startCountdown.toMillis())
        assertEquals(ActivityTemplateFieldId("main"), (activity as LibraryLaunchTarget.Activity).mainValue?.fieldId)
        assertEquals(7_000L, sequence.startCountdown.toMillis())
        assertNull(database.activitySnapshotDao().getById("activity-launch-1"))
        assertNull(database.activityTemplateDao().getUserState("activity")?.lastUsedAtMs)
        assertNull(database.sequenceTemplateDao().getUserState("sequence")?.lastUsedAtMs)
    }

    @Test
    fun staleLauncherRevisionsRollbackAllWriterResidueAndAcceptedSnapshotsKeepAuthorizedRevision() {
        val library = repository()
        activity("timed", "Timed", revision = 2)
        activity("quick", "Quick", mode = "NO_LIVE_TRACKING", revision = 2)
        seedSnapshot("step", "STOPWATCH")
        sequence(
            "sequence",
            "Sequence",
            revision = 2,
            nodes = listOf(step("step-node", "sequence", "step")),
        )
        val commands = activityCommands()

        assertThrows(StaleLauncherTargetException::class.java) {
            commands.startLive(
                ActivityEntrySource.Template(ActivityTemplateId("timed")),
                instant(10),
                instant(10),
                ZoneOffset.UTC,
                expectedTemplateRevision = 1,
            )
        }
        assertNull(database.activitySnapshotDao().getById("command-snapshot-1"))
        assertNull(database.activeSessionDao().get())
        assertNull(database.activityTemplateDao().getUserState("timed")?.lastUsedAtMs)

        val timed =
            commands.startLive(
                ActivityEntrySource.Template(ActivityTemplateId("timed")),
                instant(11),
                instant(11),
                ZoneOffset.UTC,
                expectedTemplateRevision = 2,
            )
        assertEquals(2L, database.activitySnapshotDao().getById(timed.snapshotId.value)?.sourceRevision)
        liveForExistingDatabase().completeActiveActivity(instant(12))

        assertThrows(StaleLauncherTargetException::class.java) {
            library.completeNoLiveActivityFromTemplate(
                ActivityTemplateId("quick"),
                instant(13),
                instant(13),
                ZoneOffset.UTC,
                expectedRevision = 1,
            )
        }
        assertNull(database.activitySnapshotDao().getById("activity-launch-1"))
        assertNull(database.activityTemplateDao().getUserState("quick")?.lastUsedAtMs)
        val quick =
            library.completeNoLiveActivityFromTemplate(
                ActivityTemplateId("quick"),
                instant(14),
                instant(14),
                ZoneOffset.UTC,
                expectedRevision = 2,
            )
        assertEquals(2L, database.activitySnapshotDao().getById(quick.snapshotId.value)?.sourceRevision)

        assertThrows(StaleLauncherTargetException::class.java) {
            library.startSequenceFromTemplate(
                SequenceTemplateId("sequence"),
                instant(15),
                instant(15),
                ZoneOffset.UTC,
                expectedRevision = 1,
            )
        }
        assertNull(database.sequenceSnapshotDao().getById("sequence-launch-1"))
        assertNull(database.activeSessionDao().get())
        assertNull(database.sequenceTemplateDao().getUserState("sequence")?.lastUsedAtMs)
        val launched =
            library.startSequenceFromTemplate(
                SequenceTemplateId("sequence"),
                instant(16),
                instant(16),
                ZoneOffset.UTC,
                expectedRevision = 2,
            )
        assertEquals(2L, database.sequenceSnapshotDao().getById(launched.execution.snapshotId.value)?.sourceRevision)
    }

    @Test
    fun staleNoLiveTargetIsClassifiedBeforeItsCurrentModeAndInitialLiveEligibility() {
        val library = repository()
        activity("mode-changed", "Mode changed", mode = "STOPWATCH", revision = 2)

        assertThrows(StaleLauncherTargetException::class.java) {
            library.completeNoLiveActivityFromTemplate(
                ActivityTemplateId("mode-changed"),
                instant(10),
                instant(10),
                ZoneOffset.UTC,
                expectedRevision = 1,
            )
        }
        assertThrows(StaleLauncherTargetException::class.java) {
            library.hasLiveLaunchConflict(LibraryTemplateId.Activity(ActivityTemplateId("mode-changed")), 1)
        }
        assertNull(database.activitySnapshotDao().getById("activity-launch-1"))
        assertNull(database.activeSessionDao().get())
        assertNull(database.activityTemplateDao().getUserState("mode-changed")?.lastUsedAtMs)
    }

    @Test
    fun launchConflictRejectsActivitySessionWhoseStateDisagreesWithExecution() {
        val library = repository()
        activity("target", "Target")
        seedSnapshot("running-snapshot", "STOPWATCH")
        standaloneExecution("running", "running-snapshot", "activity-series")
        database.openHelper.writableDatabase.execSQL(
            "INSERT INTO active_session VALUES (1, 'ACTIVITY', 'running', NULL, 'PAUSED', 0)",
        )
        val before = database.activeSessionDao().get()

        assertThrows(IllegalArgumentException::class.java) {
            library.hasLiveLaunchConflict(LibraryTemplateId.Activity(ActivityTemplateId("target")), 1)
        }

        assertEquals(before, database.activeSessionDao().get())
    }

    @Test
    @Suppress("LongMethod")
    fun semanticAuthoringSavesInvalidateOldLauncherTargetsBeforeAnyDurableResidue() {
        val library = repository()
        val commands = activityCommands()
        val authoring = TemplateAuthoringRepository(database, deterministicAuthoringIds("launcher-stale"))

        val zeroCountdown =
            authoring.createActivityTemplate(
                ActivityTemplateDraft("Zero", null, TimeTrackingMode.NO_LIVE_TRACKING, null),
                createdAt = instant(1),
            )
        val zeroTarget = library.getLaunchTarget(LibraryTemplateId.Activity(zeroCountdown.id))
        val positiveCountdown =
            authoring.saveActivityTemplate(
                zeroCountdown.id,
                zeroCountdown.revision,
                zeroCountdown.toAuthoringDraft().copy(
                    settings = ActivityTemplateSettings(startCountdown = Duration.ofSeconds(2)),
                ),
                instant(2),
            )

        assertThrows(StaleLauncherTargetException::class.java) {
            library.completeNoLiveActivityFromTemplate(
                zeroCountdown.id,
                instant(3),
                instant(3),
                ZoneOffset.UTC,
                expectedRevision = zeroTarget.revision,
            )
        }
        assertEquals(0, count("activity_snapshots"))
        assertEquals(0, count("activity_executions"))
        assertNull(database.activeSessionDao().get())
        assertNull(database.activityTemplateDao().getUserState(zeroCountdown.id.value)?.lastUsedAtMs)
        val reselectedZero = library.getLaunchTarget(LibraryTemplateId.Activity(zeroCountdown.id))
        assertEquals(Duration.ofSeconds(2), reselectedZero.startCountdown)
        val zeroExecution =
            library.completeNoLiveActivityFromTemplate(
                zeroCountdown.id,
                instant(4),
                instant(4),
                ZoneOffset.UTC,
                expectedRevision = positiveCountdown.revision,
            )
        assertEquals(
            positiveCountdown.revision,
            database.activitySnapshotDao().getById(zeroExecution.snapshotId.value)?.sourceRevision,
        )

        val preflight =
            authoring.createActivityTemplate(
                ActivityTemplateDraft(
                    "Preflight",
                    null,
                    TimeTrackingMode.STOPWATCH,
                    null,
                    ActivityTemplateSettings(startCountdown = Duration.ofSeconds(1)),
                ),
                createdAt = instant(5),
            )
        val preflightTarget = library.getLaunchTarget(LibraryTemplateId.Activity(preflight.id))
        val changedPreflight =
            authoring.saveActivityTemplate(
                preflight.id,
                preflight.revision,
                preflight.toAuthoringDraft().copy(
                    settings = ActivityTemplateSettings(startCountdown = Duration.ofSeconds(3)),
                ),
                instant(6),
            )
        val activitySnapshotCount = count("activity_snapshots")
        val activityExecutionCount = count("activity_executions")

        assertThrows(StaleLauncherTargetException::class.java) {
            commands.startLive(
                ActivityEntrySource.Template(preflight.id),
                instant(7),
                instant(7),
                ZoneOffset.UTC,
                expectedTemplateRevision = preflightTarget.revision,
            )
        }
        assertEquals(activitySnapshotCount, count("activity_snapshots"))
        assertEquals(activityExecutionCount, count("activity_executions"))
        assertNull(database.activeSessionDao().get())
        assertNull(database.activityTemplateDao().getUserState(preflight.id.value)?.lastUsedAtMs)
        assertEquals(
            Duration.ofSeconds(3),
            library.getLaunchTarget(LibraryTemplateId.Activity(preflight.id)).startCountdown,
        )
        val preflightExecution =
            commands.startLive(
                ActivityEntrySource.Template(preflight.id),
                instant(8),
                instant(8),
                ZoneOffset.UTC,
                expectedTemplateRevision = changedPreflight.revision,
            )
        assertEquals(
            changedPreflight.revision,
            database.activitySnapshotDao().getById(preflightExecution.snapshotId.value)?.sourceRevision,
        )
        liveForExistingDatabase().completeActiveActivity(instant(9))

        val noLiveToTimed =
            authoring.createActivityTemplate(
                ActivityTemplateDraft("No-live to timed", null, TimeTrackingMode.NO_LIVE_TRACKING, null),
                createdAt = instant(10),
            )
        val noLiveTarget = library.getLaunchTarget(LibraryTemplateId.Activity(noLiveToTimed.id))
        val unrelated =
            authoring.createActivityTemplate(
                ActivityTemplateDraft("Unrelated", null, TimeTrackingMode.STOPWATCH, null),
                createdAt = instant(11),
            )
        commands.startLive(
            ActivityEntrySource.Template(unrelated.id),
            instant(12),
            instant(12),
            ZoneOffset.UTC,
            expectedTemplateRevision = unrelated.revision,
        )
        authoring.saveActivityTemplate(
            noLiveToTimed.id,
            noLiveToTimed.revision,
            noLiveToTimed.toAuthoringDraft().copy(timeTrackingMode = TimeTrackingMode.STOPWATCH),
            instant(13),
        )

        assertThrows(StaleLauncherTargetException::class.java) {
            library.completeNoLiveActivityFromTemplate(
                noLiveToTimed.id,
                instant(14),
                instant(14),
                ZoneOffset.UTC,
                expectedRevision = noLiveTarget.revision,
            )
        }
        assertThrows(StaleLauncherTargetException::class.java) {
            library.hasLiveLaunchConflict(noLiveTarget.id, noLiveTarget.revision)
        }
        val timedTarget = library.getLaunchTarget(noLiveTarget.id) as LibraryLaunchTarget.Activity
        assertEquals(TimeTrackingMode.STOPWATCH, timedTarget.timeTrackingMode)
        assertTrue(library.hasLiveLaunchConflict(timedTarget.id, timedTarget.revision))
        assertNull(database.activityTemplateDao().getUserState(noLiveToTimed.id.value)?.lastUsedAtMs)
        liveForExistingDatabase().completeActiveActivity(instant(15))

        val timedToNoLive =
            authoring.createActivityTemplate(
                ActivityTemplateDraft("Timed to no-live", null, TimeTrackingMode.STOPWATCH, null),
                createdAt = instant(16),
            )
        val timedTargetBeforeSave = library.getLaunchTarget(LibraryTemplateId.Activity(timedToNoLive.id))
        commands.startLive(
            ActivityEntrySource.Template(unrelated.id),
            instant(17),
            instant(17),
            ZoneOffset.UTC,
            expectedTemplateRevision = unrelated.revision,
        )
        val noLive =
            authoring.saveActivityTemplate(
                timedToNoLive.id,
                timedToNoLive.revision,
                timedToNoLive.toAuthoringDraft().copy(timeTrackingMode = TimeTrackingMode.NO_LIVE_TRACKING),
                instant(18),
            )

        assertThrows(StaleLauncherTargetException::class.java) {
            commands.startLive(
                ActivityEntrySource.Template(timedToNoLive.id),
                instant(19),
                instant(19),
                ZoneOffset.UTC,
                expectedTemplateRevision = timedTargetBeforeSave.revision,
            )
        }
        assertThrows(StaleLauncherTargetException::class.java) {
            library.hasLiveLaunchConflict(timedTargetBeforeSave.id, timedTargetBeforeSave.revision)
        }
        val noLiveTargetAfterSave = library.getLaunchTarget(timedTargetBeforeSave.id) as LibraryLaunchTarget.Activity
        assertEquals(TimeTrackingMode.NO_LIVE_TRACKING, noLiveTargetAfterSave.timeTrackingMode)
        assertEquals(false, library.hasLiveLaunchConflict(noLiveTargetAfterSave.id, noLiveTargetAfterSave.revision))
        val noLiveExecution =
            library.completeNoLiveActivityFromTemplate(
                timedToNoLive.id,
                instant(20),
                instant(20),
                ZoneOffset.UTC,
                expectedRevision = noLive.revision,
            )
        assertEquals(
            noLive.revision,
            database.activitySnapshotDao().getById(noLiveExecution.snapshotId.value)?.sourceRevision,
        )
        liveForExistingDatabase().completeActiveActivity(instant(21))

        val stepSource =
            authoring.createActivityTemplate(
                ActivityTemplateDraft("Sequence step", null, TimeTrackingMode.STOPWATCH, null),
                createdAt = instant(22),
            )
        val sequence =
            authoring.createSequenceTemplate(
                SequenceTemplateDraft(
                    "Sequence",
                    null,
                    nodes =
                        listOf(
                            SequenceNodeDraft.Step(
                                ActivityStepDraft(
                                    DraftIdentity.New("step"),
                                    0,
                                    StepActivityDraft.FromTemplate(stepSource.id),
                                ),
                            ),
                        ),
                ),
                createdAt = instant(23),
            )
        val sequenceTarget = library.getLaunchTarget(LibraryTemplateId.Sequence(sequence.id))
        val positiveSequence =
            authoring.saveSequenceTemplate(
                sequence.id,
                sequence.revision,
                sequenceDraftWithFirstCountdown(authoring, sequence, Duration.ofSeconds(2)),
                instant(24),
            )

        assertThrows(StaleLauncherTargetException::class.java) {
            library.startSequenceFromTemplate(
                sequence.id,
                instant(25),
                instant(25),
                ZoneOffset.UTC,
                sequenceTarget.revision,
            )
        }
        assertEquals(0, count("sequence_snapshots"))
        assertEquals(0, count("sequence_executions"))
        assertNull(database.activeSessionDao().get())
        assertNull(database.sequenceTemplateDao().getUserState(sequence.id.value)?.lastUsedAtMs)
        assertEquals(
            Duration.ofSeconds(2),
            library.getLaunchTarget(LibraryTemplateId.Sequence(sequence.id)).startCountdown,
        )
        val firstSequence =
            library.startSequenceFromTemplate(
                sequence.id,
                instant(26),
                instant(26),
                ZoneOffset.UTC,
                positiveSequence.revision,
            )
        assertEquals(
            positiveSequence.revision,
            database.sequenceSnapshotDao().getById(firstSequence.execution.snapshotId.value)?.sourceRevision,
        )
        liveForExistingDatabase().endSequenceEarly(instant(27))
        val changedPositiveSequence =
            authoring.saveSequenceTemplate(
                sequence.id,
                positiveSequence.revision,
                sequenceDraftWithFirstCountdown(authoring, positiveSequence, Duration.ofSeconds(3)),
                instant(28),
            )

        assertThrows(StaleLauncherTargetException::class.java) {
            library.startSequenceFromTemplate(
                sequence.id,
                instant(29),
                instant(29),
                ZoneOffset.UTC,
                positiveSequence.revision,
            )
        }
        assertEquals(1, count("sequence_snapshots"))
        assertEquals(1, count("sequence_executions"))
        val reselectedSequence = library.getLaunchTarget(LibraryTemplateId.Sequence(sequence.id))
        assertEquals(Duration.ofSeconds(3), reselectedSequence.startCountdown)
        val startedSequence =
            library.startSequenceFromTemplate(
                sequence.id,
                instant(30),
                instant(30),
                ZoneOffset.UTC,
                changedPositiveSequence.revision,
            )
        assertEquals(
            changedPositiveSequence.revision,
            database.sequenceSnapshotDao().getById(startedSequence.execution.snapshotId.value)?.sourceRevision,
        )
    }

    @Test
    fun folderMutationsRejectCyclesAndCorruptCycleReadsFailExplicitly() {
        val repository = repository()
        repository.createFolder(FolderId("a"), "A", null, instant(1))
        repository.createFolder(FolderId("b"), "B", FolderId("a"), instant(2))
        repository.createFolder(FolderId("c"), "C", FolderId("b"), instant(3))

        assertThrows(IllegalArgumentException::class.java) {
            repository.moveFolder(FolderId("a"), FolderId("c"), instant(4))
        }
        assertThrows(IllegalArgumentException::class.java) {
            repository.moveFolder(FolderId("b"), FolderId("missing"), instant(4))
        }
        assertEquals(listOf("a", "b", "c"), repository.getFolderPath(FolderId("c")).map { it.id.value })

        database.openHelper.writableDatabase.execSQL("UPDATE folders SET parent_folder_id = 'c' WHERE id = 'a'")
        assertThrows(IllegalArgumentException::class.java) { repository.getFolderPath(FolderId("c")) }
    }

    @Test
    fun metadataOperationsKeepRevisionAndSeriesWhileArchiveRetainsPinAndRecent() {
        val repository = repository()
        repository.createFolder(FolderId("folder"), "Folder", null, instant(1))
        repository.createTag(TagId("tag"), "Tag", instant(1))
        activity("activity", "Activity", revision = 7)
        database.activitySnapshotDao().insertAggregate(
            ActivitySnapshotAggregateEntity(
                ActivitySnapshotEntity(
                    "archive-sequence-step",
                    "Activity",
                    null,
                    "NO_LIVE_TRACKING",
                    null,
                    "activity",
                    7,
                    "activity-series",
                    false,
                    0,
                ),
                ActivitySnapshotSettingsEntity("archive-sequence-step"),
            ),
        )
        sequence(
            "sequence",
            "Sequence",
            revision = 9,
            nodes = listOf(step("archive-sequence-node", "sequence", "archive-sequence-step")),
        )
        val activityId = LibraryTemplateId.Activity(ActivityTemplateId("activity"))
        val sequenceId = LibraryTemplateId.Sequence(SequenceTemplateId("sequence"))

        val activityExecution =
            repository.startActivityFromTemplate(
                ActivityTemplateId("activity"),
                instant(10),
                instant(10),
                ZoneOffset.UTC,
            )
        liveForExistingDatabase().completeActiveActivity(instant(11))
        val sequenceExecution =
            repository.startSequenceFromTemplate(
                SequenceTemplateId("sequence"),
                instant(12),
                instant(12),
                ZoneOffset.UTC,
            )
        liveForExistingDatabase().endSequenceEarly(instant(13))

        repository.moveTemplatesToFolder(listOf(activityId, sequenceId), FolderId("folder"), instant(2))
        assertIdentity("activity", "sequence", 7, 9)
        repository.addTag(activityId, TagId("tag"))
        repository.addTag(sequenceId, TagId("tag"))
        repository.addTag(activityId, TagId("tag"))
        repository.addTag(sequenceId, TagId("tag"))
        assertIdentity("activity", "sequence", 7, 9)
        repository.removeTag(activityId, TagId("tag"))
        repository.removeTag(sequenceId, TagId("tag"))
        repository.removeTag(activityId, TagId("tag"))
        repository.removeTag(sequenceId, TagId("tag"))
        assertIdentity("activity", "sequence", 7, 9)
        repository.pin(activityId)
        repository.pin(sequenceId)
        assertThrows(IllegalArgumentException::class.java) { repository.reorderPinned(listOf(activityId)) }
        repository.reorderPinned(listOf(sequenceId, activityId))
        assertIdentity("activity", "sequence", 7, 9)
        repository.unpin(activityId)
        repository.pin(activityId)
        database.libraryDao().touchActivity("activity", 20)
        database.libraryDao().touchSequence("sequence", 20)
        assertIdentity("activity", "sequence", 7, 9)

        repository.archiveActivityTemplate(ActivityTemplateId("activity"), instant(30))
        repository.archiveSequenceTemplate(SequenceTemplateId("sequence"), instant(30))
        val archivedRepository = repository()
        val archivedAuthoring = TemplateAuthoringRepository(database, deterministicAuthoringIds("archive-read"))
        assertEquals(setOf(activityId, sequenceId), archivedRepository.getArchived().mapTo(hashSetOf()) { it.id })
        assertTrue(
            archivedRepository
                .getRoot()
                .contents.activities
                .isEmpty(),
        )
        val archivedFolder = archivedRepository.getFolderContents(FolderId("folder"))
        assertTrue(archivedFolder.activities.isEmpty())
        assertTrue(archivedFolder.sequences.isEmpty())
        assertTrue(archivedRepository.search("Activity").isEmpty())
        assertTrue(archivedRepository.search("Sequence").isEmpty())
        assertTrue(archivedRepository.getPinned().isEmpty())
        assertTrue(archivedRepository.getRecent(5).isEmpty())
        val archivedActivity = requireNotNull(archivedAuthoring.getActivityTemplate(ActivityTemplateId("activity")))
        val archivedSequence = requireNotNull(archivedAuthoring.getSequenceTemplate(SequenceTemplateId("sequence")))
        assertEquals(7L, archivedActivity.revision)
        assertEquals(StatisticsSeriesId("activity-series"), archivedActivity.statisticsSeriesId)
        assertEquals(9L, archivedSequence.revision)
        assertEquals(StatisticsSeriesId("sequence-series"), archivedSequence.statisticsSeriesId)
        assertNotNull(database.statisticsSeriesDao().getById("activity-series"))
        assertNotNull(database.statisticsSeriesDao().getById("sequence-series"))
        assertEquals(
            "activity",
            database.activitySnapshotDao().getById(activityExecution.snapshotId.value)?.sourceTemplateId,
        )
        assertNotNull(database.activityExecutionDao().getById(activityExecution.id.value))
        assertEquals(
            "sequence",
            database.sequenceSnapshotDao().getById(sequenceExecution.execution.snapshotId.value)?.sourceTemplateId,
        )
        assertNotNull(database.sequenceExecutionDao().getById(sequenceExecution.execution.id.value))
        assertNotNull(database.activityTemplateDao().getUserState("activity")?.pinnedRank)
        assertEquals(20L, database.sequenceTemplateDao().getUserState("sequence")?.lastUsedAtMs)

        repository.restoreActivityTemplate(ActivityTemplateId("activity"))
        repository.restoreSequenceTemplate(SequenceTemplateId("sequence"))
        assertEquals(setOf("activity", "sequence"), repository.getPinned().mapTo(hashSetOf()) { it.id.value })
        assertEquals(setOf("activity", "sequence"), repository.getRecent(5).mapTo(hashSetOf()) { it.id.value })
        assertIdentity("activity", "sequence", 7, 9)

        val activityAggregate = database.activityTemplateDao().getAggregate("activity")!!
        database.activityTemplateDao().updateSemanticAggregate(
            ActivityTemplateSemanticUpdate(
                activityAggregate.template.copy(name = "Activity edited", revision = 8, updatedAtMs = 40),
                activityAggregate.settings,
                activityAggregate.fields,
                activityAggregate.options,
            ),
        )
        val sequenceAggregate = database.sequenceTemplateDao().getAggregate("sequence")!!
        database.sequenceTemplateDao().updateSemanticAggregate(
            SequenceTemplateSemanticUpdate(
                9,
                sequenceAggregate.template.copy(name = "Sequence edited", revision = 10, updatedAtMs = 40),
                sequenceAggregate.settings,
                sequenceAggregate.fields,
                sequenceAggregate.options,
                sequenceAggregate.nodes,
                sequenceAggregate.stepOverrides,
            ),
        )
        assertIdentity("activity", "sequence", 8, 10)
    }

    @Test
    fun folderDeleteFlowsMoveSubtreesArchiveContentsAndRollbackAtomically() {
        val repository = repository()
        repository.createFolder(FolderId("source"), "Source", null, instant(1))
        repository.createFolder(FolderId("nested"), "Nested", FolderId("source"), instant(2))
        repository.createFolder(FolderId("grandchild"), "Grandchild", FolderId("nested"), instant(3))
        repository.createFolder(FolderId("destination"), "Destination", null, instant(1))
        activity("direct", "Direct", revision = 7, folder = "source")
        sequence("direct-sequence", "Direct sequence", revision = 8, folder = "source")
        sequence("nested-sequence", "Nested", revision = 9, folder = "grandchild")

        assertThrows(IllegalArgumentException::class.java) {
            repository.deleteFolderMovingContents(FolderId("source"), FolderId("nested"), instant(4))
        }
        assertNotNull(database.folderDao().getById("source"))
        assertEquals("source", database.activityTemplateDao().getById("direct")?.folderId)

        repository.deleteFolderMovingContents(FolderId("source"), FolderId("destination"), instant(4))
        assertNull(database.folderDao().getById("source"))
        assertEquals("destination", database.activityTemplateDao().getById("direct")?.folderId)
        assertEquals("destination", database.sequenceTemplateDao().getById("direct-sequence")?.folderId)
        assertEquals("destination", database.folderDao().getById("nested")?.parentFolderId)
        assertEquals("nested", database.folderDao().getById("grandchild")?.parentFolderId)
        assertEquals("grandchild", database.sequenceTemplateDao().getById("nested-sequence")?.folderId)
        assertEquals(7L, database.activityTemplateDao().getById("direct")?.revision)
        assertEquals(8L, database.sequenceTemplateDao().getById("direct-sequence")?.revision)
        assertEquals("direct-series", database.activityTemplateDao().getById("direct")?.statisticsSeriesId)
        assertEquals(
            "direct-sequence-series",
            database.sequenceTemplateDao().getById("direct-sequence")?.statisticsSeriesId,
        )

        repository.createFolder(FolderId("move-root"), "Move root", null, instant(4))
        activity("move-root-activity", "Move root activity", folder = "move-root")
        repository.deleteFolderMovingContents(FolderId("move-root"), null, instant(5))
        assertNull(database.activityTemplateDao().getById("move-root-activity")?.folderId)

        repository.createFolder(FolderId("empty"), "Empty", null, instant(5))
        repository.deleteEmptyFolder(FolderId("empty"), instant(6))
        assertNull(database.folderDao().getById("empty"))

        repository.createFolder(FolderId("delete"), "Delete", null, instant(6))
        repository.createFolder(FolderId("delete-child"), "Child", FolderId("delete"), instant(7))
        activity("delete-activity", "Delete Activity", folder = "delete-child")
        sequence("delete-sequence", "Delete Sequence", folder = "delete")
        database.activitySnapshotDao().insertAggregate(
            ActivitySnapshotAggregateEntity(
                ActivitySnapshotEntity(
                    "history-snapshot",
                    "Delete Activity",
                    null,
                    "STOPWATCH",
                    null,
                    "delete-activity",
                    1,
                    "delete-activity-series",
                    false,
                    0,
                ),
                ActivitySnapshotSettingsEntity("history-snapshot"),
            ),
        )
        standaloneExecution("history", "history-snapshot", "delete-activity-series")
        repository.deleteFolderAndArchiveContents(FolderId("delete"), instant(8))
        assertNull(database.folderDao().getById("delete"))
        assertNull(database.folderDao().getById("delete-child"))
        assertEquals(8L, database.activityTemplateDao().getById("delete-activity")?.deletedAtMs)
        assertNull(database.activityTemplateDao().getById("delete-activity")?.folderId)
        assertEquals(8L, database.sequenceTemplateDao().getById("delete-sequence")?.deletedAtMs)
        assertNull(database.sequenceTemplateDao().getById("delete-sequence")?.folderId)
        assertNotNull(database.activityExecutionDao().getById("history"))
        assertNotNull(database.statisticsSeriesDao().getById("delete-activity-series"))

        repository.createFolder(FolderId("rollback"), "Rollback", null, instant(9))
        activity("rollback-activity", "Rollback", folder = "rollback")
        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_folder_delete BEFORE DELETE ON folders " +
                "WHEN OLD.id = 'rollback' BEGIN SELECT RAISE(ABORT, 'forced'); END",
        )
        assertThrows(SQLiteException::class.java) {
            repository.deleteFolderMovingContents(FolderId("rollback"), null, instant(10))
        }
        assertNotNull(database.folderDao().getById("rollback"))
        assertEquals("rollback", database.activityTemplateDao().getById("rollback-activity")?.folderId)

        database.openHelper.writableDatabase.execSQL("DROP TRIGGER fail_folder_delete")
        repository.createFolder(FolderId("archive-rollback"), "Archive rollback", null, instant(11))
        repository.createFolder(
            FolderId("archive-rollback-child"),
            "Archive rollback child",
            FolderId("archive-rollback"),
            instant(12),
        )
        activity("archive-rollback-activity", "Archive rollback", folder = "archive-rollback-child")
        sequence("archive-rollback-sequence", "Archive rollback", folder = "archive-rollback")
        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_archive_folder_delete BEFORE DELETE ON folders " +
                "WHEN OLD.id = 'archive-rollback' BEGIN SELECT RAISE(ABORT, 'forced'); END",
        )
        assertThrows(SQLiteException::class.java) {
            repository.deleteFolderAndArchiveContents(FolderId("archive-rollback"), instant(13))
        }
        assertNotNull(database.folderDao().getById("archive-rollback"))
        assertNotNull(database.folderDao().getById("archive-rollback-child"))
        assertNull(database.activityTemplateDao().getById("archive-rollback-activity")?.deletedAtMs)
        assertEquals(
            "archive-rollback-child",
            database.activityTemplateDao().getById("archive-rollback-activity")?.folderId,
        )
        assertNull(database.sequenceTemplateDao().getById("archive-rollback-sequence")?.deletedAtMs)
        assertEquals(
            "archive-rollback",
            database.sequenceTemplateDao().getById("archive-rollback-sequence")?.folderId,
        )
    }

    @Test
    fun emptyFolderDeleteRejectsNewAndHiddenDurableContentsWithoutMutation() {
        val repository = repository()
        repository.createFolder(FolderId("template-folder"), "Template folder", null, instant(1))
        repository.createFolder(FolderId("child-folder"), "Child folder", null, instant(1))
        repository.createFolder(FolderId("archived-folder"), "Archived folder", null, instant(1))
        repository.createFolder(FolderId("archived-sequence-folder"), "Archived sequence folder", null, instant(1))
        assertTrue(repository.getFolderContents(FolderId("template-folder")).activities.isEmpty())
        assertTrue(repository.getFolderContents(FolderId("child-folder")).folders.isEmpty())

        activity("arrived", "Arrived", folder = "template-folder", revision = 7)
        repository.createFolder(FolderId("arrived-child"), "Arrived child", FolderId("child-folder"), instant(2))
        activity("hidden", "Hidden", folder = "archived-folder", deleted = 2, revision = 9)
        sequence("hidden-sequence", "Hidden sequence", folder = "archived-sequence-folder", deleted = 2, revision = 11)
        assertTrue(repository.getFolderContents(FolderId("archived-folder")).activities.isEmpty())
        assertTrue(repository.getFolderContents(FolderId("archived-sequence-folder")).sequences.isEmpty())
        assertFalse(repository.isFolderEmptyForDeletion(FolderId("template-folder")))
        assertFalse(repository.isFolderEmptyForDeletion(FolderId("child-folder")))
        assertFalse(repository.isFolderEmptyForDeletion(FolderId("archived-folder")))
        assertFalse(repository.isFolderEmptyForDeletion(FolderId("archived-sequence-folder")))

        assertThrows(IllegalStateException::class.java) {
            repository.deleteEmptyFolder(FolderId("template-folder"), instant(3))
        }
        assertThrows(IllegalStateException::class.java) {
            repository.deleteEmptyFolder(FolderId("child-folder"), instant(3))
        }
        assertThrows(IllegalStateException::class.java) {
            repository.deleteEmptyFolder(FolderId("archived-folder"), instant(3))
        }
        assertThrows(IllegalStateException::class.java) {
            repository.deleteEmptyFolder(FolderId("archived-sequence-folder"), instant(3))
        }

        assertNotNull(database.folderDao().getById("template-folder"))
        assertEquals("template-folder", database.activityTemplateDao().getById("arrived")?.folderId)
        assertNull(database.activityTemplateDao().getById("arrived")?.deletedAtMs)
        assertNotNull(database.folderDao().getById("child-folder"))
        assertEquals("child-folder", database.folderDao().getById("arrived-child")?.parentFolderId)
        assertNotNull(database.folderDao().getById("archived-folder"))
        assertEquals("archived-folder", database.activityTemplateDao().getById("hidden")?.folderId)
        assertEquals(2L, database.activityTemplateDao().getById("hidden")?.deletedAtMs)
        assertEquals(9L, database.activityTemplateDao().getById("hidden")?.revision)
        assertEquals("hidden-series", database.activityTemplateDao().getById("hidden")?.statisticsSeriesId)
        assertNotNull(database.folderDao().getById("archived-sequence-folder"))
        assertEquals(
            "archived-sequence-folder",
            database.sequenceTemplateDao().getById("hidden-sequence")?.folderId,
        )
        assertEquals(2L, database.sequenceTemplateDao().getById("hidden-sequence")?.deletedAtMs)
        assertEquals(11L, database.sequenceTemplateDao().getById("hidden-sequence")?.revision)
        assertEquals(
            "hidden-sequence-series",
            database.sequenceTemplateDao().getById("hidden-sequence")?.statisticsSeriesId,
        )
    }

    @Test
    fun archivedOnlyFolderContentsRemainHiddenButSupportBothDeleteDispositions() {
        val repository = repository()
        repository.createFolder(FolderId("move-source"), "Move source", null, instant(1))
        repository.createFolder(FolderId("destination"), "Destination", null, instant(1))
        repository.createFolder(FolderId("delete-source"), "Delete source", null, instant(1))
        repository.createFolder(FolderId("truly-empty"), "Truly empty", null, instant(1))
        activity("hidden-activity", "Hidden activity", folder = "move-source", deleted = 2, revision = 7)
        sequence("hidden-sequence", "Hidden sequence", folder = "delete-source", deleted = 2, revision = 9)

        assertTrue(repository.getFolderContents(FolderId("move-source")).activities.isEmpty())
        assertTrue(repository.getFolderContents(FolderId("delete-source")).sequences.isEmpty())
        assertFalse(repository.isFolderEmptyForDeletion(FolderId("move-source")))
        assertFalse(repository.isFolderEmptyForDeletion(FolderId("delete-source")))
        assertTrue(repository.isFolderEmptyForDeletion(FolderId("truly-empty")))

        repository.deleteFolderMovingContents(FolderId("move-source"), FolderId("destination"), instant(3))
        val moved = requireNotNull(database.activityTemplateDao().getById("hidden-activity"))
        assertEquals("destination", moved.folderId)
        assertEquals(2L, moved.deletedAtMs)
        assertEquals(7L, moved.revision)
        assertEquals("hidden-activity-series", moved.statisticsSeriesId)

        repository.deleteFolderAndArchiveContents(FolderId("delete-source"), instant(3))
        val deleted = requireNotNull(database.sequenceTemplateDao().getById("hidden-sequence"))
        assertNull(database.folderDao().getById("delete-source"))
        assertNull(deleted.folderId)
        assertEquals(2L, deleted.deletedAtMs)
        assertEquals(9L, deleted.revision)
        assertEquals("hidden-sequence-series", deleted.statisticsSeriesId)
    }

    @Test
    fun folderSubtreeArchiveChunksSafeBindSetsAndPreservesIdentity() {
        val archiveQueries = Collections.synchronizedList(mutableListOf<Pair<String, List<Any?>>>())
        rebuildDatabaseWithQueryCallback(archiveQueries)
        val repository = repository()
        insertWideFolderSubtree("large", 900)
        activity("large-activity", "Large activity", folder = "large-child-0", revision = 7)
        sequence("large-sequence", "Large sequence", folder = "large-child-899", revision = 9)

        repository.deleteFolderAndArchiveContents(FolderId("large"), instant(5))

        assertTrue(database.folderDao().getSubtree("large").isEmpty())
        assertEquals(5L, database.activityTemplateDao().getById("large-activity")?.deletedAtMs)
        assertNull(database.activityTemplateDao().getById("large-activity")?.folderId)
        assertEquals(7L, database.activityTemplateDao().getById("large-activity")?.revision)
        assertEquals(
            "large-activity-series",
            database.activityTemplateDao().getById("large-activity")?.statisticsSeriesId,
        )
        assertEquals(5L, database.sequenceTemplateDao().getById("large-sequence")?.deletedAtMs)
        assertNull(database.sequenceTemplateDao().getById("large-sequence")?.folderId)
        assertEquals(9L, database.sequenceTemplateDao().getById("large-sequence")?.revision)
        assertEquals(
            "large-sequence-series",
            database.sequenceTemplateDao().getById("large-sequence")?.statisticsSeriesId,
        )
        assertArchiveBindChunks(archiveQueries)
    }

    @Test
    fun largeFolderSubtreeArchiveRollsBackEarlierChunksWhenFolderDeleteFails() {
        val archiveQueries = Collections.synchronizedList(mutableListOf<Pair<String, List<Any?>>>())
        rebuildDatabaseWithQueryCallback(archiveQueries)
        val repository = repository()
        insertWideFolderSubtree("large-rollback", 900)
        activity("large-rollback-activity", "Rollback activity", folder = "large-rollback-child-0")
        sequence("large-rollback-sequence", "Rollback sequence", folder = "large-rollback-child-899")
        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_large_folder_delete BEFORE DELETE ON folders " +
                "WHEN OLD.id = 'large-rollback' BEGIN SELECT RAISE(ABORT, 'forced'); END",
        )

        assertThrows(SQLiteException::class.java) {
            repository.deleteFolderAndArchiveContents(FolderId("large-rollback"), instant(5))
        }

        assertEquals(901, database.folderDao().getSubtree("large-rollback").size)
        assertNull(database.activityTemplateDao().getById("large-rollback-activity")?.deletedAtMs)
        assertEquals(
            "large-rollback-child-0",
            database.activityTemplateDao().getById("large-rollback-activity")?.folderId,
        )
        assertNull(database.sequenceTemplateDao().getById("large-rollback-sequence")?.deletedAtMs)
        assertEquals(
            "large-rollback-child-899",
            database.sequenceTemplateDao().getById("large-rollback-sequence")?.folderId,
        )
        assertArchiveBindChunks(archiveQueries)
    }

    @Test
    fun deletingTagCascadesOnlyClassificationLinks() {
        val repository = repository()
        repository.createTag(TagId("tag"), "Tag", instant(1))
        activity("activity", "Activity")
        sequence("sequence", "Sequence")
        repository.addTag(LibraryTemplateId.Activity(ActivityTemplateId("activity")), TagId("tag"))
        repository.addTag(LibraryTemplateId.Sequence(SequenceTemplateId("sequence")), TagId("tag"))
        seedSnapshot("snapshot", "STOPWATCH")
        LiveRuntimeTestFixtures(database).standaloneExecution("execution", "snapshot")

        repository.deleteTag(TagId("tag"))

        assertTrue(database.activityTemplateDao().getTagIds("activity").isEmpty())
        assertTrue(database.sequenceTemplateDao().getTags("sequence").isEmpty())
        assertNotNull(database.activityTemplateDao().getById("activity"))
        assertNotNull(database.sequenceTemplateDao().getById("sequence"))
        assertNotNull(database.activityExecutionDao().getById("execution"))
        assertNotNull(database.statisticsSeriesDao().getById("activity-series"))
    }

    @Test
    fun productionTemplateLaunchesCreateFreshSnapshotsAndUpdateRecentWithoutPlanLinkage() {
        val repository = repository()
        val activityCommands = activityCommands()
        activity("timed", "Timed")
        activity("timer", "Timer", mode = "TIMER")
        activity(
            "no-live",
            "No live",
            mode = "NO_LIVE_TRACKING",
            fields = listOf(activityField("no-live-field", "no-live", deleted = null, name = "Shared value")),
        )
        activity(
            "same-label-other",
            "Other",
            mode = "NO_LIVE_TRACKING",
            fields =
                listOf(
                    activityField(
                        "same-label-other-field",
                        "same-label-other",
                        deleted = null,
                        name = "Shared value",
                    ),
                ),
        )
        seedSnapshot("plan-snapshot", "STOPWATCH")
        database.planEntryDao().insert(
            PlanEntryEntity(
                "unrelated-plan",
                "ACTIVITY",
                null,
                null,
                null,
                "plan-snapshot",
                null,
                "DAY",
                "1970-01-01",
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
        seedSnapshot("step", "NO_LIVE_TRACKING")
        sequence(
            "sequence",
            "Sequence",
            recent = 100,
            nodes = listOf(step("sequence-step", "sequence", "step")),
        )

        val timedSnapshotsBeforeArchiveAttempt = count("activity_snapshots")
        val timedExecutionsBeforeArchiveAttempt = count("activity_executions")
        repository.archiveActivityTemplate(ActivityTemplateId("timed"), instant(5))
        assertThrows(IllegalArgumentException::class.java) {
            activityCommands.startLive(
                ActivityEntrySource.Template(ActivityTemplateId("timed")),
                instant(10),
                instant(10),
                ZoneOffset.UTC,
            )
        }
        assertEquals(timedSnapshotsBeforeArchiveAttempt, count("activity_snapshots"))
        assertEquals(timedExecutionsBeforeArchiveAttempt, count("activity_executions"))
        assertNull(database.activeSessionDao().get())
        assertNull(database.activityTemplateDao().getUserState("timed")?.lastUsedAtMs)
        repository.restoreActivityTemplate(ActivityTemplateId("timed"))
        val timed =
            activityCommands.startLive(
                ActivityEntrySource.Template(ActivityTemplateId("timed")),
                instant(10),
                instant(10),
                ZoneOffset.UTC,
            )
        assertEquals(ActivityExecutionContext.STANDALONE, timed.context)
        assertNull(timed.planEntryId)
        assertEquals("timed", database.activitySnapshotDao().getById(timed.snapshotId.value)?.sourceTemplateId)
        assertEquals(10L, database.activityTemplateDao().getUserState("timed")?.lastUsedAtMs)
        assertEquals(1L, database.activityTemplateDao().getById("timed")?.revision)
        assertEquals("PLANNED", database.planEntryDao().getById("unrelated-plan")?.status)
        liveForExistingDatabase().completeActiveActivity(instant(20))
        val timer =
            activityCommands.startLive(
                ActivityEntrySource.Template(ActivityTemplateId("timer")),
                instant(21),
                instant(21),
                ZoneOffset.UTC,
            )
        val timerSnapshot =
            requireNotNull(
                database.activitySnapshotDao().getAggregate(timer.snapshotId.value),
            ).toDomain()
        assertEquals("TIMER", timerSnapshot.timeTrackingMode.name)
        assertEquals(60_000L, timerSnapshot.timerTarget?.toMillis())
        assertEquals("FINISH", timerSnapshot.settings.timerZeroBehavior.name)
        val activeTimer =
            DailyReadRepository(database, CurrentZoneIdProvider { ZoneOffset.UTC }, liveForExistingDatabase())
                .getDaily(DailyQuery(LocalDate.ofEpochDay(0), instant(21), 100))
                .active as DailyActive.Activity
        assertEquals(timer.id, activeTimer.runtime.execution.id)
        val noLive =
            repository.completeNoLiveActivityFromTemplate(
                ActivityTemplateId("no-live"),
                instant(30),
                instant(29),
                ZoneOffset.UTC,
            )
        assertEquals(ActivityExecutionStatus.COMPLETED, noLive.status)
        assertEquals(1_000L, (noLive.values.single() as NumberExecutionValue).scaledValue)
        assertNull(noLive.activeDuration)
        assertNull(noLive.completionReason)
        assertNull(noLive.planEntryId)
        assertEquals(timer.id, database.activeSessionDao().get()?.activityExecutionId)
        assertEquals(29L, database.activityTemplateDao().getUserState("no-live")?.lastUsedAtMs)
        val overridden =
            repository.completeNoLiveActivityFromTemplate(
                ActivityTemplateId("no-live"),
                instant(31),
                instant(31),
                ZoneOffset.UTC,
                listOf(
                    ActivityEntryValueOverride(
                        ActivityEntryFieldReference.Template(ActivityTemplateFieldId("no-live-field")),
                        ActivityEntryValue.Number(0),
                    ),
                ),
            )
        assertEquals(0L, (overridden.values.single() as NumberExecutionValue).scaledValue)
        assertEquals(
            ActivityTemplateFieldId("no-live-field"),
            database
                .activitySnapshotDao()
                .getAggregate(overridden.snapshotId.value)
                ?.toDomain()
                ?.fields
                ?.single()
                ?.sourceFieldId,
        )
        val missing =
            repository.completeNoLiveActivityFromTemplate(
                ActivityTemplateId("no-live"),
                instant(32),
                instant(32),
                ZoneOffset.UTC,
                listOf(
                    ActivityEntryValueOverride(
                        ActivityEntryFieldReference.Template(ActivityTemplateFieldId("no-live-field")),
                        ActivityEntryValue.Missing,
                    ),
                ),
            )
        assertTrue(missing.values.isEmpty())
        assertThrows(IllegalArgumentException::class.java) {
            repository.completeNoLiveActivityFromTemplate(
                ActivityTemplateId("no-live"),
                instant(33),
                instant(33),
                ZoneOffset.UTC,
                listOf(
                    ActivityEntryValueOverride(
                        ActivityEntryFieldReference.Template(ActivityTemplateFieldId("same-label-other-field")),
                        ActivityEntryValue.Number(99),
                    ),
                ),
            )
        }
        assertNull(database.activitySnapshotDao().getById("activity-launch-6"))
        assertEquals(32L, database.activityTemplateDao().getUserState("no-live")?.lastUsedAtMs)
        assertEquals(timer.id, database.activeSessionDao().get()?.activityExecutionId)
        val dailyAfterNoLive =
            DailyReadRepository(database, CurrentZoneIdProvider { ZoneOffset.UTC }, liveForExistingDatabase())
                .getDaily(DailyQuery(LocalDate.ofEpochDay(0), instant(32), 100))
        assertEquals(timer.id, (dailyAfterNoLive.active as DailyActive.Activity).runtime.execution.id)
        assertTrue(
            dailyAfterNoLive.completedHistory
                .filterIsInstance<CompletedActivityHistoryRoot>()
                .mapTo(mutableSetOf()) { it.executionId }
                .containsAll(setOf(noLive.id, overridden.id, missing.id)),
        )
        val detail = requireNotNull(HistoryReadRepository(database).getActivityDetail(overridden.id))
        assertEquals(
            0L,
            (detail.fields.single().actualValue as ActivityHistoryActualValue.Number).scaledValue,
        )
        assertEquals("Shared value", detail.fields.single().name)

        liveForExistingDatabase().completeActiveActivity(instant(34))

        val noLiveSnapshotsBeforeArchiveAttempt = count("activity_snapshots")
        val noLiveExecutionsBeforeArchiveAttempt = count("activity_executions")
        val noLiveRecentBeforeArchiveAttempt = database.activityTemplateDao().getUserState("no-live")?.lastUsedAtMs
        repository.archiveActivityTemplate(ActivityTemplateId("no-live"), instant(35))
        assertThrows(IllegalArgumentException::class.java) {
            repository.completeNoLiveActivityFromTemplate(
                ActivityTemplateId("no-live"),
                instant(36),
                instant(36),
                ZoneOffset.UTC,
                expectedRevision = 1,
            )
        }
        assertEquals(noLiveSnapshotsBeforeArchiveAttempt, count("activity_snapshots"))
        assertEquals(noLiveExecutionsBeforeArchiveAttempt, count("activity_executions"))
        assertEquals(
            noLiveRecentBeforeArchiveAttempt,
            database.activityTemplateDao().getUserState("no-live")?.lastUsedAtMs,
        )
        assertNull(database.activeSessionDao().get())

        val sequenceSnapshotsBeforeArchiveAttempt = count("sequence_snapshots")
        val sequenceExecutionsBeforeArchiveAttempt = count("sequence_executions")
        val sequenceRecentBeforeArchiveAttempt = database.sequenceTemplateDao().getUserState("sequence")?.lastUsedAtMs
        repository.archiveSequenceTemplate(SequenceTemplateId("sequence"), instant(35))
        assertThrows(IllegalArgumentException::class.java) {
            repository.startSequenceFromTemplate(
                SequenceTemplateId("sequence"),
                instant(40),
                instant(40),
                ZoneOffset.UTC,
            )
        }
        assertEquals(sequenceSnapshotsBeforeArchiveAttempt, count("sequence_snapshots"))
        assertEquals(sequenceExecutionsBeforeArchiveAttempt, count("sequence_executions"))
        assertEquals(
            sequenceRecentBeforeArchiveAttempt,
            database.sequenceTemplateDao().getUserState("sequence")?.lastUsedAtMs,
        )
        assertNull(database.activeSessionDao().get())
        repository.restoreSequenceTemplate(SequenceTemplateId("sequence"))
        val sequence =
            repository.startSequenceFromTemplate(
                SequenceTemplateId("sequence"),
                instant(40),
                instant(40),
                ZoneOffset.UTC,
            )
        assertNull(sequence.execution.planEntryId)
        assertEquals(
            "sequence",
            database.sequenceSnapshotDao().getById(sequence.execution.snapshotId.value)?.sourceTemplateId,
        )
        assertTrue(sequence.children.values.all { it.planEntryId == null })
        assertEquals(100L, database.sequenceTemplateDao().getUserState("sequence")?.lastUsedAtMs)
        assertEquals(1L, database.sequenceTemplateDao().getById("sequence")?.revision)
        assertEquals("PLANNED", database.planEntryDao().getById("unrelated-plan")?.status)
        val activeSequence =
            DailyReadRepository(database, CurrentZoneIdProvider { ZoneOffset.UTC }, liveForExistingDatabase())
                .getDaily(DailyQuery(LocalDate.ofEpochDay(0), instant(40), 100))
                .active as DailyActive.Sequence
        assertEquals(sequence.execution.id, activeSequence.runtime.execution.id)
    }

    @Test
    fun launchCollisionsRollbackSnapshotsSessionAndRecentForBothKinds() {
        activity("activity", "Activity")
        seedSnapshot("existing", "STOPWATCH")
        LiveRuntimeTestFixtures(database).standaloneExecution("activity-collision", "existing")
        val activityRepository = repository(activityExecutionCollision = "activity-collision")

        assertThrows(SQLiteConstraintException::class.java) {
            activityRepository.startActivityFromTemplate(
                ActivityTemplateId("activity"),
                instant(10),
                instant(10),
                ZoneOffset.UTC,
            )
        }
        assertNull(database.activitySnapshotDao().getById("activity-launch-1"))
        assertNull(database.activeSessionDao().get())
        assertNull(database.activityTemplateDao().getUserState("activity")?.lastUsedAtMs)
        assertEquals("existing", database.activityExecutionDao().getById("activity-collision")?.snapshotId)

        seedSnapshot("step", "STOPWATCH")
        sequence("sequence", "Sequence", nodes = listOf(step("sequence-step", "sequence", "step")))
        seedSnapshot("stopwatch", "STOPWATCH")
        LiveRuntimeTestFixtures(database).apply {
            sequence("existing-sequence", listOf("stopwatch"))
            sequenceExecution("sequence-collision", "existing-sequence")
        }
        val sequenceRepository = repository(sequenceExecutionCollision = "sequence-collision")
        assertThrows(SQLiteConstraintException::class.java) {
            sequenceRepository.startSequenceFromTemplate(
                SequenceTemplateId("sequence"),
                instant(20),
                instant(20),
                ZoneOffset.UTC,
            )
        }
        assertNull(database.sequenceSnapshotDao().getById("sequence-launch-1"))
        assertNull(database.activeSessionDao().get())
        assertNull(database.sequenceTemplateDao().getUserState("sequence")?.lastUsedAtMs)
        assertEquals("existing-sequence", database.sequenceExecutionDao().getById("sequence-collision")?.snapshotId)
    }

    @Test
    fun oversizedPersistedSequenceStartRollsBackBeforeAnyRuntimeOrRecentWriteAfterReopen() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "oversized-sequence-${System.nanoTime()}"
        database.close()
        context.deleteDatabase(name)
        try {
            database = LifeTracingDatabase.builder(context, name).allowMainThreadQueries().build()
            seedSnapshot("step", "STOPWATCH")
            sequence(
                "oversized",
                "Oversized",
                nodes =
                    listOf(
                        SequenceNodeEntity("repeat", "oversized", "REPEAT", null, 0, null, Int.MAX_VALUE),
                        SequenceNodeEntity("step", "oversized", "STEP", "repeat", 0, "step", null),
                    ),
            )

            assertThrows(IllegalArgumentException::class.java) {
                repository().startSequenceFromTemplate(
                    SequenceTemplateId("oversized"),
                    instant(10),
                    instant(10),
                    ZoneOffset.UTC,
                )
            }

            database.close()
            database = LifeTracingDatabase.builder(context, name).allowMainThreadQueries().build()
            assertEquals(0, count("sequence_snapshots"))
            assertEquals(0, count("sequence_executions"))
            assertEquals(0, count("sequence_occurrences"))
            assertEquals(0, count("active_session"))
            assertNull(database.sequenceTemplateDao().getUserState("oversized")?.lastUsedAtMs)
            val daily =
                DailyReadRepository(database, CurrentZoneIdProvider { ZoneOffset.UTC }, liveForExistingDatabase())
                    .getDaily(DailyQuery(LocalDate.ofEpochDay(0), instant(10), 100))
            assertNull(daily.active)
            assertTrue(daily.completedHistory.isEmpty())
        } finally {
            database.close()
            context.deleteDatabase(name)
            database =
                LifeTracingDatabase
                    .inMemoryBuilder(context)
                    .allowMainThreadQueries()
                    .build()
        }
    }

    @Test
    fun oversizedPersistedSequenceDuplicateIsRejectedWithoutResidueAfterReopen() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "oversized-sequence-duplicate-${System.nanoTime()}"
        database.close()
        context.deleteDatabase(name)
        try {
            database = LifeTracingDatabase.builder(context, name).allowMainThreadQueries().build()
            seedSnapshot("step", "STOPWATCH")
            sequence(
                "oversized",
                "Oversized",
                nodes =
                    listOf(
                        SequenceNodeEntity("repeat", "oversized", "REPEAT", null, 0, null, Int.MAX_VALUE),
                        SequenceNodeEntity("step", "oversized", "STEP", "repeat", 0, "step", null),
                    ),
            )
            val source =
                requireNotNull(database.sequenceTemplateDao().getAggregate("oversized")).toDomain()
            val counts =
                listOf("sequence_templates", "sequence_nodes", "sequence_template_user_state", "statistics_series")
                    .associateWith(::count)

            fun assertUnchanged() {
                assertEquals(
                    source,
                    requireNotNull(database.sequenceTemplateDao().getAggregate("oversized")).toDomain(),
                )
                counts.forEach { (table, expected) -> assertEquals(expected, count(table)) }
            }

            assertThrows(IllegalArgumentException::class.java) {
                repository().duplicateSequenceTemplate(SequenceTemplateId("oversized"), instant(10))
            }
            assertUnchanged()

            database.close()
            database = LifeTracingDatabase.builder(context, name).allowMainThreadQueries().build()
            assertUnchanged()
            assertThrows(IllegalArgumentException::class.java) {
                repository().duplicateSequenceTemplate(SequenceTemplateId("oversized"), instant(20))
            }
            assertUnchanged()
        } finally {
            database.close()
            context.deleteDatabase(name)
            database =
                LifeTracingDatabase
                    .inMemoryBuilder(context)
                    .allowMainThreadQueries()
                    .build()
        }
    }

    @Test
    fun liveConflictRollsBackRequestedSnapshotAndRecentWithoutTouchingTheWinner() {
        activity("winner", "Winner")
        activity("loser", "Loser")
        val repository = repository()
        val winner =
            repository.startActivityFromTemplate(
                ActivityTemplateId("winner"),
                instant(10),
                instant(10),
                ZoneOffset.UTC,
            )

        assertThrows(LiveSessionConflictException::class.java) {
            repository.startActivityFromTemplate(
                ActivityTemplateId("loser"),
                instant(20),
                instant(20),
                ZoneOffset.UTC,
            )
        }

        assertNull(database.activitySnapshotDao().getById("activity-launch-2"))
        assertNull(database.activityTemplateDao().getUserState("loser")?.lastUsedAtMs)
        assertEquals(winner.id, database.activeSessionDao().get()?.activityExecutionId)
    }

    @Test
    fun sourceLinkedPlanUseStillFeedsTheMixedRecentProjection() {
        val repository = repository()
        activity("plan-source", "Plan Source", revision = 5)
        database.activitySnapshotDao().insertAggregate(
            ActivitySnapshotAggregateEntity(
                ActivitySnapshotEntity(
                    "plan-source-snapshot",
                    "Plan Source",
                    null,
                    "STOPWATCH",
                    null,
                    "plan-source",
                    5,
                    "plan-source-series",
                    false,
                    0,
                ),
                ActivitySnapshotSettingsEntity("plan-source-snapshot"),
            ),
        )
        database.planEntryDao().insert(
            PlanEntryEntity(
                "source-plan",
                "ACTIVITY",
                "plan-source",
                null,
                5,
                "plan-source-snapshot",
                null,
                "DAY",
                "1970-01-01",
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

        liveForExistingDatabase().startActivityFromPlan(
            com.alexandr5476.lifetracing.domain
                .PlanEntryId("source-plan"),
            instant(50),
            instant(60),
            ZoneOffset.UTC,
        )

        assertEquals(listOf("plan-source"), repository.getRecent(1).map { it.id.value })
        assertEquals(60L, database.activityTemplateDao().getUserState("plan-source")?.lastUsedAtMs)
        assertEquals(5L, database.activityTemplateDao().getById("plan-source")?.revision)
    }

    @Test
    fun duplicationCreatesIndependentLineageAndCopiesOnlyActiveReusableConfiguration() {
        val repository = repository()
        repository.createFolder(FolderId("folder"), "Folder", null, instant(1))
        repository.createTag(TagId("tag"), "Tag", instant(1))
        activity(
            "activity",
            "Activity",
            folder = "folder",
            pinned = 1,
            recent = 2,
            fields =
                listOf(
                    activityField("active-field", "activity", deleted = null),
                    activityField("deleted-field", "activity", deleted = 3),
                ),
        )
        repository.addTag(LibraryTemplateId.Activity(ActivityTemplateId("activity")), TagId("tag"))
        seedSnapshot("step", "STOPWATCH")
        sequence(
            "sequence",
            "Sequence",
            folder = "folder",
            pinned = 1,
            recent = 2,
            fields = listOf(sequenceField("sequence-field", "sequence")),
            nodes = listOf(step("source-node", "sequence", "step")),
        )
        repository.addTag(LibraryTemplateId.Sequence(SequenceTemplateId("sequence")), TagId("tag"))

        val activityCopy = repository.duplicateActivityTemplate(ActivityTemplateId("activity"), instant(10))
        val sequenceCopy = repository.duplicateSequenceTemplate(SequenceTemplateId("sequence"), instant(10))

        assertNotEquals(ActivityTemplateId("activity"), activityCopy.id)
        assertNotEquals("activity-series", activityCopy.statisticsSeriesId.value)
        assertEquals(FolderId("folder"), activityCopy.folderId)
        assertEquals(setOf(TagId("tag")), activityCopy.tagIds)
        assertEquals(1, activityCopy.fields.size)
        assertNotEquals(ActivityTemplateFieldId("active-field"), activityCopy.fields.single().id)
        assertNull(database.activityTemplateDao().getUserState(activityCopy.id.value)?.pinnedRank)
        assertNull(database.activityTemplateDao().getUserState(activityCopy.id.value)?.lastUsedAtMs)

        assertNotEquals(SequenceTemplateId("sequence"), sequenceCopy.id)
        assertNotEquals("sequence-series", sequenceCopy.statisticsSeriesId.value)
        assertEquals(FolderId("folder"), sequenceCopy.folderId)
        assertEquals(setOf(TagId("tag")), sequenceCopy.tagIds)
        assertNotEquals(SequenceTemplateFieldId("sequence-field"), sequenceCopy.fields.single().id)
        assertNotEquals(SequenceNodeId("source-node"), sequenceCopy.nodes.single().id)
        assertEquals(
            ActivitySnapshotId("step"),
            (sequenceCopy.nodes.single() as com.alexandr5476.lifetracing.domain.ActivityStep).activitySnapshotId,
        )
        assertNull(sequenceCopy.userState.pinnedRank)
        assertNull(sequenceCopy.userState.lastUsedAt)
        assertNotNull(database.statisticsSeriesDao().getById(activityCopy.statisticsSeriesId.value))
        assertNotNull(database.statisticsSeriesDao().getById(sequenceCopy.statisticsSeriesId.value))
    }

    private fun sequenceDraftWithFirstCountdown(
        authoring: TemplateAuthoringRepository,
        sequence: com.alexandr5476.lifetracing.domain.SequenceTemplate,
        countdown: Duration,
    ): SequenceTemplateDraft {
        val step = sequence.nodes.single() as ActivityStep
        val snapshots =
            mapOf(step.activitySnapshotId to requireNotNull(authoring.getStepSnapshot(sequence.id, step.id)))
        val draft = sequence.toAuthoringDraft(snapshots)
        val first = draft.nodes.single() as SequenceNodeDraft.Step
        return draft.copy(
            nodes = listOf(SequenceNodeDraft.Step(first.value.copy(overrides = SequenceStepOverrides(countdown)))),
        )
    }

    private fun repository(
        activityExecutionCollision: String? = null,
        sequenceExecutionCollision: String? = null,
    ): LibraryRepository {
        var activityExecution = 0
        var sequenceExecution = 0
        var occurrence = 0
        var interval = 0
        var activitySnapshot = 0
        var activitySnapshotField = 0
        var activitySnapshotOption = 0
        var sequenceSnapshot = 0
        var sequenceSnapshotField = 0
        var sequenceSnapshotOption = 0
        var sequenceSnapshotNode = 0
        var activityTemplate = 0
        var activityField = 0
        var activityOption = 0
        var sequenceTemplate = 0
        var sequenceField = 0
        var sequenceOption = 0
        var sequenceNode = 0
        var series = 0
        val live =
            LiveSessionRepository(
                database,
                { ActivityExecutionId(activityExecutionCollision ?: "activity-execution-${++activityExecution}") },
                { ActivityExecutionPauseId("pause-${++activityExecution}") },
                { SequenceExecutionId(sequenceExecutionCollision ?: "sequence-execution-${++sequenceExecution}") },
                { SequenceOccurrenceId("occurrence-${++occurrence}") },
                { SequenceIntervalId("interval-${++interval}") },
            )
        return LibraryRepository(
            database,
            live,
            ActivitySnapshotFactory(
                { ActivitySnapshotId("activity-launch-${++activitySnapshot}") },
                { ActivitySnapshotFieldId("activity-launch-field-${++activitySnapshotField}") },
                { ActivitySnapshotCategoryOptionId("activity-launch-option-${++activitySnapshotOption}") },
            ),
            SequenceSnapshotFactory(
                { SequenceSnapshotId("sequence-launch-${++sequenceSnapshot}") },
                { SequenceSnapshotFieldId("sequence-launch-field-${++sequenceSnapshotField}") },
                { SequenceSnapshotCategoryOptionId("sequence-launch-option-${++sequenceSnapshotOption}") },
                { SequenceSnapshotNodeId("sequence-launch-node-${++sequenceSnapshotNode}") },
            ),
            { ActivityTemplateId("activity-copy-${++activityTemplate}") },
            { ActivityTemplateFieldId("activity-copy-field-${++activityField}") },
            { CategoryOptionId("activity-copy-option-${++activityOption}") },
            { SequenceTemplateId("sequence-copy-${++sequenceTemplate}") },
            { SequenceTemplateFieldId("sequence-copy-field-${++sequenceField}") },
            { SequenceTemplateCategoryOptionId("sequence-copy-option-${++sequenceOption}") },
            { SequenceNodeId("sequence-copy-node-${++sequenceNode}") },
            { StatisticsSeriesId("copy-series-${++series}") },
        )
    }

    private fun rebuildDatabaseWithQueryCallback(queries: MutableList<Pair<String, List<Any?>>>) {
        database.close()
        database =
            LifeTracingDatabase
                .inMemoryBuilder(ApplicationProvider.getApplicationContext<Context>())
                .setQueryCallback(
                    RoomDatabase.QueryCallback { sql, bindArgs -> queries += sql to bindArgs },
                    Executor { command -> command.run() },
                ).allowMainThreadQueries()
                .build()
    }

    private fun insertWideFolderSubtree(
        root: String,
        childCount: Int,
    ) {
        database.runInTransaction {
            database.folderDao().insert(FolderEntity(root, root, null, 0, 0))
            repeat(childCount) { index ->
                val id = "$root-child-$index"
                database.folderDao().insert(FolderEntity(id, id, root, 0, 0))
            }
        }
    }

    private fun assertArchiveBindChunks(queries: List<Pair<String, List<Any?>>>) {
        val archiveQueries = synchronized(queries) { queries.toList() }
        val activityBindCounts =
            archiveQueries.filter { "UPDATE activity_templates SET deleted_at_ms" in it.first }.map { it.second.size }
        val sequenceBindCounts =
            archiveQueries.filter { "UPDATE sequence_templates SET deleted_at_ms" in it.first }.map { it.second.size }
        assertEquals(listOf(899, 2), activityBindCounts.map { it - 1 })
        assertEquals(listOf(899, 2), sequenceBindCounts.map { it - 1 })
        assertEquals(listOf(900, 3), activityBindCounts)
        assertEquals(listOf(900, 3), sequenceBindCounts)
        assertTrue(activityBindCounts.all { it <= 900 })
        assertTrue(sequenceBindCounts.all { it <= 900 })
    }

    private fun activityCommands(): ActivityCommandRepository {
        var execution = 0
        var snapshot = 0
        var field = 0
        var option = 0
        return ActivityCommandRepository(
            database,
            LiveSessionRepository(
                database,
                { ActivityExecutionId("command-execution-${++execution}") },
                { ActivityExecutionPauseId("command-pause-${++execution}") },
                { SequenceExecutionId("unused-sequence") },
                { SequenceOccurrenceId("unused-occurrence") },
                { SequenceIntervalId("unused-interval") },
            ),
            ActivitySnapshotFactory(
                { ActivitySnapshotId("command-snapshot-${++snapshot}") },
                { ActivitySnapshotFieldId("command-field-${++field}") },
                { ActivitySnapshotCategoryOptionId("command-option-${++option}") },
            ),
            { ActivityExecutionId("command-execution-${++execution}") },
        )
    }

    private fun liveForExistingDatabase(): LiveSessionRepository {
        var pause = 0
        return LiveSessionRepository(
            database,
            { ActivityExecutionId("unused") },
            { ActivityExecutionPauseId("completion-pause-${++pause}") },
            { SequenceExecutionId("unused-sequence") },
            { SequenceOccurrenceId("unused-occurrence") },
            { SequenceIntervalId("unused-interval") },
        )
    }

    private fun activity(
        id: String,
        name: String,
        mode: String = "STOPWATCH",
        folder: String? = null,
        deleted: Long? = null,
        revision: Long = 1,
        pinned: Int? = null,
        recent: Long? = null,
        fields: List<ActivityTemplateFieldEntity> = emptyList(),
        settings: ActivityTemplateSettingsEntity = ActivityTemplateSettingsEntity(id),
    ) {
        series("$id-series", "ACTIVITY")
        database.activityTemplateDao().insertAggregate(
            ActivityTemplateAggregateEntity(
                ActivityTemplateEntity(
                    id,
                    name,
                    "$name comment",
                    mode,
                    if (mode == "TIMER") 60_000 else null,
                    "$id-series",
                    revision,
                    0,
                    0,
                    deleted,
                    folder,
                ),
                settings,
                fields = fields,
                userState = ActivityTemplateUserStateEntity(id, pinned, recent),
            ),
        )
    }

    private fun sequence(
        id: String,
        name: String,
        folder: String? = null,
        deleted: Long? = null,
        revision: Long = 1,
        pinned: Int? = null,
        recent: Long? = null,
        fields: List<SequenceTemplateFieldEntity> = emptyList(),
        nodes: List<SequenceNodeEntity> = emptyList(),
        settings: SequenceTemplateSettingsEntity = SequenceTemplateSettingsEntity(id),
        stepOverrides: List<SequenceStepOverrideEntity> = emptyList(),
    ) {
        series("$id-series", "SEQUENCE")
        database.sequenceTemplateDao().insertAggregate(
            SequenceTemplateAggregateEntity(
                SequenceTemplateEntity(id, name, "$name comment", "$id-series", revision, 0, 0, deleted, folder),
                settings,
                SequenceTemplateUserStateEntity(id, pinned, recent),
                fields = fields,
                nodes = nodes,
                stepOverrides = stepOverrides,
            ),
        )
    }

    private fun seedSnapshot(
        id: String,
        mode: String,
    ) {
        series("activity-series", "ACTIVITY")
        series("sequence-series", "SEQUENCE")
        database.activitySnapshotDao().insertAggregate(
            ActivitySnapshotAggregateEntity(
                ActivitySnapshotEntity(id, id, null, mode, null, null, null, "activity-series", false, 0),
                ActivitySnapshotSettingsEntity(id),
            ),
        )
    }

    private fun step(
        id: String,
        sequenceId: String,
        snapshotId: String,
    ) = SequenceNodeEntity(id, sequenceId, "STEP", null, 0, snapshotId, null)

    private fun standaloneExecution(
        id: String,
        snapshotId: String,
        seriesId: String,
    ) {
        database.activityExecutionDao().insertAggregate(
            ActivityExecutionAggregateEntity(
                ActivityExecutionEntity(
                    id,
                    snapshotId,
                    "STANDALONE",
                    null,
                    null,
                    null,
                    seriesId,
                    "RUNNING",
                    0,
                    null,
                    null,
                    "UTC",
                    0,
                    "1970-01-01",
                    null,
                    null,
                    0,
                    0,
                ),
            ),
        )
    }

    private fun activityField(
        id: String,
        owner: String,
        deleted: Long?,
        name: String = id,
    ) = ActivityTemplateFieldEntity(id, owner, 0, name, "NUMBER", "reps", 0, 1_000, null, null, true, 0, 0, deleted)

    private fun sequenceField(
        id: String,
        owner: String,
    ) = SequenceTemplateFieldEntity(id, owner, 0, id, "NUMBER", "reps", 0, 1_000, null, null, true, 0, 0, null)

    private fun series(
        id: String,
        kind: String,
    ) {
        if (database.statisticsSeriesDao().getById(id) == null) {
            database.statisticsSeriesDao().insert(StatisticsSeriesEntity(id, kind, id, 0, null))
        }
    }

    private fun assertIdentity(
        activityId: String,
        sequenceId: String,
        activityRevision: Long,
        sequenceRevision: Long,
    ) {
        assertEquals(activityRevision, database.activityTemplateDao().getById(activityId)?.revision)
        assertEquals(sequenceRevision, database.sequenceTemplateDao().getById(sequenceId)?.revision)
        assertEquals("$activityId-series", database.activityTemplateDao().getById(activityId)?.statisticsSeriesId)
        assertEquals("$sequenceId-series", database.sequenceTemplateDao().getById(sequenceId)?.statisticsSeriesId)
    }

    private fun instant(ms: Long): Instant = Instant.ofEpochMilli(ms)

    private fun count(table: String): Int =
        database.openHelper.readableDatabase.query("SELECT COUNT(*) FROM `$table`").use {
            check(it.moveToFirst())
            it.getInt(0)
        }

    private fun deterministicAuthoringIds(prefix: String): TemplateAuthoringIds {
        var next = 0

        fun id(kind: String) = "$prefix-$kind-${next++}"
        return TemplateAuthoringIds(
            { ActivityTemplateId(id("activity")) },
            { SequenceTemplateId(id("sequence")) },
            { StatisticsSeriesId(id("series")) },
            { ActivityTemplateFieldId(id("activity-field")) },
            { CategoryOptionId(id("activity-option")) },
            { SequenceTemplateFieldId(id("sequence-field")) },
            { SequenceTemplateCategoryOptionId(id("sequence-option")) },
            { SequenceNodeId(id("node")) },
            { ActivitySnapshotId(id("snapshot")) },
            { ActivitySnapshotFieldId(id("snapshot-field")) },
            { ActivitySnapshotCategoryOptionId(id("snapshot-option")) },
        )
    }
}
