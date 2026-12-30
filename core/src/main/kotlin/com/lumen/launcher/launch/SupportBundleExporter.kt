package com.lumen.launcher.launch

import com.lumen.launcher.db.LaunchRun
import com.lumen.launcher.instances.Instance
import com.lumen.launcher.instances.ocMemoryTotalMb
import com.lumen.launcher.util.AppPaths
import com.lumen.launcher.util.Files2
import com.lumen.launcher.util.Platform
import com.lumen.launcher.util.SensitiveDataRedactor
import com.lumen.launcher.version.BuildInfo
import java.io.BufferedOutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Builds an atomic, privacy-safe Support Bundle ZIP for beta testers to attach to bug reports.
 *
 * Includes:
 * - `system-summary.txt` (Windows version, physical RAM, launcher version/commit, Java version,
 *   active instance summary, recent launch exit codes)
 * - sanitized `logs/lumen.log` and `logs/errors.log`
 * - latest sanitized crash report (and latest game log, if present)
 *
 * Never includes `credentials.bin`, `lumen.db`, `.key` files, tokens, or unmasked Windows usernames.
 */
object SupportBundleExporter {

    private const val MAX_LOG_BYTES = 256 * 1024

    data class BundleInput(
        val logsDir: Path = AppPaths.logs,
        val runtimeDir: Path = AppPaths.runtime,
        val crashReportsDir: Path = AppPaths.crashReports,
        val selectedInstance: Instance? = null,
        val recentRuns: List<LaunchRun> = emptyList(),
        val memoryRange: IntRange? = null,
        val extraSecrets: Collection<String> = emptyList(),
    )

    /** Suggested filename such as `lumen-support-20261226-193000.zip`. */
    fun defaultFileName(now: Instant = Instant.now()): String {
        val stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
            .withZone(ZoneOffset.UTC)
            .format(now)
        return "lumen-support-$stamp.zip"
    }

    /** Suggested plain-text filename for Lumen Cloud ticket attachments. */
    fun defaultTextReportFileName(now: Instant = Instant.now()): String {
        val stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
            .withZone(ZoneOffset.UTC)
            .format(now)
        return "lumen-support-$stamp.txt"
    }

    /**
     * Build a redacted plain-text support report suitable for ticket attachments.
     *
     * Truncates cleanly on a UTF-8 character boundary to stay comfortably under Lumen Cloud's
     * 200 KiB attachment limit.
     */
    fun buildRedactedTextReport(
        input: BundleInput = BundleInput(),
        maxBytes: Int = 185 * 1024,
    ): String {
        val raw = buildString {
            appendLine(buildSummary(input))
            val latestCrash = findLatestCrash(input)
            if (latestCrash != null) {
                val content = runCatching { readTailBytesUtf8(latestCrash, 80 * 1024) }.getOrNull()
                if (!content.isNullOrBlank()) {
                    appendLine()
                    appendLine("=== Latest Crash Report (${latestCrash.fileName}) ===")
                    appendLine(content)
                }
            }
            val errorsLog = input.logsDir.resolve("errors.log")
            if (Files.isRegularFile(errorsLog)) {
                val content = runCatching { readTailBytesUtf8(errorsLog, 40 * 1024) }.getOrNull()
                if (!content.isNullOrBlank()) {
                    appendLine()
                    appendLine("=== Launcher errors.log ===")
                    appendLine(content)
                }
            }
            val gameLog = findLatestGameLog(input.selectedInstance)
            if (gameLog != null && gameLog != latestCrash) {
                val content = runCatching { readTailBytesUtf8(gameLog, 40 * 1024) }.getOrNull()
                if (!content.isNullOrBlank()) {
                    appendLine()
                    appendLine("=== Game Log (${gameLog.fileName}) ===")
                    appendLine(content)
                }
            } else {
                val lumenLog = input.logsDir.resolve("lumen.log")
                if (Files.isRegularFile(lumenLog)) {
                    val content = runCatching { readTailBytesUtf8(lumenLog, 20 * 1024) }.getOrNull()
                    if (!content.isNullOrBlank()) {
                        appendLine()
                        appendLine("=== Launcher lumen.log ===")
                        appendLine(content)
                    }
                }
            }
        }
        val redacted = SensitiveDataRedactor.redact(raw, extraSecrets = input.extraSecrets)
        return truncateUtf8(redacted, maxBytes)
    }

