package com.lumen.launcher.util

import java.net.URI
import java.nio.file.Path
import java.nio.file.Paths

/**
 * Single source of truth for every filesystem location the launcher writes to.
 *
 * Hard rule from the engineering requirements: all persistent writes live under
 * `%APPDATA%\Lumen` (or an instance directory below it). Nothing is ever written into
 * `Program Files`, the install directory, or the process working directory.
 */
object AppPaths {

    /** `%APPDATA%` on Windows, falling back to the platform config dir. */
    val appData: Path = run {
        val env = System.getenv("APPDATA")
        if (!env.isNullOrBlank()) {
            Paths.get(env)
        } else {
            Paths.get(System.getProperty("user.home"), ".lumen")
        }
    }

    /** `%APPDATA%\Lumen` — the launcher root. */
    val root: Path get() = appData.resolve("Lumen")

    val logs: Path get() = root.resolve("logs")
    val cache: Path get() = root.resolve("cache")
    val runtime: Path get() = root.resolve("runtime")
    val instances: Path get() = root.resolve("instances")
    val assets: Path get() = root.resolve("assets")
    val libraries: Path get() = root.resolve("libraries")
    val versions: Path get() = root.resolve("versions")
    val meta: Path get() = root.resolve("meta")
    val backups: Path get() = root.resolve("backups")
    val crashReports: Path get() = root.resolve("crash-reports")
    val skins: Path get() = root.resolve("skins")
    val dbFile: Path get() = root.resolve("lumen.db")

    /** Shared, read-only asset download root (`assets/objects/<ab>/<hash>`). */
    fun assetObject(hash: String): Path = assets.resolve("objects").resolve(hash.take(2)).resolve(hash)

    fun assetIndex(id: String): Path = assets.resolve("indexes").resolve("$id.json")

    /** Root directory of a named instance. */
    fun instanceDir(instanceId: String): Path = instances.resolve(instanceId)

    /** Default Java location for a major version, e.g. `runtime/java-21`. */
    fun javaRuntime(major: Int): Path = runtime.resolve("java-$major")

    /** Every directory the launcher expects to exist. */
    fun ensureAll() {
        listOf(root, logs, cache, runtime, instances, assets, libraries, versions, meta, backups, crashReports, skins)
            .forEach { Files2.ensureDir(it) }
    }

    /** Convert to a `file:` URI for manifest-driven downloads that need it. */
    fun toUri(path: Path): URI = path.toAbsolutePath().normalize().toUri()
}