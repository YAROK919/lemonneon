package com.lumen.launcher.updater

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Release descriptor consumed by the updater UI and downloader.
 *
 * Works with both GitHub Releases (`/repos/{owner}/{repo}/releases`, verifying against
 * `checksums.sha256` when present in the release assets) and a standalone signed JSON manifest
 * (verifying both SHA-256 and Ed25519 signature).
 */
@Serializable
data class ReleaseManifest(
    val version: String,
    val notes: String = "",
    val url: String,
    val sha256: String = "",
    val size: Long = 0,
    val signature: String = "",
    val publishedAt: Long = 0,
    /** Oldest launcher build that can read this release; older launchers must update manually. */
    val minLauncherVersion: String? = null,
    /** Human-readable release page for the "Download manually in browser" action. */
    val htmlUrl: String = "",
    /** Original installer asset name (e.g. `Lumen Launcher-1.0.8.msi`). */
    val assetName: String = "",
    /** True when the release came from the beta / prerelease channel. */
    val prerelease: Boolean = false,
    /** True when a `checksums.sha256` asset existed in the release, making SHA-256 mandatory. */
    val checksumRequired: Boolean = false,
)

/** GitHub Releases REST API DTO. */
@Serializable
data class GitHubRelease(
    @SerialName("tag_name") val tagName: String = "",
    val name: String = "",
    val body: String? = null,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    @SerialName("html_url") val htmlUrl: String = "",
    @SerialName("published_at") val publishedAt: String? = null,
    val assets: List<GitHubAsset> = emptyList(),
)

/** One downloadable file attached to a [GitHubRelease]. */
@Serializable
data class GitHubAsset(
    val name: String = "",
    @SerialName("browser_download_url") val browserDownloadUrl: String = "",
    val size: Long = 0,
    @SerialName("content_type") val contentType: String = "",
)

/** Machine-readable outcome of an update check so the UI can localize messages in RU and EN. */
enum class UpdateCheckStatus {
    UPDATE_AVAILABLE,
    UP_TO_DATE,
    NOT_CONFIGURED,
    NOT_FOUND,
    RATE_LIMITED,
    OFFLINE,
    PARSE_ERROR,
    TOO_OLD,
    ERROR,
}

/** Result of an update check. Never carries an exception — the UI renders [reason] or [status]. */
data class UpdateAvailability(
    val available: Boolean,
    val manifest: ReleaseManifest?,
    val reason: String? = null,
    val status: UpdateCheckStatus = if (available) UpdateCheckStatus.UPDATE_AVAILABLE else UpdateCheckStatus.UP_TO_DATE,
) {
    companion object {
        /** No update, or the feed said we are current. */
        fun none(
            reason: String? = null,
            status: UpdateCheckStatus = UpdateCheckStatus.UP_TO_DATE,
        ): UpdateAvailability =
            UpdateAvailability(available = false, manifest = null, reason = reason, status = status)

        /** A newer release is installable. */
        fun update(manifest: ReleaseManifest): UpdateAvailability =
            UpdateAvailability(
                available = true,
                manifest = manifest,
                reason = null,
                status = UpdateCheckStatus.UPDATE_AVAILABLE,
            )
    }
}

/** Lifecycle of a self-update as presented in the UI. */
enum class UpdateStage {
    /** Nothing in flight. */
    IDLE,

    /** Fetching and parsing the release feed. */
    CHECKING,

    /** Downloading the installer. */
    DOWNLOADING,

    /** Verifying the SHA-256 digest (and optional Ed25519 signature). */
    VERIFYING,

    /** Verified and ready — the UI may offer to run the installer. */
    READY,

    /** Failed; [UpdateProgress.message] carries a user-readable reason. */
    FAILED,
}

/**
 * Progress of an update, additive over [UpdateStage].
 *
 * [received] and [total] are only meaningful while [stage] is [UpdateStage.DOWNLOADING];
 * [total] is 0 when the server did not advertise a length.
 */
