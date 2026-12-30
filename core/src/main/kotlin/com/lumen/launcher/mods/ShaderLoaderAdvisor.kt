package com.lumen.launcher.mods

import com.lumen.launcher.content.ContentType
import com.lumen.launcher.content.InstalledContent
import com.lumen.launcher.mods.LoaderKind.FABRIC
import com.lumen.launcher.mods.LoaderKind.FORGE
import com.lumen.launcher.mods.LoaderKind.NEOFORGE
import com.lumen.launcher.mods.LoaderKind.QUILT

/** Recommended shader loader mod for a specific mod loader ecosystem. */
data class RecommendedShaderLoader(
    val displayName: String,
    val modrinthSlug: String,
    val modrinthProjectId: String,
    val curseForgeSlug: String,
    val curseForgeProjectId: String,
)

/**
 * Determines whether an instance already has an active shader loader (`Iris`, `Oculus`, or
 * `OptiFine`) and selects the right auto-install target for the instance's [LoaderKind].
 */
object ShaderLoaderAdvisor {

    private val KNOWN_SHADER_LOADER_PROJECT_IDS = setOf(
        "yl57xq9u", // Iris Shaders (Modrinth)
        "455508",   // Iris Shaders (CurseForge)
        "gchcoxml", // Oculus (Modrinth)
        "581495",   // Oculus (CurseForge)
        "iris",
        "irisshaders",
        "oculus",
        "optifine",
    )

    private val ADDON_FALSE_POSITIVES = listOf(
        "compat",
        "flywheel",
        "flw",
        "addon",
        "bridge",
        "patcher",
    )

    private val SHADER_LOADER_TOKEN_REGEX = Regex("""(?:^|[^a-z0-9])(iris|irisshaders|oculus|optifine)(?:[^a-z0-9]|$)""")

    /**
     * Return the recommended shader loader for [loader], or `null` for vanilla instances that
     * have no mod loader configured.
     */
    fun recommendedFor(loader: LoaderKind?): RecommendedShaderLoader? = when (loader) {
        FABRIC, NEOFORGE, QUILT -> RecommendedShaderLoader(
            displayName = "Iris",
            modrinthSlug = "iris",
            modrinthProjectId = "YL57xq9U",
            curseForgeSlug = "irisshaders",
            curseForgeProjectId = "455508",
        )

        FORGE -> RecommendedShaderLoader(
            displayName = "Oculus",
            modrinthSlug = "oculus",
            modrinthProjectId = "GchcoXML",
            curseForgeSlug = "oculus",
            curseForgeProjectId = "581495",
        )

        null -> null
    }

    /**
     * True when at least one enabled mod in [installedContent] or [installedMods] is a known
     * shader loader (`Iris`, `Oculus`, or `OptiFine`).
     */
    fun hasShaderLoader(
        installedContent: List<InstalledContent>,
        installedMods: List<InstalledMod> = emptyList(),
    ): Boolean {
        val fromContent = installedContent.any { item ->
            item.contentType == ContentType.MOD &&
                item.enabled &&
                isShaderLoaderEntry(item.projectId, item.title, item.fileName)
        }
        if (fromContent) return true
        return installedMods.any { mod ->
            mod.enabled && isShaderLoaderEntry(mod.projectId, mod.title, mod.fileName)
        }
    }

    /** Inspect project id, display title, and file name for Iris, Oculus, or OptiFine markers. */
    fun isShaderLoaderEntry(
        projectId: String?,
        title: String?,
        fileName: String?,
    ): Boolean {
        val idLower = projectId?.trim()?.lowercase().orEmpty()
        if (idLower.isNotEmpty() && idLower in KNOWN_SHADER_LOADER_PROJECT_IDS) {
            return true
        }
        val candidates = listOfNotNull(
            title?.trim()?.lowercase()?.takeIf { it.isNotEmpty() },
            fileName?.trim()?.lowercase()?.removeSuffix(".disabled")?.removeSuffix(".jar")?.takeIf { it.isNotEmpty() },
        )
        return candidates.any { text ->
            SHADER_LOADER_TOKEN_REGEX.containsMatchIn(text) &&
                ADDON_FALSE_POSITIVES.none { marker -> text.contains(marker) }
        }
    }
}
