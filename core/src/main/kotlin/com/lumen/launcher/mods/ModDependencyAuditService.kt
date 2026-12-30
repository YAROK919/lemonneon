package com.lumen.launcher.mods

import com.lumen.launcher.content.ContentType
import com.lumen.launcher.content.InstalledContentService
import com.lumen.launcher.instances.Instance
import com.lumen.launcher.loaders.gameVersionFromProfileId
import com.lumen.launcher.util.Files2
import com.lumen.launcher.util.Hashes
import com.lumen.launcher.util.Log
import com.lumen.launcher.util.SafePaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipFile

/** One missing required library detected across an instance's installed mods. */
data class MissingModDependency(
    val key: ModKey,
    val title: String,
    val slug: String,
    val resolvedVersion: ModVersion?,
    val requiredByFiles: Set<String>,
    val requiredByTitles: List<String>,
    /** Present when the library jar already sits in `mods/` as `<name>.jar.disabled`. */
    val disabledLocalFile: String? = null,
) {
    val canAutoFix: Boolean get() = resolvedVersion != null || disabledLocalFile != null
}

/** Result of auditing an instance's installed mods for missing required libraries. */
data class DependencyAuditReport(
    val checkedModsCount: Int,
    val missing: List<MissingModDependency>,
    /** Map of lowercase logical mod filename (`foo.jar`) to missing dependency display titles. */
    val missingByFile: Map<String, List<String>>,
) {
    val allSatisfied: Boolean get() = missing.isEmpty()
    val fixableCount: Int get() = missing.count { it.canAutoFix }
}

/** Metadata parsed directly from a local mod archive (`fabric.mod.json`, `quilt.mod.json`, `mods.toml`). */
internal data class LocalJarModMetadata(
    val providedIds: Set<String>,
    val requiredModIds: Set<String>,
)

/**
 * Audits installed mods in an instance for missing required libraries (`Fabric API`, `GeckoLib`,
 * `Cloth Config`, etc.) using Modrinth hash lookup, CurseForge fingerprint lookup, and local JAR
 * manifest inspection, and installs all missing dependencies in one batch.
 */