data class UpdateProgress(
    val stage: UpdateStage,
    val received: Long,
    val total: Long,
    val message: String = "",
) {
    /** Fraction in `0f..1f`, or 0 when the total size is unknown. */
    val fraction: Float
        get() = if (total > 0) (received.toDouble() / total).toFloat().coerceIn(0f, 1f) else 0f

    companion object {
        fun checking(message: String = "Проверка обновлений…"): UpdateProgress =
            UpdateProgress(UpdateStage.CHECKING, 0, 0, message)

        fun downloading(received: Long, total: Long, message: String = ""): UpdateProgress =
            UpdateProgress(UpdateStage.DOWNLOADING, received, total, message)

        fun verifying(message: String = "Проверка контрольной суммы…"): UpdateProgress =
            UpdateProgress(UpdateStage.VERIFYING, 0, 0, message)

        fun ready(message: String = "Обновление готово к установке."): UpdateProgress =
            UpdateProgress(UpdateStage.READY, 0, 0, message)

        fun failed(message: String): UpdateProgress =
            UpdateProgress(UpdateStage.FAILED, 0, 0, message)
    }
}

/**
 * Strict SemVer 2.0.0 comparator tailored for launcher releases and GitHub tag names.
 *
 * Rules:
 * 1. An optional leading `v`/`V` is stripped (`v1.0.4-beta.1` == `1.0.4-beta.1`) and `+build`
 *    metadata is ignored per SemVer 2.0.0.
 * 2. Core numeric segments compare numerically (`1.10.0 > 1.9.9`); missing trailing numeric
 *    segments compare as `0` (`1.0 == 1.0.0`, `1.0.1 > 1.0`, `1.0.4.0 == 1.0.4`).
 * 3. A release with no pre-release suffix beats any pre-release of the same core numbers:
 *    `1.0.4-beta.1 < 1.0.4-beta.2 < 1.0.4-beta.10 < 1.0.4 < 1.0.5`.
 * 4. Dot-separated pre-release identifiers compare left-to-right: numeric identifiers compare as
 *    integers (`2 < 10`), numeric identifiers sort before alphanumeric identifiers, and a longer
 *    identifier list beats a shorter matching prefix (`beta < beta.1`).
 * 5. Unparseable input never throws and sorts below valid numeric versions.
 */
object VersionOrder {

    /** `true` when [candidate] is strictly newer than [current]. */
    fun newer(candidate: String, current: String): Boolean = compare(candidate, current) > 0

    /** `true` when [version] carries a SemVer pre-release suffix such as `-beta.1` or `-rc1`. */
    fun isPreRelease(version: String): Boolean = parse(version).preRelease != null

    /** Normalise a GitHub tag or version string by stripping whitespace, leading `v`, and `+build`. */
    fun normalize(version: String): String {
        val trimmed = version.trim().substringBefore('+')
        val withoutPrefix = if (trimmed.length >= 2 &&
            (trimmed[0] == 'v' || trimmed[0] == 'V') &&
            trimmed[1].isDigit()
        ) {
            trimmed.substring(1)
        } else {
            trimmed
        }
        return withoutPrefix.trim()
    }

    /** Full three-way comparison: negative, zero, or positive as [candidate] is older, equal, newer. */
    fun compare(candidate: String, current: String): Int {
        val normA = normalize(candidate)
        val normB = normalize(current)
        if (normA == normB) return 0

        val a = parse(normA)
        val b = parse(normB)

        val main = compareMain(a.main, b.main)
        if (main != 0) return main

        return comparePreRelease(a.preRelease, b.preRelease)
    }

    /**
     * `true` when both strings denote the same release, ignoring a fourth numeric segment.
     *
     * The MSI metadata is a Windows four-tuple (`1.0.4.0`), while the launcher reports a three-part
     * semantic version (`1.0.4`). Comparing the first three numeric segments plus the pre-release
     * identifiers avoids an infinite reinstall loop.
     */
    fun sameRelease(candidate: String, current: String): Boolean {
        val normA = normalize(candidate)
        val normB = normalize(current)
        if (normA == normB) return true
        val a = parse(normA)
        val b = parse(normB)
        if (compareMain(a.main.take(3), b.main.take(3)) != 0) return false
        return comparePreRelease(a.preRelease, b.preRelease) == 0
    }

