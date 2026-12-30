package com.lumen.launcher.mods

/**
 * Update channel for a mod: which release types the launcher accepts as "newest".
 *
 * [Stable] installs only release builds — the default, matching what a user expects from an
 * update button. [Prerelease] also accepts beta and alpha files, and [Pinned] keeps an exact
 * version id, which a user picks when a particular build is known to work on their setup.
 */
sealed interface ModChannel {
    data object Stable : ModChannel
    data object Prerelease : ModChannel
    data class Pinned(val versionId: String) : ModChannel
}
enum class LoaderKind(val displayName: String, val apiToken: String) {
    FABRIC("Fabric", "fabric"),
    FORGE("Forge", "forge"),
    NEOFORGE("NeoForge", "neoforge"),
    QUILT("Quilt", "quilt"),
    ;

    companion object {
        fun fromApiToken(token: String?): LoaderKind? =
            token?.trim()?.lowercase()?.let { raw -> entries.firstOrNull { it.apiToken == raw } }

        fun fromStored(value: String?): LoaderKind? =
            value?.trim()?.let { raw -> entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } }
    }
}

/** Catalogue source of a mod project, or both sources merged in unified search. */
enum class ModSource { MODRINTH, CURSEFORGE, ALL }

/** Type of a catalogue project (Modrinth project_type / CurseForge classId). */
enum class ModProjectType { MOD, SHADER, RESOURCEPACK, DATAPACK;
    companion object
}

/** Catalogue entry shown in search results. */
data class ModProject(
    val id: String,
    val source: ModSource,
    val slug: String,
    val title: String,
    val description: String,
    val author: String,
    val iconUrl: String?,
    val downloads: Long,
    val categories: List<String>,
    val projectType: ModProjectType,
)

/** A downloadable version of a mod project. */
data class ModVersion(
    val id: String,
    val projectId: String,
    val source: ModSource,
    val versionNumber: String,
    val gameVersions: List<String>,
    val loaders: List<LoaderKind>,
    val downloadUrl: String,
    val fileName: String,
    val sha1: String?,
    val fileSize: Long,
    val dependencies: List<ModDependency>,
    val releaseChannel: String,
    /**
     * What kind of artefact this is. The installer needs it to choose the folder, and the project
     * list is not always in hand at install time — the version is what gets passed around, so it
     * carries the type with it. Defaults to MOD so existing callers and test fixtures keep working.
     */
    val projectType: ModProjectType = ModProjectType.MOD,
    /**
     * CurseForge project page, for the case where the author forbids third-party downloads
     * (`allowModDistribution = false`). The file cannot be installed automatically then, and the
     * only honest action is to send the user to that page.
     */
    val webUrl: String? = null,
    /** Optional SHA-512 hash returned by Modrinth for reliable hash-based update checks. */
    val sha512: String? = null,
    /** Optional human-readable project title stamped when versions are fetched for a project. */
    val projectTitle: String? = null,
)

/** Relation between projects declared by a mod version. */
data class ModDependency(
    val projectId: String?,
    val source: ModSource?,
    val versionId: String?,
    /** `required`, `optional`, `incompatible` or `embedded`. */
    val dependencyType: String,
)

/** Mod discovered in an instance's mods directory. */
data class InstalledMod(
    val projectId: String,
    val title: String,
    val versionNumber: String,
    val fileName: String,
    val enabled: Boolean,
    val source: ModSource? = null,
)

/** Result of checking one mod version against an instance. */
data class CompatibilityResult(
    val compatible: Boolean,
    val reason: String?,
    val missingDependencies: List<String>,
)
