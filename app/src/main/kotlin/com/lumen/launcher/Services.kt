package com.lumen.launcher

import com.lumen.launcher.auth.AuthManager
import com.lumen.launcher.auth.CredentialStore
import com.lumen.launcher.auth.CredentialStores
import com.lumen.launcher.auth.SkinService
import com.lumen.launcher.cloud.CloudClient
import com.lumen.launcher.cloud.LumenShareService
import com.lumen.launcher.content.InstalledContentService
import com.lumen.launcher.db.Db
import com.lumen.launcher.db.Queries
import com.lumen.launcher.downloader.Downloader
import com.lumen.launcher.instances.ExternalLauncherImporter
import com.lumen.launcher.instances.InstanceService
import com.lumen.launcher.instances.JvmPreset
import com.lumen.launcher.java.RuntimeManager
import com.lumen.launcher.launch.LaunchService
import com.lumen.launcher.launch.DiagnosticsService
import com.lumen.launcher.loaders.LoaderService
import com.lumen.launcher.mods.CurseForgeKeySource
import com.lumen.launcher.mods.CurseForgeRepository
import com.lumen.launcher.mods.CURSEFORGE_CREDENTIAL_KEY
import com.lumen.launcher.mods.CurseForgeKeyMigration
import com.lumen.launcher.mods.LEGACY_CURSEFORGE_META_KEY
import com.lumen.launcher.mods.ResolvedCurseForgeKey
import com.lumen.launcher.mods.ModCatalog
import com.lumen.launcher.mods.ModDependencyAuditService
import com.lumen.launcher.mods.ModGroupService
import com.lumen.launcher.mods.ModrinthRepository
import com.lumen.launcher.mods.ModService
import com.lumen.launcher.mods.ModUpdateService
import com.lumen.launcher.mods.OptimizationPresetService
import com.lumen.launcher.mods.resolveCurseForgeKey
import com.lumen.launcher.rpc.DiscordRpc
import com.lumen.launcher.rpc.DiscordRpcService
import com.lumen.launcher.rpc.discordApplicationId
import com.lumen.launcher.screenshots.ScreenshotService
import com.lumen.launcher.servers.ServerList
import com.lumen.launcher.servers.ServerDirectoryService
import com.lumen.launcher.ui.i18n.Localization
import com.lumen.launcher.updater.LauncherUpdater
import com.lumen.launcher.updater.ReleaseConfig
import com.lumen.launcher.util.AppPaths
import com.lumen.launcher.util.Files2
import com.lumen.launcher.util.Log
import com.lumen.launcher.util.Platform
import com.lumen.launcher.versions.VersionInstaller
import com.lumen.launcher.versions.VersionRepository
import com.lumen.launcher.web.DownloadsWatcher
import com.lumen.launcher.web.WebContentInstaller
import com.lumen.launcher.worlds.WorldService
import io.ktor.client.HttpClient
import kotlinx.serialization.json.Json
import java.nio.file.Path

/**
 * The composition root of the desktop process.
 *
 * The UI is forbidden from touching [HttpClient], [Db] or any repository directly: it asks
 * this object for what it needs, and everything is created exactly once, lazily, on the
 * calling thread's first access. That is the whole of the DI story — a manual locator with no
 * framework, as the engineering requirements demand.
 *
 * The locator itself is [com.lumen.launcher.ServiceRegistry] (in `:core`, so it is reusable and
 * testable); this class is the *registration* half: it tells the registry how to build each of
 * the launcher's services, which keeps the concrete types and the Ktor/SQLite wiring out of
 * `:core` while there is still exactly one `HttpClient` and one database in the process.
 *
 * Nothing here reads a configuration file: the launcher has no settings file to misparse, it
 * has a database under `%APPDATA%\Lumen` and a handful of typed keys in it.
 */
class LauncherServices private constructor() {

