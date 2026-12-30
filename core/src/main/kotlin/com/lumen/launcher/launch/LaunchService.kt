package com.lumen.launcher.launch

import com.lumen.launcher.db.Db
import com.lumen.launcher.db.LaunchRun
import com.lumen.launcher.db.Queries
import com.lumen.launcher.util.ErrorCode
import com.lumen.launcher.util.Files2
import com.lumen.launcher.util.RecoveryAction
import com.lumen.launcher.util.SensitiveDataRedactor
import com.lumen.launcher.util.lumenError
import com.lumen.launcher.version.BuildInfo
import com.lumen.launcher.versions.MinecraftVersion
import com.lumen.launcher.versions.RuleEvaluator.Environment
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.time.Instant
import java.util.UUID

/** Credentials passed to Minecraft on the command line. Never persisted by this package. */
data class LaunchAccount(
    val username: String,
    val uuid: String,
    val accessToken: String,
    val userType: String,
    val xuid: String,
)

/** Everything the launcher already knows about one instance and version. */
data class LaunchRequest(
    val instanceId: Long,
    val instanceName: String,
    val gameDir: Path,
    val version: MinecraftVersion,
    val classpathJars: List<Path>,
    val clientJar: Path,
    val assetsRoot: Path,
    val assetIndexName: String,
    val libraryRoot: Path,
    val javaExecutable: Path,
    val account: LaunchAccount,
    val memoryMb: Int,
    val jvmArgs: List<String>,
    val gameArgs: List<String>,
    val windowWidth: Int?,
    val windowHeight: Int?,
    val loaderMarkers: List<String> = emptyList(),
)

/** A fully assembled command, ready to be spawned. No downloads happen here. */
data class PreparedLaunch(
    val command: CommandLineBuilder.Command,
    val nativesDir: Path,
    val missingNatives: NativesExtractor.NativesExtraction,
)

/**
 * Wires the version model, command-line builder, native extractor and process spawner
 * together.
 *
 * Deliberately synchronous: the caller decides which dispatcher to use (normally
 * `Dispatchers.IO`). This service never resolves or downloads a version — it consumes the
 * already-resolved [MinecraftVersion] and classpath paths from the caller.
 */
