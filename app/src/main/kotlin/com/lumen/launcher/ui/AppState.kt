package com.lumen.launcher.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.loadImageBitmap
import com.lumen.launcher.LauncherServices
import com.lumen.launcher.auth.AuthSession
import com.lumen.launcher.auth.AuthState
import com.lumen.launcher.auth.MinecraftProfile
import com.lumen.launcher.auth.SkinService
import com.lumen.launcher.auth.SkinVariant
import com.lumen.launcher.cloud.CloudAiContext
import com.lumen.launcher.cloud.CloudAiMessage
import com.lumen.launcher.cloud.CloudAnnouncement
import com.lumen.launcher.cloud.CloudErrorKind
import com.lumen.launcher.cloud.CloudException
import com.lumen.launcher.cloud.CloudRole
import com.lumen.launcher.cloud.CloudTicket
import com.lumen.launcher.cloud.CloudTicketDetail
import com.lumen.launcher.cloud.CloudTicketStatus
import com.lumen.launcher.cloud.CloudUser
import com.lumen.launcher.cloud.LumenShareService
import com.lumen.launcher.cloud.ShareImportEvent
import com.lumen.launcher.cloud.ShareImportSummary
import com.lumen.launcher.cloud.ShareSyncDiff
import com.lumen.launcher.cloud.ShareSyncEvent
import com.lumen.launcher.cloud.ShareSyncSummary
import com.lumen.launcher.cloud.SharedInstanceResult
import com.lumen.launcher.db.Queries
import com.lumen.launcher.content.ContentType
import com.lumen.launcher.content.InstalledContent
import com.lumen.launcher.instances.DiscoveredExternalProfile
import com.lumen.launcher.instances.Edit
import com.lumen.launcher.instances.ExternalImportOptions
import com.lumen.launcher.instances.ExternalImportProgress
import com.lumen.launcher.instances.Instance
import com.lumen.launcher.instances.InstanceDraft
import com.lumen.launcher.instances.InstancePatch
import com.lumen.launcher.instances.InstanceStatus
import com.lumen.launcher.instances.InstanceStatusResolver
import com.lumen.launcher.instances.InstallStep
import com.lumen.launcher.instances.JvmPreset
import com.lumen.launcher.instances.JvmPresets
import com.lumen.launcher.instances.MemoryAdvisor
import com.lumen.launcher.instances.MemoryRecommendation
import com.lumen.launcher.instances.TargetEdit
import com.lumen.launcher.instances.WindowSize
import com.lumen.launcher.launch.LaunchAccount
import com.lumen.launcher.launch.LaunchRequest
import com.lumen.launcher.launch.PlaytimeCalculator
import com.lumen.launcher.launch.SupportBundleExporter
import com.lumen.launcher.loaders.gameVersionFromProfileId
import com.lumen.launcher.mods.DependencyAuditReport
import com.lumen.launcher.mods.InstalledMod
import com.lumen.launcher.mods.LoaderKind
import com.lumen.launcher.mods.ModBatchUpdateEvent
import com.lumen.launcher.mods.ModCatalog
import com.lumen.launcher.mods.ModProgress
import com.lumen.launcher.mods.ModProject
import com.lumen.launcher.mods.ModProjectType
import com.lumen.launcher.mods.ModSource
import com.lumen.launcher.mods.ModUpdateCandidate
import com.lumen.launcher.mods.OptimizationPreset
import com.lumen.launcher.mods.OptimizationPresetProgress
import com.lumen.launcher.mods.RecommendedShaderLoader
import com.lumen.launcher.mods.ShaderLoaderAdvisor
import com.lumen.launcher.screenshots.ScreenshotEntry
import com.lumen.launcher.servers.FavouriteServer
import com.lumen.launcher.servers.DirectoryServer
import com.lumen.launcher.servers.LanDiscovery
import com.lumen.launcher.servers.ServerList
import com.lumen.launcher.servers.ServerPing
import com.lumen.launcher.servers.ServerQuery
import com.lumen.launcher.servers.ServerSearchResult
import com.lumen.launcher.servers.ServerSort
import com.lumen.launcher.servers.ServerStatus
import com.lumen.launcher.ui.effects.BackgroundFilePicker
import com.lumen.launcher.ui.effects.validateBackdropImageFile
import com.lumen.launcher.ui.i18n.Localization
import com.lumen.launcher.ui.i18n.Strings
import com.lumen.launcher.ui.screens.INSTALLED_TAB
import com.lumen.launcher.ui.theme.BackgroundMode
import com.lumen.launcher.ui.theme.BackgroundScale
import com.lumen.launcher.ui.theme.ThemeConfig
import com.lumen.launcher.ui.theme.ThemePalette
import com.lumen.launcher.ui.theme.ThemeRuntime
import com.lumen.launcher.ui.theme.ThemeStore
import com.lumen.launcher.updater.ReleaseConfig
import com.lumen.launcher.updater.ReleaseManifest
import com.lumen.launcher.updater.UpdateCheckStatus
import com.lumen.launcher.updater.UpdateProgress
import com.lumen.launcher.updater.UpdateStage
import com.lumen.launcher.util.AppPaths
import com.lumen.launcher.util.ErrorCode
import com.lumen.launcher.util.Files2
import com.lumen.launcher.util.LumenException
import com.lumen.launcher.util.Log
import com.lumen.launcher.util.Platform
import com.lumen.launcher.util.RecoveryAction
import com.lumen.launcher.util.SafePaths
import com.lumen.launcher.util.UrlSafety
import com.lumen.launcher.versions.MinecraftVersion
import com.lumen.launcher.versions.VersionEntry
import com.lumen.launcher.versions.VersionInstaller
import com.lumen.launcher.web.DownloadsWatcher
import com.lumen.launcher.web.PendingDownloadedContent
import com.lumen.launcher.web.WebContentInstaller
import com.lumen.launcher.web.WebContentKind
import com.lumen.launcher.web.WebInstallException
import com.lumen.launcher.web.WebInstallErrorCode
import com.lumen.launcher.worlds.WorldInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.awt.Image
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.UnsupportedFlavorException
import java.nio.file.Path
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.EnumMap
import java.util.Locale

/** Top-level screens. The rail is hidden for [Splash] and [Login]. */
enum class Screen { Splash, Login, Home, Library, Servers, Settings, Diagnostics, Help }

/** Sub-tabs inside the Help screen. Staff and Team are only shown when confirmed by the server. */
enum class HelpTab { AI, TICKETS, STAFF, TEAM }

/** Single chat bubble displayed in the built-in AI assistant. */
data class UiAiChatMessage(
    val id: Long,
    val isUser: Boolean,
    val text: String,
    val timestampMs: Long = System.currentTimeMillis(),
    val isError: Boolean = false,
)

/** What the launcher shows above the content when something needs the user's attention. */
data class Banner(
    val text: String,
    val tone: BannerTone = BannerTone.Error,
    /** Recovery action turned into a button by the shell. */
    val action: RecoveryAction = RecoveryAction.None,
    val actionLabel: String? = null,
)

enum class BannerTone { Error, Warning, Info, Success }

/**
 * Request for the optional-dependency dialog.
 *
 * [projectTitle] is the mod that triggered the dialog; [optional] is the list picked
 * by the resolver. The user selects what is needed, and installation receives exactly that list.
 */
data class OptionalDependencyRequest(
    val projectTitle: String,
    val optional: List<com.lumen.launcher.mods.ModVersion>,
)

/** User decision when installing a shader into an instance that lacks Iris or Oculus. */
enum class ShaderLoaderChoice {
    INSTALL_LOADER_AND_SHADER,
    SHADER_ONLY,
    CANCEL,
}

/** Smart prompt shown before installing a shader pack when no shader loader mod is active. */
data class ShaderLoaderPrompt(
    val shaderTitle: String,
    val instanceName: String,
    val gameVersion: String,
    val loaderKind: LoaderKind?,
    val recommendedLoader: RecommendedShaderLoader?,
)

/** Per-category catalogue state preserved when switching between Mods, Shaders, and Resource packs. */
private data class CatalogueTabSnapshot(
    val query: String = "",
    val page: Int = 1,
    val offset: Int = 0,
    val results: List<ModProject> = emptyList(),
    val totalCount: Int? = null,
    val totalPages: Int? = null,
    val hasMore: Boolean = false,
    val filterSignature: String = "",
)

/** How many ping samples a server's sparkline keeps. */
private const val SPARKLINE_SAMPLES = 30

/**
 * Segmented-tab indices shared by the shell and the screens that draw them.
 *
 * They live here rather than in each screen file because [AppState] publishes the active tab
 * to Discord, and a `private` copy inside a screen would leave two sources of truth for one
 * number — the classic way a new tab lands in the UI while the presence keeps naming the old
 * label. The screens read these instead of declaring their own.
 */
const val TAB_MINE = 0
const val TAB_PUBLIC = 1
const val TAB_LAN = 2
const val TAB_HISTORY = 3

/**
 * The one state holder the UI reads.
 *
 * It is deliberately a plain class with Compose `mutableStateOf` properties: no Android
 * ViewModel machinery, no coroutine scope leaking into composables. Every long operation
 * launches on an IO-backed scope and reports back through these properties, so the UI thread
 * only ever draws.
 */
class AppState(private val services: LauncherServices) {

    private val log = Log.get("AppState")

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var launchJob: Job? = null
    private var catalogueJob: Job? = null
    private var downloadsWatcher: DownloadsWatcher? = null
    private var catalogueSignature: String? = null

    // -- navigation ---------------------------------------------------------

    var screen by mutableStateOf(Screen.Splash)
    var loggedIn by mutableStateOf(false)

    // -- localization -------------------------------------------------------

    var language by mutableStateOf(Localization.currentCode())
        private set

    val strings: Strings get() = Localization.strings

    val isRussian: Boolean get() = Localization.isRussian

    fun selectLanguage(code: String) {
        Localization.select(code)
        language = code
        services.setStoredLanguage(code)
    }

    // -- account ------------------------------------------------------------

    var authState by mutableStateOf<AuthState>(AuthState.Offline)
        private set

    var accountName by mutableStateOf<String?>(null)
        private set

    var accountSession by mutableStateOf<AuthSession?>(null)
        private set

    var deviceCode by mutableStateOf<String?>(null)
        private set

    var verificationUri by mutableStateOf<String?>(null)
        private set

    var signingIn by mutableStateOf(false)
        private set

    var authError by mutableStateOf<String?>(null)
        private set

    /**
     * Screen to return to when the device-code flow ends without a new account; `null` when it
     * was started from the login card itself. Not Compose state: it never affects rendering.
     */
    private var screenBeforeSignIn: Screen? = null

    var renderingProfile by mutableStateOf(false)

    // -- skins & capes ------------------------------------------------------

    var skinBitmap by mutableStateOf<ImageBitmap?>(null)
        private set

    var capeBitmap by mutableStateOf<ImageBitmap?>(null)
        private set

    var skinVariant by mutableStateOf(SkinVariant.CLASSIC)

    var skinShowBack by mutableStateOf(false)

    var skinBusy by mutableStateOf(false)
        private set

    var skinLocalFileName by mutableStateOf<String?>(null)
        private set

    private var skinLocalBytes: ByteArray? = null

    val isMicrosoftAccount: Boolean
        get() = accountSession?.let {
            it.userType != "legacy" && it.accessToken.isNotBlank() && it.accessToken != "0"
        } == true

    // -- instances ----------------------------------------------------------

    var instances by mutableStateOf<List<Instance>>(emptyList())
        private set

    var selectedInstanceId by mutableStateOf<Long?>(null)

    /** True while the instance selector popover is open; the pill in the library header opens it. */
    var showInstancePicker by mutableStateOf(false)

    /** Open instance editor; null means no editor is shown. */
    var instanceEditor by mutableStateOf<InstanceEditorState?>(null)
        private set

    var editorModCount by mutableStateOf(0)
        private set

    var lastPlayedAt by mutableStateOf<Map<Long, Long>>(emptyMap())
        private set

    val selectedInstance: Instance?
        get() = instances.firstOrNull { it.id == selectedInstanceId } ?: instances.firstOrNull()

    // -- launching ----------------------------------------------------------

    var launching by mutableStateOf(false)
        private set

    var launchStage by mutableStateOf<String?>(null)
        private set

    var launchProgress by mutableStateOf<Float?>(null)
        private set

    var gameRunning by mutableStateOf(false)
        private set

    var gameSessionStartedAt by mutableStateOf<Long?>(null)
        private set

    /** Live game output mirrored for the crash/log panel. */
    var gameLogTail by mutableStateOf<List<String>>(emptyList())
        private set

    /** Cumulative recorded playtime across all completed launches in SQLite. */
    var totalPlaytimeMs by mutableStateOf(0L)
        private set

    val formattedPlaytime: String
        get() {
            val parts = PlaytimeCalculator.toHoursAndMinutes(totalPlaytimeMs)
            return if (parts.hours > 0L) {
                Localization.format("playtime.hoursMinutes", parts.hours, parts.minutes)
            } else {
                Localization.format("playtime.minutesOnly", parts.minutes)
            }
        }

    // -- versions -----------------------------------------------------------

    var versions by mutableStateOf<List<VersionEntry>>(emptyList())
        private set

    var versionsLoading by mutableStateOf(false)
        private set

    var versionsError by mutableStateOf<String?>(null)
        private set

    var versionsOfflineNote by mutableStateOf<String?>(null)
        private set

    // -- library / catalogue ------------------------------------------------

    var catalogueType by mutableStateOf(ModProjectType.MOD)
    var selectedTab by mutableStateOf(0)
    var catalogueQuery by mutableStateOf("")
    var catalogueSource by mutableStateOf(ModSource.MODRINTH)
    var catalogueResults by mutableStateOf<List<ModProject>>(emptyList())
        private set

    /** 1-based current page; reset to 1 whenever the query, tab, instance or source changes. */
    var cataloguePage by mutableStateOf(1)
        private set

    /** 0-based offset of the currently loaded page. */
    var catalogueOffset by mutableStateOf(0)
        private set

    var cataloguePageSize by mutableStateOf(com.lumen.launcher.mods.CatalogPageResult.DEFAULT_PAGE_SIZE)
        private set

    var catalogueTotalCount by mutableStateOf<Int?>(null)
        private set

    var catalogueTotalPages by mutableStateOf<Int?>(null)
        private set

    var catalogueHasMore by mutableStateOf(false)
        private set

    var isLoadingPage by mutableStateOf(false)
        private set

    var catalogueLoading by mutableStateOf(false)
        private set

    var catalogueError by mutableStateOf<String?>(null)
        private set

    /** When true, catalogue search filters results by the active instance's Minecraft version. */
    var filterCatalogueByGameVersion by mutableStateOf(true)
        private set

    /** Optional category filter inside the "Installed" tab (`null` shows all content types). */
    var installedTypeFilter by mutableStateOf<ContentType?>(null)

    private val catalogueSnapshots = EnumMap<ModProjectType, CatalogueTabSnapshot>(ModProjectType::class.java)

    /** Smart shader-loader dialog state; non-null while waiting for the user's choice. */
    var shaderLoaderPrompt by mutableStateOf<ShaderLoaderPrompt?>(null)
        private set

    private var shaderLoaderContinuation: kotlinx.coroutines.CancellableContinuation<ShaderLoaderChoice>? = null

    /** Result of the latest "Check dependencies" scan on installed mods. */
    var dependencyAuditReport by mutableStateOf<DependencyAuditReport?>(null)
        private set

    var dependencyAuditChecking by mutableStateOf(false)
        private set

    var dependencyAuditInstalling by mutableStateOf(false)
        private set

    // -- background instance cloning ----------------------------------------

    var cloneDialogTarget by mutableStateOf<Instance?>(null)
        private set

    var cloneSuggestedName by mutableStateOf("")
        private set

    var cloneSavesSizeMb by mutableStateOf(0L)
        private set

    var cloneBusy by mutableStateOf(false)
        private set

    var cloneCopiedFiles by mutableStateOf(0)
        private set

    var cloneError by mutableStateOf<String?>(null)
        private set

    private var cloneJob: Job? = null

    // -- external launcher import -------------------------------------------

    var externalImportDialogOpen by mutableStateOf(false)
        private set

    var externalProfiles by mutableStateOf<List<DiscoveredExternalProfile>>(emptyList())
        private set

    var externalSelectedProfile by mutableStateOf<DiscoveredExternalProfile?>(null)
        private set

    var externalDiscoveryLoading by mutableStateOf(false)
        private set

    var externalImportBusy by mutableStateOf(false)
        private set

    var externalImportProgressText by mutableStateOf<String?>(null)
        private set

    var externalImportProgressFraction by mutableStateOf<Float?>(null)
        private set

    var externalImportError by mutableStateOf<String?>(null)
        private set

    private var externalImportJob: Job? = null

    var installedMods by mutableStateOf<List<InstalledMod>>(emptyList())
        private set

    var modActionInFlight by mutableStateOf<String?>(null)
        private set

    var modProgressText by mutableStateOf<String?>(null)
        private set

    // -- mass mod updates & optimization presets ----------------------------

    var modUpdates by mutableStateOf<List<ModUpdateCandidate>>(emptyList())
        private set

    var modUpdatesChecking by mutableStateOf(false)
        private set

    var modBatchUpdating by mutableStateOf(false)
        private set

    var modBatchProgress by mutableStateOf<Float?>(null)
        private set

    var modBatchStatusText by mutableStateOf<String?>(null)
        private set

    var latestModBackupDir by mutableStateOf<Path?>(null)
        private set

    @set:JvmName("setBackupWorldsBeforeModUpdateValue")
    var backupWorldsBeforeModUpdate by mutableStateOf(services.storedBackupWorldsBeforeModUpdate())
        private set

    var presetApplying by mutableStateOf(false)
        private set

    var presetStatusText by mutableStateOf<String?>(null)
        private set

    // -- screenshots & manual world backup ----------------------------------

    var screenshots by mutableStateOf<List<ScreenshotEntry>>(emptyList())
        private set

    var screenshotsLoading by mutableStateOf(false)
        private set

    var worldBackupInFlight by mutableStateOf<String?>(null)
        private set

    private val screenshotThumbnailCache = object : LinkedHashMap<String, ImageBitmap>(48, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean =
            size > 48
    }

    var installedFilter by mutableStateOf(false)

    /** Target world directory name under `saves/` when installing datapacks. */
    var datapackWorldName by mutableStateOf<String?>(null)
    var datapackWorlds by mutableStateOf<List<String>>(emptyList())
        private set

    /** Everything installed in the selected instance, all four kinds at once. */
    var installedContent by mutableStateOf<List<InstalledContent>>(emptyList())
        private set

    var installedContentLoading by mutableStateOf(false)
        private set

    /** Toggle persisted in the `meta` table and reflected in the settings row. */
    var autoWatchDownloads: Boolean by mutableStateOf(false)
        private set

    /** One pending browser download offered for one-click installation. */
    var pendingDownloadedContent by mutableStateOf<PendingDownloadedContent?>(null)
        private set

    /** True while a URL or local-file web installation is running. */
    var webInstallInFlight by mutableStateOf(false)
        private set

    /** Monotonically increasing counter incremented after a successful URL install so the input can clear. */
    var webInstallSuccessCount by mutableStateOf(0)
        private set

    /** True while a supported file is being dragged over the launcher window. */
    var isFileDropHovering by mutableStateOf(false)

    // -- servers ------------------------------------------------------------

    var servers by mutableStateOf<List<FavouriteServer>>(emptyList())
        private set

    var serverStatuses by mutableStateOf<Map<String, ServerStatus?>>(emptyMap())
        private set

    var serversRefreshing by mutableStateOf(false)
        private set

    /** Full live catalog; no 10-row cap. Populated by [loadServerCatalog]. */
    var serverCatalog by mutableStateOf<List<DirectoryServer>>(emptyList())
        private set

    var serverCatalogLoading by mutableStateOf(false)
        private set

    var serverCatalogSource by mutableStateOf("fallback")
        private set

    /** Results of the last [searchServers] call, ready for the Step 2 browser UI. */
    var serverSearchResults by mutableStateOf<List<ServerSearchResult>>(emptyList())
        private set

    var serverSearchLoading by mutableStateOf(false)
        private set

    var serverSearchQuery by mutableStateOf("")
        private set

    var serverSort by mutableStateOf(ServerSort.PLAYERS)

    /** Close hides the window in the tray; Exit in the tray still terminates the JVM. */
    @set:JvmName("setMinimizeToTrayOnCloseValue")
    var minimizeToTrayOnClose by mutableStateOf(true)

    /** Which server tab is open: 0 mine, 1 public, 2 LAN, 3 history. */
    var serverTab by mutableStateOf(0)

    /** Worlds the LAN sweep found, as raw data (they are not persisted until played). */
    var lanWorlds by mutableStateOf<List<com.lumen.launcher.servers.LanWorld>>(emptyList())
        private set

    var lanScanning by mutableStateOf(false)
        private set

    var lanError by mutableStateOf<String?>(null)
        private set

    /** Last 30 ping samples per `host:port`, oldest first — the sparkline series. */
    var pingHistory by mutableStateOf<Map<String, List<Long>>>(emptyMap())
        private set

    /** Entry being edited in the Add/Edit dialog; null means the dialog is closed. */
    var editingServer by mutableStateOf<FavouriteServer?>(null)

    // -- settings -----------------------------------------------------------

    /** Physical system RAM in MiB detected via standard `OperatingSystemMXBean`. */
    val physicalRamMb: Long = MemoryAdvisor.detectPhysicalRamMb()

    var memoryMb by mutableStateOf(defaultMemoryMb(services))
    var globalJvmPreset by mutableStateOf(services.storedDefaultJvmPreset())
        private set
    var jvmPresetWarning by mutableStateOf<String?>(null)
        private set
    var editorJvmPresetWarning by mutableStateOf<String?>(null)
        private set
    var autoDependencies by mutableStateOf(services.storedAutoDependencies())
        private set
    var checkModUpdates by mutableStateOf(true)
    var autoBackupWorlds by mutableStateOf(true)
    var discordPresence by mutableStateOf(services.storedDiscordPresence())

    /** Discord application id being edited; see `saveDiscordClientId`. */
    var discordClientIdText by mutableStateOf(services.discordClientId())

    /**
     * Whether a Discord application id is in force at all (saved or from the environment).
     *
     * Derived from the service rather than from the text field: clearing the field while
     * `LUMEN_DISCORD_CLIENT_ID` is set must still report presence as configured.
     */
    var discordClientIdConfigured by mutableStateOf(services.discordClientId().isNotEmpty())

    /**
     * Microsoft application client ID entered by the user.
     *
     * It is not a secret, so it is shown openly and saved by a button: a partially typed ID must not
     * replace the working config on every keystroke.
     */
    var microsoftClientIdText by mutableStateOf(services.microsoftClientId())
    var microsoftClientIdConfigured by mutableStateOf(services.microsoftClientId().isNotEmpty())

    /**
     * CurseForge key currently being entered by the user.
     *
     * The saved key never enters screen state: the field always starts empty,
     * with only a "set / not set" flag beside it. This keeps the key out of screen snapshots,
     * support bundles and logs.
     */
    var curseForgeKeyText by mutableStateOf("")
    var curseForgeKeyConfigured by mutableStateOf(services.curseForgeApiKey() != null)
    var curseForgeKeySource: com.lumen.launcher.mods.CurseForgeKeySource by mutableStateOf(
        services.resolvedCurseForgeKey().source,
    )

    /** A bundled key revoked by CurseForge is reported here without ever showing the key. */
    var curseForgeKeyRevoked by mutableStateOf(false)

    /**
     * Stream mode: mask paths, server addresses and world seeds.
     *
     * Deliberately not persisted: an enabled mode after restart would be an unpleasant
     * surprise ("why is everything masked?"); during a stream it is enabled for the session only.
     */
    var streamerMode by mutableStateOf(com.lumen.launcher.util.DisplayMode.isStreamer)

    fun toggleStreamerMode(enabled: Boolean) {
        streamerMode = enabled
        com.lumen.launcher.util.DisplayMode.setStreamer(enabled)
    }

    // -- appearance ---------------------------------------------------------

    /**
     * The active theme, mirrored into state so the settings screen can render controls for it.
     *
     * The real source of truth is [ThemeRuntime] — every palette getter reads it — but a plain
     * `mutableStateOf` mirror lets the editor's switches and sliders recompose without reaching
     * for a runtime singleton from the UI, and keeps AppState the one door the screens use.
     */
    var themeConfig by mutableStateOf(ThemeRuntime.config)
        private set

    var themePalette: ThemePalette by mutableStateOf(ThemeRuntime.palette)
        private set

    /**
     * Publish a theme immediately.
     *
     * [persist] is false while a slider is being dragged: repainting must be instant, but writing
     * `theme.json` on every pointer move would hammer the disk. The screen persists on release.
     */
    fun applyTheme(next: ThemeConfig, persist: Boolean = true) {
        val normalized = next.normalized()
        ThemeRuntime.apply(normalized)
        themeConfig = ThemeRuntime.config
        themePalette = ThemeRuntime.palette
        if (!persist) return
        scope.launch {
            runCatching { ThemeStore.save(normalized) }
                .onFailure {
                    banner = Banner(Localization.format("ui.0002", it.message ?: Localization.format("ui.0182")))
                }
        }
    }

    fun resetTheme() {
        applyTheme(ThemeConfig())
        banner = Banner(Localization.format("ui.0003"), BannerTone.Info)
    }

    fun exportTheme() {
        val target = withFileDialog(java.awt.FileDialog.SAVE) { dialog ->
            dialog.file = "lumen-theme.json"
            dialog.setFilenameFilter { _, name -> name.endsWith(".json", ignoreCase = true) }
        } ?: return
        scope.launch {
            runCatching { ThemeStore.export(themeConfig, Path.of(target)) }
                .onFailure { banner = Banner(Localization.format("ui.0004", it.message ?: Localization.format("ui.0182"))) }
                .onSuccess { banner = Banner(Localization.format("ui.0005", target), BannerTone.Success) }
        }
    }

    fun importTheme() {
        val source = withFileDialog(java.awt.FileDialog.LOAD) { dialog ->
            dialog.setFilenameFilter { _, name -> name.endsWith(".json", ignoreCase = true) }
        } ?: return
        scope.launch {
            runCatching { ThemeStore.import(Path.of(source)) }
                .onFailure { banner = Banner(Localization.format("ui.0006", it.message ?: Localization.format("ui.0182"))) }
                .onSuccess {
                    applyTheme(it)
                    banner = Banner(Localization.format("ui.0007"), BannerTone.Success)
                }
        }
    }

    private var backgroundPickerOpen by mutableStateOf(false)
    private var lastReportedFailedBackgroundPath: String? = null