    companion object {
        private val log = Log.get("LauncherServices")

        /**
         * Legacy `meta` key holding a manually entered CurseForge API key.
         *
         * New writes go to `CredentialStore` instead; this key is only read by the one-time
         * migration and as a fallback while that migration has not succeeded. A key bundled at
         * build time is also possible, and none of these values is ever logged or rendered back.
         */
        const val KEY_CURSEFORGE_API = LEGACY_CURSEFORGE_META_KEY

        /**
         * `meta` key holding the launcher's own Microsoft Azure application (client) id.
         *
         * Registered by the launcher's maintainer as a public client with personal Microsoft
         * accounts; borrowed ids are not used. `LUMEN_MS_CLIENT_ID` is the environment fallback.
         */
        const val KEY_MICROSOFT_CLIENT = "auth.microsoft.client_id"

        /** `meta` key holding the persisted UI language (`ru` / `en`). */
        const val KEY_LANGUAGE = "ui.language"

        /** `meta` key holding the close-to-tray preference (`"true"` / `"false"`). */
        const val KEY_MINIMIZE_TRAY = "ui.minimizeToTrayOnClose"

        /** `meta` key holding the beta/prerelease updates opt-in (`"true"` / `"false"`). */
        const val KEY_UPDATE_PRERELEASES = "updater.includePrereleases"

        /** GitHub repository hosting signed release installers and GitHub Releases assets. */
        const val RELEASE_REPO_URL = "https://github.com/${ReleaseConfig.DEFAULT_GITHUB_REPO}"

        /**
         * `meta` key holding the user's Discord application id for Rich Presence.
         *
         * No id is bundled: an application id belongs to one Discord application, and Discord
         * rejects any id it does not know with an error frame. The fallback is
         * `LUMEN_DISCORD_CLIENT_ID`; with neither set, presence simply has nothing to show and
         * the settings card says so. See [discordApplicationId].
         */
        const val KEY_DISCORD_CLIENT = "integrations.discord.client_id"

        /** `meta` key holding the Rich Presence switch (`"true"` / `"false"`). */
        const val KEY_DISCORD_PRESENCE = "integrations.discord.enabled"

        /** `meta` key holding the Downloads auto-watch switch (`"true"` / `"false"`). */
        const val KEY_AUTO_WATCH_DOWNLOADS = "ui.autoWatchDownloads"

        /** `meta` key controlling automatic world backup before mass mod updates. */
        const val KEY_BACKUP_WORLDS_BEFORE_MOD_UPDATE = "mods.backupWorldsBeforeUpdate"

        /** `meta` key controlling automatic required dependency installation. */
        const val KEY_AUTO_DEPENDENCIES = "mods.autoDependencies"

        /** `meta` key storing the global default memory allocation in MiB. */
        const val KEY_DEFAULT_MEMORY_MB = "settings.defaultMemoryMb"

        /** `meta` key storing the global default JVM argument preset token. */
        const val KEY_DEFAULT_JVM_PRESET = "settings.defaultJvmPreset"

        /** `meta` key holding an optional user override for the Lumen Cloud Worker URL. */
        const val KEY_CLOUD_URL = "cloud.base_url"

        /** `meta` key storing the last dismissed owner announcement id so it stays hidden. */
        const val KEY_DISMISSED_ANNOUNCEMENT = "cloud.dismissed_announcement_id"

        /** Runtime the launcher installs when a version asks for Java it does not have. */
        const val DEFAULT_JAVA_MAJOR = 21

        @Volatile
        private var instance: LauncherServices? = null

        /** The process-wide instance, created on first use. */
        fun get(): LauncherServices = instance ?: synchronized(this) {
            instance ?: LauncherServices().also { it.registerAll() }
                .also { instance = it }
        }

        /** Release the HTTP client and the database. Called once on window dispose. */
        fun shutdown() {
            synchronized(this) {
                runCatching { instance?.close() }
                instance = null
            }
        }
    }

    // -- services ------------------------------------------------------------
    // Every property below resolves from `ServiceRegistry`, which owns the single process-wide
    // HttpClient and the single database. Nothing is constructed twice and nothing holds a
    // second copy: `shutdown()` clears the registry, which closes both.

    private val httpClient: HttpClient get() = ServiceRegistry.resolve()
    private val database: Db get() = ServiceRegistry.resolve()

    val downloader: Downloader get() = ServiceRegistry.resolve()

    val credentials: CredentialStore get() = ServiceRegistry.resolve()

    val versions: VersionRepository get() = ServiceRegistry.resolve()

    val versionInstaller: VersionInstaller get() = ServiceRegistry.resolve()

    val runtime: RuntimeManager get() = ServiceRegistry.resolve()

    val loaders: LoaderService get() = ServiceRegistry.resolve()

    val auth: AuthManager get() = ServiceRegistry.resolve()

    val skins: SkinService get() = ServiceRegistry.resolve()

    val instances: InstanceService get() = ServiceRegistry.resolve()