    private fun parse(version: String): Parsed {
        val raw = normalize(version)
        val dash = raw.indexOf('-')
        val body = if (dash >= 0) raw.substring(0, dash) else raw
        val pre = if (dash >= 0) {
            raw.substring(dash + 1)
                .split('.')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .takeIf { it.isNotEmpty() }
        } else {
            null
        }
        val main = if (body.isEmpty()) emptyList() else body.split('.')
        return Parsed(main, pre)
    }

    private fun compareMain(a: List<String>, b: List<String>): Int {
        val length = maxOf(a.size, b.size)
        for (i in 0 until length) {
            val left = a.getOrNull(i)?.trim().orEmpty()
            val right = b.getOrNull(i)?.trim().orEmpty()
            val li = left.toLongOrNull()
            val ri = right.toLongOrNull()
            val cmp = when {
                left.isEmpty() && right.isEmpty() -> 0
                left.isEmpty() -> if (ri != null) 0L.compareTo(ri) else -1
                right.isEmpty() -> if (li != null) li.compareTo(0L) else 1
                li != null && ri != null -> li.compareTo(ri)
                li != null -> 1
                ri != null -> -1
                else -> left.compareTo(right)
            }
            if (cmp != 0) return cmp
        }
        return 0
    }

    /**
     * SemVer 2.0.0 pre-release ordering:
     * - No pre-release (release) > any pre-release.
     * - Identifiers compared positionally: numeric < alphanumeric; numeric compared as integers.
     * - Longer identifier list wins if all preceding identifiers are equal.
     */
    private fun comparePreRelease(a: List<String>?, b: List<String>?): Int {
        if (a == null && b == null) return 0
        if (a == null) return 1
        if (b == null) return -1

        val common = minOf(a.size, b.size)
        for (i in 0 until common) {
            val left = a[i]
            val right = b[i]
            val li = left.toLongOrNull()
            val ri = right.toLongOrNull()
            val cmp = when {
                li != null && ri != null -> li.compareTo(ri)
                li != null -> -1 // Per SemVer 2.0.0 §11.4.3, numeric < non-numeric
                ri != null -> 1
                else -> left.compareTo(right)
            }
            if (cmp != 0) return cmp
        }
        return a.size.compareTo(b.size)
    }

    private data class Parsed(val main: List<String>, val preRelease: List<String>?)
}

/**
 * `true` when [candidate] denotes a strictly newer release than [current].
 *
 * Thin alias for [VersionOrder.newer], kept as a free function because every call site in the
 * updater and UI reads naturally as a predicate.
 */
fun semanticNewer(candidate: String, current: String): Boolean = VersionOrder.newer(candidate, current)

/**
 * Parses standard SHA-256 checksum manifests (`<64-hex>  <filename>` or `<64-hex> *<filename>`).
 *
 * Used to verify release installers against `checksums.sha256` published alongside the `.msi`/`.exe`.
 */
object ChecksumsParser {

    private val lineRegex = Regex("""^\s*([0-9a-fA-F]{64})\s+\*?(.+?)\s*$""")
    private val whitespaceRegex = Regex("""\s+""")
    private val separatorRegex = Regex("""[ ._]+""")

    /** Convert a local installer name into the dot-separated name GitHub Releases publishes. */
    fun toGitHubAssetName(fileName: String): String {
        val base = extractBaseName(fileName)
        return whitespaceRegex.replace(base, ".")
    }

    /** Normalize case, URL-encoded spaces, and separator characters for fallback matching. */
    internal fun normalizeAssetKey(fileName: String): String {
        val base = extractBaseName(fileName)
            .replace("%20", " ", ignoreCase = true)
            .lowercase(java.util.Locale.ROOT)
        return separatorRegex.replace(base, ".")
    }

