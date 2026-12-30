package com.lumen.launcher.content

import com.lumen.launcher.util.ErrorCode
import com.lumen.launcher.util.Files2
import com.lumen.launcher.util.Log
import com.lumen.launcher.util.RecoveryAction
import com.lumen.launcher.util.SafePaths
import com.lumen.launcher.util.lumenError
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipFile
import kotlin.io.path.name

/**
 * Where a catalogue artifact belongs inside an instance, and what it must contain to be
 * installed there.
 *
 * The installer used to write every artifact into `mods/` with a `.jar` ext-less name, which
 * meant a shader or a resource pack from the catalogue landed in a folder the game never reads
 * for that kind of content — and the folder scan then reported it as a mod. This object is the
 * one place that answers both questions — which folder, and which extension — so the answer
 * cannot drift between the installer, the scan and the removal paths.
 *
 * The folder layout is Minecraft's own, not this launcher's invention: `shaderpacks/` and
 * `resourcepacks/` are the directories the client reads at startup. A shader is installed as one
 * zip, never extracted: the client reads every archive in the `shaderpacks/` directory directly,
 * and extracting would scatter dozens of files that the pack manager's enable/disable rename
 * could not then hide.
 */
object ContentArchive {

    private val log = Log.get("ContentArchive")

    /** Sub-directory of an instance (or world, for datapacks) each content type is installed into. */
    fun directoryName(type: ContentType): String = when (type) {
        ContentType.MOD -> "mods"
        ContentType.SHADER -> "shaderpacks"
        ContentType.RESOURCEPACK -> "resourcepacks"
        ContentType.DATAPACK -> "datapacks"
    }

    /** Extensions the game accepts for [type], in the order a sane default comes first. */
    fun extensions(type: ContentType): List<String> = when (type) {
        ContentType.MOD -> listOf(".jar")
        // A shader is either an Iris/OptiFine-style zip, or a bare `.zip` renamed from the
        // catalogue's own file name. `shader` is a legacy spelling some old packs still use.
        ContentType.SHADER -> listOf(".zip", ".shader")
        ContentType.RESOURCEPACK, ContentType.DATAPACK -> listOf(".zip")
    }

    /** True when a downloaded artifact named [fileName] can be installed as [type]. */
    fun hasKnownExtension(fileName: String, type: ContentType): Boolean {
        val lower = fileName.lowercase().removeSuffix(".disabled")
        return extensions(type).any { lower.endsWith(it) }
    }

    /**
     * The file name to install [raw] as, for content of [type].
     *
     * Catalogues are inconsistent: a shader arrives as `ComplementaryUnbound_r5.1.1.zip`, a pack
     * as `resourcepack-1.0.jar`, sometimes with no extension at all. A mismatched extension is
     * what makes a file invisible to the game, so it is corrected here rather than in the UI, and
     * the stem is preserved so a user can still recognise what they installed.
     *
     * A file that already carries a valid extension is returned unchanged.
     */
    fun normaliseFileName(raw: String, type: ContentType): String {
        val cleaned = raw.trim().replace('\\', '/').substringAfterLast('/')
        if (cleaned.isEmpty()) {
            throw lumenError(ErrorCode.INCOMPATIBLE, "Файл без имени не получится установить.")
        }
        if (hasKnownExtension(cleaned, type)) return cleaned
        val stem = cleaned.substringBeforeLast('.', cleaned).trim().trimEnd('.', ' ')
            .ifBlank { cleaned }
        return stem + extensions(type).first()
    }

    /**
     * Resolve and validate the destination file path for [type] inside [instanceGameDir] using
     * [SafePaths], rejecting path traversal, subdirectory escapes, and reserved Windows names.
     */
    fun resolveInstallTarget(
        instanceGameDir: Path,
        type: ContentType,
        rawFileName: String,
        worldName: String? = null,
    ): Path {
        val root = instanceGameDir.toAbsolutePath().normalize()
        if (rawFileName.isBlank() || '/' in rawFileName || '\\' in rawFileName) {
            throw lumenError(ErrorCode.INCOMPATIBLE, "Subdirectory paths are not allowed in content filename: $rawFileName")
        }
        val normalizedLeaf = normaliseFileName(rawFileName, type)
        val targetDir = if (type == ContentType.DATAPACK) {
            val cleanWorld = worldName?.trim()?.takeIf { it.isNotEmpty() }
                ?: throw lumenError(ErrorCode.INCOMPATIBLE, "Select a target world for datapack installation.")
            val savesDir = try {
                SafePaths.resolveLeafFile(root, "saves")
            } catch (sec: SecurityException) {
                throw lumenError(ErrorCode.INCOMPATIBLE, "Invalid saves directory.", cause = sec)
            }
            val worldDir = try {
                SafePaths.resolveLeafFile(savesDir, cleanWorld)
            } catch (sec: SecurityException) {
                throw lumenError(ErrorCode.INCOMPATIBLE, "Invalid world name: $cleanWorld", cause = sec)
            }
            worldDir.resolve("datapacks")
        } else {
            try {
                SafePaths.resolveLeafFile(root, directoryName(type))
            } catch (sec: SecurityException) {
                throw lumenError(ErrorCode.INCOMPATIBLE, "Invalid content directory.", cause = sec)
            }
        }
        val resolved = try {
            SafePaths.resolveLeafFile(targetDir, normalizedLeaf)
        } catch (sec: SecurityException) {
            throw lumenError(ErrorCode.INCOMPATIBLE, "Unsafe content filename: $rawFileName", cause = sec)
        }
        if (!resolved.startsWith(root)) {
            throw lumenError(ErrorCode.PERMISSION_DENIED, "Target path escaped instance directory.")
        }
        return resolved
    }

