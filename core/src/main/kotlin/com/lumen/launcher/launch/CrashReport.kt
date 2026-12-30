package com.lumen.launcher.launch

import com.lumen.launcher.util.AppPaths
import com.lumen.launcher.util.Platform
import com.lumen.launcher.util.RecoveryAction
import com.lumen.launcher.util.SensitiveDataRedactor
import com.lumen.launcher.version.BuildInfo
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

/**
 * A recognisable Minecraft crash signature.
 *
 * [displayName] is what the UI shows; the enum itself stays stable for machine use.
 */
enum class CrashKind(val displayName: String) {
    JAVA_VERSION("Несовместимая версия Java"),
    MOD_CONFLICT("Конфликт модов"),
    OUT_OF_MEMORY("Недостаточно памяти"),
    GRAPHICS_DRIVER("Проблема с драйвером графики"),
    MISSING_LIBRARY("Отсутствует библиотека"),
    CORRUPT_FILES("Повреждённые файлы"),
    UNKNOWN("Неизвестная ошибка"),
}

/**
 * What the launcher managed to learn from one crash, and the action that follows from it.
 *
 * [suspects] are mod file names (or ids) found in the stack trace, not guesses. The planner
 * turns them into a recovery action; the wizard can then bisect the remaining enabled mods if
 * the trace alone does not name a culprit.
 */
data class CrashAnalysis(
    val kind: CrashKind,
    val suspects: List<String> = emptyList(),
    val detail: String = "",
    val recovery: RecoveryAction = RecoveryAction.OpenLogs,
)

/** A fix the UI can offer as a button after a crash. */
sealed interface CrashFix {
    data class DisableMod(val fileName: String, val title: String) : CrashFix
    data class RaiseMemory(val fromMb: Int, val toMb: Int) : CrashFix
    data object VerifyIntegrity : CrashFix
    data object OpenLogs : CrashFix
    data object StartBisect : CrashFix
}

/**
 * Backend behind the crash viewer.
 *
 * All reads are bounded: a user can leave Minecraft running for a week and produce a
 * multi-gigabyte log, so [readTail] seeks to the end and scans backwards in 8 KiB chunks
 * instead of loading the file. Nothing from a crash log is ever executed or parsed as JSON.
 */
object CrashReport {

    private const val CHUNK_BYTES = 8 * 1024
    private const val MAX_SUPPORT_CHARS = 120_000
    private const val LAUNCHER_NAME = "Lumen Launcher"
    private const val LAUNCHER_VERSION = BuildInfo.APP_VERSION

    /** Signatures, in priority order: a mod can OOM while holding a bad LWJGL jar. */
    private val signatures: List<Pair<CrashKind, String>> = listOf(
        CrashKind.JAVA_VERSION to "UnsupportedClassVersionError",
        CrashKind.MOD_CONFLICT to "Missing or unsupported mandatory dependencies",
        CrashKind.MOD_CONFLICT to "Incompatible mod set",
        CrashKind.OUT_OF_MEMORY to "java.lang.OutOfMemoryError",
        CrashKind.GRAPHICS_DRIVER to "GLFW",
        CrashKind.GRAPHICS_DRIVER to "OpenGL",
        CrashKind.GRAPHICS_DRIVER to "Pixel format not accelerated",
        CrashKind.CORRUPT_FILES to "ZipException",
        CrashKind.MISSING_LIBRARY to "NoClassDefFoundError",
        CrashKind.MISSING_LIBRARY to "ClassNotFoundException",
    )

    /**
     * Signatures for the "вероятный виновник" search that are explicit about a mod file.
     * Only literal substrings, never regex over a log: a stack trace is untrusted text.
     */
    private val modFileTokens = listOf("mods/", "\\mods\\", ".jar", "Caused by:")

    /**
     * Analyse a crash report: classify it, find the most likely guilty mod, and pair the result
     * with a concrete [RecoveryAction].
     *
     * The culprit heuristic is deliberately conservative: a candidate is only reported when a
     * stack frame names a `.jar` inside `mods/` (or a `mods\` path on Windows). A bare class
     * name is not enough, because it comes from Minecraft itself on most crashes. When several
     * files appear, the one closest to the first `Caused by:` wins — that is the frame a
     * mod author reads as the origin.
     */
    fun analyze(file: Path): CrashAnalysis = analyzeText(readTail(file, 2_000).joinToString("\n"))