    /**
     * Extract and redact the latest crash report (or game/error log tail) for AI analysis.
     *
     * Preserves both the header summary and the trailing root cause stacktrace when clipping to
     * [maxChars] so the assistant sees the Minecraft error banner as well as `Caused by:`.
     */
    fun readLatestRedactedCrashSnippet(
        input: BundleInput = BundleInput(),
        fallbackLogTail: String? = null,
        maxChars: Int = 5500,
    ): String? {
        val raw = run {
            val latestCrash = findLatestCrash(input)
            val fromCrash = latestCrash?.let {
                runCatching { readTailBytesUtf8(it, 24 * 1024) }.getOrNull()
            }?.takeIf { it.isNotBlank() }
            if (fromCrash != null) return@run fromCrash

            val fromFallback = fallbackLogTail?.takeIf { it.isNotBlank() }
            if (fromFallback != null) return@run fromFallback

            val latestGameLog = findLatestGameLog(input.selectedInstance)
            val fromGameLog = latestGameLog?.let {
                runCatching { readTailBytesUtf8(it, 16 * 1024) }.getOrNull()
            }?.takeIf { it.isNotBlank() }
            if (fromGameLog != null) return@run fromGameLog

            val errorsLog = input.logsDir.resolve("errors.log")
            if (Files.isRegularFile(errorsLog)) {
                return@run runCatching { readTailBytesUtf8(errorsLog, 12 * 1024) }.getOrNull()
                    ?.takeIf { it.isNotBlank() }
            }
            null
        } ?: return null

        val redacted = SensitiveDataRedactor.redact(raw, extraSecrets = input.extraSecrets).trim()
        if (redacted.isEmpty()) return null
        if (redacted.length <= maxChars) return redacted
        val marker = "\n... [truncated] ...\n"
        val headLen = 1800.coerceAtMost(maxChars / 2)
        val tailLen = (maxChars - headLen - marker.length).coerceAtLeast(0)
        return redacted.take(headLen) + marker + redacted.takeLast(tailLen)
    }

    internal fun truncateUtf8(text: String, maxBytes: Int): String {
        if (maxBytes <= 0) return ""
        val bytes = text.toByteArray(StandardCharsets.UTF_8)
        if (bytes.size <= maxBytes) return text
        val marker = "\n... [truncated] ..."
        val markerBytes = marker.toByteArray(StandardCharsets.UTF_8)
        val budget = (maxBytes - markerBytes.size).coerceAtLeast(0)
        var used = 0
        var endIndex = 0
        var i = 0
        while (i < text.length) {
            val codePoint = text.codePointAt(i)
            val charCount = Character.charCount(codePoint)
            val cpBytes = when {
                codePoint <= 0x7F -> 1
                codePoint <= 0x7FF -> 2
                codePoint <= 0xFFFF -> 3
                else -> 4
            }
            if (used + cpBytes > budget) break
            used += cpBytes
            i += charCount
            endIndex = i
        }
        return text.substring(0, endIndex) + marker
    }

    /**
     * Write the ZIP archive atomically to [target] via `*.part` + [Files2.atomicMove].
     * Returns [target] on success.
     */
    fun export(target: Path, input: BundleInput = BundleInput()): Path {
        Files2.ensureParent(target)
        val part = Files2.partFile(target)
        try {
            ZipOutputStream(BufferedOutputStream(Files.newOutputStream(part))).use { zip ->
                writeRedactedEntry(zip, "system-summary.txt", buildSummary(input), input.extraSecrets)

                addLogTailIfPresent(zip, "logs/lumen.log", input.logsDir.resolve("lumen.log"), input.extraSecrets)
                addLogTailIfPresent(zip, "logs/errors.log", input.logsDir.resolve("errors.log"), input.extraSecrets)

                val latestCrash = findLatestCrash(input)
                if (latestCrash != null) {
                    val safeName = latestCrash.fileName.toString().replace('/', '_').replace('\\', '_')
                    addLogTailIfPresent(zip, "crash-report/$safeName", latestCrash, input.extraSecrets)
                }

                val latestGameLog = findLatestGameLog(input.selectedInstance)
                if (latestGameLog != null && latestGameLog != latestCrash) {
                    val safeName = latestGameLog.fileName.toString().replace('/', '_').replace('\\', '_')
                    addLogTailIfPresent(zip, "logs/game-$safeName", latestGameLog, input.extraSecrets)
                }
            }
            Files2.atomicMove(part, target)
            return target
        } catch (t: Throwable) {
            runCatching { Files.deleteIfExists(part) }
            throw t
        }
    }

