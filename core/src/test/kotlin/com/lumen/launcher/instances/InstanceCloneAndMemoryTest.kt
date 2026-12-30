package com.lumen.launcher.instances

import com.lumen.launcher.content.ContentType
import com.lumen.launcher.content.InstalledContentService
import com.lumen.launcher.db.Database
import com.lumen.launcher.mods.LoaderKind
import com.lumen.launcher.util.Files2
import com.lumen.launcher.util.LumenException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException

class InstanceCloneAndMemoryTest {

    @Test
    fun `MemoryAdvisor detects physical RAM via MXBean and preserves 2 to 4 GB OS reserve across modpack sizes`() {
        val detectedMb = MemoryAdvisor.detectPhysicalRamMb()
        assertTrue(detectedMb >= 1024L, "Expected positive physical RAM in MiB, got $detectedMb")

        // 8 GiB PC: must always leave at least 2 GiB (2048 MiB) for Windows.
        for (mods in listOf(0, 20, 80, 220)) {
            val rec8 = MemoryAdvisor.recommend(totalPhysicalMb = 8192L, modCount = mods)
            assertTrue(8192L - rec8.maxRecommendedMb >= 2048L, "8 GiB PC must keep >= 2 GiB reserve (got ${rec8.maxRecommendedMb})")
            assertTrue(rec8.minRecommendedMb <= rec8.optimalMb && rec8.optimalMb <= rec8.maxRecommendedMb)
            assertEquals(0, rec8.optimalMb % 512)
        }

        // 16 GiB PC: leaves 4 GiB (4096 MiB) for OS and scales up with mod count.
        val vanilla16 = MemoryAdvisor.recommend(totalPhysicalMb = 16_384L, modCount = 0)
        val medium16 = MemoryAdvisor.recommend(totalPhysicalMb = 16_384L, modCount = 65)
        val heavy16 = MemoryAdvisor.recommend(totalPhysicalMb = 16_384L, modCount = 240)
        assertTrue(16_384L - heavy16.maxRecommendedMb >= 4096L, "16 GiB PC must keep >= 4 GiB OS reserve")
        assertTrue(vanilla16.optimalMb < medium16.optimalMb)
        assertTrue(medium16.optimalMb < heavy16.optimalMb)
        assertEquals("2–4", vanilla16.zoneGbRangeText)
        assertEquals("8–12", heavy16.zoneGbRangeText)

        // 4 GiB low-RAM PC: still leaves 2 GiB for OS and stays >= 1 GiB.
        val low4 = MemoryAdvisor.recommend(totalPhysicalMb = 4096L, modCount = 40)
        assertEquals(2048, low4.maxRecommendedMb)
        assertTrue(4096L - low4.maxRecommendedMb >= 2048L)
    }

    @Test
    fun `JvmPresets detects presets and safely falls back from ZGC to G1GC on Java older than 21`() {
        assertEquals(JvmPreset.STANDARD, JvmPresets.detect(emptyList()))
        assertEquals(JvmPreset.AIKAR_G1GC, JvmPresets.detect(JvmPresets.AIKAR_FLAGS))
        assertEquals(JvmPreset.ZGC, JvmPresets.detect(JvmPresets.ZGC_FLAGS))

        val zgcOnJava21 = JvmPresets.applyPreset(JvmPreset.ZGC, listOf("-Dcustom.prop=1"), javaMajor = 21)
        assertFalse(zgcOnJava21.fellBackFromZgc)
        assertEquals(JvmPreset.ZGC, zgcOnJava21.effectivePreset)
        assertTrue("-XX:+UseZGC" in zgcOnJava21.jvmArgs)
        assertTrue("-Dcustom.prop=1" in zgcOnJava21.jvmArgs)

        val zgcOnJava17 = JvmPresets.applyPreset(JvmPreset.ZGC, listOf("-Dcustom.prop=1"), javaMajor = 17)
        assertTrue(zgcOnJava17.fellBackFromZgc)
        assertEquals(JvmPreset.AIKAR_G1GC, zgcOnJava17.effectivePreset)
        assertFalse(JvmPresets.usesZgc(zgcOnJava17.jvmArgs))
        assertTrue("-XX:+UseG1GC" in zgcOnJava17.jvmArgs)
        assertTrue("-Dcustom.prop=1" in zgcOnJava17.jvmArgs)

        val launchFallback = JvmPresets.resolveForLaunch(JvmPresets.ZGC_FLAGS, actualJavaMajor = 8)
        assertTrue(launchFallback.fellBackFromZgc)
        assertEquals(JvmPreset.AIKAR_G1GC, launchFallback.effectivePreset)
        assertFalse(JvmPresets.usesZgc(launchFallback.jvmArgs))

        // Applying a preset must strip conflicting non-preset GC flags (such as UseParallelGC).
        val stripOtherGc = JvmPresets.applyPreset(
            JvmPreset.AIKAR_G1GC,
            listOf("-XX:+UseParallelGC", "-Dkeep.me=true"),
            javaMajor = 21,
        )
        assertFalse("-XX:+UseParallelGC" in stripOtherGc.jvmArgs)
        assertTrue("-XX:+UseG1GC" in stripOtherGc.jvmArgs)
        assertTrue("-Dkeep.me=true" in stripOtherGc.jvmArgs)

        assertEquals(8, JvmPresets.inferJavaMajor("1.16.5"))
        assertEquals(16, JvmPresets.inferJavaMajor("1.17.1"))
        assertEquals(17, JvmPresets.inferJavaMajor("1.20.4"))
        assertEquals(21, JvmPresets.inferJavaMajor("1.20.5"))
        assertEquals(21, JvmPresets.inferJavaMajor("1.21.4"))
        assertEquals(17, JvmPresets.inferJavaMajor("1.21.4", Path.of("C:\\Program Files\\Eclipse Adoptium\\jdk-17.0.11\\bin\\javaw.exe")))
    }