    val externalImporter: ExternalLauncherImporter get() = ServiceRegistry.resolve()

    val mods: ModService get() = ServiceRegistry.resolve()

    val modrinthRepository: ModrinthRepository get() = ServiceRegistry.resolve()

    val curseForgeRepository: CurseForgeRepository get() = ServiceRegistry.resolve()

    val modUpdates: ModUpdateService get() = ServiceRegistry.resolve()

    val modDependencyAudit: ModDependencyAuditService get() = ServiceRegistry.resolve()

    val optimizationPresets: OptimizationPresetService get() = ServiceRegistry.resolve()

    val screenshots: ScreenshotService get() = ServiceRegistry.resolve()

    val installedContent: InstalledContentService get() = ServiceRegistry.resolve()

    val servers: ServerList get() = ServiceRegistry.resolve()

    val serverDirectory: ServerDirectoryService get() = ServiceRegistry.resolve()

    val worlds: WorldService get() = ServiceRegistry.resolve()

    val launch: LaunchService get() = ServiceRegistry.resolve()

    val diagnostics: DiagnosticsService get() = ServiceRegistry.resolve()

    val modGroups: ModGroupService get() = ServiceRegistry.resolve()

    val updater: LauncherUpdater get() = ServiceRegistry.resolve()

    val webContentInstaller: WebContentInstaller get() = ServiceRegistry.resolve()

    val rpc: DiscordRpc get() = ServiceRegistry.resolve()

    val discordRpc: DiscordRpcService get() = ServiceRegistry.resolve()

    val cloud: CloudClient get() = ServiceRegistry.resolve()

    val share: LumenShareService get() = ServiceRegistry.resolve()

    /**
     * Tell `ServiceRegistry` how to build every service this class exposes.
     *
     * Kept separate from the properties above so that the two halves read as two concerns:
     * *this* method is the wiring (which implementations, which collaborators, which paths),
     * the properties are the API the UI talks to. Every factory resolves what it needs at build
     * time, so no property can accidentally hand back a second, pre-built instance.
     */
    private fun registerAll() {
        // Resolving `Json` initialises the registry's defaults (serialisation config, the one
        // HTTP client, the one database handle, the paths) before the launcher services are
        // layered on top, so a bad serialisation setup fails now rather than on first request.
        ServiceRegistry.resolve<Json>()

        ServiceRegistry.register<Downloader> {
            Downloader(client = httpClient, concurrency = 6, attempts = 3)
        }

        ServiceRegistry.register<CredentialStore> { CredentialStores.default(AppPaths.root) }

        ServiceRegistry.register<VersionRepository> {
            VersionRepository(client = httpClient, db = database)
        }

        ServiceRegistry.register<VersionInstaller> {
            VersionInstaller(client = httpClient, downloader = ServiceRegistry.resolve())
        }

        ServiceRegistry.register<RuntimeManager> { RuntimeManager() }

        ServiceRegistry.register<LoaderService> {
            LoaderService(
                client = httpClient,
                downloader = ServiceRegistry.resolve(),
                db = database,
                javaExecutable = { ServiceRegistry.resolve<RuntimeManager>().javawExecutable(DEFAULT_JAVA_MAJOR) },
            )
        }

        ServiceRegistry.register<AuthManager> {
            AuthManager(httpClient, database, ServiceRegistry.resolve(), microsoftClientId())
        }

        ServiceRegistry.register<SkinService> { SkinService(httpClient) }

        ServiceRegistry.register<InstanceService> { InstanceService(database) }

        ServiceRegistry.register<ExternalLauncherImporter> {
            ExternalLauncherImporter(
                instanceService = instances,
                downloader = downloader,
                installedContent = installedContent,
            )
        }

        ServiceRegistry.register<ModrinthRepository> {
            ModrinthRepository(httpClient, AppPaths.cache.resolve("mods"))
        }

        ServiceRegistry.register<CurseForgeRepository> {
            CurseForgeRepository(httpClient, curseForgeApiKey(), AppPaths.cache.resolve("mods"))
        }

        ServiceRegistry.register<ModService> { buildModService() }

        ServiceRegistry.register<ModUpdateService> { buildModUpdateService() }

        ServiceRegistry.register<ModDependencyAuditService> { buildModDependencyAuditService() }

        ServiceRegistry.register<OptimizationPresetService> {
            OptimizationPresetService(
                modrinth = modrinthRepository,
                modService = mods,
                installedContent = installedContent,
            )
        }

        ServiceRegistry.register<ScreenshotService> { ScreenshotService() }

        ServiceRegistry.register<WebContentInstaller> {
            WebContentInstaller(client = httpClient, mods = mods, downloader = downloader)
        }

        ServiceRegistry.register<InstalledContentService> { InstalledContentService(database) }

        ServiceRegistry.register<ServerList> { ServerList(database) }

        ServiceRegistry.register<ServerDirectoryService> {
            ServerDirectoryService(client = httpClient, json = ServiceRegistry.resolve())
        }

        ServiceRegistry.register<WorldService> { WorldService() }

        ServiceRegistry.register<LaunchService> { LaunchService() }

        // Diagnostics shares the single Downloader and database: a second client or connection
        // would break the "one HttpClient" and "one database" invariants the rest relies on.
        ServiceRegistry.register<DiagnosticsService> { DiagnosticsService(database, downloader) }

        ServiceRegistry.register<ModGroupService> { ModGroupService(database, mods) }

        ServiceRegistry.register<LauncherUpdater> {
            LauncherUpdater(
                client = httpClient,
                currentVersion = LAUNCHER_VERSION,
                feedUrl = System.getProperty("lumen.update.feed")?.takeIf { it.isNotBlank() },
                githubRepo = ReleaseConfig.githubRepo(),
            )
        }

        // The id is read through a lambda so a key saved later is picked up by the next
        // `connect()` without rebuilding the registry.
        ServiceRegistry.register<DiscordRpc> { DiscordRpc(discordClientId()) }

        ServiceRegistry.register<DiscordRpcService> {
            DiscordRpcService(clientIdProvider = ::discordClientId)
        }

        // Shares the single process-wide HttpClient and DPAPI CredentialStore.
        ServiceRegistry.register<CloudClient> {
            CloudClient(
                client = httpClient,
                credentials = ServiceRegistry.resolve(),
                json = ServiceRegistry.resolve(),
                baseUrlProvider = ::effectiveCloudUrl,
                extraSecretsProvider = { listOfNotNull(curseForgeApiKey()) },
            )
        }

        ServiceRegistry.register<LumenShareService> { buildShareService() }

        // Nothing else is built eagerly: the first screen to ask for a service pays for it.
        log.debug("Сервисы зарегистрированы в локаторе: {} фабрик", ServiceRegistry.registeredCount())
    }

