package com.lumen.launcher.launch

import com.lumen.launcher.util.Files2
import com.lumen.launcher.util.SafePaths
import com.lumen.launcher.versions.ExtractRules
import com.lumen.launcher.versions.Library
import com.lumen.launcher.versions.RuleEvaluator
import com.lumen.launcher.versions.RuleEvaluator.Environment
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.util.zip.ZipInputStream

/**
 * Extracts the native libraries (`.dll`, `.so`, `.dylib`) a version needs out of the
 * per-classifier jars in the `libraries` root, into the instance's `natives` directory.
 *
 * Two invariants drive the implementation:
 *
 * 1. **Missing jars are data, not bugs.** Extraction runs before the downloader has fetched
 *    anything, so a library jar that is not on disk yet is reported in [NativesExtraction
 *    .missingJars] for the caller to download and retry — this object never throws "not found".
 * 2. **A zip entry must never escape the natives directory.** Minecraft library jars come
 *    from Mojang's CDN, but broken loader manifests and hand-assembled jars exist; a crafted
 *    `../../../../Users/…` entry is a one-click local code execution. Every resolved target
 *    is therefore re-validated with a normalised prefix check.
 */
object NativesExtractor {

    /** Result of a [extract] call: the files now on disk, and the jars the caller must fetch. */
    data class NativesExtraction(
        val extracted: List<Path>,
        val missingJars: List<Library>,
    )

    /**
     * Extract every rule-allowed library that declares natives for [env].
     *
     * Existing files are overwritten atomically (`.tmp` + move) so a second launch of the
     * same instance neither re-reads whole zips nor leaves a half-written `.dll` behind.
     *
     * @param libraries raw `libraries` list from the version JSON (rules are applied here).
     * @param libraryRoot the launcher's `libraries/` root where maven paths are laid out.
     * @param nativesDir the instance natives directory; created when missing.
     */
    private const val MAX_ENTRY_BYTES = 64L * 1024L * 1024L
    private const val MAX_TOTAL_BYTES = 256L * 1024L * 1024L

    fun extract(
        libraries: List<Library>,
        libraryRoot: Path,
        nativesDir: Path,
        env: Environment,
    ): NativesExtraction {
        val root = nativesDir.toAbsolutePath().normalize()
        Files2.ensureDir(root)

        val extracted = ArrayList<Path>()
        val missing = ArrayList<Library>()

        val withNatives = RuleEvaluator.allowedLibraries(libraries, env)
            .filter { !it.natives.isNullOrEmpty() }

        for (library in withNatives) {
            val classifier = CommandLineBuilder.nativeArtifact(library, env) ?: continue
            val jar = resolveJar(library, libraryRoot, classifier)
            if (jar == null || !Files2.isFile(jar)) {
                missing.add(library)
                continue
            }
            extracted.addAll(extractJar(jar, root, library.extract))
        }

        return NativesExtraction(extracted = extracted, missingJars = missing)
    }

    /**
     * First existing file for a library's natives artifact.
     *
     * Order matches how the manifests are written in practice: modern manifests always carry
     * `downloads.classifiers`, which implies the maven filename with that classifier; older
     * ones (and Forge) only have the coordinate string, where the classifier may already be
     * part of the name.
     */
    fun resolveJar(library: Library, libraryRoot: Path, classifier: String): Path? {
        val coordinates = library.coordinates ?: return null
        val candidates = LinkedHashSet<Path>()
        val withClassifier = coordinates.copy(classifier = classifier)
        if (withClassifier.artifactPath() != coordinates.artifactPath()) {
            candidates.add(libraryRoot.resolve(withClassifier.artifactPath()))
        }
        if (coordinates.classifier != null) {
            candidates.add(libraryRoot.resolve(coordinates.artifactPath()))
        }
        return candidates.firstOrNull(Files2::isFile)
    }

    /** Maven path of a library's natives artifact, whether or not it exists yet. */
    fun nativesJarPath(library: Library, libraryRoot: Path, classifier: String): Path? {
        val coordinates = library.coordinates ?: return null
        return libraryRoot.resolve(coordinates.copy(classifier = classifier).artifactPath())
    }

    // -----------------------------------------------------------------------