    internal fun buildSummary(input: BundleInput): String {
        val totalRamMb = ocMemoryTotalMb()
        val managedJavas = if (Files.isDirectory(input.runtimeDir)) {
            Files2.listDir(input.runtimeDir)
                .filter { Files.isDirectory(it) }
                .map { it.fileName.toString() }
                .sorted()
        } else {
            emptyList()
        }

        return buildString {
            appendLine("=== Lumen Launcher Support Summary ===")
            appendLine("Generated (UTC): ${Instant.now()}")
            appendLine("Launcher Version: ${BuildInfo.APP_VERSION} (file ${BuildInfo.FILE_VERSION})")
            appendLine("Build Commit: ${BuildInfo.COMMIT}")
            appendLine("Build Date: ${BuildInfo.BUILD_DATE}")
            appendLine()
            appendLine("=== System ===")
            appendLine("OS: ${Platform.osName} ${System.getProperty("os.version") ?: ""} (${Platform.osArch})")
            appendLine("Physical RAM: ${if (totalRamMb > 0) "$totalRamMb MB" else "unknown"}")
            input.memoryRange?.let { range ->
                appendLine("Allowed Game RAM Range: ${range.first}..${range.last} MB")
            }
            appendLine("Launcher JVM: ${System.getProperty("java.version") ?: "unknown"} (${System.getProperty("java.vendor") ?: "unknown"})")
            appendLine("Managed Java Runtimes: ${if (managedJavas.isEmpty()) "none installed yet" else managedJavas.joinToString(", ")}")
            appendLine()
            appendLine("=== Selected Instance ===")
            val instance = input.selectedInstance
            if (instance == null) {
                appendLine("None")
            } else {
                appendLine("Name: ${instance.name}")
                appendLine("Version: ${instance.versionId} (game=${instance.gameVersion})")
                appendLine("Loader: ${instance.loaderKind?.displayName ?: "Vanilla"} ${instance.loaderVersion.orEmpty()}".trim())
                appendLine("Allocated RAM: ${instance.memoryMb} MB")
                appendLine("Game Dir: ${instance.gameDir}")
            }
            appendLine()
            appendLine("=== Recent Launches (${input.recentRuns.size}) ===")
            if (input.recentRuns.isEmpty()) {
                appendLine("No recorded launches.")
            } else {
                input.recentRuns.take(10).forEach { run ->
                    appendLine(
                        "- ${run.instanceName} | ${run.versionId} | loader=${run.loaderKind ?: "vanilla"} | " +
                            "exit=${run.exitCode} | duration=${run.durationMs}ms | log=${run.logPath ?: "-"}",
                    )
                }
            }
        }
    }

    private fun findLatestCrash(input: BundleInput): Path? {
        val instanceCrash = input.selectedInstance?.gameDir?.let { CrashReport.latestCrash(it) }
        if (instanceCrash != null && Files.isRegularFile(instanceCrash)) return instanceCrash
        if (Files.isDirectory(input.crashReportsDir)) {
            return Files.list(input.crashReportsDir).use { stream ->
                stream.filter { Files.isRegularFile(it) }
                    .max(Comparator.comparingLong { it.toFile().lastModified() })
                    .orElse(null)
            }
        }
        return null
    }

    private fun findLatestGameLog(instance: Instance?): Path? {
        val logsDir = instance?.gameDir?.resolve("logs") ?: return null
        if (!Files.isDirectory(logsDir)) return null
        val latest = logsDir.resolve("latest.log")
        if (Files.isRegularFile(latest)) return latest
        return Files.list(logsDir).use { stream ->
            stream.filter { Files.isRegularFile(it) && it.fileName.toString().endsWith(".log", ignoreCase = true) }
                .max(Comparator.comparingLong { it.toFile().lastModified() })
                .orElse(null)
        }
    }

    private fun addLogTailIfPresent(
        zip: ZipOutputStream,
        entryName: String,
        source: Path,
        extraSecrets: Collection<String>,
    ) {
        if (!Files.isRegularFile(source)) return
        val content = runCatching { readTailBytesUtf8(source, MAX_LOG_BYTES) }.getOrNull() ?: return
        writeRedactedEntry(zip, entryName, content, extraSecrets)
    }

    private fun writeRedactedEntry(
        zip: ZipOutputStream,
        entryName: String,
        rawText: String,
        extraSecrets: Collection<String>,
    ) {
        val redacted = SensitiveDataRedactor.redact(rawText, extraSecrets = extraSecrets)
        zip.putNextEntry(ZipEntry(entryName))
        zip.write(redacted.toByteArray(StandardCharsets.UTF_8))
        zip.closeEntry()
    }

    private fun readTailBytesUtf8(file: Path, maxBytes: Int): String {
        val size = Files.size(file)
        if (size <= maxBytes) {
            return Files.readString(file, StandardCharsets.UTF_8)
        }
        java.io.RandomAccessFile(file.toFile(), "r").use { raf ->
            raf.seek(size - maxBytes)
            val bytes = ByteArray(maxBytes)
            raf.readFully(bytes)
            return "... (truncated to last ${maxBytes / 1024} KiB) ...\n" +
                String(bytes, StandardCharsets.UTF_8)
        }
    }
}
