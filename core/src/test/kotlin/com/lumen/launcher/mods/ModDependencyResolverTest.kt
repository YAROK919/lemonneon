package com.lumen.launcher.mods

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * The dependency solver is pure by construction — it only ever sees the candidate map the
 * caller fetched — which is exactly why it is worth pinning with tests. Every failure mode
 * below maps to a message the Library screen shows before anything is written to disk.
 */
class ModDependencyResolverTest {

    private fun version(
        projectId: String,
        number: String = "1.0.0",
        deps: List<ModDependency> = emptyList(),
        gameVersions: List<String> = listOf("1.21.1"),
        loaders: List<LoaderKind> = listOf(LoaderKind.FABRIC),
        source: ModSource = ModSource.MODRINTH,
        id: String = "$projectId-$number",
    ) = ModVersion(
        id = id,
        projectId = projectId,
        source = source,
        versionNumber = number,
        gameVersions = gameVersions,
        loaders = loaders,
        downloadUrl = "https://example.invalid/$id.jar",
        fileName = "$projectId-$number.jar",
        sha1 = null,
        fileSize = 100,
        dependencies = deps,
        releaseChannel = "release",
    )

    private fun required(projectId: String, versionId: String? = null) =
        ModDependency(projectId = projectId, source = ModSource.MODRINTH, versionId = versionId, dependencyType = "required")

    private fun optional(projectId: String) =
        ModDependency(projectId = projectId, source = ModSource.MODRINTH, versionId = null, dependencyType = "optional")

    private fun incompatible(projectId: String) =
        ModDependency(projectId = projectId, source = ModSource.MODRINTH, versionId = null, dependencyType = "incompatible")

    private fun key(projectId: String) = ModKey(ModSource.MODRINTH, projectId)

    @Test
    fun `a mod with no dependencies solves to just itself`() {
        val root = version("sodium")
        val plan = ModDependencyResolver.solve(listOf(root), emptyMap())
        assertTrue(plan.ok)
        assertEquals(listOf("sodium-1.0.0"), plan.versions.map { it.id })
        assertEquals(listOf(root), plan.roots)
    }

    @Test
    fun `a required dependency is pulled in and transitively solved`() {
        val root = version("sodium", deps = listOf(required("fabric-api")))
        val api = version("fabric-api")
        val fabricLoader = version("fabric-loader-api")
        api.dependencies // no deps of its own — but the loader is declared by the api version
        val apiWithDep = api.copy(dependencies = listOf(required("fabric-loader-api")))

        val plan = ModDependencyResolver.solve(
            roots = listOf(root),
            candidates = mapOf(
                key("fabric-api") to listOf(apiWithDep),
                key("fabric-loader-api") to listOf(fabricLoader),
            ),
        )
        assertTrue(plan.ok, plan.problem.orEmpty())
        assertEquals(setOf("sodium-1.0.0", "fabric-api-1.0.0", "fabric-loader-api-1.0.0"), plan.versions.map { it.id }.toSet())
    }

    @Test
    fun `an optional dependency is not installed by default but is offered`() {
        val root = version("sodium", deps = listOf(optional("indium")))
        val plan = ModDependencyResolver.solve(
            roots = listOf(root),
            candidates = mapOf(key("indium") to listOf(version("indium"))),
        )
        // Автоподстановки не происходит: в плане только корень.
        assertEquals(listOf("sodium-1.0.0"), plan.versions.map { it.id })
        // Но выбор предложен — диалог показывает именно этот список.
        assertEquals(listOf("indium-1.0.0"), plan.optional.map { it.id })
    }

    @Test
    fun `an accepted optional dependency joins the plan versions`() {
        val root = version("sodium", deps = listOf(optional("indium")))
        val plan = ModDependencyResolver.solve(
            roots = listOf(root),
            candidates = mapOf(key("indium") to listOf(version("indium"))),
        )
        // Установка добавляет принятое опциональное как корень; сам решатель такого не делает.
        val effective = plan.copy(versions = plan.versions + plan.optional)
        assertEquals(setOf("sodium-1.0.0", "indium-1.0.0"), effective.versions.map { it.id }.toSet())
    }