    /** Same as [analyze] for a log that is not on disk yet. */
    fun analyzeText(text: String): CrashAnalysis {
        val kind = classifyText(text)
        val suspects = suspectModFiles(text)
        val detail = when (kind) {
            CrashKind.JAVA_VERSION -> "Запуск требует другую версию Java — проверьте среду сборки."
            CrashKind.OUT_OF_MEMORY -> "Игре не хватило выделенной памяти."
            CrashKind.MOD_CONFLICT -> "Моды конфликтуют или не хватает обязательной зависимости."
            CrashKind.GRAPHICS_DRIVER -> "Ошибка OpenGL/Vulkan — пакет драйвера или бэкенд графики."
            CrashKind.CORRUPT_FILES -> "Файл игры повреждён или обрезан."
            CrashKind.MISSING_LIBRARY -> "Не найдена библиотека в дереве libraries."
            CrashKind.UNKNOWN -> "Причина не распознана по шаблонам — проверьте полный лог."
        }
        val recovery = when {
            suspects.isNotEmpty() -> RecoveryAction.OpenLogs
            kind == CrashKind.OUT_OF_MEMORY || kind == CrashKind.CORRUPT_FILES ||
                kind == CrashKind.JAVA_VERSION -> RecoveryAction.Retry
            else -> RecoveryAction.OpenLogs
        }
        return CrashAnalysis(kind, suspects, detail, recovery)
    }

    /**
     * Mod file names present in the log, nearest to the first cause first.
     *
     * Uses no regex over JSON and no file-system reads: it only inspects literal tokens in the
     * bounded log text, so a crafted stack trace cannot make it walk outside the instance.
     */
    fun suspectModFiles(text: String): List<String> {
        if (modFileTokens.none { text.contains(it, ignoreCase = true) }) return emptyList()
        val found = LinkedHashSet<String>()
        val lines = text.lineSequence()
        val causeIndex = lines.indexOfFirst { it.contains("Caused by:", ignoreCase = true) }
            .takeIf { it >= 0 }
        val ordered = if (causeIndex == null) lines else
            lines.take(causeIndex + 40) + lines.drop(causeIndex)
        for (line in ordered) {
            // Tokenise on the two separators and quotes so a path like
            // `C:\...\mods\jei.jar` yields `jei.jar` rather than the whole disk path.
            val clear = line.replace('\\', '/').replace('"', ' ').replace('\'', ' ')
            var cursor = 0
            while (cursor < clear.length) {
                val at = clear.indexOf("mods/", cursor)
                if (at < 0) break
                val start = at + "mods/".length
                val end = clear.indexOfAny(charArrayOf(' ', ')', ',', ':', ']'), start)
                    .takeIf { it >= 0 } ?: clear.length
                val name = clear.substring(start, end).trim('/')
                if (name.endsWith(".jar", ignoreCase = true) && name.length > ".jar".length) {
                    found.add(name)
                }
                cursor = start + 1
            }
        }
        return found.take(5).toList()
    }

    /**
     * Newest crash report under `instanceGameDir/crash-reports`, falling back to
     * `instanceGameDir/logs/latest.log`.
     */
    fun latestCrash(instanceGameDir: Path): Path? {
        val dir = instanceGameDir.resolve("crash-reports")
        val report = if (Files.isDirectory(dir)) {
            Files.list(dir).use { stream ->
                stream.filter { Files.isRegularFile(it) && it.fileName.toString().endsWith(".txt", true) }
                    .max(Comparator.comparingLong { p -> p.toFile().lastModified() })
                    .orElse(null)
            }
        } else null
        if (report != null) return report

        val fallback = instanceGameDir.resolve("logs").resolve("latest.log")
        if (Files.isRegularFile(fallback)) return fallback
        val global = AppPaths.logs.resolve("latest.log")
        return global.takeIf(Files::isRegularFile)
    }

