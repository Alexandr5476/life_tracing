package com.alexandr5476.lifetracing.data.persistence

import com.alexandr5476.lifetracing.domain.ActivityTemplateId
import com.alexandr5476.lifetracing.domain.CatalogMainNumber
import com.alexandr5476.lifetracing.domain.CatalogPage
import com.alexandr5476.lifetracing.domain.CatalogRequest
import com.alexandr5476.lifetracing.domain.FolderId
import com.alexandr5476.lifetracing.domain.LibraryKindFilter
import com.alexandr5476.lifetracing.domain.LibraryTemplateId
import com.alexandr5476.lifetracing.domain.LibraryTrackableKind
import com.alexandr5476.lifetracing.domain.PlanActivityRowMetadata
import com.alexandr5476.lifetracing.domain.SequenceTemplateId
import com.alexandr5476.lifetracing.domain.TemplateChoice
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import java.time.Duration
import java.util.concurrent.Callable

/** The directory and its bounded page come from the same read transaction. */
internal fun LifeTracingDatabase.templateCatalog(
    request: CatalogRequest,
    stepMetadata: Boolean = false,
): CatalogPage =
    runInTransaction(
        Callable {
            val location = request.location
            val limit = request.limit
            val after = request.after
            require(limit in 1..LibraryRepository.CATALOG_MAX_PAGE_SIZE) { "Catalog page limit is out of range" }
            val current =
                location.folderId?.takeUnless { location.searching }?.let {
                    requireNotNull(folderDao().getById(it.value)) { "Unknown folder" }.toDomain()
                }
            val folders =
                when {
                    location.searching || after != null -> emptyList()
                    current == null -> folderDao().getRoots()
                    else -> folderDao().getChildren(current.id.value)
                }
            val rows =
                if (stepMetadata) {
                    request.fetchPage(libraryDao()::stepChoices).map { it.toChoice() }
                } else {
                    request.fetchPage(libraryDao()::templateChoices).map { it.toChoice() }
                }
            CatalogPage(rows, folders.map(FolderEntity::toDomain), current)
        },
    )

private fun <T> CatalogRequest.fetchPage(
    read: (String?, String?, String?, Boolean, Int, Long, String?, String?, String?) -> List<T>,
): List<T> {
    val kind =
        when (filter) {
            LibraryKindFilter.ALL -> null
            LibraryKindFilter.ACTIVITIES -> LibraryTrackableKind.ACTIVITY.name
            LibraryKindFilter.SEQUENCES -> LibraryTrackableKind.SEQUENCE.name
        }
    val folder = location.folderId?.takeUnless { location.searching }
    return read(
        location.query.takeIf { location.searching }?.toLikePattern(),
        kind,
        folder?.value,
        location.atRoot,
        limit,
        if (location.atRoot) after?.pinnedRank?.toLong() ?: UNPINNED_SLOT else 0L,
        after?.name,
        after?.id?.let { if (it is LibraryTemplateId.Activity) "ACTIVITY" else "SEQUENCE" },
        after?.id?.value,
    )
}

private fun TemplateChoiceRow.toChoice(): TemplateChoice {
    val identity =
        when (LibraryTrackableKind.valueOf(kind)) {
            LibraryTrackableKind.ACTIVITY -> LibraryTemplateId.Activity(ActivityTemplateId(id))
            LibraryTrackableKind.SEQUENCE -> LibraryTemplateId.Sequence(SequenceTemplateId(id))
        }
    return TemplateChoice(
        identity,
        name,
        shortComment,
        timeTrackingMode?.let {
            PlanActivityRowMetadata(
                TimeTrackingMode.valueOf(it),
                timerTargetMs?.let(Duration::ofMillis),
            )
        },
        folderId?.let(::FolderId),
        pinnedRank,
    )
}

private fun StepChoiceRow.toChoice(): TemplateChoice =
    template.toChoice().copy(
        mainValue =
            mainValueName?.let {
                CatalogMainNumber(it, mainValueUnit, mainValueDisplayPrecision, mainValueDefaultNumberScaled)
            },
    )