    /** Watcher is created on demand so toggling it rebuilds only the watcher, not the HTTP client. */
    fun createDownloadsWatcher(onDetected: (com.lumen.launcher.web.PendingDownloadedContent) -> Unit): DownloadsWatcher =
        DownloadsWatcher(onDetected = onDetected)

    /** The mods catalogue with the API key as it stands right now. */
    private fun buildModService(): ModService = ModService(
        catalog = ModCatalog(
            modrinth = modrinthRepository,
            // The key comes from the environment, the user's encrypted setting, or the build.
            // Without any of them the repository shows a setup message instead of an empty page.
            curseForge = curseForgeRepository,
        ),
        downloader = downloader,
        modrinthCache = AppPaths.cache.resolve("mods"),
        db = database,
        installedContent = installedContent,
    )

    private fun buildModUpdateService(): ModUpdateService = ModUpdateService(
        modrinth = modrinthRepository,
        curseForge = curseForgeRepository,
        modService = mods,
        installedContent = installedContent,
        downloader = downloader,
        db = database,
    )

    private fun buildModDependencyAuditService(): ModDependencyAuditService = ModDependencyAuditService(
        modrinth = modrinthRepository,
        curseForge = curseForgeRepository,
        modService = mods,
        installedContent = installedContent,
    )

    private fun buildShareService(): LumenShareService = LumenShareService(
        cloudClient = cloud,
        instanceService = instances,
        modService = mods,
        modrinth = modrinthRepository,
        curseForge = curseForgeRepository,
        installedContent = installedContent,
        loaderService = loaders,
        db = database,
    )

    /** Runtime for the current machine, downloading it when absent. */
    suspend fun javaExecutable(): Path = runtime.resolveOrInstall(null, DEFAULT_JAVA_MAJOR)

    /** The shared database handle. Used only by the shell for small reads (last-played). */
    val db: Db get() = database

    // -- settings stored in the database -------------------------------------

