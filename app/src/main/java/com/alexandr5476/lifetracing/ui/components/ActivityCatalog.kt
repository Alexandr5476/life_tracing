package com.alexandr5476.lifetracing.ui.components

import com.alexandr5476.lifetracing.domain.CatalogLocation
import com.alexandr5476.lifetracing.domain.CatalogPage
import com.alexandr5476.lifetracing.domain.CatalogRequest
import com.alexandr5476.lifetracing.domain.LibraryTemplateId
import com.alexandr5476.lifetracing.domain.ReadCatalog
import kotlinx.coroutines.CancellationException

/** A page belongs to one picker and one directory. A late response cannot replace a newer search. */
data class ActivityCatalog(
    val location: CatalogLocation = CatalogLocation(),
    val page: CatalogPage? = null,
    val loading: Boolean = false,
    val failed: Boolean = false,
    val canLoadMore: Boolean = false,
) {
    internal fun request(
        next: CatalogLocation? = null,
        append: Boolean = false,
    ): ActivityCatalog? =
        when {
            next != null && next != location -> ActivityCatalog(next, loading = true)
            loading -> null
            append && !canLoadMore -> null
            !append && page != null -> null
            else -> copy(loading = true, failed = false)
        }

    internal suspend fun read(choices: ReadCatalog): ActivityCatalog =
        try {
            val cursor = page?.items?.lastOrNull()
            val response = choices(CatalogRequest(location, limit = PAGE_SIZE, after = cursor))
            require(response.items.all { it.id is LibraryTemplateId.Activity })
            val rows = (page?.items.orEmpty() + response.items).distinctBy { it.id }
            copy(
                page =
                    response.copy(
                        items = rows,
                        folders = page?.folders ?: response.folders,
                        folder = page?.folder ?: response.folder,
                    ),
                loading = false,
                canLoadMore = response.items.size == PAGE_SIZE && rows.lastOrNull()?.id != cursor?.id,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            copy(loading = false, failed = true)
        }

    private companion object {
        const val PAGE_SIZE = 50
    }
}