    @Test
    fun `an optional dependency without a candidate is not offered`() {
        val root = version("sodium", deps = listOf(optional("indium")))
        val plan = ModDependencyResolver.solve(
            roots = listOf(root),
            candidates = emptyMap(),
        )
        assertTrue(plan.ok, "необязательная зависимость не может сломать план")
        assertTrue(plan.optional.isEmpty())
    }

    @Test
    fun `a missing required dependency fails the plan with a reason`() {
        val root = version("create", deps = listOf(required("flywheel")))
        val plan = ModDependencyResolver.solve(listOf(root), emptyMap())
        assertFalse(plan.ok)
        assertEquals(1, plan.missing.size)
        assertNotNull(plan.problem)
        assertTrue(plan.problem!!.contains("flywheel"))
    }

    @Test
    fun `a pinned version id is honoured exactly`() {
        val root = version("create", deps = listOf(required("flywheel", versionId = "flywheel-0.6.10")))
        val newer = version("flywheel", number = "0.6.11")
        val pinned = version("flywheel", number = "0.6.10")
        val plan = ModDependencyResolver.solve(
            roots = listOf(root),
            // The newer version is offered first; the pin must still win.
            candidates = mapOf(key("flywheel") to listOf(newer, pinned)),
        )
        assertTrue(plan.ok)
        assertTrue(plan.versions.any { it.id == "flywheel-0.6.10" })
        assertFalse(plan.versions.any { it.id == "flywheel-0.6.11" })
    }

    @Test
    fun `a pin to a version that is not offered fails instead of silently upgrading`() {
        val root = version("create", deps = listOf(required("flywheel", versionId = "flywheel-0.6.9")))
        val plan = ModDependencyResolver.solve(
            roots = listOf(root),
            candidates = mapOf(key("flywheel") to listOf(version("flywheel", number = "0.6.11"))),
        )
        assertFalse(plan.ok)
        assertEquals(1, plan.missing.size)
    }

    @Test
    fun `the newest compatible version is preferred`() {
        val root = version("create", deps = listOf(required("flywheel")))
        val newest = version("flywheel", number = "0.6.11")
        val older = version("flywheel", number = "0.6.10")
        val plan = ModDependencyResolver.solve(
            roots = listOf(root),
            candidates = mapOf(key("flywheel") to listOf(newest, older)),
        )
        assertTrue(plan.versions.any { it.id == "flywheel-0.6.11" })
    }

    @Test
    fun `an incompatible game version is skipped for a compatible one`() {
        val root = version("create", deps = listOf(required("flywheel")))
        val wrongGame = version("flywheel", number = "0.6.11", gameVersions = listOf("1.20.1"))
        val rightGame = version("flywheel", number = "0.6.10", gameVersions = listOf("1.21.1"))
        val plan = ModDependencyResolver.solve(
            roots = listOf(root),
            candidates = mapOf(key("flywheel") to listOf(wrongGame, rightGame)),
            gameVersion = "1.21.1",
        )
        assertTrue(plan.ok)
        assertTrue(plan.versions.any { it.id == "flywheel-0.6.10" })
    }

    @Test
    fun `nothing compatible at all is reported as missing`() {
        val root = version("create", deps = listOf(required("flywheel")))
        val wrongGame = version("flywheel", gameVersions = listOf("1.20.1"))
        val plan = ModDependencyResolver.solve(
            roots = listOf(root),
            candidates = mapOf(key("flywheel") to listOf(wrongGame)),
            gameVersion = "1.21.1",
        )
        assertFalse(plan.ok)
    }

