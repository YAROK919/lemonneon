package com.lumen.launcher.version

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

/**
 * Guards the single source of truth for the release number.
 *
 * The 1.0.3 release was assembled from four literals in three files, and only a manual
 * `rg "1\.0\.3"` before tagging kept them in step. These tests fail the build instead:
 * [BuildInfo] is generated from `gradle/libs.versions.toml`, so if the catalog and the runtime
 * stamp ever disagree, `:core:test` says so.
 */
class VersionTest {

    private val semanticVersion = Regex("""\d+\.\d+\.\d+""")

    @Test
    fun `app version is a semantic version`() {
        assertTrue(
            semanticVersion.matches(BuildInfo.APP_VERSION),
            "APP_VERSION must be MAJOR.MINOR.PATCH, was '${BuildInfo.APP_VERSION}'",
        )
    }

    @Test
    fun `file version is the app version with a fourth field`() {
        // jpackage rejects a three-part --app-version on Windows; the fourth field is the one
        // difference the installer format forces on us.
        assertEquals("${BuildInfo.APP_VERSION}.0", BuildInfo.FILE_VERSION)
    }

    @Test
    fun `build info agrees with the version catalog`() {
        // Gradle runs tests with the project directory as the working directory, so the catalog
        // is one level up. An IDE run with another working directory skips instead of failing:
        // the guard matters in CI, where the path is known.
        val catalog = Path.of("..", "gradle", "libs.versions.toml").toAbsolutePath().normalize()
        assumeTrue(
            Files.isRegularFile(catalog),
            "Version catalog not reachable from ${Path.of("").toAbsolutePath()}; skipping the cross-check",
        )

        val declared = Files.readAllLines(catalog)
            .asSequence()
            .map { it.trim() }
            .firstOrNull { it.startsWith("lumen") && it.contains('=') }
            ?.substringAfter('=')
            ?.trim()
            ?.trim('"')

        assertEquals(declared, BuildInfo.APP_VERSION, "libs.versions.toml and BuildInfo disagree")
    }
}
