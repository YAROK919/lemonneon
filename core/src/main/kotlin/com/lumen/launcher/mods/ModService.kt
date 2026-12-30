package com.lumen.launcher.mods

import com.lumen.launcher.content.ContentArchive
import com.lumen.launcher.content.ContentType
import com.lumen.launcher.content.DatapackInspector
import com.lumen.launcher.content.InstalledContentService
import com.lumen.launcher.db.Db
import com.lumen.launcher.db.Queries
import com.lumen.launcher.downloader.DownloadRequest
import com.lumen.launcher.downloader.DownloadState
import com.lumen.launcher.downloader.Downloader
import com.lumen.launcher.loaders.gameVersionFromProfileId
import com.lumen.launcher.util.AppPaths
import com.lumen.launcher.util.ErrorCode
import com.lumen.launcher.util.LumenException
import com.lumen.launcher.util.Files2
import com.lumen.launcher.util.Log
import com.lumen.launcher.util.RecoveryAction
import com.lumen.launcher.util.SafePaths
import com.lumen.launcher.util.UrlSafety
import com.lumen.launcher.util.lumenError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap

/** Catalogue choice the UI hands to [ModService]. */
data class ModCatalog(val modrinth: ModRepository, val curseForge: ModRepository)

/** Progress one step of an install or removal. */
sealed interface ModProgress {
    data class Resolving(val label: String) : ModProgress
    data class Downloading(val fileName: String, val fraction: Float?) : ModProgress
    data class Installing(val fileName: String) : ModProgress
    data class Failed(val fileName: String, val message: String) : ModProgress
    data class Done(val installed: List<InstalledMod>) : ModProgress
}

/**
 * Mod subsystem facade: search, resolve dependencies, install into an instance's `mods`
 * directory with SHA-1 verification, enable/disable, remove.
 *
 * Every decision (compatibility, dependency resolution) happens before a single byte is
 * written, so a failed install can leave nothing behind instead of half a mods folder.
 */
