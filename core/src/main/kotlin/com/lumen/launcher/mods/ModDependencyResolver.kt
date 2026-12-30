package com.lumen.launcher.mods

import com.lumen.launcher.util.ErrorCode
import com.lumen.launcher.util.LumenException
import com.lumen.launcher.util.lumenError

/** Identity of a catalogue project across the two sources. */
data class ModKey(val source: ModSource, val id: String) {
    override fun toString(): String = "${source.name}:$id"
}

fun ModVersion.key(): ModKey = ModKey(source, projectId)

/**
 * Pure dependency solver. It takes the versions the caller already fetched, so it is fully
 * unit-testable and never touches the network.
 *
 * Rules:
 * - only `required` dependencies are pulled in; `optional` and `embedded` are advisory;
 * - a `version_id` pin is honoured exactly, otherwise the newest compatible version is used;
 * - a declared `incompatible` relation, a loader mismatch or a game-version mismatch fails
 *   the plan with a reason the UI can show;
 * - cycles terminate — a version already in the plan is not fetched twice.
 */
object ModDependencyResolver {

    const val DEFAULT_MAX_DEPTH = 3

    data class Plan(
        val roots: List<ModVersion>,
        val versions: List<ModVersion>,
        val missing: List<ModDependency>,
        val conflicts: List<String>,
        /**
         * Необязательные зависимости с уже подобранными версиями, которые лаунчер мог бы
         * поставить, но по умолчанию не ставит: решает пользователь в диалоге, иначе `optional`
         * превращался бы в обязательную зависимость без предупреждения.
         */
        val optional: List<ModVersion> = emptyList(),
    ) {
        val ok: Boolean get() = missing.isEmpty() && conflicts.isEmpty()

        /** First user-facing problem, or `null` when the plan can be installed. */
        val problem: String?
            get() = conflicts.firstOrNull() ?: missing.firstOrNull()?.let { dep ->
                "Не найдена обязательная зависимость ${dep.projectId ?: dep.versionId ?: "unknown"}."
            }
    }

    /**
     * @param roots versions the user selected
     * @param candidates versions available per project, newest first
     * @param alreadyInstalled project keys already active in the target instance
     * @param alreadyInstalledProjectIds lowercase/raw project IDs or slugs already in the instance
     * @param maxDepth maximum transitive required-dependency depth (0 resolves roots only)
     */
    fun solve(
        roots: List<ModVersion>,
        candidates: Map<ModKey, List<ModVersion>>,
        gameVersion: String? = null,
        loader: LoaderKind? = null,
        alreadyInstalled: Set<ModKey> = emptySet(),
        alreadyInstalledProjectIds: Set<String> = emptySet(),
        maxDepth: Int = DEFAULT_MAX_DEPTH,
    ): Plan {
        val safeMaxDepth = maxDepth.coerceAtLeast(0)
        val installedIdsLower = alreadyInstalledProjectIds.map { it.lowercase() }.toHashSet()
        val selected = LinkedHashMap<ModKey, ModVersion>()
        val queue = ArrayDeque<Pair<ModVersion, Int>>()
        val missing = ArrayList<ModDependency>()
        val conflicts = ArrayList<String>()
        val optionalByKey = LinkedHashMap<ModKey, ModVersion>()
        val optionalOrder = ArrayList<ModKey>()

        roots.forEach { root ->
            val key = root.key()
            val verdict = CompatibilityChecker.check(root, gameVersion, loader)
            if (!verdict.compatible) {
                conflicts += "${root.fileName}: ${verdict.reason.orEmpty()}"
                return@forEach
            }
            val previous = selected[key]
            if (previous == null) {
                selected[key] = root
                queue.addLast(root to 0)
            } else if (previous.id != root.id) {
                conflicts += "Конфликт версий ${root.projectId}: ${previous.versionNumber} и ${root.versionNumber}."
            }
        }

        while (queue.isNotEmpty()) {
            val (current, depth) = queue.removeFirst()
            // Shader and pack versions carry dependencies too, but they name renderers such as
            // Iris or OptiFine — loader-level requirements, not catalogued projects this installer
            // can fetch. Walking them would report every shader as unsatisfiable, so their
            // dependency list is metadata only.
            if (current.projectType != ModProjectType.MOD) continue
            for (dependency in current.dependencies) {
                when (dependency.dependencyType.lowercase()) {
                    "incompatible" -> {
                        val other = dependency.projectId?.let { ModKey(dependency.source ?: current.source, it) }
                        if (other != null && (selected.containsKey(other) || other in alreadyInstalled || other.id.lowercase() in installedIdsLower)) {
                            conflicts += "${current.fileName} несовместим с ${other.id}."
                        }
                    }

                    "required" -> {
                        if (depth >= safeMaxDepth) continue
                        val key = dependency.projectId?.let { ModKey(dependency.source ?: current.source, it) }
                        if (key == null) {
                            conflicts += "${current.fileName} объявляет зависимость без идентификатора проекта."
                            continue
                        }
                        if (key in alreadyInstalled || key.id.lowercase() in installedIdsLower) {
                            continue
                        }
                        // A pin is a promise: if that exact version is not offered, upgrading
                        // quietly would install something the user's mod file never asked for.
                        if (dependency.versionId != null) {
                            val pinned = candidates[key]?.firstOrNull { it.id == dependency.versionId }
                            if (pinned == null) {
                                missing += dependency
                                continue
                            }
                            val verdict = CompatibilityChecker.check(pinned, gameVersion, loader)
                            if (!verdict.compatible) {
                                conflicts += "${pinned.fileName}: ${verdict.reason.orEmpty()}"
                                continue
                            }
                            val previous = selected[key]
                            when {
                                previous == null -> {
                                    selected[key] = pinned
                                    queue.addLast(pinned to (depth + 1))
                                }

                                previous.id != pinned.id -> {
                                    conflicts += "Конфликт версий ${key.id}: ${previous.versionNumber} и ${pinned.versionNumber}."
                                }
                            }
                            continue
                        }
                        val compatible = candidates[key]?.firstOrNull { candidate ->
                            CompatibilityChecker.check(candidate, gameVersion, loader).compatible
                        }
                        if (compatible == null) {
                            missing += dependency
                            continue
                        }
                        val previous = selected[key]
                        when {
                            previous == null -> {
                                selected[key] = compatible
                                queue.addLast(compatible to (depth + 1))
                            }

                            previous.id != compatible.id -> {
                                conflicts += "Конфликт версий ${key.id}: ${previous.versionNumber} и ${compatible.versionNumber}."
                            }
                        }
                    }

                    "optional" -> {
                        if (depth > 0) continue
                        val key = dependency.projectId?.let { ModKey(dependency.source ?: current.source, it) }
                        if (key == null || selected.containsKey(key) || key in alreadyInstalled || key.id.lowercase() in installedIdsLower) continue
                        val compatible = candidates[key]?.firstOrNull { candidate ->
                            CompatibilityChecker.check(candidate, gameVersion, loader).compatible
                        } ?: continue
                        if (!optionalByKey.containsKey(key)) {
                            optionalByKey[key] = compatible
                            optionalOrder.add(key)
                        }
                    }

                    else -> Unit // embedded is metadata only
                }
            }
        }

        return Plan(
            roots = roots,
            versions = selected.values.toList(),
            missing = missing.distinctBy { it.projectId to it.versionId },
            conflicts = conflicts.distinct(),
            optional = optionalOrder.mapNotNull { optionalByKey[it] },
        )
    }

