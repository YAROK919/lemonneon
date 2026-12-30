package com.lumen.launcher.launch

import com.lumen.launcher.version.BuildInfo
import com.lumen.launcher.versions.ArgumentValue
import com.lumen.launcher.versions.MinecraftVersion
import com.lumen.launcher.versions.RuleEvaluator.Environment
import com.lumen.launcher.versions.VersionArguments
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

class LaunchTest {

    @TempDir
    lateinit var tempDir: Path

    private fun context(
        jvmArgs: List<String> = emptyList(),
        gameArgs: List<String> = emptyList(),
        isLegacy: Boolean = false,
        memoryMb: Int = 4096,
    ) = CommandLineBuilder.LaunchContext(
        javaExecutable = "C:\\java\\bin\\java.exe",
        gameDir = "C:\\instances\\test",
        assetsDir = "C:\\lumen\\assets",
        assetIndex = "1.21",
        versionName = "1.21",
        versionType = "release",
        nativesDir = "C:\\instances\\test\\natives",
        classpath = "C:\\a.jar${File.pathSeparator}C:\\b.jar",
        libraryDirectory = "C:\\lumen\\libraries",
        gameJarPath = "C:\\lumen\\versions\\1.21\\client.jar",
        username = "Steve",
        uuid = "00000000-0000-0000-0000-000000000001",
        accessToken = "secret-token",
        userType = "msa",
        xuid = "xuid-1",
        memoryMb = memoryMb,
        jvmArgs = jvmArgs,
        gameArgs = gameArgs,
        isLegacy = isLegacy,
    )

    private fun modernVersion() = MinecraftVersion(
        id = "1.21",
        mainClass = "net.minecraft.client.main.Main",
        arguments = VersionArguments(
            jvm = listOf(ArgumentValue(value = "-Dmanifest.flag=1")),
            game = listOf(
                ArgumentValue(value = "--username \${auth_player_name}"),
                ArgumentValue(value = "--uuid \${auth_uuid}"),
                ArgumentValue(value = "--accessToken \${auth_access_token}"),
                ArgumentValue(value = "--classpath \${classpath}"),
                ArgumentValue(value = "--natives \${natives_directory}"),
                ArgumentValue(value = "--unknown \${some_future_placeholder}"),
            ),
        ),
    )

    @Test
    fun `memory flags use the requested setting`() {
        val command = CommandLineBuilder.build(modernVersion(), context(memoryMb = 4096))
        assertEquals("-Xmx4096M", command.arguments[0])
        assertEquals("-Xms512M", command.arguments[1])
    }

    @Test
    fun `launcher brand flags are present`() {
        val command = CommandLineBuilder.build(modernVersion(), context())
        assertTrue("-Dminecraft.launcher.brand=Lumen" in command.arguments)
        // The default comes from the build stamp; asserting a literal here let the test rot for
        // two releases while the launcher reported something else.
        assertTrue("-Dminecraft.launcher.version=${BuildInfo.APP_VERSION}" in command.arguments)
    }

    @Test
    fun `instance jvm args come after manifest args`() {
        val command = CommandLineBuilder.build(modernVersion(), context(jvmArgs = listOf("-Dcustom=1")))
        val manifest = command.arguments.indexOf("-Dmanifest.flag=1")
        val custom = command.arguments.indexOf("-Dcustom=1")
        val cp = command.arguments.indexOf("-cp")
        assertTrue(manifest >= 0 && custom >= 0 && cp >= 0)
        assertTrue(manifest < custom)
        assertTrue(custom < cp)
    }

    @Test
    fun `classpath is joined with the platform separator`() {
        val command = CommandLineBuilder.build(modernVersion(), context())
        val cp = command.arguments.indexOf("-cp")
        assertEquals("C:\\a.jar${File.pathSeparator}C:\\b.jar", command.arguments[cp + 1])
        assertTrue("--classpath C:\\a.jar${File.pathSeparator}C:\\b.jar" in command.arguments)
    }

    @Test
    fun `legacy versions emit java library path`() {
        val legacy = MinecraftVersion(
            id = "1.7.10",
            mainClass = "net.minecraft.client.main.Main",
            minecraftArguments = "--username \${auth_player_name} --version \${version_name}",
        )
        val command = CommandLineBuilder.build(legacy, context(isLegacy = true))
        assertTrue("-Djava.library.path=C:\\instances\\test\\natives" in command.arguments)
        val args = command.arguments
        assertTrue(
            args.indexOf("-Djava.library.path=C:\\instances\\test\\natives") < args.indexOf("-cp"),
        )
        // Legacy arguments are passed as separate argv entries, exactly like vanilla does.
        assertEquals("Steve", args[args.indexOf("--username") + 1])
        assertEquals("1.21", args[args.indexOf("--version") + 1])
    }

