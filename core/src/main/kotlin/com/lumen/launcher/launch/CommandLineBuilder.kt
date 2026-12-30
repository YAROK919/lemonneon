package com.lumen.launcher.launch

import com.lumen.launcher.versions.Library
import com.lumen.launcher.versions.MinecraftVersion
import com.lumen.launcher.versions.RuleEvaluator
import com.lumen.launcher.versions.RuleEvaluator.Environment
import com.lumen.launcher.version.BuildInfo

/**
 * Builds the JVM and game command line for a resolved [MinecraftVersion].
 *
 * This is pure Kotlin with no I/O so it can be unit-tested exhaustively — the spec calls
 * out that classpath/argument assembly is where launchers break. Every placeholder Mojang
 * defines (`${auth_player_name}`, `${classpath}`, `${natives_directory}`, …) is substituted
 * from a single [LaunchContext].
 */
object CommandLineBuilder {

    /** Vanilla launch placeholders, plus the loader-specific ones the loaders append. */
    data class LaunchContext(
        val javaExecutable: String,
        val gameDir: String,
        val assetsDir: String,
        val assetIndex: String,
        val versionName: String,
        val versionType: String,
        val nativesDir: String,
        val classpath: String,
        val libraryDirectory: String,
        val gameJarPath: String,
        val username: String,
        val uuid: String,
        val accessToken: String,
        val userType: String = "msa",
        val xuid: String = "",
        val clientId: String = "",
        val memoryMb: Int = 6144,
        val jvmArgs: List<String> = emptyList(),
        val gameArgs: List<String> = emptyList(),
        val windowWidth: Int? = null,
        val windowHeight: Int? = null,
        val features: Map<String, Boolean> = emptyMap(),
        /** `-Dminecraft.launcher.brand` / `.version` are required by some mods. */
        val launcherName: String = "Lumen",
        val launcherVersion: String = BuildInfo.APP_VERSION,
        /** Legacy pre-1.13 versions need `-Djava.library.path` and the old classpath layout. */
        val isLegacy: Boolean = false,
    )

    /** Result split so the UI can log the command and hiding it does not break execution. */
    data class Command(val executable: String, val arguments: List<String>) {
        val asList: List<String> get() = listOf(executable) + arguments
        override fun toString(): String = asList.joinToString(" ")
    }

    /**
     * Assemble the full launch command.
     *
     * JVM order matters: memory first, then manifest `jvm` arguments (which include the
     * `-Djava.library.path`/natives flags and module patches), then user overrides, then
     * `-cp` with the resolved classpath, then `mainClass`, then game arguments.
     */
    fun build(version: MinecraftVersion, ctx: LaunchContext): Command {
        val env = Environment.current(features = ctx.features)

        val jvm = buildList {
            // Memory: the user's setting is authoritative.
            add("-Xmx${ctx.memoryMb}M")
            add("-Xms${minOf(512, ctx.memoryMb / 2)}M")
            addAll(launcherFlags(ctx))

            // Manifest-provided JVM arguments, rule-filtered and placeholder-substituted.
            addAll(manifestJvmArgs(version, env, ctx))

            // Instance overrides come last so they can win.
            addAll(ctx.jvmArgs)

            if (ctx.isLegacy) {
                add("-Djava.library.path=${ctx.nativesDir}")
            }

            add("-cp")
            add(ctx.classpath)

            add(version.mainClass ?: error("Версия ${version.id} не содержит mainClass"))
        }

        val gameArgs = buildList {
            if (version.arguments != null) {
                addAll(RuleEvaluator.resolveArguments(version.arguments.game, env).map { substitute(it, ctx) })
            } else {
                // Legacy versions: `minecraftArguments` is a single space-separated string.
                addAll(
                    RuleEvaluator.parseLegacyArguments(version.minecraftArguments)
                        .map { substitute(it, ctx) },
                )
            }
            addAll(ctx.gameArgs)
        }

        return Command(ctx.javaExecutable, jvm + gameArgs)
    }

