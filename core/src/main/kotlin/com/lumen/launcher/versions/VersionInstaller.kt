package com.lumen.launcher.versions

import com.lumen.launcher.downloader.DownloadRequest
import com.lumen.launcher.downloader.DownloadState
import com.lumen.launcher.downloader.Downloader
import com.lumen.launcher.launch.CommandLineBuilder
import com.lumen.launcher.util.AppPaths
import com.lumen.launcher.util.ErrorCode
import com.lumen.launcher.util.Files2
import com.lumen.launcher.util.Log
import com.lumen.launcher.util.RecoveryAction
import com.lumen.launcher.util.SafePaths
import com.lumen.launcher.util.Sanitizers
import com.lumen.launcher.util.UrlSafety
import com.lumen.launcher.util.lumenError
import io.ktor.client.HttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * Turns a resolved [MinecraftVersion] into files on disk: client jar, every rule-allowed
 * library and natives jar, the asset index and all of its objects, and the log4j config.
 *
 * Everything the launcher downloads goes through [Downloader], so it inherits the same
 * contract: `.part` files, byte-range resume, three retries, SHA-1 verification, atomic move.
 * Nothing is executed here — Forge's processors are the loader installer's business.
 */
class VersionInstaller(
    private val client: HttpClient,
    private val downloader: Downloader,
    private val versionsRoot: Path = AppPaths.versions,
    private val librariesRoot: Path = AppPaths.libraries,
    private val assetsRoot: Path = AppPaths.assets,
    private val userAgent: String = "LumenLauncher/1.0",
) {

    private val log = Log.get("VersionInstaller")

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        isLenient = true
    }

    /** What the launcher needs on disk to spawn this version. */
    data class PreparedFiles(
        val versionId: String,
        val clientJar: Path,
        val classpathJars: List<Path>,
        val assetIndexName: String,
        val assetsRoot: Path,
        val loggingArgument: String?,
        val javaMajor: Int,
    )

    /** Overall progress across every file of one install. */
    data class InstallProgress(
        val label: String,
        val completed: Int,
        val total: Int,
        val bytesDone: Long,
        val bytesTotal: Long,
        val currentFile: String?,
    ) {
        val fraction: Float
            get() = when {
                bytesTotal > 0 -> (bytesDone.toFloat() / bytesTotal).coerceIn(0f, 1f)
                total > 0 -> (completed.toFloat() / total).coerceIn(0f, 1f)
                else -> 0f
            }
    }

    /** A bus event the UI shows verbatim while the install runs. */
    data class Stage(val message: String)

    /**
     * Download every artifact [version] needs and return the paths the launch code consumes.
     *
     * Emits [Stage] messages and aggregate [InstallProgress] at a bounded rate: per-file
     * events from the downloader are collapsed, because a first install is ~4000 files.
     * The flow finishes with exactly one [PreparedFiles] or throws a typed error.
     */
    fun prepare(
        version: MinecraftVersion,
        gameDir: Path,
        env: RuleEvaluator.Environment = RuleEvaluator.Environment.current(),
    ): Flow<Any> = channelFlow {
        val safeId = sanitize(version.id)
        val versionDir = Files2.ensureDir(versionsRoot.resolve(safeId))

        send(Stage("Подготовка файлов ${version.id}…"))

        val clientJar = versionDir.resolve("$safeId.jar")
        val clientRef = version.downloads.client ?: throw lumenError(
            ErrorCode.NOT_FOUND,
            "У версии ${version.id} нет клиентского файла — профиль повреждён.",
            RecoveryAction.Retry,
        )

        val libraries = RuleEvaluator.allowedLibraries(version.libraries, env)

        val requests = ArrayList<DownloadRequest>(libraries.size * 2 + 2)
        requests += DownloadRequest(
            url = requireHttps(clientRef.url),
            target = clientJar,
            sha1 = clientRef.sha1,
            size = clientRef.size.takeIf { it > 0 },
            label = "клиент ${version.id}",
        )
        libraries.forEach { library -> addLibraryRequests(requests, library, env) }

        // Asset index and the logging config are fetched up front: the index unlocks the
        // object list, which is the bulk of a first install.
        val assetIndex = version.assetIndex
        val assetIndexName = assetIndex?.id ?: version.assets ?: "legacy"
        var assetIndexFile: AssetIndexFile? = null
        if (assetIndex?.url != null) {
            val safeIndexId = sanitize(assetIndex.id)
            send(Stage("Индекс ресурсов $safeIndexId…"))
            downloadOne(assetIndex.url, AppPaths.assetIndex(safeIndexId), assetIndex.sha1, "индекс ресурсов")
            assetIndexFile = readAssetIndex(AppPaths.assetIndex(safeIndexId))
        }

        var loggingArgument: String? = null
        val logging = version.logging?.values?.firstOrNull()?.file
        if (logging?.url != null) {
            val logConfigsDir = Files2.ensureDir(assetsRoot.resolve("log_configs"))
            val logFileName = Sanitizers.fileName(logging.id ?: "$safeId-logging.xml")
                ?: "$safeId-logging.xml"
            val target = SafePaths.resolveLeafFile(logConfigsDir, logFileName)
            loggingArgument = target.toString()
            requests += DownloadRequest(
                url = requireHttps(logging.url),
                target = target,
                sha1 = logging.sha1,
                size = logging.size.takeIf { it > 0 },
                label = "конфигурация логов ${version.id}",
            )
        }

        if (assetIndexFile != null) {
            assetIndexFile.objects.forEach { (name, obj) ->
                requests += DownloadRequest(
                    url = "https://resources.download.minecraft.net/${obj.hash.take(2)}/${obj.hash}",
                    target = AppPaths.assetObject(obj.hash),
                    sha1 = obj.hash,
                    size = obj.size,
                    label = name,
                )
            }
            send(Stage("Объектов ресурсов: ${assetIndexFile.objects.size}"))
        }

        val total = requests.size
        val bytesTotal = requests.sumOf { it.size ?: 0L }
        var completed = 0
        var bytesDone = 0L
        var lastLabel: String? = null

        send(InstallProgress(version.id, 0, total, 0, bytesTotal, null))

        downloader.downloadAll(requests).collect { state ->
            when (state) {
                is DownloadState.Completed -> {
                    completed++
                    bytesDone += state.bytes
                    lastLabel = state.request.label
                    send(InstallProgress(version.id, completed, total, bytesDone, bytesTotal, lastLabel))
                }

                is DownloadState.Skipped -> {
                    completed++
                    bytesDone += state.request.size ?: 0L
                    lastLabel = state.request.label
                    send(InstallProgress(version.id, completed, total, bytesDone, bytesTotal, lastLabel))
                }

                is DownloadState.Failed -> throw lumenError(
                    ErrorCode.NETWORK,
                    state.error,
                    RecoveryAction.Retry,
                    state.cause,
                )

                is DownloadState.Running -> {
                    if (state.request.label != lastLabel) {
                        lastLabel = state.request.label
                        send(
                            InstallProgress(
                                version.id, completed, total, bytesDone, bytesTotal, state.request.label,
                            ),
                        )
                    }
                }

                is DownloadState.Queued -> Unit
            }
        }

        if (assetIndexFile != null && (assetIndexFile.virtual || assetIndexFile.mapToResources)) {
            send(Stage("Распаковка ресурсов старого формата…"))
            materializeLegacyAssets(assetIndexFile, assetIndexName, gameDir)
        }

        send(
            PreparedFiles(
                versionId = version.id,
                clientJar = clientJar,
                classpathJars = classpathFor(version, libraries, gameDir),
                assetIndexName = assetIndexName,
                assetsRoot = assetsRoot,
                loggingArgument = loggingArgument,
                javaMajor = version.javaVersion?.majorVersion?.takeIf { it in 8..64 } ?: 21,
            ),
        )
    }.flowOn(Dispatchers.IO)

    // -----------------------------------------------------------------------

    private fun addLibraryRequests(
        out: MutableList<DownloadRequest>,
        library: Library,
        env: RuleEvaluator.Environment,
    ) {
        val coordinates = library.coordinates

        val artifact = library.downloads?.artifact
        if (artifact != null && artifact.url.isNotBlank()) {
            val relPath = coordinates?.artifactPath() ?: mavenPathFromUrl(artifact.url)
            val target = resolveUnderLibraries(relPath)
            out += DownloadRequest(
                url = requireHttps(artifact.url),
                target = target,
                sha1 = artifact.sha1,
                size = artifact.size.takeIf { it > 0 },
                label = library.name,
            )
        } else if (coordinates != null) {
            // Forge-era entries carry only a coordinate plus a repository URL.
            val repo = library.url?.takeIf { it.isNotBlank() }
            if (repo != null) {
                val target = resolveUnderLibraries(coordinates.artifactPath())
                if (!Files2.isFile(target)) {
                    out += DownloadRequest(
                        url = requireHttps(repo.trimEnd('/') + "/" + coordinates.artifactPath()),
                        target = target,
                        sha1 = library.checksums?.firstOrNull(),
                        label = library.name,
                    )
                }
            }
        }

        val classifier = CommandLineBuilder.nativeArtifact(library, env) ?: return
        val nativesRef = library.downloads?.classifiers?.get(classifier)
        if (nativesRef != null && nativesRef.url.isNotBlank()) {
            val relPath = coordinates?.copy(classifier = classifier)?.artifactPath()
                ?: mavenPathFromUrl(nativesRef.url)
            val target = resolveUnderLibraries(relPath)
            out += DownloadRequest(
                url = requireHttps(nativesRef.url),
                target = target,
                sha1 = nativesRef.sha1,
                size = nativesRef.size.takeIf { it > 0 },
                label = "${library.name}:$classifier",
            )
        } else if (coordinates != null) {
            val repo = library.url?.takeIf { it.isNotBlank() } ?: return
            val withClassifier = coordinates.copy(classifier = classifier)
            val target = resolveUnderLibraries(withClassifier.artifactPath())
            if (!Files2.isFile(target)) {
                out += DownloadRequest(
                    url = requireHttps(repo.trimEnd('/') + "/" + withClassifier.artifactPath()),
                    target = target,
                    label = "${library.name}:$classifier",
                )
            }
        }
    }

    /**
     * Class path entries in manifest order: every allowed non-native library artifact that
     * is on disk, with Armadillo's extracted natives directory appended by
     * [com.lumen.launcher.launch.NativesExtractor] later. A jar that the downloader could not
     * produce is logged, never silently dropped from the command line without a trace.
     */
    private fun classpathFor(
        version: MinecraftVersion,
        libraries: List<Library>,
        gameDir: Path,
    ): List<Path> = buildList {
        val clientJar = versionsRoot.resolve(sanitize(version.id)).resolve("${sanitize(version.id)}.jar")
        add(clientJar)
        for (library in libraries) {
            if (!library.natives.isNullOrEmpty()) continue
            val coordinates = library.coordinates ?: continue
            val path = librariesRoot.resolve(coordinates.artifactPath())
            if (Files2.isFile(path)) {
                add(path)
            } else {
                log.warn("Библиотека {} отсутствует на диске — пропущена", library.name)
            }
        }
    }

    private suspend fun downloadOne(url: String, target: Path, sha1: String?, label: String) {
        var failure: String? = null
        downloader.download(
            DownloadRequest(url = requireHttps(url), target = target, sha1 = sha1, label = label),
        ).collect { state ->
            if (state is DownloadState.Failed) failure = state.error
        }
        failure?.let { throw lumenError(ErrorCode.NETWORK, it, RecoveryAction.Retry) }
    }

    private fun readAssetIndex(path: Path): AssetIndexFile? {
        if (!Files2.isFile(path)) return null
        return runCatching {
            json.decodeFromString(AssetIndexFile.serializer(), Files.readString(path))
        }.onFailure { log.warn("Индекс ресурсов не распознан: {}", it.message) }.getOrNull()
    }

    /**
     * Legacy (<1.7) versions read assets from `assets/virtual/<index>` as loose files.
     * `map_to_resources` versions read them from `<gameDir>/resources`. Both are copies of
     * the content-addressed store — never moves, because the store is shared between versions.
     */
    private fun materializeLegacyAssets(index: AssetIndexFile, indexName: String, gameDir: Path) {
        val safeIndex = Sanitizers.versionId(indexName) ?: "legacy"
        val targetRoot = (if (index.mapToResources) gameDir.resolve("resources")
        else assetsRoot.resolve("virtual").resolve(safeIndex)).toAbsolutePath().normalize()
        Files2.ensureDir(targetRoot)
        index.objects.forEach { (name, obj) ->
            val source = AppPaths.assetObject(obj.hash)
            if (!Files2.isFile(source)) return@forEach
            val target = runCatching { SafePaths.resolveUnder(targetRoot, name) }.getOrNull() ?: return@forEach
            if (Files2.isFile(target)) return@forEach
            Files2.ensureParent(target)
            val part = Files2.partFile(target)
            runCatching {
                Files.copy(source, part, StandardCopyOption.REPLACE_EXISTING)
                Files2.atomicMove(part, target)
            }.onFailure {
                runCatching { Files.deleteIfExists(part) }
            }
        }
    }

    private fun resolveUnderLibraries(relativePath: String): Path = try {
        SafePaths.resolveUnder(librariesRoot, relativePath, allowTrailingSlash = false)
    } catch (_: SecurityException) {
        throw lumenError(ErrorCode.CORRUPT_MANIFEST, "Манифест содержит небезопасный путь библиотеки.")
    }

    private fun mavenPathFromUrl(url: String): String {
        val after = url.substringAfterLast("/maven2/", missingDelimiterValue = url.substringAfter("://").substringAfter('/'))
        return after.substringBefore('?').substringBefore('#').trimStart('/')
    }

    private fun requireHttps(url: String): String {
        if (!UrlSafety.isSafePublicHttpsUrl(url)) {
            throw lumenError(
                ErrorCode.PLATFORM,
                "Манифест указывает небезопасный адрес загрузки. Соединение отклонено.",
            )
        }
        return url
    }

    private fun sanitize(id: String): String =
        Sanitizers.versionId(id)
            ?: throw lumenError(ErrorCode.CORRUPT_MANIFEST, "Некорректный идентификатор версии.")
}