    /**
     * The CurseForge key in force and where it came from.
     *
     * Priority (per the 1.0.4 stage contract): the two environment variables, then the user's
     * DPAPI-protected key, then the key bundled into the build. The legacy plaintext `meta` row
     * is only a fallback until migration succeeds. The resolved object never prints the key.
     */
    fun resolvedCurseForgeKey(): ResolvedCurseForgeKey = resolveCurseForgeKey(
        environment = System.getenv(),
        userKey = runCatching { credentials.load(CURSEFORGE_CREDENTIAL_KEY) }.getOrNull()
            ?: runCatching { Queries.getMeta(database, LEGACY_CURSEFORGE_META_KEY) }.getOrNull(),
    )

    fun curseForgeApiKey(): String? = resolvedCurseForgeKey().key

    /**
     * Store the user's key in the credential store; an empty value clears it.
     *
     * The catalogue captures the key at construction, so the already-built service must be
     * replaced. Nothing else — the shared HTTP client and database — is touched.
     */
    fun setCurseForgeApiKey(key: String?) {
        val value = key?.trim().orEmpty()
        runCatching {
            if (value.isEmpty()) credentials.delete(CURSEFORGE_CREDENTIAL_KEY)
            else credentials.save(CURSEFORGE_CREDENTIAL_KEY, value)
        }.onFailure { log.warn("Не удалось сохранить ключ CurseForge: {}", it.message) }
        ServiceRegistry.replace(CurseForgeRepository::class.java) {
            CurseForgeRepository(httpClient, curseForgeApiKey(), AppPaths.cache.resolve("mods"))
        }
        ServiceRegistry.replace(ModService::class.java) { buildModService() }
        ServiceRegistry.replace(ModUpdateService::class.java) { buildModUpdateService() }
        ServiceRegistry.replace(ModDependencyAuditService::class.java) { buildModDependencyAuditService() }
        ServiceRegistry.replace(OptimizationPresetService::class.java) {
            OptimizationPresetService(
                modrinth = modrinthRepository,
                modService = mods,
                installedContent = installedContent,
            )
        }
        ServiceRegistry.replace(LumenShareService::class.java) { buildShareService() }
    }

    /** Remove only the user's key; an environment or bundled key keeps working. */
    fun clearCurseForgeApiKey() = setCurseForgeApiKey(null)

    /**
     * The Microsoft application (client) id in force, or an empty string when none is set.
     *
     * Same two layers as the CurseForge key: the settings row wins, then `LUMEN_MS_CLIENT_ID`.
     * An empty value is not an error here — it becomes an actionable message at sign-in time,
     * so the rest of the launcher (offline accounts, playing) keeps working.
     */
    fun microsoftClientId(): String = runCatching {
        Queries.getMeta(database, KEY_MICROSOFT_CLIENT)?.trim()?.takeIf { it.isNotEmpty() }
    }.getOrNull()
        ?: System.getenv("LUMEN_MS_CLIENT_ID")?.trim()?.takeIf { it.isNotEmpty() }
        ?: ""

    /**
     * Store the Microsoft client id and rebuild [AuthManager] so the next sign-in uses it.
     *
     * A stored credential session is untouched: it lives in the credential store, not in the
     * service object, and a completed sign-in stays valid.
     */
    fun setMicrosoftClientId(id: String) {
        runCatching { Queries.setMeta(database, KEY_MICROSOFT_CLIENT, id.trim()) }
            .onFailure { log.warn("Не удалось сохранить Microsoft client id: {}", it.message) }
        ServiceRegistry.replace(AuthManager::class.java) {
            AuthManager(httpClient, database, ServiceRegistry.resolve(), microsoftClientId())
        }
    }

    fun storedLanguage(): String? =
        runCatching { Queries.getMeta(database, KEY_LANGUAGE) }.getOrNull()

    fun storedMinimizeToTrayOnClose(): Boolean? = runCatching {
        Queries.getMeta(database, KEY_MINIMIZE_TRAY)?.toBooleanStrictOrNull()
    }.getOrNull()

    fun setStoredMinimizeToTrayOnClose(enabled: Boolean) {
        runCatching { Queries.setMeta(database, KEY_MINIMIZE_TRAY, enabled.toString()) }
            .onFailure { log.warn("Не удалось сохранить настройку трея: {}", it.message) }
    }

    fun setStoredLanguage(language: String) {
        runCatching { Queries.setMeta(database, KEY_LANGUAGE, language) }
    }

