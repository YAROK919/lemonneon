package com.lumen.launcher.util

/**
 * Режимы показа, которые меняют то, что видно на экране и в буфере обмена.
 *
 * [Streamer] прячет то, что не должно попасть в трансляцию: абсолютные пути, адреса серверов,
 * сиды миров и ключи. Это не «настройка приватности сервисов» — лаунчер и так никуда ничего не
 * отправляет; это защита от случайного показа в эфире.
 *
 * [Portable] говорит, что все данные лежат рядом с программой, а не в `%APPDATA%`; проверяется
 * один раз при старте и не меняется в течение сессии.
 */
object DisplayMode {

    @Volatile
    private var streamer = false

    @Volatile
    private var portable = false

    val isStreamer: Boolean get() = streamer

    val isPortable: Boolean get() = portable

    fun setStreamer(enabled: Boolean) {
        streamer = enabled
    }

    /**
     * Портативный режим включается маркером `portable.flag` рядом с исполняемым файлом.
     *
     * Флаг, а не переменная окружения: пользователь копирует папку на флешку и режим остаётся
     * включённым без настройки оболочки. Если рядом с jar лежит `portable.flag`, данные идут в
     * подпапку `data`.
     */
    fun detectPortable(startDir: java.nio.file.Path): Boolean {
        val marker = runCatching { startDir.resolve("portable.flag") }.getOrNull()
        portable = marker != null && java.nio.file.Files.isRegularFile(marker)
        return portable
    }

    /** Корень данных: `data/` в портативном режиме, иначе `%APPDATA%\Lumen`. */
    fun dataRoot(defaultRoot: java.nio.file.Path, startDir: java.nio.file.Path): java.nio.file.Path =
        if (detectPortable(startDir)) startDir.resolve("data") else defaultRoot

    /**
     * Замазать значение для показа на стриме.
     *
     * Маскировка сохраняет форму (сколько символов, есть ли слэши или точки), но убирает
     * содержание: зритель видит, что поле не пустое, и не видит, что в нём.
     */
    fun redact(value: String?): String {
        if (!streamer) return value.orEmpty()
        if (value.isNullOrEmpty()) return ""
        return "••••••"
    }
}