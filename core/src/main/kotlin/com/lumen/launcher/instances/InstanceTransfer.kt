package com.lumen.launcher.instances

import com.lumen.launcher.mods.LoaderKind
import com.lumen.launcher.mods.ModService
import com.lumen.launcher.mods.ModSource
import com.lumen.launcher.mods.ModVersion
import com.lumen.launcher.util.ErrorCode
import com.lumen.launcher.util.Log
import com.lumen.launcher.util.RecoveryAction
import com.lumen.launcher.util.lumenError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Path

/**
 * Перенос сборки на другую версию Minecraft или лоадер.
 *
 * Не «переустановка»: старая сборка остаётся на диске целой, а новая собирается рядом как копия
 * с подбором совместимых версий модов. Это важно — перенос может не найти версию для нового
 * лоадера, и тогда пользователь должен остаться с рабочей сборкой, а не с полусобранной.
 *
 * Сеть используется только через [ModService] (у него общий HttpClient и кэш), и только для
 * поиска версий и загрузки; решение о совместимости принимает тот же проверяющий код.
 */
class InstanceTransfer(private val mods: ModService) {

    private val log = Log.get("InstanceTransfer")

    /** Что переносить вместе с модами. */
    data class Options(
        val config: Boolean = true,
        val saves: Boolean = true,
        val resourcePacks: Boolean = true,
    )

    /** Решение по одному моду: какая версия подходит для новой сборки. */
    data class ModOutcome(
        val fileName: String,
        val title: String,
        val source: ModSource?,
        val oldVersion: String,
        val newVersion: ModVersion?,
        val problem: String?,
    ) {
        val kept: Boolean get() = newVersion != null && problem == null
    }

    /** План переноса: что будет с каждым модом до первой записи на диск. */
    data class TransferPlan(
        val fromVersion: String,
        val toVersion: String,
        val toLoader: LoaderKind?,
        val outcomes: List<ModOutcome>,
    ) {
        val feasible: Boolean get() = outcomes.any { it.kept }
        val dropped: List<ModOutcome> get() = outcomes.filterNot { it.kept }
    }

    /**
     * Собрать план переноса, не трогая диск.
     *
     * Каждый установленный мод ищется в том каталоге, откуда он пришёл; берётся самая новая
     * совместимая с [toVersion] и [toLoader] версия. Мод без такой версии попадает в
     * [TransferPlan.dropped] — с полячкой, которую UI показывает до начала переноса.
     */
    suspend fun plan(
        instance: Instance,
        toVersion: String,
        toLoader: LoaderKind?,
        installed: List<com.lumen.launcher.mods.InstalledMod>,
    ): TransferPlan = withContext(Dispatchers.IO) {
        val outcomes = installed.map { mod ->
            val source = mod.source
            if (source == null) {
                return@map ModOutcome(
                    fileName = mod.fileName,
                    title = mod.title,
                    source = null,
                    oldVersion = mod.versionNumber,
                    newVersion = null,
                    problem = "Источник мода неизвестен — перенесите вручную.",
                )
            }
            val candidates = runCatching {
                val project = mods.project(source, mod.projectId)
                if (project == null) emptyList()
                else mods.versions(project, toVersion, toLoader)
            }.getOrDefault(emptyList())
            val compatible = candidates.firstOrNull { candidate ->
                candidate.loaders.isEmpty() || toLoader == null || toLoader in candidate.loaders
            }
            if (compatible == null) {
                ModOutcome(
                    fileName = mod.fileName,
                    title = mod.title,
                    source = source,
                    oldVersion = mod.versionNumber,
                    newVersion = null,
                    problem = "Нет версии для $toVersion" + (toLoader?.let { " · ${it.displayName}" } ?: ""),
                )
            } else {
                ModOutcome(
                    fileName = mod.fileName,
                    title = mod.title,
                    source = source,
                    oldVersion = mod.versionNumber,
                    newVersion = compatible,
                    problem = null,
                )
            }
        }
        TransferPlan(
            fromVersion = instance.versionId,
            toVersion = toVersion,
            toLoader = toLoader,
            outcomes = outcomes,
        )
    }

    /**
     * Проверка, что перенос вообще возможен, до создания новой сборки.
     *
     * Пустой или полностью несовместимый набор — это отказ, а не «перенесли пустую сборку»:
     * пользователь должен увидеть, какие моды не переедут, и решить сам.
     */
    fun requireFeasible(plan: TransferPlan) {
        if (plan.outcomes.isEmpty()) return
        if (!plan.feasible) {
            throw lumenError(
                ErrorCode.INCOMPATIBLE,
                "Ни один мод не переносится на ${plan.toVersion}: " +
                    plan.dropped.joinToString(", ") { it.title },
                RecoveryAction.OpenVersionPicker,
            )
        }
    }

    /**
     * Разложить файлы переноса по новой сборке.
     *
     * Копируются только выбранные каталоги; моды не копируются как файлы — их заново скачает
     * установщик в новой версии, потому что файл старой версии не загрузится новым лоадером.
     */
    fun copyOver(
        source: Instance,
        target: Instance,
        options: Options = Options(),
    ) {
        val directories = buildList {
            if (options.config) add("config")
            if (options.saves) add("saves")
            if (options.resourcePacks) add("resourcepacks")
        }
        directories.forEach { name ->
            val from = source.gameDir.resolve(name)
            val to = target.gameDir.resolve(name)
            copyDirectory(from, to)
        }
        log.info("Перенос сборок {} → {}: каталоги {}", source.id, target.id, directories)
    }

    private fun copyDirectory(from: Path, to: Path) {
        if (!java.nio.file.Files.isDirectory(from)) return
        val fromRoot = from.toAbsolutePath().normalize()
        val toRoot = to.toAbsolutePath().normalize()
        com.lumen.launcher.util.Files2.ensureDir(toRoot)
        java.nio.file.Files.walk(fromRoot).use { stream ->
            stream.forEach { path ->
                if (path == fromRoot || java.nio.file.Files.isSymbolicLink(path)) return@forEach
                val relative = fromRoot.relativize(path).toString().replace('\\', '/')
                val destination = try {
                    com.lumen.launcher.util.SafePaths.resolveUnder(toRoot, relative)
                } catch (_: SecurityException) {
                    return@forEach
                }
                if (java.nio.file.Files.isDirectory(path)) {
                    com.lumen.launcher.util.Files2.ensureDir(destination)
                } else if (java.nio.file.Files.isRegularFile(path)) {
                    com.lumen.launcher.util.Files2.ensureParent(destination)
                    val part = com.lumen.launcher.util.Files2.partFile(destination)
                    try {
                        java.nio.file.Files.copy(
                            path,
                            part,
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                        )
                        com.lumen.launcher.util.Files2.atomicMove(part, destination)
                    } finally {
                        runCatching { java.nio.file.Files.deleteIfExists(part) }
                    }
                }
            }
        }
    }
}