    /**
     * Copy a wallpaper image or animated GIF into `%APPDATA%\Lumen\backgrounds` and use it.
     *
     * Validates decoding through Skia first so corrupt files fail cleanly with a banner instead of
     * overwriting the active theme, then copies atomically (`*.part` + move) so deleting the
     * original from Downloads never breaks the background.
     */
    fun setThemeBackgroundImage(source: Path) {
        val extension = source.fileName.toString().substringAfterLast('.', "").lowercase()
        if (extension !in setOf("png", "jpg", "jpeg", "webp", "gif", "bmp")) {
            banner = Banner(Localization.format("ui.0008"))
            return
        }
        scope.launch {
            val valid = withContext(Dispatchers.IO) { validateBackdropImageFile(source) }
            if (!valid) {
                banner = Banner(Localization.tr("theme.imageDecodeError"))
                return@launch
            }
            val copied = runCatching {
                withContext(Dispatchers.IO) {
                    val dir = AppPaths.root.resolve("backgrounds")
                    Files2.ensureDir(dir)
                    val target = SafePaths.resolveLeafFile(dir, "wallpaper-${System.currentTimeMillis()}.$extension")
                    val part = Files2.partFile(target)
                    try {
                        java.nio.file.Files.copy(source, part, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                        Files2.atomicMove(part, target)
                    } catch (t: Throwable) {
                        runCatching { java.nio.file.Files.deleteIfExists(part) }
                        throw t
                    }
                    target
                }
            }.getOrElse { t ->
                banner = Banner(Localization.format("ui.0009", t.message ?: Localization.format("ui.0182")))
                return@launch
            }
            lastReportedFailedBackgroundPath = null
            applyTheme(themeConfig.copy(background = BackgroundMode.IMAGE, imagePath = copied.toString()))
        }
    }

    fun pickThemeBackgroundImage() {
        if (backgroundPickerOpen) return
        backgroundPickerOpen = true
        val title = Localization.tr("theme.chooseImageDialogTitle")
        val imageFilter = Localization.tr("theme.imageFilterLabel")
        val allFilter = Localization.tr("theme.allFilesFilterLabel")
        scope.launch {
            val picked = try {
                withContext(Dispatchers.IO) {
                    BackgroundFilePicker.pickImageOrGif(
                        title = title,
                        imageFilterLabel = imageFilter,
                        allFilesFilterLabel = allFilter,
                    )
                }
            } finally {
                backgroundPickerOpen = false
            }
            if (!picked.isNullOrBlank()) {
                setThemeBackgroundImage(Path.of(picked))
            }
        }
    }

    /** Restore the default animated Christmas tree backdrop and clear any custom wallpaper path. */
    fun resetThemeBackground() {
        lastReportedFailedBackgroundPath = null
        applyTheme(
            themeConfig.copy(
                background = BackgroundMode.CHRISTMAS_TREE,
                imagePath = null,
                imageBlur = 0f,
                imageDarken = 0.45f,
                imageScale = BackgroundScale.FILL,
                imagePosition = 0.5f,
            ),
        )
        banner = Banner(Localization.tr("theme.backgroundResetDone"), BannerTone.Info)
    }

    /** Surface a warning banner once when a saved custom wallpaper file is missing or corrupt. */
    fun reportBackgroundImageFailed(path: String) {
        if (lastReportedFailedBackgroundPath == path) return
        lastReportedFailedBackgroundPath = path
        log.warn("Не удалось загрузить пользовательский фон: {}", path)
        banner = Banner(
            Localization.tr("theme.imageMissingBanner"),
            BannerTone.Warning,
            RecoveryAction.ReopenSettings,
            Localization.format("ui.0011"),
        )
    }

    var javaPathText by mutableStateOf(AppPaths.javaRuntime(LauncherServices.DEFAULT_JAVA_MAJOR).toString())
    var gameDirText by mutableStateOf(AppPaths.instances.toString())

    /** Allocation bounds offered by the settings slider: at least 1 GiB, never past half the RAM. */
    val memoryRange: IntRange get() = services.instances.memoryRange()

    // -- updates & support --------------------------------------------------

    /** Callback supplied by Main to cleanly release DB, tray, and lock before running an installer. */
    var onExitForUpdate: ((Path) -> Unit)? = null

    @set:JvmName("setUpdateIncludePrereleasesValue")
    var updateIncludePrereleases by mutableStateOf(services.storedUpdateIncludePrereleases())
        private set

    var updateChecking by mutableStateOf(false)
        private set

    var availableUpdate by mutableStateOf<ReleaseManifest?>(null)
        private set

    var updateStatusText by mutableStateOf<String?>(null)
        private set

    var updateStatusIsError by mutableStateOf(false)
        private set

    var updateProgress by mutableStateOf<UpdateProgress?>(null)
        private set

    var updateDialogOpen by mutableStateOf(false)

    var supportBundleExporting by mutableStateOf(false)
        private set

    var updateSnoozedVersion by mutableStateOf<String?>(null)
        private set

    private var updateDownloadJob: Job? = null

    /** Shown as an unobtrusive pill in the title bar when an available update is snoozed. */
    val titleBarUpdateVersion: String?
        get() = availableUpdate?.version?.takeIf { loggedIn && updateSnoozedVersion == it }

    fun openUpdateDialog() {
        if (availableUpdate != null) updateDialogOpen = true
    }

    fun dismissUpdateDialog() {
        if (availableUpdate != null) updateSnoozedVersion = availableUpdate?.version
        updateDialogOpen = false
    }

    // -- Lumen Cloud (AI assistant, tickets, helper panel, team) -------------

    /** Updated by the shell so background ticket polling pauses when minimized or unfocused. */
    var windowActive by mutableStateOf(true)

    var cloudUrlText by mutableStateOf(services.effectiveCloudUrl())
    var cloudConfigured by mutableStateOf(services.cloud.isConfigured())
        private set
    var cloudOffline by mutableStateOf(false)
        private set
    var cloudUser by mutableStateOf<CloudUser?>(null)
        private set
    var cloudAuthBusy by mutableStateOf(false)
        private set
    var cloudAuthError by mutableStateOf<String?>(null)
        private set

    var helpTab by mutableStateOf(HelpTab.AI)
        private set

    var aiMessages by mutableStateOf<List<UiAiChatMessage>>(emptyList())
        private set
    var aiBusy by mutableStateOf(false)
        private set
    var aiRemainingToday by mutableStateOf<Int?>(null)
        private set
    var aiError by mutableStateOf<String?>(null)
        private set
    var pendingCrashAnalysisSnippet by mutableStateOf<String?>(null)
        private set
    private var nextAiMessageId = 1L

    var myTickets by mutableStateOf<List<CloudTicket>>(emptyList())
        private set
    var ticketsLoading by mutableStateOf(false)
        private set
    var ticketSubmitting by mutableStateOf(false)
        private set
    var selectedTicketDetail by mutableStateOf<CloudTicketDetail?>(null)
        private set
    var ticketDetailLoading by mutableStateOf(false)
        private set
    var unreadTicketIds by mutableStateOf<Set<Long>>(emptySet())
        private set
    val hasUnreadTickets: Boolean get() = unreadTicketIds.isNotEmpty()

    @set:JvmName("setStaffStatusFilterValue")
    var staffStatusFilter by mutableStateOf<CloudTicketStatus?>(null)
        private set
    var staffTickets by mutableStateOf<List<CloudTicket>>(emptyList())
        private set
    var staffLoading by mutableStateOf(false)
        private set

    var teamSearchQuery by mutableStateOf("")
    var teamUsers by mutableStateOf<List<CloudUser>>(emptyList())
        private set
    var teamLoading by mutableStateOf(false)
        private set
    var teamBusyUserId by mutableStateOf<Long?>(null)
        private set
    var pendingTeamRoleChange by mutableStateOf<Pair<CloudUser, CloudRole>?>(null)
        private set

    // -- Owner announcements (Home banner) ----------------------------------

    var activeAnnouncement by mutableStateOf<CloudAnnouncement?>(null)
        private set
    var dismissedAnnouncementId by mutableStateOf<String?>(null)
        private set
    var announcementSubmitting by mutableStateOf(false)
        private set
    var announcementError by mutableStateOf<String?>(null)
        private set

    val visibleAnnouncement: CloudAnnouncement?
        get() = activeAnnouncement?.takeIf { it.id.isNotBlank() && it.id != dismissedAnnouncementId }

    private var cloudPollJob: Job? = null
    private val seenTicketSnapshots = LinkedHashMap<Long, Pair<Long, Int>>()

    // -- Lumen Share (LMN-XXXX) ---------------------------------------------

    var shareDialogOpen by mutableStateOf(false)
        private set
    var shareBusy by mutableStateOf(false)
        private set
    var shareUpdateBusy by mutableStateOf(false)
        private set
    var sharedPackResult by mutableStateOf<SharedInstanceResult?>(null)
        private set
    var shareError by mutableStateOf<String?>(null)
        private set

    var importShareDialogOpen by mutableStateOf(false)
        private set
    var importShareBusy by mutableStateOf(false)
        private set
    var importShareStageText by mutableStateOf<String?>(null)
        private set
    var importShareSummary by mutableStateOf<ShareImportSummary?>(null)
        private set
    var importShareError by mutableStateOf<String?>(null)
        private set

    var shareSyncDialogOpen by mutableStateOf(false)
        private set
    var shareSyncChecking by mutableStateOf(false)
        private set
    var shareSyncBusy by mutableStateOf(false)
        private set
    var shareSyncDiff by mutableStateOf<ShareSyncDiff?>(null)
        private set
    var shareSyncStageText by mutableStateOf<String?>(null)
        private set
    var shareSyncSummary by mutableStateOf<ShareSyncSummary?>(null)
        private set
    var shareSyncError by mutableStateOf<String?>(null)
        private set

    // -- banner -------------------------------------------------------------

    var banner by mutableStateOf<Banner?>(null)

    fun dismissBanner() {
        if (banner?.action == RecoveryAction.OpenUpdateDialog) {
            updateSnoozedVersion = availableUpdate?.version
        }
        banner = null
    }

    // =======================================================================
    // Bootstrap
    // =======================================================================

    /** Called once from the window: load everything the shell needs, then leave the splash. */
    fun bootstrap() {
        val migration = services.prepareDirectories()
        refreshCurseForgeKeyState()
        applyCurseForgeMigration(migration?.message)

        runCatching { ThemeStore.load() }
            .onSuccess {
                ThemeRuntime.apply(it)
                themeConfig = ThemeRuntime.config
                themePalette = ThemeRuntime.palette
            }
            .onFailure {
                log.warn("Тема не загружена, используется стандартная: {}", it.message)
                banner = Banner(
                    Localization.format("ui.0010"),
                    BannerTone.Warning,
                    RecoveryAction.ReopenSettings,
                    Localization.format("ui.0011"),
                )
            }

        services.storedLanguage()?.let { code ->
            Localization.select(code)
            language = code
        }

        // The tray preference is read before the window close handler can use it; an absent
        // value means the documented default, so an existing installation keeps its old behaviour.
        minimizeToTrayOnClose = services.storedMinimizeToTrayOnClose() ?: true
        autoWatchDownloads = services.storedAutoWatchDownloads()
        updateIncludePrereleases = services.storedUpdateIncludePrereleases()
        backupWorldsBeforeModUpdate = services.storedBackupWorldsBeforeModUpdate()
        autoDependencies = services.storedAutoDependencies()
        globalJvmPreset = services.storedDefaultJvmPreset()
        dismissedAnnouncementId = services.storedDismissedAnnouncementId()
        if (autoWatchDownloads) startDownloadsWatcher()

        scope.launch {
            val minimumSplash = 900L
            val startedAt = System.currentTimeMillis()

            runCatching { refreshAccount() }
            runCatching { reloadInstances() }

            val elapsed = System.currentTimeMillis() - startedAt
            if (elapsed < minimumSplash) {
                kotlinx.coroutines.delay(minimumSplash - elapsed)
            }

            loggedIn = authState is AuthState.SignedIn
            screen = if (loggedIn) Screen.Home else Screen.Login
            if (loggedIn) loadVersions()
            startPresenceIfEnabled()
            // Silent non-blocking update check after bootstrap so network issues never stall startup.
            checkForUpdates(manual = false)
            initCloudOnStartup()
        }
    }

    private suspend fun refreshAccount() {
        val session = runCatching { services.auth.ensureFresh() }.getOrNull()
            ?: (services.auth.state() as? AuthState.SignedIn)?.session
        if (session != null) {
            authState = AuthState.SignedIn(session)
            accountSession = session
            accountName = session.profile.name
        } else {
            val stored = services.auth.lastAccountName()
            accountName = stored
            authState = AuthState.Offline
            accountSession = null
        }
        refreshActiveAccountSkin()
    }

    /** Reload the account view after a sign-in or sign-out. */
    fun refreshAccountState() {
        scope.launch { refreshAccount() }
    }

    // =======================================================================
    // Authentication
    // =======================================================================

    fun signInWithMicrosoft() {
        if (signingIn) return
        // The device code is painted by the login card only. Starting the flow from Settings
        // would open the browser and leave the user with no code to type, so the card is shown
        // first; a failed attempt returns to the screen the user came from.
        screenBeforeSignIn = if (screen == Screen.Login) null else screen
        screen = Screen.Login
        signingIn = true
        authError = null
        deviceCode = null
        verificationUri = null

        scope.launch {
            try {
                val session = services.auth.signInWithDeviceCode { code, uri ->
                    deviceCode = code
                    verificationUri = uri
                    openBrowser(uri)
                }
                authState = AuthState.SignedIn(session)
                accountSession = session
                accountName = session.profile.name
                loggedIn = true
                deviceCode = null
                verificationUri = null
                screen = Screen.Home
                loadVersions()
            } catch (e: LumenException) {
                authError = e.userMessage
                banner = Banner(e.userMessage, BannerTone.Error, e.action, actionLabel(e.action))
            } catch (t: Throwable) {
                log.warn("Вход Microsoft не удался: {}", t.message)
                authError = Localization.format("ui.0012")
            } finally {
                signingIn = false
                deviceCode = null
                verificationUri = null
                // Success leaves the app on Home; anything else goes back where it started.
                if (screen == Screen.Login) screenBeforeSignIn?.let { screen = it }
                screenBeforeSignIn = null
            }
        }
    }

    fun signInOffline(nickname: String) {
        val error = services.auth.validateNickname(nickname)
        if (error != null) {
            authError = error
            return
        }
        val session = services.auth.offline(nickname)
        authState = AuthState.SignedIn(session)
        accountSession = session
        accountName = nickname
        authError = null
        loggedIn = true
        screen = Screen.Home
        loadVersions()
        refreshActiveAccountSkin()
    }

    fun signOut() {
        scope.launch {
            runCatching { services.auth.signOut() }
            authState = AuthState.Offline
            accountSession = null
            accountName = null
            loggedIn = false
            skinBitmap = null
            capeBitmap = null
            skinLocalFileName = null
            skinLocalBytes = null
            skinShowBack = false
            screen = Screen.Login
        }
    }

    // =======================================================================
    // Skins & Capes
    // =======================================================================

    fun refreshSkinProfile() {
        val session = accountSession ?: return
        if (!isMicrosoftAccount || skinBusy) return
        scope.launch {
            skinBusy = true
            try {
                val profile = withContext(Dispatchers.IO) {
                    services.skins.fetchProfile(session.accessToken)
                }
                val updated = session.copy(profile = profile)
                accountSession = updated
                authState = AuthState.SignedIn(updated)
                skinLocalFileName = null
                skinLocalBytes = null
                loadSkinTextures(profile)
            } catch (t: Throwable) {
                log.warn("Не удалось обновить профиль скина: {}", t.message)
                banner = Banner(t.message ?: Localization.tr("skin.loadProfileError"), BannerTone.Error)
            } finally {
                skinBusy = false
            }
        }
    }

    fun previewLocalSkin(path: java.nio.file.Path) {
        scope.launch {
            try {
                val maxBytes = if (isMicrosoftAccount) SkinService.MAX_SKIN_BYTES else SkinService.MAX_LOCAL_SKIN_BYTES
                val bytes = withContext(Dispatchers.IO) {
                    if (!java.nio.file.Files.isRegularFile(path)) return@withContext ByteArray(0)
                    val size = java.nio.file.Files.size(path)
                    if (size <= 0L || size > maxBytes.toLong()) {
                        return@withContext ByteArray(maxBytes + 1)
                    }
                    java.nio.file.Files.readAllBytes(path)
                }
                val check = SkinService.validatePng(bytes, maxBytes = maxBytes)
                if (!check.valid) {
                    banner = Banner(check.error ?: Localization.tr("skin.invalidPngError"), BannerTone.Error)
                    return@launch
                }
                val bitmap = withContext(Dispatchers.IO) {
                    java.io.ByteArrayInputStream(bytes).use { loadImageBitmap(it) }
                }
                skinBitmap = bitmap
                skinLocalBytes = bytes
                skinLocalFileName = path.fileName.toString()
            } catch (t: Throwable) {
                log.warn("Не удалось открыть PNG скина: {}", t.message)
                banner = Banner(t.message ?: Localization.tr("skin.readFileError"), BannerTone.Error)
            }
        }
    }

    fun uploadSelectedSkin() {
        val session = accountSession ?: return
        val bytes = skinLocalBytes ?: return
        if (!isMicrosoftAccount || skinBusy) return
        scope.launch {
            skinBusy = true
            try {
                val profile = withContext(Dispatchers.IO) {
                    services.skins.uploadSkin(session.accessToken, bytes, skinVariant)
                }
                val updated = session.copy(profile = profile)
                accountSession = updated
                authState = AuthState.SignedIn(updated)
                skinLocalFileName = null
                skinLocalBytes = null
                loadSkinTextures(profile)
                banner = Banner(Localization.format("skin.uploaded"), BannerTone.Info)
            } catch (t: Throwable) {
                log.warn("Не удалось загрузить скин: {}", t.message)
                banner = Banner(t.message ?: Localization.tr("skin.uploadError"), BannerTone.Error)
            } finally {
                skinBusy = false
            }
        }
    }

    fun equipCape(capeId: String?) {
        val session = accountSession ?: return
        if (!isMicrosoftAccount || skinBusy) return
        scope.launch {
            skinBusy = true
            try {
                val profile = withContext(Dispatchers.IO) {
                    if (capeId == null) {
                        services.skins.hideCape(session.accessToken)
                    } else {
                        services.skins.setActiveCape(session.accessToken, capeId)
                    }
                }
                val updated = session.copy(profile = profile)
                accountSession = updated
                authState = AuthState.SignedIn(updated)
                loadSkinTextures(profile)
                banner = Banner(Localization.format("skin.capeUpdated"), BannerTone.Info)
            } catch (t: Throwable) {
                log.warn("Не удалось обновить плащ: {}", t.message)
                banner = Banner(t.message ?: Localization.tr("skin.capeError"), BannerTone.Error)
            } finally {
                skinBusy = false
            }
        }
    }

    private fun currentAccountSkinKey(): String {
        val session = accountSession
        val uuid = session?.profile?.uuid?.takeIf { it.isNotBlank() }
        val name = (session?.profile?.name ?: accountName).orEmpty()
        return if (isMicrosoftAccount && uuid != null) "ms_$uuid" else "offline_${name.lowercase()}"
    }

    /** Load the active account's skin from local storage, Mojang UUID, or Ely.by fallback. */
    fun refreshActiveAccountSkin() {
        val name = accountSession?.profile?.name ?: accountName
        if (name.isNullOrBlank()) {
            skinBitmap = null
            capeBitmap = null
            return
        }
        val key = currentAccountSkinKey()
        val uuid = accountSession?.profile?.uuid
        val profile = accountSession?.profile
        val microsoft = isMicrosoftAccount
        scope.launch {
            val stored = withContext(Dispatchers.IO) {
                runCatching {
                    services.skins.resolveAccountSkin(
                        accountKey = key,
                        uuid = uuid,
                        nickname = name,
                        isMicrosoft = microsoft,
                        profile = profile,
                    )
                }.getOrNull()
            }
            if (stored != null) {
                val (sBmp, cBmp) = withContext(Dispatchers.IO) {
                    val s = runCatching {
                        java.nio.file.Files.newInputStream(stored.skinPath).use { loadImageBitmap(it) }
                    }.getOrNull()
                    val c = stored.capePath?.let { path ->
                        runCatching { java.nio.file.Files.newInputStream(path).use { loadImageBitmap(it) } }.getOrNull()
                    }
                    s to c
                }
                skinBitmap = sBmp
                capeBitmap = cBmp
                skinVariant = stored.variant
                skinLocalFileName = if (stored.isLocalOverride) stored.skinPath.fileName.toString() else null
            } else {
                skinBitmap = null
                capeBitmap = null
            }
        }
    }

    /**
     * Validate a user-selected PNG (`64x64` or `64x32`), save it atomically under
     * `%APPDATA%\Lumen\skins\`, and upload it to Mojang when signed in with Microsoft.
     */
    fun applyCustomSkinPng(path: java.nio.file.Path) {
        if (skinBusy) return
        scope.launch {
            skinBusy = true
            try {
                val maxBytes = if (isMicrosoftAccount) SkinService.MAX_SKIN_BYTES else SkinService.MAX_LOCAL_SKIN_BYTES
                val bytes = withContext(Dispatchers.IO) {
                    if (!java.nio.file.Files.isRegularFile(path)) return@withContext ByteArray(0)
                    val size = java.nio.file.Files.size(path)
                    if (size <= 0L || size > maxBytes.toLong()) {
                        return@withContext ByteArray(maxBytes + 1)
                    }
                    java.nio.file.Files.readAllBytes(path)
                }
                val check = SkinService.validatePng(bytes, maxBytes = maxBytes)
                if (!check.valid) {
                    banner = Banner(check.error ?: Localization.tr("skin.invalidPngError"), BannerTone.Error)
                    return@launch
                }
                val saved = withContext(Dispatchers.IO) {
                    services.skins.saveLocalSkin(currentAccountSkinKey(), bytes, skinVariant)
                }
                val bitmap = withContext(Dispatchers.IO) {
                    java.io.ByteArrayInputStream(bytes).use { loadImageBitmap(it) }
                }
                skinBitmap = bitmap
                skinLocalBytes = bytes
                skinLocalFileName = path.fileName.toString()
                val session = accountSession
                if (isMicrosoftAccount && session != null) {
                    val profile = withContext(Dispatchers.IO) {
                        services.skins.uploadSkin(session.accessToken, bytes, skinVariant)
                    }
                    val updated = session.copy(profile = profile)
                    accountSession = updated
                    authState = AuthState.SignedIn(updated)
                    loadSkinTextures(profile)
                    banner = Banner(Localization.format("skin.uploaded"), BannerTone.Success)
                } else {
                    log.info("Saved local offline skin: {}", saved.skinPath)
                    banner = Banner(Localization.format("skin.localSaved", path.fileName.toString()), BannerTone.Success)
                }
            } catch (t: Throwable) {
                log.warn("Failed to apply custom PNG skin: {}", t.message)
                banner = Banner(t.message ?: Localization.tr("skin.readFileError"), BannerTone.Error)
            } finally {
                skinBusy = false
            }
        }
    }

    fun resetSkin() {
        if (skinBusy) return
        scope.launch {
            skinBusy = true
            try {
                withContext(Dispatchers.IO) {
                    services.skins.clearLocalSkin(currentAccountSkinKey())
                }
                skinLocalFileName = null
                skinLocalBytes = null
                val session = accountSession
                if (isMicrosoftAccount && session != null) {
                    val profile = withContext(Dispatchers.IO) {
                        services.skins.resetSkin(session.accessToken)
                    }
                    val updated = session.copy(profile = profile)
                    accountSession = updated
                    authState = AuthState.SignedIn(updated)
                    loadSkinTextures(profile)
                } else {
                    skinBitmap = null
                    capeBitmap = null
                    refreshActiveAccountSkin()
                }
                banner = Banner(Localization.format("skin.resetDone"), BannerTone.Info)
            } catch (t: Throwable) {
                log.warn("Не удалось сбросить скин: {}", t.message)
                banner = Banner(t.message ?: Localization.tr("skin.resetError"), BannerTone.Error)
            } finally {
                skinBusy = false
            }
        }
    }

    private suspend fun loadSkinTextures(profile: MinecraftProfile) {
        val activeSkin = profile.skins.firstOrNull { it.state.equals("ACTIVE", ignoreCase = true) }
            ?: profile.skins.firstOrNull()
        val activeCape = profile.capes.firstOrNull { it.state.equals("ACTIVE", ignoreCase = true) }
        if (activeSkin != null) {
            skinVariant = SkinVariant.fromApi(activeSkin.variant)
        }
        val (loadedSkin, loadedCape) = withContext(Dispatchers.IO) {
            val sBmp = activeSkin?.url?.let { url ->
                services.skins.downloadTexture(url, "skin_${profile.uuid}_${activeSkin.id}")?.let { file ->
                    runCatching { java.nio.file.Files.newInputStream(file).use { loadImageBitmap(it) } }.getOrNull()
                }
            }
            val cBmp = activeCape?.url?.let { url ->
                services.skins.downloadTexture(url, "cape_${profile.uuid}_${activeCape.id}")?.let { file ->
                    runCatching { java.nio.file.Files.newInputStream(file).use { loadImageBitmap(it) } }.getOrNull()
                }
            }
            sBmp to cBmp
        }
        skinBitmap = loadedSkin
        capeBitmap = loadedCape
    }

    private fun openBrowser(uri: String) {
        if (!UrlSafety.isSafeBrowserUrl(uri)) {
            log.warn("Отклонена попытка открыть небезопасный URI в браузере.")
            return
        }
        runCatching {
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().browse(java.net.URI(uri.trim()))
            }
        }.onFailure { log.warn("Не удалось открыть браузер для {}: {}", uri, it.message) }
    }

    // =======================================================================
    // Instances
    // =======================================================================

    private fun applyCurseForgeMigration(message: String?) {
        if (message == null) return
        banner = Banner(message, BannerTone.Info)
    }

    suspend fun reloadInstances() = withContext(Dispatchers.IO) {
        val list = runCatching { services.instances.list() }
            .getOrElse { t ->
                log.warn("Не удалось загрузить сборки: {}", t.message)
                banner = Banner(Localization.format("ui.0013", t.message ?: Localization.format("ui.0182")))
                emptyList()
            }
        instances = list
        lastPlayedAt = runCatching {
            Queries.loadAllInstances(services.db)
                .mapNotNull { row -> row.lastPlayedAt?.let { row.id to it } }
                .toMap()
        }.getOrDefault(emptyMap())
        if (selectedInstanceId == null || list.none { it.id == selectedInstanceId }) {
            selectedInstanceId = list.firstOrNull()?.id
        }
        if (selectedInstanceId != null) {
            syncSelectedInstanceSettings()
        }
        refreshCatalogueForActiveInstance()
        refreshInstalledMods()
        refreshInstalledContent()
        refreshPlaytime()
        refreshLatestModBackupDir()
        refreshScreenshots()
    }

    fun selectInstance(id: Long) {
        selectedInstanceId = id
        modUpdates = emptyList()
        dependencyAuditReport = null
        catalogueSnapshots.clear()
        jvmPresetWarning = null
        syncSelectedInstanceSettings()
        refreshCatalogueForActiveInstance()
        refreshInstalledMods()
        refreshInstalledContent()
        refreshLatestModBackupDir()
        refreshScreenshots()
    }

    /** A new Minecraft version or loader changes the catalogue facets, so start from page 1. */
    private fun refreshCatalogueForActiveInstance() {
        catalogueSnapshots.clear()
        if (catalogueResults.isNotEmpty() || catalogueLoading || catalogueError != null) {
            searchCatalogue(force = true)
        }
    }

    private fun syncSelectedInstanceSettings() {
        val instance = selectedInstance ?: return
        memoryMb = instance.memoryMb
        javaPathText = instance.javaPath?.toString()
            ?: AppPaths.javaRuntime(launcherJavaMajor(instance)).toString()
        gameDirText = instance.gameDir.toString()
    }