class ModDependencyAuditService(
    private val modrinth: ModrinthRepository,
    private val curseForge: CurseForgeRepository,
    private val modService: ModService,
    private val installedContent: InstalledContentService,
) {
    private val log = Log.get("ModDependencyAuditService")

    /** Scan enabled mods in [instance] and resolve any missing required libraries up to [maxDepth] levels. */
    suspend fun audit(
        instance: Instance,
        maxDepth: Int = ModDependencyResolver.DEFAULT_MAX_DEPTH,
    ): DependencyAuditReport = withContext(Dispatchers.IO) {
        val loader = instance.loaderKind
        val gameVersion = instance.gameVersion.ifBlank {
            gameVersionFromProfileId(instance.versionId, loader)
        }
        val modsDir = instance.gameDir.resolve("mods")
        if (!Files.isDirectory(modsDir)) {
            return@withContext DependencyAuditReport(0, emptyList(), emptyMap())
        }

        val recordedByFile = runCatching {
            installedContent.load(instance, ContentType.MOD).associateBy { it.fileName.lowercase() }
        }.getOrDefault(emptyMap())

        data class LocalEntry(
            val diskName: String,
            val logicalName: String,
            val enabled: Boolean,
            val path: Path,
            val title: String,
            val recordedProjectId: String?,
            val recordedSource: ModSource?,
            val metadata: LocalJarModMetadata,
        )

        val allEntries = Files2.listDir(modsDir)
            .filter { Files.isRegularFile(it) }
            .mapNotNull { file ->
                val diskName = file.fileName.toString()
                if (!SafePaths.isSafeRelativePath(diskName) || '/' in diskName || '\\' in diskName) {
                    return@mapNotNull null
                }
                val lower = diskName.lowercase()
                if (!lower.endsWith(".jar") && !lower.endsWith(".jar.disabled")) {
                    return@mapNotNull null
                }
                val enabled = !lower.endsWith(".disabled")
                val logicalName = ModFileName.enabledName(diskName)
                val row = recordedByFile[logicalName.lowercase()]
                val src = row?.source?.let { raw ->
                    ModSource.entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) }
                }
                val meta = inspectLocalJar(file)
                LocalEntry(
                    diskName = diskName,
                    logicalName = logicalName,
                    enabled = enabled,
                    path = file,
                    title = row?.title?.takeIf { it.isNotBlank() } ?: logicalName.removeSuffix(".jar"),
                    recordedProjectId = row?.projectId?.takeIf { it.isNotBlank() },
                    recordedSource = src,
                    metadata = meta,
                )
            }

        val enabledEntries = allEntries.filter { it.enabled }
        if (enabledEntries.isEmpty()) {
            return@withContext DependencyAuditReport(0, emptyList(), emptyMap())
        }

        val disabledEntries = allEntries.filter { !it.enabled }

        // Map all local jars (both enabled and disabled) by SHA-512 against Modrinth so we know
        // exact project IDs and declared required dependencies even for manually dropped files.
        val sha512ByDisk = allEntries.mapNotNull { entry ->
            Hashes.sha512OrNull(entry.path)?.lowercase()?.let { entry.diskName to it }
        }.toMap()
        val modrinthVersionsByHash = runCatching {
            modrinth.currentVersionsByHash(sha512ByDisk.values.toList(), "sha512")
        }.onFailure { log.debug("Modrinth hash lookup during dependency audit failed: {}", it.message) }
            .getOrDefault(emptyMap())

        val versionByDisk = HashMap<String, ModVersion>()
        for (entry in allEntries) {
            val hash = sha512ByDisk[entry.diskName]
            val matched = hash?.let { modrinthVersionsByHash[it] }
            if (matched != null) {
                versionByDisk[entry.diskName] = matched
            }
        }

        // CurseForge fallback for unmatched jars when an API key is configured.
        val unmatchedEnabled = allEntries.filter { it.diskName !in versionByDisk }
        if (unmatchedEnabled.isNotEmpty() && curseForge.isConfigured) {
            val fpByDisk = unmatchedEnabled.associate { it.diskName to CurseForgeFingerprint.ofFile(it.path) }
            val cfMatches = runCatching {
                curseForge.matchFingerprints(fpByDisk.values.toList())
            }.getOrDefault(emptyMap())

            for (entry in unmatchedEnabled) {
                val match = fpByDisk[entry.diskName]?.let { cfMatches[it] }
                val cfProjectId = match?.projectId
                    ?: entry.recordedProjectId?.takeIf { entry.recordedSource == ModSource.CURSEFORGE }
                    ?: continue
                val versions = runCatching { curseForge.versions(cfProjectId, gameVersion, loader) }
                    .getOrDefault(emptyList())
                val exact = match?.fileId?.let { fid -> versions.firstOrNull { it.id == fid } }
                    ?: versions.firstOrNull { CompatibilityChecker.check(it, gameVersion, loader).compatible }
                if (exact != null) {
                    versionByDisk[entry.diskName] = exact
                }
            }
        }

        // Build the set of already-installed & enabled project IDs, slugs, and local mod IDs.
        val enabledProjectKeys = HashSet<ModKey>()
        val enabledProjectIdsLower = HashSet<String>()
        val enabledProvidedModIds = HashSet<String>()

        for (entry in enabledEntries) {
            entry.recordedProjectId?.let { id ->
                enabledProjectIdsLower += id.lowercase()
                val src = entry.recordedSource ?: ModSource.MODRINTH
                enabledProjectKeys += ModKey(src, id)
            }
            versionByDisk[entry.diskName]?.let { ver ->
                enabledProjectKeys += ver.key()
                enabledProjectIdsLower += ver.projectId.lowercase()
            }
            enabledProvidedModIds += entry.metadata.providedIds
        }

        // Map disabled jars by projectId / provided modId so we can detect disabled required libs.
        val disabledByProjectIdLower = HashMap<String, String>()
        val disabledByModIdLower = HashMap<String, String>()
        for (entry in disabledEntries) {
            entry.recordedProjectId?.let { disabledByProjectIdLower[it.lowercase()] = entry.logicalName }
            versionByDisk[entry.diskName]?.let { disabledByProjectIdLower[it.projectId.lowercase()] = entry.logicalName }
            for (modId in entry.metadata.providedIds) {
                disabledByModIdLower[modId.lowercase()] = entry.logicalName
            }
        }

        // Also fetch Modrinth project metadata for matched enabled versions so we know their slugs too.
        val matchedModrinthIds = enabledEntries.mapNotNull { entry ->
            versionByDisk[entry.diskName]?.takeIf { it.source == ModSource.MODRINTH }?.projectId
                ?: entry.recordedProjectId?.takeIf { (entry.recordedSource ?: ModSource.MODRINTH) == ModSource.MODRINTH }
        }.distinct()
        if (matchedModrinthIds.isNotEmpty()) {
            val knownProjects = runCatching { modrinth.projectsByIds(matchedModrinthIds) }.getOrDefault(emptyMap())
            for (proj in knownProjects.values) {
                enabledProjectIdsLower += proj.id.lowercase()
                if (proj.slug.isNotBlank()) {
                    enabledProjectIdsLower += proj.slug.lowercase()
                    canonicalModIdsForSlug(proj.slug).forEach { enabledProvidedModIds += it }
                }
            }
        }

        data class RequirementSeed(
            val key: ModKey,
            val requiredByFile: String,
            val requiredByTitle: String,
            val hintModId: String? = null,
        )

        val seeds = ArrayList<RequirementSeed>()
        for (entry in enabledEntries) {
            val matchedVersion = versionByDisk[entry.diskName]
            if (matchedVersion != null) {
                for (dep in matchedVersion.dependencies) {
                    if (!dep.dependencyType.equals("required", ignoreCase = true)) continue
                    val depId = dep.projectId?.takeIf { it.isNotBlank() } ?: continue
                    val src = dep.source ?: matchedVersion.source
                    seeds += RequirementSeed(
                        key = ModKey(src, depId),
                        requiredByFile = entry.logicalName,
                        requiredByTitle = entry.title,
                    )
                }
            }
            // Local manifest dependencies catch missing libraries even for orphan jars.
            for (reqModId in entry.metadata.requiredModIds) {
                if (isSatisfiedByLocalModIds(reqModId, enabledProvidedModIds, enabledProjectIdsLower)) continue
                val slug = mapModIdToCatalogSlug(reqModId)
                seeds += RequirementSeed(
                    key = ModKey(ModSource.MODRINTH, slug),
                    requiredByFile = entry.logicalName,
                    requiredByTitle = entry.title,
                    hintModId = reqModId,
                )
            }
        }

        if (seeds.isEmpty()) {
            return@withContext DependencyAuditReport(enabledEntries.size, emptyList(), emptyMap())
        }

        // BFS up to maxDepth levels with cycle protection to resolve missing required projects.
        data class QueueNode(
            val key: ModKey,
            val depth: Int,
            val rootFile: String,
            val rootTitle: String,
            val hintModId: String?,
        )

        val projectCache = HashMap<ModKey, ModProject?>()
        val versionCache = HashMap<ModKey, ModVersion?>()
        val missingMap = LinkedHashMap<String, MissingModDependency>()
        val visitedPerCanonical = HashSet<String>()
        val queue = ArrayDeque<QueueNode>()

        for (seed in seeds) {
            if (maxDepth >= 1) {
                queue.addLast(QueueNode(seed.key, 1, seed.requiredByFile, seed.requiredByTitle, seed.hintModId))
            }
        }

        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            if (node.depth > maxDepth) continue

            val project = projectCache.getOrPut(node.key) {
                runCatching { modService.project(node.key.source, node.key.id) }.getOrNull()
            }
            val canonicalId = (project?.id ?: node.key.id).lowercase()
            val canonicalKey = ModKey(project?.source ?: node.key.source, project?.id ?: node.key.id)
            val canonicalToken = "${canonicalKey.source.name}:$canonicalId"

            val slugLower = project?.slug?.lowercase().orEmpty()
            val alreadyPresent = canonicalKey in enabledProjectKeys ||
                canonicalId in enabledProjectIdsLower ||
                (slugLower.isNotEmpty() && slugLower in enabledProjectIdsLower) ||
                (slugLower.isNotEmpty() && canonicalModIdsForSlug(slugLower).any { it in enabledProvidedModIds }) ||
                (node.hintModId != null && isSatisfiedByLocalModIds(node.hintModId, enabledProvidedModIds, enabledProjectIdsLower))

            if (alreadyPresent) continue

            // If this came only from an unknown local manifest modId and does not exist on Modrinth,
            // skip unless it is a well-known library slug so bundled sub-module IDs do not cause false alarms.
            if (project == null && node.hintModId != null &&
                node.hintModId.lowercase() !in KNOWN_MOD_ID_TO_SLUG &&
                !FABRIC_API_SUBMODULE_REGEX.matches(node.hintModId.lowercase())
            ) {
                continue
            }

            val bestVersion = versionCache.getOrPut(canonicalKey) {
                if (project != null) {
                    val candidates = runCatching { modService.versions(project, gameVersion, loader) }
                        .getOrDefault(emptyList())
                    val compatible = candidates.filter {
                        it.downloadUrl.isNotBlank() &&
                            CompatibilityChecker.check(it, gameVersion, loader).compatible
                    }
                    modService.pickVersion(compatible, gameVersion, loader)
                        ?.copy(projectType = ModProjectType.MOD, projectTitle = project.title)
                } else {
                    null
                }
            }

            val disabledFile = disabledByProjectIdLower[canonicalId]
                ?: (slugLower.takeIf { it.isNotEmpty() }?.let { disabledByProjectIdLower[it] })
                ?: node.hintModId?.lowercase()?.let { disabledByModIdLower[it] }
                ?: canonicalModIdsForSlug(slugLower).firstNotNullOfOrNull { disabledByModIdLower[it] }

            val title = project?.title?.takeIf { it.isNotBlank() }
                ?: WELL_KNOWN_TITLES[slugLower.ifEmpty { canonicalId }]
                ?: node.key.id

            val existing = missingMap[canonicalToken]
            if (existing == null) {
                missingMap[canonicalToken] = MissingModDependency(
                    key = canonicalKey,
                    title = title,
                    slug = project?.slug?.ifBlank { canonicalId } ?: canonicalId,
                    resolvedVersion = bestVersion,
                    requiredByFiles = linkedSetOf(node.rootFile),
                    requiredByTitles = listOf(node.rootTitle),
                    disabledLocalFile = disabledFile,
                )
            } else {
                missingMap[canonicalToken] = existing.copy(
                    requiredByFiles = existing.requiredByFiles + node.rootFile,
                    requiredByTitles = (existing.requiredByTitles + node.rootTitle).distinct(),
                )
            }

            // Traverse transitive required dependencies up to maxDepth, preventing cycles.
            if (node.depth < maxDepth && bestVersion != null && visitedPerCanonical.add("$canonicalToken@${node.rootFile.lowercase()}")) {
                for (childDep in bestVersion.dependencies) {
                    if (!childDep.dependencyType.equals("required", ignoreCase = true)) continue
                    val childId = childDep.projectId?.takeIf { it.isNotBlank() } ?: continue
                    val childKey = ModKey(childDep.source ?: bestVersion.source, childId)
                    queue.addLast(QueueNode(childKey, node.depth + 1, node.rootFile, node.rootTitle, null))
                }
            }
        }

        val missingList = missingMap.values.sortedBy { it.title.lowercase() }
        val missingByFile = LinkedHashMap<String, MutableList<String>>()
        for (item in missingList) {
            for (reqFile in item.requiredByFiles) {
                missingByFile.getOrPut(reqFile.lowercase()) { ArrayList() }.add(item.title)
            }
        }

        DependencyAuditReport(
            checkedModsCount = enabledEntries.size,
            missing = missingList,
            missingByFile = missingByFile.mapValues { (_, list) -> list.distinct() },
        )
    }

    /** Re-enable disabled required libraries and download/install all resolved missing libraries. */
    fun installMissing(
        instance: Instance,
        report: DependencyAuditReport,
    ): Flow<ModProgress> = channelFlow {
        val actionable = report.missing.filter { it.canAutoFix }
        if (actionable.isEmpty()) {
            send(ModProgress.Done(emptyList()))
            return@channelFlow
        }

        val installed = ArrayList<InstalledMod>()
        val installedIdsLower = HashSet<String>()
        for (dep in actionable) {
            if (dep.key.id.lowercase() in installedIdsLower || dep.slug.lowercase() in installedIdsLower) {
                continue
            }
            val disabledLocal = dep.disabledLocalFile
            if (disabledLocal != null) {
                send(ModProgress.Installing(disabledLocal))
                modService.setEnabledByName(instance, disabledLocal, enabled = true)
                installedIdsLower += dep.key.id.lowercase()
                installedIdsLower += dep.slug.lowercase()
                installed += InstalledMod(
                    projectId = dep.key.id,
                    title = dep.title,
                    versionNumber = "",
                    fileName = disabledLocal,
                    enabled = true,
                    source = dep.key.source,
                )
                continue
            }
            val targetVersion = dep.resolvedVersion ?: continue
            modService.install(targetVersion, instance).collect { event ->
                when (event) {
                    is ModProgress.Done -> {
                        installed.addAll(event.installed)
                        event.installed.forEach { installedIdsLower += it.projectId.lowercase() }
                    }
                    else -> send(event)
                }
            }
        }
        send(ModProgress.Done(installed.distinctBy { it.fileName.lowercase() }))
    }.flowOn(Dispatchers.IO)

    companion object {
        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        private val BUILTIN_RUNTIME_IDS = setOf(
            "minecraft",
            "java",
            "fabricloader",
            "fabric-loader",
            "quilt_loader",
            "quilt-loader",
            "forge",
            "neoforge",
            "fml",
            "javafml",
            "lowcodefml",
            "kotlinforforge_loader",
            "mixinextras",
        )

        internal val KNOWN_MOD_ID_TO_SLUG = mapOf(
            "fabric" to "fabric-api",
            "fabric-api" to "fabric-api",
            "fabric-api-base" to "fabric-api",
            "quilted_fabric_api" to "qsl",
            "qsl" to "qsl",
            "cloth-config" to "cloth-config",
            "cloth-config2" to "cloth-config",
            "cloth_config" to "cloth-config",
            "geckolib" to "geckolib",
            "geckolib3" to "geckolib",
            "geckolib4" to "geckolib",
            "architectury" to "architectury-api",
            "fabric-language-kotlin" to "fabric-language-kotlin",
            "kotlinforforge" to "kotlin-for-forge",
            "yet_another_config_lib_v3" to "yacl",
            "yacl" to "yacl",
            "forgeconfigapiport" to "forge-config-api-port",
            "curios" to "curios",
            "trinkets" to "trinkets",
            "balm" to "balm",
            "balm-fabric" to "balm",
            "puzzleslib" to "puzzles-lib",
            "collective" to "collective",
            "cristellib" to "cristel-lib",
            "azurelib" to "azurelib",
            "moonlight" to "moonlight",
            "selene" to "moonlight",
            "bookshelf" to "bookshelf",
            "citadel" to "citadel",
            "placebo" to "placebo",
            "patchouli" to "patchouli",
            "owo" to "owo-lib",
            "modmenu" to "modmenu",
            "indium" to "indium",
            "sodium" to "sodium",
            "embeddium" to "embeddium",
            "rubidium" to "embeddium",
        )

        private val WELL_KNOWN_TITLES = mapOf(
            "fabric-api" to "Fabric API",
            "cloth-config" to "Cloth Config API",
            "geckolib" to "GeckoLib",
            "architectury-api" to "Architectury API",
            "fabric-language-kotlin" to "Fabric Language Kotlin",
            "kotlin-for-forge" to "Kotlin for Forge",
            "yacl" to "YetAnotherConfigLib (YACL)",
            "forge-config-api-port" to "Forge Config API Port",
            "curios" to "Curios API",
            "trinkets" to "Trinkets",
            "balm" to "Balm",
            "puzzles-lib" to "Puzzles Lib",
            "owo-lib" to "oωo (owo-lib)",
            "modmenu" to "Mod Menu",
        )

        private val FABRIC_API_SUBMODULE_REGEX = Regex("""^fabric-[a-z0-9-]+-v\d+$""")

        internal fun mapModIdToCatalogSlug(modId: String): String {
            val lower = modId.trim().lowercase()
            if (FABRIC_API_SUBMODULE_REGEX.matches(lower) || lower.startsWith("fabric-api-")) {
                return "fabric-api"
            }
            if (lower.startsWith("fabric-") && lower != "fabric-language-kotlin") {
                return KNOWN_MOD_ID_TO_SLUG[lower] ?: lower
            }
            return KNOWN_MOD_ID_TO_SLUG[lower] ?: lower
        }

        internal fun canonicalModIdsForSlug(slug: String): Set<String> {
            val lower = slug.trim().lowercase()
            if (lower.isEmpty()) return emptySet()
            val matching = KNOWN_MOD_ID_TO_SLUG.filterValues { it == lower }.keys
            return matching + lower
        }

        internal fun isSatisfiedByLocalModIds(
            requiredModId: String,
            providedIds: Set<String>,
            installedSlugsOrIds: Set<String>,
        ): Boolean {
            val lower = requiredModId.trim().lowercase()
            if (lower in BUILTIN_RUNTIME_IDS) return true
            if (lower in providedIds || lower in installedSlugsOrIds) return true
            // Fabric API sub-modules such as fabric-lifecycle-events-v1 are satisfied by fabric-api.
            if (lower.startsWith("fabric-") && lower != "fabric-language-kotlin" &&
                ("fabric-api" in providedIds || "fabric" in providedIds || "fabric-api" in installedSlugsOrIds)
            ) {
                return true
            }
            val mappedSlug = KNOWN_MOD_ID_TO_SLUG[lower]
            if (mappedSlug != null) {
                if (mappedSlug in installedSlugsOrIds || mappedSlug in providedIds) return true
                if (canonicalModIdsForSlug(mappedSlug).any { it in providedIds }) return true
            }
            return false
        }

        /** Inspect `fabric.mod.json`, `quilt.mod.json`, `META-INF/mods.toml`, or `META-INF/neoforge.mods.toml` inside a local jar. */
        internal fun inspectLocalJar(jarFile: Path): LocalJarModMetadata = runCatching {
            val provided = LinkedHashSet<String>()
            val required = LinkedHashSet<String>()
            ZipFile(jarFile.toFile()).use { zip ->
                zip.getEntry("fabric.mod.json")?.let { entry ->
                    if (entry.size in 1..262_144) {
                        val text = zip.getInputStream(entry).use { String(it.readBytes(), StandardCharsets.UTF_8) }
                        parseFabricModJson(text, provided, required)
                    }
                }
                zip.getEntry("quilt.mod.json")?.let { entry ->
                    if (entry.size in 1..262_144) {
                        val text = zip.getInputStream(entry).use { String(it.readBytes(), StandardCharsets.UTF_8) }
                        parseQuiltModJson(text, provided, required)
                    }
                }
                for (tomlPath in listOf("META-INF/neoforge.mods.toml", "META-INF/mods.toml")) {
                    val entry = zip.getEntry(tomlPath) ?: continue
                    if (entry.size in 1..262_144) {
                        val text = zip.getInputStream(entry).use { String(it.readBytes(), StandardCharsets.UTF_8) }
                        parseModsToml(text, provided, required)
                    }
                }
            }
            LocalJarModMetadata(
                providedIds = provided,
                requiredModIds = required.filterNot { it in provided || it in BUILTIN_RUNTIME_IDS }.toSet(),
            )
        }.getOrDefault(LocalJarModMetadata(emptySet(), emptySet()))

        internal fun parseFabricModJson(
            rawJson: String,
            provided: MutableSet<String>,
            required: MutableSet<String>,
        ) {
            val root = runCatching { json.parseToJsonElement(rawJson) as? JsonObject }.getOrNull() ?: return
            root["id"]?.jsonPrimitive?.content?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }?.let {
                provided += it
            }
            (root["provides"] as? JsonArray)?.forEach { elem ->
                runCatching { elem.jsonPrimitive.content.trim().lowercase() }.getOrNull()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { provided += it }
            }
            // Nested Jar-in-Jar entries (e.g. fabric-api bundles dozens of fabric-* modules).
            (root["jars"] as? JsonArray)?.forEach { elem ->
                val file = (elem as? JsonObject)?.get("file")?.jsonPrimitive?.content.orEmpty()
                val stem = file.substringAfterLast('/').substringBeforeLast('-')
                    .removeSuffix(".jar").trim().lowercase()
                if (stem.startsWith("fabric-")) provided += stem
            }
            (root["depends"] as? JsonObject)?.keys?.forEach { depKey ->
                val clean = depKey.trim().lowercase()
                if (clean.isNotEmpty() && clean !in BUILTIN_RUNTIME_IDS) {
                    required += clean
                }
            }
        }

        private fun parseQuiltModJson(
            rawJson: String,
            provided: MutableSet<String>,
            required: MutableSet<String>,
        ) {
            val root = runCatching { json.parseToJsonElement(rawJson) as? JsonObject }.getOrNull() ?: return
            val loader = root["quilt_loader"] as? JsonObject ?: return
            loader["id"]?.jsonPrimitive?.content?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }?.let {
                provided += it
            }
            (loader["depends"] as? JsonArray)?.forEach { item ->
                val depId = when (item) {
                    is JsonObject -> {
                        val optional = item["optional"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() == true
                        if (optional) null else item["id"]?.jsonPrimitive?.content
                    }
                    else -> runCatching { item.jsonPrimitive.content }.getOrNull()
                }?.trim()?.lowercase()
                if (!depId.isNullOrEmpty() && depId !in BUILTIN_RUNTIME_IDS) {
                    required += depId
                }
            }
        }

        internal fun parseModsToml(
            rawToml: String,
            provided: MutableSet<String>,
            required: MutableSet<String>,
        ) {
            var currentSection = ""
            var currentDepModId: String? = null
            var currentDepMandatory = false

            fun flushDependency() {
                val depId = currentDepModId?.trim()?.lowercase()
                if (!depId.isNullOrEmpty() && currentDepMandatory && depId !in BUILTIN_RUNTIME_IDS) {
                    required += depId
                }
                currentDepModId = null
                currentDepMandatory = false
            }

            for (rawLine in rawToml.lineSequence()) {
                val line = rawLine.substringBefore('#').trim()
                if (line.isEmpty()) continue
                if (line.startsWith("[[") && line.endsWith("]]")) {
                    flushDependency()
                    currentSection = line.removeSurrounding("[[", "]]").trim().lowercase()
                    continue
                }
                if (line.startsWith("[") && line.endsWith("]")) {
                    flushDependency()
                    currentSection = line.removeSurrounding("[", "]").trim().lowercase()
                    continue
                }
                val eq = line.indexOf('=')
                if (eq <= 0) continue
                val key = line.substring(0, eq).trim().lowercase()
                val value = line.substring(eq + 1).trim().trim('"', '\'')
                when {
                    currentSection == "mods" && key == "modid" && value.isNotEmpty() ->
                        provided += value.lowercase()

                    currentSection.startsWith("dependencies.") -> when (key) {
                        "modid" -> currentDepModId = value
                        "mandatory" -> currentDepMandatory = value.equals("true", ignoreCase = true)
                        "type" -> if (value.equals("required", ignoreCase = true)) currentDepMandatory = true
                    }
                }
            }
            flushDependency()
        }
    }
}
