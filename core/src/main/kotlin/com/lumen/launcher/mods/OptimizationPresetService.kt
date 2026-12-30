package com.lumen.launcher.mods

import com.lumen.launcher.content.ContentType
import com.lumen.launcher.content.InstalledContentService
import com.lumen.launcher.instances.Instance
import com.lumen.launcher.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn

/** Ready-made optimization profiles selectable during instance creation or editing. */
enum class OptimizationPreset {
    LOW_END_PC,
    BEAUTIFUL_GRAPHICS,
    PVP,
}

/** One functional slot in an optimization preset with ordered fallback Modrinth slugs. */
data class PresetModSlot(
    val slotId: String,
    val label: String,
    val candidateSlugs: List<String>,
)

/** Summary returned after installing an optimization preset into an instance. */
data class OptimizationPresetSummary(
    val preset: OptimizationPreset,
    val installed: List<String>,
    val alreadyInstalled: List<String>,
    val skippedUnavailable: List<String>,
)

/** Progress events emitted while resolving and installing preset mods. */
sealed interface OptimizationPresetProgress {
    data class Resolving(val index: Int, val total: Int, val label: String) : OptimizationPresetProgress
    data class Installing(val index: Int, val total: Int, val label: String, val fraction: Float?) : OptimizationPresetProgress
    data class NoLoader(val preset: OptimizationPreset) : OptimizationPresetProgress
    data class Completed(val summary: OptimizationPresetSummary) : OptimizationPresetProgress
}

/**
 * Installs curated one-click optimization presets from Modrinth with loader-aware fallbacks.
 *
 * Each slot walks its candidate slugs in priority order (for example `sodium` then `embeddium`,
 * `iris` then `oculus`) and skips unavailable slots cleanly without aborting the rest of the pack.
 */
class OptimizationPresetService(
    private val modrinth: ModrinthRepository,
    private val modService: ModService,
    private val installedContent: InstalledContentService? = null,
) {
    private val log = Log.get("OptimizationPresetService")

    /** Resolve and install every available mod slot for [preset] into [instance]. */
    fun applyPreset(
        instance: Instance,
        preset: OptimizationPreset,
        loaderOverride: LoaderKind? = null,
        gameVersionOverride: String? = null,
    ): Flow<OptimizationPresetProgress> = channelFlow {
        val loader = loaderOverride ?: instance.loaderKind
        if (loader == null) {
            send(OptimizationPresetProgress.NoLoader(preset))
            return@channelFlow
        }
        val gameVersion = (gameVersionOverride ?: instance.gameVersion)
            .ifBlank { instance.versionId.substringBefore('-') }
        val slots = slotsFor(preset)
        val existingIds = installedContent?.let { svc ->
            runCatching {
                svc.load(instance, ContentType.MOD)
                    .mapNotNull { it.projectId?.lowercase() }
                    .toSet()
            }.getOrDefault(emptySet())
        }.orEmpty()
        val existingTitles = installedContent?.let { svc ->
            runCatching {
                svc.load(instance, ContentType.MOD)
                    .map { it.title.lowercase() }
                    .toSet()
            }.getOrDefault(emptySet())
        }.orEmpty()

        val installed = ArrayList<String>()
        val alreadyInstalled = ArrayList<String>()
        val skippedUnavailable = ArrayList<String>()
        val total = slots.size

        for ((idx, slot) in slots.withIndex()) {
            val step = idx + 1
            send(OptimizationPresetProgress.Resolving(step, total, slot.label))

            var matched = false
            for (slug in slot.candidateSlugs) {
                val project = runCatching { modrinth.project(slug) }
                    .onFailure { log.debug("Preset project lookup failed for {}: {}", slug, it.message) }
                    .getOrNull() ?: continue

                if (project.id.lowercase() in existingIds ||
                    project.slug.lowercase() in existingIds ||
                    project.title.lowercase() in existingTitles
                ) {
                    alreadyInstalled += project.title
                    matched = true
                    break
                }

                val versions = runCatching { modService.versions(project, gameVersion, loader) }
                    .onFailure { log.debug("Preset versions lookup failed for {}: {}", slug, it.message) }
                    .getOrDefault(emptyList())

                // Filter strictly before pickVersion so an incompatible build is never picked.
                val compatible = versions.filter {
                    it.downloadUrl.isNotBlank() &&
                        CompatibilityChecker.check(it, gameVersion, loader).compatible
                }
                val chosen = modService.pickVersion(compatible, gameVersion, loader) ?: continue

                val installOk = runCatching {
                    modService.install(chosen, instance).collect { event ->
                        when (event) {
                            is ModProgress.Downloading -> send(
                                OptimizationPresetProgress.Installing(step, total, project.title, event.fraction),
                            )
                            is ModProgress.Installing -> send(
                                OptimizationPresetProgress.Installing(step, total, project.title, null),
                            )
                            else -> Unit
                        }
                    }
                    true
                }.onFailure { err ->
                    log.warn("Preset mod {} failed to install: {}", project.title, err.message)
                }.getOrDefault(false)

                if (installOk) {
                    installed += project.title
                    matched = true
                    break
                }
            }

            if (!matched) {
                skippedUnavailable += slot.label
            }
        }

        send(
            OptimizationPresetProgress.Completed(
                OptimizationPresetSummary(
                    preset = preset,
                    installed = installed,
                    alreadyInstalled = alreadyInstalled,
                    skippedUnavailable = skippedUnavailable,
                ),
            ),
        )
    }.flowOn(Dispatchers.IO)

    companion object {
        /** Return the ordered mod slots defining each one-click optimization profile. */
        fun slotsFor(preset: OptimizationPreset): List<PresetModSlot> = when (preset) {
            OptimizationPreset.LOW_END_PC -> listOf(
                PresetModSlot("renderer", "Sodium / Embeddium", listOf("sodium", "embeddium")),
                PresetModSlot("logic", "Lithium / Canary", listOf("lithium", "canary")),
                PresetModSlot("memory", "FerriteCore", listOf("ferrite-core")),
                PresetModSlot("culling", "Entity Culling", listOf("entityculling")),
                PresetModSlot("immediate", "ImmediatelyFast", listOf("immediatelyfast")),
                PresetModSlot("modernfix", "ModernFix", listOf("modernfix")),
            )

            OptimizationPreset.BEAUTIFUL_GRAPHICS -> listOf(
                PresetModSlot("renderer", "Sodium / Embeddium", listOf("sodium", "embeddium")),
                PresetModSlot("shaders", "Iris / Oculus", listOf("iris", "oculus")),
                PresetModSlot("logic", "Lithium / Canary", listOf("lithium", "canary")),
                PresetModSlot("memory", "FerriteCore", listOf("ferrite-core")),
                PresetModSlot("culling", "Entity Culling", listOf("entityculling")),
                PresetModSlot("continuity", "Continuity", listOf("continuity")),
                PresetModSlot("dynlights", "LambDynamicLights", listOf("lambdynamiclights", "dynamiclights-reforged")),
            )

            OptimizationPreset.PVP -> listOf(
                PresetModSlot("renderer", "Sodium / Embeddium", listOf("sodium", "embeddium")),
                PresetModSlot("immediate", "ImmediatelyFast", listOf("immediatelyfast")),
                PresetModSlot("culling", "Entity Culling", listOf("entityculling")),
                PresetModSlot("memory", "FerriteCore", listOf("ferrite-core")),
                PresetModSlot("extra", "Sodium Extra", listOf("sodium-extra", "embeddium-extra")),
                PresetModSlot("hud", "AppleSkin", listOf("appleskin")),
            )
        }
    }
}
