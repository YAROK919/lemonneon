package com.lumen.launcher.mods

import com.lumen.launcher.downloader.DownloadRequest

/**
 * Catalogue abstraction over Modrinth and CurseForge.
 *
 * Both backends speak different JSON; both get mapped onto the same [ModProject] /
 * [ModVersion] model so the rest of the launcher never branches on the source.
 */
interface ModRepository {

    /**
     * Search one catalogue page. `query` may be blank (browse by filters); `offset` is the
     * 0-based cursor and `limit` the maximum number of projects to return.
     */
    suspend fun search(
        query: String,
        gameVersion: String?,
        loader: LoaderKind?,
        type: ModProjectType,
        offset: Int = 0,
        limit: Int = 20,
    ): CatalogPageResult

    /** Project by id or slug, or `null` when not found. */
    suspend fun project(idOrSlug: String): ModProject?

    /** Versions of a project, newest first, optionally filtered. */
    suspend fun versions(
        projectId: String,
        gameVersion: String? = null,
        loader: LoaderKind? = null,
    ): List<ModVersion>

    /** Turn a catalogued version into a download bound for a local path. */
    suspend fun resolveDownload(version: ModVersion): DownloadRequest

    /**
     * Project that a local jar's fingerprint belongs to, when the source can tell.
     *
     * Modrinth identifies files by SHA-512 and CurseForge by a MurmurHash2 fingerprint; both
     * backends answer the same question, so a source that cannot answer returns `null` rather
     * than failing — a missing answer is normal for a file the catalogue never saw.
     */
    suspend fun fingerprintProject(fingerprint: Long): ModProject? = null
}
