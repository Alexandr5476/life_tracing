package com.alexandr5476.lifetracing.domain

import java.time.Duration

/** Mixed catalog window. Filter by allowed type after choosing the newest reusable templates. */
const val RECENT_TEMPLATE_LIMIT = 12

/** A global query does not replace the folder the user was browsing. */
data class CatalogLocation(
    val query: String = "",
    val folderId: FolderId? = null,
) {
    val searching: Boolean get() = query.isNotBlank()
    val atRoot: Boolean get() = !searching && folderId == null
}

data class CatalogRequest(
    val location: CatalogLocation = CatalogLocation(),
    val filter: LibraryKindFilter = LibraryKindFilter.ACTIVITIES,
    val limit: Int = 40,
    val after: TemplateChoice? = null,
)

data class CatalogMainNumber(
    val name: String,
    val unit: String?,
    val displayPrecision: Int?,
    val defaultScaled: Long?,
)

/** Lightweight metadata only. The selected template is read and versioned separately. */
data class TemplateChoice(
    val id: LibraryTemplateId,
    val name: String,
    val shortComment: String?,
    val activityMetadata: PlanActivityRowMetadata?,
    val folderId: FolderId? = null,
    val pinnedRank: Int? = null,
    val mainValue: CatalogMainNumber? = null,
    val recentRank: Int? = null,
) {
    constructor(
        id: ActivityTemplateId,
        name: String,
        timeTrackingMode: TimeTrackingMode = TimeTrackingMode.STOPWATCH,
        timerTarget: Duration? = null,
        mainValue: CatalogMainNumber? = null,
    ) : this(
        LibraryTemplateId.Activity(id),
        name,
        null,
        PlanActivityRowMetadata(timeTrackingMode, timerTarget),
        mainValue = mainValue,
    )

    val activityId: ActivityTemplateId get() = (id as LibraryTemplateId.Activity).id

    fun asTrackable(): LibraryTrackable =
        LibraryTrackable(
            id,
            name,
            shortComment,
            folderId,
            emptySet(),
            pinnedRank,
            null,
            null,
            activityMetadata?.timeTrackingMode,
        )
}

data class CatalogPage(
    val items: List<TemplateChoice> = emptyList(),
    val folders: List<Folder> = emptyList(),
    val folder: Folder? = null,
) {
    val empty: Boolean get() = items.isEmpty() && folders.isEmpty()
}

typealias ReadCatalog = suspend (CatalogRequest) -> CatalogPage
