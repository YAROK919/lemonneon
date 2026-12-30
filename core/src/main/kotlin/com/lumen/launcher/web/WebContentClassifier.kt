package com.lumen.launcher.web

import com.lumen.launcher.util.Files2
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipFile

/**
 * Classifies a Minecraft content file from its archive entries, never from its name alone.
 *
 * A browser download can be named `download`, `foo.jar.bin`, or carry a `.zip` extension while
 * being a shader rather than a resource pack. Reading the central directory of the zip is cheap
 * (no decompression) and makes the target folder unambiguous.
 */
object WebContentClassifier {

    /** Ignore browser downloads that are still being written. */
    fun isTemporaryDownload(fileName: String): Boolean {
        val lower = fileName.lowercase()
        return lower.endsWith(".crdownload") || lower.endsWith(".part") ||
            lower.endsWith(".tmp") || lower.endsWith(".download") ||
            lower.endsWith(".part.tmp")
    }

    /** True when the extension is one a Minecraft launcher can install. */
    fun hasInstallableExtension(fileName: String): Boolean =
        fileName.lowercase().let { lower ->
            lower.endsWith(".jar") || lower.endsWith(".zip") || lower.endsWith(".mrpack")
        }

    /**
     * Determine the kind of [file], or `null` when it is not a recognisable Minecraft archive.
     * Pure function of the file contents; safe to call on untrusted downloads.
     */
    fun classify(file: Path): WebContentKind? {
        if (!Files2.isFile(file)) return null
        val size = runCatching { Files.size(file) }.getOrDefault(0L)
        if (size <= 0L || size > MAX_FILE_BYTES) return null
        // Only the final suffix decides the format: browser downloads frequently append
        // `.part`/`.crdownload`, and the archive entries are the real format evidence.
        val name = file.fileName.toString().lowercase()
        val lower = when {
            name.endsWith(".jar") -> ".jar"
            name.endsWith(".zip") -> ".zip"
            name.endsWith(".mrpack") -> ".mrpack"
            else -> name.substringBefore('.', "")
        }
        val entries = readEntries(file) ?: return null
        val names = entries.map { it.first }
        val lowerNames = entries.map { it.second }

        // MRpack: Modrinth's instance archive format.
        if (lower == ".mrpack" && "modrinth.index.json" in lowerNames) {
            return WebContentKind.MRPACK
        }

        val hasFabricMod = lowerNames.any { it == "fabric.mod.json" || it.endsWith("/fabric.mod.json") }
        // `lowerNames` is already lowercased; compare against lowercase paths so Forge/NeoForge mods match.
        val hasForgeToml = lowerNames.any {
            it == "meta-inf/mods.toml" || it.endsWith("/meta-inf/mods.toml") ||
                it == "meta-inf/neoforge.mods.toml" || it.endsWith("/meta-inf/neoforge.mods.toml") ||
                it == "neoforge.mods.toml"
        }
        val hasBukkit = lowerNames.any { it == "plugin.yml" || it.endsWith("/plugin.yml") }
        val hasClasses = names.any { it.endsWith(".class") }
        val hasManifest = lowerNames.any { it == "meta-inf/manifest.mf" || it.endsWith("/meta-inf/manifest.mf") }
        if (lower == ".jar" && (hasFabricMod || hasForgeToml || hasClasses || hasManifest) && !hasBukkit) {
            return WebContentKind.MOD_JAR
        }

        val hasPackMeta = lowerNames.any { it == "pack.mcmeta" || it.endsWith("/pack.mcmeta") }
        val hasShadersDir = lowerNames.any { name ->
            name.startsWith("shaders/") || name.contains("/shaders/") || name.endsWith("/shaders")
        }
        val hasShaderSource = names.any { it.endsWith(".fsh") || it.endsWith(".vsh") }
        val hasDataDir = lowerNames.any { it.startsWith("data/") }

        if (lower == ".zip") {
            when {
                hasShadersDir && !hasPackMeta -> return WebContentKind.SHADER_ZIP
                // Iris packs sometimes ship a pack.mcmeta alongside shaders/; inside an archive
                // with .fsh/.vsh sources that still belongs to shaderpacks/.
                hasShadersDir && (hasShaderSource || !hasDataDir) -> return WebContentKind.SHADER_ZIP
                hasPackMeta && hasDataDir -> return WebContentKind.DATAPACK_ZIP
                hasPackMeta -> return WebContentKind.RESOURCEPACK_ZIP
            }
        }
        return null
    }

    /** Check [file] and return a typed error when it is not a supported Minecraft archive. */
    fun requireClassified(file: Path): WebContentKind = classify(file)
        ?: throw WebInstallException(
            WebInstallErrorCode.UNSUPPORTED_FILE,
            "Файл не распознан как мод (.jar), шейдер/ресурспак (.zip) или сборка (.mrpack).",
        )

    /** Lower-cased entry names from the zip central directory, capped to avoid hostile archives. */
    private fun readEntries(file: Path): List<Pair<String, String>>? = runCatching {
        val out = ArrayList<Pair<String, String>>()
        ZipFile(file.toFile()).use { zip ->
            var count = 0
            for (entry in zip.entries()) {
                if (++count > MAX_ENTRIES) break
                if (entry.isDirectory) continue
                val name = entry.name.replace('\\', '/').removePrefix("/")
                out += name to name.lowercase()
            }
        }
        out
    }.getOrElse { null }

    const val MAX_FILE_BYTES = 512L * 1024 * 1024
    const val MAX_ENTRIES = 20_000
}
