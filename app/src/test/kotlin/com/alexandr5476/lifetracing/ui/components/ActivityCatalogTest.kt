package com.alexandr5476.lifetracing.ui.components

import com.alexandr5476.lifetracing.domain.ActivityTemplateId
import com.alexandr5476.lifetracing.domain.CatalogLocation
import com.alexandr5476.lifetracing.domain.CatalogPage
import com.alexandr5476.lifetracing.domain.FolderId
import com.alexandr5476.lifetracing.domain.LibraryKindFilter
import com.alexandr5476.lifetracing.domain.LibraryTemplateId
import com.alexandr5476.lifetracing.domain.SequenceTemplateId
import com.alexandr5476.lifetracing.domain.TemplateChoice
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ActivityCatalogTest {
    private val source = TemplateChoice(ActivityTemplateId("reader"), "Reading")

    @Test
    fun changingDirectoryAndSearchingDropsTheCursorButClosingSearchKeepsTheFolder() =
        runBlocking {
            val location = CatalogLocation(folderId = FolderId("shelf"))
            val first =
                requireNotNull(ActivityCatalog().request(location)).read { request ->
                    assertEquals(location, request.location)
                    assertEquals(LibraryKindFilter.ACTIVITIES, request.filter)
                    assertNull(request.after)
                    CatalogPage(List(request.limit) { TemplateChoice(ActivityTemplateId("item-$it"), "Same") })
                }
            val pending = requireNotNull(first.request(append = true))
            assertNull(pending.request(append = true))
            val failed =
                pending.read { request ->
                    assertEquals(first.page!!.items.last(), request.after)
                    error("Read failed")
                }
            assertTrue(failed.failed)
            assertEquals(first.page, failed.page)
            val next =
                requireNotNull(failed.request(append = true)).read { request ->
                    CatalogPage(listOf(requireNotNull(request.after), source))
                }
            assertFalse(next.failed)
            assertFalse(next.canLoadMore)
            assertEquals(first.page!!.items + source, next.page!!.items)
            val query = location.copy(query = "read")
            val search =
                requireNotNull(next.request(query)).read {
                    assertEquals(query, it.location)
                    assertNull(it.after)
                    CatalogPage(listOf(source))
                }
            assertEquals(listOf(source), search.page!!.items)
            val returned = requireNotNull(search.request(search.location.copy(query = "")))
            assertEquals(location, returned.location)
            assertNull(returned.page)
        }

    @Test
    fun aSequenceReturnedAsAnActivityChoiceIsNeverAdmitted() =
        runBlocking {
            val result =
                requireNotNull(ActivityCatalog().request()).read {
                    CatalogPage(
                        listOf(
                            TemplateChoice(
                                LibraryTemplateId.Sequence(SequenceTemplateId("reader")),
                                "Reading",
                                null,
                                null,
                            ),
                        ),
                    )
                }
            assertTrue(result.failed)
            assertNull(result.page)
        }
}