    /**
     * Verify a downloaded archive really is content of [type] before it is left on disk.
     *
     * Everything the launcher downloads is untrusted data: the URL and the file name come from a
     * third party, so neither proves what the bytes are. A shader that is not a zip, a shader zip
     * with no `shaders/` folder, a pack with no `pack.mcmeta` — each of those would install
     * "successfully" and then silently do nothing in game, which is the worst failure mode there
     * is: the user has to open the folder and reason about why.
     *
     * Reading is bounded on purpose — at most [MAX_ENTRIES] entries and a per-entry size cap — because
     * a hostile archive can declare millions of entries.
     *
     * @return the reason the archive is unusable, or `null` when it is fine.
     */
    fun inspect(file: Path, type: ContentType): String? {
        if (!Files2.isFile(file)) return "Файл не найден после скачивания."
        val size = runCatching { Files.size(file) }.getOrDefault(0L)
        if (size <= 0) return "Файл пустой. Скачивание, похоже, прервалось."
        if (size > MAX_ARCHIVE_BYTES) {
            return "Файл слишком большой (${size / (1024 * 1024)} МБ) — это не похоже на " +
                type.label.lowercase() + "."
        }

        return when (type) {
            ContentType.MOD -> inspectMod(file)
            ContentType.SHADER -> inspectShader(file)
            ContentType.RESOURCEPACK -> inspectResourcePack(file)
            ContentType.DATAPACK -> inspectDatapack(file)
        }
    }

    /**
     * A mod jar.
     *
     * Only two things are fatal: the file is not a readable zip, or the zip is empty. Those are the
     * signatures of a truncated download or of an HTML error page saved under a `.jar` name, and
     * neither will ever load.
     *
     * The class/manifest probe is deliberately *advisory*: it is logged, not enforced. A jar with
     * no classes is almost certainly not a mod, but "almost certainly" is not enough to refuse an
     * install the user explicitly asked for — library jars, datapacks shipped in the mods class and
     * old Forge layouts all exist, and a false rejection is worse than a file that does nothing.
     */
    private fun inspectMod(file: Path): String? {
        val entries = readEntries(file, MAX_MOD_PROBE_BYTES)
            ?: return "Файл мода не читается как архив — возможно, скачивание прервалось."
        if (entries.isEmpty()) return "Архив мода пуст."
        val looksLikeCode = entries.any { it.first.endsWith(".class") } ||
            entries.any { it.second == "meta-inf/manifest.mf" } ||
            entries.any { it.second == "meta-inf/mods.toml" } ||
            entries.any { it.second == "meta-inf/neoforge.mods.toml" } ||
            entries.any { it.second == "fabric.mod.json" }
        if (!looksLikeCode) {
            log.warn(
                "В архиве {} нет ни классов, ни манифеста — устанавливаю как есть.",
                file.name,
            )
        }
        return null
    }

    /**
     * A shader pack. Iris and OptiFine both read a zip containing a `shaders/` directory, so that
     * is the one structural requirement; `pack.mcmeta` is not expected and its absence is normal.
     */
    private fun inspectShader(file: Path): String? {
        val entries = readEntries(file, MAX_SHADER_PROBE_BYTES)
            ?: return "Файл шейдера не читается как архив."
        if (entries.isEmpty()) return "Архив шейдера пуст."
        val hasShaders = entries.any { (_, lower, _) ->
            // `shaders/` at any depth: some packs nest it one level down.
            lower.endsWith("/shaders/") || lower.startsWith("shaders/") || lower.contains("/shaders/")
        }
        val hasLib = entries.any { (_, lower, _) ->
            lower.endsWith(".fsh") || lower.endsWith(".vsh") || lower.endsWith(".glsl")
        }
        if (!hasShaders && !hasLib) {
            return "В архиве нет папки shaders — вероятно, это не шейдер."
        }
        return null
    }

