package com.lumen.launcher.launch

/**
 * Планировщик мер после краша.
 *
 * Причина ошибки и список подозреваемых модов сами по себе не помогают: пользователю нужна
 * кнопка, которая что-то меняет. Планировщик превращает [CrashAnalysis] в набор [CrashFix]
 * детерминированно, без сети и без побочных эффектов, поэтому его можно тестировать на
 * текстовых фикстурах и показывать одинаково в баннере и в окне отчёта.
 *
 * Приоритет: сначала конкретный мод из стека, затем память, затем целостность файлов, и только
 * в конце — бинарный поиск как универсальный способ найти виновника, которого стек не назвал.
 */
object CrashFixPlanner {

    /** Сколько модов можно выключить одной волной — больше двух пользователю не осилить. */
    private const val MAX_DISABLE = 2

    /** Шаг увеличения памяти. */
    private const val MEMORY_STEP_MB = 2048

    /** Резерв ОЗУ под саму Windows и лаунчер. */
    private const val OS_RESERVE_MB = 2048

    /**
     * Спланировать меры.
     *
     * [knownMods] — имена файлов установленных модов, чтобы не предлагать выключить мод,
     * которого в сборке нет. [totalMemoryMb] — объём ОЗУ машины; 0 означает «неизвестно»,
     * тогда предложение увеличить память не показывается.
     */
    fun plan(
        analysis: CrashAnalysis,
        knownMods: List<String>,
        currentMemoryMb: Int,
        totalMemoryMb: Int = 0,
        bisectAvailable: Boolean = true,
    ): List<CrashFix> {
        val fixes = mutableListOf<CrashFix>()

        val known = knownMods.map { it.lowercase() }.toSet()
        analysis.suspects
            .mapNotNull { name -> knownMods.firstOrNull { it.equals(name, ignoreCase = true) } }
            .distinctBy { it.lowercase() }
            .take(MAX_DISABLE)
            .forEach { fixes += CrashFix.DisableMod(it, it.substringBeforeLast('.')) }

        when (analysis.kind) {
            CrashKind.OUT_OF_MEMORY -> {
                val ceiling = ((totalMemoryMb - OS_RESERVE_MB) / 512) * 512
                if (totalMemoryMb > 0 && ceiling > currentMemoryMb) {
                    val target = minOf(currentMemoryMb + MEMORY_STEP_MB, ceiling)
                    if (target > currentMemoryMb) {
                        fixes += CrashFix.RaiseMemory(currentMemoryMb, target)
                    }
                }
            }

            CrashKind.CORRUPT_FILES, CrashKind.MISSING_LIBRARY ->
                fixes += CrashFix.VerifyIntegrity

            CrashKind.JAVA_VERSION -> fixes += CrashFix.VerifyIntegrity

            else -> Unit
        }

        if (fixes.isEmpty() && bisectAvailable && knownMods.size >= 2) {
            fixes += CrashFix.StartBisect
        }
        if (fixes.isEmpty()) {
            fixes += CrashFix.OpenLogs
        }
        return fixes.distinct()
    }
}
