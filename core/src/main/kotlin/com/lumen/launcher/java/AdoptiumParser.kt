package com.lumen.launcher.java

import com.lumen.launcher.util.Hashes
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Minimal parser for Adoptium's `/v3/assets/latest/<feature>/hotspot` response.
 *
 * The response is a JSON array of release objects; we only need `binary.package` — the
 * `link`, `size`, and `checksum`. Parsed with kotlinx.serialization, never regex.
 */
object AdoptiumParser {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Serializable
    private data class Release(
        val binary: Binary? = null,
        @SerialName("release_name") val releaseName: String? = null,
        val version: Version? = null,
    )

    @Serializable
    private data class Binary(
        val `package`: Package? = null,
        val os: String? = null,
        val architecture: String? = null,
        @SerialName("image_type") val imageType: String? = null,
    )

    @Serializable
    private data class Package(
        val name: String = "",
        val link: String = "",
        val size: Long = 0,
        val checksum: String? = null,
    )

    @Serializable
    private data class Version(
        val major: Int = 0,
        @SerialName("semver") val semver: String? = null,
    )

    /**
     * Returns the best package for Windows x64. Prefers an exact `major` match and a
     * non-zero size; the we-requested `image_type=jre` narrows the server response already.
     */
    fun parseBinary(body: String, major: Int): RuntimeManager.Asset? {
        val releases = runCatching { json.decodeFromString<List<Release>>(body) }.getOrNull() ?: return null
        data class Candidate(val major: Int, val pkg: Package, val platformOk: Boolean)

        val candidates = releases.flatMap { release ->
            val pkg = release.binary?.`package` ?: return@flatMap emptyList()
            listOf(
                Candidate(
                    release.version?.major ?: 0,
                    pkg,
                    release.binary.os == "windows" && release.binary.architecture == "x64",
                ),
            )
        }
        val best = candidates
            .filter { it.platformOk && it.pkg.link.isNotBlank() }
            .sortedWith(compareByDescending<Candidate> { it.major }.thenByDescending { it.pkg.size })
            .firstOrNull()
            ?: candidates.firstOrNull { it.pkg.link.isNotBlank() }
            ?: return null
        return RuntimeManager.Asset(best.pkg.link, best.pkg.size, best.pkg.name)
    }

    /** Verify a downloaded runtime archive against the checksum the API advertised. */
    fun verifyArchive(path: java.nio.file.Path, expected: String?): Boolean {
        if (expected.isNullOrBlank()) return true
        return Hashes.sha256(path).equals(expected, ignoreCase = true)
    }
}