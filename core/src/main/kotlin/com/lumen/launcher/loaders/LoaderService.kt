package com.lumen.launcher.loaders

import com.lumen.launcher.db.Db
import com.lumen.launcher.downloader.Downloader
import com.lumen.launcher.loaders.LoaderInstaller
import com.lumen.launcher.mods.LoaderKind
import com.lumen.launcher.util.ErrorCode
import com.lumen.launcher.util.Log
import com.lumen.launcher.util.RecoveryAction
import com.lumen.launcher.util.lumenError
import io.ktor.client.HttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The one entry point the UI uses for everything loader-related: which builds exist for a
 * game version, which one is recommended, and installing one.
 *
 * Version lists are cached per kind + game version for the process lifetime — they change
 * rarely, and Hammering the metadata endpoints while the user scrolls a version picker is
 * how launchers get rate-limited.
 */
class LoaderService(
    private val client: HttpClient,
    private val downloader: Downloader,
    private val db: Db?,
    private val javaExecutable: suspend () -> java.nio.file.Path,
) {

    private val log = Log.get("loaders")

    private val cacheMutex = Mutex()
    private val cache = HashMap<String, List<LoaderVersion>>()

    private fun providerFor(kind: LoaderKind): LoaderMetadataProvider =
        when (kind) {
            LoaderKind.FABRIC -> FabricMetadataProvider(client)
            LoaderKind.QUILT -> QuiltMetadataProvider(client)
            LoaderKind.NEOFORGE -> NeoForgeMetadataProvider(client)
            LoaderKind.FORGE -> ForgeMetadataProvider(client)
            else -> throw lumenError(
                ErrorCode.INCOMPATIBLE,
                "Загрузчик ${kind.displayName} не поддерживается.",
            )
        }

    /** Known loader builds for [gameVersion], newest first, stable before unstable. */
    suspend fun availableVersions(kind: LoaderKind, gameVersion: String): List<LoaderVersion> {
        val key = "${kind.name}:$gameVersion"
        cacheMutex.withLock { cache[key]?.let { return it } }
        val provider = providerFor(kind)
        val versions = runCatching { provider.versions(gameVersion) }
            .getOrElse { t ->
                throw lumenError(
                    ErrorCode.NETWORK,
                    "Не удалось получить список версий ${kind.displayName}. Проверьте интернет и повторите.",
                    RecoveryAction.Retry,
                    t,
                )
            }
            .sortedWith(compareByDescending<LoaderVersion> { it.stable }.thenByDescending { it.loaderVersion })
        cacheMutex.withLock { cache[key] = versions }
        return versions
    }

    /**
     * The "just works" choice: the newest stable build, else the newest build at all.
     * `null` when the loader has nothing for this game version.
     */
    suspend fun recommended(kind: LoaderKind, gameVersion: String): LoaderVersion? =
        availableVersions(kind, gameVersion).firstOrNull()

    /** True when [kind] publishes builds for [gameVersion]. */
    suspend fun supports(kind: LoaderKind, gameVersion: String): Boolean =
        availableVersions(kind, gameVersion).isNotEmpty()

    /**
     * Install [build], persisting the record in the `loaders` table and writing the version
     * JSON under `%APPDATA%\Lumen\versions`. Progress is reported through the returned flow.
     */
    fun install(build: LoaderVersion, loaderJarHint: java.nio.file.Path? = null) =
        LoaderInstaller(client, downloader, javaExecutable).install(build, loaderJarHint)

    /** Loader builds installed on this machine, unordered. */
    suspend fun installed(): List<LoaderVersion> = withContext(Dispatchers.IO) {
        val database = db ?: return@withContext emptyList()
        val sql = "SELECT kind, loader_version, game_version, stability FROM loaders"
        database.conn.createStatement().use { statement ->
            statement.executeQuery(sql).use { rs ->
                buildList {
                    while (rs.next()) {
                        val kind = runCatching {
                            LoaderKind.valueOf(rs.getString("kind"))
                        }.getOrNull() ?: continue
                        add(
                            LoaderVersion(
                                kind = kind,
                                loaderVersion = rs.getString("loader_version"),
                                gameVersion = rs.getString("game_version"),
                                stable = rs.getString("stability") != "unstable",
                            ),
                        )
                    }
                }
            }
        }.distinctBy { it.versionId }
    }
}