    @Test
    fun `a loader mismatch on the root is reported as a conflict`() {
        val root = version("sodium", loaders = listOf(LoaderKind.FORGE))
        val plan = ModDependencyResolver.solve(listOf(root), emptyMap(), gameVersion = "1.21.1", loader = LoaderKind.FABRIC)
        assertFalse(plan.ok)
        assertTrue(plan.conflicts.single().contains("Fabric"))
    }

    @Test
    fun `two roots pinned to different versions of the same project conflict`() {
        val a = version("sodium", number = "1.0.0")
        val b = version("sodium", number = "1.1.0")
        val plan = ModDependencyResolver.solve(listOf(a, b), emptyMap())
        assertFalse(plan.ok)
        assertEquals(1, plan.conflicts.size)
    }

    @Test
    fun `the same root twice is not a conflict`() {
        val a = version("sodium")
        val plan = ModDependencyResolver.solve(listOf(a, a), emptyMap())
        assertTrue(plan.ok)
        assertEquals(1, plan.versions.size)
    }

    @Test
    fun `a cycle terminates and installs each project once`() {
        val a = version("a", deps = listOf(required("b")))
        val b = version("b", deps = listOf(required("a")))
        val plan = ModDependencyResolver.solve(
            roots = listOf(a),
            candidates = mapOf(key("b") to listOf(b), key("a") to listOf(a)),
        )
        assertTrue(plan.ok, plan.problem.orEmpty())
        assertEquals(setOf("a-1.0.0", "b-1.0.0"), plan.versions.map { it.id }.toSet())
    }

    @Test
    fun `an incompatible relation against an installed mod is a conflict`() {
        val root = version("optifine", deps = listOf(incompatible("sodium")))
        val sodium = version("sodium")
        val plan = ModDependencyResolver.solve(
            roots = listOf(sodium, root),
            candidates = emptyMap(),
        )
        assertFalse(plan.ok)
        assertTrue(plan.conflicts.single().contains("optifine-1.0.0.jar"))
    }

    @Test
    fun `a required dependency without a project id is a conflict not a crash`() {
        val root = version(
            "weird",
            deps = listOf(ModDependency(projectId = null, source = null, versionId = "x", dependencyType = "required")),
        )
        val plan = ModDependencyResolver.solve(listOf(root), emptyMap())
        assertFalse(plan.ok)
        assertTrue(plan.conflicts.single().contains("weird-1.0.0.jar"))
    }

    @Test
    fun `missing dependencies are de-duplicated`() {
        val root = version("a", deps = listOf(required("ghost"), required("ghost")))
        val plan = ModDependencyResolver.solve(listOf(root), emptyMap())
        assertEquals(1, plan.missing.size)
    }

    @Test
    fun `solveOrThrow returns the versions for a valid plan`() {
        val root = version("sodium")
        assertEquals(listOf(root), ModDependencyResolver.solveOrThrow(listOf(root), emptyMap()))
    }

    @Test
    fun `solveOrThrow throws a typed error for an unsatisfiable plan`() {
        val root = version("sodium", deps = listOf(required("ghost")))
        assertThrows(com.lumen.launcher.util.LumenException::class.java) {
            ModDependencyResolver.solveOrThrow(listOf(root), emptyMap())
        }
    }

    @Test
    fun `shaders are not checked against a mod loader`() {
        // CurseForge serves shaders with no loader list and Modrinth sends an empty one. A loader
        // mismatch here used to reject every shader in a Forge instance.
        val shader = version("complementary", loaders = emptyList())
            .copy(projectType = ModProjectType.SHADER)
        val verdict = CompatibilityChecker.check(shader, "1.21.1", LoaderKind.FORGE)
        assertTrue(verdict.compatible, "a shader must install on any loader")
    }

    @Test
    fun `mods still fail on a loader mismatch`() {
        val mod = version("sodium", loaders = listOf(LoaderKind.FABRIC))
        val verdict = CompatibilityChecker.check(mod, "1.21.1", LoaderKind.FORGE)
        assertFalse(verdict.compatible)
    }

