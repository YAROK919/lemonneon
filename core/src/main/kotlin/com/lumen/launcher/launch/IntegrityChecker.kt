package com.lumen.launcher.launch

import com.lumen.launcher.util.Files2
import com.lumen.launcher.util.Hashes
import com.lumen.launcher.util.Log
import java.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Проверка целостности установленных файлов инстанса.
 *
 * Идея простая и жёсткая: у каждого установленного файла есть ожидаемый SHA-1 из каталога.
 * Если хэш не совпал — файл битый; если файла нет — он отсутствует. Оба случая попадают в отчёт и
 * превращаются в предложение перекачать именно эти файлы, а не «переустановить всё».
 */
object IntegrityChecker {

    private val log = Log.get("IntegrityChecker")

    /** Один файл, который нужно перекачать. */
    data class Broken(
        val path: Path,
        val expectedSha1: String,
        val actualSha1: String?,
        val missing: Boolean,
    )

    /** Результат проверки набора файлов. */
    data class Report(
        val checked: Int,
        val broken: List<Broken>,
    ) {
        val ok: Boolean get() = broken.isEmpty()
    }

    /**
     * Пересчитать SHA-1 для каждого файла и вернуть только расхождения.
     *
     * Файлы с неизвестным ожидаемым хэшем не проверяются: подделать их нельзя, но и asserting
     * целостность без эталона было бы обманом. Проверка идёт на IO-диспетчере и не бросает
     * исключение из-за одного недоступного файла — он становится записью `missing`.
     */
    suspend fun verify(
        files: List<Pair<Path, String?>>,
    ): Report = withContext(Dispatchers.IO) {
        val broken = mutableListOf<Broken>()
        var checked = 0
        for ((path, expected) in files) {
            val sha1 = expected?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            checked++
            try {
                if (!Files2.isFile(path)) {
                    broken += Broken(path, sha1, null, missing = true)
                    continue
                }
                val actual = Hashes.sha1(path)
                if (!actual.equals(sha1, ignoreCase = true)) {
                    broken += Broken(path, sha1, actual, missing = false)
                }
            } catch (t: Throwable) {
                log.warn("Не удалось проверить {}: {}", path, t.message)
                broken += Broken(path, sha1, null, missing = false)
            }
        }
        Report(checked, broken)
    }
}