    /**
     * A resource pack: `pack.mcmeta` at the archive root is what makes it a pack. Its
     * `pack_format` is read too, because a pack whose format is far from the instance's version
     * shows a warning in game that is worth surfacing here first — see [packFormatOf].
     */
    private fun inspectResourcePack(file: Path): String? {
        val entries = readEntries(file, MAX_PACK_PROBE_BYTES)
            ?: return "Файл ресурспака не читается как архив."
        if (entries.isEmpty()) return "Архив ресурспака пуст."
        val hasMeta = entries.any { it.second == "pack.mcmeta" }
        if (!hasMeta) {
            return "В архиве нет pack.mcmeta — вероятно, это не ресурспак."
        }
        return null
    }

    /**
     * A datapack: must be a valid zip with `pack.mcmeta` and `data/` at the root.
     * Advisory warnings (such as 1.20/1.21 folder naming or missing tag targets) are logged
     * without blocking installation.
     */
    private fun inspectDatapack(file: Path): String? {
        val report = DatapackInspector.inspect(file)
        for (warning in report.warnings) {
            log.warn("Датапак {}: {}", file.name, warning)
        }
        return report.errors.firstOrNull()
    }

    /**
     * `pack_format` from a pack's `pack.mcmeta`, or `null` when it is absent or unreadable.
     *
     * Read only from an already-installed file, and bounded to the first 512 bytes of the entry:
     * the number sits at the top of the JSON in every pack ever published, so there is no reason
     * to stream the whole file through a parser.
     */
    fun packFormatOf(file: Path): Int? = runCatching {
        ZipFile(file.toFile()).use { zip ->
            val entry = zip.entries().asSequence()
                .firstOrNull { !it.isDirectory && it.name.replace('\\', '/').removePrefix("/").equals("pack.mcmeta", true) }
                ?: return@use null
            val text = zip.getInputStream(entry).use { stream ->
                String(stream.readNBytes(minOf(entry.size.coerceAtLeast(0L), 512L).toInt()), Charsets.UTF_8)
            }
            // A hand-rolled probe on purpose: a full JSON parse here would pull a parser into
            // `:core` for one integer.
            Regex("\"pack_format\"\\s*:\\s*(\\d+)").find(text)?.groups?.get(1)?.value?.toIntOrNull()
        }
    }.getOrNull()

    /**
     * Entry names and sizes of [file], bounded by [maxEntryBytes] plus a hard entry-count cap.
     *
     * `ZipFile` rather than `ZipInputStream` on purpose: a stream reports the size `-1` for every
     * entry written with a trailing data descriptor, which is what almost every downloader emits,
     * so a size filter over a stream silently rejects every archive as empty. The central
     * directory has the real sizes, and reading it never decompresses a byte.
     *
     * A truncated or non-zip file throws, which the caller turns into a user-facing reason.
     */
    private fun readEntries(file: Path, maxEntryBytes: Int): List<Triple<String, String, Long>>? {
        return runCatching {
            val out = ArrayList<Triple<String, String, Long>>()
            ZipFile(file.toFile()).use { zip ->
                var seen = 0
                for (entry in zip.entries()) {
                    seen++
                    // A zip can declare a huge number of tiny entries; the enumeration is lazy,
                    // so stopping here costs nothing.
                    if (seen > MAX_ENTRIES) break
                    if (entry.isDirectory || entry.size !in 0..maxEntryBytes.toLong()) continue
                    val normalised = entry.name.replace('\\', '/').removePrefix("/")
                    out += Triple(normalised, normalised.lowercase(), entry.size)
                }
            }
            out
        }.getOrElse {
            log.debug("Архив {} не прочитан: {}", file.name, it.message)
            null
        }
    }

    /** No catalogue artifact is anywhere near this large; anything beyond is not content. */
    const val MAX_ARCHIVE_BYTES = 512L * 1024 * 1024

    /** Mod jars are probed for classes; 32 MB covers a huge mod many times over. */
    const val MAX_MOD_PROBE_BYTES = 32 * 1024 * 1024

    /** Shader packs are at most a few megabytes of GLSL. */
    const val MAX_SHADER_PROBE_BYTES = 16 * 1024 * 1024

    /** `pack.mcmeta` is small, but a pack's audio can be large — probe generously. */
    const val MAX_PACK_PROBE_BYTES = 64 * 1024 * 1024

    /** Entry-count ceiling: a legitimate archive has thousands at most. */
    const val MAX_ENTRIES = 20_000
}