    private fun extractJar(jar: Path, nativesDir: Path, rules: ExtractRules?): List<Path> {
        val written = ArrayList<Path>()
        var totalExtracted = 0L
        Files.newInputStream(jar).use { raw ->
            ZipInputStream(raw, StandardCharsets.UTF_8).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name.replace('\\', '/')
                    if (name.isEmpty() || name.startsWith("META-INF/") || name == "META-INF") {
                        zip.closeEntry()
                        continue
                    }
                    if (isExcluded(name, rules)) {
                        zip.closeEntry()
                        continue
                    }
                    // ZIP-SLIP and reserved Windows device-name guard.
                    val target = try {
                        SafePaths.resolveUnder(nativesDir, entry.name, allowTrailingSlash = entry.isDirectory)
                    } catch (sec: SecurityException) {
                        throw IOException(
                            "Archive $jar attempted to write outside natives directory: ${entry.name}",
                            sec,
                        )
                    }
                    if (entry.isDirectory) {
                        Files2.ensureDir(target)
                        zip.closeEntry()
                        continue
                    }
                    if (target.parent != null) Files2.ensureDir(target.parent)
                    totalExtracted += writeEntryAtomically(target, zip, MAX_TOTAL_BYTES - totalExtracted)
                    written.add(target)
                    zip.closeEntry()
                }
            }
        }
        return written
    }

    /**
     * Stream one entry to a `.part` sibling and atomically rename onto [target] while enforcing
     * per-entry and aggregate zip-bomb ceilings.
     */
    private fun writeEntryAtomically(target: Path, zip: ZipInputStream, remainingBudget: Long): Long {
        val maxForEntry = minOf(MAX_ENTRY_BYTES, remainingBudget)
        val tmp = Files2.partFile(target)
        Files2.ensureParent(tmp)
        var written = 0L
        try {
            Files.newOutputStream(
                tmp,
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE,
            ).use { out ->
                val chunk = ByteArray(64 * 1024)
                while (true) {
                    val read = zip.read(chunk)
                    if (read < 0) break
                    written += read
                    if (written > maxForEntry) {
                        throw IOException("Native archive entry exceeds maximum allowed size: ${target.fileName}")
                    }
                    out.write(chunk, 0, read)
                }
            }
            Files2.atomicMove(tmp, target)
            return written
        } catch (t: Throwable) {
            runCatching { Files.deleteIfExists(tmp) }
            throw t
        }
    }

    private fun isExcluded(entryName: String, rules: ExtractRules?): Boolean {
        val excludes = rules?.exclude ?: return false
        val fileName = entryName.substringAfterLast('/')
        for (pattern in excludes) {
            if (pattern.isBlank()) continue
            val cleaned = pattern.trim().replace('\\', '/').trimEnd('/')
            if (cleaned.isEmpty()) continue
            val regex = Glob.compile(cleaned) ?: continue
            if (regex.matches(entryName)) return true
            // A pattern without a separator names a file, not a location: it excludes that
            // name at any depth (`*.sha1`, `*.git`).
            if (fileName != entryName && regex.matches(fileName)) return true
        }
        return false
    }

    /**
     * Minimal glob matcher for `extract.exclude` patterns.
     *
     * Supports `**` (any characters, including `/`), `*` (any characters but `/`), `?`
     * (one character but `/`). Any other character is literal. Patterns are compiled once and
     * cached — extraction iterates thousands of entries.
     */
    object Glob {

        private val cache = HashMap<String, Regex>()

        /** Compiled pattern, or `null` when the pattern cannot be turned into a regex. */
        fun compile(pattern: String): Regex? =
            cache.getOrPut(pattern) {
                val body = buildString {
                    var i = 0
                    while (i < pattern.length) {
                        val c = pattern[i]
                        when {
                            c == '*' && i + 1 < pattern.length && pattern[i + 1] == '*' -> {
                                // `**` swallows the following slash so `**/file` matches `file`.
                                if (i + 2 < pattern.length && pattern[i + 2] == '/') {
                                    append("(?:.*/)?")
                                    i += 3
                                } else {
                                    append(".*")
                                    i += 2
                                }
                            }
                            c == '*' -> {
                                append("[^/]*")
                                i++
                            }
                            c == '?' -> {
                                append("[^/]")
                                i++
                            }
                            else -> {
                                append(java.util.regex.Pattern.quote(c.toString()))
                                i++
                            }
                        }
                    }
                }
                runCatching { Regex("^$body$", RegexOption.IGNORE_CASE) }.getOrNull() ?: Regex("\$^")
            }

        /** Case-insensitive match, because `META-INF/` and `meta-inf/` mean the same thing. */
        fun matches(pattern: String, name: String): Boolean =
            compile(pattern)?.matches(name) ?: false
    }
}