    /**
     * The Discord application id in force, or an empty string when none is configured.
     *
     * Priority: saved Settings row -> `-Dlumen.discord.clientId` -> `LUMEN_DISCORD_CLIENT_ID` ->
     * `ReleaseConfig.DEFAULT_DISCORD_CLIENT_ID`.
     */
    fun discordClientId(): String = runCatching {
        ReleaseConfig.discordClientId(storedOverride = Queries.getMeta(database, KEY_DISCORD_CLIENT))
    }.getOrDefault("")

    /** Store the Discord application id (an empty value clears it) and rebuild the RPC. */
    fun setDiscordClientId(id: String) {
        runCatching { Queries.setMeta(database, KEY_DISCORD_CLIENT, id.trim()) }
            .onFailure { log.warn("Не удалось сохранить Discord client id: {}", it.message) }
        // The RPC object captured the old id in its constructor, so it is rebuilt from the
        // stored value. Nothing else changes: the new instance opens its own pipe on connect.
        ServiceRegistry.replace(DiscordRpc::class.java) { DiscordRpc(discordClientId()) }
        runCatching { discordRpc.resetBackoff() }
    }

    /** Whether Rich Presence was enabled last time; the switch survives a restart. */
    fun storedDiscordPresence(): Boolean =
        runCatching { Queries.getMeta(database, KEY_DISCORD_PRESENCE) }.getOrNull() == "true"

    fun setStoredDiscordPresence(enabled: Boolean) {
        runCatching { Queries.setMeta(database, KEY_DISCORD_PRESENCE, enabled.toString()) }
    }

    /** Whether the Downloads folder watcher should start with the launcher. */
    fun storedAutoWatchDownloads(): Boolean = runCatching {
        Queries.getMeta(database, KEY_AUTO_WATCH_DOWNLOADS)
    }.getOrNull() == "true"

    fun setStoredAutoWatchDownloads(enabled: Boolean) {
        runCatching { Queries.setMeta(database, KEY_AUTO_WATCH_DOWNLOADS, enabled.toString()) }
            .onFailure { log.warn("Не удалось сохранить настройку авто-перехвата: {}", it.message) }
    }

    /** Whether beta/prerelease updates are enabled; defaults to true for beta builds. */
    fun storedUpdateIncludePrereleases(): Boolean = runCatching {
        Queries.getMeta(database, KEY_UPDATE_PRERELEASES)?.toBooleanStrictOrNull()
    }.getOrNull() ?: ReleaseConfig.DEFAULT_INCLUDE_PRERELEASES

    fun setStoredUpdateIncludePrereleases(enabled: Boolean) {
        runCatching { Queries.setMeta(database, KEY_UPDATE_PRERELEASES, enabled.toString()) }
            .onFailure { log.warn("Не удалось сохранить канал обновлений: {}", it.message) }
    }

    /** Whether worlds should be backed up automatically before mass mod updates. */
    fun storedBackupWorldsBeforeModUpdate(): Boolean = runCatching {
        Queries.getMeta(database, KEY_BACKUP_WORLDS_BEFORE_MOD_UPDATE)?.toBooleanStrictOrNull()
    }.getOrNull() ?: true

    fun setStoredBackupWorldsBeforeModUpdate(enabled: Boolean) {
        runCatching { Queries.setMeta(database, KEY_BACKUP_WORLDS_BEFORE_MOD_UPDATE, enabled.toString()) }
            .onFailure { log.warn("Не удалось сохранить настройку авто-бэкапа миров: {}", it.message) }
    }

    /** Whether required mod dependencies should be resolved and installed automatically. */
    fun storedAutoDependencies(): Boolean = runCatching {
        Queries.getMeta(database, KEY_AUTO_DEPENDENCIES)?.toBooleanStrictOrNull()
    }.getOrNull() ?: true

    fun setStoredAutoDependencies(enabled: Boolean) {
        runCatching { Queries.setMeta(database, KEY_AUTO_DEPENDENCIES, enabled.toString()) }
            .onFailure { log.warn("Не удалось сохранить настройку автозависимостей: {}", it.message) }
    }

    /** Persisted global default RAM allocation in MiB, or null when not customized yet. */
    fun storedDefaultMemoryMb(): Int? = runCatching {
        Queries.getMeta(database, KEY_DEFAULT_MEMORY_MB)?.toIntOrNull()
    }.getOrNull()