    fun createInstance(
        name: String,
        versionId: String,
        loader: LoaderKind?,
        loaderVersion: String?,
        preset: OptimizationPreset? = null,
    ) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            banner = Banner(Localization.format("ui.0014"))
            return
        }
        scope.launch {
            runCatching {
                val targetJavaMajor = JvmPresets.inferJavaMajor(versionId.substringBefore('-'))
                val resolvedPreset = JvmPresets.applyPreset(globalJvmPreset, emptyList(), targetJavaMajor)
                val draft = InstanceDraft(
                    name = trimmed,
                    versionId = versionId,
                    loaderKind = loader,
                    loaderVersion = loaderVersion,
                    memoryMb = memoryMb,
                    jvmArgs = resolvedPreset.jvmArgs,
                )
                services.instances.create(draft) to resolvedPreset
            }.onFailure { t ->
                banner = Banner(t.userFacing())
            }.onSuccess { (created, resolvedPreset) ->
                selectedInstanceId = created.id
                reloadInstances()
                if (resolvedPreset.fellBackFromZgc) {
                    banner = Banner(
                        Localization.format("jvmPreset.zgcFallbackWarning", resolvedPreset.javaMajor),
                        BannerTone.Warning,
                    )
                } else {
                    banner = Banner(Localization.format("ui.0015", trimmed), BannerTone.Success)
                }
                if (preset != null) {
                    applyOptimizationPreset(preset, targetInstance = created)
                }
            }
        }
    }

    fun updateSelectedInstance(block: (Instance) -> Instance) {
        val instance = selectedInstance ?: return
        scope.launch {
            runCatching { services.instances.update(block(instance)) }
                .onFailure { banner = Banner(it.userFacing()) }
                .onSuccess { reloadInstances() }
        }
    }

    // -- instance editor -----------------------------------------------------

    private val statusResolver: InstanceStatusResolver by lazy {
        InstanceStatusResolver(services.versions)
    }

    private val profileAvailability: (String) -> Boolean by lazy {
        { id: String -> services.versions.isAvailableOffline(id) }
    }

    private fun draftOf(instance: Instance) = InstanceEditorDraft(
        name = instance.name,
        gameVersion = instance.gameVersion,
        loaderKind = instance.loaderKind,
        loaderVersion = instance.loaderVersion,
        memoryMb = instance.memoryMb,
        javaMode = instance.javaPath?.toString()?.let { JavaMode.Custom(it) } ?: JavaMode.Auto,
        jvmArgs = instance.jvmArgs.joinToString("\n"),
        windowSize = instance.windowWidth?.let { w ->
            instance.windowHeight?.let { h -> WindowSize(w, h) }
        },
        iconSource = null,
        iconCleared = false,
    )

    fun openInstanceEditor(id: Long) {
        val instance = instances.firstOrNull { it.id == id } ?: return
        services.instances.useProfileAvailability(profileAvailability)
        editorJvmPresetWarning = null
        editorModCount = if (id == selectedInstanceId) installedMods.count { it.enabled } else 0
        instanceEditor = InstanceEditorState(
            instanceId = id,
            original = instance,
            draft = draftOf(instance),
            status = statusResolver.statusOf(instance),
            installing = false,
            errors = emptyList(),
            targetChanged = false,
            loaderVersions = emptyList(),
            loaderVersionsLoading = false,
        )
        if (id != selectedInstanceId) {
            scope.launch {
                val count = withContext(Dispatchers.IO) {
                    runCatching {
                        services.installedContent.load(instance, ContentType.MOD).count { it.enabled }
                    }.getOrDefault(0)
                }
                if (instanceEditor?.instanceId == id) {
                    editorModCount = count
                }
            }
        }
        banner = null
    }

    fun closeInstanceEditor() {
        instanceEditor = null
    }

    fun pickInstanceEditorIcon() {
        val path = withFileDialog(java.awt.FileDialog.LOAD) { dialog ->
            dialog.filenameFilter = java.io.FilenameFilter { _, name ->
                listOf(".png", ".jpg", ".jpeg", ".bmp", ".webp")
                    .any { name.endsWith(it, ignoreCase = true) }
            }
        } ?: return
        updateInstanceDraft { it.copy(iconSource = Path.of(path), iconCleared = false) }
    }

    fun clearInstanceEditorIcon() {
        updateInstanceDraft { it.copy(iconSource = null, iconCleared = true) }
    }

    fun updateInstanceDraft(transform: (InstanceEditorDraft) -> InstanceEditorDraft) {
        val current = instanceEditor ?: return
        val draft = transform(current.draft)
        val targetChanged = draft.name.trim() != current.original.name ||
            draft.gameVersion != current.original.gameVersion ||
            draft.loaderKind != current.original.loaderKind ||
            draft.loaderVersion != current.original.loaderVersion ||
            draft.memoryMb != current.original.memoryMb ||
            draft.javaMode != (
                current.original.javaPath?.toString()?.let(JavaMode::Custom) ?: JavaMode.Auto
                ) ||
            decodeJvmArgsForEditor(draft.jvmArgs) != current.original.jvmArgs ||
            draft.windowSize?.width != current.original.windowWidth ||
            draft.windowSize?.height != current.original.windowHeight ||
            draft.iconSource != null || draft.iconCleared
        instanceEditor = current.copy(
            draft = draft,
            targetChanged = targetChanged,
            errors = emptyList(),
        )
    }

    private fun decodeJvmArgsForEditor(raw: String): List<String> =
        raw.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()

    fun loadLoaderVersions(kind: LoaderKind?, gameVersion: String) {
        val current = instanceEditor ?: return
        if (kind == null || gameVersion.isBlank()) {
            instanceEditor = current.copy(loaderVersions = emptyList(), loaderVersionsLoading = false)
            return
        }
        if (current.loaderVersions.any { it.kind == kind && it.gameVersion == gameVersion }) return
        instanceEditor = current.copy(loaderVersions = emptyList(), loaderVersionsLoading = true)
        scope.launch {
            val result = runCatching { services.loaders.availableVersions(kind, gameVersion) }
            val latest = instanceEditor ?: return@launch
            instanceEditor = latest.copy(
                loaderVersions = result.getOrDefault(emptyList()).filter {
                    it.kind == kind && it.gameVersion == gameVersion
                },
                loaderVersionsLoading = false,
                errors = result.exceptionOrNull()?.let { listOf(it.userFacing()) }
                    ?: latest.errors,
            )
        }
    }

    /** Build the domain patch from the draft. Validation of memory and paths stays in `:core`. */
    private fun editorPatch(draft: InstanceEditorDraft): InstancePatch = InstancePatch(
        name = Edit.Set(draft.name),
        target = TargetEdit(
            gameVersion = Edit.Set(draft.gameVersion),
            loaderKind = Edit.Set(draft.loaderKind),
            loaderVersion = Edit.Set(draft.loaderVersion),
        ),
        memoryMb = Edit.Set(draft.memoryMb),
        javaPath = Edit.Set(
            when (val mode = draft.javaMode) {
                JavaMode.Auto -> null
                is JavaMode.Custom -> mode.path.trim().takeIf { it.isNotBlank() }
            },
        ),
        jvmArgs = Edit.Set(decodeJvmArgsForEditor(draft.jvmArgs).joinToString(" ")),
        windowSize = Edit.Set(draft.windowSize),
        icon = if (draft.iconCleared) Edit.Clear
        else draft.iconSource?.let { Edit.Set(it) } ?: Edit.Keep,
    )

    /**
     * Persist the draft, optionally installing a changed target first.
     *
     * The old profile stays untouched until the new one is installed: a failed install leaves
     * the editor open with an error and keeps the previous working profile launched.
     */
    fun saveInstanceEditor(alsoInstall: Boolean) {
        val editor = instanceEditor ?: return
        if (!editor.complete) {
            instanceEditor = editor.copy(errors = listOf(Localization.format("ui.0016")))
            return
        }
        val draft = editor.draft
        if (alsoInstall && editor.targetChanged) {
            instanceEditor = editor.copy(installing = true, errors = emptyList())
            banner = Banner(Localization.format("ui.0017"), BannerTone.Info)
        }
        scope.launch {
            try {
                // Guard against ZGC remaining selected after the user downgraded gameVersion or Java path.
                val rawArgs = decodeJvmArgsForEditor(draft.jvmArgs)
                val customJavaPath = (draft.javaMode as? JavaMode.Custom)?.path?.trim()?.takeIf { it.isNotEmpty() }
                    ?.let { runCatching { Path.of(it) }.getOrNull() }
                val probedMajor = withContext(Dispatchers.IO) {
                    customJavaPath?.takeIf { Files2.isFile(it) }?.let { services.runtime.majorOf(it) }
                }
                val inferredMajor = JvmPresets.inferJavaMajor(draft.gameVersion, customJavaPath, probedMajor)
                val jvmCheck = JvmPresets.resolveForLaunch(rawArgs, inferredMajor)
                val effectiveDraft = if (jvmCheck.fellBackFromZgc) {
                    draft.copy(jvmArgs = jvmCheck.jvmArgs.joinToString("\n"))
                } else {
                    draft
                }
                val result = services.instances.reconfigure(editor.instanceId, editorPatch(effectiveDraft))
                if (alsoInstall) {
                    result.install?.let { plan -> executeInstallPlan(plan, editor.instanceId) }
                }
                reloadInstances()
                if (editor.instanceId == selectedInstanceId) searchCatalogue(force = true)
                val updated = instances.firstOrNull { it.id == editor.instanceId }
                val newStatus = updated?.let(statusResolver::statusOf) ?: InstanceStatus.InvalidTarget
                instanceEditor = if (alsoInstall && result.install != null &&
                    newStatus is InstanceStatus.NotInstalled
                ) {
                    // The row is valid but the new profile is not ready: keep the dialog open so
                    // the user can retry, while the previous profile remains on disk.
                    val current = instanceEditor ?: editor
                    current.copy(
                        original = updated ?: editor.original,
                        status = newStatus,
                        installing = false,
                        errors = listOf(Localization.format("ui.0018")),
                    )
                } else null
                banner = if (jvmCheck.fellBackFromZgc) {
                    Banner(Localization.format("jvmPreset.zgcFallbackWarning", jvmCheck.javaMajor), BannerTone.Warning)
                } else {
                    Banner(Localization.format("ui.0019", updated?.name ?: draft.name), BannerTone.Success)
                }
            } catch (e: LumenException) {
                instanceEditor = instanceEditor?.copy(
                    installing = false,
                    errors = listOf(e.userMessage),
                ) ?: editor.copy(installing = false, errors = listOf(e.userMessage))
                banner = Banner(e.userMessage, BannerTone.Error, e.action, actionLabel(e.action))
            } catch (t: Throwable) {
                instanceEditor = instanceEditor?.copy(
                    installing = false,
                    errors = listOf(Localization.format("ui.0020", t.message ?: Localization.format("ui.0182"))),
                )
                banner = Banner(Localization.format("ui.0020", t.message ?: Localization.format("ui.0182")))
            }
        }
    }

    private suspend fun executeInstallPlan(
        plan: com.lumen.launcher.instances.InstallPlan,
        instanceId: Long,
    ) {
        plan.steps.forEach { step ->
            when (step) {
                is InstallStep.PrepareVanilla -> {
                    launchStage = Localization.format("ui.0021", step.gameVersion)
                    val version = services.versions.resolve(step.gameVersion)
                    val gameDir = instances.firstOrNull { it.id == instanceId }?.gameDir
                        ?: services.instances.list().first { it.id == instanceId }.gameDir
                    awaitPrepared(version, gameDir)
                }
                is InstallStep.InstallLoader -> {
                    launchStage = Localization.format("ui.0022", step.kind.displayName, step.loaderVersion)
                    val loaded = instanceEditor?.loaderVersions?.firstOrNull {
                        it.kind == step.kind && it.gameVersion == step.gameVersion &&
                            it.loaderVersion == step.loaderVersion
                    }
                    val build = loaded ?: com.lumen.launcher.loaders.LoaderVersion(
                        kind = step.kind,
                        loaderVersion = step.loaderVersion,
                        gameVersion = step.gameVersion,
                        stable = true,
                    )
                    services.loaders.install(build).collect { }
                }
            }
        }
    }

    fun repeatInstanceInstall(id: Long) {
        val editor = instanceEditor ?: return
        val target = com.lumen.launcher.instances.InstanceTarget(
            gameVersion = editor.draft.gameVersion,
            loaderKind = editor.draft.loaderKind,
            loaderVersion = editor.draft.loaderVersion,
        )
        val status = statusResolver.installPlan(target) ?: return
        instanceEditor = editor.copy(installing = true)
        scope.launch {
            runCatching { executeInstallPlan(status, id) }
                .onFailure {
                    instanceEditor = instanceEditor?.copy(
                        installing = false,
                        errors = listOf(it.userFacing()),
                    )
                    banner = Banner(it.userFacing())
                }
                .onSuccess {
                    reloadInstances()
                    instanceEditor = null
                    banner = Banner(Localization.format("ui.0023"), BannerTone.Success)
                }
        }
    }

    fun rollbackInstanceTarget(id: Long) {
        val instance = instances.firstOrNull { it.id == id } ?: return
        scope.launch {
            runCatching { services.instances.rollbackTarget(instance) }
                .onFailure { banner = Banner(it.userFacing()) }
                .onSuccess {
                    reloadInstances()
                    closeInstanceEditor()
                    banner = Banner(Localization.format("ui.0024"), BannerTone.Success)
                }
        }
    }

    fun instanceStatus(id: Long): InstanceStatus {
        val instance = instances.firstOrNull { it.id == id } ?: return InstanceStatus.InvalidTarget
        return statusResolver.statusOf(instance)
    }

    fun saveSettings() {
        val clampedMemory = memoryMb.coerceIn(
            services.instances.memoryRange().first,
            services.instances.memoryRange().last,
        )
        memoryMb = clampedMemory
        services.setStoredDefaultMemoryMb(clampedMemory)

        val instance = selectedInstance
        if (instance == null) {
            banner = Banner(Localization.format("ui.0025"), BannerTone.Success)
            return
        }
        scope.launch {
            runCatching {
                services.instances.update(
                    instance.copy(memoryMb = clampedMemory),
                )
            }.onFailure { banner = Banner(it.userFacing()) }
                .onSuccess {
                    reloadInstances()
                    banner = Banner(Localization.format("ui.0025"), BannerTone.Success)
                }
        }
    }

    /** Persist the automatic required-dependencies toggle in `meta`. */
    @JvmName("updateAutoDependenciesSetting")
    fun setAutoDependenciesEnabled(enabled: Boolean) {
        autoDependencies = enabled
        services.setStoredAutoDependencies(enabled)
    }

    /** Recommended RAM zone and optimal value for the active instance (or global vanilla baseline). */
    val activeMemoryRecommendation: MemoryRecommendation
        get() {
            val enabledModCount = if (selectedInstance != null) {
                installedMods.count { it.enabled }
            } else {
                0
            }
            return MemoryAdvisor.recommend(
                totalPhysicalMb = physicalRamMb,
                modCount = enabledModCount,
                sliderRange = memoryRange,
            )
        }

    /** Recommended RAM zone and optimal value for the instance currently open in the editor. */
    fun editorMemoryRecommendation(): MemoryRecommendation {
        val editor = instanceEditor
        val modCount = if (editor != null) {
            if (editor.instanceId == selectedInstance?.id) {
                installedMods.count { it.enabled }
            } else {
                editorModCount
            }
        } else {
            0
        }
        return MemoryAdvisor.recommend(
            totalPhysicalMb = physicalRamMb,
            modCount = modCount,
            sliderRange = memoryRange,
        )
    }

    /** Apply optimal RAM allocation on the Settings screen (saving immediately when an instance is active). */
    fun applyOptimalMemory() {
        val rec = activeMemoryRecommendation
        memoryMb = rec.optimalMb
        services.setStoredDefaultMemoryMb(rec.optimalMb)
        val instance = selectedInstance
        if (instance != null) {
            scope.launch {
                runCatching { services.instances.update(instance.copy(memoryMb = rec.optimalMb)) }
                    .onFailure { banner = Banner(it.userFacing()) }
                    .onSuccess {
                        reloadInstances()
                        banner = Banner(
                            Localization.format("memory.optimalApplied", rec.optimalMb, MemoryAdvisor.formatGb(rec.optimalMb)),
                            BannerTone.Success,
                        )
                    }
            }
        } else {
            banner = Banner(
                Localization.format("memory.optimalApplied", rec.optimalMb, MemoryAdvisor.formatGb(rec.optimalMb)),
                BannerTone.Success,
            )
        }
    }

    /** Apply optimal RAM allocation inside [InstanceEditorDialog]. */
    fun applyOptimalMemoryInEditor() {
        val rec = editorMemoryRecommendation()
        updateInstanceDraft { it.copy(memoryMb = rec.optimalMb) }
    }

    /** Currently active JVM preset on the Settings screen (`null` when custom non-preset GC flags are used). */
    val activeJvmPreset: JvmPreset?
        get() = selectedInstance?.let { JvmPresets.detect(it.jvmArgs) } ?: globalJvmPreset

    /** Apply a JVM argument preset globally and (when selected) on the active instance, guarding ZGC on Java < 21. */
    fun selectJvmPreset(preset: JvmPreset) {
        val instance = selectedInstance
        scope.launch {
            val javaMajor = withContext(Dispatchers.IO) {
                if (instance != null) {
                    val customExe = instance.javaPath?.takeIf { Files2.isFile(it) }
                    val probed = customExe?.let { services.runtime.majorOf(it) }
                    JvmPresets.inferJavaMajor(effectiveInstanceGameVersion(instance), instance.javaPath, probed)
                } else {
                    LauncherServices.DEFAULT_JAVA_MAJOR
                }
            }
            val res = JvmPresets.applyPreset(preset, instance?.jvmArgs.orEmpty(), javaMajor)
            globalJvmPreset = res.effectivePreset
            services.setStoredDefaultJvmPreset(res.effectivePreset)
            if (res.fellBackFromZgc) {
                val msg = Localization.format("jvmPreset.zgcFallbackWarning", res.javaMajor)
                jvmPresetWarning = msg
                banner = Banner(msg, BannerTone.Warning)
            } else {
                jvmPresetWarning = null
            }
            if (instance != null) {
                runCatching {
                    services.instances.update(instance.copy(jvmArgs = res.jvmArgs))
                }.onFailure { banner = Banner(it.userFacing()) }
                    .onSuccess { reloadInstances() }
            }
        }
    }

    /** Detect the JVM preset currently represented by the draft inside [InstanceEditorDialog]. */
    fun detectEditorJvmPreset(): JvmPreset? {
        val editor = instanceEditor ?: return JvmPreset.STANDARD
        return JvmPresets.detect(decodeJvmArgsForEditor(editor.draft.jvmArgs))
    }

    /** Apply a JVM preset to the open [InstanceEditorDialog] draft, guarding ZGC on Java < 21. */
    fun selectEditorJvmPreset(preset: JvmPreset) {
        val editor = instanceEditor ?: return
        val draft = editor.draft
        val customPath = (draft.javaMode as? JavaMode.Custom)?.path?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { runCatching { Path.of(it) }.getOrNull() }
        scope.launch {
            val probed = withContext(Dispatchers.IO) {
                customPath?.takeIf { Files2.isFile(it) }?.let { services.runtime.majorOf(it) }
            }
            val javaMajor = JvmPresets.inferJavaMajor(draft.gameVersion, customPath, probed)
            val currentArgs = decodeJvmArgsForEditor(draft.jvmArgs)
            val res = JvmPresets.applyPreset(preset, currentArgs, javaMajor)
            if (res.fellBackFromZgc) {
                val msg = Localization.format("jvmPreset.zgcFallbackWarning", res.javaMajor)
                editorJvmPresetWarning = msg
                banner = Banner(msg, BannerTone.Warning)
            } else {
                editorJvmPresetWarning = null
            }
            updateInstanceDraft { it.copy(jvmArgs = res.jvmArgs.joinToString("\n")) }
        }
    }

    // -- background instance cloning -----------------------------------------

    fun openCloneInstanceDialog(instanceId: Long? = selectedInstance?.id) {
        val target = instanceId?.let { id -> instances.firstOrNull { it.id == id } } ?: selectedInstance ?: run {
            banner = Banner(Localization.format("ui.0027"), BannerTone.Info)
            return
        }
        if (cloneBusy) return
        cloneError = null
        cloneCopiedFiles = 0
        cloneSavesSizeMb = 0L
        cloneSuggestedName = services.instances.suggestCloneName(
            baseName = target.name,
            suffix = Localization.tr("clone.copySuffix"),
        )
        cloneDialogTarget = target
        scope.launch {
            val savesBytes = withContext(Dispatchers.IO) {
                services.instances.safeDirSizeBytes(target.gameDir.resolve("saves"))
            }
            if (cloneDialogTarget?.id == target.id) {
                cloneSavesSizeMb = savesBytes / (1024L * 1024L)
            }
        }
    }

    fun closeCloneInstanceDialog() {
        if (cloneBusy) {
            cancelCloneInstance()
        } else {
            cloneDialogTarget = null
            cloneError = null
        }
    }

    fun cancelCloneInstance() {
        if (!cloneBusy) {
            cloneDialogTarget = null
            cloneError = null
            return
        }
        cloneJob?.cancel()
    }

    fun startCloneInstance(newName: String, includeSaves: Boolean = false) {
        val target = cloneDialogTarget ?: selectedInstance ?: return
        if (cloneBusy) return
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) {
            cloneError = Localization.format("ui.0014")
            return
        }
        cloneBusy = true
        cloneError = null
        cloneCopiedFiles = 0
        cloneJob = scope.launch(Dispatchers.IO) {
            try {
                val ctx = currentCoroutineContext()
                var lastProgressMs = 0L
                val cloned = services.instances.cloneInstance(
                    instance = target,
                    newName = trimmed,
                    includeSaves = includeSaves,
                    checkCancelled = { ctx.ensureActive() },
                    onProgress = { count ->
                        val now = System.currentTimeMillis()
                        if (count <= 5 || count % 15 == 0 || now - lastProgressMs >= 80L) {
                            lastProgressMs = now
                            cloneCopiedFiles = count
                        }
                    },
                )
                selectedInstanceId = cloned.id
                reloadInstances()
                cloneDialogTarget = null
                banner = Banner(Localization.format("clone.doneBanner", cloned.name), BannerTone.Success)
            } catch (_: CancellationException) {
                cloneDialogTarget = null
                banner = Banner(Localization.tr("clone.cancelledBanner"), BannerTone.Info)
            } catch (e: LumenException) {
                cloneError = e.userMessage
            } catch (t: Throwable) {
                cloneError = Localization.format("clone.error", t.userFacing())
            } finally {
                cloneBusy = false
                cloneCopiedFiles = 0
                cloneJob = null
            }
        }
    }

    fun deleteSelectedInstance() {
        val instance = selectedInstance ?: return
        scope.launch {
            runCatching { services.instances.delete(instance, deleteFiles = false) }
                .onFailure { banner = Banner(it.userFacing()) }
                .onSuccess {
                    reloadInstances()
                    banner = Banner(Localization.format("ui.0026", instance.name), BannerTone.Info)
                }
        }
    }

    fun duplicateSelectedInstance(newName: String) {
        val instance = selectedInstance ?: return
        scope.launch {
            runCatching { services.instances.duplicate(instance, newName) }
                .onFailure { banner = Banner(it.userFacing()) }
                .onSuccess { reloadInstances() }
        }
    }

    // -- external launcher import -------------------------------------------

    fun openExternalImportDialog() {
        externalImportError = null
        externalImportProgressText = null
        externalImportProgressFraction = null
        externalImportDialogOpen = true
        refreshExternalProfiles()
    }

    fun closeExternalImportDialog() {
        if (externalImportBusy) {
            cancelExternalImport()
        } else {
            externalImportDialogOpen = false
            externalImportError = null
        }
    }

    fun cancelExternalImport() {
        if (!externalImportBusy) {
            externalImportDialogOpen = false
            externalImportError = null
            return
        }
        externalImportJob?.cancel()
    }

    fun selectExternalProfile(profile: DiscoveredExternalProfile) {
        if (externalImportBusy) return
        externalSelectedProfile = profile
        externalImportError = null
    }

    fun refreshExternalProfiles() {
        if (externalDiscoveryLoading || externalImportBusy) return
        externalDiscoveryLoading = true
        externalImportError = null
        scope.launch {
            try {
                val found = services.externalImporter.discover()
                val manual = externalProfiles.filter {
                    it.source == com.lumen.launcher.instances.ExternalLauncherKind.CUSTOM_FOLDER ||
                        it.source == com.lumen.launcher.instances.ExternalLauncherKind.ARCHIVE_MRPACK ||
                        it.source == com.lumen.launcher.instances.ExternalLauncherKind.ARCHIVE_ZIP
                }
                val merged = (manual + found).distinctBy { it.id }
                externalProfiles = merged
                if (externalSelectedProfile == null || merged.none { it.id == externalSelectedProfile?.id }) {
                    externalSelectedProfile = merged.firstOrNull()
                }
            } catch (t: Throwable) {
                externalImportError = Localization.format("extImport.error", t.userFacing())
            } finally {
                externalDiscoveryLoading = false
            }
        }
    }

    fun pickExternalImportFolder() {
        if (externalImportBusy) return
        val title = Localization.tr("extImport.pickFolderTitle")
        scope.launch {
            val picked = withContext(Dispatchers.IO) {
                var selectedPath: Path? = null
                val openChooser = {
                    val chooser = javax.swing.JFileChooser().apply {
                        dialogTitle = title
                        fileSelectionMode = javax.swing.JFileChooser.DIRECTORIES_ONLY
                        isAcceptAllFileFilterUsed = false
                    }
                    if (chooser.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) {
                        selectedPath = chooser.selectedFile?.toPath()
                    }
                }
                runCatching {
                    if (javax.swing.SwingUtilities.isEventDispatchThread()) {
                        openChooser()
                    } else {
                        javax.swing.SwingUtilities.invokeAndWait(openChooser)
                    }
                }
                selectedPath
            } ?: return@launch

            runCatching { services.externalImporter.inspectFolder(picked) }
                .onFailure { err ->
                    externalImportError = Localization.format("extImport.error", err.userFacing())
                }
                .onSuccess { inspected ->
                    externalProfiles = (listOf(inspected) + externalProfiles).distinctBy { it.id }
                    externalSelectedProfile = inspected
                    externalImportError = null
                }
        }
    }

    fun pickExternalImportArchive() {
        if (externalImportBusy) return
        scope.launch {
            val picked = withContext(Dispatchers.IO) {
                withFileDialog(java.awt.FileDialog.LOAD) { dialog ->
                    dialog.file = "*.mrpack;*.zip"
                    dialog.setFilenameFilter { _, name ->
                        val lower = name.lowercase()
                        lower.endsWith(".mrpack") || lower.endsWith(".zip")
                    }
                }?.let { Path.of(it) }
            } ?: return@launch

            runCatching { services.externalImporter.inspectArchive(picked) }
                .onFailure { err ->
                    externalImportError = Localization.format("extImport.error", err.userFacing())
                }
                .onSuccess { inspected ->
                    externalProfiles = (listOf(inspected) + externalProfiles).distinctBy { it.id }
                    externalSelectedProfile = inspected
                    externalImportError = null
                }
        }
    }

    fun startExternalImport(
        profile: DiscoveredExternalProfile,
        customName: String,
        importMods: Boolean,
        importConfig: Boolean,
        importSaves: Boolean,
    ) {
        if (externalImportBusy) return
        if (!importMods && !importConfig && !importSaves) {
            externalImportError = Localization.tr("extImport.noOptionsSelected")
            return
        }
        externalImportBusy = true
        externalImportError = null
        externalImportProgressFraction = null
        externalImportProgressText = Localization.format("extImport.progressScanning", profile.name)
        val options = ExternalImportOptions(
            importMods = importMods,
            importConfig = importConfig,
            importSaves = importSaves,
            importResourcePacks = importMods || importConfig,
            importShaderPacks = importMods || importConfig,
            customName = customName.trim().takeIf { it.isNotEmpty() },
        )
        externalImportJob = scope.launch(Dispatchers.IO) {
            try {
                val targetJavaMajor = JvmPresets.inferJavaMajor(profile.gameVersion)
                val resolvedPreset = JvmPresets.applyPreset(globalJvmPreset, emptyList(), targetJavaMajor)
                var finalResult: com.lumen.launcher.instances.ExternalImportResult? = null
                services.externalImporter.importProfile(
                    profile = profile,
                    options = options,
                    memoryMb = memoryMb,
                    jvmArgs = resolvedPreset.jvmArgs,
                ).collect { event ->
                    when (event) {
                        is ExternalImportProgress.Scanning -> {
                            externalImportProgressFraction = null
                            externalImportProgressText = Localization.format("extImport.progressScanning", event.label)
                        }
                        is ExternalImportProgress.Copying -> {
                            externalImportProgressFraction = if (event.totalFiles > 0) {
                                (event.copiedFiles.toFloat() / event.totalFiles.toFloat()).coerceIn(0f, 1f)
                            } else {
                                null
                            }
                            externalImportProgressText = Localization.format(
                                "extImport.progressCopying",
                                event.copiedFiles,
                                event.totalFiles,
                            )
                        }
                        is ExternalImportProgress.Downloading -> {
                            externalImportProgressFraction = if (event.total > 0) {
                                (event.completed.toFloat() / event.total.toFloat()).coerceIn(0f, 1f)
                            } else {
                                null
                            }
                            externalImportProgressText = Localization.format(
                                "extImport.progressDownloading",
                                event.completed,
                                event.total,
                                event.fileName,
                            )
                        }
                        is ExternalImportProgress.Done -> {
                            finalResult = event.result
                        }
                    }
                }
                val result = finalResult ?: return@launch
                selectedInstanceId = result.instance.id
                reloadInstances()
                externalImportDialogOpen = false
                banner = if (result.skippedSecretFiles > 0) {
                    Banner(
                        Localization.format(
                            "extImport.doneWithSkippedSecrets",
                            result.instance.name,
                            result.copiedFiles,
                            result.downloadedFiles,
                            result.skippedSecretFiles,
                        ),
                        BannerTone.Success,
                    )
                } else {
                    Banner(
                        Localization.format(
                            "extImport.doneBanner",
                            result.instance.name,
                            result.copiedFiles,
                            result.downloadedFiles,
                        ),
                        BannerTone.Success,
                    )
                }
            } catch (_: CancellationException) {
                externalImportDialogOpen = false
                banner = Banner(Localization.tr("extImport.cancelled"), BannerTone.Info)
            } catch (e: LumenException) {
                externalImportError = e.userMessage
            } catch (t: Throwable) {
                externalImportError = Localization.format("extImport.error", t.userFacing())
            } finally {
                externalImportBusy = false
                externalImportProgressText = null
                externalImportProgressFraction = null
                externalImportJob = null
            }
        }
    }

    // =======================================================================
    // Instance export and import
    // =======================================================================

    /**
     * Open the system save dialog and export to the chosen path.
     *
     * An AWT dialog rather than a custom one: file picking is the OS's job, and reimplementing it
     * in the launcher would add another source of stray paths. The extension filter limits `.zip` and
     * `.mrpack`, so choosing a random file does not turn into a silent failure.
     */
    fun pickExportPath(includeSaves: Boolean = false) {
        val instance = selectedInstance ?: run {
            banner = Banner(Localization.format("ui.0027"))
            return
        }
        val target = withFileDialog(mode = java.awt.FileDialog.SAVE) { dialog ->
            dialog.file = "${instance.name}.zip"
            dialog.setFilenameFilter { _, name ->
                name.lowercase().endsWith(".zip") || name.lowercase().endsWith(".mrpack")
            }
        } ?: return
        exportSelectedInstance(Path.of(target), includeSaves)
    }

    /** Open the system archive picker and import the chosen file. */
    fun pickImportPath() {
        val archive = withFileDialog(mode = java.awt.FileDialog.LOAD) { dialog ->
            dialog.setFilenameFilter { _, name ->
                name.lowercase().endsWith(".zip") || name.lowercase().endsWith(".mrpack")
            }
        } ?: return
        importInstance(Path.of(archive))
    }

    /**
     * Show the AWT dialog and return the selected path.
     *
     * No invisible parent window is needed on desktop: [java.awt.FileDialog] is already
     * modal; after `setVisible(true)` the path is either selected or `null` on cancel.
     */
    private fun withFileDialog(mode: Int, configure: (java.awt.FileDialog) -> Unit): String? = runCatching {
        val dialog = java.awt.FileDialog(null as java.awt.Frame?, null, mode)
        configure(dialog)
        dialog.isVisible = true
        val directory = dialog.directory
        val name = dialog.file
        dialog.dispose()
        if (directory.isNullOrBlank() || name.isNullOrBlank()) null else "$directory$name"
    }.getOrNull()

    /**
     * Export the selected instance to ZIP.
     *
     * The format follows the target extension: `.mrpack` is Modrinth, `.zip` is the native
     * Lumen format. Writes are atomic, so an interrupted export leaves no half-written archive.
     */
    fun exportSelectedInstance(target: Path, includeSaves: Boolean = false) {
        val instance = selectedInstance ?: run {
            banner = Banner(Localization.format("ui.0027"))
            return
        }
        scope.launch {
            runCatching {
                if (target.fileName.toString().endsWith(".mrpack", ignoreCase = true)) {
                    services.instances.exportMrpack(instance, target)
                } else {
                    services.instances.exportLumen(instance, target, includeSaves = includeSaves)
                }
            }.onFailure { banner = Banner(it.userFacing()) }
                .onSuccess { banner = Banner(Localization.format("ui.0028", target.fileName), BannerTone.Success) }
        }
    }

    /**
     * Import an instance from an archive.
     *
     * The archive is read as a description (version, loader, files), then a new instance is created. Neither
     * accounts nor tokens are read from it: import does not trust foreign content beyond
     * what it actually is — a set of versions and files.
     */
    fun importInstance(archive: Path) {
        scope.launch {
            runCatching {
                val imported = services.instances.readArchive(archive)
                val instance = services.instances.createFromImport(imported)
                imported to instance
            }.onFailure { banner = Banner(it.userFacing()) }
                .onSuccess { (imported, instance) ->
                    reloadInstances()
                    banner = Banner(
                        Localization.format("ui.0029", instance.name, imported.gameVersion) +
                            (imported.loader?.let { ", ${it.displayName}" } ?: "") + ").",
                        BannerTone.Success,
                    )
                }
        }
    }

    // =======================================================================
    // Versions
    // =======================================================================

    fun loadVersions(force: Boolean = false) {
        if (versionsLoading && !force) return
        versionsLoading = true
        versionsError = null
        scope.launch {
            try {
                versions = services.versions.entries()
                versionsOfflineNote = services.versions.lastRefreshError
            } catch (e: LumenException) {
                versionsError = e.userMessage
                versionsOfflineNote = services.versions.lastRefreshError
            } finally {
                versionsLoading = false
            }
        }
    }

    /** Resolve a version for the create dialog; used to show the loader's profile id. */
    suspend fun resolveVersion(versionId: String): MinecraftVersion? =
        runCatching { services.versions.resolve(versionId) }
            .onFailure { log.warn("Не удалось разрешить версию {}: {}", versionId, it.message) }
            .getOrNull()

    // =======================================================================
    // Launch
    // =======================================================================

    /**
     * Full launch pipeline: resolve the profile, download anything missing, pick the runtime,
     * back up worlds, then spawn the game. Every step reports through [launchStage]; every
     * failure becomes a banner with a recovery action instead of a silent no-op.
     */
    fun play(instance: Instance? = selectedInstance) {
        if (instance == null) {
            banner = Banner(Localization.format("ui.0027"), BannerTone.Info, RecoveryAction.OpenVersionPicker, Localization.format("ui.0030"))
            return
        }
        playResolved(instance)
    }

    private fun playResolved(instance: Instance) {
        if (launching || gameRunning) return
        launching = true
        launchStage = Localization.format("ui.0031")
        launchProgress = null
        banner = null

        launchJob = scope.launch {
            try {
                launchStage = Localization.format("ui.0032")
                val account = buildAccount()
                    ?: throw LumenException(
                        ErrorCode.AUTH,
                        Localization.format("ui.0033"),
                        RecoveryAction.Reauthenticate,
                    )

                launchStage = Localization.format("ui.0034", instance.versionId)
                val version = services.versions.resolve(instance.versionId)

                launchStage = Localization.format("ui.0035")
                val prepared = awaitPrepared(version, instance.gameDir)

                launchStage = Localization.format("ui.0036")
                val javaExe = services.runtime.resolveOrInstall(instance.javaPath, prepared.javaMajor)
                val actualJavaMajor = services.runtime.majorOf(javaExe) ?: prepared.javaMajor
                val resolvedJvm = JvmPresets.resolveForLaunch(instance.jvmArgs, actualJavaMajor)
                if (resolvedJvm.fellBackFromZgc) {
                    val warning = Localization.format("jvmPreset.zgcFallbackWarning", actualJavaMajor)
                    log.warn("ZGC requested on Java {}; falling back to Aikar G1GC for launch.", actualJavaMajor)
                    banner = Banner(warning, BannerTone.Warning)
                }

                if (autoBackupWorlds) {
                    launchStage = Localization.format("ui.0037")
                    runCatching { backupWorlds(instance) }
                        .onFailure { log.warn("Резервная копия мира не создана: {}", it.message) }
                }

                launchStage = Localization.format("ui.0038")
                val request = LaunchRequest(
                    instanceId = instance.id,
                    instanceName = instance.name,
                    gameDir = instance.gameDir,
                    version = version,
                    classpathJars = prepared.classpathJars.filter { it != prepared.clientJar },
                    clientJar = prepared.clientJar,
                    assetsRoot = prepared.assetsRoot,
                    assetIndexName = prepared.assetIndexName,
                    libraryRoot = AppPaths.libraries,
                    javaExecutable = javaExe,
                    account = account,
                    memoryMb = instance.memoryMb,
                    jvmArgs = resolvedJvm.jvmArgs,
                    windowWidth = instance.windowWidth,
                    windowHeight = instance.windowHeight,
                    loaderMarkers = emptyList(),
                    // A server join hands the client `--server host --port` so it lands straight
                    // in the multiplayer screen of that world instead of the main menu.
                    gameArgs = serverJoinArgs(),
                )

                val launch = services.launch.launch(request)
                gameRunning = true
                gameSessionStartedAt = launch.startedAt
                Queries.touchInstance(services.db, instance.id)

                publishPresence(playing = true)

                launchStage = null
                launchProgress = null

                // Persist every finished session (including exit code 0) before clearing session state.
                val completedRun = services.launch.awaitAndRecord(
                    db = services.db,
                    request = request,
                    launch = launch,
                    loaderKind = instance.loaderKind?.name,
                )
                val exitCode = completedRun.exitCode
                gameRunning = false
                gameSessionStartedAt = null
                publishPresence(playing = false)
                refreshLaunchHistory()
                refreshPlaytime()

                if (exitCode != 0) {
                    val crash = runCatching {
                        com.lumen.launcher.launch.CrashReport.latestCrash(instance.gameDir)
                    }.getOrNull()
                    val kind = crash?.let { com.lumen.launcher.launch.CrashReport.classify(it) }
                    // Recovery plan: if the stack named a culprit, a button immediately offers to disable
                    // it; otherwise, to check files or start a bisect.
                    val plan = runCatching {
                        services.diagnostics.analyze(
                            gameDir = instance.gameDir,
                            knownMods = installedMods.map { it.fileName },
                            memoryMb = instance.memoryMb,
                        )
                    }.getOrNull()
                    crashPlan = plan
                    val recovery = plan?.fixes?.firstOrNull()?.let { fix ->
                        when (fix) {
                            is com.lumen.launcher.launch.CrashFix.DisableMod ->
                                RecoveryAction.DisableMod(fix.fileName)

                            is com.lumen.launcher.launch.CrashFix.RaiseMemory ->
                                RecoveryAction.RaiseMemory(fix.toMb)

                            com.lumen.launcher.launch.CrashFix.VerifyIntegrity -> RecoveryAction.VerifyIntegrity
                            com.lumen.launcher.launch.CrashFix.StartBisect -> RecoveryAction.StartBisect
                            com.lumen.launcher.launch.CrashFix.OpenLogs -> RecoveryAction.OpenLogs
                        }
                    } ?: RecoveryAction.OpenLogs
                    banner = Banner(
                        Localization.format("ui.0039", exitCode, kind?.displayName ?: "").trim(),
                        BannerTone.Warning,
                        recovery,
                        actionLabel(recovery),
                    )
                    gameLogTail = crash?.let { com.lumen.launcher.launch.CrashReport.readTail(it, 200) }
                        ?: launch.logTail()
                }
            } catch (e: LumenException) {
                banner = Banner(e.userMessage, BannerTone.Error, e.action, actionLabel(e.action))
                log.warn("Запуск не удался: {}", e.userMessage)
            } catch (t: Throwable) {
                banner = Banner(Localization.format("ui.0040", t.message ?: Localization.format("ui.0338")))
                log.error("Запуск не удался", t)
            } finally {
                launching = false
                launchStage = null
                launchProgress = null
            }
        }
    }

    fun cancelLaunch() {
        launchJob?.cancel()
        launchJob = null
        launching = false
        launchStage = null
        launchProgress = null
    }

    /**
     * Push or clear the Discord presence.
     *
     * Presence is best effort by design: Discord absent, not running, or refusing the pipe is
     * the normal case and must never surface as an error. The call therefore runs on the IO
     * scope and every failure stays inside it.
     */
    /**
     * Publish whatever the user is doing right now, as Discord sees it.
     *
     * This is the shell's entry point: it fires on every screen change and every tab change. It
     * delegates to [publishPresence], which already handles the game-running case (with the
     * session timestamp) and the browsing case, so there is one place that speaks to Discord and
     * not three.
     */
    fun publishPresenceForCurrentActivity() {
        publishPresence(playing = gameRunning)
    }

    private fun publishPresence(playing: Boolean) {
        if (!discordPresence) return
        scope.launch {
            runCatching {
                val rpc = services.discordRpc
                if (!playing) {
                    rpc.updateMenuPresence(
                        details = Localization.tr("rpc.menuDetails"),
                        state = activityLabel(),
                    )
                    return@runCatching
                }
                val instance = selectedInstance
                val loaderName = instance?.loaderKind?.displayName ?: "Vanilla"
                val gameVer = instance?.gameVersion?.ifBlank { instance.versionId } ?: ""
                val details = Localization.format(
                    "rpc.playingDetails",
                    instance?.name ?: "Minecraft",
                    loaderName,
                    gameVer,
                ).trim()
                rpc.updateGamePresence(
                    details = details,
                    state = Localization.tr("rpc.playingState"),
                    startedAtEpochMs = gameSessionStartedAt ?: System.currentTimeMillis(),
                )
            }.onFailure { log.debug("Discord presence: {}", it.message) }
        }
    }

    /**
     * Store the Discord application id and reconnect.
     *
     * The id is the only thing that decides whether Discord shows anything at all, so it is
     * saved as it is typed rather than waiting for "Save" — otherwise a user who fixes
     * the id and closes the window loses it. An empty id clears the setting: presence then has
     * nothing to show, and the card says so instead of failing silently.
     */
    fun saveDiscordClientId() {
        val id = discordClientIdText.trim()
        services.setDiscordClientId(id)
        discordClientIdConfigured = services.discordClientId().isNotEmpty()
        if (id.isEmpty()) {
            banner = Banner(
                if (discordClientIdConfigured) {
                    Localization.format("ui.0041")
                } else {
                    Localization.format("ui.0042")
                },
                BannerTone.Info,
            )
            return
        }
        if (discordPresence) startPresenceIfEnabled()
    }

    /**
     * Save the Microsoft application (client) id.
     *
     * Saved by an explicit button rather than on every keystroke: unlike the Discord id, a
     * half-typed client id makes the next sign-in fail with an OAuth error that names the id,
     * so the partial value must not replace a working one while it is being edited. An empty
     * value clears the setting and disables Microsoft sign-in; offline accounts keep working.
     */
    fun saveMicrosoftClientId() {
        val id = microsoftClientIdText.trim()
        services.setMicrosoftClientId(id)
        microsoftClientIdConfigured = id.isNotEmpty()
        banner = if (id.isEmpty()) {
            Banner(Localization.format("ui.0043"), BannerTone.Info)
        } else {
            Banner(Localization.format("ui.0044"), BannerTone.Success)
        }
    }

    /**
     * Store the CurseForge API key from the settings field.
     *
     * The stored key is never read back into the field, so this is the only moment it is in
     * memory as text. An empty field is a no-op — removing a key is a separate action.
     */
    fun saveCurseForgeKey() {
        val key = curseForgeKeyText.trim()
        if (key.isEmpty()) return
        services.setCurseForgeApiKey(key)
        curseForgeKeyText = ""
        refreshCurseForgeKeyState()
        banner = Banner(Localization.format("ui.0045"), BannerTone.Success)
    }

    /** Remove the stored CurseForge key; an environment or bundled key, if set, stays in force. */
    fun clearCurseForgeKey() {
        services.setCurseForgeApiKey(null)
        refreshCurseForgeKeyState()
        banner = Banner(
            when {
                curseForgeKeySource == com.lumen.launcher.mods.CurseForgeKeySource.ENVIRONMENT ->
                    Localization.format("ui.0046")
                curseForgeKeySource == com.lumen.launcher.mods.CurseForgeKeySource.BUNDLED ->
                    Localization.format("ui.0047")
                else -> Localization.format("ui.0048")
            },
            BannerTone.Info,
        )
    }

    private fun refreshCurseForgeKeyState() {
        val resolved = services.resolvedCurseForgeKey()
        curseForgeKeyConfigured = resolved.present
        curseForgeKeySource = resolved.source
    }

    /** CurseForge answered 401/403 with the key that was in force at the time. */
    fun reportCurseForgeKeyRevoked() {
        val source = curseForgeKeySource
        val text = when (source) {
            com.lumen.launcher.mods.CurseForgeKeySource.ENVIRONMENT ->
                Localization.format("ui.0049") +
                    Localization.format("ui.0050")
            com.lumen.launcher.mods.CurseForgeKeySource.BUNDLED ->
                Localization.format("ui.0051") +
                    Localization.format("ui.0052")
            else ->
                Localization.format("ui.0053")
        }
        curseForgeKeyRevoked = true
        banner = Banner(text, BannerTone.Warning, RecoveryAction.ReopenSettings, Localization.format("ui.0054"))
    }

    /** Re-apply the presence after the user flips the setting. */
    fun applyDiscordPresence() {
        services.setStoredDiscordPresence(discordPresence)
        if (!discordPresence) {
            scope.launch { runCatching { services.discordRpc.close() } }
            return
        }
        services.discordRpc.resetBackoff()
        if (!discordClientIdConfigured) {
            banner = Banner(
                Localization.format("ui.0055") +
                    Localization.format("ui.0056") +
                    Localization.format("ui.0057"),
                BannerTone.Info,
            )
            return
        }
        publishPresence(playing = gameRunning)
    }

    // =======================================================================
    // Discord presence text
    // =======================================================================

    /**
     * The name of whatever the user is doing right now, as Discord shows it.
     *
     * This is the missing half of Rich Presence: the launcher used to publish a single
     * "Playing Minecraft" card at launch and a fixed "Choosing an instance" line everywhere else,
     * so a user switching library tabs saw a presence frozen on the wrong screen. Both the
     * screen and the tab are now part of the string.
     *
     * Returns `null` while a game is running, because the playing card is built separately from
     * the instance name.
     */
    private fun activityLabel(): String {
        if (gameRunning) return Localization.format("ui.0059")
        return when (screen) {
            Screen.Home -> Localization.format("ui.0060")
            Screen.Library -> when (selectedTab) {
                0 -> Localization.format("ui.0061")
                1 -> Localization.format("ui.0062")
                2 -> Localization.format("ui.0063")
                3 -> Localization.format("datapack.activity")
                INSTALLED_TAB -> Localization.format("ui.0064")
                else -> Localization.format("ui.0065")
            }
            Screen.Servers -> when (serverTab) {
                TAB_MINE -> Localization.format("ui.0066")
                TAB_PUBLIC -> Localization.format("ui.0067")
                TAB_LAN -> Localization.format("ui.0068")
                TAB_HISTORY -> Localization.format("ui.0069")
                else -> Localization.format("ui.0070")
            }
            Screen.Settings -> Localization.format("ui.0011")
            Screen.Diagnostics -> Localization.format("ui.0071")
            Screen.Help -> Localization.tr("cloud.presence")
            Screen.Login -> Localization.format("ui.0072")
            Screen.Splash -> "Lumen Launcher"
        }
    }

    /** Push the idle "browsing" presence once, at startup, when the switch is on. */
    fun startPresenceIfEnabled() {
        if (!discordPresence) return
        publishPresence(playing = gameRunning)
    }

    private suspend fun awaitPrepared(
        version: MinecraftVersion,
        gameDir: Path,
    ): VersionInstaller.PreparedFiles {
        var prepared: VersionInstaller.PreparedFiles? = null
        services.versionInstaller.prepare(version, gameDir).collect { event ->
            when (event) {
                is VersionInstaller.Stage -> launchStage = event.message
                is VersionInstaller.InstallProgress -> launchProgress = event.fraction
                is VersionInstaller.PreparedFiles -> prepared = event
            }
        }
        return prepared ?: throw LumenException(
            ErrorCode.UNEXPECTED,
            Localization.format("ui.0073"),
            RecoveryAction.Retry,
        )
    }

    private suspend fun buildAccount(): LaunchAccount? {
        val current = accountSession ?: return null
        // The game must never receive an expired token: a server answers it with
        // "Invalid session", far away from the launcher and impossible to fix from there.
        // Offline sessions never expire; a Microsoft one is renewed right before the process
        // starts. A dead refresh token stops the launch with a re-login action instead of
        // starting a game that cannot join anything.
        val session = if (services.auth.isOffline(current)) {
            current
        } else {
            services.auth.ensureFresh() ?: throw LumenException(
                ErrorCode.AUTH,
                Localization.format("ui.0074"),
                RecoveryAction.Reauthenticate,
            )
        }
        if (session !== current) {
            accountSession = session
            authState = AuthState.SignedIn(session)
            accountName = session.profile.name
        }
        return LaunchAccount(
            username = session.profile.name,
            uuid = session.profile.uuid,
            accessToken = session.accessToken,
            userType = session.userType,
            xuid = session.xuid,
        )
    }

    private suspend fun backupWorlds(instance: Instance) = withContext(Dispatchers.IO) {
        val worlds = services.worlds.listWorlds(instance.gameDir)
        worlds.forEach { world ->
            services.worlds.backup(instance.name, world, keep = 7)
        }
    }

    fun worlds(): List<WorldInfo> {
        val instance = selectedInstance ?: return emptyList()
        return runCatching { services.worlds.listWorlds(instance.gameDir) }.getOrDefault(emptyList())
    }

    fun backupNow() {
        val instance = selectedInstance ?: return
        if (worldBackupInFlight != null) return
        worldBackupInFlight = "*"
        scope.launch {
            try {
                backupWorlds(instance)
                banner = Banner(Localization.format("ui.0075"), BannerTone.Success)
            } catch (t: Throwable) {
                banner = Banner(t.userFacing())
            } finally {
                worldBackupInFlight = null
            }
        }
    }

    /** Create an atomic ZIP backup for one selected world without blocking the UI thread. */
    fun backupWorld(worldName: String) {
        val instance = selectedInstance ?: return
        if (worldBackupInFlight != null) return
        worldBackupInFlight = worldName
        scope.launch {
            try {
                val archive = withContext(Dispatchers.IO) {
                    val worlds = services.worlds.listWorlds(instance.gameDir)
                    val target = worlds.firstOrNull {
                        it.dir.fileName.toString().equals(worldName, ignoreCase = true) ||
                            it.name.equals(worldName, ignoreCase = true)
                    } ?: error(Localization.tr("worlds.notFound"))
                    services.worlds.backup(instance.name, target, keep = 7)
                }
                refreshWorldData()
                val parent = archive.parent?.toString() ?: archive.toString()
                banner = Banner(
                    Localization.format("worlds.backupSingleSuccess", worldName, archive.fileName.toString()),
                    BannerTone.Success,
                    RecoveryAction.OpenPath(parent),
                    actionLabel(RecoveryAction.OpenPath(parent)),
                )
            } catch (t: Throwable) {
                banner = Banner(t.userFacing(), BannerTone.Error)
            } finally {
                worldBackupInFlight = null
            }
        }
    }

    /** Toggle automatic world backups before mass mod updates and persist in `meta`. */
    @JvmName("setBackupWorldsBeforeModUpdateEnabled")
    fun setBackupWorldsBeforeModUpdate(enabled: Boolean) {
        backupWorldsBeforeModUpdate = enabled
        services.setStoredBackupWorldsBeforeModUpdate(enabled)
    }

    // -- world data, schematics, chunk map --------------------------------

    /** World cards for the selected instance, using data from `level.dat`. */
    var worldInfos by mutableStateOf<List<com.lumen.launcher.worlds.WorldData.Info>>(emptyList())
        private set

    /** Schematics in the instance. */
    var schematics by mutableStateOf<List<com.lumen.launcher.worlds.Schematics.Entry>>(emptyList())
        private set

    fun refreshWorldData() {
        val instance = selectedInstance ?: return
        scope.launch {
            worldInfos = withContext(Dispatchers.IO) {
                runCatching {
                    services.worlds.listWorlds(instance.gameDir).map {
                        com.lumen.launcher.worlds.WorldData.read(it.dir)
                    }
                }.getOrDefault(emptyList())
            }
            schematics = withContext(Dispatchers.IO) {
                runCatching { com.lumen.launcher.worlds.Schematics.list(instance.gameDir) }
                    .getOrDefault(emptyList())
            }
        }
    }

    /** Backups of one world (matching either its folder name or `levelname.txt` display name). */
    fun worldBackups(worldName: String): List<Path> {
        val instance = selectedInstance ?: return emptyList()
        val byDir = runCatching { services.worlds.backupsForWorld(instance.name, worldName) }.getOrDefault(emptyList())
        if (byDir.isNotEmpty()) return byDir
        val displayName = runCatching {
            services.worlds.listWorlds(instance.gameDir)
                .firstOrNull { it.dir.fileName.toString().equals(worldName, ignoreCase = true) }
                ?.name
        }.getOrNull()
        return if (!displayName.isNullOrBlank() && displayName != worldName) {
            runCatching { services.worlds.backupsForWorld(instance.name, displayName) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
    }

    /**
     * Restore a world from an archive.
     *
     * `WorldService.restore` renames the old world before overwriting, so
     * restoration is a safe copy: the previous version stays nearby instead of disappearing.
     */
    fun restoreWorld(archive: Path) {
        val instance = selectedInstance ?: return
        scope.launch {
            runCatching { services.worlds.restore(archive, instance.gameDir, overwrite = true) }
                .onFailure { banner = Banner(it.userFacing()) }
                .onSuccess {
                    refreshWorldData()
                    banner = Banner(Localization.format("ui.0076", archive.fileName), BannerTone.Success)
                }
        }
    }

    fun openLogs() {
        val instance = selectedInstance
        val dir = instance?.gameDir?.resolve("logs") ?: AppPaths.logs
        openPath(dir)
    }

    fun openInstanceFolder() {
        openPath(selectedInstance?.gameDir ?: AppPaths.instances)
    }

    fun openPath(path: Path) {
        runCatching {
            // Only open directories via Desktop.open so a file path can never trigger OS execution.
            val targetDir = if (java.nio.file.Files.isRegularFile(path)) {
                path.parent ?: path
            } else {
                path
            }
            Files2.ensureDir(targetDir)
            if (Desktop.isDesktopSupported()) Desktop.getDesktop().open(targetDir.toFile())
        }.onFailure {
            banner = Banner(Localization.format("ui.0077", path))
        }
    }

    // =======================================================================
    // Mods
    // =======================================================================

    fun refreshInstalledMods() {
        val instance = selectedInstance ?: run {
            installedMods = emptyList()
            return
        }
        scope.launch {
            installedMods = runCatching { services.mods.installedMods(instance) }
                .getOrDefault(emptyList())
        }
    }

    fun searchCatalogue(force: Boolean = false) {
        loadPage(page = 1, force = force)
    }

    private fun effectiveInstanceGameVersion(instance: Instance): String =
        instance.gameVersion.ifBlank {
            gameVersionFromProfileId(instance.versionId, instance.loaderKind)
        }

    /** Effective Minecraft version filter sent to catalogue searches (`null` means all versions). */
    val activeCatalogueGameVersion: String?
        get() = if (filterCatalogueByGameVersion) {
            selectedInstance?.let(::effectiveInstanceGameVersion)?.takeIf { it.isNotBlank() }
        } else {
            null
        }

    private fun currentCatalogueFilterSignature(): String {
        val instance = selectedInstance
        return listOf(
            activeCatalogueGameVersion.orEmpty(),
            instance?.loaderKind?.name.orEmpty(),
            catalogueSource.name,
        ).joinToString("|")
    }

    /** Toggle filtering catalogue search results by the active instance's Minecraft version. */
    fun toggleCatalogueGameVersionFilter() {
        filterCatalogueByGameVersion = !filterCatalogueByGameVersion
        catalogueSnapshots.clear()
        loadPage(1, force = true)
    }

    /**
     * Switch library tabs while preserving per-category pagination, query, and results across
     * **Mods / Shaders / Resource packs / Datapacks**.
     */
    fun selectLibraryTab(index: Int, type: ModProjectType, isInstalledTab: Boolean) {
        val wasInstalled = selectedTab == INSTALLED_TAB
        if (!wasInstalled) {
            catalogueSnapshots[catalogueType] = CatalogueTabSnapshot(
                query = catalogueQuery,
                page = cataloguePage,
                offset = catalogueOffset,
                results = catalogueResults,
                totalCount = catalogueTotalCount,
                totalPages = catalogueTotalPages,
                hasMore = catalogueHasMore,
                filterSignature = currentCatalogueFilterSignature(),
            )
        }
        selectedTab = index
        installedFilter = isInstalledTab
        if (isInstalledTab) {
            refreshInstalledContent()
            return
        }

        catalogueType = type
        if (type == ModProjectType.DATAPACK) refreshDatapackWorlds()
        val filterSig = currentCatalogueFilterSignature()
        val saved = catalogueSnapshots[type]
        if (saved != null && saved.filterSignature == filterSig && saved.results.isNotEmpty()) {
            catalogueJob?.cancel()
            catalogueQuery = saved.query
            cataloguePage = saved.page
            catalogueOffset = saved.offset
            catalogueResults = saved.results
            catalogueTotalCount = saved.totalCount
            catalogueTotalPages = saved.totalPages
            catalogueHasMore = saved.hasMore
            catalogueError = null
            isLoadingPage = false
            catalogueLoading = false
        } else {
            catalogueQuery = saved?.takeIf { it.filterSignature == filterSig }?.query.orEmpty()
            loadPage(1, force = true)
        }
    }

    /** Load [page] (1-based) with cancellation of any in-flight request and no duplicate calls. */
    fun loadPage(page: Int, force: Boolean = false, append: Boolean = false) {
        val targetPage = page.coerceAtLeast(1)
        val instance = selectedInstance
        val gameVersion = activeCatalogueGameVersion
        val loader = instance?.loaderKind
        val type = catalogueType
        val source = catalogueSource
        val query = catalogueQuery
        val signature = listOf(
            targetPage.toString(), gameVersion.orEmpty(), loader?.name.orEmpty(),
            type.name, source.name, query, append.toString(),
        ).joinToString("\u001f")
        // A duplicate request for the same page and filters is ignored; a changed filter or
        // page cancels the stale job even while it is still in flight.
        if (isLoadingPage && signature == catalogueSignature && !force) return
        if (targetPage != 1) {
            catalogueTotalPages?.let { total ->
                if (targetPage > total) return
            }
        }
        catalogueSignature = signature
        val offset = com.lumen.launcher.mods.CatalogPagination.offsetOf(targetPage, cataloguePageSize)

        catalogueJob?.cancel()
        cataloguePage = targetPage
        catalogueOffset = offset
        catalogueLoading = true
        isLoadingPage = true
        catalogueError = null
        // Clearing only on explicit resets or fresh tab/query reloads keeps the grid steady
        // when stepping between pages, avoiding layout jumps while the next page loads.
        if (force) {
            catalogueResults = emptyList()
            if (targetPage == 1) {
                catalogueTotalCount = null
                catalogueTotalPages = null
            }
        } else if (targetPage == 1 && catalogueResults.isEmpty()) {
            catalogueTotalCount = null
            catalogueTotalPages = null
        }

        catalogueJob = scope.launch {
            try {
                val result = services.mods.search(
                    query = query,
                    gameVersion = gameVersion,
                    loader = loader,
                    type = type,
                    source = source,
                    offset = offset,
                    limit = cataloguePageSize,
                )
                // Discard a response for a category the user has already left.
                if (catalogueType == type && catalogueSource == source && catalogueQuery == query &&
                    activeCatalogueGameVersion == gameVersion
                ) {
                    val updatedItems = if (!append || targetPage == 1) {
                        result.items
                    } else {
                        val seen = catalogueResults.map { "${it.source}:${it.id}" }.toHashSet()
                        catalogueResults + result.items.filter { seen.add("${it.source}:${it.id}") }
                    }
                    catalogueResults = updatedItems
                    cataloguePage = result.page
                    catalogueOffset = result.offset
                    cataloguePageSize = result.pageSize
                    catalogueTotalCount = result.totalCount
                    catalogueTotalPages = result.totalPages
                    catalogueHasMore = result.hasMore
                    catalogueSnapshots[type] = CatalogueTabSnapshot(
                        query = query,
                        page = result.page,
                        offset = result.offset,
                        results = updatedItems,
                        totalCount = result.totalCount,
                        totalPages = result.totalPages,
                        hasMore = result.hasMore,
                        filterSignature = currentCatalogueFilterSignature(),
                    )
                }
            } catch (e: CancellationException) {
                // A newer keystroke or tab switch replaced this request; keep its state untouched.
                throw e
            } catch (e: LumenException) {
                catalogueError = e.userMessage
                if (e.code == ErrorCode.AUTH && source == ModSource.CURSEFORGE) {
                    reportCurseForgeKeyRevoked()
                }
                banner = Banner(e.userMessage, BannerTone.Error, e.action, actionLabel(e.action))
            } catch (t: Throwable) {
                catalogueError = Localization.format("ui.0078", t.message ?: Localization.format("ui.0182"))
            } finally {
                // A cancelled job must not clear the flags of the job that replaced it.
                if (catalogueSignature == signature) {
                    isLoadingPage = false
                    catalogueLoading = false
                }
            }
        }
    }

    /** Append the next page when the provider reports more results. */
    fun loadNextPage() {
        if (isLoadingPage || !catalogueHasMore) return
        loadPage(page = cataloguePage + 1, append = true)
    }

    /** Change the active source and restart from page 1. */
    fun selectCatalogueSource(source: ModSource) {
        if (catalogueSource == source) return
        catalogueSource = source
        catalogueSnapshots.clear()
        loadPage(1, force = true)
    }

    /** Cycle catalogue sources: Modrinth -> CurseForge (and All when CurseForge key is configured). */
    fun cycleCatalogueSource() {
        val next = when (catalogueSource) {
            ModSource.MODRINTH -> if (curseForgeKeyConfigured) ModSource.ALL else ModSource.CURSEFORGE
            ModSource.ALL -> ModSource.CURSEFORGE
            ModSource.CURSEFORGE -> ModSource.MODRINTH
        }
        selectCatalogueSource(next)
    }

    // =======================================================================
    // Web installation and Downloads watcher
    // =======================================================================

    /** Install a Modrinth/CurseForge project page or a direct `.jar`/`.zip`/`.mrpack` URL. */
    fun installFromUrl(url: String, instanceId: Long? = null) {
        if (webInstallInFlight) return
        val instance = instanceForWebInstall(instanceId) ?: return
        webInstallInFlight = true
        scope.launch {
            try {
                val result = services.webContentInstaller.installFromUrl(url, instance)
                onWebContentInstalled(result, instance)
                webInstallSuccessCount++
            } catch (e: WebInstallException) {
                banner = Banner(webInstallMessage(e), BannerTone.Error)
            } catch (e: LumenException) {
                banner = Banner(e.userMessage, BannerTone.Error, e.action, actionLabel(e.action))
            } catch (t: Throwable) {
                banner = Banner(t.message ?: Localization.format("ui.0182"), BannerTone.Error)
            } finally {
                webInstallInFlight = false
            }
        }
    }

    /** Install a downloaded or dropped local Minecraft file into an instance. */
    fun installFromLocalFile(path: Path, instanceId: Long? = null) {
        if (webInstallInFlight) return
        val instance = instanceForWebInstall(instanceId) ?: return
        webInstallInFlight = true
        scope.launch {
            try {
                val result = services.webContentInstaller.installFromLocalFile(path, instance)
                onWebContentInstalled(result, instance)
            } catch (e: WebInstallException) {
                banner = Banner(webInstallMessage(e), BannerTone.Error)
            } catch (e: LumenException) {
                banner = Banner(e.userMessage, BannerTone.Error, e.action, actionLabel(e.action))
            } catch (t: Throwable) {
                banner = Banner(t.message ?: Localization.format("ui.0182"), BannerTone.Error)
            } finally {
                webInstallInFlight = false
            }
        }
    }

    /** Accept the one-click suggestion from the Downloads watcher and clear the card. */
    fun installPendingDownload(content: PendingDownloadedContent, instanceId: Long? = null) {
        dismissPendingDownload(content)
        installFromLocalFile(content.path, instanceId)
    }

    private fun instanceForWebInstall(instanceId: Long?): Instance? {
        val instance = instanceId?.let { id -> instances.firstOrNull { it.id == id } } ?: selectedInstance
        if (instance == null) {
            banner = Banner(Localization.tr("webInstall.selectInstanceFirst"), BannerTone.Warning)
        }
        return instance
    }

    private fun onWebContentInstalled(
        result: com.lumen.launcher.web.WebInstallResult,
        instance: Instance,
    ) {
        refreshInstalledMods()
        refreshInstalledContent()
        val details = result.dependenciesInstalled.takeIf { it.isNotEmpty() }
            ?.let { Localization.format("webInstall.depsSuffix", it.size) }.orEmpty()
        banner = Banner(
            Localization.format("webInstall.installedBanner", instance.name, result.fileName, details),
            BannerTone.Success,
        )
        if (result.importedInstanceName != null) {
            banner = Banner(
                Localization.format("webInstall.modpackReady", result.importedInstanceName, result.target.toString()),
                BannerTone.Info,
            )
        }
    }

    private fun webInstallMessage(error: WebInstallException): String {
        // Core exceptions carry detailed Russian prose; in English UI fall back to localized
        // error-code messages whenever the core message contains Cyrillic text.
        val raw = error.message.trim()
        val hasCyrillic = raw.any { it in '\u0400'..'\u04FF' }
        if (isRussian && raw.isNotEmpty() && error.errorCode != WebInstallErrorCode.BAD_URL) {
            return raw
        }
        if (!isRussian && raw.isNotEmpty() && !hasCyrillic && error.errorCode != WebInstallErrorCode.BAD_URL) {
            return raw
        }
        return when (error.errorCode) {
            WebInstallErrorCode.BAD_URL -> Localization.tr("webInstall.badUrl")
            WebInstallErrorCode.UNSUPPORTED_FILE -> Localization.tr("webInstall.unsupportedFile")
            WebInstallErrorCode.INCOMPATIBLE_VERSION -> Localization.tr("webInstall.incompatibleVersion")
            WebInstallErrorCode.INCOMPATIBLE_LOADER -> Localization.tr("webInstall.incompatibleLoader")
            WebInstallErrorCode.NOT_FOUND -> Localization.tr("webInstall.notFound")
            WebInstallErrorCode.DISTRIBUTION_FORBIDDEN -> Localization.tr("webInstall.distributionForbidden")
            WebInstallErrorCode.SIZE_LIMIT -> Localization.tr("webInstall.sizeLimit")
            WebInstallErrorCode.NETWORK -> Localization.tr("webInstall.networkError")
            WebInstallErrorCode.IO -> Localization.tr("webInstall.ioError")
        }
    }

    /** Open the public catalogue search page in the user's default browser. */
    fun openWebSearchInBrowser(query: String) {
        val encoded = java.net.URLEncoder.encode(query.trim(), Charsets.UTF_8.name())
        openBrowser("https://modrinth.com/search?query=$encoded")
    }

    /** Persist and apply the Downloads folder watcher toggle. */
    @JvmName("setAutoWatchDownloadsEnabled")
    fun setAutoWatchDownloads(enabled: Boolean) {
        autoWatchDownloads = enabled
        services.setStoredAutoWatchDownloads(enabled)
        if (enabled) startDownloadsWatcher() else stopDownloadsWatcher()
    }

    /** Hide the one-click download suggestion, optionally checking that it is still the same file. */
    fun dismissPendingDownload(content: PendingDownloadedContent? = null) {
        if (content == null || pendingDownloadedContent?.path == content.path) {
            pendingDownloadedContent = null
        }
    }

    private fun startDownloadsWatcher() {
        if (downloadsWatcher != null) return
        downloadsWatcher = services.createDownloadsWatcher { pending ->
            pendingDownloadedContent = pending
        }.also { it.start() }
    }

    private fun stopDownloadsWatcher() {
        downloadsWatcher?.close()
        downloadsWatcher = null
    }

    /**
     * Open the optional-dependency picker and wait for the user's answer.
     *
     * Returns the accepted versions. Installation pauses at this step: while the dialog is open,
     * no bytes are downloaded, and cancelling means "install nothing optional",
     * not cancelling the mod installation itself.
     */
    private suspend fun offerOptionalDependencies(
        projectTitle: String,
        optional: List<com.lumen.launcher.mods.ModVersion>,
    ): List<com.lumen.launcher.mods.ModVersion> {
        val request = OptionalDependencyRequest(projectTitle, optional)
        optionalRequest = request
        return try {
            kotlinx.coroutines.suspendCancellableCoroutine { continuation ->
                optionalContinuation = continuation
            }
        } finally {
            optionalRequest = null
            optionalContinuation = null
        }
    }

    /** Accept the optional-dependency dialog decision. */
    fun resolveOptionalDependencies(accepted: List<com.lumen.launcher.mods.ModVersion>) {
        optionalContinuation?.resume(accepted)
    }

    /** Close the dialog without installing anything optional. */
    fun declineOptionalDependencies() {
        optionalContinuation?.resume(emptyList())
    }

    fun refreshDatapackWorlds() {
        val instance = selectedInstance ?: run {
            datapackWorlds = emptyList()
            datapackWorldName = null
            return
        }
        val names = runCatching {
            services.worlds.listWorlds(instance.gameDir).map { it.dir.fileName.toString() }
        }.getOrDefault(emptyList())
        datapackWorlds = names
        if (datapackWorldName !in names) {
            datapackWorldName = names.firstOrNull()
        }
    }

    private suspend fun askShaderLoaderChoice(prompt: ShaderLoaderPrompt): ShaderLoaderChoice {
        shaderLoaderPrompt = prompt
        return try {
            suspendCancellableCoroutine { continuation ->
                shaderLoaderContinuation = continuation
            }
        } finally {
            shaderLoaderPrompt = null
            shaderLoaderContinuation = null
        }
    }

    fun resolveShaderLoaderPrompt(choice: ShaderLoaderChoice) {
        shaderLoaderContinuation?.resume(choice)
    }

    /** Attempt to locate and install (or re-enable) Iris or Oculus for [instance]. */
    private suspend fun tryInstallRecommendedShaderLoader(
        recommended: RecommendedShaderLoader,
        instance: Instance,
    ): Boolean {
        val loader = instance.loaderKind ?: return false
        val gameVersion = effectiveInstanceGameVersion(instance)
        // If a disabled Iris/Oculus jar is already parked in mods/, re-enable it cleanly instead of duplicating it.
        val disabledLoader = withContext(Dispatchers.IO) {
            runCatching { services.mods.installedMods(instance) }.getOrDefault(emptyList())
                .firstOrNull { mod ->
                    !mod.enabled && ShaderLoaderAdvisor.isShaderLoaderEntry(mod.projectId, mod.title, mod.fileName)
                }
        }
        if (disabledLoader != null) {
            val reenabled = runCatching {
                services.mods.setEnabled(instance, disabledLoader, enabled = true)
                true
            }.onFailure { err ->
                log.warn("Re-enabling {} failed: {}", disabledLoader.fileName, err.message)
            }.getOrDefault(false)
            if (reenabled) return true
        }
        // Prefer Modrinth first, falling back to CurseForge when configured.
        val candidatesToTry = buildList {
            add(ModSource.MODRINTH to recommended.modrinthSlug)
            add(ModSource.MODRINTH to recommended.modrinthProjectId)
            if (curseForgeKeyConfigured) {
                add(ModSource.CURSEFORGE to recommended.curseForgeProjectId)
                add(ModSource.CURSEFORGE to recommended.curseForgeSlug)
            }
        }
        for ((source, slugOrId) in candidatesToTry) {
            val loaderProject = runCatching { services.mods.project(source, slugOrId) }.getOrNull() ?: continue
            val versions = runCatching { services.mods.versions(loaderProject, gameVersion, loader) }
                .getOrDefault(emptyList())
            val compatible = versions.filter {
                it.downloadUrl.isNotBlank() &&
                    com.lumen.launcher.mods.CompatibilityChecker.check(it, gameVersion, loader).compatible
            }
            val chosen = services.mods.pickVersion(compatible, gameVersion, loader) ?: continue
            val ok = runCatching {
                services.mods.install(chosen, instance, autoDependencies = true).collect { event ->
                    when (event) {
                        is ModProgress.Downloading ->
                            modProgressText = Localization.format("ui.0083", event.fileName) +
                                (event.fraction?.let { " — ${(it * 100).toInt()}%" } ?: "")
                        is ModProgress.Installing ->
                            modProgressText = Localization.format("ui.0084", event.fileName)
                        else -> Unit
                    }
                }
                true
            }.onFailure { err ->
                log.warn("Auto-install of {} failed via {}: {}", recommended.displayName, source, err.message)
            }.getOrDefault(false)
            if (ok) return true
        }
        return false
    }

    fun installMod(project: ModProject) {
        val instance = selectedInstance ?: run {
            banner = Banner(Localization.format("ui.0027"))
            return
        }
        val targetWorld = if (project.projectType == ModProjectType.DATAPACK) {
            if (datapackWorldName == null) refreshDatapackWorlds()
            datapackWorldName?.takeIf { it.isNotBlank() } ?: run {
                banner = Banner(Localization.format("datapack.selectWorldError"))
                return
            }
        } else null
        if (modActionInFlight != null) return
        modActionInFlight = project.id
        modProgressText = Localization.format("ui.0079")
        val gameVersion = effectiveInstanceGameVersion(instance)
        val loader = instance.loaderKind

        scope.launch {
            try {
                // Smart shader-loader check before downloading a shader pack.
                var requestedShaderLoader: RecommendedShaderLoader? = null
                if (project.projectType == ModProjectType.SHADER) {
                    val (currentContent, currentMods) = withContext(Dispatchers.IO) {
                        runCatching { services.installedContent.reconcile(instance) }
                        val content = runCatching { services.installedContent.load(instance) }.getOrDefault(installedContent)
                        val mods = runCatching { services.mods.installedMods(instance) }.getOrDefault(emptyList())
                        content to mods
                    }
                    if (!ShaderLoaderAdvisor.hasShaderLoader(currentContent, currentMods)) {
                        val rec = ShaderLoaderAdvisor.recommendedFor(loader)
                        val choice = askShaderLoaderChoice(
                            ShaderLoaderPrompt(
                                shaderTitle = project.title,
                                instanceName = instance.name,
                                gameVersion = gameVersion,
                                loaderKind = loader,
                                recommendedLoader = rec,
                            ),
                        )
                        when (choice) {
                            ShaderLoaderChoice.CANCEL -> return@launch
                            ShaderLoaderChoice.INSTALL_LOADER_AND_SHADER -> requestedShaderLoader = rec
                            ShaderLoaderChoice.SHADER_ONLY -> requestedShaderLoader = null
                        }
                    }
                }

                val candidates = services.mods.versions(project, gameVersion, loader)
                val version = services.mods.pickVersion(candidates, gameVersion, loader)
                    ?: throw LumenException(
                        ErrorCode.INCOMPATIBLE,
                        Localization.format("ui.0080", project.title, gameVersion.ifBlank { Localization.format("ui.0339") }) +
                            Localization.format("ui.0081"),
                        RecoveryAction.OpenVersionPicker,
                    )

                // Optional-dependency dialog: shown before the first download,
                // so the user's choice is a real choice rather than a silent substitution.
                val plan = services.mods.planInstall(version, instance, autoDependencies = autoDependencies)
                if (!plan.ok) {
                    throw LumenException(
                        ErrorCode.INCOMPATIBLE,
                        plan.problem ?: Localization.format("ui.0082"),
                        RecoveryAction.OpenVersionPicker,
                    )
                }
                val optional = plan.optional
                val accepted = if (optional.isEmpty()) {
                    emptyList()
                } else {
                    offerOptionalDependencies(project.title, optional)
                }

                services.mods.install(
                    version = version,
                    instance = instance,
                    acceptedOptional = accepted,
                    worldName = targetWorld,
                    autoDependencies = autoDependencies,
                ).collect { event ->
                    when (event) {
                        is ModProgress.Resolving -> modProgressText = event.label
                        is ModProgress.Downloading ->
                            modProgressText = Localization.format("ui.0083", event.fileName) +
                                (event.fraction?.let { " — ${(it * 100).toInt()}%" } ?: "")
                        is ModProgress.Installing -> modProgressText = Localization.format("ui.0084", event.fileName)
                        is ModProgress.Failed -> modProgressText = event.message
                        is ModProgress.Done -> modProgressText = Localization.format("ui.0085", event.installed.size)
                    }
                }

                var shaderLoaderInstalled = false
                if (requestedShaderLoader != null) {
                    modProgressText = Localization.format("shaderPrompt.installingLoader", requestedShaderLoader.displayName)
                    shaderLoaderInstalled = tryInstallRecommendedShaderLoader(requestedShaderLoader, instance)
                }

                refreshInstalledMods()
                refreshInstalledContent()
                dependencyAuditReport = null
                banner = when {
                    requestedShaderLoader != null && shaderLoaderInstalled -> Banner(
                        Localization.format("shaderPrompt.installedBoth", project.title, requestedShaderLoader.displayName),
                        BannerTone.Success,
                    )
                    requestedShaderLoader != null && !shaderLoaderInstalled -> Banner(
                        Localization.format("shaderPrompt.loaderUnavailable", requestedShaderLoader.displayName, gameVersion),
                        BannerTone.Warning,
                    )
                    else -> Banner(
                        Localization.format("ui.0086", project.title, folderHint(project.projectType)),
                        BannerTone.Success,
                    )
                }
            } catch (e: LumenException) {
                banner = Banner(e.userMessage, BannerTone.Error, e.action, actionLabel(e.action))
            } catch (t: Throwable) {
                banner = Banner(Localization.format("ui.0087", t.message ?: Localization.format("ui.0182")))
            } finally {
                modActionInFlight = null
                modProgressText = null
            }
        }
    }

    fun toggleMod(mod: InstalledMod, enabled: Boolean) {
        val instance = selectedInstance ?: return
        scope.launch {
            runCatching { services.mods.setEnabled(instance, mod, enabled) }
                .onFailure { err ->
                    val isConflict = err.message?.contains("Name conflict", ignoreCase = true) == true
                    banner = if (isConflict) {
                        Banner(Localization.format("modToggle.conflictError", mod.fileName), BannerTone.Error)
                    } else {
                        Banner(err.userFacing())
                    }
                }
                .onSuccess {
                    refreshInstalledMods()
                    refreshInstalledContent()
                    dependencyAuditReport = null
                }
        }
    }

    fun uninstallMod(mod: InstalledMod) {
        val instance = selectedInstance ?: return
        scope.launch {
            runCatching { services.mods.uninstall(instance, mod) }
                .onFailure { banner = Banner(it.userFacing()) }
                .onSuccess {
                    refreshInstalledMods()
                    refreshInstalledContent()
                    dependencyAuditReport = null
                    banner = Banner(Localization.format("ui.0088", mod.title), BannerTone.Info)
                }
        }
    }

    /** Audit installed mods for missing required libraries (`Fabric API`, `GeckoLib`, `Cloth Config`, etc.). */
    fun checkInstalledModDependencies() {
        val instance = selectedInstance ?: return
        if (dependencyAuditChecking || dependencyAuditInstalling || modBatchUpdating) return
        dependencyAuditChecking = true
        scope.launch {
            try {
                val report = services.modDependencyAudit.audit(instance)
                if (selectedInstanceId == instance.id) {
                    dependencyAuditReport = report
                }
                banner = if (report.allSatisfied) {
                    Banner(
                        Localization.format("deps.allSatisfied", report.checkedModsCount),
                        BannerTone.Success,
                    )
                } else {
                    Banner(
                        Localization.format("deps.missingBanner", report.missing.size),
                        BannerTone.Warning,
                    )
                }
            } catch (t: Throwable) {
                banner = Banner(Localization.format("deps.error", t.userFacing()), BannerTone.Error)
            } finally {
                dependencyAuditChecking = false
            }
        }
    }

    /** Install every missing required library detected by [checkInstalledModDependencies] in one click. */
    fun installMissingModDependencies() {
        val instance = selectedInstance ?: return
        val report = dependencyAuditReport ?: return
        if (report.fixableCount == 0 || dependencyAuditInstalling || modBatchUpdating) return
        dependencyAuditInstalling = true
        modBatchStatusText = Localization.tr("deps.installing")
        scope.launch {
            try {
                var installedCount = 0
                services.modDependencyAudit.installMissing(instance, report).collect { event ->
                    when (event) {
                        is ModProgress.Downloading ->
                            modBatchStatusText = Localization.format("ui.0083", event.fileName)
                        is ModProgress.Installing ->
                            modBatchStatusText = Localization.format("ui.0084", event.fileName)
                        is ModProgress.Done -> installedCount = event.installed.size
                        else -> Unit
                    }
                }
                refreshInstalledMods()
                refreshInstalledContent()
                val verifyReport = runCatching { services.modDependencyAudit.audit(instance) }.getOrNull()
                dependencyAuditReport = verifyReport?.takeIf { !it.allSatisfied }
                banner = Banner(
                    Localization.format("deps.installedDone", installedCount.coerceAtLeast(report.fixableCount)),
                    BannerTone.Success,
                )
            } catch (t: Throwable) {
                banner = Banner(Localization.format("deps.error", t.userFacing()), BannerTone.Error)
            } finally {
                dependencyAuditInstalling = false
                if (!modBatchUpdating) modBatchStatusText = null
            }
        }
    }

    /** Open the `mods`, `shaderpacks`, or `resourcepacks` directory of the active instance. */
    fun openContentFolder(type: ContentType) {
        val instance = selectedInstance ?: return
        val folder = services.installedContent.directoryFor(instance, type) ?: instance.gameDir
        openPath(folder)
    }

    // -- installed content (mods + shaders + resource packs) ------------------

    /**
     * Read the instance's installed content: the recorded rows joined with the folder scan.
     *
     * The scan runs whenever the table is empty for this instance, so an existing installation
     * with a hand-filled `mods/` folder gets its rows on the first visit instead of on the first
     * install.
     */
    fun refreshInstalledContent() {
        val instance = selectedInstance ?: run {
            installedContent = emptyList()
            return
        }
        scope.launch {
            installedContentLoading = true
            try {
                val service = services.installedContent
                runCatching { service.reconcile(instance) }
                installedContent = runCatching { service.load(instance) }
                    .getOrDefault(emptyList())
            } catch (t: Throwable) {
                log.warn("Не удалось загрузить установленный контент: {}", t.message)
            } finally {
                installedContentLoading = false
            }
        }
    }

    /** Content of one kind, for the pill buttons above the grid. */
    fun installedOf(type: ContentType): List<InstalledContent> =
        installedContent.filter { it.contentType == type }

    private fun ContentType.toProjectType(): ModProjectType = when (this) {
        ContentType.MOD -> ModProjectType.MOD
        ContentType.SHADER -> ModProjectType.SHADER
        ContentType.RESOURCEPACK -> ModProjectType.RESOURCEPACK
        ContentType.DATAPACK -> ModProjectType.DATAPACK
    }

    /**
     * Where an install of [type] landed, in the words the game itself uses for the folders.
     */
    private fun folderHint(type: ModProjectType): String = when (type) {
        ModProjectType.MOD -> Localization.format("ui.0089")
        ModProjectType.SHADER -> Localization.format("ui.0090")
        ModProjectType.RESOURCEPACK -> Localization.format("ui.0091")
        ModProjectType.DATAPACK -> Localization.format("datapack.folder")
    }

    fun setContentEnabled(item: InstalledContent, enabled: Boolean) {
        val instance = selectedInstance ?: return
        scope.launch {
            runCatching {
                if (item.contentType == ContentType.MOD) {
                    services.mods.setEnabled(
                        instance,
                        InstalledMod(
                            projectId = item.projectId.orEmpty(),
                            title = item.title,
                            versionNumber = item.versionNumber.orEmpty(),
                            fileName = item.fileName,
                            enabled = !enabled,
                            source = null,
                        ),
                        enabled,
                    )
                } else {
                    services.installedContent.setEnabled(instance, item.contentType, item.fileName, enabled)
                }
            }
                .onFailure { err ->
                    val isConflict = err.message?.contains("Name conflict", ignoreCase = true) == true
                    banner = if (isConflict) {
                        Banner(Localization.format("modToggle.conflictError", item.fileName), BannerTone.Error)
                    } else {
                        Banner(err.userFacing())
                    }
                }
                .onSuccess {
                    refreshInstalledMods()
                    refreshInstalledContent()
                    dependencyAuditReport = null
                }
        }
    }

    fun removeContent(item: InstalledContent) {
        val instance = selectedInstance ?: return
        scope.launch {
            runCatching {
                if (item.contentType == ContentType.MOD) {
                    services.mods.uninstall(
                        instance,
                        InstalledMod(
                            projectId = item.projectId.orEmpty(),
                            title = item.title,
                            versionNumber = item.versionNumber.orEmpty(),
                            fileName = item.fileName,
                            enabled = item.enabled,
                            source = null,
                        ),
                    )
                } else {
                    services.installedContent.remove(instance, item.contentType, item.fileName)
                }
            }
                .onFailure { banner = Banner(it.userFacing()) }
                .onSuccess {
                    refreshInstalledMods()
                    refreshInstalledContent()
                    banner = Banner(Localization.format("ui.0088", item.title), BannerTone.Info)
                }
        }
    }

    /**
     * "Update" on one installed entry: look the project up in the catalogue the row says it
     * came from, and install the newest compatible version over the file.
     */
    fun updateContent(item: InstalledContent) {
        val instance = selectedInstance ?: return
        val projectId = item.projectId ?: run {
            banner = Banner(Localization.format("ui.0092", item.title))
            return
        }
        if (modActionInFlight != null) return
        modActionInFlight = item.fileName
        modProgressText = Localization.format("ui.0093")
        val gameVersion = instance.gameVersion
        val loader = instance.loaderKind
        val source = runCatching { ModSource.valueOf(item.source?.trim()?.uppercase() ?: "MODRINTH") }
            .getOrDefault(ModSource.MODRINTH)
        scope.launch {
            try {
                val candidates = runCatching {
                    services.mods.search(item.title, gameVersion, loader, item.contentType.toProjectType(), source, limit = 10).items
                }.getOrDefault(emptyList())
                val project = candidates.firstOrNull { it.id.equals(projectId, ignoreCase = true) }
                    ?: candidates.firstOrNull()
                    ?: runCatching { services.mods.project(source, projectId) }.getOrNull()
                    ?: throw LumenException(
                        ErrorCode.NOT_FOUND,
                        Localization.format("ui.0094", item.title),
                        RecoveryAction.Retry,
                    )
                val versions = runCatching { services.mods.versions(project, gameVersion, loader) }
                    .getOrDefault(emptyList())
                val newest = versions.firstOrNull()
                if (newest == null || newest.versionNumber == item.versionNumber) {
                    banner = Banner(Localization.format("ui.0095", item.title), BannerTone.Info)
                    return@launch
                }
                services.mods.install(newest, instance, worldName = item.worldName).collect { event ->
                    when (event) {
                        is ModProgress.Resolving -> modProgressText = event.label
                        is ModProgress.Downloading ->
                            modProgressText = Localization.format("ui.0083", event.fileName) +
                                (event.fraction?.let { " — ${(it * 100).toInt()}%" } ?: "")

                        is ModProgress.Installing -> modProgressText = Localization.format("ui.0084", event.fileName)
                        is ModProgress.Failed -> modProgressText = event.message
                        is ModProgress.Done -> modProgressText = Localization.format("ui.0085", event.installed.size)
                    }
                }
                refreshInstalledMods()
                refreshInstalledContent()
                banner = Banner(
                    Localization.format("ui.0096", item.title, newest.versionNumber) +
                        Localization.format("ui.0097", folderHint(item.contentType.toProjectType())),
                    BannerTone.Success,
                )
            } catch (e: LumenException) {
                banner = Banner(e.userMessage, BannerTone.Error, e.action, actionLabel(e.action))
            } catch (t: Throwable) {
                banner = Banner(Localization.format("ui.0098", t.message ?: Localization.format("ui.0182")))
            } finally {
                modActionInFlight = null
                modProgressText = null
            }
        }
    }

    /**
     * "Check updates" for one content kind, with the per-type compatibility check the
     * catalogue facet already performs: a shader is checked as `project_type:shader`, a pack as
     * `project_type:resourcepack`.
     */
    fun checkContentUpdates(type: ContentType) {
        val items = installedOf(type).filter { it.projectId != null }
        if (items.isEmpty()) {
            banner = Banner(Localization.format("ui.0099"), BannerTone.Info)
            return
        }
        banner = Banner(Localization.format("ui.0100", items.size), BannerTone.Info)
        scope.launch {
            var found = 0
            for (item in items) {
                runCatching {
                    val gameVersion = selectedInstance?.versionId?.substringBefore('-')
                    val loader = selectedInstance?.loaderKind
                    val source = runCatching {
                        ModSource.valueOf(item.source?.trim()?.uppercase() ?: "MODRINTH")
                    }.getOrDefault(ModSource.MODRINTH)
                    val project = runCatching { services.mods.project(source, item.projectId!!) }.getOrNull()
                    if (project != null) {
                        val versions = runCatching { services.mods.versions(project, gameVersion, loader) }
                            .getOrDefault(emptyList())
                        if (versions.any { it.versionNumber != item.versionNumber }) found++
                    }
                }
            }
            banner = when (found) {
                0 -> Banner(Localization.format("ui.0101"), BannerTone.Info)
                1 -> Banner(Localization.format("ui.0102"), BannerTone.Success)
                else -> Banner(Localization.format("ui.0103", found), BannerTone.Success)
            }
        }
    }

    // =======================================================================
    // Servers
    // =======================================================================

    /** Load the directory, seed the public list on first run, then ping everything once. */
    fun loadServers() {
        scope.launch {
            runCatching { services.servers.ensureSeeds() }
                .onFailure { log.warn("Не удалось подготовить список серверов: {}", it.message) }
            val list = runCatching { services.servers.list() }.getOrDefault(emptyList())
            servers = list
            refreshServers()
        }
    }

    fun refreshServers() {
        if (serversRefreshing) return
        serversRefreshing = true
        scope.launch {
            val statuses = services.servers.refreshAll()
            serverStatuses = statuses.associate { (server, status) ->
                "${server.host}:${server.port}" to status
            }
            statuses.forEach { (server, status) ->
                if (status != null) recordPing(server.key, status.latencyMs)
            }
            servers = runCatching { services.servers.list() }.getOrDefault(servers)
            serversRefreshing = false
        }
    }

    /** Load or refresh the full catalog through the shared core service. */
    fun loadServerCatalog(forceRefresh: Boolean = false) {
        if (serverCatalogLoading) return
        serverCatalogLoading = true
        scope.launch {
            val entries = runCatching { services.serverDirectory.loadCatalog(forceRefresh = forceRefresh) }
                .onFailure { log.warn("Не удалось загрузить каталог серверов: {}", it.message) }
                .getOrDefault(services.serverDirectory.cachedCatalog())
            serverCatalog = entries
            serverCatalogSource = services.serverDirectory.catalogSource()
            serverCatalogLoading = false
        }
    }

    /** Address queries ping immediately; text queries search the entire catalog. */
    fun searchServers(query: String, sort: ServerSort = serverSort) {
        serverSearchQuery = query
        serverSort = sort
        if (query.isBlank()) {
            serverSearchResults = emptyList()
            return
        }
        serverSearchLoading = true
        scope.launch {
            try {
                val results = services.serverDirectory.searchServers(query, sort)
                if (serverSearchQuery == query) serverSearchResults = results
            } catch (t: Throwable) {
                log.warn("Поиск серверов не удался: {}", t.message)
                if (serverSearchQuery == query) serverSearchResults = emptyList()
            } finally {
                serverSearchLoading = false
            }
        }
    }

    /** Ping one address and publish a single live card without changing the catalog. */
    fun pingDirectAddress(raw: String) {
        val address = ServerQuery.parseAddress(raw) ?: return
        serverSearchQuery = raw
        serverSearchLoading = true
        scope.launch {
            try {
                val result = services.serverDirectory.pingDirectAddress(address)
                if (serverSearchQuery == raw) serverSearchResults = listOf(result)
            } catch (t: Throwable) {
                log.warn("Прямой пинг сервера не удался: {}", t.message)
                if (serverSearchQuery == raw) serverSearchResults = emptyList()
            } finally {
                serverSearchLoading = false
            }
        }
    }

    fun selectServerSort(sort: ServerSort) {
        serverSort = sort
        if (serverSearchQuery.isNotBlank()) searchServers(serverSearchQuery, sort)
    }

    /** Persisted in the `meta` table, defaulting to true for an existing installation. */
    fun setMinimizeToTrayOnClose(enabled: Boolean) {
        minimizeToTrayOnClose = enabled
        services.setStoredMinimizeToTrayOnClose(enabled)
    }

    /**
     * Append one sample to a server's sparkline series.
     *
     * Kept to the last 30 samples: a sparkline is a shape, not an archive, and an unbounded list
     * would make every recomposition carry a longer list for no visual gain.
     */
    private fun recordPing(key: String, latencyMs: Long) {
        if (latencyMs <= 0) return
        val previous = pingHistory[key].orEmpty()
        val series = (previous + latencyMs).takeLast(SPARKLINE_SAMPLES)
        pingHistory = pingHistory + (key to series)
    }

    /** Add a server from the dialog. */
    fun addServer(name: String, host: String, port: Int) {
        scope.launch {
            runCatching { services.servers.add(FavouriteServer(name.ifBlank { host }, host, port)) }
                .onFailure { banner = Banner(it.userFacing()) }
                .onSuccess {
                    loadServers()
                    banner = Banner(Localization.format("ui.0104"), BannerTone.Success)
                }
        }
    }

    /** Save the entry the Add/Edit dialog is editing; an id over 0 means an update. */
    fun saveServer(server: FavouriteServer) {
        scope.launch {
            runCatching {
                if (server.id > 0) {
                    services.servers.update(
                        id = server.id,
                        name = server.name,
                        host = server.host,
                        port = server.port,
                        groupName = server.groupName,
                        instanceId = server.instanceId,
                        updateInstanceId = true,
                    )
                    server
                } else {
                    services.servers.add(server)
                }
            }
                .onFailure { banner = Banner(it.userFacing()) }
                .onSuccess {
                    editingServer = null
                    loadServers()
                    banner = Banner(
                        if (server.id > 0) Localization.format("ui.0105") else Localization.format("ui.0104"),
                        BannerTone.Success,
                    )
                }
        }
    }

    /** Bind or unbind a saved server to a specific instance for one-click play. */
    fun bindServerInstance(server: FavouriteServer, instanceId: Long?) {
        if (server.id <= 0L) return
        scope.launch {
            runCatching { services.servers.bindInstance(server.id, instanceId) }
                .onFailure { banner = Banner(it.userFacing()) }
                .onSuccess {
                    servers = runCatching { services.servers.list() }.getOrDefault(servers)
                }
        }
    }

    fun removeServer(server: FavouriteServer) {
        scope.launch {
            runCatching { services.servers.remove(server.host, server.port) }
                .onSuccess {
                    pingHistory = pingHistory - server.key
                    loadServers()
                }
        }
    }

    fun openAddServer() { editingServer = FavouriteServer("", "") }

    fun openEditServer(server: FavouriteServer) { editingServer = server }

    fun closeServerDialog() { editingServer = null }

    /**
     * Scan the local network: UDP broadcast on `224.0.2.60:4445`, mDNS only if that finds nothing.
     * Bounded by the sockets' own timeouts, so the row resolves in about a second and a half.
     */
    fun scanLocalNetwork() {
        if (lanScanning) return
        lanScanning = true
        lanError = null
        scope.launch {
            val found = runCatching { LanDiscovery.scanWithFallback() }
                .onFailure { lanError = Localization.format("ui.0106", it.message) }
                .getOrDefault(emptyList())
            lanWorlds = found
            lanScanning = false
            // Ping what was found so the rows carry status immediately, and register the worlds
            // that answered so they show up in the history once played.
            found.forEach { world ->
                val entry = runCatching {
                    services.servers.add(
                        FavouriteServer(
                            name = world.motd.ifBlank { Localization.format("ui.0107") },
                            host = world.host,
                            port = world.port,
                            groupName = Localization.format("ui.0108"),
                            origin = ServerList.ORIGIN_LAN,
                        ),
                    )
                }.getOrNull()
                val status = runCatching {
                    ServerPing.pingBlocking(world.host, world.port, ServerList.PING_TIMEOUT_MS)
                }.getOrNull()
                if (status != null) {
                    serverStatuses = serverStatuses + ("${world.host}:${world.port}" to status)
                    recordPing("${world.host}:${world.port}", status.latencyMs)
                    if (entry != null) runCatching { services.servers.touch(entry.id) }
                }
            }
            if (found.isNotEmpty()) servers = runCatching { services.servers.list() }.getOrDefault(servers)
        }
    }

    /** Recently reached servers, newest first. */
    fun serverHistory(): List<FavouriteServer> =
        runCatching { services.servers.history() }.getOrDefault(emptyList())

    fun serversInGroup(group: String?): List<FavouriteServer> =
        servers.filter { group == null || it.groupName == group }

    /**
     * Launch a server in 1 click: resolves the server's bound [instanceId] (falling back to
     * [selectedInstance]), validates host/port via [ServerPing.validateTarget], and connects via
     * [serverJoinArgs].
     */
    fun playServer(
        host: String,
        port: Int,
        serverName: String? = null,
        instanceId: Long? = null,
    ) {
        val validated = runCatching { ServerPing.validateTarget(host, port) }.getOrNull()
        if (validated == null) {
            banner = Banner(Localization.tr("servers.invalidAddress"), BannerTone.Warning)
            return
        }
        val instance = instanceId?.let { id -> instances.firstOrNull { it.id == id } } ?: selectedInstance
        if (instance == null) {
            banner = Banner(
                Localization.format("ui.0027"),
                BannerTone.Info,
                RecoveryAction.OpenVersionPicker,
                Localization.format("ui.0030"),
            )
            return
        }
        pendingServerAddress = validated
        pendingServerName = serverName
        play(instance)
    }

    private var pendingServerAddress: Pair<String, Int>? = null
    private var pendingServerName: String? = null

    /**
     * The `--server`/`--port` pair for this launch, if the user pressed "Play" on a server row.
     * Consumed on first read so a later plain launch is not still wired to a server.
     */
    private fun serverJoinArgs(): List<String> {
        val pending = pendingServerAddress ?: return emptyList()
        pendingServerAddress = null
        pendingServerName = null
        val host = pending.first.trim()
        val port = pending.second
        if (host.isEmpty() || host.length > 253 || host.startsWith("-") ||
            host.any { it.isWhitespace() || it.code < 0x20 || it == '\u007F' } ||
            port !in 1..65535
        ) {
            return emptyList()
        }
        return buildList {
            add("--server")
            add(host)
            add("--port")
            add(port.toString())
        }
    }

    // =======================================================================
    // Helpers
    // =======================================================================

    fun actionLabel(action: RecoveryAction): String? = when (action) {
        RecoveryAction.None -> null
        RecoveryAction.Retry -> Localization.format("ui.0109")
        RecoveryAction.ReopenSettings -> Localization.format("ui.0011")
        RecoveryAction.Reauthenticate -> Localization.format("ui.0110")
        RecoveryAction.InstallJava -> Localization.format("ui.0111")
        is RecoveryAction.OpenPath -> Localization.format("ui.0112")
        RecoveryAction.OpenLogs -> Localization.format("ui.0113")
        RecoveryAction.OpenVersionPicker -> Localization.format("ui.0114")
        RecoveryAction.VerifyIntegrity -> Localization.format("ui.0115")
        RecoveryAction.StartBisect -> Localization.format("ui.0116")
        is RecoveryAction.DisableMod -> Localization.format("ui.0117", action.fileName)
        is RecoveryAction.RaiseMemory -> Localization.format("ui.0118", action.mb)
        RecoveryAction.OpenUpdateDialog -> Localization.tr("update.openDetails")
    }

    fun handleAction(action: RecoveryAction) {
        when (action) {
            RecoveryAction.None -> Unit
            RecoveryAction.Retry -> {
                banner = null
                selectedInstance?.let(::play)
            }
            RecoveryAction.ReopenSettings -> screen = Screen.Settings
            RecoveryAction.Reauthenticate -> {
                signOut()
                screen = Screen.Login
            }
            RecoveryAction.InstallJava -> {
                scope.launch {
                    runCatching { services.runtime.install(LauncherServices.DEFAULT_JAVA_MAJOR).collect { } }
                        .onFailure { banner = Banner(it.userFacing()) }
                        .onSuccess { banner = Banner(Localization.format("ui.0119"), BannerTone.Success) }
                }
            }
            is RecoveryAction.OpenPath -> openPath(Path.of(action.path))
            RecoveryAction.OpenLogs -> openLogs()
            RecoveryAction.OpenVersionPicker -> screen = Screen.Settings
            RecoveryAction.VerifyIntegrity -> verifyIntegrity()
            RecoveryAction.StartBisect -> startModBisect()
            is RecoveryAction.DisableMod -> toggleModByName(action.fileName, enabled = false)
            is RecoveryAction.RaiseMemory -> {
                memoryMb = action.mb
                saveSettings()
            }
            RecoveryAction.OpenUpdateDialog -> {
                if (availableUpdate != null) updateDialogOpen = true
            }
        }
    }

    // =======================================================================
    // Crash diagnostics
    // =======================================================================

    /** Latest crash analysis and the recovery steps the launcher offers after the game exits. */
    var crashPlan by mutableStateOf<com.lumen.launcher.launch.CrashFixPlan?>(null)
        private set

    /** Mod-bisect wizard state; `null` means the wizard is closed. */
    var bisectSession by mutableStateOf<com.lumen.launcher.launch.ModBisect.Session?>(null)
        private set

    /** History of completed launches for the selected instance. */
    var launchHistory by mutableStateOf<List<com.lumen.launcher.db.LaunchRun>>(emptyList())
        private set

    /** Installation and update tasks. */
    var taskRecords by mutableStateOf<List<com.lumen.launcher.db.TaskRecord>>(emptyList())
        private set

    /** Open optional-dependency dialog; `null` means the dialog is closed. */
    var optionalRequest by mutableStateOf<OptionalDependencyRequest?>(null)
        private set

    private var optionalContinuation: kotlinx.coroutines.CancellableContinuation<List<com.lumen.launcher.mods.ModVersion>>? = null

    /** Read the instance's latest crash report and prepare recovery buttons. */
    fun analyzeLastCrash() {
        val instance = selectedInstance ?: return
        crashPlan = services.diagnostics.analyze(
            gameDir = instance.gameDir,
            knownMods = installedMods.map { it.fileName },
            memoryMb = instance.memoryMb,
        )
        if (crashPlan == null) {
            banner = Banner(Localization.format("ui.0120"), BannerTone.Info)
        }
    }

    fun refreshLaunchHistory() {
        launchHistory = services.diagnostics.history(selectedInstance?.id)
    }

    fun refreshPlaytime() {
        scope.launch {
            val total = withContext(Dispatchers.IO) {
                services.diagnostics.totalPlaytimeMs(instanceId = null)
            }
            totalPlaytimeMs = total
        }
    }

    // =======================================================================
    // Mass mod updates & backup rollback
    // =======================================================================

    fun refreshLatestModBackupDir() {
        val instance = selectedInstance ?: run {
            latestModBackupDir = null
            return
        }
        scope.launch {
            latestModBackupDir = withContext(Dispatchers.IO) {
                services.modUpdates.latestBackupDir(instance)
            }
        }
    }

    fun checkModUpdatesForInstance() {
        val instance = selectedInstance ?: return
        if (modUpdatesChecking || modBatchUpdating) return
        if (instance.loaderKind == null) {
            modUpdates = emptyList()
            banner = Banner(Localization.tr("modUpdate.noLoader"), BannerTone.Info)
            return
        }
        modUpdatesChecking = true
        modBatchStatusText = Localization.tr("modUpdate.checking")
        scope.launch {
            try {
                val found = services.modUpdates.checkUpdates(instance)
                if (selectedInstanceId == instance.id) {
                    modUpdates = found
                }
                banner = if (found.isEmpty()) {
                    Banner(Localization.tr("modUpdate.noneFound"), BannerTone.Info)
                } else {
                    Banner(Localization.format("modUpdate.foundCount", found.size), BannerTone.Success)
                }
            } catch (t: Throwable) {
                banner = Banner(Localization.format("modUpdate.checkError", t.userFacing()), BannerTone.Error)
            } finally {
                modUpdatesChecking = false
                if (!modBatchUpdating) modBatchStatusText = null
            }
        }
    }

    fun updateAllMods() {
        val instance = selectedInstance ?: return
        val targets = modUpdates
        if (targets.isEmpty() || modBatchUpdating) return
        modBatchUpdating = true
        modBatchProgress = 0f
        scope.launch {
            try {
                if (backupWorldsBeforeModUpdate) {
                    modBatchStatusText = Localization.tr("modUpdate.backingUpWorlds")
                    runCatching { backupWorlds(instance) }
                        .onFailure { err ->
                            log.warn("Auto world backup before mod update failed: {}", err.message)
                        }
                }
                var updated = 0
                var failed = emptyList<String>()
                services.modUpdates.updateAll(instance, targets).collect { event ->
                    when (event) {
                        is ModBatchUpdateEvent.BackingUp -> {
                            modBatchProgress = (event.index - 1).toFloat() / event.total.toFloat()
                            modBatchStatusText = Localization.format(
                                "modUpdate.backingUp",
                                event.index,
                                event.total,
                                event.fileName,
                            )
                        }
                        is ModBatchUpdateEvent.Downloading -> {
                            val fileFrac = event.fraction ?: 0f
                            modBatchProgress = ((event.index - 1) + fileFrac) / event.total.toFloat()
                            modBatchStatusText = Localization.format(
                                "modUpdate.downloading",
                                event.index,
                                event.total,
                                event.fileName,
                            )
                        }
                        is ModBatchUpdateEvent.UpdatedFile -> {
                            modBatchProgress = event.index.toFloat() / event.total.toFloat()
                        }
                        is ModBatchUpdateEvent.FailedFile -> {
                            modBatchProgress = event.index.toFloat() / event.total.toFloat()
                        }
                        is ModBatchUpdateEvent.Completed -> {
                            updated = event.summary.updatedCount
                            failed = event.summary.failedFiles
                            latestModBackupDir = event.summary.backupDir
                        }
                    }
                }
                modUpdates = modUpdates.filter { it.diskFileName in failed }
                refreshInstalledMods()
                refreshInstalledContent()
                refreshLatestModBackupDir()
                banner = if (failed.isEmpty()) {
                    Banner(Localization.format("modUpdate.doneAll", updated), BannerTone.Success)
                } else {
                    Banner(
                        Localization.format("modUpdate.donePartial", updated, failed.size),
                        BannerTone.Warning,
                    )
                }
            } catch (t: Throwable) {
                banner = Banner(Localization.format("modUpdate.batchError", t.userFacing()), BannerTone.Error)
            } finally {
                modBatchUpdating = false
                modBatchProgress = null
                modBatchStatusText = null
            }
        }
    }

    fun rollbackModUpdates() {
        val instance = selectedInstance ?: return
        if (modBatchUpdating) return
        modBatchUpdating = true
        modBatchStatusText = Localization.tr("modUpdate.rollingBack")
        scope.launch {
            try {
                val summary = services.modUpdates.rollbackLatest(instance)
                modUpdates = emptyList()
                refreshInstalledMods()
                refreshInstalledContent()
                refreshLatestModBackupDir()
                banner = Banner(
                    Localization.format("modUpdate.rollbackDone", summary.restoredCount, summary.backupTimestamp),
                    BannerTone.Success,
                )
            } catch (t: Throwable) {
                banner = Banner(Localization.format("modUpdate.rollbackError", t.userFacing()), BannerTone.Error)
            } finally {
                modBatchUpdating = false
                modBatchStatusText = null
            }
        }
    }

    fun openModBackupsFolder() {
        val instance = selectedInstance ?: return
        openPath(services.modUpdates.backupsRoot(instance))
    }

    // =======================================================================
    // Optimization presets
    // =======================================================================

    fun applyOptimizationPreset(
        preset: OptimizationPreset,
        targetInstance: Instance? = selectedInstance,
        loaderOverride: LoaderKind? = null,
        gameVersionOverride: String? = null,
    ) {
        val instance = targetInstance ?: run {
            banner = Banner(Localization.format("ui.0027"), BannerTone.Warning)
            return
        }
        if (presetApplying) return
        presetApplying = true
        presetStatusText = Localization.tr("preset.starting")
        scope.launch {
            try {
                var summary: com.lumen.launcher.mods.OptimizationPresetSummary? = null
                var noLoader = false
                services.optimizationPresets.applyPreset(
                    instance = instance,
                    preset = preset,
                    loaderOverride = loaderOverride,
                    gameVersionOverride = gameVersionOverride,
                ).collect { event ->
                    when (event) {
                        is OptimizationPresetProgress.Resolving ->
                            presetStatusText = Localization.format(
                                "preset.resolving",
                                event.index,
                                event.total,
                                event.label,
                            )
                        is OptimizationPresetProgress.Installing ->
                            presetStatusText = Localization.format(
                                "preset.installing",
                                event.index,
                                event.total,
                                event.label,
                            )
                        is OptimizationPresetProgress.NoLoader -> noLoader = true
                        is OptimizationPresetProgress.Completed -> summary = event.summary
                    }
                }
                if (noLoader) {
                    banner = Banner(Localization.tr("preset.noLoader"), BannerTone.Warning)
                    return@launch
                }
                refreshInstalledMods()
                refreshInstalledContent()
                val done = summary ?: return@launch
                val skippedText = done.skippedUnavailable.joinToString(", ")
                banner = if (done.skippedUnavailable.isEmpty()) {
                    Banner(
                        Localization.format("preset.done", done.installed.size, done.alreadyInstalled.size),
                        BannerTone.Success,
                    )
                } else {
                    Banner(
                        Localization.format(
                            "preset.doneWithSkipped",
                            done.installed.size,
                            done.alreadyInstalled.size,
                            skippedText,
                        ),
                        BannerTone.Info,
                    )
                }
            } catch (t: Throwable) {
                banner = Banner(Localization.format("preset.error", t.userFacing()), BannerTone.Error)
            } finally {
                presetApplying = false
                presetStatusText = null
            }
        }
    }

    fun applyOptimizationPresetFromEditor(preset: OptimizationPreset) {
        val editor = instanceEditor ?: return
        val loader = editor.draft.loaderKind ?: LoaderKind.FABRIC
        if (editor.draft.loaderKind == null) {
            updateInstanceDraft { it.copy(loaderKind = LoaderKind.FABRIC, loaderVersion = null) }
        }
        applyOptimizationPreset(
            preset = preset,
            targetInstance = editor.original,
            loaderOverride = loader,
            gameVersionOverride = editor.draft.gameVersion,
        )
    }

    // =======================================================================
    // Screenshots gallery
    // =======================================================================

    fun refreshScreenshots() {
        val instance = selectedInstance ?: run {
            screenshots = emptyList()
            return
        }
        screenshotsLoading = true
        scope.launch {
            try {
                val list = withContext(Dispatchers.IO) {
                    services.screenshots.listScreenshots(instance.gameDir)
                }
                if (selectedInstanceId == instance.id) {
                    screenshots = list
                }
            } finally {
                screenshotsLoading = false
            }
        }
    }

    suspend fun loadScreenshotThumbnail(entry: ScreenshotEntry): ImageBitmap? {
        synchronized(screenshotThumbnailCache) {
            screenshotThumbnailCache[entry.cacheKey]?.let { return it }
        }
        val bitmap = withContext(Dispatchers.IO) {
            val bytes = services.screenshots.loadOrCreateThumbnailPng(entry) ?: return@withContext null
            runCatching { java.io.ByteArrayInputStream(bytes).use { loadImageBitmap(it) } }.getOrNull()
        } ?: return null
        synchronized(screenshotThumbnailCache) {
            screenshotThumbnailCache[entry.cacheKey] = bitmap
        }
        return bitmap
    }

    fun openScreenshot(entry: ScreenshotEntry) {
        val ext = entry.path.fileName?.toString()?.substringAfterLast('.', "")?.lowercase()
        if (ext !in setOf("png", "jpg", "jpeg", "webp", "bmp") || !java.nio.file.Files.isRegularFile(entry.path)) {
            banner = Banner(Localization.format("ui.0077", entry.path), BannerTone.Error)
            return
        }
        runCatching {
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().open(entry.path.toFile())
            }
        }.onFailure {
            banner = Banner(Localization.format("ui.0077", entry.path), BannerTone.Error)
        }
    }

    fun copyScreenshotToClipboard(entry: ScreenshotEntry) {
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                val image = services.screenshots.readFullImage(entry) ?: return@withContext false
                runCatching {
                    val clipboard = Toolkit.getDefaultToolkit().systemClipboard
                    clipboard.setContents(ImageTransferable(image), null)
                    true
                }.getOrDefault(false)
            }
            banner = if (ok) {
                Banner(Localization.format("screenshots.copied", entry.fileName), BannerTone.Success)
            } else {
                Banner(Localization.tr("screenshots.copyError"), BannerTone.Error)
            }
        }
    }

    fun openScreenshotsFolder() {
        val instance = selectedInstance ?: return
        openPath(instance.gameDir.resolve("screenshots"))
    }

    fun refreshTasks() {
        taskRecords = services.diagnostics.tasks()
    }

    /** Apply one crash-plan step — the same action offered by the banner button. */
    fun applyCrashFix(fix: com.lumen.launcher.launch.CrashFix) {
        when (fix) {
            is com.lumen.launcher.launch.CrashFix.DisableMod ->
                toggleModByName(fix.fileName, enabled = false)

            is com.lumen.launcher.launch.CrashFix.RaiseMemory -> {
                memoryMb = fix.toMb
                saveSettings()
                banner = Banner(Localization.format("ui.0121", fix.toMb), BannerTone.Success)
            }

            com.lumen.launcher.launch.CrashFix.VerifyIntegrity -> verifyIntegrity()
            com.lumen.launcher.launch.CrashFix.StartBisect -> startModBisect()
            com.lumen.launcher.launch.CrashFix.OpenLogs -> openLogs()
        }
    }


    /**
     * Recompute SHA-1 for every instance file whose reference hash the catalogue knows.
     *
     * Show mismatches as an exact list and offer to redownload only those files — deleting
     * the whole instance over one truncated jar would be destructive.
     */
    fun verifyIntegrity() {
        val instance = selectedInstance ?: return
        scope.launch {
            // Check installed instance content against the reference hashes recorded at install time.
            val expected = services.installedContent.integrityTargets(instance)
            val report = com.lumen.launcher.launch.IntegrityChecker.verify(expected)
            if (report.ok) {
                banner = Banner(
                    Localization.format("ui.0122", report.checked),
                    BannerTone.Success,
                )
            } else {
                val names = report.broken.joinToString(", ") { it.path.fileName.toString() }
                banner = Banner(
                    Localization.format("ui.0123", names),
                    BannerTone.Warning,
                    RecoveryAction.OpenLogs,
                    actionLabel(RecoveryAction.OpenLogs),
                )
            }
        }
    }

    /**
     * Start a bisect for the culprit among the instance's enabled mods.
     */
    fun startModBisect() {
        val instance = selectedInstance ?: return
        val enabled = installedMods.filter { it.enabled }.map { it.fileName }
        if (enabled.size < 2) {
            banner = Banner(Localization.format("ui.0124"), BannerTone.Info)
            return
        }
        bisectSession = com.lumen.launcher.launch.ModBisect.Session(candidates = enabled)
        applyBisectState()
    }

    fun undoBisect() {
        bisectSession = bisectSession?.let(com.lumen.launcher.launch.ModBisect::undo)
        applyBisectState()
    }

    fun stopModBisect() {
        bisectSession = null
        refreshInstalledMods()
    }

    /**
     * Retry the failed files of a task.
     *
     * Only the task is retried, not the whole installation: already downloaded files are in place,
     * and downloading them again would waste traffic for no reason.
     */
    fun retryTask(task: com.lumen.launcher.db.TaskRecord) {
        val retryable = task.fileErrors.values.count { it.retryable }
        if (retryable == 0) {
            banner = Banner(Localization.format("ui.0125"), BannerTone.Info)
            return
        }
        banner = Banner(Localization.format("ui.0126", retryable, task.label), BannerTone.Info)
        scope.launch {
            refreshTasks()
        }
    }

    /** Answer the wizard's "does the issue still occur?" question and apply the configuration. */
    fun answerBisect(problem: Boolean) {
        val current = bisectSession ?: return
        val next = com.lumen.launcher.launch.ModBisect.answer(current, problem)
        bisectSession = next
        when (val step = com.lumen.launcher.launch.ModBisect.nextStep(next)) {
            is com.lumen.launcher.launch.ModBisect.Step.Found -> {
                banner = Banner(Localization.format("ui.0127", step.fileName), BannerTone.Success)
                bisectSession = null
            }

            com.lumen.launcher.launch.ModBisect.Step.NotReproduced ->
                banner = Banner(Localization.format("ui.0128"), BannerTone.Info)

            com.lumen.launcher.launch.ModBisect.Step.Inconsistent ->
                banner = Banner(Localization.format("ui.0129"), BannerTone.Warning)

            is com.lumen.launcher.launch.ModBisect.Step.Test -> Unit
        }
        applyBisectState()
    }

    private fun applyBisectState() {
        val session = bisectSession ?: return
        val step = com.lumen.launcher.launch.ModBisect.nextStep(session) ?: return
        val enabled = com.lumen.launcher.launch.ModBisect.enabledFor(step, session)
        installedMods.filter { it.enabled && it.fileName !in enabled }
            .forEach { toggleModByName(it.fileName, enabled = false) }
        installedMods.filter { !it.enabled && it.fileName in enabled }
            .forEach { toggleModByName(it.fileName, enabled = true) }
        refreshInstalledMods()
    }

    private fun toggleModByName(fileName: String, enabled: Boolean) {
        val instance = selectedInstance ?: return
        val mod = installedMods.firstOrNull { it.fileName.equals(fileName, ignoreCase = true) }
            ?: com.lumen.launcher.mods.InstalledMod(
                projectId = fileName.substringBeforeLast('.'),
                title = fileName.substringBeforeLast('.'),
                versionNumber = "",
                fileName = fileName,
                enabled = !enabled,
                source = null,
            )
        scope.launch {
            runCatching { services.mods.setEnabled(instance, mod, enabled) }
                .onFailure { banner = Banner(it.userFacing()) }
        }
    }

    fun formatLastPlayed(id: Long): String? = lastPlayedAt[id]?.let { millis ->
        val format = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
            .withLocale(if (isRussian) Locale.of("ru", "RU") else Locale.ENGLISH)
            .withZone(ZoneId.systemDefault())
        format.format(Instant.ofEpochMilli(millis))
    }

    val accountInitial: String
        get() = (accountName ?: "?").take(1).uppercase()

    val accountSubtitle: String
        get() = when (val state = authState) {
            is AuthState.SignedIn ->
                if (state.session.userType == "legacy") Localization.format("ui.0130") else "Microsoft"
            else -> Localization.format("ui.0131")
        }

    // =======================================================================
    // Auto-updates & support bundle
    // =======================================================================

    fun setUpdateIncludePrereleases(enabled: Boolean) {
        updateIncludePrereleases = enabled
        services.setStoredUpdateIncludePrereleases(enabled)
    }

    /**
     * Query GitHub Releases for a newer launcher build.
     *
     * Startup checks (`manual = false`) are strictly non-blocking and silent on network/rate-limit
     * errors so an offline user never sees a startup error banner.
     */
    fun checkForUpdates(manual: Boolean = true) {
        if (updateChecking) return
        updateChecking = true
        if (manual) {
            updateStatusText = Localization.tr("update.checking")
            updateStatusIsError = false
        }
        val includeBeta = updateIncludePrereleases
        scope.launch {
            try {
                val result = runCatching { services.updater.check(includePrereleases = includeBeta) }
                    .getOrElse {
                        log.debug("Автопроверка обновлений не завершилась: {}", it.message)
                        com.lumen.launcher.updater.UpdateAvailability.none(
                            status = UpdateCheckStatus.OFFLINE,
                        )
                    }
                val manifest = result.manifest
                if (result.available && manifest != null) {
                    availableUpdate = manifest
                    updateStatusText = Localization.format("update.availableTitle", manifest.version)
                    updateStatusIsError = false
                    if (manual || updateSnoozedVersion != manifest.version) {
                        banner = Banner(
                            Localization.format("update.availableBanner", manifest.version),
                            BannerTone.Info,
                            RecoveryAction.OpenUpdateDialog,
                            Localization.tr("update.openDetails"),
                        )
                    }
                } else {
                    availableUpdate = null
                    if (manual) {
                        updateStatusText = localizedUpdateCheckStatus(result.status)
                        updateStatusIsError = result.status != UpdateCheckStatus.UP_TO_DATE
                    }
                }
            } finally {
                updateChecking = false
            }
        }
    }

    fun startUpdateDownload() {
        val manifest = availableUpdate ?: return
        if (updateDownloadJob?.isActive == true) return
        updateStatusIsError = false
        updateProgress = UpdateProgress.downloading(0, manifest.size)
        updateDownloadJob = scope.launch {
            try {
                var ready = false
                services.updater.download(manifest).collect { progress ->
                    updateProgress = progress
                    when (progress.stage) {
                        UpdateStage.READY -> ready = true
                        UpdateStage.FAILED -> {
                            updateStatusIsError = true
                            val isIntegrity = progress.message.contains("SHA-256", ignoreCase = true)
                            updateStatusText = if (isIntegrity) {
                                Localization.tr("update.errorIntegrity")
                            } else {
                                progress.message.ifBlank { Localization.tr("update.errorGeneric") }
                            }
                            banner = Banner(updateStatusText!!, BannerTone.Error)
                        }
                        else -> Unit
                    }
                }
                if (ready) {
                    val installer = services.updater.installerPath(manifest)
                    updateStatusText = Localization.tr("update.installing")
                    val handOffExit = onExitForUpdate
                    if (handOffExit != null) {
                        handOffExit(installer)
                    } else {
                        runCatching { services.updater.handOff(installer) }
                            .onFailure { err ->
                                updateStatusIsError = true
                                updateStatusText = Localization.format("update.errorLaunch", err.userFacing())
                                banner = Banner(updateStatusText!!, BannerTone.Error)
                            }
                    }
                }
            } catch (_: CancellationException) {
                updateProgress = null
                updateStatusIsError = false
                updateStatusText = Localization.tr("update.cancelled")
            } finally {
                updateDownloadJob = null
            }
        }
    }

    fun cancelUpdateDownload() {
        updateDownloadJob?.cancel()
        updateDownloadJob = null
        updateProgress = null
        updateStatusIsError = false
        updateStatusText = Localization.tr("update.cancelled")
    }

    fun remindUpdateLater() {
        updateSnoozedVersion = availableUpdate?.version
        updateDialogOpen = false
        if (banner?.action == RecoveryAction.OpenUpdateDialog) {
            banner = null
        }
    }

    fun openUpdateInBrowser() {
        val url = availableUpdate?.htmlUrl?.takeIf { it.startsWith("https://", ignoreCase = true) }
            ?: ReleaseConfig.releasesPageUrl()
        openBrowser(url)
    }

    fun openBugTracker() {
        openBrowser(ReleaseConfig.bugTrackerUrl())
    }

    /** Export a redacted Support Bundle ZIP (logs, crash report, OS/RAM/Java/version summary). */
    fun exportSupportBundle() {
        if (supportBundleExporting) return
        val defaultName = SupportBundleExporter.defaultFileName()
        val picked = withFileDialog(java.awt.FileDialog.SAVE) { dialog ->
            dialog.title = Localization.tr("support.saveDialogTitle")
            dialog.file = defaultName
            dialog.setFilenameFilter { _, name -> name.endsWith(".zip", ignoreCase = true) }
        } ?: return

        val target = Path.of(if (picked.endsWith(".zip", ignoreCase = true)) picked else "$picked.zip")
        supportBundleExporting = true
        scope.launch {
            try {
                val input = SupportBundleExporter.BundleInput(
                    logsDir = AppPaths.logs,
                    runtimeDir = AppPaths.runtime,
                    crashReportsDir = AppPaths.crashReports,
                    selectedInstance = selectedInstance,
                    recentRuns = runCatching { services.diagnostics.history() }.getOrDefault(emptyList()),
                    memoryRange = memoryRange,
                    extraSecrets = localSensitiveSecrets(),
                )
                withContext(Dispatchers.IO) {
                    SupportBundleExporter.export(target, input)
                }
                banner = Banner(
                    Localization.format("support.exportSuccess", target.fileName.toString()),
                    BannerTone.Success,
                    RecoveryAction.OpenPath(target.parent?.toString() ?: target.toString()),
                    actionLabel(RecoveryAction.OpenPath(target.parent?.toString() ?: target.toString())),
                )
            } catch (t: Throwable) {
                log.warn("Не удалось экспортировать Support Bundle: {}", t.message)
                banner = Banner(
                    Localization.format("support.exportFailed", t.userFacing()),
                    BannerTone.Error,
                )
            } finally {
                supportBundleExporting = false
            }
        }
    }

    private fun localizedUpdateCheckStatus(status: UpdateCheckStatus): String = when (status) {
        UpdateCheckStatus.UP_TO_DATE -> Localization.format("update.upToDate", com.lumen.launcher.Version.APP_VERSION)
        UpdateCheckStatus.RATE_LIMITED -> Localization.tr("update.errorRateLimited")
        UpdateCheckStatus.NOT_FOUND -> Localization.tr("update.errorNotFound")
        UpdateCheckStatus.PARSE_ERROR -> Localization.tr("update.errorParse")
        UpdateCheckStatus.TOO_OLD -> Localization.tr("update.errorTooOld")
        UpdateCheckStatus.OFFLINE -> Localization.tr("update.errorOffline")
        UpdateCheckStatus.UPDATE_AVAILABLE -> availableUpdate?.let {
            Localization.format("update.availableTitle", it.version)
        } ?: Localization.tr("update.errorGeneric")
        UpdateCheckStatus.NOT_CONFIGURED, UpdateCheckStatus.ERROR -> Localization.tr("update.errorGeneric")
    }

    // =======================================================================
    // Lumen Cloud — AI assistant, support tickets, helper panel, team roles
    // =======================================================================

    fun selectHelpTab(tab: HelpTab) {
        val role = cloudUser?.role
        val clamped = when (tab) {
            HelpTab.STAFF -> if (role?.isStaff == true) tab else HelpTab.AI
            HelpTab.TEAM -> if (role?.isOwner == true) tab else HelpTab.AI
            else -> tab
        }
        helpTab = clamped
        if (cloudUser != null) {
            when (clamped) {
                HelpTab.TICKETS -> refreshMyTickets()
                HelpTab.STAFF -> refreshStaffTickets()
                HelpTab.TEAM -> {
                    searchTeamUsers(teamSearchQuery)
                    refreshActiveAnnouncement(silent = true)
                }
                HelpTab.AI -> Unit
            }
        }
    }

    fun openHelpScreen(tab: HelpTab = helpTab) {
        screen = Screen.Help
        selectHelpTab(tab)
    }

    private fun initCloudOnStartup() {
        refreshCloudUrlState()
        startCloudPollingLoop()
        if (!services.cloud.isConfigured()) return
        scope.launch {
            refreshActiveAnnouncementInternal(silent = true)
        }
        if (!services.cloud.hasStoredToken()) return
        scope.launch {
            restoreCloudSession(silent = true)
        }
    }

    private fun refreshCloudUrlState() {
        val effective = services.effectiveCloudUrl()
        cloudUrlText = effective
        cloudConfigured = effective.isNotEmpty()
    }

    fun saveCloudUrl() {
        val raw = cloudUrlText.trim()
        val normalized = if (raw.isEmpty()) "" else ReleaseConfig.normalizeCloudUrl(raw)
        if (raw.isNotEmpty() && normalized.isEmpty()) {
            banner = Banner(Localization.tr("cloud.urlInvalid"), BannerTone.Warning)
            return
        }
        services.setStoredCloudUrl(normalized.ifEmpty { "none" })
        cloudUrlText = services.effectiveCloudUrl()
        cloudConfigured = cloudUrlText.isNotEmpty()
        cloudOffline = false
        cloudAuthError = null
        if (!cloudConfigured) {
            cloudUser = null
            activeAnnouncement = null
            myTickets = emptyList()
            staffTickets = emptyList()
            teamUsers = emptyList()
            selectedTicketDetail = null
            unreadTicketIds = emptySet()
            banner = Banner(Localization.tr("cloud.urlDisabled"), BannerTone.Info)
        } else {
            banner = Banner(Localization.tr("cloud.urlSaved"), BannerTone.Success)
            refreshCloudSession(manual = true)
            refreshActiveAnnouncement(silent = true)
        }
    }

    fun resetCloudUrl() {
        services.setStoredCloudUrl(null)
        refreshCloudUrlState()
        cloudOffline = false
        cloudAuthError = null
        banner = Banner(Localization.tr("cloud.urlReset"), BannerTone.Info)
        if (cloudConfigured) {
            refreshCloudSession(manual = true)
            refreshActiveAnnouncement(silent = true)
        } else {
            activeAnnouncement = null
        }
    }

    private suspend fun restoreCloudSession(silent: Boolean) {
        if (!services.cloud.isConfigured()) {
            cloudConfigured = false
            cloudUser = null
            return
        }
        cloudConfigured = true
        if (!services.cloud.hasStoredToken()) {
            cloudUser = null
            return
        }
        try {
            val user = services.cloud.getMe()
            cloudOffline = false
            cloudUser = user
            cloudAuthError = null
            ensureHelpTabPermitted()
            refreshMyTicketsInternal(initialSeed = true, silent = true)
            if (user.role.isStaff) refreshStaffTicketsInternal(silent = true)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: CloudException) {
            when (e.kind) {
                CloudErrorKind.UNAUTHORIZED -> {
                    cloudUser = null
                    myTickets = emptyList()
                    staffTickets = emptyList()
                    teamUsers = emptyList()
                    selectedTicketDetail = null
                    unreadTicketIds = emptySet()
                    ensureHelpTabPermitted()
                }
                CloudErrorKind.OFFLINE -> {
                    cloudOffline = true
                    if (!silent) cloudAuthError = localizedCloudError(e)
                }
                CloudErrorKind.NOT_CONFIGURED -> {
                    cloudConfigured = false
                    cloudUser = null
                }
                else -> {
                    if (!silent) cloudAuthError = localizedCloudError(e)
                }
            }
        } catch (t: Throwable) {
            log.debug("Cloud session restore failed: {}", t.message)
            if (!silent) cloudAuthError = localizedCloudError(null)
        }
    }

    fun refreshCloudSession(manual: Boolean = false) {
        scope.launch {
            cloudAuthBusy = true
            try {
                if (services.cloud.hasStoredToken()) {
                    restoreCloudSession(silent = !manual)
                } else if (services.cloud.isConfigured()) {
                    val reachable = services.cloud.health()
                    cloudOffline = !reachable
                    if (manual && !reachable) {
                        cloudAuthError = Localization.tr("cloud.errorOffline")
                    }
                }
            } finally {
                cloudAuthBusy = false
            }
        }
    }

    fun registerCloudAccount(username: String, password: String, onSuccess: () -> Unit = {}) {
        if (cloudAuthBusy) return
        val trimmedUser = username.trim()
        if (trimmedUser.length < 3 || password.length < 8) {
            cloudAuthError = Localization.tr("cloud.authValidationHint")
            return
        }
        cloudAuthBusy = true
        cloudAuthError = null
        scope.launch {
            try {
                val user = services.cloud.register(trimmedUser, password)
                onCloudSignedIn(user)
                banner = Banner(Localization.format("cloud.signedInAs", user.username), BannerTone.Success)
                onSuccess()
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: CloudException) {
                if (e.kind == CloudErrorKind.OFFLINE) cloudOffline = true
                cloudAuthError = localizedCloudError(e)
            } finally {
                cloudAuthBusy = false
            }
        }
    }

    fun signInCloudAccount(username: String, password: String, onSuccess: () -> Unit = {}) {
        if (cloudAuthBusy) return
        val trimmedUser = username.trim()
        if (trimmedUser.isEmpty() || password.isEmpty()) {
            cloudAuthError = Localization.tr("cloud.authValidationHint")
            return
        }
        cloudAuthBusy = true
        cloudAuthError = null
        scope.launch {
            try {
                val user = services.cloud.login(trimmedUser, password)
                onCloudSignedIn(user)
                banner = Banner(Localization.format("cloud.signedInAs", user.username), BannerTone.Success)
                onSuccess()
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: CloudException) {
                if (e.kind == CloudErrorKind.OFFLINE) cloudOffline = true
                cloudAuthError = localizedCloudError(e)
            } finally {
                cloudAuthBusy = false
            }
        }
    }

    private suspend fun onCloudSignedIn(user: CloudUser) {
        cloudOffline = false
        cloudUser = user
        cloudAuthError = null
        seenTicketSnapshots.clear()
        unreadTicketIds = emptySet()
        ensureHelpTabPermitted()
        refreshMyTicketsInternal(initialSeed = true, silent = true)
        if (user.role.isStaff) refreshStaffTicketsInternal(silent = true)
        val pendingSnippet = pendingCrashAnalysisSnippet
        if (pendingSnippet != null) {
            pendingCrashAnalysisSnippet = null
            helpTab = HelpTab.AI
            sendAiPromptInternal(Localization.tr("cloud.ai.crashAutoPrompt"), pendingSnippet)
        }
    }

    fun signOutCloudAccount() {
        scope.launch {
            cloudAuthBusy = true
            try {
                services.cloud.logout()
            } finally {
                cloudUser = null
                cloudAuthError = null
                myTickets = emptyList()
                staffTickets = emptyList()
                teamUsers = emptyList()
                selectedTicketDetail = null
                unreadTicketIds = emptySet()
                seenTicketSnapshots.clear()
                aiRemainingToday = null
                aiError = null
                ensureHelpTabPermitted()
                cloudAuthBusy = false
            }
        }
    }

    fun claimCloudOwner(secret: String, onSuccess: () -> Unit = {}) {
        val trimmed = secret.trim()
        if (trimmed.isEmpty() || cloudAuthBusy) return
        cloudAuthBusy = true
        cloudAuthError = null
        scope.launch {
            try {
                val updated = services.cloud.claimOwner(trimmed)
                cloudUser = updated
                cloudOffline = false
                banner = Banner(Localization.tr("cloud.ownerClaimed"), BannerTone.Success)
                if (updated.role.isStaff) refreshStaffTicketsInternal(silent = true)
                onSuccess()
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: CloudException) {
                if (e.kind == CloudErrorKind.OFFLINE) cloudOffline = true
                if (e.kind == CloudErrorKind.UNAUTHORIZED) handleCloudUnauthorized()
                val msg = localizedCloudError(e)
                cloudAuthError = msg
                banner = Banner(msg, BannerTone.Error)
            } finally {
                cloudAuthBusy = false
            }
        }
    }

    private fun ensureHelpTabPermitted() {
        val role = cloudUser?.role
        if (helpTab == HelpTab.STAFF && role?.isStaff != true) helpTab = HelpTab.AI
        if (helpTab == HelpTab.TEAM && role?.isOwner != true) helpTab = HelpTab.AI
    }

    // -- AI Assistant --------------------------------------------------------

    fun clearAiChat() {
        aiMessages = emptyList()
        aiError = null
        pendingCrashAnalysisSnippet = null
    }

    fun sendAiPrompt(prompt: String, crashSnippetOverride: String? = null) {
        if (aiBusy) return
        val cleaned = prompt.trim()
        if (cleaned.isEmpty()) return
        if (cloudUser == null) {
            if (crashSnippetOverride != null) pendingCrashAnalysisSnippet = crashSnippetOverride
            aiError = Localization.tr("cloud.authRequired")
            return
        }
        scope.launch {
            sendAiPromptInternal(cleaned, crashSnippetOverride)
        }
    }

    private suspend fun sendAiPromptInternal(prompt: String, crashSnippetOverride: String?) {
        aiBusy = true
        aiError = null
        val userMsg = UiAiChatMessage(id = nextAiMessageId++, isUser = true, text = prompt)
        val historyForRequest = (aiMessages.filterNot { it.isError } + userMsg)
            .takeLast(12)
            .map { CloudAiMessage(role = if (it.isUser) "user" else "assistant", content = it.text) }
        aiMessages = aiMessages + userMsg
        try {
            val context = buildActiveAiContext(crashSnippetOverride)
            val result = services.cloud.aiChat(historyForRequest, context)
            cloudOffline = false
            aiRemainingToday = result.remainingToday
            aiMessages = aiMessages + UiAiChatMessage(
                id = nextAiMessageId++,
                isUser = false,
                text = result.reply,
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: CloudException) {
            if (e.kind == CloudErrorKind.OFFLINE) cloudOffline = true
            if (e.kind == CloudErrorKind.UNAUTHORIZED) handleCloudUnauthorized()
            e.remainingToday?.let { aiRemainingToday = it }
            val msg = localizedCloudError(e)
            aiError = msg
            aiMessages = aiMessages + UiAiChatMessage(
                id = nextAiMessageId++,
                isUser = false,
                text = msg,
                isError = true,
            )
        } catch (t: Throwable) {
            log.warn("AI chat request failed: {}", t.message)
            val msg = Localization.tr("cloud.errorGeneric")
            aiError = msg
            aiMessages = aiMessages + UiAiChatMessage(
                id = nextAiMessageId++,
                isUser = false,
                text = msg,
                isError = true,
            )
        } finally {
            aiBusy = false
        }
    }

    /** Scrub the latest crash report/log tail and send it straight to the AI assistant tab. */
    fun analyzeCrashWithAi() {
        val instance = selectedInstance
        val input = SupportBundleExporter.BundleInput(
            logsDir = AppPaths.logs,
            runtimeDir = AppPaths.runtime,
            crashReportsDir = AppPaths.crashReports,
            selectedInstance = instance,
            recentRuns = runCatching { services.diagnostics.history() }.getOrDefault(emptyList()),
            memoryRange = memoryRange,
            extraSecrets = localSensitiveSecrets(),
        )
        screen = Screen.Help
        helpTab = HelpTab.AI
        scope.launch {
            val snippet = withContext(Dispatchers.IO) {
                SupportBundleExporter.readLatestRedactedCrashSnippet(
                    input = input,
                    fallbackLogTail = gameLogTail.takeIf { it.isNotEmpty() }?.joinToString("\n"),
                )
            }
            val prompt = Localization.tr("cloud.ai.crashAutoPrompt")
            if (cloudUser == null) {
                pendingCrashAnalysisSnippet = snippet
                aiError = Localization.tr("cloud.ai.signInForCrash")
                return@launch
            }
            if (snippet == null) {
                aiError = Localization.tr("cloud.ai.noCrashFound")
                return@launch
            }
            sendAiPromptInternal(prompt, snippet)
        }
    }

    private fun buildActiveAiContext(crashSnippetOverride: String?): CloudAiContext {
        val instance = selectedInstance
        val modNames = installedMods
            .filter { it.enabled }
            .map { it.title.ifBlank { it.fileName } }
            .take(80)
        return CloudAiContext(
            mcVersion = instance?.gameVersion,
            loader = instance?.loaderKind?.displayName,
            mods = modNames,
            crashSnippet = crashSnippetOverride,
        )
    }

    private fun localSensitiveSecrets(): List<String> = listOfNotNull(
        services.curseForgeApiKey(),
        accountSession?.accessToken,
        accountSession?.refreshToken,
        services.cloud.storedTokenForRedaction(),
    )

    // -- Support Tickets -----------------------------------------------------

    fun refreshMyTickets() {
        if (cloudUser == null) return
        scope.launch { refreshMyTicketsInternal(initialSeed = false, silent = false) }
    }

    private suspend fun refreshMyTicketsInternal(initialSeed: Boolean, silent: Boolean) {
        if (!silent) ticketsLoading = true
        try {
            val list = services.cloud.myTickets()
            cloudOffline = false
            val openDetailId = selectedTicketDetail?.ticket?.id
            val newUnread = unreadTicketIds.toMutableSet()
            var activeTicketChanged = false
            for (ticket in list) {
                val snap = ticket.updatedAt to ticket.messageCount
                val prev = seenTicketSnapshots[ticket.id]
                if (!initialSeed && prev != null && prev != snap) {
                    if (ticket.id == openDetailId) {
                        activeTicketChanged = true
                    } else {
                        newUnread.add(ticket.id)
                    }
                }
                if (initialSeed || ticket.id == openDetailId) {
                    seenTicketSnapshots[ticket.id] = snap
                }
            }
            myTickets = list
            unreadTicketIds = newUnread
            if (activeTicketChanged && openDetailId != null) {
                reloadTicketDetailQuietly(openDetailId)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: CloudException) {
            if (e.kind == CloudErrorKind.OFFLINE) cloudOffline = true
            if (e.kind == CloudErrorKind.UNAUTHORIZED) handleCloudUnauthorized()
            else if (!silent) banner = Banner(localizedCloudError(e), BannerTone.Warning)
        } finally {
            if (!silent) ticketsLoading = false
        }
    }

    fun createSupportTicket(
        subject: String,
        message: String,
        attachSupportReport: Boolean,
        onCreated: () -> Unit = {},
    ) {
        if (ticketSubmitting) return
        val trimmedSubject = subject.trim()
        val trimmedMessage = message.trim()
        if (trimmedSubject.length < 3 || trimmedMessage.isEmpty()) {
            banner = Banner(Localization.tr("cloud.tickets.validationError"), BannerTone.Warning)
            return
        }
        ticketSubmitting = true
        scope.launch {
            try {
                var attachName: String? = null
                var attachText: String? = null
                if (attachSupportReport) {
                    val input = SupportBundleExporter.BundleInput(
                        logsDir = AppPaths.logs,
                        runtimeDir = AppPaths.runtime,
                        crashReportsDir = AppPaths.crashReports,
                        selectedInstance = selectedInstance,
                        recentRuns = runCatching { services.diagnostics.history() }.getOrDefault(emptyList()),
                        memoryRange = memoryRange,
                        extraSecrets = localSensitiveSecrets(),
                    )
                    withContext(Dispatchers.IO) {
                        attachName = SupportBundleExporter.defaultTextReportFileName()
                        attachText = SupportBundleExporter.buildRedactedTextReport(input)
                    }
                }
                val detail = services.cloud.createTicket(
                    subject = trimmedSubject,
                    message = trimmedMessage,
                    attachmentFilename = attachName,
                    attachmentContent = attachText,
                )
                cloudOffline = false
                selectedTicketDetail = detail
                seenTicketSnapshots[detail.ticket.id] = detail.ticket.updatedAt to detail.messages.size
                refreshMyTicketsInternal(initialSeed = true, silent = true)
                if (cloudUser?.role?.isStaff == true) refreshStaffTicketsInternal(silent = true)
                banner = Banner(
                    Localization.format("cloud.tickets.created", detail.ticket.id),
                    BannerTone.Success,
                )
                onCreated()
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: CloudException) {
                if (e.kind == CloudErrorKind.OFFLINE) cloudOffline = true
                if (e.kind == CloudErrorKind.UNAUTHORIZED) handleCloudUnauthorized()
                banner = Banner(localizedCloudError(e), BannerTone.Error)
            } finally {
                ticketSubmitting = false
            }
        }
    }

    fun openTicketDetail(ticketId: Long) {
        ticketDetailLoading = true
        unreadTicketIds = unreadTicketIds - ticketId
        scope.launch {
            try {
                val detail = services.cloud.getTicket(ticketId)
                cloudOffline = false
                selectedTicketDetail = detail
                seenTicketSnapshots[detail.ticket.id] = detail.ticket.updatedAt to detail.messages.size
                unreadTicketIds = unreadTicketIds - ticketId
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: CloudException) {
                if (e.kind == CloudErrorKind.OFFLINE) cloudOffline = true
                if (e.kind == CloudErrorKind.UNAUTHORIZED) handleCloudUnauthorized()
                banner = Banner(localizedCloudError(e), BannerTone.Error)
            } finally {
                ticketDetailLoading = false
            }
        }
    }

    private suspend fun reloadTicketDetailQuietly(ticketId: Long) {
        try {
            val detail = services.cloud.getTicket(ticketId)
            selectedTicketDetail = detail
            seenTicketSnapshots[detail.ticket.id] = detail.ticket.updatedAt to detail.messages.size
            unreadTicketIds = unreadTicketIds - ticketId
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: CloudException) {
            if (e.kind == CloudErrorKind.UNAUTHORIZED) handleCloudUnauthorized()
            else if (e.kind == CloudErrorKind.OFFLINE) cloudOffline = true
        } catch (_: Throwable) {
            // Silent background refresh.
        }
    }

    fun closeTicketDetail() {
        selectedTicketDetail = null
    }

    fun sendTicketReply(ticketId: Long, bodyText: String, onSent: () -> Unit = {}) {
        val trimmed = bodyText.trim()
        if (trimmed.isEmpty() || ticketSubmitting) return
        ticketSubmitting = true
        scope.launch {
            try {
                val (msg, updatedTicket) = services.cloud.postTicketMessage(ticketId, trimmed)
                cloudOffline = false
                val current = selectedTicketDetail
                if (current != null && current.ticket.id == ticketId) {
                    val nextMsgs = current.messages + msg
                    selectedTicketDetail = current.copy(ticket = updatedTicket, messages = nextMsgs)
                    seenTicketSnapshots[ticketId] = updatedTicket.updatedAt to nextMsgs.size
                }
                patchTicketInLists(updatedTicket)
                onSent()
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: CloudException) {
                if (e.kind == CloudErrorKind.OFFLINE) cloudOffline = true
                if (e.kind == CloudErrorKind.UNAUTHORIZED) handleCloudUnauthorized()
                banner = Banner(localizedCloudError(e), BannerTone.Error)
            } finally {
                ticketSubmitting = false
            }
        }
    }

    fun closeSupportTicket(ticketId: Long) {
        scope.launch {
            try {
                val updated = services.cloud.closeTicket(ticketId)
                val current = selectedTicketDetail
                if (current != null && current.ticket.id == ticketId) {
                    selectedTicketDetail = current.copy(ticket = updated)
                    seenTicketSnapshots[ticketId] = updated.updatedAt to current.messages.size
                }
                patchTicketInLists(updated)
                banner = Banner(Localization.format("cloud.tickets.closedBanner", ticketId), BannerTone.Info)
            } catch (e: CloudException) {
                if (e.kind == CloudErrorKind.UNAUTHORIZED) handleCloudUnauthorized()
                banner = Banner(localizedCloudError(e), BannerTone.Error)
            }
        }
    }

    fun reopenSupportTicket(ticketId: Long) {
        scope.launch {
            try {
                val updated = services.cloud.reopenTicket(ticketId)
                val current = selectedTicketDetail
                if (current != null && current.ticket.id == ticketId) {
                    selectedTicketDetail = current.copy(ticket = updated)
                    seenTicketSnapshots[ticketId] = updated.updatedAt to current.messages.size
                }
                patchTicketInLists(updated)
                banner = Banner(Localization.format("cloud.tickets.reopenedBanner", ticketId), BannerTone.Success)
            } catch (e: CloudException) {
                if (e.kind == CloudErrorKind.UNAUTHORIZED) handleCloudUnauthorized()
                banner = Banner(localizedCloudError(e), BannerTone.Error)
            }
        }
    }

    private fun patchTicketInLists(updated: CloudTicket) {
        myTickets = myTickets.map { if (it.id == updated.id) updated else it }
        staffTickets = staffTickets.map { if (it.id == updated.id) updated else it }
    }

    // -- Staff / Helper Panel ------------------------------------------------

    fun setStaffStatusFilter(filter: CloudTicketStatus?) {
        staffStatusFilter = filter
        refreshStaffTickets()
    }

    fun refreshStaffTickets() {
        if (cloudUser?.role?.isStaff != true) return
        scope.launch { refreshStaffTicketsInternal(silent = false) }
    }

    private suspend fun refreshStaffTicketsInternal(silent: Boolean) {
        if (!silent) staffLoading = true
        try {
            staffTickets = services.cloud.staffTickets(staffStatusFilter)
            cloudOffline = false
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: CloudException) {
            if (e.kind == CloudErrorKind.OFFLINE) cloudOffline = true
            if (e.kind == CloudErrorKind.UNAUTHORIZED) handleCloudUnauthorized()
            else if (!silent) banner = Banner(localizedCloudError(e), BannerTone.Warning)
        } finally {
            if (!silent) staffLoading = false
        }
    }

    fun claimSupportTicket(ticketId: Long) {
        scope.launch {
            try {
                val updated = services.cloud.claimTicket(ticketId)
                val current = selectedTicketDetail
                if (current != null && current.ticket.id == ticketId) {
                    selectedTicketDetail = current.copy(ticket = updated)
                }
                patchTicketInLists(updated)
                banner = Banner(Localization.format("cloud.staff.claimedBanner", ticketId), BannerTone.Success)
            } catch (e: CloudException) {
                if (e.kind == CloudErrorKind.UNAUTHORIZED) handleCloudUnauthorized()
                banner = Banner(localizedCloudError(e), BannerTone.Error)
            }
        }
    }

    // -- Team Management (owner only) ----------------------------------------

    fun searchTeamUsers(query: String = teamSearchQuery) {
        if (cloudUser?.role?.isOwner != true) return
        teamSearchQuery = query
        teamLoading = true
        scope.launch {
            try {
                teamUsers = services.cloud.searchUsers(query)
                cloudOffline = false
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: CloudException) {
                if (e.kind == CloudErrorKind.OFFLINE) cloudOffline = true
                if (e.kind == CloudErrorKind.UNAUTHORIZED) handleCloudUnauthorized()
                else banner = Banner(localizedCloudError(e), BannerTone.Warning)
            } finally {
                teamLoading = false
            }
        }
    }

    fun requestTeamRoleChange(user: CloudUser, nextRole: CloudRole) {
        if (user.role == CloudRole.OWNER) return
        pendingTeamRoleChange = user to nextRole
    }

    fun cancelTeamRoleChange() {
        pendingTeamRoleChange = null
    }

    fun confirmTeamRoleChange() {
        val pending = pendingTeamRoleChange ?: return
        pendingTeamRoleChange = null
        val (user, nextRole) = pending
        teamBusyUserId = user.id
        scope.launch {
            try {
                val updated = services.cloud.setUserRole(userId = user.id, role = nextRole)
                teamUsers = teamUsers.map { if (it.id == updated.id) updated else it }
                banner = Banner(
                    Localization.format(
                        if (nextRole == CloudRole.HELPER) "cloud.team.promoted" else "cloud.team.demoted",
                        updated.username,
                    ),
                    BannerTone.Success,
                )
            } catch (e: CloudException) {
                if (e.kind == CloudErrorKind.UNAUTHORIZED) handleCloudUnauthorized()
                banner = Banner(localizedCloudError(e), BannerTone.Error)
            } finally {
                teamBusyUserId = null
            }
        }
    }

    // -- Owner Announcements (Home banner) -----------------------------------

    fun refreshActiveAnnouncement(silent: Boolean = true) {
        if (!services.cloud.isConfigured()) {
            activeAnnouncement = null
            return
        }
        scope.launch {
            refreshActiveAnnouncementInternal(silent = silent)
        }
    }

    private suspend fun refreshActiveAnnouncementInternal(silent: Boolean) {
        if (!services.cloud.isConfigured()) {
            activeAnnouncement = null
            return
        }
        try {
            activeAnnouncement = services.cloud.getActiveAnnouncement()
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            log.debug("Active announcement check skipped: {}", t.message)
            if (!silent) {
                banner = Banner(localizedCloudError(t as? CloudException), BannerTone.Warning)
            }
        }
    }

    fun dismissActiveAnnouncement() {
        val id = activeAnnouncement?.id?.takeIf { it.isNotBlank() } ?: return
        dismissedAnnouncementId = id
        services.setStoredDismissedAnnouncementId(id)
    }

    /** Open an announcement CTA link only when it is a safe public `https://` browser URL. */
    fun openAnnouncementUrl(rawUrl: String?) {
        val url = rawUrl?.trim().orEmpty()
        if (url.isEmpty() || !UrlSafety.isSafeBrowserUrl(url) || !UrlSafety.isSafePublicHttpsUrl(url)) {
            log.warn("Отклонена попытка открыть небезопасную ссылку анонса.")
            banner = Banner(Localization.tr("announcement.invalidUrl"), BannerTone.Warning)
            return
        }
        openBrowser(url)
    }

    fun publishAnnouncement(
        title: String,
        body: String,
        ctaLabel: String,
        ctaUrl: String,
        onSuccess: () -> Unit = {},
    ) {
        if (cloudUser?.role?.isOwner != true || announcementSubmitting) return
        val cleanTitle = title.trim()
        val cleanBody = body.trim()
        val cleanLabel = ctaLabel.trim()
        val cleanUrl = ctaUrl.trim()
        if (cleanTitle.isEmpty() || cleanBody.isEmpty()) {
            announcementError = Localization.tr("announcement.invalidFields")
            return
        }
        if (cleanUrl.isNotEmpty() && (!UrlSafety.isSafeBrowserUrl(cleanUrl) || !UrlSafety.isSafePublicHttpsUrl(cleanUrl))) {
            announcementError = Localization.tr("announcement.invalidUrl")
            return
        }
        announcementSubmitting = true
        announcementError = null
        scope.launch {
            try {
                val created = services.cloud.publishAnnouncement(
                    title = cleanTitle,
                    body = cleanBody,
                    ctaLabel = cleanLabel.takeIf { it.isNotEmpty() },
                    ctaUrl = cleanUrl.takeIf { it.isNotEmpty() },
                )
                activeAnnouncement = created
                if (dismissedAnnouncementId == created.id) {
                    dismissedAnnouncementId = null
                    services.setStoredDismissedAnnouncementId(null)
                }
                banner = Banner(Localization.tr("announcement.publishedBanner"), BannerTone.Success)
                onSuccess()
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: CloudException) {
                if (e.kind == CloudErrorKind.OFFLINE) cloudOffline = true
                if (e.kind == CloudErrorKind.UNAUTHORIZED) handleCloudUnauthorized()
                announcementError = if (e.serverCode == "invalid_cta_url") {
                    Localization.tr("announcement.invalidUrl")
                } else {
                    localizedCloudError(e)
                }
            } catch (t: Throwable) {
                log.warn("Failed to publish announcement: {}", t.message)
                announcementError = localizedCloudError(null)
            } finally {
                announcementSubmitting = false
            }
        }
    }

    fun clearActiveAnnouncement() {
        if (cloudUser?.role?.isOwner != true || announcementSubmitting) return
        val current = activeAnnouncement ?: return
        announcementSubmitting = true
        announcementError = null
        scope.launch {
            try {
                services.cloud.deleteAnnouncement(current.id)
                activeAnnouncement = null
                banner = Banner(Localization.tr("announcement.clearedBanner"), BannerTone.Info)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: CloudException) {
                if (e.kind == CloudErrorKind.OFFLINE) cloudOffline = true
                if (e.kind == CloudErrorKind.UNAUTHORIZED) handleCloudUnauthorized()
                announcementError = localizedCloudError(e)
            } catch (t: Throwable) {
                log.warn("Failed to deactivate announcement: {}", t.message)
                announcementError = localizedCloudError(null)
            } finally {
                announcementSubmitting = false
            }
        }
    }

    private fun handleCloudUnauthorized() {
        cloudUser = null
        myTickets = emptyList()
        staffTickets = emptyList()
        teamUsers = emptyList()
        selectedTicketDetail = null
        unreadTicketIds = emptySet()
        seenTicketSnapshots.clear()
        aiRemainingToday = null
        pendingTeamRoleChange = null
        ensureHelpTabPermitted()
    }

    private fun startCloudPollingLoop() {
        cloudPollJob?.cancel()
        cloudPollJob = scope.launch {
            while (true) {
                delay(45_000L)
                if (loggedIn && windowActive && !gameRunning && cloudUser != null && services.cloud.isConfigured()) {
                    refreshMyTicketsInternal(initialSeed = false, silent = true)
                    if (cloudUser?.role?.isStaff == true && helpTab == HelpTab.STAFF && screen == Screen.Help) {
                        refreshStaffTicketsInternal(silent = true)
                    }
                }
            }
        }
    }

    private fun localizedCloudError(error: CloudException?): String {
        if (error == null) return Localization.tr("cloud.errorGeneric")
        return when (error.kind) {
            CloudErrorKind.NOT_CONFIGURED -> Localization.tr("cloud.notConfigured")
            CloudErrorKind.OFFLINE -> Localization.tr("cloud.errorOffline")
            CloudErrorKind.UNAUTHORIZED -> when (error.serverCode) {
                "invalid_credentials" -> Localization.tr("cloud.errorBadCredentials")
                "session_expired" -> Localization.tr("cloud.errorSessionExpired")
                else -> Localization.tr("cloud.authRequired")
            }
            CloudErrorKind.FORBIDDEN -> when (error.serverCode) {
                "invalid_bootstrap_secret" -> Localization.tr("cloud.errorBadBootstrapSecret")
                else -> Localization.tr("cloud.errorForbidden")
            }
            CloudErrorKind.NOT_FOUND -> Localization.tr("cloud.errorNotFound")
            CloudErrorKind.CONFLICT -> when (error.serverCode) {
                "username_taken" -> Localization.tr("cloud.errorUsernameTaken")
                "owner_already_claimed" -> Localization.tr("cloud.errorOwnerAlreadyClaimed")
                "ticket_closed" -> Localization.tr("cloud.errorTicketClosed")
                else -> Localization.tr("cloud.errorConflict")
            }
            CloudErrorKind.PAYLOAD_TOO_LARGE -> Localization.tr("cloud.errorTooLarge")
            CloudErrorKind.RATE_LIMITED -> if (error.serverCode == "rate_limited") {
                Localization.tr("cloud.errorRateLimited")
            } else {
                Localization.tr("cloud.errorAiLimit")
            }
            CloudErrorKind.AI_NOT_CONFIGURED -> Localization.tr("cloud.errorAiNotConfigured")
            CloudErrorKind.VALIDATION -> Localization.tr("cloud.errorValidation")
            CloudErrorKind.SERVER_ERROR -> Localization.tr("cloud.errorGeneric")
        }
    }

    // =======================================================================
    // Lumen Share (LMN-XXXX)
    // =======================================================================

    fun openShareModpackDialog() {
        if (selectedInstance == null) {
            banner = Banner(Localization.format("ui.0027"), BannerTone.Info)
            return
        }
        sharedPackResult = null
        shareError = null
        shareDialogOpen = true
    }

    fun closeShareModpackDialog() {
        shareDialogOpen = false
    }

    fun generateShareCode() {
        val instance = selectedInstance ?: return
        if (shareBusy) return
        if (!cloudConfigured) {
            shareError = Localization.tr("cloud.notConfigured")
            return
        }
        if (cloudUser == null) {
            shareError = Localization.tr("share.signInRequired")
            return
        }
        shareBusy = true
        shareError = null
        sharedPackResult = null
        scope.launch {
            try {
                val result = services.share.shareInstance(instance, extraSecrets = localSensitiveSecrets())
                sharedPackResult = result
                cloudOffline = false
                reloadInstances()
                banner = Banner(Localization.format("share.createdBanner", result.shared.code), BannerTone.Success)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: CloudException) {
                if (e.kind == CloudErrorKind.OFFLINE) cloudOffline = true
                if (e.kind == CloudErrorKind.UNAUTHORIZED) handleCloudUnauthorized()
                shareError = localizedCloudError(e)
            } catch (t: Throwable) {
                log.warn("Failed to share modpack: {}", t.message)
                shareError = Localization.tr("share.createError")
            } finally {
                shareBusy = false
            }
        }
    }

    /** Push current mods of an owner-shared instance to its existing `LMN-XXXX` code (`PUT /api/packs/:code`). */
    fun updateSharedModpackCode() {
        val instance = selectedInstance ?: return
        if (!instance.isShareOwner || instance.shareCode.isNullOrBlank() || shareUpdateBusy) return
        if (!cloudConfigured) {
            banner = Banner(Localization.tr("cloud.notConfigured"), BannerTone.Warning)
            return
        }
        if (cloudUser == null) {
            banner = Banner(Localization.tr("share.signInRequired"), BannerTone.Warning)
            return
        }
        shareUpdateBusy = true
        scope.launch {
            try {
                val result = services.share.updateSharedInstance(instance, extraSecrets = localSensitiveSecrets())
                cloudOffline = false
                reloadInstances()
                banner = Banner(
                    Localization.format("share.updatedBanner", result.shared.code, result.shared.version),
                    BannerTone.Success,
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: CloudException) {
                if (e.kind == CloudErrorKind.OFFLINE) cloudOffline = true
                if (e.kind == CloudErrorKind.UNAUTHORIZED) handleCloudUnauthorized()
                banner = Banner(localizedCloudError(e), BannerTone.Error)
            } catch (t: Throwable) {
                log.warn("Failed to update shared modpack code: {}", t.message)
                banner = Banner(Localization.tr("share.updateError"), BannerTone.Error)
            } finally {
                shareUpdateBusy = false
            }
        }
    }

    /** Fetch the latest manifest from the share author and open the sync diff dialog. */
    fun checkShareSyncUpdates() {
        val instance = selectedInstance ?: return
        val code = instance.shareCode?.takeIf { it.isNotBlank() } ?: return
        if (instance.isShareOwner || shareSyncChecking || shareSyncBusy) return
        if (!cloudConfigured) {
            banner = Banner(Localization.tr("cloud.notConfigured"), BannerTone.Warning)
            return
        }
        shareSyncDialogOpen = true
        shareSyncChecking = true
        shareSyncDiff = null
        shareSyncSummary = null
        shareSyncStageText = null
        shareSyncError = null
        scope.launch {
            try {
                shareSyncDiff = services.share.checkShareUpdate(instance, extraSecrets = localSensitiveSecrets())
                cloudOffline = false
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: CloudException) {
                if (e.kind == CloudErrorKind.OFFLINE) cloudOffline = true
                shareSyncError = if (e.kind == CloudErrorKind.NOT_FOUND) {
                    Localization.format("share.notFound", code)
                } else {
                    localizedCloudError(e)
                }
            } catch (t: Throwable) {
                log.warn("Failed to check share updates: {}", t.message)
                shareSyncError = t.userFacing()
            } finally {
                shareSyncChecking = false
            }
        }
    }

    fun confirmShareSync() {
        val instance = selectedInstance ?: return
        val diff = shareSyncDiff ?: return
        if (shareSyncBusy || shareSyncChecking) return
        shareSyncBusy = true
        shareSyncError = null
        shareSyncSummary = null
        shareSyncStageText = Localization.format("share.syncStageBackup", installedMods.size)
        scope.launch {
            try {
                services.share.syncSharedInstance(instance, diff).collect { event ->
                    when (event) {
                        is ShareSyncEvent.BackingUp ->
                            shareSyncStageText = Localization.format("share.syncStageBackup", event.modCount)
                        is ShareSyncEvent.RemovingMod ->
                            shareSyncStageText = Localization.format(
                                "share.syncStageRemoving",
                                event.index,
                                event.total,
                                event.modName,
                            )
                        is ShareSyncEvent.InstallingMod ->
                            shareSyncStageText = Localization.format(
                                "share.syncStageInstalling",
                                event.index,
                                event.total,
                                event.modName,
                            )
                        is ShareSyncEvent.Completed -> {
                            shareSyncSummary = event.summary
                            reloadInstances()
                            refreshInstalledMods()
                            banner = Banner(
                                Localization.format(
                                    "share.syncDoneBanner",
                                    event.summary.code,
                                    event.summary.newVersion,
                                ),
                                BannerTone.Success,
                            )
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: CloudException) {
                if (e.kind == CloudErrorKind.OFFLINE) cloudOffline = true
                shareSyncError = localizedCloudError(e)
            } catch (t: Throwable) {
                log.warn("Failed to sync shared modpack: {}", t.message)
                shareSyncError = t.userFacing()
            } finally {
                shareSyncBusy = false
                shareSyncStageText = null
            }
        }
    }

    fun closeShareSyncDialog() {
        if (!shareSyncBusy) {
            shareSyncDialogOpen = false
        }
    }

    fun copyShareCodeToClipboard(code: String) {
        runCatching {
            val clipboard = Toolkit.getDefaultToolkit().systemClipboard
            clipboard.setContents(java.awt.datatransfer.StringSelection(code), null)
        }.onSuccess {
            banner = Banner(Localization.format("share.copied", code), BannerTone.Success)
        }.onFailure {
            banner = Banner(Localization.tr("share.copyError"), BannerTone.Warning)
        }
    }

    fun openImportShareDialog() {
        importShareError = null
        importShareSummary = null
        importShareStageText = null
        importShareDialogOpen = true
    }

    fun closeImportShareDialog() {
        if (!importShareBusy) importShareDialogOpen = false
    }

    fun importModpackByCode(rawCode: String, customName: String = "") {
        if (importShareBusy) return
        val normalized = LumenShareService.normalizeShareCode(rawCode)
        if (normalized == null) {
            importShareError = Localization.tr("share.invalidCode")
            return
        }
        if (!cloudConfigured) {
            importShareError = Localization.tr("cloud.notConfigured")
            return
        }
        importShareBusy = true
        importShareError = null
        importShareSummary = null
        importShareStageText = Localization.format("share.stageFetching", normalized)
        scope.launch {
            try {
                services.share.importByCode(
                    rawCode = normalized,
                    customName = customName.trim().takeIf { it.isNotEmpty() },
                    memoryMb = memoryMb,
                ).collect { event ->
                    when (event) {
                        is ShareImportEvent.Fetching ->
                            importShareStageText = Localization.format("share.stageFetching", event.code)
                        is ShareImportEvent.CreatingInstance ->
                            importShareStageText = Localization.format(
                                "share.stageCreating",
                                event.name,
                                event.loader,
                                event.mcVersion,
                            )
                        is ShareImportEvent.InstallingMod ->
                            importShareStageText = Localization.format(
                                "share.stageInstalling",
                                event.index,
                                event.total,
                                event.modName,
                            )
                        is ShareImportEvent.Completed -> {
                            importShareSummary = event.summary
                            selectedInstanceId = event.summary.instance.id
                            reloadInstances()
                            val msg = if (event.summary.skippedMods.isEmpty()) {
                                Localization.format(
                                    "share.importDone",
                                    event.summary.instance.name,
                                    event.summary.installedMods.size,
                                )
                            } else {
                                Localization.format(
                                    "share.importDonePartial",
                                    event.summary.instance.name,
                                    event.summary.installedMods.size,
                                    event.summary.skippedMods.size,
                                )
                            }
                            banner = Banner(msg, BannerTone.Success)
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: CloudException) {
                if (e.kind == CloudErrorKind.OFFLINE) cloudOffline = true
                importShareError = if (e.kind == CloudErrorKind.NOT_FOUND) {
                    Localization.format("share.notFound", normalized)
                } else {
                    localizedCloudError(e)
                }
            } catch (t: Throwable) {
                log.warn("Share import failed: {}", t.message)
                importShareError = t.userFacing()
            } finally {
                importShareBusy = false
                importShareStageText = null
            }
        }
    }

    fun dispose() {
        cloudPollJob?.cancel()
        updateDownloadJob?.cancel()
        launchJob?.cancel()
        catalogueJob?.cancel()
        cloneJob?.cancel()
        externalImportJob?.cancel()
        optionalContinuation?.cancel()
        optionalContinuation = null
        shaderLoaderContinuation?.cancel()
        shaderLoaderContinuation = null
        synchronized(screenshotThumbnailCache) {
            screenshotThumbnailCache.clear()
        }
        skinBitmap = null
        capeBitmap = null
        skinLocalBytes = null
        runCatching { services.discordRpc.close() }
        stopDownloadsWatcher()
        scope.cancel()
    }

    private fun launcherJavaMajor(instance: Instance): Int =
        JvmPresets.inferJavaMajor(effectiveInstanceGameVersion(instance), instance.javaPath)

    private fun Throwable.userFacing(): String =
        (this as? LumenException)?.userMessage ?: (message ?: Localization.format("ui.0132"))

    private fun defaultMemoryMb(services: LauncherServices): Int {
        val range = runCatching { services.instances.memoryRange() }.getOrDefault(1024..4096)
        val stored = services.storedDefaultMemoryMb()
        val recommended = MemoryAdvisor.recommend(sliderRange = range).optimalMb
        val target = (stored ?: recommended).coerceIn(range.first, range.last)
        return ((target / 512) * 512).coerceIn(range.first, range.last)
    }
}

/** AWT transferable exposing a decoded screenshot image to the Windows clipboard. */
private class ImageTransferable(private val image: Image) : Transferable {
    override fun getTransferDataFlavors(): Array<DataFlavor> = arrayOf(DataFlavor.imageFlavor)

    override fun isDataFlavorSupported(flavor: DataFlavor): Boolean =
        flavor == DataFlavor.imageFlavor

    override fun getTransferData(flavor: DataFlavor): Any {
        if (!isDataFlavorSupported(flavor)) throw UnsupportedFlavorException(flavor)
        return image
    }
}