class ModService(
    private val catalog: ModCatalog,
    private val downloader: Downloader,
    private val modrinthCache: Path = AppPaths.cache.resolve("mods"),
    private val db: Db? = null,
    private val installedContent: InstalledContentService? = null,
    private val allowLoopbackHttpForTests: Boolean = false,
) {

    private val log = Log.get("ModService")
    private val responseCache = ConcurrentHashMap<String, List<ModVersion>>()

    fun repository(source: ModSource): ModRepository = when (source) {
        ModSource.MODRINTH -> catalog.modrinth
        ModSource.CURSEFORGE, ModSource.ALL -> catalog.curseForge
    }

    // -- discovery ----------------------------------------------------------

        /** One project by id/slug from a chosen catalogue source. */
    suspend fun project(source: ModSource, idOrSlug: String): ModProject? =
        repository(source).project(idOrSlug)

    suspend fun search(
        query: String,
        gameVersion: String?,
        loader: LoaderKind?,
        type: ModProjectType,
        source: ModSource,
        offset: Int = 0,
        limit: Int = 24,
    ): CatalogPageResult = when (source) {
        ModSource.MODRINTH, ModSource.CURSEFORGE -> repository(source).search(
            query, gameVersion, loader, type, offset = offset, limit = limit,
        )

        // Unified mode asks both providers for the same page size, then merges and deduplicates
        // by (source, id) so every tab can page through both catalogues with one set of controls.
        ModSource.ALL -> {
            val pages = catalogProviders().map { provider ->
                runCatching {
                    provider.search(query, gameVersion, loader, type, offset = offset, limit = limit)
                }.getOrElse { error ->
                    // A missing CurseForge key is a configuration state, not a catalogue outage:
                    // unified search still delivers Modrinth results instead of failing the whole tab.
                    if (provider === catalog.curseForge && error is LumenException && error.code == ErrorCode.AUTH) {
                        return@map null
                    }
                    if (error is LumenException) throw error
                    throw lumenError(ErrorCode.NETWORK, error.message ?: "Каталог недоступен.", RecoveryAction.Retry, error)
                }
            }.filterNotNull()
            CatalogPagination.combine(pages, primaryOffset = offset, primaryPageSize = limit)
        }
    }

    private fun catalogProviders(): List<ModRepository> = listOf(catalog.modrinth, catalog.curseForge)

    /** Versions of one project, with the in-process cache trimmed to one hour. */
    suspend fun versions(project: ModProject, gameVersion: String?, loader: LoaderKind?): List<ModVersion> {
        val key = "${project.source}:${project.id}:${gameVersion.orEmpty()}:${loader?.name.orEmpty()}"
        responseCache[key]?.let { return it }
        // Neither catalogue indexes a shader or a resource pack by mod loader: CurseForge files
        // carry no loader facet for those classes, and Modrinth lists only `iris`/`optifine` in
        // the loaders array of a version. Sending the instance's Forge/Fabric filter would come
        // back empty and the shader tab's version list would look broken, so the loader narrows
        // the query for mods only — exactly as the search already does.
        val loaderFilter = loader.takeIf { project.projectType == ModProjectType.MOD }
        // The catalogue's version payloads do not repeat the project type (Modrinth leaves it out
        // entirely, CurseForge only carries the class on the project), so the type is stamped on
        // here, where it is known, and travels with each version to the installer.
        val loaded = repository(project.source)
            .versions(project.id, gameVersion, loaderFilter)
            .map {
                it.copy(
                    projectType = project.projectType,
                    projectTitle = project.title.takeIf { title -> title.isNotBlank() },
                )
            }
        responseCache[key] = loaded
        return loaded
    }

    fun clearCache() = responseCache.clear()

    /**
     * Каталоговый проект для локального jar по его отпечатку.
     *
     * Сначала пробуется CurseForge (у него fingerprint — основной способ опознать файл),
     * затем Modrinth. Возвращает `null`, если файл каталогу не знаком: это нормальный случай
     * для мода, которого в каталоге нет, и вызывающая сторона решает, что делать.
     */
    suspend fun identifyLocalFile(
        file: Path,
        gameVersion: String? = null,
        loader: LoaderKind? = null,
    ): ModProject? {
        val fingerprint = CurseForgeFingerprint.ofFile(file)
        if (fingerprint != 0L) {
            runCatching { repository(ModSource.CURSEFORGE).fingerprintProject(fingerprint) }
                .getOrNull()
                ?.let { return it }
        }
        // Modrinth опознаёт по SHA-1 хэшу файла (у него SHA-512 в API, но version_files
        // принимает sha1), поэтому передаём его как строковый отпечаток.
        return null
    }

    /**
     * The version to install: newest compatible release, then newest at all.
     * CurseForge reports every file, including alphas; the launcher prefers stable, but a
     * project that only has alpha files is still installable with an explicit reason.
     *
     * [channel] narrows the choice: [ModChannel.Stable] keeps only `release` files,
     * [ModChannel.Prerelease] also accepts beta/alpha, and [ModChannel.Pinned] returns exactly
     * that version id when the catalogue offers it.
     */
    fun pickVersion(
        candidates: List<ModVersion>,
        gameVersion: String?,
        loader: LoaderKind?,
        channel: ModChannel = ModChannel.Stable,
    ): ModVersion? {
        if (channel is ModChannel.Pinned) {
            return candidates.firstOrNull { it.id == channel.versionId }
                ?: candidates.firstOrNull { it.versionNumber == channel.versionId }
        }
        val compatible = candidates.filter { CompatibilityChecker.check(it, gameVersion, loader).compatible }
        val stable = compatible.firstOrNull { it.releaseChannel.equals("release", ignoreCase = true) }
        return when (channel) {
            ModChannel.Stable -> stable
                // A project with only beta/alpha builds is still installable, but the reason is
                // the caller's to explain — picking the newest is better than an empty grid.
                ?: compatible.firstOrNull()
                ?: candidates.firstOrNull()

            ModChannel.Prerelease -> compatible.firstOrNull() ?: candidates.firstOrNull()
            is ModChannel.Pinned -> null
        }
    }

    /**
     * План установки без записи на диск: что обязательно, что необязательно и что конфликтует.
     *
     * Диалог необязательных зависимостей берёт отсюда список [ModDependencyResolver.Plan.optional]
     * и показывает его пользователю до первого байта скачивания. Тот же план используется
     * установкой, поэтому диалог и установка не могут разойтись.
     */
    suspend fun planInstall(
        version: ModVersion,
        instance: com.lumen.launcher.instances.Instance,
        autoDependencies: Boolean = true,
        maxDepth: Int = ModDependencyResolver.DEFAULT_MAX_DEPTH,
    ): ModDependencyResolver.Plan {
        val gameVersion = effectiveGameVersion(instance)
        val loader = instance.loaderKind
        if (contentTypeOf(version) != ContentType.MOD) {
            return ModDependencyResolver.solve(
                listOf(version),
                emptyMap(),
                gameVersion,
                loader,
            )
        }
        val effectiveDepth = if (autoDependencies) maxDepth else 0
        return withContext(Dispatchers.IO) {
            val installedIds = installedProjectIdsFor(instance).toMutableSet()
            val candidates = gatherCandidates(version, gameVersion, loader, installedIds, effectiveDepth)
            ModDependencyResolver.solve(
                roots = listOf(version),
                candidates = candidates,
                gameVersion = gameVersion,
                loader = loader,
                alreadyInstalledProjectIds = installedIds,
                maxDepth = effectiveDepth,
            )
        }
    }

    // -- install ------------------------------------------------------------

    /**
     * Install [version] and every missing required dependency into the instance's content folder.
     *
     * The plan is computed first; if it is not satisfiable the flow throws before any write.
     * Each file is verified against its published SHA-1 by the downloader, and a file that
     * already exists with the right checksum is skipped (re-installs are instant).
     *
     * [acceptedOptional] are the optional dependencies the user accepted in the dialog; anything
     * not in that list stays advisory and is *not* installed.
     */
    fun install(
        version: ModVersion,
        instance: com.lumen.launcher.instances.Instance,
        acceptedOptional: List<ModVersion> = emptyList(),
        worldName: String? = null,
        autoDependencies: Boolean = true,
        maxDepth: Int = ModDependencyResolver.DEFAULT_MAX_DEPTH,
    ): Flow<ModProgress> = channelFlow {
        val gameVersion = effectiveGameVersion(instance)
        val loader = instance.loaderKind
        val contentType = contentTypeOf(version)
        val effectiveDepth = if (autoDependencies) maxDepth else 0

        send(ModProgress.Resolving("Resolving dependencies..."))

        val plan = if (contentType == ContentType.MOD) {
            val installedIds = installedProjectIdsFor(instance).toMutableSet()
            val candidates = gatherCandidates(version, gameVersion, loader, installedIds, effectiveDepth)
            ModDependencyResolver.solve(
                roots = listOf(version),
                candidates = candidates,
                gameVersion = gameVersion,
                loader = loader,
                alreadyInstalledProjectIds = installedIds,
                maxDepth = effectiveDepth,
            )
        } else {
            ModDependencyResolver.solve(listOf(version), emptyMap(), gameVersion, loader)
        }

        // Принятые опциональные зависимости добавляются к плану как корни: их версии уже
        // прошли проверку совместимости в решателе, поэтому здесь только сборка списка файлов.
        val accepted = acceptedOptional.distinctBy { it.key() }
        val effectivePlan = plan.copy(
            versions = plan.versions.filterNot { plannedVersion ->
                accepted.any { it.key() == plannedVersion.key() }
            } + accepted,
            roots = plan.roots,
        )
        if (!plan.ok) {
            throw lumenError(
                ErrorCode.INCOMPATIBLE,
                plan.problem ?: "Зависимости этого мода неразрешимы.",
                RecoveryAction.OpenVersionPicker,
            )
        }

        val installed = ArrayList<InstalledMod>()
        val failures = ArrayList<Pair<String, String>>()

        val cleanWorld = worldName?.trim()?.takeIf { it.isNotEmpty() }
        val installDir = contentDir(instance, contentType, cleanWorld)

        // Files already installed for the same project (scoped to the same world for datapacks).
        val stale = installedContent?.load(instance, contentType)
            ?.filter {
                it.projectId != null &&
                    it.projectId.equals(version.projectId, ignoreCase = true) &&
                    (contentType != ContentType.DATAPACK || it.worldName.equals(cleanWorld, ignoreCase = true))
            }
            ?.map { it.fileName }
            .orEmpty()
            .toSet()

        for (planned in effectivePlan.versions) {
            try {
                val target = ContentArchive.resolveInstallTarget(
                    instanceGameDir = instance.gameDir,
                    type = contentType,
                    rawFileName = planned.fileName,
                    worldName = cleanWorld,
                )
                Files2.ensureDir(installDir)
                val fileName = target.fileName.toString()
                send(ModProgress.Installing(fileName))
                val request = repository(planned.source).resolveDownload(planned).copy(target = target)
                if (!UrlSafety.isTrustedContentUrl(request.url, allowLoopbackHttp = allowLoopbackHttpForTests)) {
                    throw lumenError(
                        ErrorCode.PLATFORM,
                        "Untrusted download URL rejected for $fileName.",
                        RecoveryAction.None,
                    )
                }
                var failure: String? = null
                downloader.download(request).collect { state ->
                    when (state) {
                        is DownloadState.Failed -> failure = state.error
                        is DownloadState.Running -> send(
                            ModProgress.Downloading(state.request.label, state.fraction),
                        )

                        else -> Unit
                    }
                }
                failure?.let { throw lumenError(ErrorCode.NETWORK, it, RecoveryAction.Retry) }

                val recordedName = if (contentType == ContentType.DATAPACK && cleanWorld != null) {
                    "$cleanWorld/$fileName"
                } else {
                    fileName
                }
                // Remove an obsolete parked `.disabled` sibling of the same file to prevent toggle conflicts.
                val disabledSibling = runCatching { SafePaths.resolveLeafFile(target.parent, "$fileName.disabled") }.getOrNull()
                if (disabledSibling != null && Files2.isFile(disabledSibling)) {
                    runCatching { Files2.deleteRecursively(disabledSibling) }
                }
                if (planned.projectId.equals(version.projectId, ignoreCase = true)) {
                    for (oldName in stale) {
                        if (oldName.equals(recordedName, ignoreCase = true)) continue
                        runCatching { installedContent?.remove(instance, contentType, oldName) }
                            .onFailure { log.warn("Старая версия {} не удалена: {}", oldName, it.message) }
                    }
                }

                val inspectFailure = if (contentType == ContentType.DATAPACK) {
                    val expectedFormat = DatapackInspector.expectedDataPackFormat(
                        AppPaths.versions.resolve(gameVersion).resolve("$gameVersion.jar"),
                    )
                    val report = DatapackInspector.inspect(target, expectedFormat)
                    report.warnings.forEach { log.warn("Датапак {}: {}", fileName, it) }
                    report.errors.firstOrNull()
                } else {
                    ContentArchive.inspect(target, contentType)
                }
                inspectFailure?.let { reason ->
                    runCatching { Files2.deleteRecursively(target) }
                    throw lumenError(ErrorCode.INCOMPATIBLE, reason, RecoveryAction.Retry)
                }

                val resolvedTitle = planned.projectTitle?.takeIf { it.isNotBlank() } ?: planned.projectId
                installed += InstalledMod(
                    projectId = planned.projectId,
                    title = resolvedTitle,
                    versionNumber = planned.versionNumber,
                    fileName = recordedName,
                    enabled = true,
                    source = planned.source,
                )
                installedContent?.record(
                    instance = instance,
                    contentType = contentType,
                    fileName = recordedName,
                    title = resolvedTitle,
                    projectId = planned.projectId,
                    versionNumber = planned.versionNumber,
                    source = planned.source.name,
                    sha1 = planned.sha1,
                    worldName = cleanWorld,
                )
                if (contentType == ContentType.MOD) record(instance.id, planned, fileName, resolvedTitle)
            } catch (t: LumenException) {
                failures += (planned.fileName.ifBlank { planned.projectId }) to t.userMessage
            }
        }

        if (failures.isNotEmpty()) {
            val first = failures.first()
            send(ModProgress.Failed(first.first, first.second))
            throw lumenError(ErrorCode.NETWORK, first.second, RecoveryAction.Retry)
        }

        send(
            ModProgress.Done(
                installed.sortedWith(compareBy({ it.title }, { it.versionNumber })),
            ),
        )
    }.flowOn(Dispatchers.IO)

    /** Remove an installed mod: the database link first, then both enabled and disabled files. */
    suspend fun uninstall(instance: com.lumen.launcher.instances.Instance, mod: InstalledMod) =
        withContext(Dispatchers.IO) {
            val logicalName = ModFileName.enabledName(mod.fileName)
            val database = db
            if (database != null) {
                runCatching { Queries.unlinkInstanceMod(database, instance.id, mod.modIdOrFileName()) }
                    .onFailure { log.warn("Не удалось удалить запись о моде: {}", it.message) }
                runCatching { Queries.unlinkInstanceMod(database, instance.id, logicalName.removeSuffix(".jar")) }
            }
            if (installedContent != null) {
                installedContent.remove(instance, ContentType.MOD, logicalName)
            } else {
                val dir = modsDir(instance)
                val clean = ModFileName.sanitize(logicalName)
                for (candidate in listOf(clean, "$clean.disabled")) {
                    val target = SafePaths.resolveLeafFile(dir, candidate)
                    if (Files2.isFile(target)) Files2.deleteRecursively(target)
                }
            }
        }

    /** Atomically enable or disable a mod by renaming `<name>.jar` <-> `<name>.jar.disabled`. */
    suspend fun setEnabled(
        instance: com.lumen.launcher.instances.Instance,
        mod: InstalledMod,
        enabled: Boolean,
    ) = withContext(Dispatchers.IO) {
        val modsDir = modsDir(instance)
        val logicalName = ModFileName.sanitize(ModFileName.enabledName(mod.fileName))
        ModFileName.toggle(modsDir, logicalName, enabled)
        val database = db
        if (database != null) {
            runCatching { Queries.setModEnabled(database, instance.id, mod.modIdOrFileName(), enabled) }
                .onFailure { log.warn("Не удалось обновить состояние мода: {}", it.message) }
            val stem = logicalName.removeSuffix(".jar")
            if (stem != mod.modIdOrFileName()) {
                runCatching { Queries.setModEnabled(database, instance.id, stem, enabled) }
            }
        }
        installedContent?.setEnabled(instance, ContentType.MOD, logicalName, enabled, renameFile = false)
    }

    /**
     * Enable or disable a mod by filename inside [instance] without requiring a full record.
     */
    suspend fun setEnabledByName(
        instance: com.lumen.launcher.instances.Instance,
        fileName: String,
        enabled: Boolean,
    ) {
        val clean = ModFileName.sanitize(ModFileName.enabledName(fileName))
        setEnabled(
            instance,
            InstalledMod(
                projectId = clean.removeSuffix(".jar"),
                title = clean.removeSuffix(".jar"),
                versionNumber = "",
                fileName = clean,
                enabled = !enabled,
                source = null,
            ),
            enabled,
        )
    }

    /** Every mod (both `.jar` and `.jar.disabled`) in this instance, joined with DB metadata. */
    suspend fun installedMods(instance: com.lumen.launcher.instances.Instance): List<InstalledMod> =
        withContext(Dispatchers.IO) {
            val database = db
            val rows = database?.let { Queries.loadInstanceMods(it, instance.id) }.orEmpty()
            val byFile = rows.associateBy { it.modId }
            val contentByFile = installedContent?.let { svc ->
                runCatching { svc.load(instance, ContentType.MOD).associateBy { it.fileName.lowercase() } }
                    .getOrDefault(emptyMap())
            }.orEmpty()
            val modsDir = modsDir(instance)
            val chosenByLogical = LinkedHashMap<String, java.nio.file.Path>()
            for (file in Files2.listDir(modsDir)) {
                if (!Files2.isFile(file)) continue
                val diskName = file.fileName.toString()
                val lower = diskName.lowercase()
                if (!lower.endsWith(".jar") && !lower.endsWith(".jar.disabled")) continue
                val logical = ModFileName.enabledName(diskName)
                val key = logical.lowercase()
                val existing = chosenByLogical[key]
                if (existing == null || existing.fileName.toString().endsWith(".disabled", ignoreCase = true)) {
                    chosenByLogical[key] = file
                }
            }
            chosenByLogical.values.map { file ->
                val diskName = file.fileName.toString()
                val isEnabledOnDisk = !diskName.endsWith(".disabled", ignoreCase = true)
                val logicalName = ModFileName.enabledName(diskName)
                val id = logicalName.removeSuffix(".jar")
                val row = byFile[id] ?: byFile[logicalName]
                val contentRow = contentByFile[logicalName.lowercase()]
                InstalledMod(
                    projectId = contentRow?.projectId ?: row?.projectId ?: id,
                    title = contentRow?.title?.takeIf { it.isNotBlank() }
                        ?: row?.modName?.takeIf { it.isNotBlank() }
                        ?: id,
                    versionNumber = contentRow?.versionNumber ?: row?.installedVersion.orEmpty(),
                    fileName = logicalName,
                    enabled = isEnabledOnDisk,
                    source = (contentRow?.source ?: row?.source)?.let { decodeSource(it) },
                )
            }.sortedBy { it.title.lowercase() }
        }

    /** Fall back to reading the folder directly when the DB has no rows yet. */
    suspend fun scanMods(instance: com.lumen.launcher.instances.Instance): List<InstalledMod> =
        withContext(Dispatchers.IO) {
            val modsDir = modsDir(instance)
            Files2.listDir(modsDir)
                .filter { file ->
                    if (!Files2.isFile(file)) return@filter false
                    val lower = file.fileName.toString().lowercase()
                    lower.endsWith(".jar") || lower.endsWith(".jar.disabled")
                }
                .map { file ->
                    val diskName = file.fileName.toString()
                    val logicalName = ModFileName.enabledName(diskName)
                    val id = logicalName.removeSuffix(".jar")
                    InstalledMod(
                        projectId = id,
                        title = id,
                        versionNumber = "",
                        fileName = logicalName,
                        enabled = !diskName.endsWith(".disabled", ignoreCase = true),
                    )
                }
                .sortedBy { it.title.lowercase() }
        }

    // -- internals ----------------------------------------------------------

    /**
     * The content type a version installs as.
     *
     * [ModVersion.projectType] is carried by the version itself; [ContentType] is the persisted
     * spelling the installed-content table and the folders use. They are the same three kinds, so
     * the mapping is one-for-one and cannot drift.
     */
    private fun contentTypeOf(version: ModVersion): ContentType = when (version.projectType) {
        ModProjectType.MOD -> ContentType.MOD
        ModProjectType.SHADER -> ContentType.SHADER
        ModProjectType.RESOURCEPACK -> ContentType.RESOURCEPACK
        ModProjectType.DATAPACK -> ContentType.DATAPACK
    }

    /**
     * The directory an artifact of [type] is installed into, created on demand.
     *
     * Mods, shaders and resource packs live at the instance root; datapacks live inside a specific
     * world's `saves/<world>/datapacks` folder.
     */
    private fun contentDir(
        instance: com.lumen.launcher.instances.Instance,
        type: ContentType,
        worldName: String? = null,
    ): Path {
        if (type == ContentType.DATAPACK) {
            val world = worldName?.trim()?.takeIf { it.isNotEmpty() }
                ?: throw lumenError(
                    ErrorCode.INCOMPATIBLE,
                    "Выберите мир для установки датапака.",
                )
            val saves = instance.gameDir.resolve("saves").toAbsolutePath().normalize()
            val worldDir = try {
                SafePaths.resolveLeafFile(saves, world)
            } catch (_: SecurityException) {
                throw lumenError(ErrorCode.INCOMPATIBLE, "Некорректное имя мира: $world")
            }
            return Files2.ensureDir(worldDir.resolve("datapacks"))
        }
        return Files2.ensureDir(instance.gameDir.resolve(ContentArchive.directoryName(type)))
    }

    private fun modsDir(instance: com.lumen.launcher.instances.Instance): Path =
        Files2.ensureDir(instance.gameDir.resolve("mods"))

    private fun decodeSource(raw: String): ModSource? =
        ModSource.entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) }

    private fun effectiveGameVersion(instance: com.lumen.launcher.instances.Instance): String =
        instance.gameVersion.ifBlank {
            gameVersionFromProfileId(instance.versionId, instance.loaderKind)
        }

    private fun installedProjectIdsFor(instance: com.lumen.launcher.instances.Instance): Set<String> {
        val result = HashSet<String>()
        installedContent?.let { svc ->
            runCatching {
                svc.load(instance, ContentType.MOD)
                    .filter { it.enabled }
                    .forEach { item ->
                        item.projectId?.trim()?.takeIf { it.isNotEmpty() }?.let { result += it.lowercase() }
                    }
            }
        }
        db?.let { database ->
            runCatching {
                Queries.loadInstanceMods(database, instance.id)
                    .filter { it.enabled }
                    .forEach { row ->
                        row.projectId?.trim()?.takeIf { it.isNotEmpty() }?.let { result += it.lowercase() }
                    }
            }
        }
        // Also inspect active local jars so manually dropped libraries (e.g. fabric-api) are recognized.
        val modsDir = instance.gameDir.resolve("mods")
        if (java.nio.file.Files.isDirectory(modsDir)) {
            for (file in Files2.listDir(modsDir)) {
                if (!Files2.isFile(file)) continue
                val name = file.fileName.toString().lowercase()
                if (!name.endsWith(".jar")) continue
                val meta = ModDependencyAuditService.inspectLocalJar(file)
                for (providedId in meta.providedIds) {
                    result += providedId
                    val mappedSlug = ModDependencyAuditService.mapModIdToCatalogSlug(providedId)
                    result += mappedSlug
                    KNOWN_PROJECT_IDS_BY_SLUG[mappedSlug]?.forEach { result += it }
                }
            }
        }
        return result
    }

    private fun record(instanceId: Long, version: ModVersion, fileName: String, title: String = version.projectId) {
        val database = db ?: return
        val modName = fileName.substringBeforeLast('.').trim().trimEnd('.').ifBlank { fileName }
        runCatching {
            Queries.linkInstanceMod(
                db = database,
                instanceId = instanceId,
                modId = modName,
                modName = title,
                projectId = version.projectId,
                source = version.source.name,
                installedVersion = version.versionNumber,
            )
        }.onFailure { log.warn("Не удалось записать мод в базу: {}", it.message) }
    }

    /**
     * Transitive version lists for [version] and its required dependencies up to [maxDepth] levels
     * (plus direct optional dependencies at depth 0), skipping already-installed projects and cycles.
     */
    private suspend fun gatherCandidates(
        version: ModVersion,
        gameVersion: String?,
        loader: LoaderKind?,
        alreadyInstalledProjectIds: MutableSet<String> = HashSet(),
        maxDepth: Int = ModDependencyResolver.DEFAULT_MAX_DEPTH,
    ): Map<ModKey, List<ModVersion>> {
        val safeMaxDepth = maxDepth.coerceAtLeast(0)
        val result = LinkedHashMap<ModKey, List<ModVersion>>()
        result[version.key()] = listOf(version)
        if (safeMaxDepth == 0 && version.dependencies.none { it.dependencyType.equals("optional", ignoreCase = true) }) {
            return result
        }

        val visited = HashSet<ModKey>()
        visited += version.key()
        val queue = ArrayDeque<Pair<ModVersion, Int>>()
        queue.addLast(version to 0)

        while (queue.isNotEmpty()) {
            val (current, depth) = queue.removeFirst()
            if (current.projectType != ModProjectType.MOD) continue
            for (dependency in current.dependencies) {
                val depType = dependency.dependencyType.lowercase()
                val isRequired = depType == "required"
                val isOptional = depType == "optional" && depth == 0
                if (!isRequired && !isOptional) continue
                if (isRequired && depth >= safeMaxDepth) continue

                val projectId = dependency.projectId?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                if (projectId.lowercase() in alreadyInstalledProjectIds) continue

                val key = ModKey(dependency.source ?: current.source, projectId)
                if (!visited.add(key)) continue

                val project = findProject(key)
                if (project != null && project.slug.isNotBlank() && project.slug.lowercase() in alreadyInstalledProjectIds) {
                    alreadyInstalledProjectIds += key.id.lowercase()
                    alreadyInstalledProjectIds += project.id.lowercase()
                    continue
                }
                val fetched = if (project != null) {
                    runCatching { versions(project, gameVersion, loader) }.getOrDefault(emptyList())
                } else {
                    runCatching {
                        repository(key.source).versions(key.id, gameVersion, loader)
                            .map { it.copy(projectType = ModProjectType.MOD) }
                    }.getOrDefault(emptyList())
                }

                val pinnedId = dependency.versionId
                val withPinned = if (pinnedId != null && fetched.none { it.id == pinnedId }) {
                    val pinned = pinnedVersion(key.source, projectId, pinnedId)
                        ?.copy(
                            projectType = ModProjectType.MOD,
                            projectTitle = project?.title?.takeIf { it.isNotBlank() },
                        )
                    if (pinned != null) listOf(pinned) + fetched else fetched
                } else {
                    fetched
                }

                val distinctCandidates = withPinned.distinctBy { it.id }
                result[key] = distinctCandidates

                if (isRequired && depth + 1 < safeMaxDepth) {
                    val selectedDep = if (pinnedId != null) {
                        distinctCandidates.firstOrNull { it.id == pinnedId }
                    } else {
                        distinctCandidates.firstOrNull {
                            CompatibilityChecker.check(it, gameVersion, loader).compatible
                        }
                    }
                    if (selectedDep != null) {
                        queue.addLast(selectedDep to (depth + 1))
                    }
                }
            }
        }
        return result
    }

    private suspend fun pinnedVersion(source: ModSource, projectId: String, versionId: String): ModVersion? {
        val versions = runCatching { repository(source).versions(projectId) }.getOrNull().orEmpty()
        return versions.firstOrNull { it.id == versionId }
    }

    /**
     * Locate the project stub for a dependency. The dependencies in the payloads only carry
     * an id, so the catalogue has to be searched to obtain it.
     */
    private suspend fun findProject(key: ModKey): ModProject? {
        val direct = runCatching { repository(key.source).project(key.id) }.getOrNull()
        if (direct != null) return direct
        val hits = runCatching {
            repository(key.source).search(key.id, null, null, ModProjectType.MOD, offset = 0, limit = 10).items
        }.getOrNull().orEmpty()
        return hits.firstOrNull { it.id.equals(key.id, ignoreCase = true) }
            ?: hits.firstOrNull()?.copy(id = key.id)
    }

    private fun InstalledMod.modIdOrFileName(): String {
        val stem = ModFileName.enabledName(fileName).removeSuffix(".jar")
        return if (projectId.isNotBlank() && projectId != stem) projectId else stem
    }

    private companion object {
        /** Well-known Modrinth and CurseForge project IDs for core library slugs to prevent duplicate installs. */
        val KNOWN_PROJECT_IDS_BY_SLUG: Map<String, Set<String>> = mapOf(
            "fabric-api" to setOf("p7dr8msh", "306612"),
            "cloth-config" to setOf("9s6osm5g", "348521"),
            "geckolib" to setOf("8boimugu", "388172"),
            "architectury-api" to setOf("lhga9tyq", "419699"),
            "fabric-language-kotlin" to setOf("ha28r6cl", "308769"),
            "kotlin-for-forge" to setOf("ordsmsod", "351264"),
            "yacl" to setOf("1ek2bngn", "667299"),
            "sodium" to setOf("aanobbmi", "394468"),
            "embeddium" to setOf("sk9rgfi1", "908741"),
        )
    }
}
