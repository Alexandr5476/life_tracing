package com.alexandr5476.lifetracing.domain

enum class CatalogPrimary { START, MARK, REPLACE }

/** The same admission rule applies to list rows, retained callbacks and reloaded targets. */
data class CatalogActions internal constructor(
    val primary: CatalogPrimary?,
) {
    val offersOptions: Boolean get() = primary == CatalogPrimary.START || primary == CatalogPrimary.MARK
    val canOrganize: Boolean get() = primary != null && primary != CatalogPrimary.REPLACE
    val marksComplete: Boolean get() = primary == CatalogPrimary.MARK
    val startsLive: Boolean get() = primary == CatalogPrimary.START
}

fun LibraryTemplateId.catalogActions(
    replacing: Boolean = false,
    mode: TimeTrackingMode? = null,
    archived: Boolean = false,
): CatalogActions =
    CatalogActions(
        when {
            archived -> null
            replacing -> CatalogPrimary.REPLACE.takeIf { this is LibraryTemplateId.Activity }
            this is LibraryTemplateId.Activity && mode == TimeTrackingMode.NO_LIVE_TRACKING -> CatalogPrimary.MARK
            else -> CatalogPrimary.START
        },
    )

fun LibraryTrackable.catalogActions(replacing: Boolean): CatalogActions =
    id.catalogActions(replacing, timeTrackingMode, isArchived)

fun LibraryLaunchTarget.catalogActions(replacing: Boolean = false): CatalogActions =
    id.catalogActions(replacing, (this as? LibraryLaunchTarget.Activity)?.timeTrackingMode)