    @Test
    fun `placeholders substitute and unknown placeholders stay intact`() {
        val command = CommandLineBuilder.build(modernVersion(), context())
        assertTrue("--username Steve" in command.arguments)
        assertTrue("--uuid 00000000-0000-0000-0000-000000000001" in command.arguments)
        assertTrue("--accessToken secret-token" in command.arguments)
        assertTrue("--unknown \${some_future_placeholder}" in command.arguments)
    }

    @Test
    fun `legacy minecraftArguments string is split into arguments`() {
        val legacy = MinecraftVersion(
            id = "1.6.4",
            mainClass = "net.minecraft.client.main.Main",
            minecraftArguments = "--username \${auth_player_name}  --version   \${version_name} --dir \${game_directory}",
        )
        val command = CommandLineBuilder.build(legacy, context(isLegacy = true))
        val args = command.arguments
        assertEquals("Steve", args[args.indexOf("--username") + 1])
        assertEquals("1.21", args[args.indexOf("--version") + 1])
        assertEquals("C:\\instances\\test", args[args.indexOf("--dir") + 1])
        assertFalse(args.any { it.isBlank() })
    }

    private fun crashFile(name: String, text: String): Path {
        val file = tempDir.resolve(name)
        Files.writeString(file, text, StandardCharsets.UTF_8)
        return file
    }

    @Test
    fun `classify detects every crash kind`() {
        assertEquals(CrashKind.JAVA_VERSION, CrashReport.classify(crashFile("v.txt", "java.lang.UnsupportedClassVersionError: bad major")))
        assertEquals(CrashKind.MOD_CONFLICT, CrashReport.classify(crashFile("m.txt", "Missing or unsupported mandatory dependencies")))
        assertEquals(CrashKind.MOD_CONFLICT, CrashReport.classify(crashFile("m2.txt", "Incompatible mod set detected")))
        assertEquals(CrashKind.OUT_OF_MEMORY, CrashReport.classify(crashFile("oom.txt", "java.lang.OutOfMemoryError: Java heap space")))
        assertEquals(CrashKind.GRAPHICS_DRIVER, CrashReport.classify(crashFile("gl.txt", "GLFW error 65542: WGL")))
        assertEquals(CrashKind.GRAPHICS_DRIVER, CrashReport.classify(crashFile("gl2.txt", "OpenGL is not supported")))
        assertEquals(CrashKind.GRAPHICS_DRIVER, CrashReport.classify(crashFile("gl3.txt", "Pixel format not accelerated")))
        assertEquals(CrashKind.MISSING_LIBRARY, CrashReport.classify(crashFile("lib.txt", "java.lang.NoClassDefFoundError: lwjgl")))
        assertEquals(CrashKind.MISSING_LIBRARY, CrashReport.classify(crashFile("lib2.txt", "java.lang.ClassNotFoundException: mod.X")))
        assertEquals(CrashKind.UNKNOWN, CrashReport.classify(crashFile("u.txt", "nothing interesting here")))
    }

    @Test
    fun `classify is case insensitive`() {
        assertEquals(
            CrashKind.OUT_OF_MEMORY,
            CrashReport.classify(crashFile("oom2.txt", "JAVA.LANG.OUTOFMEMORYERROR: heap")),
        )
    }

    @Test
    fun `readTail returns the last 400 lines in order`() {
        val file = tempDir.resolve("long.log")
        val expected = (101..500).map { "line-$it" }
        Files.write(
            file,
            ((1..500).map { "line-$it" }).joinToString("\n").toByteArray(StandardCharsets.UTF_8),
        )
        assertEquals(expected, CrashReport.readTail(file, 400))
    }

    @Test
    fun `support bundle caps the length`() {
        val file = crashFile("huge.log", (1..50_000).joinToString("\n") { "x".repeat(20) })
        val bundle = CrashReport.supportBundle(file, 120_000)
        assertTrue(bundle.length <= 120_000)
        assertTrue(bundle.startsWith("Lumen Launcher"))
        assertTrue(bundle.contains("Тип ошибки:"))
    }
}
