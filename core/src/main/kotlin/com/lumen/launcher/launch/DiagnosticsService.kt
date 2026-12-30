package com.lumen.launcher.launch

import com.lumen.launcher.db.Db
import com.lumen.launcher.db.LaunchRun
import com.lumen.launcher.db.Queries
import com.lumen.launcher.downloader.DownloadRequest
import com.lumen.launcher.downloader.DownloadState
import com.lumen.launcher.downloader.Downloader
import com.lumen.launcher.mods.ModVersion
import com.lumen.launcher.util.Log
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.Dispatchers
import java.nio.file.Path

/** Что нужно centres задач и мастеру, чтобы перекачать один сломанный файл. */
data class RedownloadTarget(
    val file: Path,
    val version: ModVersion,
)

/**
 * Сервис диагностики — точка входа из UI.
 *
 * Объединяет разбор отчёта, проверку целостности, историю запусков и перекачку битых файлов.
 * Ничего не висит на Ktor напрямую: скачивание идёт через общий [Downloader], а запись — через
 * общий [Db], так что инварианты «один HTTP-клиент» и «вся запись в SQLite через одно
 * соединение» остаются нетронутыми.
 */
class DiagnosticsService(
    private val db: Db,
    private val downloader: Downloader,
) {
    private val log = Log.get("DiagnosticsService")

    /** Последний отчёт и план мер: что показать пользователю после краша. */
    fun analyze(gameDir: Path, knownMods: List<String>, memoryMb: Int, totalMemoryMb: Int = 0): CrashFixPlan? {
        val report = CrashReport.latestCrash(gameDir) ?: return null
        val analysis = CrashReport.analyze(report)
        val fixes = CrashFixPlanner.plan(
            analysis = analysis,
            knownMods = knownMods,
            currentMemoryMb = memoryMb,
            totalMemoryMb = totalMemoryMb,
            bisectAvailable = knownMods.size >= 2,
        )
        return CrashFixPlan(analysis, fixes, report)
    }

    /** Записать завершённый запуск в историю. */
    fun recordLaunch(run: LaunchRun): Long = runCatching {
        Queries.insertLaunchRun(db, run)
    }.onFailure { log.warn("Не удалось записать историю запуска: {}", it.message) }.getOrDefault(0L)

    /** История запусков для сборки (или всех сборок). */
    fun history(instanceId: Long? = null): List<LaunchRun> = runCatching {
        Queries.loadLaunchRuns(db, instanceId)
    }.onFailure { log.warn("Не удалось прочитать историю запусков: {}", it.message) }.getOrDefault(emptyList())

    /** Sum recorded session durations across all launches or one instance. */
    fun totalPlaytimeMs(instanceId: Long? = null): Long = runCatching {
        Queries.totalPlaytimeMs(db, instanceId)
    }.onFailure { log.warn("Не удалось посчитать игровое время: {}", it.message) }.getOrDefault(0L)

    /** Задачи центра: установки и обновления с ошибками по файлам. */
    fun tasks(): List<com.lumen.launcher.db.TaskRecord> = runCatching {
        Queries.loadTasks(db)
    }.onFailure { log.warn("Не удалось прочитать центр задач: {}", it.message) }.getOrDefault(emptyList())

    /**
     * Перекачать один битый файл по уже известной версии каталога.
     *
     * [target] содержит ожидаемый SHA-1; [Downloader] сам проверит хэш и положит файл на место
     * только после совпадения. Ошибки по файлам попадают в центр задач с именем файла.
     */
    fun redownload(target: RedownloadTarget): Flow<DownloadState> = channelFlow {
        val request = DownloadRequest(
            url = target.version.downloadUrl,
            target = target.file,
            sha1 = target.version.sha1,
            size = target.version.fileSize.takeIf { it > 0 },
            label = target.file.fileName.toString(),
        )
        downloader.download(request).collect { send(it) }
    }.flowOn(Dispatchers.IO)
}

/** Разбор краша вместе с таблицей предлагаемых мер. */
data class CrashFixPlan(
    val analysis: CrashAnalysis,
    val fixes: List<CrashFix>,
    val report: Path,
)
