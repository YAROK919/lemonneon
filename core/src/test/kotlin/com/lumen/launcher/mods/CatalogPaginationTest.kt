package com.lumen.launcher.mods

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Regression tests for the shared page arithmetic used by all catalogue tabs. */
class CatalogPaginationTest {

    private fun project(id: String, source: ModSource = ModSource.MODRINTH): ModProject = ModProject(
        id = id,
        source = source,
        slug = id,
        title = id,
        description = "",
        author = "",
        iconUrl = null,
        downloads = 0,
        categories = emptyList(),
        projectType = ModProjectType.MOD,
    )

    @Test
    fun `offset and index map to one-based pages`() {
        assertEquals(0, CatalogPagination.offsetOf(1, 24))
        assertEquals(24, CatalogPagination.offsetOf(2, 24))
        assertEquals(48, CatalogPagination.indexOf(3, 24))
        assertEquals(0, CatalogPagination.offsetOf(0, 24))
        assertEquals(1, CatalogPagination.pageOf(0, 24))
        assertEquals(2, CatalogPagination.pageOf(24, 24))
        assertEquals(3, CatalogPagination.pageOf(48, 24))
        assertEquals(1, CatalogPagination.pageOf(-10, 24))
    }

    @Test
    fun `totalPages rounds up and returns zero for an empty catalogue`() {
        assertEquals(0, CatalogPagination.totalPages(0, 24))
        assertEquals(1, CatalogPagination.totalPages(1, 24))
        assertEquals(1, CatalogPagination.totalPages(24, 24))
        assertEquals(3, CatalogPagination.totalPages(25, 12))
        assertNull(CatalogPagination.totalPages(null, 24))
    }

    @Test
    fun `hasMore uses totalCount when present and page fullness otherwise`() {
        assertFalse(CatalogPagination.hasMore(0, 24, 10, 10))
        assertTrue(CatalogPagination.hasMore(0, 24, 24, 40))
        assertFalse(CatalogPagination.hasMore(24, 24, 16, 40))
        assertTrue(CatalogPagination.hasMore(0, 24, 24, null))
        assertFalse(CatalogPagination.hasMore(0, 24, 23, null))
    }

    @Test
    fun `page carries normalised cursor and total`() {
        val result = CatalogPagination.page(
            items = listOf(project("a"), project("b")),
            offset = 24,
            pageSize = 24,
            totalCount = 26,
        )
        assertEquals(2, result.page)
        assertEquals(24, result.offset)
        assertEquals(24, result.pageSize)
        assertEquals(26, result.totalCount)
        assertEquals(2, result.totalPages)
        assertFalse(result.hasMore)
    }

    @Test
    fun `combine deduplicates projects and keeps page metadata`() {
        val modrinth = CatalogPagination.page(
            items = listOf(project("a"), project("b")),
            offset = 24,
            pageSize = 24,
            totalCount = 60,
        )
        val curseForge = CatalogPagination.page(
            items = listOf(project("b"), project("c", ModSource.CURSEFORGE)),
            offset = 24,
            pageSize = 24,
            totalCount = 80,
        )
        val combined = CatalogPagination.combine(listOf(modrinth, curseForge), primaryOffset = 24)
        assertEquals(listOf("a", "b", "c"), combined.items.map { it.id })
        assertEquals(2, combined.page)
        assertEquals(24, combined.offset)
        assertEquals(140, combined.totalCount)
        assertEquals(6, combined.totalPages)
        assertTrue(combined.hasMore)
    }

    @Test
    fun `combine keeps hasMore when one provider failed partially`() {
        val modrinth = CatalogPagination.page(listOf(project("a")), offset = 0, pageSize = 24, totalCount = 50)
        val combined = CatalogPagination.combine(listOf(modrinth), primaryOffset = 0, primaryPageSize = 24)
        assertEquals(1, combined.items.size)
        assertEquals(50, combined.totalCount)
        assertTrue(combined.hasMore)
    }
}
