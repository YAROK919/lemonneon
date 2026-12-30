package com.lumen.launcher.mods

/**
 * One page of a catalogue search.
 *
 * Modrinth reports only `offset` and `limit`, while CurseForge reports `index`, `pageSize` and
 * `totalCount`; normalising both into this structure is what lets every tab advance a page
 * without knowing which provider answered. [page] is 1-based for the UI, [offset] is the
 * 0-based provider cursor used to request it.
 */
data class CatalogPageResult(
    val items: List<ModProject> = emptyList(),
    val page: Int = 1,
    val offset: Int = 0,
    val pageSize: Int = DEFAULT_PAGE_SIZE,
    val totalCount: Int? = null,
    val hasMore: Boolean = false,
    val totalPages: Int? = null,
) {
    /** Stable cache key for combining pages of the same query. */
    val itemsKey: String get() = items.joinToString("\n") { "${it.source}:${it.id}" }

    companion object {
        const val DEFAULT_PAGE_SIZE = 24
    }
}

/** Pure arithmetic shared by both providers and by the combined search. */
object CatalogPagination {

    /** 1-based page number for a 0-based [offset], never below 1. */
    fun pageOf(offset: Int, pageSize: Int): Int = (offset.coerceAtLeast(0) / pageSize.coerceAtLeast(1)) + 1

    /** 0-based provider offset for a 1-based [page], never below 1. */
    fun offsetOf(page: Int, pageSize: Int): Int = (page.coerceAtLeast(1) - 1) * pageSize.coerceAtLeast(1)

    /** CurseForge calls the same 0-based cursor `index`. */
    fun indexOf(page: Int, pageSize: Int): Int = offsetOf(page, pageSize)

    /** Number of pages when the provider reports [totalCount], or `null` when unknown. */
    fun totalPages(totalCount: Int?, pageSize: Int): Int? {
        val total = totalCount ?: return null
        if (total <= 0) return 0
        val size = pageSize.coerceAtLeast(1)
        return 1 + (total - 1) / size
    }

    /**
     * Whether another page can be requested.
     *
     * When [totalCount] is known, it decides — a short last page still means the end. When it is
     * unknown (Modrinth does not send one), a full page is treated as "possibly more" and a short
     * page as "no more".
     */
    fun hasMore(offset: Int, pageSize: Int, returned: Int, totalCount: Int?): Boolean {
        val size = pageSize.coerceAtLeast(1)
        val start = offset.coerceAtLeast(0)
        // A provider can report `totalCount` smaller than `offset + returned` (a stale count, or
        // a cursor past the end). That still means the current slice is the last one.
        val total = totalCount ?: return returned >= size
        return total > 0 && start + size < total
    }

    /** Build a page from a provider response in a single step, keeping the arithmetic in one place. */
    fun page(
        items: List<ModProject>,
        offset: Int,
        pageSize: Int,
        totalCount: Int? = null,
    ): CatalogPageResult {
        val size = pageSize.coerceAtLeast(1)
        val start = offset.coerceAtLeast(0)
        // A provider that reports a total smaller than the returned slice still has to expose
        // the slice, but must not claim additional pages beyond it.
        val total = totalCount?.let { maxOf(it, start + items.size) }
        return CatalogPageResult(
            items = items,
            page = (start / size) + 1,
            offset = start,
            pageSize = size,
            totalCount = total,
            hasMore = hasMore(start, size, items.size, total),
            totalPages = totalPages(total, size),
        )
    }

    /**
     * Combine provider pages into one ordered result for the unified search.
     *
     * Deduplication is by `(source, id)` so the same project from two catalogues is not shown
     * twice, and `hasMore` is true if either provider still has a page to deliver. The offsets
     * are provider-local: each provider is asked for its own page, and the combined `offset` is
     * the cursor of the primary provider (used for the UI's page indicator).
     */
    fun combine(
        pages: List<CatalogPageResult>,
        primaryOffset: Int = 0,
        primaryPageSize: Int = CatalogPageResult.DEFAULT_PAGE_SIZE,
    ): CatalogPageResult {
        val seen = HashSet<String>()
        val merged = ArrayList<ModProject>()
        for (page in pages) {
            for (item in page.items) {
                if (seen.add("${item.source}:${item.id}")) merged += item
            }
        }
        val primary = pages.firstOrNull()
        val total = pages.mapNotNull { it.totalCount }.reduceOrNull { a, b -> a + b }
        return CatalogPageResult(
            items = merged,
            page = primary?.page ?: (primaryOffset / primaryPageSize.coerceAtLeast(1) + 1),
            offset = primary?.offset ?: primaryOffset,
            pageSize = primary?.pageSize ?: primaryPageSize,
            totalCount = total,
            hasMore = pages.any { it.hasMore },
            totalPages = totalPages(total, primary?.pageSize ?: primaryPageSize),
        )
    }
}