    /** Fail fast with a typed error, for callers that want exceptions instead of a plan. */
    fun solveOrThrow(
        roots: List<ModVersion>,
        candidates: Map<ModKey, List<ModVersion>>,
        gameVersion: String? = null,
        loader: LoaderKind? = null,
        alreadyInstalled: Set<ModKey> = emptySet(),
        alreadyInstalledProjectIds: Set<String> = emptySet(),
        maxDepth: Int = DEFAULT_MAX_DEPTH,
    ): List<ModVersion> {
        val plan = solve(
            roots = roots,
            candidates = candidates,
            gameVersion = gameVersion,
            loader = loader,
            alreadyInstalled = alreadyInstalled,
            alreadyInstalledProjectIds = alreadyInstalledProjectIds,
            maxDepth = maxDepth,
        )
        if (!plan.ok) {
            throw lumenError(
                ErrorCode.INCOMPATIBLE,
                plan.problem ?: "Зависимости модов неразрешимы.",
                com.lumen.launcher.util.RecoveryAction.OpenVersionPicker,
            )
        }
        return plan.versions
    }
}

/** Checks a single file against an instance's game version, loader and already-installed mods. */
object CompatibilityChecker {

    fun check(
        version: ModVersion,
        gameVersion: String?,
        loader: LoaderKind?,
        installed: Set<String> = emptySet(),
    ): CompatibilityResult {
        val problems = ArrayList<String>(2)

        // Shaders and resource packs are not loader-specific: CurseForge indexes them without a
        // mod-loader facet and Modrinth sends an empty loader list for them. Demanding a loader
        // match would reject every pack in every Forge instance, so only mods get that check.
        val loaderSensitive = version.projectType == ModProjectType.MOD

        if (!gameVersion.isNullOrBlank() && version.gameVersions.isNotEmpty() &&
            version.gameVersions.none { it.equals(gameVersion, ignoreCase = true) }
        ) {
            problems += "Версия ${version.versionNumber} рассчитана на ${version.gameVersions.joinToString(", ")}, " +
                "а не на Minecraft $gameVersion."
        }
        if (loaderSensitive && loader != null && version.loaders.isNotEmpty() &&
            loader !in version.loaders
        ) {
            problems += "${version.versionNumber} не поддерживает ${loader.displayName}."
        }
        if (version.dependencies.any { it.dependencyType.equals("incompatible", ignoreCase = true) &&
            it.projectId in installed }
        ) {
            problems += "${version.fileName} конфликтует с уже установленным модом."
        }

        return CompatibilityResult(
            compatible = problems.isEmpty(),
            reason = problems.joinToString(" ").takeIf { it.isNotBlank() },
            missingDependencies = version.dependencies
                .filter { it.dependencyType.equals("required", ignoreCase = true) }
                .mapNotNull { it.projectId },
        )
    }
}

/** Convenience: a typed error for an incompatible project version. */
fun CompatibilityResult.asErrorOrNull(): LumenException? =
    if (compatible) null
    else lumenError(ErrorCode.INCOMPATIBLE, reason ?: "Мод несовместим со сборкой.")
