package com.lumen.launcher.loaders

import com.lumen.launcher.util.ErrorCode
import com.lumen.launcher.util.Files2
import com.lumen.launcher.util.lumenError
import java.io.IOException
import java.nio.file.Path

/**
 * Runs a loader installer's *processor* — a small Java program the loader itself ships —
 * in a child JVM.
 *
 * The project's security rule is exact: downloaded code must never run inside the launcher
 * process, and the only downloaded code allowed to run at all is the game's own processors.
 * They therefore run:
 *  - in a **separate JVM** (`ProcessBuilder`, never in-process classloading),
 *  - with `-Djava.io.tmpdir` and the working directory pointed at a **restricted sandbox**
 *    directory that is wiped after the run,
 *  - with a bounded heap and no inherited `JAVA_TOOL_OPTIONS` surprises,
 *  - with output captured to a log file that is surfaced on failure.
 */
class ProcessorRunner(private val sandboxRoot: Path) {

    /** One processor invocation, already fully resolved to absolute paths. */
    data class Invocation(
        val mainClass: String,
        val classpath: List<Path>,
        val arguments: List<String>,
        val label: String,
    )

    data class Result(val exitCode: Int, val output: String) {
        val ok: Boolean get() = exitCode == 0
    }

    /**
     * Execute [invocation] with [javaExecutable].
     *
     * Throws [com.lumen.launcher.util.LumenException] with `PROCESS_FAILED` when the child
     * exits non-zero, including the last lines of its output in the technical detail.
     */
    fun run(javaExecutable: Path, invocation: Invocation, maxHeapMb: Int = 1024): Result {
        if (!Files2.isFile(javaExecutable)) {
            throw lumenError(
                ErrorCode.JAVA_MISSING,
                "Для установки загрузчика нужна Java. Установите её и повторите.",
                com.lumen.launcher.util.RecoveryAction.InstallJava,
            )
        }
        val sandbox = Files2.ensureDir(sandboxRoot.resolve("processor-${sanitize(invocation.label)}"))
        val tempDir = Files2.ensureDir(sandbox.resolve("tmp"))

        val command = buildList {
            add(javaExecutable.toString())
            add("-Xmx${maxHeapMb}M")
            add("-Djava.io.tmpdir=$tempDir")
            add("-Dfile.encoding=UTF-8")
            add("-cp")
            add(invocation.classpath.joinToString(java.io.File.pathSeparator) { it.toString() })
            add(invocation.mainClass)
            addAll(invocation.arguments)
        }

        val logFile = sandbox.resolve("processor.log")
        val process = try {
            ProcessBuilder(command)
                .directory(sandbox.toFile())
                .redirectErrorStream(true)
                .redirectOutput(logFile.toFile())
                .also { it.environment()["JAVA_TOOL_OPTIONS"] = "" }
                .start()
        } catch (e: IOException) {
            throw lumenError(
                ErrorCode.PROCESS_FAILED,
                "Не удалось запустить обработчик загрузчика: ${invocation.label}.",
                com.lumen.launcher.util.RecoveryAction.OpenLogs,
                e,
            )
        }

        val finished = process.waitFor(10, java.util.concurrent.TimeUnit.MINUTES)
        if (!finished) {
            process.destroyForcibly()
            throw lumenError(
                ErrorCode.PROCESS_FAILED,
                "Обработчик загрузчика ${invocation.label} не завершился за 10 минут.",
                com.lumen.launcher.util.RecoveryAction.OpenLogs,
            )
        }

        val output = runCatching {
            logFile.toFile().readText().takeLast(8_000)
        }.getOrDefault("")
        Files2.deleteRecursively(sandbox)

        if (process.exitValue() != 0) {
            throw com.lumen.launcher.util.LumenException(
                code = ErrorCode.PROCESS_FAILED,
                userMessage = "Установка загрузчика прервалась на шаге «${invocation.label}».",
                action = com.lumen.launcher.util.RecoveryAction.Retry,
                technicalDetail = output,
            )
        }
        return Result(process.exitValue(), output)
    }

    private fun sanitize(label: String): String =
        label.map { if (it.isLetterOrDigit() || it == '-' || it == '_') it else '_' }.joinToString("").take(40)
}