    /**
     * The last [maxLines] lines of [file], in their original order.
     *
     * Splits on both `\n` and CRLF. Handles a final line without a newline. The returned
     * strings never include the terminator.
     */
    fun readTail(file: Path, maxLines: Int = 400): List<String> {
        if (maxLines <= 0 || !Files.isRegularFile(file)) return emptyList()
        val result = ArrayDeque<String>()
        val carry = StringBuilder()
        var remaining = maxLines

        RandomAccessFile(file.toFile(), "r").use { raf ->
            var position = raf.length()
            val buffer = ByteArray(CHUNK_BYTES)
            while (position > 0 && remaining > 0) {
                val readSize = minOf(CHUNK_BYTES.toLong(), position).toInt()
                position -= readSize
                raf.seek(position)
                raf.readFully(buffer, 0, readSize)
                val chunk = String(buffer, 0, readSize, StandardCharsets.UTF_8)
                // A chunk boundary can split a UTF-8 sequence; decoding errors replace it with
                // U+FFFD, which is harmless in a crash viewer.
                val parts = chunk.split('\n')
                for (index in parts.indices.reversed()) {
                    val piece = parts[index]
                    if (index != 0) {
                        val line = (piece + carry.toString()).trimEnd('\r')
                        carry.setLength(0)
                        if (remaining > 0) {
                            result.addFirst(line)
                            remaining--
                        }
                    } else {
                        carry.insert(0, piece)
                    }
                }
            }
        }
        if (remaining > 0 && carry.isNotEmpty()) {
            result.addFirst(carry.toString().trimEnd('\r'))
        }
        return result.toList()
    }

    /**
     * Classify a crash log by signature.
     *
     * Case-insensitive substring search, no regex and no structured parsing: Minecraft crash
     * reports are free-form text and the signatures are stable literal strings.
     */
    fun classify(file: Path): CrashKind {
        val content = readTail(file, 2_000).joinToString("\n")
        return classifyText(content)
    }

    /** Classify raw log text — useful for a log that is not on disk yet. */
    fun classifyText(text: String): CrashKind {
        val lower = text.lowercase()
        return signatures.firstOrNull { lower.contains(it.second.lowercase()) }?.first ?: CrashKind.UNKNOWN
    }

    /**
     * Text for the "Скопировать для поддержки" button.
     *
     * Includes a short environment header and the log tail, capped at [maxChars] characters
     * so it can be pasted into a Discord message or a GitHub issue without hitting limits.
     */
    fun supportBundle(file: Path, maxChars: Int = MAX_SUPPORT_CHARS): String {
        val kind = classify(file)
        val javaVersion = System.getProperty("java.version") ?: "неизвестна"
        val header = buildString {
            append(LAUNCHER_NAME).append(' ').append(LAUNCHER_VERSION).append('\n')
            append("ОС: ").append(Platform.osName).append(' ').append(System.getProperty("os.version") ?: "")
                .append(" (").append(Platform.mojangArch).append(")\n")
            append("Java: ").append(javaVersion).append('\n')
            append("Тип ошибки: ").append(kind.displayName).append('\n')
            append("Файл: ").append(file.fileName).append('\n')
            appendLine()
            appendLine("--- Последние строки лога ---")
        }
        val budget = (maxChars - header.length).coerceAtLeast(0)
        if (budget == 0) return header.take(maxChars.coerceAtLeast(0))

        val lines = readTail(file, 400)
        val body = StringBuilder()
        for (line in lines.asReversed()) {
            if (body.isEmpty()) {
                if (line.length > budget) {
                    body.append(line.take(budget))
                    break
                }
                body.append(line).append('\n')
            } else if (body.length + line.length + 1 > budget) {
                break
            } else {
                body.append(line).append('\n')
            }
        }
        return SensitiveDataRedactor.redact((header + body.toString())).take(maxChars.coerceAtLeast(0))
    }

    /** Same as [supportBundle] for a log that is already in memory (e.g. the live ring buffer). */
    fun supportBundleFromText(lines: List<String>, kind: CrashKind, maxChars: Int = MAX_SUPPORT_CHARS): String {
        val javaVersion = System.getProperty("java.version") ?: "неизвестна"
        val header = buildString {
            append(LAUNCHER_NAME).append(' ').append(LAUNCHER_VERSION).append('\n')
            append("ОС: ").append(Platform.osName).append('\n')
            append("Java: ").append(javaVersion).append('\n')
            append("Тип ошибки: ").append(kind.displayName).append('\n')
            appendLine()
        }
        var body = SensitiveDataRedactor.redact(lines.joinToString("\n"))
        val budget = maxChars - header.length
        if (budget <= 0) return header.take(maxChars.coerceAtLeast(0))
        if (body.length > budget) body = body.takeLast(budget)
        return SensitiveDataRedactor.redact(header + body).take(maxChars.coerceAtLeast(0))
    }
}