    /** Parse all valid entries into a map of basename -> lowercase 64-char SHA-256 hex. */
    fun parse(text: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val match = lineRegex.matchEntire(line) ?: continue
            val hash = match.groupValues[1].lowercase()
            val baseName = extractBaseName(match.groupValues[2])
            if (baseName.isNotEmpty()) {
                result[baseName] = hash
            }
        }
        return result
    }

    /**
     * Find the SHA-256 hex digest for [fileName].
     *
     * Prefers an exact basename match, then case-insensitive match, and finally matches after
     * collapsing spaces, dots, and underscores because GitHub Releases rewrites spaces to dots.
     */
    fun findHash(text: String, fileName: String): String? {
        val target = extractBaseName(fileName)
        if (target.isEmpty()) return null
        val entries = parse(text)
        entries[target]?.let { return it }
        entries.entries.firstOrNull { it.key.equals(target, ignoreCase = true) }?.value?.let { return it }
        val normalizedTarget = normalizeAssetKey(target)
        return entries.entries.firstOrNull { normalizeAssetKey(it.key) == normalizedTarget }?.value
    }

    private fun extractBaseName(rawName: String): String =
        rawName.trim().trim('"').replace('\\', '/').substringAfterLast('/')
}

/** Pure selection rules for GitHub Releases and their Windows installer assets. */
object GitHubReleaseSelector {

    /**
     * Pick the newest applicable release strictly newer than [currentVersion].
     *
     * Drafts are always skipped. When [includePrereleases] is false, both GitHub's `prerelease`
     * flag and SemVer pre-release tags (`-beta.1`, `-rc.1`) are excluded. Only releases that carry
     * at least one Windows `.msi` or `.exe` installer asset are eligible.
     */
    fun selectLatestRelease(
        releases: List<GitHubRelease>,
        currentVersion: String,
        includePrereleases: Boolean,
    ): GitHubRelease? {
        return releases
            .asSequence()
            .filter { !it.draft }
            .filter { it.tagName.isNotBlank() }
            .filter { release ->
                includePrereleases || (!release.prerelease && !VersionOrder.isPreRelease(release.tagName))
            }
            .filter { release ->
                val candidate = VersionOrder.normalize(release.tagName)
                !VersionOrder.sameRelease(candidate, currentVersion) &&
                    VersionOrder.newer(candidate, currentVersion)
            }
            .filter { selectInstallerAsset(it.assets) != null }
            .maxWithOrNull { a, b ->
                VersionOrder.compare(a.tagName, b.tagName)
            }
    }

    /**
     * Choose the best Windows installer asset from [assets].
     *
     * Prefers `.msi` over `.exe` because MSI performs an in-place Windows Installer upgrade via
     * the fixed `upgradeUuid`; falls back to `.exe` when no `.msi` is attached.
     */
    fun selectInstallerAsset(assets: List<GitHubAsset>): GitHubAsset? {
        val candidates = assets.filter { asset ->
            val lower = asset.name.trim().lowercase()
            asset.browserDownloadUrl.isNotBlank() &&
                (lower.endsWith(".msi") || lower.endsWith(".exe"))
        }
        if (candidates.isEmpty()) return null

        return candidates.maxWithOrNull(
            compareBy<GitHubAsset>(
                { if (it.name.endsWith(".msi", ignoreCase = true)) 2 else 1 },
                { scoreAssetName(it.name) },
                { it.size },
            ),
        )
    }

    /** Find the `checksums.sha256` (or equivalent SHA-256 sums) asset attached to a release. */
    fun selectChecksumsAsset(assets: List<GitHubAsset>): GitHubAsset? {
        val valid = assets.filter { it.browserDownloadUrl.isNotBlank() && it.name.isNotBlank() }
        return valid.firstOrNull { it.name.equals("checksums.sha256", ignoreCase = true) }
            ?: valid.firstOrNull { it.name.equals("sha256sums.txt", ignoreCase = true) }
            ?: valid.firstOrNull { it.name.endsWith(".sha256", ignoreCase = true) }
    }

    private fun scoreAssetName(name: String): Int {
        val lower = name.lowercase()
        var score = 0
        if ("lumen" in lower) score += 4
        if ("x64" in lower || "amd64" in lower || "win" in lower) score += 2
        if ("arm64" in lower) score -= 4
        return score
    }
}