class LaunchService(
    private val launcherName: String = "Lumen",
    private val launcherVersion: String = BuildInfo.APP_VERSION,
    private val gameLauncher: GameLauncher = GameLauncher(),
) {

    /** Create the directories Minecraft expects inside an instance, idempotently. */
    fun createInstanceDirs(gameDir: Path) {
        listOf(
            gameDir,
            gameDir.resolve("natives"),
            gameDir.resolve("logs"),
            gameDir.resolve("crash-reports"),
            gameDir.resolve("saves"),
            gameDir.resolve("mods"),
            gameDir.resolve("config"),
            gameDir.resolve("resourcepacks"),
            gameDir.resolve("shaderpacks"),
        ).forEach(Files2::ensureDir)
    }

    /**
     * Extract natives and assemble the final argument list.
     *
     * Missing native jars are reported in [PreparedLaunch.missingNatives] — the caller is
     * expected to download them and call [prepare] again before [launch].
     */
    fun prepare(request: LaunchRequest): PreparedLaunch {
        createInstanceDirs(request.gameDir)
        val nativesDir = request.gameDir.resolve("natives").normalize()
        val env = Environment.current()
        val extraction = NativesExtractor.extract(
            libraries = request.version.libraries,
            libraryRoot = request.libraryRoot,
            nativesDir = nativesDir,
            env = env,
        )

        val classpath = buildList {
            addAll(request.classpathJars.map(Path::toString))
            add(request.clientJar.toString())
        }.joinToString(File.pathSeparator)

        val version = request.version
        val ctx = CommandLineBuilder.LaunchContext(
            javaExecutable = request.javaExecutable.toString(),
            gameDir = request.gameDir.toString(),
            assetsDir = request.assetsRoot.toString(),
            assetIndex = request.assetIndexName,
            versionName = version.id,
            versionType = version.type ?: "release",
            nativesDir = nativesDir.toString(),
            classpath = classpath,
            libraryDirectory = request.libraryRoot.toString(),
            gameJarPath = request.clientJar.toString(),
            username = request.account.username,
            uuid = request.account.uuid,
            accessToken = request.account.accessToken,
            userType = request.account.userType.ifBlank { "msa" },
            xuid = request.account.xuid,
            memoryMb = request.memoryMb,
            jvmArgs = request.jvmArgs,
            gameArgs = request.gameArgs,
            windowWidth = request.windowWidth,
            windowHeight = request.windowHeight,
            features = loaderFeatures(request.loaderMarkers) + env.features,
            launcherName = launcherName,
            launcherVersion = launcherVersion,
            isLegacy = version.arguments == null,
        )

        return PreparedLaunch(CommandLineBuilder.build(version, ctx), nativesDir, extraction)
    }

    /**
     * Prepare, write the exact command to `launch-command.log` (for support requests), and
     * spawn the game. Nothing is thrown on a non-zero exit: observe [GameLaunch.process].
     */
    fun launch(request: LaunchRequest): GameLaunch {
        if (!Files2.isFile(request.clientJar)) {
            throw lumenError(
                ErrorCode.NOT_FOUND,
                "Не найден клиентский JAR: ${request.clientJar}",
                RecoveryAction.Retry,
            )
        }
        val prepared = prepare(request)
        val logDir = request.gameDir.resolve("logs")
        val commandLog = logDir.resolve("launch-command.log")
        writeCommandLog(commandLog, prepared.command, request)

        val gameLog = logDir.resolve("game-${Instant.now().epochSecond}-${uuidSuffix()}.log")
        return gameLauncher.start(request.javaExecutable, prepared.command, request.gameDir, gameLog)
    }

    /**
     * Await process exit and persist the completed session (including exit code 0) into SQLite.
     *
     * Recording unconditionally fixes the lost playtime bug where clean exits were skipped and
     * zeroed-out start timestamps produced 0 ms rows.
     */
    suspend fun awaitAndRecord(
        db: Db?,
        request: LaunchRequest,
        launch: GameLaunch,
        loaderKind: String? = null,
    ): LaunchRun {
        val exitCode = launch.awaitExit()
        val finishedAt = System.currentTimeMillis()
        val durationMs = PlaytimeCalculator.sessionDurationMs(launch.startedAt, finishedAt)
        val run = LaunchRun(
            instanceId = request.instanceId,
            instanceName = request.instanceName,
            versionId = request.version.id,
            loaderKind = loaderKind,
            logPath = launch.logFile.toString(),
            exitCode = exitCode,
            startedAt = launch.startedAt,
            finishedAt = finishedAt,
            durationMs = durationMs,
        )
        if (db != null) {
            runCatching { Queries.insertLaunchRun(db, run) }
        }
        return run
    }

    private fun writeCommandLog(log: Path, command: CommandLineBuilder.Command, request: LaunchRequest) {
        Files2.ensureParent(log)
        val redacted = command.arguments.map { arg ->
            if (request.account.accessToken.isNotEmpty() && arg.contains(request.account.accessToken)) {
                arg.replace(request.account.accessToken, "<redacted>")
            } else arg
        }
        val text = SensitiveDataRedactor.redact(
            "# ${Instant.now()} | ${request.instanceName} (${request.instanceId})\n" +
                CommandLineBuilder.Command(command.executable, redacted).asList.joinToString(" ") + "\n",
            extraSecrets = listOf(request.account.accessToken),
        )
        val part = Files2.partFile(log)
        Files.write(
            part,
            text.toByteArray(StandardCharsets.UTF_8),
            StandardOpenOption.CREATE,
            StandardOpenOption.TRUNCATE_EXISTING,
        )
        Files2.atomicMove(part, log)
    }

    private fun loaderFeatures(markers: List<String>): Map<String, Boolean> =
        markers.associateWith { true }

    private fun uuidSuffix(): String = UUID.randomUUID().toString().take(8)
}