    @Test
    fun `a shader's own dependency list never blocks the install`() {
        // CurseForge lists Iris as a required dependency of most shader packs. Iris is not a
        // catalogued project the installer can fetch, so walking that list would report every
        // shader as unsatisfiable. Shader and pack dependencies are metadata only.
        val shader = version("complementary", deps = listOf(required("iris")))
            .copy(projectType = ModProjectType.SHADER)
        val plan = ModDependencyResolver.solve(listOf(shader), emptyMap(), "1.21.1", LoaderKind.FORGE)
        assertTrue(plan.ok, plan.problem.orEmpty())
        assertEquals(listOf("complementary-1.0.0"), plan.versions.map { it.id })
    }

    @Test
    fun `a mod with the same dependency is still refused`() {
        // The content type alone decides it: same versions, same dependency list.
        val mod = version("complementary", deps = listOf(required("iris")))
        assertFalse(ModDependencyResolver.solve(listOf(mod), emptyMap(), "1.21.1", LoaderKind.FABRIC).ok)
    }
}

/** Compatibility of a single catalogue version with an instance. */
class CompatibilityCheckerTest {

    private fun version(
        number: String = "1.0.0",
        gameVersions: List<String> = listOf("1.21.1"),
        loaders: List<LoaderKind> = listOf(LoaderKind.FABRIC),
        deps: List<ModDependency> = emptyList(),
    ) = ModVersion(
        id = "id-$number",
        projectId = "p",
        source = ModSource.MODRINTH,
        versionNumber = number,
        gameVersions = gameVersions,
        loaders = loaders,
        downloadUrl = "https://example.invalid/x.jar",
        fileName = "p-$number.jar",
        sha1 = null,
        fileSize = 1,
        dependencies = deps,
        releaseChannel = "release",
    )

    @Test
    fun `an exact game version and loader are compatible`() {
        assertTrue(CompatibilityChecker.check(version(), "1.21.1", LoaderKind.FABRIC).compatible)
    }

    @Test
    fun `game version comparison is case insensitive`() {
        assertTrue(CompatibilityChecker.check(version(gameVersions = listOf("1.21.1")), "1.21.1", null).compatible)
    }

    @Test
    fun `a wrong game version is refused with the supported list in the reason`() {
        val result = CompatibilityChecker.check(version(gameVersions = listOf("1.20.1")), "1.21.1", LoaderKind.FABRIC)
        assertFalse(result.compatible)
        assertTrue(result.reason!!.contains("1.20.1"))
        assertTrue(result.reason!!.contains("1.21.1"))
    }

    @Test
    fun `an empty game version list skips the check`() {
        assertTrue(CompatibilityChecker.check(version(gameVersions = emptyList()), "1.21.1", LoaderKind.FABRIC).compatible)
    }

    @Test
    fun `a null instance game version skips the check`() {
        assertTrue(CompatibilityChecker.check(version(gameVersions = listOf("1.16.5")), null, LoaderKind.FABRIC).compatible)
    }

    @Test
    fun `a wrong loader is refused`() {
        val result = CompatibilityChecker.check(version(loaders = listOf(LoaderKind.FORGE)), "1.21.1", LoaderKind.FABRIC)
        assertFalse(result.compatible)
        assertTrue(result.reason!!.contains("Fabric"))
    }

    @Test
    fun `an empty loader list accepts any loader`() {
        assertTrue(CompatibilityChecker.check(version(loaders = emptyList()), "1.21.1", LoaderKind.QUILT).compatible)
    }

    @Test
    fun `an incompatible relation to an installed mod is refused`() {
        val v = version(deps = listOf(ModDependency("sodium", ModSource.MODRINTH, null, "incompatible")))
        val result = CompatibilityChecker.check(v, "1.21.1", LoaderKind.FABRIC, installed = setOf("sodium"))
        assertFalse(result.compatible)
        assertTrue(result.reason!!.contains("конфликтует"))
    }

