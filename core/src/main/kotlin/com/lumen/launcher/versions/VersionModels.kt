package com.lumen.launcher.versions

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Data model for Mojang's `version_manifest_v2.json`, the per-version metadata JSON, and
 * the argument/rule structures inside it.
 *
 * These types are deliberately lossless for everything the launcher needs and tolerant of
 * everything else: unknown JSON members are ignored, and every optional field has a default.
 */

// ---------------------------------------------------------------------------
// version_manifest_v2.json
// ---------------------------------------------------------------------------

@Serializable
data class VersionManifest(
    @SerialName("latest") val latest: LatestVersions? = null,
    val versions: List<VersionEntry> = emptyList(),
)

@Serializable
data class LatestVersions(
    val release: String? = null,
    val snapshot: String? = null,
)

@Serializable
data class VersionEntry(
    val id: String,
    /** `release`, `snapshot`, `old_beta`, `old_alpha`. */
    val type: String,
    val url: String,
    val time: String? = null,
    @SerialName("releaseTime") val releaseTime: String? = null,
    val sha1: String? = null,
    @SerialName("complianceLevel") val complianceLevel: Int = 0,
) {
    val channel: VersionChannel get() = VersionChannel.fromMojangType(type)
}

enum class VersionChannel {
    RELEASE, SNAPSHOT, OLD_BETA, OLD_ALPHA;

    companion object {
        fun fromMojangType(type: String): VersionChannel = when (type) {
            "release" -> RELEASE
            "snapshot" -> SNAPSHOT
            "old_beta" -> OLD_BETA
            "old_alpha" -> OLD_ALPHA
            else -> RELEASE
        }

        val selectable: List<VersionChannel> = listOf(RELEASE, SNAPSHOT)
    }
}

// ---------------------------------------------------------------------------
// Per-version metadata  (versions/<id>/<id>.json)
// ---------------------------------------------------------------------------

@Serializable
data class MinecraftVersion(
    val id: String,
    val type: String? = null,
    @SerialName("mainClass") val mainClass: String? = null,
    /** Legacy clients declare `minecraftArguments`; modern ones use [arguments]. */
    @SerialName("minecraftArguments") val minecraftArguments: String? = null,
    val arguments: VersionArguments? = null,
    @SerialName("assetIndex") val assetIndex: AssetIndexRef? = null,
    val assets: String? = null,
    val downloads: VersionDownloads = VersionDownloads(),
    val libraries: List<Library> = emptyList(),
    val javaVersion: JavaVersionRef? = null,
    @SerialName("releaseTime") val releaseTime: String? = null,
    @SerialName("time") val time: String? = null,
    val complianceLevel: Int = 0,
    /**
     * Present on loader-produced version JSONs (Fabric/Quilt inherit vanilla via this field).
     * A loader "version" is a thin overlay on a vanilla one.
     */
    @SerialName("inheritsFrom") val inheritsFrom: String? = null,
    /** Loaders add their own library and argument sets and merge them into the parent. */
    val jar: String? = null,
    val logging: Map<String, LoggingConfig>? = null,
    @SerialName("minimumLauncherVersion") val minimumLauncherVersion: Int? = null,
) {
    val channel: VersionChannel get() = VersionChannel.fromMojangType(type ?: "release")
}

@Serializable
data class FileRef(
    val id: String,
    val sha1: String? = null,
    val size: Long = 0,
    val url: String? = null,
)

@Serializable
data class LoggingConfig(
    val file: FileRef? = null,
    /** `log4j2-xml` etc. */
    val type: String? = null,
    /** Older/newer manifests use `argument` instead of `file`. */
    val argument: String? = null,
    val id: String? = null,
)

@Serializable
data class VersionDownloads(
    val client: DownloadRef? = null,
    val server: DownloadRef? = null,
    @SerialName("client_mappings") val clientMappings: DownloadRef? = null,
    @SerialName("server_mappings") val serverMappings: DownloadRef? = null,
)

@Serializable
data class DownloadRef(
    /** SHA-1. Older manifests call it `hash`? No — always `sha1`; kept nullable for safety. */
    val sha1: String? = null,
    val size: Long = 0,
    val url: String,
)

@Serializable
data class AssetIndexRef(
    val id: String,
    val sha1: String? = null,
    val size: Long = 0,
    val url: String? = null,
    /** `virtual` (legacy assets map to `assets/virtual/...`), `pre-1.6`, etc. */
    val totalSize: Long = 0,
)

@Serializable
data class JavaVersionRef(
    @SerialName("component") val component: String = "jdk",
    @SerialName("majorVersion") val majorVersion: Int = 8,
)

// ---------------------------------------------------------------------------
// Libraries
// ---------------------------------------------------------------------------

@Serializable
data class Library(
    val name: String,
    val downloads: LibraryDownloads? = null,
    /** Maven coordinates, when `downloads` are absent (Forge libraries often only have `url`). */
    val url: String? = null,
    val natives: Map<String, String>? = null,
    val extract: ExtractRules? = null,
    val rules: List<Rule>? = null,
    /** Some loader JSONs carry a checksum outside `downloads`. */
    val checksums: List<String>? = null,
    /** Fabric/Quilt library entries point at a maven repo when `downloads` is absent. */
    @SerialName("serverreq") val serverReq: Boolean? = null,
) {
    /** Group:artifact:version:classifier, e.g. `org.lwjgl:lwjgl:3.3.1:natives-windows`. */
    val coordinates: MavenCoordinates? get() = MavenCoordinates.parse(name)
}

@Serializable
data class LibraryDownloads(
    val artifact: DownloadRef? = null,
    val classifiers: Map<String, DownloadRef>? = null,
)

@Serializable
data class ExtractRules(
    val exclude: List<String> = emptyList(),
)

// ---------------------------------------------------------------------------
// Rules and arguments
// ---------------------------------------------------------------------------

@Serializable
data class VersionArguments(
    val game: List<ArgumentValue> = emptyList(),
    val jvm: List<ArgumentValue> = emptyList(),
)

/**
 * An entry in `arguments.game` / `arguments.jvm` is either a bare string or a rule-gated
 * object. `@Serializable` cannot express that union directly, so [ArgumentValue] is a
 * hand-written serializer over the two shapes (see [ArgumentValueSerializer]).
 */
@kotlinx.serialization.Serializable(with = ArgumentValueSerializer::class)
data class ArgumentValue(
    val value: String? = null,
    val values: List<String> = emptyList(),
    val rules: List<Rule> = emptyList(),
) {
    val isLiteral: Boolean get() = value != null
    val allValues: List<String> get() = if (value != null) listOf(value) else values
}

@Serializable
data class Rule(
    /** `allow` or `disallow`. */
    val action: String = "allow",
    val os: OsRule? = null,
    val features: Map<String, Boolean>? = null,
) {
    val isAllow: Boolean get() = action == "allow"
}

@Serializable
data class OsRule(
    val name: String? = null,
    val arch: String? = null,
    val version: String? = null,
)

// ---------------------------------------------------------------------------
// Asset index  (assets/indexes/<id>.json)
// ---------------------------------------------------------------------------

@Serializable
data class AssetIndexFile(
    val objects: Map<String, AssetObject> = emptyMap(),
    @SerialName("virtual") val virtual: Boolean = false,
    @SerialName("map_to_resources") val mapToResources: Boolean = false,
)

@Serializable
data class AssetObject(
    /** Full lowercase SHA-1 of the object file. */
    val hash: String,
    val size: Long,
)