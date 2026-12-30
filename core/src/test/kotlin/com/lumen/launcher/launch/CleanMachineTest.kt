package com.lumen.launcher.launch

import com.lumen.launcher.auth.CredentialStore
import com.lumen.launcher.db.Database
import com.lumen.launcher.db.Queries
import com.lumen.launcher.mods.CURSEFORGE_CREDENTIAL_KEY
import com.lumen.launcher.mods.CurseForgeKeyMigration
import com.lumen.launcher.mods.LEGACY_CURSEFORGE_META_KEY
import com.lumen.launcher.servers.ServerList
import com.lumen.launcher.versions.ArgumentValue
import com.lumen.launcher.versions.MinecraftVersion
import com.lumen.launcher.versions.VersionArguments
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Files
import java.nio.file.Path

/**
 * Verifies clean-machine startup primitives under paths with Cyrillic characters and spaces.
 */
class CleanMachineTest {

    @Test
    fun `fresh sqlite db, server seeds, and curseforge migration work under cyrillic path with spaces`(@TempDir root: Path) {
        val cyrillicRoot = Files.createDirectories(root.resolve("Пользователь Тест").resolve("Lumen Data"))
        val dbPath = cyrillicRoot.resolve("lumen.db")

        Database.open(dbPath).use { db ->
            assertTrue(Files.isRegularFile(dbPath))

            // Curated public server list seeds cleanly on an empty database without network access.
            val servers = ServerList(db)
            val added = servers.ensureSeeds()
            assertTrue(added > 0, "Expected fallback public servers to be seeded on clean DB")
            assertTrue(servers.list().isNotEmpty())

            // One-time CurseForge key migration moves plaintext key into encrypted store and deletes legacy row.
            Queries.setMeta(db, LEGACY_CURSEFORGE_META_KEY, "legacy_cf_api_key_123456")
            val fakeEncryptedStore = object : CredentialStore {
                private val map = LinkedHashMap<String, String>()
                override fun save(key: String, secret: String) { map[key] = secret }
                override fun load(key: String): String? = map[key]
                override fun delete(key: String) { map.remove(key) }
                override fun canEncryptAtRest(): Boolean = true
                override fun isEncrypted(key: String): Boolean = map.containsKey(key)
            }
            val firstRun = CurseForgeKeyMigration(db, fakeEncryptedStore).run()
            assertEquals(CurseForgeKeyMigration.Outcome.MIGRATED, firstRun.outcome)
            assertEquals("legacy_cf_api_key_123456", fakeEncryptedStore.load(CURSEFORGE_CREDENTIAL_KEY))
            assertNull(Queries.getMeta(db, LEGACY_CURSEFORGE_META_KEY))

            // Second run is an idempotent no-op.
            val secondRun = CurseForgeKeyMigration(db, fakeEncryptedStore).run()
            assertEquals(CurseForgeKeyMigration.Outcome.ALREADY_MIGRATED, secondRun.outcome)
        }
    }

    @Test
    fun `manifest jvm placeholders expand properly with cyrillic paths and no duplicate classpath`() {
        val nativesDir = "C:\\Users\\Ярослав Тест\\AppData\\Roaming\\Lumen\\instances\\1-сборка\\natives"
        val libDir = "C:\\Users\\Ярослав Тест\\AppData\\Roaming\\Lumen\\libraries"
        val gameDir = "C:\\Users\\Ярослав Тест\\AppData\\Roaming\\Lumen\\instances\\1-сборка"
        val cp = "$libDir\\a.jar${File.pathSeparator}$libDir\\b.jar"

        val version = MinecraftVersion(
            id = "1.21.4",
            mainClass = "net.minecraft.client.main.Main",
            arguments = VersionArguments(
                jvm = listOf(
                    ArgumentValue(value = "-Djava.library.path=\${natives_directory}"),
                    ArgumentValue(value = "-Djna.tmpdir=\${natives_directory}"),
                    ArgumentValue(value = "-Dminecraft.launcher.brand=\${launcher_name}"),
                    ArgumentValue(value = "-cp"),
                    ArgumentValue(value = "\${classpath}"),
                ),
                game = listOf(
                    ArgumentValue(value = "--gameDir"),
                    ArgumentValue(value = "\${game_directory}"),
                ),
            ),
        )

        val ctx = CommandLineBuilder.LaunchContext(
            javaExecutable = "C:\\Users\\Ярослав Тест\\AppData\\Roaming\\Lumen\\runtime\\java-21\\bin\\javaw.exe",
            gameDir = gameDir,
            assetsDir = "C:\\Users\\Ярослав Тест\\AppData\\Roaming\\Lumen\\assets",
            assetIndex = "1.21",
            versionName = "1.21.4",
            versionType = "release",
            nativesDir = nativesDir,
            classpath = cp,
            libraryDirectory = libDir,
            gameJarPath = "C:\\Users\\Ярослав Тест\\AppData\\Roaming\\Lumen\\versions\\1.21.4\\1.21.4.jar",
            username = "Tester",
            uuid = "00000000-0000-0000-0000-000000000001",
            accessToken = "0",
            userType = "legacy",
        )

        val cmd = CommandLineBuilder.build(version, ctx)
        assertTrue("-Djava.library.path=$nativesDir" in cmd.arguments)
        assertTrue("-Djna.tmpdir=$nativesDir" in cmd.arguments)
        assertFalse(cmd.arguments.any { it.contains("\${natives_directory}") })
        assertFalse(cmd.arguments.any { it.contains("\${classpath}") })
        assertEquals(1, cmd.arguments.count { it == "-cp" }, "Classpath flag must appear exactly once")
        assertEquals(cp, cmd.arguments[cmd.arguments.indexOf("-cp") + 1])
        assertEquals(gameDir, cmd.arguments[cmd.arguments.indexOf("--gameDir") + 1])
    }
}