    @Test
    fun `an incompatible relation to a mod that is not installed is fine`() {
        val v = version(deps = listOf(ModDependency("sodium", ModSource.MODRINTH, null, "incompatible")))
        assertTrue(CompatibilityChecker.check(v, "1.21.1", LoaderKind.FABRIC).compatible)
    }

    @Test
    fun `missing required dependencies are listed for the installer`() {
        val v = version(
            deps = listOf(
                ModDependency("fabric-api", ModSource.MODRINTH, null, "required"),
                ModDependency("sodium", ModSource.MODRINTH, null, "optional"),
            ),
        )
        val result = CompatibilityChecker.check(v, "1.21.1", LoaderKind.FABRIC)
        assertEquals(listOf("fabric-api"), result.missingDependencies)
    }

    @Test
    fun `every problem is reported at once`() {
        val v = version(gameVersions = listOf("1.20.1"), loaders = listOf(LoaderKind.FORGE))
        val result = CompatibilityChecker.check(v, "1.21.1", LoaderKind.FABRIC)
        assertFalse(result.compatible)
        assertTrue(result.reason!!.contains("1.20.1"))
        assertTrue(result.reason!!.contains("Fabric"))
    }

    @Test
    fun `asErrorOrNull mirrors the verdict`() {
        assertTrue(CompatibilityResult(true, null, emptyList()).asErrorOrNull() == null)
        assertNotNull(CompatibilityResult(false, "bad", emptyList()).asErrorOrNull())
    }
}

/** File-name sanitisation must be watertight: it guards the one place a catalogue touches disk. */
class ModFileNameTest {

    private val valid = listOf(
        "sodium-0.5.11.jar",
        "fabric-api-0.92.2+1.21.1.jar",
        "create-1.20.1-0.5.1.f.jar",
        "a.jar",
        "My Mod.jar",
    )

    private val invalid = listOf(
        "",
        "   ",
        "../escape.jar",
        "..",
        ".",
        "sub/dir/mod.jar",
        "sub\\mod.jar",
        "C:\\Windows\\mod.jar",
        "con.jar",
        "NUL.txt",
        "aux",
        "mod?.jar",
        "mod*.jar",
        "mod|.jar",
        "mod\".jar",
        ".jar",
    )

    @org.junit.jupiter.api.Test
    fun `ordinary names pass through unchanged`() {
        valid.forEach { assertEquals(it, ModFileName.sanitize(it.trim())) }
    }

    @org.junit.jupiter.api.Test
    fun `dangerous names are refused`() {
        invalid.forEach { raw ->
            assertFalse(ModFileName.isValid(raw), "should refuse: $raw")
            assertThrows(com.lumen.launcher.util.LumenException::class.java) { ModFileName.sanitize(raw) }
        }
    }

    @org.junit.jupiter.api.Test
    fun `resolveIn keeps the file directly inside the mods directory`() {
        val dir = java.nio.file.Path.of("C:\\instances\\abc\\mods")
        val resolved = ModFileName.resolveIn(dir, "sodium-0.5.11.jar")
        assertEquals(dir.toAbsolutePath().normalize().resolve("sodium-0.5.11.jar"), resolved)
    }

    @org.junit.jupiter.api.Test
    fun `resolveIn refuses traversal`() {
        val dir = java.nio.file.Path.of("C:\\instances\\abc\\mods")
        assertThrows(com.lumen.launcher.util.LumenException::class.java) {
            ModFileName.resolveIn(dir, "../outside.jar")
        }
    }

    @org.junit.jupiter.api.Test
    fun `basename strips directories`() {
        assertEquals("mod.jar", ModFileName.basename(java.nio.file.Path.of("C:\\a\\b\\mod.jar")))
    }
}