    @Test
    fun `cloneInstance skips saves by default, copies saves when opted in, skips symlinks and junctions, and cleans up on cancel`(@TempDir dir: Path) {
        val instancesRoot = Files.createDirectories(dir.resolve("instances"))
        val externalSecretDir = Files.createDirectories(dir.resolve("external-secret"))
        Files.writeString(externalSecretDir.resolve("secret.txt"), "do-not-copy")

        val db = Database.openInMemory()
        try {
            val service = InstanceService(db = db, instancesRoot = instancesRoot)
            val contentService = InstalledContentService(db)
            val original = service.create(
                InstanceDraft(
                    name = "Main Fabric",
                    versionId = "fabric-loader-0.16.9-1.21.4",
                    loaderKind = LoaderKind.FABRIC,
                    loaderVersion = "0.16.9",
                    memoryMb = 6144,
                    jvmArgs = JvmPresets.AIKAR_FLAGS,
                ),
            )

            Files.writeString(original.gameDir.resolve("mods").resolve("sodium.jar"), "sodium-bytes")
            Files.writeString(original.gameDir.resolve("shaderpacks").resolve("complementary.zip"), "shader-bytes")
            Files.writeString(original.gameDir.resolve("resourcepacks").resolve("staytrue.zip"), "pack-bytes")
            val worldDir = Files.createDirectories(original.gameDir.resolve("saves").resolve("SurvivalWorld"))
            Files.writeString(worldDir.resolve("level.dat"), "world-nbt-bytes")

            contentService.record(original, ContentType.MOD, "sodium.jar", "Sodium", "AANobbMI", "0.6.0", "MODRINTH")
            contentService.record(original, ContentType.SHADER, "complementary.zip", "Complementary", "HVnmMxH1", "5.4", "MODRINTH")
            contentService.record(original, ContentType.DATAPACK, "pack.zip", "Terralith", "dp1", "1.0", "MODRINTH", worldName = "SurvivalWorld")

            // Create an NTFS junction inside config/ pointing outside the instance (works without admin rights on Windows).
            val junctionPath = original.gameDir.resolve("config").resolve("linked-external")
            val mklinkProc = runCatching {
                ProcessBuilder("cmd.exe", "/c", "mklink", "/J", junctionPath.toString(), externalSecretDir.toString())
                    .redirectErrorStream(true)
                    .start()
                    .also { it.waitFor(5, TimeUnit.SECONDS) }
            }.getOrNull()
            val junctionCreated = mklinkProc?.exitValue() == 0 && Files.exists(junctionPath, LinkOption.NOFOLLOW_LINKS)

            // Also attempt a file symbolic link when Developer Mode allows it.
            val fileSymlink = original.gameDir.resolve("config").resolve("secret-link.txt")
            val symlinkCreated = runCatching {
                Files.createSymbolicLink(fileSymlink, externalSecretDir.resolve("secret.txt"))
                true
            }.getOrDefault(false)

            try {
                // 1) Default clone (includeSaves = false): worlds and symlinks/junctions are skipped.
                val cloneWithoutSaves = service.cloneInstance(original, "Main Fabric (copy)", includeSaves = false)
                assertNotEquals(original.id, cloneWithoutSaves.id)
                assertNotEquals(original.gameDir, cloneWithoutSaves.gameDir)
                assertTrue(Files.isRegularFile(cloneWithoutSaves.gameDir.resolve("mods").resolve("sodium.jar")))
                assertTrue(Files.isRegularFile(cloneWithoutSaves.gameDir.resolve("shaderpacks").resolve("complementary.zip")))
                assertTrue(Files.isRegularFile(cloneWithoutSaves.gameDir.resolve("resourcepacks").resolve("staytrue.zip")))
                assertTrue(Files.isDirectory(cloneWithoutSaves.gameDir.resolve("saves")))
                assertFalse(Files.exists(cloneWithoutSaves.gameDir.resolve("saves").resolve("SurvivalWorld")))
                if (junctionCreated) {
                    assertFalse(
                        Files.exists(cloneWithoutSaves.gameDir.resolve("config").resolve("linked-external"), LinkOption.NOFOLLOW_LINKS),
                        "NTFS junction must be skipped during instance cloning",
                    )
                    // safeDirSizeBytes must also skip NTFS junctions and never count external secret files.
                    assertEquals(0L, service.safeDirSizeBytes(original.gameDir.resolve("config")))
                }
                if (symlinkCreated) {
                    assertFalse(
                        Files.exists(cloneWithoutSaves.gameDir.resolve("config").resolve("secret-link.txt"), LinkOption.NOFOLLOW_LINKS),
                        "File symlink must be skipped during instance cloning",
                    )
                }
                val clonedSnap = InstanceConfigSchema.read(cloneWithoutSaves)
                assertEquals(cloneWithoutSaves.id, clonedSnap?.id)
                assertEquals("Main Fabric (copy)", clonedSnap?.name)
                // Datapacks tied to saves/ must not linger in DB when saves/ was excluded.
                assertTrue(contentService.load(cloneWithoutSaves, ContentType.DATAPACK).isEmpty())

                // 2) Clone with includeSaves = true: world folder IS copied.
                val cloneWithSaves = service.cloneInstance(original, "Main Fabric (with worlds)", includeSaves = true)
                assertTrue(Files.isRegularFile(cloneWithSaves.gameDir.resolve("saves").resolve("SurvivalWorld").resolve("level.dat")))

                // 3) Cancellation mid-copy leaves zero partial folders and zero orphan DB rows.
                val dirsBeforeCancel = Files2.listDir(instancesRoot).map { it.fileName.toString() }.toSet()
                val countBeforeCancel = service.list().size
                var copiedSoFar = 0
                assertThrows(CancellationException::class.java) {
                    service.cloneInstance(
                        instance = original,
                        newName = "Cancelled Copy",
                        includeSaves = true,
                        checkCancelled = {
                            if (copiedSoFar >= 2) throw CancellationException("User cancelled clone")
                        },
                        onProgress = { count -> copiedSoFar = count },
                    )
                }
                val dirsAfterCancel = Files2.listDir(instancesRoot).map { it.fileName.toString() }.toSet()
                assertEquals(dirsBeforeCancel, dirsAfterCancel, "No .part or partial clone directory may remain after cancellation")
                assertEquals(countBeforeCancel, service.list().size, "No orphan DB row may remain after cancellation")

                // 4) Boundary validation rejects cloning an instance outside instancesRoot or duplicate names.
                assertThrows(LumenException::class.java) {
                    service.cloneInstance(original, "Main Fabric")
                }
                val escapedInstance = original.copy(gameDir = dir.resolve("outside-instance"))
                assertThrows(LumenException::class.java) {
                    service.cloneInstance(escapedInstance, "Escaped Copy")
                }
            } finally {
                // Remove junction/symlink link entries only (never delete externalSecretDir contents via junction).
                if (junctionCreated) runCatching { Files.deleteIfExists(junctionPath) }
                if (symlinkCreated) runCatching { Files.deleteIfExists(fileSymlink) }
            }
        } finally {
            db.close()
        }
    }
}