    /** `-Dminecraft.launcher.*` and asset dirs every modern version expects. */
    private fun launcherFlags(ctx: LaunchContext): List<String> = listOf(
        "-Dminecraft.launcher.brand=${ctx.launcherName}",
        "-Dminecraft.launcher.version=${ctx.launcherVersion}",
    )

    /**
     * Resolve manifest JVM arguments, expand `${...}` placeholders (such as `${natives_directory}`
     * and `${library_directory}`), and strip duplicate `-cp ${classpath}` pairs because [build]
     * emits the canonical `-cp` right before `mainClass`.
     */
    private fun manifestJvmArgs(
        version: MinecraftVersion,
        env: Environment,
        ctx: LaunchContext,
    ): List<String> {
        val args = version.arguments?.jvm ?: return emptyList()
        val resolved = RuleEvaluator.resolveArguments(args, env)
        val out = ArrayList<String>(resolved.size)
        var i = 0
        while (i < resolved.size) {
            val current = resolved[i]
            if ((current == "-cp" || current == "-classpath") && i + 1 < resolved.size) {
                // Skip manifest's `-cp ${classpath}` so the single authoritative `-cp` wins.
                i += 2
                continue
            }
            if (current.startsWith("-Dminecraft.launcher.brand=") ||
                current.startsWith("-Dminecraft.launcher.version=")
            ) {
                i++
                continue
            }
            out.add(substitute(current, ctx))
            i++
        }
        return out
    }

    /**
     * Substitute `${…}` placeholders. Unknown placeholders are left intact rather than
     * dropped: a mod loader may inject a variable the launcher does not know, and blanking it
     * silently changes behaviour.
     */
    fun substitute(template: String, ctx: LaunchContext): String {
        val values = mapOf(
            "auth_player_name" to ctx.username,
            "auth_uuid" to ctx.uuid,
            "auth_access_token" to ctx.accessToken,
            "auth_session" to "token:${ctx.accessToken}:${ctx.uuid}",
            "auth_xuid" to ctx.xuid,
            "clientid" to ctx.clientId,
            "user_type" to ctx.userType,
            "version_name" to ctx.versionName,
            "version_type" to ctx.versionType,
            "game_directory" to ctx.gameDir,
            "assets_root" to ctx.assetsDir,
            "assets_index_name" to ctx.assetIndex,
            "game_assets" to ctx.assetsDir,
            "natives_directory" to ctx.nativesDir,
            "library_directory" to ctx.libraryDirectory,
            "classpath" to ctx.classpath,
            "classpath_separator" to java.io.File.pathSeparator,
            "launcher_name" to ctx.launcherName,
            "launcher_version" to ctx.launcherVersion,
            // Forge/NeoForge install-time variables are resolved by the installer; pass through.
            "auth_session_userid" to ctx.uuid,
        )
        var result = template
        for ((key, value) in values) {
            result = result.replace("\${$key}", value)
        }
        return result
    }

    /** Build the classpath string: client jar first, then every allowed library. */
    fun buildClasspath(clientJar: String, libraries: List<Library>, env: Environment): String {
        val separator = java.io.File.pathSeparator
        val allowed = RuleEvaluator.allowedLibraries(libraries, env)
        return buildList {
            add(clientJar)
            allowed.forEach { library ->
                val path = libraryPath(library)
                if (path != null) add(path)
            }
        }.joinToString(separator)
    }

    /**
     * Path of a library's main artifact, derived from its Maven name in the launcher's
     * `libraries` root. Natives are handled separately to keep this pure/testable.
     */
    fun libraryPath(library: Library): String? {
        val coordinates = library.coordinates ?: return null
        return coordinates.artifactPath()
    }

    /**
     * The `natives` map (`{"windows": "natives-windows"}`) resolves to a classifier artifact
     * that must be extracted into the instance's natives dir, not added to the classpath.
     */
    fun nativeArtifact(library: Library, env: Environment): String? {
        val natives = library.natives ?: return null
        val classifierTemplate = natives[env.osName] ?: return null
        return classifierTemplate.replace("\${arch}", if (env.osArch == "x86_64") "64" else "32")
    }
}