    fun setStoredDefaultMemoryMb(memoryMb: Int) {
        runCatching { Queries.setMeta(database, KEY_DEFAULT_MEMORY_MB, memoryMb.toString()) }
            .onFailure { log.warn("Не удалось сохранить глобальный объём ОЗУ: {}", it.message) }
    }

    /** Persisted global default JVM GC preset. */
    fun storedDefaultJvmPreset(): JvmPreset = runCatching {
        JvmPreset.fromToken(Queries.getMeta(database, KEY_DEFAULT_JVM_PRESET))
    }.getOrDefault(JvmPreset.STANDARD)

    fun setStoredDefaultJvmPreset(preset: JvmPreset) {
        runCatching { Queries.setMeta(database, KEY_DEFAULT_JVM_PRESET, preset.token) }
            .onFailure { log.warn("Не удалось сохранить пресет JVM: {}", it.message) }
    }

    /** Optional user override for the Lumen Cloud URL; null means use property/env/default. */
    fun storedCloudUrl(): String? = runCatching {
        Queries.getMeta(database, KEY_CLOUD_URL)
    }.getOrNull()

    /** Effective Lumen Cloud base URL resolved from settings override, JVM property, env, or default. */
    fun effectiveCloudUrl(): String = ReleaseConfig.cloudUrl(storedOverride = storedCloudUrl())

    fun setStoredCloudUrl(url: String?) {
        val value = url?.trim().orEmpty()
        runCatching { Queries.setMeta(database, KEY_CLOUD_URL, value) }
            .onFailure { log.warn("Не удалось сохранить URL Lumen Cloud: {}", it.message) }
    }

    /** Last announcement id dismissed by the user on Home. */
    fun storedDismissedAnnouncementId(): String? = runCatching {
        Queries.getMeta(database, KEY_DISMISSED_ANNOUNCEMENT)?.trim()?.takeIf { it.isNotEmpty() }
    }.getOrNull()

    fun setStoredDismissedAnnouncementId(id: String?) {
        runCatching {
            val value = id?.trim().orEmpty()
            if (value.isEmpty()) Queries.deleteMeta(database, KEY_DISMISSED_ANNOUNCEMENT)
            else Queries.setMeta(database, KEY_DISMISSED_ANNOUNCEMENT, value)
        }.onFailure { log.warn("Не удалось сохранить скрытый анонс: {}", it.message) }
    }

    @Volatile
    private var preparedDirectories = false

    @Volatile
    private var cachedMigrationResult: CurseForgeKeyMigration.Result? = null

    /**
     * Create directories and run the one-time CurseForge key migration before the UI starts.
     * Guarded so concurrent startup callers never race on SQLite migration or VACUUM.
     */
    fun prepareDirectories(): CurseForgeKeyMigration.Result? = synchronized(this) {
        if (preparedDirectories) return cachedMigrationResult
        // Set before the first logger is created: logback.xml reads `lumen.logs`, so the file
        // appenders land next to the database instead of the process working directory.
        System.setProperty("lumen.logs", AppPaths.logs.toString())
        runCatching { AppPaths.ensureAll() }
            .onFailure { log.warn("Не удалось создать каталоги launcher: {}", it.message) }
        runCatching { Files2.ensureDir(AppPaths.logs) }
        val migration = runCatching { CurseForgeKeyMigration(database, credentials).run() }
            .getOrElse {
                log.warn("Миграция ключа CurseForge не запустилась: {}", it.message)
                CurseForgeKeyMigration.Result(
                    CurseForgeKeyMigration.Outcome.FAILED,
                    Localization.format("ui.0001"),
                )
            }
        if (migration.message != null) log.warn("Миграция ключа CurseForge: {}", migration.message)
        cachedMigrationResult = migration
        preparedDirectories = true
        migration
    }

    private fun close() {
        // `Db` and `HttpClient` both implement `AutoCloseable`, and the registry closes every
        // singleton it built — including the database handle — so shutdown is one call.
        ServiceRegistry.clear()
    }
}

/** Launcher version shown in the UI and in the crash bundle header. */
const val LAUNCHER_VERSION: String = Version.APP_VERSION

/** Refusal message for a non-Windows host. Rendered instead of the window contents. */
fun unsupportedPlatformMessage(): String =
    Platform.requireWindowsOrNull() ?: Localization.tr("error.unsupportedPlatform")
