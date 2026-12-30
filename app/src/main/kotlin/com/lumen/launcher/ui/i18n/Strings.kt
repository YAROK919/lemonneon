package com.lumen.launcher.ui.i18n

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

/** Typed, exhaustive string catalog. Every UI surface reads from this, never raw literals. */
interface Strings {
    val appName: String
    val tagline: String
    val skipIntro: String
    val loading: String
    val home: String
    val library: String
    val servers: String
    val settings: String
    val help: String
    val signIn: String
    val signOut: String
    val offline: String
    val play: String
    val launching: String
    val noAccount: String
    val lastPlayed: String
    val neverPlayed: String
    val newInstance: String
    val search: String
    val all: String
    val mods: String
    val shaders: String
    val resourcePacks: String
    val installed: String
    val install: String
    val uninstall: String
    val enable: String
    val disable: String
    val version: String
    val loader: String
    val memory: String
    val language: String
    val general: String
    val paths: String
    val about: String
    val javaRuntime: String
    val openFolder: String
    val crashLogs: String
    val copyForSupport: String
    val backups: String
    val backupNow: String
    val refresh: String
    val retry: String
    val cancel: String
    val close: String
    val apply: String
    val name: String
    val create: String
    val delete: String
    val duplicate: String
    val online: String
    val offlineMode: String
    val players: String
    val ping: String
    val addServer: String
    val discordRpc: String
    val checkUpdates: String
    val updateAvailable: String
    val upToDate: String
    val errorTitle: String
    val unknownError: String
    val diagnostics: String
    val gameRunning: String
    val preparing: String
    val splashHint: String
    val memoryHintInstance: String
    val memoryHintNew: String
    val memoryRange: String

    // Common actions and labels shared by several screens.
    val save: String
    val edit: String
    val choose: String
    val open: String
    val remove: String
    val reset: String
    val export: String
    val import: String
    val cancelAction: String
    val snapshot: String
    val custom: String
    val automatic: String
    val gameFolder: String
    val jvmArguments: String
    val windowSize: String
    val width: String
    val height: String
    val byDefault: String
    val recommended: String
    val unstable: String
    val noLoader: String
    val noLoaderHint: String
    val loadingLoaderVersions: String
    val noLoaderVersions: String
    val chooseLoaderVersion: String
    val instanceDescription: String
    val exampleInstanceName: String
    val snapshots: String
    val loadingVersions: String
    val noVersions: String
    val versionLabel: String
    val editInstance: String
    val repeatInstall: String
    val rollbackTarget: String
    val saveOnly: String
    val saveAndInstall: String
    val instanceName: String
    val chooseIcon: String
    val removeIcon: String
    val javaPath: String

    // Login and device-code flow.
    val stepOneOfTwo: String
    val accountSignIn: String
    val microsoftSignInHint: String
    val waitingForSignIn: String
    val nickname: String
    val offlineSignIn: String
    val offlineBadge: String
    val noPasswords: String
    val openingBrowser: String
    val browserOpened: String
    val enterCode: String
    val codeValid: String
    val returnToLauncher: String
    val profileSynced: String

    // Home screen.
    val noServersAdded: String
    val serversCount: String
    val goodMorning: String
    val goodAfternoon: String
    val goodEvening: String
    val goodNight: String
    val selectVersion: String
    val noInstance: String
    val gameInProgress: String
    val instanceReady: String
    val autoMods: String
    val optimizationOnly: String
    val withShaders: String
    val lastPlayedColon: String
    val memoryLine: String
    val modsCount: String
    val shadersCount: String
    val updatesCount: String
    val checkAgain: String
    val updates: String
    val today: String
    val gameTime: String
    val averageFps: String
    val serversLabel: String
    val sodiumUpdate: String
    val irisUpdate: String
    val lithiumUpdate: String
    val optimizationTag: String
    val shadersTag: String
    val stabilityTag: String
    val yesterday: String
}

object EnglishStrings : Strings {
    override val appName = "Lumen"
    override val tagline = "Minecraft, without the noise"
    override val skipIntro = "Skip"
    override val loading = "Preparing your launcher…"
    override val home = "Home"
    override val library = "Library"
    override val servers = "Servers"
    override val settings = "Settings"
    override val help = "Help"
    override val signIn = "Sign in with Microsoft"
    override val signOut = "Sign out"
    override val offline = "Play offline"
    override val play = "Play"
    override val launching = "Launching…"
    override val noAccount = "No account — sign in or play offline"
    override val lastPlayed = "Last played"
    override val neverPlayed = "Never played"
    override val newInstance = "New instance"
    override val search = "Search"
    override val all = "All"
    override val mods = "Mods"
    override val shaders = "Shaders"
    override val resourcePacks = "Resource packs"
    override val installed = "Installed"
    override val install = "Install"
    override val uninstall = "Uninstall"
    override val enable = "Enable"
    override val disable = "Disable"
    override val version = "Version"
    override val loader = "Loader"
    override val memory = "Memory"
    override val language = "Language"
    override val general = "General"
    override val paths = "Paths"
    override val about = "About"
    override val javaRuntime = "Java runtime"
    override val openFolder = "Open folder"
    override val crashLogs = "Crash logs"
    override val copyForSupport = "Copy for support"
    override val backups = "Backups"
    override val backupNow = "Back up now"
    override val refresh = "Refresh"
    override val retry = "Retry"
    override val cancel = "Cancel"
    override val close = "Close"
    override val apply = "Apply"
    override val name = "Name"
    override val create = "Create"
    override val delete = "Delete"
    override val duplicate = "Duplicate"
    override val online = "Online"
    override val offlineMode = "Offline mode"
    override val players = "Players"
    override val ping = "Ping"
    override val addServer = "Add server"
    override val discordRpc = "Discord Rich Presence"
    override val checkUpdates = "Check for updates"
    override val updateAvailable = "An update is available"
    override val upToDate = "You're up to date"
    override val errorTitle = "Something went wrong"
    override val unknownError = "Unknown error"
    override val diagnostics = "Diagnostics"
    override val gameRunning = "Game running"
    override val preparing = "Preparing"
    override val splashHint = "Checking file hashes — nothing runs until confirmed."
    override val memoryHintInstance = "Allocated to the instance at launch. The ceiling is physical RAM minus a 1 GB Windows reserve."
    override val memoryHintNew = "Applied to the new instance. The ceiling is physical RAM minus a 1 GB Windows reserve."
    override val memoryRange = "From %1\$d to %2\$d MB"
    override val save = "Save"
    override val edit = "Edit"
    override val choose = "Choose"
    override val open = "Open"
    override val remove = "Remove"
    override val reset = "Reset"
    override val export = "Export"
    override val import = "Import"
    override val cancelAction = "Cancel"
    override val snapshot = "Back up now"
    override val custom = "Custom"
    override val automatic = "Auto"
    override val gameFolder = "Game folder"
    override val jvmArguments = "JVM arguments"
    override val windowSize = "Game window"
    override val width = "Width"
    override val height = "Height"
    override val byDefault = "Default"
    override val recommended = " · recommended"
    override val unstable = " · unstable"
    override val noLoader = "No loader"
    override val noLoaderHint = "Without a loader the vanilla game version profile is used."
    override val loadingLoaderVersions = "Loading loader versions…"
    override val noLoaderVersions = "No loader versions found for this game version."
    override val chooseLoaderVersion = "Choose a loader version."
    override val instanceDescription = "An instance is a separate game folder with its own mods and settings."
    override val exampleInstanceName = "For example, «Fabric 1.21.4 — instance»"
    override val snapshots = "Snapshots"
    override val loadingVersions = "Loading version list…"
    override val noVersions = "Version list is empty — check your internet connection."
    override val versionLabel = "Game version"
    override val editInstance = "Edit instance"
    override val repeatInstall = "Repeat install"
    override val rollbackTarget = "Roll back target"
    override val saveOnly = "Save only"
    override val saveAndInstall = "Save and install"
    override val instanceName = "Instance name"
    override val chooseIcon = "Choose icon"
    override val removeIcon = "Remove icon"
    override val javaPath = "Path to java.exe"
    override val stepOneOfTwo = "STEP 1 OF 2"
    override val accountSignIn = "Sign in to account"
    override val microsoftSignInHint = "Official Microsoft sign-in. The password is typed only on the " +
        "Microsoft page — the launcher never sees it."
    override val waitingForSignIn = "Waiting for sign-in…"
    override val nickname = "Nickname"
    override val offlineSignIn = "Sign in offline"
    override val offlineBadge = "Offline mode"
    override val noPasswords = "No passwords on our side"
    override val openingBrowser = "Opening browser"
    override val browserOpened = "Microsoft sign-in page is already open"
    override val enterCode = "Enter the code on the page"
    override val codeValid = "The code is valid for 15 minutes"
    override val returnToLauncher = "Return to the launcher"
    override val profileSynced = "Profile and skins will be pulled automatically"
    override val noServersAdded = "No servers added"
    override val serversCount = "Servers: %1\$d"
    override val goodMorning = "Good morning"
    override val goodAfternoon = "Good afternoon"
    override val goodEvening = "Good evening"
    override val goodNight = "Good night"
    override val selectVersion = "Select a version"
    override val noInstance = "No instance"
    override val gameInProgress = "Game in progress"
    override val instanceReady = "Instance ready"
    override val autoMods = "Auto mod setup"
    override val optimizationOnly = "Optimization only"
    override val withShaders = "+ Shaders"
    override val lastPlayedColon = "Last played: %1\$s"
    override val memoryLine = "Memory: %1\$s GB · Java 21"
    override val modsCount = "mods"
    override val shadersCount = "shaders"
    override val updatesCount = "updates"
    override val checkAgain = "Check again"
    override val updates = "Updates"
    override val today = "Today"
    override val gameTime = "Play time"
    override val averageFps = "Average FPS"
    override val serversLabel = "Servers"
    override val sodiumUpdate = "Sodium 0.6.9 — up to +18% FPS"
    override val irisUpdate = "Iris 1.8.1 is compatible with your instance"
    override val lithiumUpdate = "Lithium: AMD crash fixed"
    override val optimizationTag = "Optimization · today"
    override val shadersTag = "Shaders · today"
    override val stabilityTag = "Stability · yesterday"
    override val yesterday = "yesterday"
}

object RussianStrings : Strings {
    override val appName = "Lumen"
    override val tagline = "Minecraft без лишнего шума"
    override val skipIntro = "Пропустить"
    override val loading = "Готовим лаунчер…"
    override val home = "Главная"
    override val library = "Библиотека"
    override val servers = "Серверы"
    override val settings = "Настройки"
    override val help = "Помощь"
    override val signIn = "Войти через Microsoft"
    override val signOut = "Выйти"
    override val offline = "Играть офлайн"
    override val play = "Играть"
    override val launching = "Запуск…"
    override val noAccount = "Аккаунт не выбран — войдите или играйте офлайн"
    override val lastPlayed = "Последний запуск"
    override val neverPlayed = "Ещё не запускалась"
    override val newInstance = "Новая сборка"
    override val search = "Поиск"
    override val all = "Все"
    override val mods = "Моды"
    override val shaders = "Шейдеры"
    override val resourcePacks = "Наборы ресурсов"
    override val installed = "Установлено"
    override val install = "Установить"
    override val uninstall = "Удалить"
    override val enable = "Включить"
    override val disable = "Выключить"
    override val version = "Версия"
    override val loader = "Загрузчик"
    override val memory = "Память"
    override val language = "Язык"
    override val general = "Общие"
    override val paths = "Пути"
    override val about = "О программе"
    override val javaRuntime = "Среда Java"
    override val openFolder = "Открыть папку"
    override val crashLogs = "Логи сбоев"
    override val copyForSupport = "Скопировать для поддержки"
    override val backups = "Резервные копии"
    override val backupNow = "Создать копию"
    override val refresh = "Обновить"
    override val retry = "Повторить"
    override val cancel = "Отмена"
    override val close = "Закрыть"
    override val apply = "Применить"
    override val name = "Название"
    override val create = "Создать"
    override val delete = "Удалить"
    override val duplicate = "Дублировать"
    override val online = "В сети"
    override val offlineMode = "Офлайн-режим"
    override val players = "Игроки"
    override val ping = "Пинг"
    override val addServer = "Добавить сервер"
    override val discordRpc = "Discord Rich Presence"
    override val checkUpdates = "Проверить обновления"
    override val updateAvailable = "Доступно обновление"
    override val upToDate = "Обновлений нет"
    override val errorTitle = "Что-то пошло не так"
    override val unknownError = "Неизвестная ошибка"
    override val diagnostics = "Диагностика"
    override val gameRunning = "Игра запущена"
    override val preparing = "Подготовка"
    override val splashHint = "Проверяем хэши файлов — ничего не исполняется без подтверждения."
    override val memoryHintInstance = "Выделяется сборке при запуске. Верхняя граница — физическая ОЗУ минус 1 ГБ резерва Windows."
    override val memoryHintNew = "Будет применено к новой сборке. Верхняя граница — физическая ОЗУ минус 1 ГБ резерва Windows."
    override val memoryRange = "От %1\$d до %2\$d МБ"
    override val save = "Сохранить"
    override val edit = "Изменить"
    override val choose = "Выбрать"
    override val open = "Открыть"
    override val remove = "Удалить"
    override val reset = "Сбросить"
    override val export = "Экспорт"
    override val import = "Импорт"
    override val cancelAction = "Отмена"
    override val snapshot = "Копия сейчас"
    override val custom = "Свой"
    override val automatic = "Авто"
    override val gameFolder = "Папка игры"
    override val jvmArguments = "JVM-аргументы"
    override val windowSize = "Окно игры"
    override val width = "Ширина"
    override val height = "Высота"
    override val byDefault = "По умолчанию"
    override val recommended = " · рекомендуется"
    override val unstable = " · нестабильная"
    override val noLoader = "Без загрузчика"
    override val noLoaderHint = "Без загрузчика используется ванильный профиль версии игры."
    override val loadingLoaderVersions = "Загружаем версии загрузчика…"
    override val noLoaderVersions = "Для этой версии игры версии загрузчика не найдены."
    override val chooseLoaderVersion = "Выберите версию загрузчика."
    override val instanceDescription = "Сборка — это отдельная папка игры со своими модами и настройками."
    override val exampleInstanceName = "Например, «Fabric 1.21.4 — сборка»"
    override val snapshots = "Снапшоты"
    override val loadingVersions = "Загружаем список версий…"
    override val noVersions = "Список версий пуст — проверьте интернет."
    override val versionLabel = "Версия игры"
    override val editInstance = "Редактирование сборки"
    override val repeatInstall = "Повторить установку"
    override val rollbackTarget = "Откатить цель"
    override val saveOnly = "Только сохранить"
    override val saveAndInstall = "Сохранить и установить"
    override val instanceName = "Название сборки"
    override val chooseIcon = "Выбрать иконку"
    override val removeIcon = "Удалить иконку"
    override val javaPath = "Путь к java.exe"
    override val stepOneOfTwo = "ШАГ 1 ИЗ 2"
    override val accountSignIn = "Вход в аккаунт"
    override val microsoftSignInHint = "Официальный вход Microsoft. Пароль вводится только на странице " +
        "Microsoft — лаунчер его не видит."
    override val waitingForSignIn = "Ожидаем вход…"
    override val nickname = "Никнейм"
    override val offlineSignIn = "Войти офлайн"
    override val offlineBadge = "Оффлайн-режим"
    override val noPasswords = "Никаких паролей на нашей стороне"
    override val openingBrowser = "Открываем браузер"
    override val browserOpened = "Страница входа Microsoft уже открыта"
    override val enterCode = "Введите код на странице"
    override val codeValid = "Код действует 15 минут"
    override val returnToLauncher = "Вернитесь в лаунчер"
    override val profileSynced = "Профиль и скины подтянутся автоматически"
    override val noServersAdded = "Серверы не добавлены"
    override val serversCount = "Серверов: %1\$d"
    override val goodMorning = "Доброе утро"
    override val goodAfternoon = "Добрый день"
    override val goodEvening = "Добрый вечер"
    override val goodNight = "Доброй ночи"
    override val selectVersion = "Выберите версию"
    override val noInstance = "Нет сборки"
    override val gameInProgress = "Игра идёт"
    override val instanceReady = "Сборка готова"
    override val autoMods = "Авто-подбор модов"
    override val optimizationOnly = "Только оптимизация"
    override val withShaders = "+ Шейдеры"
    override val lastPlayedColon = "Последний запуск: %1\$s"
    override val memoryLine = "Память: %1\$s ГБ · Java 21"
    override val modsCount = "модов"
    override val shadersCount = "шейдеров"
    override val updatesCount = "обновлений"
    override val checkAgain = "Проверить снова"
    override val updates = "Обновления"
    override val today = "Сегодня"
    override val gameTime = "Игровое время"
    override val averageFps = "Средний FPS"
    override val serversLabel = "Серверов"
    override val sodiumUpdate = "Sodium 0.6.9 — до +18% FPS"
    override val irisUpdate = "Iris 1.8.1 совместим с вашей сборкой"
    override val lithiumUpdate = "Lithium: исправлен краш на AMD"
    override val optimizationTag = "Оптимизация · сегодня"
    override val shadersTag = "Шейдеры · сегодня"
    override val stabilityTag = "Стабильность · вчера"
    override val yesterday = "вчера"
}

/** OS locale decides the default; the user's choice is persisted in `meta`. */
object Localization {
    private val ruDefault = Locale.getDefault().language.equals("ru", ignoreCase = true)

    // Snapshot state, not a plain @Volatile field: every UI read of `strings` must be recorded
    // by Compose so switching language re-composes the whole tree in the same frame.
    private var current by mutableStateOf<Strings>(if (ruDefault) RussianStrings else EnglishStrings)
    private var currentCode by mutableStateOf(if (ruDefault) "ru" else "en")

    val strings: Strings get() = current

    val isRussian: Boolean get() = current === RussianStrings

    /** The language code in use (`ru`, `en`) — what the settings screen paints as active. */
    fun currentCode(): String = currentCode

    /** Translate a key at the call site; both dictionaries are exhaustive and fail fast. */
    private val ruText = mapOf(
        "ui.0001" to "Не удалось проверить хранилище ключа CurseForge.",
        "ui.0002" to "Не удалось сохранить тему: %1\$s",
        "ui.0003" to "Тема сброшена к стандартной.",
        "ui.0004" to "Не удалось экспортировать тему: %1\$s",
        "ui.0005" to "Тема сохранена в %1\$s",
        "ui.0006" to "Это не файл темы Lumen: %1\$s",
        "ui.0007" to "Тема импортирована.",
        "ui.0008" to "Поддерживаются PNG, JPG, JPEG, WebP и GIF.",
        "ui.0009" to "Не удалось скопировать изображение: %1\$s",
        "ui.0010" to "Не удалось прочитать тему — применена стандартная.",
        "ui.0011" to "Настройки",
        "ui.0012" to "Вход не удался. Проверьте интернет и повторите.",
        "ui.0013" to "Не удалось загрузить сборки: %1\$s",
        "ui.0014" to "Имя сборки не может быть пустым.",
        "ui.0015" to "Сборка «%1\$s» создана.",
        "ui.0016" to "Выберите версию загрузчика.",
        "ui.0017" to "Устанавливается профиль сборки…",
        "ui.0018" to "Профиль не установлен. Нажмите «Повторить установку».",
        "ui.0019" to "Сборка «%1\$s» сохранена.",
        "ui.0020" to "Не удалось сохранить сборку: %1\$s",
        "ui.0021" to "Установка %1\$s…",
        "ui.0022" to "Установка %1\$s %2\$s…",
        "ui.0023" to "Профиль установлен.",
        "ui.0024" to "Цель сборки откачена.",
        "ui.0025" to "Настройки сохранены.",
        "ui.0026" to "Сборка «%1\$s» удалена.",
        "ui.0027" to "Сначала выберите сборку.",
        "ui.0028" to "Сборка экспортирована: %1\$s.",
        "ui.0029" to "Сборка «%1\$s» импортирована (%2\$s",
        "ui.0030" to "Создать сборку",
        "ui.0031" to "Подготовка…",
        "ui.0032" to "Проверка сессии…",
        "ui.0033" to "Сначала войдите в аккаунт или включите офлайн-режим.",
        "ui.0034" to "Чтение профиля %1\$s…",
        "ui.0035" to "Проверка файлов…",
        "ui.0036" to "Проверка Java…",
        "ui.0037" to "Резервная копия миров…",
        "ui.0038" to "Запуск Minecraft…",
        "ui.0039" to "Игра завершилась с кодом %1\$s. %2\$s",
        "ui.0040" to "Не удалось запустить игру: %1\$s",
        "ui.0041" to "Сохранённый ID удалён, действует ID из переменной LUMEN_DISCORD_CLIENT_ID.",
        "ui.0042" to "Application ID Discord очищен: активность в Discord не показывается.",
        "ui.0043" to "Client id Microsoft очищен: вход через Microsoft недоступен.",
        "ui.0044" to "Client id Microsoft сохранён.",
        "ui.0045" to "Ключ CurseForge сохранён.",
        "ui.0046" to "Сохранённый ключ удалён, действует ключ из окружения.",
        "ui.0047" to "Сохранённый ключ удалён, действует встроенный ключ.",
        "ui.0048" to "Ключ CurseForge удалён: каталог CurseForge недоступен.",
        "ui.0049" to "Ключ CurseForge из окружения отозван. Обновите переменную LUMEN_CF_API_KEY ",
        "ui.0050" to "и перезапустите лаунчер.",
        "ui.0051" to "Встроенный ключ CurseForge отозван. Укажите свой ключ в настройках — ",
        "ui.0052" to "он имеет приоритет над встроенным.",
        "ui.0053" to "Ключ CurseForge отозван. Укажите новый ключ в настройках или обновите лаунчер.",
        "ui.0054" to "Открыть настройки",
        "ui.0055" to "В Discord Rich Presence не задан Application ID: создайте приложение на ",
        "ui.0056" to "discord.com/developers/applications и вставьте его ID ниже — или задайте ",
        "ui.0057" to "переменную LUMEN_DISCORD_CLIENT_ID.",
        "ui.0058" to "Discord не запущен или не отвечает: активность не показывается.",
        "ui.0059" to "Играет в Minecraft",
        "ui.0060" to "На главной",
        "ui.0061" to "Библиотека · моды",
        "ui.0062" to "Библиотека · шейдеры",
        "ui.0063" to "Библиотека · ресурспаки",
        "ui.0064" to "Библиотека · установленное",
        "ui.0065" to "Библиотека",
        "ui.0066" to "Серверы · мои",
        "ui.0067" to "Серверы · публичные",
        "ui.0068" to "Серверы · локальная сеть",
        "ui.0069" to "Серверы · история",
        "ui.0070" to "Серверы",
        "ui.0071" to "Диагностика",
        "ui.0072" to "Вход в аккаунт",
        "ui.0073" to "Подготовка файлов версии не завершилась.",
        "ui.0074" to "Сессия Microsoft истекла и не продлилась. Войдите в аккаунт снова.",
        "ui.0075" to "Резервная копия миров создана.",
        "ui.0076" to "Мир восстановлен из %1\$s.",
        "ui.0077" to "Не удалось открыть папку: %1\$s",
        "ui.0078" to "Не удалось выполнить поиск: %1\$s",
        "ui.0079" to "Подбор версии…",
        "ui.0080" to "У «%1\$s» нет версии для %2\$s. ",
        "ui.0081" to "Смените версию игры или загрузчик.",
        "ui.0082" to "Зависимости этого мода неразрешимы.",
        "ui.0083" to "Скачивание %1\$s",
        "ui.0084" to "Установка %1\$s",
        "ui.0085" to "Готово: %1\$s файл(ов)",
        "ui.0086" to "«%1\$s» установлен в %2\$s.",
        "ui.0087" to "Установка не удалась: %1\$s",
        "ui.0088" to "«%1\$s» удалён.",
        "ui.0089" to "папку mods",
        "ui.0090" to "папку shaderpacks",
        "ui.0091" to "папку resourcepacks",
        "ui.0092" to "Для «%1\$s» неизвестен источник — переустановите вручную.",
        "ui.0093" to "Поиск обновления…",
        "ui.0094" to "Не удалось найти «%1\$s» в каталоге — источник мог сменить адрес.",
        "ui.0095" to "«%1\$s» уже последней версии.",
        "ui.0096" to "«%1\$s» обновлён до %2\$s ",
        "ui.0097" to "в %1\$s.",
        "ui.0098" to "Обновление не удалось: %1\$s",
        "ui.0099" to "Нет записей этого типа с известным источником.",
        "ui.0100" to "Проверяю обновления: %1\$s…",
        "ui.0101" to "Обновлений для этого типа нет.",
        "ui.0102" to "Найдено 1 обновление · Обновить всё",
        "ui.0103" to "Найдено %1\$s обновлений · Обновить всё",
        "ui.0104" to "Сервер добавлен.",
        "ui.0105" to "Сервер обновлён.",
        "ui.0106" to "Не удалось просканировать локальную сеть: %1\$s",
        "ui.0107" to "Мир в локальной сети",
        "ui.0108" to "Локальная сеть",
        "ui.0109" to "Повторить",
        "ui.0110" to "Войти заново",
        "ui.0111" to "Установить Java",
        "ui.0112" to "Открыть папку",
        "ui.0113" to "Логи",
        "ui.0114" to "Выбрать версию",
        "ui.0115" to "Проверить файлы",
        "ui.0116" to "Найти мод",
        "ui.0117" to "Выключить %1\$s",
        "ui.0118" to "Выделить %1\$s МБ",
        "ui.0119" to "Java установлена.",
        "ui.0120" to "Отчёт о краше не найден — проверьте папку crash-reports.",
        "ui.0121" to "Память увеличена до %1\$s МБ.",
        "ui.0122" to "Целостность подтверждена: проверено %1\$s файл(ов).",
        "ui.0123" to "Повреждены или отсутствуют: %1\$s. Перекачайте эти файлы.",
        "ui.0124" to "Для поиска нужно хотя бы два включённых мода.",
        "ui.0125" to "Нечего повторять: ошибки этих файлов не временные.",
        "ui.0126" to "Повторяю %1\$s файл(ов) задачи «%2\$s»…",
        "ui.0127" to "Виновник найден: %1\$s.",
        "ui.0128" to "Проблема не воспроизводится — мод ни при чём.",
        "ui.0129" to "Ответы противоречат друг другу — начните поиск заново.",
        "ui.0130" to "Офлайн-аккаунт",
        "ui.0131" to "Не выбран",
        "ui.0132" to "Непредвиденная ошибка.",
        "ui.0133" to "Миры и бэкапы",
        "ui.0134" to "Копия сейчас",
        "ui.0135" to "В этой сборке ещё нет миров.",
        "ui.0136" to "%1\$s мин",
        "ui.0137" to "Сид: %1\$s · Время: %2\$s · %3\$s",
        "ui.0138" to "%1\$s достиж.",
        "ui.0139" to "Бэкапы: %1\$s (последний — %2\$s)",
        "ui.0140" to "Восстановить %1\$s",
        "ui.0141" to "Схематики",
        "ui.0142" to "размеры неизвестны",
        "ui.0143" to "%1\$s · %2\$s · %3\$s · %4\$s блок(ов)",
        "ui.0144" to "режим неизвестен",
        "ui.0145" to "Экспорт и импорт сборки",
        "ui.0146" to "ZIP Lumen или .mrpack Modrinth. Экспорт не включает миры, если не отмечено.",
        "ui.0147" to " Импорт читает версию, лоадер и список файлов, но не аккаунты и токены.",
        "ui.0148" to "Включить миры в экспорт",
        "ui.0149" to "Экспортировать сборку",
        "ui.0150" to "Импортировать архив",
        "ui.0151" to "Последний отчёт о краше",
        "ui.0152" to "Отчёт не найден — проверьте папку crash-reports в сборке.",
        "ui.0153" to "Подозреваемые моды: %1\$s",
        "ui.0154" to "Память: %1\$s → %2\$s МБ",
        "ui.0155" to "Найти мод поиском",
        "ui.0156" to "Открыть логи",
        "ui.0157" to "Поиск виновника мода",
        "ui.0158" to "Бинарный поиск отключает половину модов, запускает игру и спрашивает, осталась ",
        "ui.0159" to "ли проблема. Так находится мод, которого нет в стектрейсе.",
        "ui.0160" to "Запустить поиск",
        "ui.0161" to "Включено файлов: %1\$s из %2\$s. ",
        "ui.0162" to "Запустите сборку и ответьте, осталась ли проблема.",
        "ui.0163" to "Проблема ещё есть",
        "ui.0164" to "Исправлено",
        "ui.0165" to "Назад",
        "ui.0166" to "Закрыть",
        "ui.0167" to "Прогон: вопрос — осталась ли проблема?",
        "ui.0168" to "Найден виновник: %1\$s",
        "ui.0169" to "Ответы противоречат друг другу",
        "ui.0170" to "Проблема не воспроизводится",
        "ui.0171" to "История запусков",
        "ui.0172" to "Завершённых запусков этой сборки ещё нет.",
        "ui.0173" to "%.0f с",
        "ui.0174" to "%.1f мин",
        "ui.0175" to "успех",
        "ui.0176" to "код %1\$s",
        "ui.0177" to "без лога",
        "ui.0178" to "Центр задач",
        "ui.0179" to "Установки и обновления с прогрессом, ошибкой по файлу и повтором одной задачи.",
        "ui.0180" to "Задач пока нет.",
        "ui.0181" to "готово",
        "ui.0182" to "ошибка",
        "ui.0183" to "отменено",
        "ui.0184" to "в работе",
        "ui.0185" to "%1\$s/%2\$s файл(ов)",
        "ui.0186" to " · сбой: %1\$s",
        "ui.0187" to "Повторить файлы",
        "ui.0188" to "Моды, шейдеры, ресурспаки",
        "ui.0189" to "Источник: Modrinth",
        "ui.0190" to "Источник: CurseForge",
        "ui.0191" to "нет сборки",
        "ui.0192" to "Необязательные зависимости для «%1\$s»",
        "ui.0193" to "Установить выбранные",
        "ui.0194" to "Продолжить без них",
        "ui.0195" to "Эти моды не обязательны: без них %1\$s работает, но часть ",
        "ui.0196" to "возможностей может быть недоступна. Отметьте то, что нужно вам.",
        "ui.0197" to "Сборка",
        "ui.0198" to "Нет сборок — создайте одну в настройках.",
        "ui.0199" to "Изменить",
        "ui.0200" to "Моды",
        "ui.0201" to "Шейдеры",
        "ui.0202" to "Ресурспаки",
        "ui.0203" to "Установленные",
        "ui.0204" to "Очистить",
        "ui.0205" to "Шейдер",
        "ui.0206" to "Ресурспак",
        "datapack.tab" to "Датапаки",
        "datapack.badge" to "Датапак",
        "datapack.folder" to "папку datapacks мира",
        "datapack.activity" to "Библиотека · датапаки",
        "datapack.worldLabel" to "Мир:",
        "datapack.noWorlds" to "В этой сборке пока нет миров — создайте мир в игре, чтобы установить датапак.",
        "datapack.selectWorldError" to "Выберите мир текущей сборки для установки датапака.",
        "datapack.worldPrefix" to "Мир: %1\$s",
        "ui.0207" to "Без описания.",
        "ui.0208" to "Установка…",
        "ui.0209" to "Установлен",
        "ui.0210" to "В этой сборке пока нет контента.",
        "ui.0211" to "Установите мод, шейдер или ресурспак — или положите файл в папку сборки.",
        "ui.0212" to "Всего: %1\$s",
        "ui.0213" to "Проверить %1\$s",
        "ui.0214" to " · не зарегистрирован",
        "ui.0215" to "Обновить",
        "ui.0216" to "Удалить",
        "ui.0217" to "Читаем сборку…",
        "ui.0218" to "Ищем в каталоге…",
        "ui.0219" to "По этому запросу ничего не нашлось.",
        "ui.0220" to "В этой категории пока ничего нет.",
        "ui.0221" to "Сбросьте запрос или переключите источник.",
        "ui.0222" to "Попробуйте другой источник каталога.",
        "ui.0223" to "Сбросить фильтры",
        "ui.0224" to "источник неизвестен",
        "ui.0225" to "%.1f млн",
        "ui.0226" to "%.0f тыс.",
        "ui.0227" to "Поиск…",
        "ui.0228" to "Найти миры",
        "ui.0229" to "Мои серверы",
        "ui.0230" to "Публичные",
        "ui.0231" to "История",
        "ui.0232" to "Избранные серверы",
        "ui.0233" to "Куда пойти играть",
        "ui.0234" to "Миры в локальной сети",
        "ui.0235" to "Недавние подключения",
        "ui.0236" to "Список пуст",
        "ui.0237" to "Добавьте сервер по адресу и порту — или сыграйте на одном из публичных.",
        "ui.0238" to "Добавить сервер",
        "ui.0239" to "Публичный список не загружен",
        "ui.0240" to "Каталог публичных серверов встроен в лаунчер и появится здесь после перезапуска.",
        "ui.0241" to "Подключиться по адресу",
        "ui.0242" to "Если мир не объявляет себя автоматически, введите адрес и порт вручную.",
        "ui.0243" to "Играть",
        "ui.0244" to "Опрос локальной сети…",
        "ui.0245" to "Открытых миров не найдено. Запустите мир с включённой сетевой игрой ",
        "ui.0246" to "или откройте его для сети в меню паузы.",
        "ui.0247" to "История пуста",
        "ui.0248" to "Здесь появятся серверы, которые ответили на проверку состояния.",
        "ui.0249" to "Проверить сейчас",
        "ui.0250" to "Онлайн",
        "ui.0251" to "Офлайн",
        "ui.0252" to "был %1\$s",
        "ui.0253" to "%1\$s мс",
        "ui.0254" to "Нет ответа",
        "ui.0255" to "Публичный",
        "ui.0256" to "Свой",
        "ui.0257" to "Адрес не может содержать пробелы.",
        "ui.0258" to "Укажите адрес без http:// — только хост.",
        "ui.0259" to "Порт должен быть числом.",
        "ui.0260" to "Порт должен быть от 1 до 65535.",
        "ui.0261" to "Новый сервер",
        "ui.0262" to "Изменить сервер",
        "ui.0263" to "Название",
        "ui.0264" to "Мой сервер",
        "ui.0265" to "Адрес",
        "ui.0266" to "Порт",
        "ui.0267" to "Группа",
        "ui.0268" to "Сохранить",
        "ui.0269" to "Игра",
        "ui.0270" to "Автоматизация",
        "ui.0271" to "Внешний вид",
        "ui.0272" to "Сеть",
        "ui.0273" to "Аккаунты",
        "ui.0274" to "Память",
        "ui.0277" to "%1\$s МБ",
        "ui.0278" to "От %1\$s до %2\$s МБ",
        "ui.0279" to "Lumen никогда не требует системную Java: среда скачивается в папку лаунчера.",
        "ui.0280" to "Открыть",
        "ui.0281" to "Установить Java 21",
        "ui.0282" to "Папка игры%1\$s",
        "ui.0283" to "Редактировать сборку",
        "ui.0284" to "Путь сборки назначается лаунчером и не редактируется вручную — так файлы не могут ",
        "ui.0285" to "оказаться вне своей сборки.",
        "ui.0286" to "Авто-подбор зависимостей модов",
        "ui.0287" to "Устанавливать обязательные библиотеки вместе с модом",
        "ui.0288" to "Проверять обновления модов",
        "ui.0289" to "При открытии библиотеки",
        "ui.0290" to "Резервная копия миров перед запуском",
        "ui.0291" to "Храним последние 7 копий каждого мира",
        "ui.0292" to "Язык по умолчанию берётся из локали Windows.",
        "ui.0293" to "Режим стрима",
        "ui.0294" to "Скрывать чувствительное на экране",
        "ui.0295" to "Пути, адреса серверов и сиды миров заменяются маской",
        "ui.0296" to "Включайте перед трансляцией. Режим не сохраняется между запусками: скрытый экран ",
        "ui.0297" to "после перезапуска выглядел бы поломкой.",
        "ui.0298" to "Показывать игру в Discord",
        "ui.0299" to "Отправляются только название сборки и версия — ничего личного",
        "ui.0300" to "Application ID приложения Discord",
        "ui.0301" to "ID задан",
        "ui.0302" to "ID не задан",
        "ui.0303" to "ID приложения не входит в сборку",
        "ui.0304" to "Application ID принадлежит одному приложению Discord, и на любой посторонний ",
        "ui.0305" to "Discord отвечает отказом — поэтому в сборке его нет. Создайте приложение на ",
        "ui.0306" to "discord.com/developers/applications, загрузите иконку и вставьте Application ID ",
        "ui.0307" to "сюда, либо задайте переменную окружения LUMEN_DISCORD_CLIENT_ID. Без ID ",
        "ui.0308" to "активность не показывается, и переключатель выше сообщает об этом.",
        "ui.0309" to "Встроенный ключ можно переопределить своим; сам ключ никогда не показывается.",
        "ui.0310" to "Каталог CurseForge работает только с ключом, который CurseForge выдал вашему ",
        "ui.0311" to "приложению. Вставьте его ниже или задайте переменную окружения LUMEN_CF_API_KEY ",
        "ui.0312" to "(либо CURSEFORGE_API_KEY) и перезапустите лаунчер. Без ключа каталог Modrinth ",
        "ui.0313" to "продолжает работать.",
        "ui.0314" to "Ключ CurseForge API",
        "ui.0315" to "Сохранить ключ",
        "ui.0316" to "Ключ CurseForge отозван или недействителен. Укажите свой ключ выше или ",
        "ui.0317" to "обновите переменную окружения; Modrinth продолжает работать.",
        "ui.0318" to "Сохранённый ключ не показывается на экране снова и не пишется в логи, в support ",
        "ui.0319" to "bundle или в телеметрию.",
        "ui.0320" to "Все соединения — HTTPS, ошибки сертификата считаются фатальными. Один общий HTTP-клиент, ",
        "ui.0321" to "повторы и ограничение частоты запросов включены.",
        "ui.0322" to "Аккаунт",
        "ui.0323" to "Активен",
        "ui.0324" to "Application (client) ID приложения Microsoft",
        "ui.0325" to "Сохранить id",
        "ui.0326" to "Вход настроен",
        "ui.0327" to "Вход не настроен",
        "ui.0328" to "Client id собственного приложения Azure с поддержкой личных аккаунтов Microsoft ",
        "ui.0329" to "и включённым «Allow public client flows» (portal.azure.com → App registrations). ",
        "ui.0330" to "Чужой client id, включая идентификатор официального лаунчера, использовать нельзя. ",
        "ui.0331" to "Без него Microsoft-вход недоступен, офлайн-аккаунты работают.",
        "ui.0332" to "Скины и плащи",
        "ui.0333" to "Профиль скина подтягивается из сервисов Microsoft. Отображение плаща и скина ",
        "ui.0334" to "доступно после входа через Microsoft — в офлайн-режиме их нет.",
        "skin.empty" to "Нет скина",
        "skin.front" to "Спереди",
        "skin.back" to "Сзади",
        "skin.classic" to "Classic (Steve)",
        "skin.slim" to "Slim (Alex)",
        "skin.choosePng" to "Выбрать PNG…",
        "skin.upload" to "Загрузить в профиль",
        "skin.refresh" to "Обновить",
        "skin.reset" to "Сбросить",
        "skin.capes" to "Плащи",
        "skin.hideCape" to "Скрыть плащ",
        "skin.selectedFile" to "Выбран файл: %1\$s",
        "skin.uploaded" to "Скин успешно загружен в профиль Microsoft.",
        "skin.resetDone" to "Скин сброшен на стандартный.",
        "skin.capeUpdated" to "Плащ обновлён.",
        "skin.offlineHint" to "В офлайн-режиме доступен локальный предпросмотр PNG; загрузка в профиль требует входа через Microsoft.",
        "skin.loadProfileError" to "Не удалось загрузить профиль скина.",
        "skin.invalidPngError" to "Некорректный PNG-файл скина.",
        "skin.readFileError" to "Не удалось прочитать файл скина.",
        "skin.uploadError" to "Не удалось загрузить скин в профиль.",
        "skin.capeError" to "Не удалось изменить плащ.",
        "skin.resetError" to "Не удалось сбросить скин.",
        "skin.choosePngDialog" to "Выберите PNG-файл скина",
        "cfKey.env" to "Ключ из окружения",
        "cfKey.user" to "Свой ключ (зашифрован)",
        "cfKey.bundled" to "Ключ встроен",
        "cfKey.none" to "Ключ не задан",
        "contentType.mod" to "Мод",
        "contentType.shader" to "Шейдер",
        "contentType.resourcepack" to "Ресурспак",
        "contentType.datapack" to "Датапак",
        "contentType.modsPlural" to "моды",
        "contentType.shadersPlural" to "шейдеры",
        "contentType.resourcepacksPlural" to "ресурспаки",
        "contentType.datapacksPlural" to "датапаки",
        "ui.0335" to "Сборка %1\$s · %2\$s · файл версия %3\$s",
        "ui.0336" to "Только Windows 10/11. Все данные — в %%APPDATA%%\\Lumen, ничего не пишется в ",
        "ui.0337" to "Program Files. Полный журнал работы — в папке ниже.",
        "ui.0338" to "неизвестная ошибка",
        "ui.0339" to "вашей сборки",
        "ui.0275" to "Выделяется сборке «%1\$s» при запуске. Верхняя граница — физическая ОЗУ минус 1 ГБ резерва Windows.",
        "ui.0276" to "Будет применено к новой сборке. Верхняя граница — физическая ОЗУ минус 1 ГБ резерва Windows.",
        "unit.mb" to "МБ",
        "window.minimize" to "Свернуть",
        "window.restore" to "Восстановить",
        "window.maximize" to "Развернуть",
        "window.close" to "Закрыть",
        "theme.backgroundChristmasTree" to "Новогодняя ёлка (анимация)",
        "theme.backgroundGradient" to "Градиент",
        "theme.backgroundSolid" to "Сплошной цвет",
        "theme.backgroundCustom" to "Свой градиент",
        "theme.backgroundImage" to "Своё изображение / GIF",
        "theme.snowCalm" to "Спокойно",
        "theme.snowNormal" to "Норм",
        "theme.snowBlizzard" to "Метель",
        "theme.accentCustom" to " · свой акцент",
        "theme.presetLumen" to "Тёмная (текущая)",
        "theme.presetMidnight" to "Полночь",
        "theme.presetNeon" to "Неон",
        "theme.presetForest" to "Лес",
        "theme.presetLight" to "Светлая",
        "window.unsupportedTitle" to "Lumen — неподдерживаемая система",
        "error.unsupportedPlatform" to "Lumen Launcher работает только в Windows 10/11.",
        "theme.title" to "Тема",
        "theme.subtitle" to "Применяется сразу и сохраняется между запусками.",
        "theme.preview" to "Предпросмотр",
        "theme.ready" to "Готово",
        "theme.accentTitle" to "Акцентный цвет",
        "theme.accentSubtitle" to "Заменяет мятный акцент во всём интерфейсе: кнопки, пилюли, слайдеры.",
        "theme.presetAccent" to "Акцент пресета",
        "theme.fromPreset" to "Из пресета",
        "theme.customAccent" to "Свой акцент",
        "theme.backgroundTitle" to "Фон",
        "theme.backgroundSubtitle" to "Анимированная новогодняя ёлка по умолчанию, градиент, сплошной цвет или своё изображение / GIF.",
        "theme.christmasTreeHint" to "Глубокое зимнее небо с мягким северным сиянием в тон теме и нарядной ёлкой с мерцающей гирляндой.",
        "theme.gradientHint" to "Фирменный вертикальный градиент. Цвета следуют теме, поэтому пресеты «Полночь», «Неон» и «Лес» выглядят по-разному без отдельной настройки.",
        "theme.color" to "Цвет",
        "theme.top" to "Верх",
        "theme.bottom" to "Низ",
        "theme.chooseImage" to "Выбрать изображение или GIF",
        "theme.replaceImage" to "Заменить изображение или GIF",
        "theme.resetBackground" to "Сбросить фон",
        "theme.backgroundResetDone" to "Фон сброшен к стандартному.",
        "theme.scale" to "Масштабирование",
        "theme.scaleFill" to "Заполнить",
        "theme.scaleFit" to "По размеру",
        "theme.imageFilterLabel" to "Изображения и GIF (*.png;*.jpg;*.jpeg;*.webp;*.gif)",
        "theme.allFilesFilterLabel" to "Все файлы (*.*)",
        "theme.chooseImageDialogTitle" to "Выберите изображение или GIF для фона",
        "theme.imageDecodeError" to "Не удалось открыть изображение или GIF — файл повреждён или не поддерживается.",
        "theme.imageMissingBanner" to "Файл пользовательского фона не найден или повреждён — показан фон по умолчанию.",
        "theme.noImage" to "Файл не выбран — показан фон по умолчанию",
        "theme.blur" to "Размытие",
        "theme.darken" to "Затемнение",
        "theme.position" to "Позиция",
        "theme.topPos" to "верх",
        "theme.bottomPos" to "низ",
        "theme.center" to "центр",
        "theme.typographyTitle" to "Типографика и скругления",
        "theme.typographySubtitle" to "Масштаб применяется к стилям токенов — сами стили не переопределяются.",
        "theme.textSize" to "Размер текста",
        "theme.corners" to "Скругления",
        "theme.snowTitle" to "Зимнее оформление",
        "theme.snowSubtitle" to "Снегопад по всему окну, снежные шапки на кнопках и карточках и шапочка Санты на аватарке.",
        "theme.snowfall" to "Снегопад",
        "theme.snowHint" to "Снег по всей площади окна с лёгким полупрозрачным слоем поверх карточек",
        "theme.reduceMotionHint" to "Если в Windows включено «Уменьшение движения», снегопад заменяется тремя неподвижными светящимися точками. Так настройка остаётся видимой, но всё, что движется, действительно останавливается — этого требует системная опция.",
        "theme.fileTitle" to "Файл темы",
        "theme.fileSubtitle" to "JSON: перенести оформление на другой компьютер или сохранить перед экспериментами.",
        "editor.specifyPath" to "Указать путь",
        "dialog.worlds" to "Миры",
        "dialog.noWorlds" to "Миров пока нет.",
        "dialog.backup" to "Резервная копия",
        "dialog.snapshotKind" to "снапшот",
        "home.serverCount" to "Серверов: %1\$d",
        "home.modsTitle" to "Модов",
        "home.serversTitle" to "Серверов",
        "login.step" to "ШАГ 1 ИЗ 2",
        "login.title" to "Вход в аккаунт",
        "login.hint" to "Официальный вход Microsoft. Пароль вводится только на странице Microsoft — лаунчер его не видит.",
        "login.waiting" to "Ожидаем вход…",
        "login.nickname" to "Никнейм",
        "login.offline" to "Войти офлайн",
        "login.offlineBadge" to "Оффлайн-режим",
        "login.noPasswords" to "Никаких паролей на нашей стороне",
        "login.openingBrowser" to "Открываем браузер",
        "login.browserOpened" to "Страница входа Microsoft уже открыта",
        "login.enterCode" to "Введите код на странице",
        "login.codeValid" to "Код действует 15 минут",
        "login.returnToLauncher" to "Вернитесь в лаунчер",
        "login.profileSynced" to "Профиль и скины подтянутся автоматически",
        "servers.search" to "Поиск…",
        "servers.findWorlds" to "Найти миры",
        "servers.tabMine" to "Мои серверы",
        "servers.tabPublic" to "Публичные",
        "servers.tabLan" to "Локальная сеть",
        "servers.tabHistory" to "История",
        "servers.headingMine" to "Избранные серверы",
        "servers.headingPublic" to "Куда пойти играть",
        "servers.headingLan" to "Миры в локальной сети",
        "servers.headingHistory" to "Недавние подключения",
        "servers.emptyTitle" to "Список пуст",
        "servers.emptyBody" to "Добавьте сервер по адресу и порту — или сыграйте на одном из публичных.",
        "servers.publicEmptyTitle" to "Публичный список не загружен",
        "servers.publicEmptyBody" to "Каталог публичных серверов встроен в лаунчер и появится здесь после перезапуска.",
        "servers.connectByAddress" to "Подключиться по адресу",
        "servers.manualHint" to "Если мир не объявляет себя автоматически, введите адрес и порт вручную.",
        "servers.pollingLan" to "Опрос локальной сети…",
        "servers.noLan" to "Открытых миров не найдено. Запустите мир с включённой сетевой игрой или откройте его для сети в меню паузы.",
        "servers.historyEmptyTitle" to "История пуста",
        "servers.historyEmptyBody" to "Здесь появятся серверы, которые ответили на проверку состояния.",
        "servers.checkNow" to "Проверить сейчас",
        "servers.offline" to "Офлайн",
        "servers.noResponse" to "Нет ответа",
        "servers.seen" to "был %1\$s",
        "servers.latency" to "%1\$d мс",
        "servers.public" to "Публичный",
        "servers.own" to "Свой",
        "servers.validationSpace" to "Адрес не может содержать пробелы.",
        "servers.validationHttp" to "Укажите адрес без http:// — только хост.",
        "servers.validationPortNumber" to "Порт должен быть числом.",
        "servers.validationPortRange" to "Порт должен быть от 1 до 65535.",
        "servers.newServer" to "Новый сервер",
        "servers.editServer" to "Изменить сервер",
        "servers.myServer" to "Мой сервер",
        "servers.address" to "Адрес",
        "servers.port" to "Порт",
        "servers.group" to "Группа",
        "servers.myServers" to "Мои серверы",
        "servers.searchPlaceholder" to "Поиск по названию, режиму или ввод IP-адреса…",
        "servers.clearSearch" to "Очистить поиск",
        "servers.loadingCatalog" to "Загрузка каталога серверов…",
        "servers.catalogCount" to "Каталог: %1\$d серверов",
        "servers.refreshCatalog" to "Обновить каталог",
        "servers.filterAll" to "Все",
        "servers.filterOnline" to "Онлайн",
        "servers.sortPlayers" to "По игрокам",
        "servers.sortPing" to "По пингу",
        "servers.sortName" to "По имени",
        "servers.directTitle" to "Проверка по адресу",
        "servers.directOnline" to "Сервер отвечает",
        "servers.directOffline" to "Сервер не отвечает",
        "servers.addToMine" to "В мои серверы",
        "servers.addedToMine" to "В избранном",
        "servers.resultsCount" to "Найдено: %1\$d",
        "servers.searchEmptyTitle" to "Ничего не найдено",
        "servers.searchEmptyBody" to "Попробуйте другой запрос, название режима или введите IP-адрес сервера.",
        "settings.trayOnClose" to "Сворачивать в трей при закрытии",
        "settings.trayOnCloseHint" to "Кнопка закрытия скрывает лаунчер в системный трей; «Выход» в трее завершает программу.",
        "tray.minimizeToTray" to "Сворачивать в трей",
        "tray.exit" to "Выход",
        "theme.snowCaps" to "Снег на кнопках и карточках",
        "theme.snowCapsHint" to "Снежные шапки на основных кнопках и тонкий снежный наплыв по верхнему краю карточек",
        "theme.santaHat" to "Новогодняя шапочка на аватарке",
        "theme.santaHatHint" to "Векторная шапка Санты поверх аватарки в боковом меню и аккаунтах",
        "nav.home" to "Главная",
        "nav.library" to "Библиотека",
        "nav.servers" to "Серверы",
        "nav.monitoring" to "Мониторинг",
        "nav.settings" to "Настройки",
        "catalog.prevPage" to "← Назад",
        "catalog.nextPage" to "Вперёд →",
        "catalog.pageOf" to "Стр. %1\$d из %2\$d",
        "catalog.pageNumber" to "Стр. %1\$d",
        "catalog.resultsCount" to "Найдено: %1\$d",
        "catalog.loadingPage" to "Загрузка страницы %1\$d…",
        "webInstall.title" to "Установить из интернета",
        "webInstall.urlPlaceholder" to "Ссылка Modrinth, CurseForge или прямой .jar / .zip / .mrpack…",
        "webInstall.install" to "Установить",
        "webInstall.installing" to "Установка…",
        "webInstall.openBrowser" to "Найти в браузере",
        "webInstall.autoWatch" to "Авто-подхват из Загрузок",
        "webInstall.autoWatchHint" to "Скачайте мод в браузере — лаунчер сам предложит установить его в сборку",
        "webInstall.pendingTitle" to "Найден файл: %1\$s",
        "webInstall.installInto" to "Установить в %1\$s",
        "webInstall.hide" to "Скрыть",
        "webInstall.kindMod" to "Мод",
        "webInstall.kindShader" to "Шейдер",
        "webInstall.kindResourcepack" to "Ресурспак",
        "webInstall.kindDatapack" to "Датапак",
        "webInstall.kindModpack" to "Сборка",
        "webInstall.dropTitle" to "Отпустите файл для установки",
        "webInstall.dropHint" to "Поддерживаются .jar, .zip (шейдеры, ресурспаки, датапаки) и .mrpack",
        "webInstall.selectInstanceFirst" to "Сначала выберите сборку для установки.",
        "webInstall.depsSuffix" to " (+%1\$d зависимостей)",
        "webInstall.installedBanner" to "Установлено в «%1\$s»: %2\$s%3\$s",
        "webInstall.modpackReady" to "Сборка «%1\$s» готова к импорту из %2\$s",
        "webInstall.badUrl" to "Некорректная ссылка.",
        "webInstall.unsupportedFile" to "Неподдерживаемый тип файла. Поддерживаются .jar, .zip и .mrpack.",
        "webInstall.incompatibleVersion" to "Нет совместимой версии для выбранной версии Minecraft.",
        "webInstall.incompatibleLoader" to "Файл несовместим с загрузчиком выбранной сборки.",
        "webInstall.notFound" to "Проект или файл не найден по указанной ссылке.",
        "webInstall.distributionForbidden" to "Автор запретил скачивание через сторонние лаунчеры. Скачайте файл в браузере.",
        "webInstall.sizeLimit" to "Файл превышает допустимый размер для автоматической установки.",
        "webInstall.networkError" to "Сетевая ошибка при скачивании файла. Проверьте подключение и повторите.",
        "webInstall.ioError" to "Не удалось сохранить файл на диск.",
        "settings.updates" to "Обновления",
        "update.cardTitle" to "Обновления лаунчера",
        "update.cardSubtitle" to "Проверка релизов GitHub и контроль целостности SHA-256.",
        "update.currentVersion" to "Текущая версия: %1\$s",
        "update.channelBeta" to "Бета-канал",
        "update.channelStable" to "Стабильный канал",
        "update.includePrereleases" to "Участвовать в бета-обновлениях",
        "update.includePrereleasesHint" to "Получать предрелизные сборки (-beta, -rc) из GitHub Releases.",
        "update.checkButton" to "Проверить обновления",
        "update.checking" to "Проверка обновлений…",
        "update.upToDate" to "Установлена актуальная версия (%1\$s).",
        "update.availableTitle" to "Доступна новая версия %1\$s",
        "update.availableBanner" to "Доступно обновление Lumen Launcher %1\$s",
        "update.openDetails" to "Подробнее",
        "update.whatsNew" to "Что нового",
        "update.noNotes" to "Описание изменений не указано в релизе.",
        "update.updateNow" to "Обновить сейчас",
        "update.remindLater" to "Напомнить позже",
        "update.downloadBrowser" to "Скачать вручную в браузере",
        "update.downloading" to "Загрузка: %1\$d%% (%2\$s / %3\$s)",
        "update.downloadingUnknown" to "Загрузка: %1\$s…",
        "update.verifying" to "Проверка целостности SHA-256…",
        "update.installing" to "Запуск установщика обновления…",
        "update.cancelled" to "Загрузка обновления отменена.",
        "update.errorOffline" to "Нет связи с GitHub. Проверьте интернет или скачайте вручную.",
        "update.errorRateLimited" to "GitHub временно ограничил запросы (rate limit). Повторите позже или скачайте вручную.",
        "update.errorNotFound" to "Релизы для этого репозитория ещё не опубликованы.",
        "update.errorParse" to "Не удалось распознать ответ GitHub Releases.",
        "update.errorTooOld" to "Требуется ручная переустановка — скачайте новый установщик в браузере.",
        "update.errorGeneric" to "Не удалось проверить обновления. Попробуйте позже.",
        "update.errorIntegrity" to "Контрольная сумма SHA-256 не совпала — скачанный файл удалён. Скачайте установщик вручную.",
        "update.errorLaunch" to "Не удалось запустить установщик: %1\$s",
        "update.sha256Badge" to "SHA-256",
        "support.title" to "Поддержка и обратная связь",
        "support.subtitle" to "Экспорт очищенного ZIP-отчёта (логи, последний краш, ОС, ОЗУ, Java) без токенов и имени пользователя.",
        "support.exportBundle" to "Экспорт Support Bundle (ZIP)",
        "support.exporting" to "Сборка архива…",
        "support.exportSuccess" to "Отчёт поддержки сохранён: %1\$s",
        "support.exportFailed" to "Не удалось собрать отчёт поддержки: %1\$s",
        "support.reportIssue" to "Сообщить о проблеме",
        "support.saveDialogTitle" to "Сохранить отчёт поддержки",
        "update.titleBarPill" to "Обновить до v%1\$s",
        "playtime.hoursMinutes" to "%1\$dч %2\$dм",
        "playtime.minutesOnly" to "%1\$dм",
        "modUpdate.checkButton" to "Проверить обновления модов",
        "modUpdate.checking" to "Проверка модов…",
        "modUpdate.noLoader" to "Для проверки обновлений модов нужен загрузчик (Fabric, Forge, NeoForge или Quilt).",
        "modUpdate.noneFound" to "Все моды актуальны.",
        "modUpdate.foundCount" to "Найдено обновлений модов: %1\$d.",
        "modUpdate.checkError" to "Не удалось проверить обновления модов: %1\$s",
        "modUpdate.updateAllCount" to "Обновить все (%1\$d)",
        "modUpdate.autoBackupWorlds" to "Бэкап миров",
        "modUpdate.backingUpWorlds" to "Создание бэкапа миров перед обновлением модов…",
        "modUpdate.backingUp" to "Бэкап %1\$d/%2\$d: %3\$s…",
        "modUpdate.downloading" to "Обновление %1\$d/%2\$d: %3\$s…",
        "modUpdate.doneAll" to "Обновлено модов: %1\$d. Резервная копия сохранена.",
        "modUpdate.donePartial" to "Обновлено: %1\$d, ошибок: %2\$d. Старые файлы сохранены в бэкапе.",
        "modUpdate.batchError" to "Массовое обновление модов не удалось: %1\$s",
        "modUpdate.rollback" to "Откатить",
        "modUpdate.rollingBack" to "Откат последнего обновления модов…",
        "modUpdate.rollbackDone" to "Восстановлено модов: %1\$d (бэкап %2\$s).",
        "modUpdate.rollbackError" to "Не удалось откатить моды: %1\$s",
        "modUpdate.openBackupFolder" to "Папка бэкапа",
        "preset.sectionTitle" to "Пресеты оптимизации",
        "preset.lowEnd.title" to "Слабый ПК",
        "preset.lowEnd.desc" to "Sodium, Lithium, FerriteCore и аналоги",
        "preset.graphics.title" to "Красивая графика",
        "preset.graphics.desc" to "Оптимизация + Iris / Oculus для шейдеров",
        "preset.pvp.title" to "PvP",
        "preset.pvp.desc" to "Высокий FPS без тяжёлых эффектов",
        "preset.starting" to "Подбор модов пресета…",
        "preset.resolving" to "Подбор %1\$d/%2\$d: %3\$s…",
        "preset.installing" to "Установка %1\$d/%2\$d: %3\$s…",
        "preset.noLoader" to "Выберите загрузчик (Fabric, Forge, NeoForge или Quilt), чтобы установить пресет.",
        "preset.done" to "Пресет применён: установлено %1\$d, уже было %2\$d.",
        "preset.doneWithSkipped" to "Пресет применён: установлено %1\$d, уже было %2\$d. Пропущены: %3\$s.",
        "preset.error" to "Не удалось применить пресет: %1\$s",
        "screenshots.title" to "Скриншоты",
        "screenshots.refresh" to "Обновить",
        "screenshots.openFolder" to "Открыть папку",
        "screenshots.empty" to "В папке screenshots пока нет снимков.",
        "screenshots.loadingThumb" to "Загрузка…",
        "screenshots.open" to "Открыть",
        "screenshots.copyShort" to "Копировать в буфер",
        "screenshots.copied" to "Скриншот скопирован в буфер: %1\$s",
        "screenshots.copyError" to "Не удалось скопировать скриншот в буфер обмена.",
        "worlds.backupSingle" to "ZIP-бэкап",
        "worlds.backingUp" to "Сохранение…",
        "worlds.backupSingleSuccess" to "Бэкап мира «%1\$s» сохранён: %2\$s",
        "worlds.notFound" to "Выбранный мир не найден.",
        "worlds.autoBackupBeforeModUpdate" to "Авто-бэкап миров перед массовым обновлением модов",
        "nav.help" to "Помощь",
        "cloud.presence" to "В разделе помощи Lumen Cloud",
        "cloud.screenTitle" to "Поддержка и ИИ-помощник",
        "cloud.statusOnline" to "Онлайн",
        "cloud.statusOffline" to "Нет связи",
        "cloud.statusNotConfigured" to "Не подключено",
        "cloud.notConfigured" to "Облачный сервис ещё не подключён",
        "cloud.notConfiguredHint" to "Укажите URL Lumen Cloud в Настройках → Аккаунты или восстановите адрес по умолчанию.",
        "cloud.openSettings" to "Открыть настройки",
        "cloud.urlInvalid" to "Некорректный URL Lumen Cloud. Используйте https:// (или http://127.0.0.1 для локального теста).",
        "cloud.urlSaved" to "URL Lumen Cloud сохранён.",
        "cloud.urlDisabled" to "Lumen Cloud отключён.",
        "cloud.urlReset" to "Восстановлен URL Lumen Cloud по умолчанию.",
        "cloud.tab.ai" to "ИИ-помощник",
        "cloud.tab.tickets" to "Тикеты",
        "cloud.tab.ticketsUnread" to "Тикеты (%1\$d)",
        "cloud.tab.staff" to "Панель хелпера",
        "cloud.tab.team" to "Команда",
        "cloud.role.user" to "Игрок",
        "cloud.role.helper" to "Хелпер",
        "cloud.role.owner" to "Владелец",
        "cloud.ticketStatus.open" to "Открыт",
        "cloud.ticketStatus.in_progress" to "В работе",
        "cloud.ticketStatus.closed" to "Закрыт",
        "cloud.signInTitle" to "Вход в Lumen Cloud",
        "cloud.registerTitle" to "Регистрация в Lumen Cloud",
        "cloud.authSubtitle" to "Единый аккаунт поддержки для ИИ-помощника и тикетов. Токен сессии защищён Windows DPAPI.",
        "cloud.usernamePlaceholder" to "Никнейм (3–24 символа)",
        "cloud.passwordPlaceholder" to "Пароль (от 8 символов)",
        "cloud.signIn" to "Войти",
        "cloud.register" to "Создать аккаунт",
        "cloud.signOut" to "Выйти",
        "cloud.switchToRegister" to "Нет аккаунта? Регистрация",
        "cloud.switchToSignIn" to "Уже есть аккаунт? Войти",
        "cloud.privacyNotice" to "Логи и краш-отчёты автоматически очищаются от токенов и путей пользователя перед отправкой.",
        "cloud.signedInAs" to "Вы вошли в Lumen Cloud как @%1\$s.",
        "cloud.authValidationHint" to "Укажите никнейм (от 3 символов) и пароль (от 8 символов).",
        "cloud.authRequired" to "Войдите в аккаунт Lumen Cloud, чтобы продолжить.",
        "cloud.errorOffline" to "Нет связи с сервером Lumen Cloud. Проверьте интернет и повторите позже.",
        "cloud.errorBadCredentials" to "Неверный никнейм или пароль.",
        "cloud.errorSessionExpired" to "Сессия истекла. Войдите снова.",
        "cloud.errorBadBootstrapSecret" to "Неверный секретный ключ владельца.",
        "cloud.errorForbidden" to "Недостаточно прав для этого действия.",
        "cloud.errorNotFound" to "Запись не найдена на сервере.",
        "cloud.errorUsernameTaken" to "Этот никнейм уже занят.",
        "cloud.errorOwnerAlreadyClaimed" to "Владелец этого сервера уже назначен.",
        "cloud.errorTicketClosed" to "Тикет закрыт. Переоткройте его, чтобы ответить.",
        "cloud.errorConflict" to "Конфликт состояния. Обновите данные и попробуйте снова.",
        "cloud.errorTooLarge" to "Вложение превышает допустимый размер сервера.",
        "cloud.errorRateLimited" to "Слишком много запросов. Подождите немного и попробуйте снова.",
        "cloud.errorAiLimit" to "Дневной лимит запросов к ИИ исчерпан. Попробуйте завтра.",
        "cloud.errorAiNotConfigured" to "ИИ-помощник пока не настроен на сервере Lumen Cloud.",
        "cloud.errorValidation" to "Проверьте корректность введённых данных.",
        "cloud.errorGeneric" to "Ошибка обращения к Lumen Cloud. Попробуйте позже.",
        "cloud.ai.assistantName" to "ИИ-помощник Lumen",
        "cloud.ai.you" to "Вы",
        "cloud.ai.contextPill" to "MC %1\$s · %2\$s · %3\$d модов",
        "cloud.ai.remainingToday" to "Осталось сегодня: %1\$d",
        "cloud.ai.clearChat" to "Очистить чат",
        "cloud.ai.quickCrash" to "Почему не запускается?",
        "cloud.ai.quickFps" to "Как поднять FPS?",
        "cloud.ai.quickMods" to "Подобрать моды под сборку",
        "cloud.ai.emptyTitle" to "Спросите про моды, FPS или сбои",
        "cloud.ai.emptyHint" to "Контекст активной сборки передаётся безопасно — без токенов и личных путей.",
        "cloud.ai.thinking" to "ИИ анализирует запрос…",
        "cloud.ai.inputPlaceholder" to "Напишите вопрос… (Enter для отправки)",
        "cloud.ai.send" to "Отправить",
        "cloud.ai.analyzeCrash" to "Разобрать краш с ИИ",
        "cloud.ai.crashAutoPrompt" to "Разбери приложенный краш-лог Minecraft: объясни причину сбоя и предложи конкретные шаги для исправления.",
        "cloud.ai.signInForCrash" to "Войдите в Lumen Cloud — сразу после входа ИИ разберёт ваш последний краш-лог.",
        "cloud.ai.noCrashFound" to "Краш-логи для активной сборки не найдены. Запустите игру или откройте папку логов.",
        "cloud.tickets.create" to "Создать тикет",
        "cloud.tickets.createTitle" to "Новый тикет в поддержку",
        "cloud.tickets.subjectPlaceholder" to "Тема (например: краш при запуске сборки)",
        "cloud.tickets.messagePlaceholder" to "Опишите проблему и шаги для воспроизведения…",
        "cloud.tickets.attachBundle" to "Прикрепить очищенный Support Bundle / логи",
        "cloud.tickets.submit" to "Отправить тикет",
        "cloud.tickets.submitting" to "Отправка…",
        "cloud.tickets.cancel" to "Отмена",
        "cloud.tickets.validationError" to "Укажите тему (от 3 символов) и текст сообщения.",
        "cloud.tickets.created" to "Тикет #%1\$d создан.",
        "cloud.tickets.empty" to "У вас пока нет тикетов.",
        "cloud.tickets.selectHint" to "Выберите тикет слева, чтобы посмотреть переписку.",
        "cloud.tickets.attachmentHeader" to "Вложение: %1\$s",
        "cloud.tickets.showAttachment" to "Показать лог",
        "cloud.tickets.hideAttachment" to "Скрыть лог",
        "cloud.tickets.replyPlaceholder" to "Введите ответ…",
        "cloud.tickets.sendReply" to "Ответить",
        "cloud.tickets.close" to "Закрыть тикет",
        "cloud.tickets.reopen" to "Переоткрыть",
        "cloud.tickets.closedNotice" to "Тикет закрыт. Переоткройте его, чтобы продолжить переписку.",
        "cloud.tickets.closedBanner" to "Тикет #%1\$d закрыт.",
        "cloud.tickets.reopenedBanner" to "Тикет #%1\$d переоткрыт.",
        "cloud.staff.empty" to "В очереди пока нет тикетов по выбранному фильтру.",
        "cloud.staff.authorOnly" to "Автор: @%1\$s",
        "cloud.staff.authorAndHelper" to "@%1\$s · в работе у @%2\$s",
        "cloud.staff.assignedTo" to "Ответственный: @%1\$s",
        "cloud.staff.claim" to "Взять в работу",
        "cloud.staff.claimedBanner" to "Тикет #%1\$d закреплён за вами.",
        "cloud.team.title" to "Управление командой",
        "cloud.team.subtitle" to "Назначайте и снимайте права хелпера прямо из лаунчера.",
        "cloud.team.searchPlaceholder" to "Поиск пользователя по нику…",
        "cloud.team.empty" to "Пользователи не найдены.",
        "cloud.team.promoteHelper" to "Назначить хелпером",
        "cloud.team.revokeHelper" to "Снять права",
        "cloud.team.confirmTitle" to "Подтверждение смены роли",
        "cloud.team.confirmPromoteBody" to "Выдать пользователю @%1\$s права хелпера (доступ к очереди тикетов)?",
        "cloud.team.confirmDemoteBody" to "Снять права хелпера с пользователя @%1\$s?",
        "cloud.team.promoted" to "Пользователь @%1\$s назначен хелпером.",
        "cloud.team.demoted" to "С пользователя @%1\$s сняты права хелпера.",
        "cloud.ownerClaimed" to "Роль владельца успешно активирована.",
        "cloud.ownerBootstrapTitle" to "Активация роли владельца (одноразовый OWNER_BOOTSTRAP_SECRET)",
        "cloud.ownerBootstrapPlaceholder" to "Секретный ключ владельца…",
        "cloud.ownerBootstrapButton" to "Активировать",
        "cloud.settings.title" to "Аккаунт поддержки (Lumen Cloud)",
        "cloud.settings.subtitle" to "Доступ к ИИ-помощнику, тикетам и панели хелпера. Токен хранится в Windows DPAPI.",
        "cloud.settings.openHelp" to "Открыть «Помощь»",
        "cloud.settings.urlLabel" to "Адрес сервера Lumen Cloud",
        "cloud.settings.urlPlaceholder" to "https://lumen-cloud.example.workers.dev",
        "cloud.settings.saveUrl" to "Сохранить URL",
        "cloud.settings.resetUrl" to "Сбросить URL",
        "share.shareButton" to "Поделиться кодом",
        "share.importButton" to "Импорт по коду",
        "share.dialogTitle" to "Lumen Share — поделиться сборкой",
        "share.dialogSubtitle" to "Публикуется только чистый манифест: версия MC, загрузчик и ID модов Modrinth/CurseForge. Пути, миры и ключи не передаются.",
        "share.instanceSummary" to "%1\$s · %2\$s %3\$s",
        "share.generate" to "Создать код",
        "share.generating" to "Создание кода…",
        "share.codeReadyLabel" to "Код для друзей",
        "share.copyCode" to "Скопировать код",
        "share.copied" to "Код %1\$s скопирован в буфер обмена.",
        "share.copyError" to "Не удалось скопировать код.",
        "share.modsIncluded" to "Модов в манифесте: %1\$d",
        "share.omittedLocal" to "Локальные моды без каталога пропущены: %1\$s",
        "share.signInRequired" to "Войдите в аккаунт Lumen Cloud (раздел «Помощь»), чтобы поделиться сборкой.",
        "share.createdBanner" to "Сборка опубликована! Код: %1\$s",
        "share.createError" to "Не удалось опубликовать сборку.",
        "share.importTitle" to "Импорт сборки по коду",
        "share.importSubtitle" to "Введите короткий код формата LMN-XXXX. Лаунчер создаст новую сборку и скачает совместимые моды.",
        "share.codePlaceholder" to "LMN-XXXX",
        "share.customNamePlaceholder" to "Своё название сборки (необязательно)",
        "share.importAction" to "Импортировать",
        "share.importing" to "Импорт…",
        "share.invalidCode" to "Некорректный код. Используйте формат LMN-XXXX.",
        "share.notFound" to "Сборка с кодом %1\$s не найдена.",
        "share.stageFetching" to "Загрузка манифеста %1\$s…",
        "share.stageCreating" to "Создание сборки «%1\$s» (%2\$s %3\$s)…",
        "share.stageInstalling" to "Загрузка мода %1\$d/%2\$d: %3\$s…",
        "share.importDone" to "Сборка «%1\$s» импортирована: установлено модов %2\$d.",
        "share.importDonePartial" to "Сборка «%1\$s» импортирована: установлено %2\$d, пропущено %3\$d.",
        "share.importResultTitle" to "Готово: «%1\$s» (%2\$s)",
        "share.importInstalledCount" to "Установлено модов: %1\$d",
        "share.importSkippedList" to "Не удалось скачать: %1\$s",
        "rpc.menuDetails" to "В меню Lumen Launcher",
        "rpc.playingDetails" to "Играет в %1\$s • %2\$s %3\$s",
        "rpc.playingState" to "Minecraft · Lumen Launcher",
        "skin.uploadCustomPng" to "Загрузить свой PNG-скин",
        "skin.localSaved" to "Локальный скин сохранён: %1\$s",
        "skin.previewFlipHint" to "Нажмите на превью, чтобы повернуть персонажа спереди/сзади. Поддерживаются PNG 64×64 и 64×32.",
        "skin.offlineLocalHint" to "Для офлайн-профиля скин сохраняется локально в %%APPDATA%%\\Lumen\\skins\\. Нажмите на превью, чтобы повернуть персонажа.",
        "catalog.sourceAll" to "Все источники",
        "catalog.versionFilterInstance" to "Версия MC: %1\$s",
        "catalog.versionFilterAll" to "Все версии MC",
        "shaderPrompt.title" to "Нужен загрузчик шейдеров",
        "shaderPrompt.bodyWithLoader" to "Для работы шейдера «%1\$s» в сборке «%2\$s» (%3\$s %4\$s) нужен мод %5\$s. Установить его автоматически вместе с шейдером?",
        "shaderPrompt.bodyNoLoader" to "В сборке «%2\$s» (Minecraft %3\$s) не выбран загрузчик модов (Fabric, NeoForge, Quilt или Forge), поэтому Iris/Oculus нельзя поставить автоматически. Вы можете скачать только архив шейдера «%1\$s» в папку shaderpacks/.",
        "shaderPrompt.installAuto" to "Установить %1\$s автоматически",
        "shaderPrompt.shaderOnly" to "Только скачать шейдер",
        "shaderPrompt.installingLoader" to "Установка %1\$s…",
        "shaderPrompt.loaderUnavailable" to "Шейдер установлен, но совместимая сборка %1\$s для MC %2\$s не найдена.",
        "shaderPrompt.installedBoth" to "Установлены «%1\$s» и %2\$s.",
        "instanceContent.cardTitle" to "Шейдеры и ресурспаки сборки",
        "instanceContent.shadersTab" to "Шейдеры (%1\$d)",
        "instanceContent.resourcepacksTab" to "Ресурспаки (%1\$d)",
        "instanceContent.emptyShaders" to "В этой сборке пока нет установленных шейдеров.",
        "instanceContent.emptyResourcepacks" to "В этой сборке пока нет установленных ресурспаков.",
        "instanceContent.openShadersFolder" to "Открыть shaderpacks",
        "instanceContent.openResourcepacksFolder" to "Открыть resourcepacks",
        "instanceContent.openModsFolder" to "Открыть mods",
        "installed.filterAll" to "Все (%1\$d)",
        "installed.filterMods" to "Моды (%1\$d)",
        "installed.filterShaders" to "Шейдеры (%1\$d)",
        "installed.filterResourcepacks" to "Ресурспаки (%1\$d)",
        "installed.filterDatapacks" to "Датапаки (%1\$d)",
        "modToggle.on" to "Вкл",
        "modToggle.off" to "Выкл",
        "modToggle.conflictError" to "Конфликт имён файла мода: в папке одновременно лежат активная и .disabled версии (%1\$s).",
        "deps.checkButton" to "Проверить зависимости",
        "deps.checking" to "Проверка зависимостей…",
        "deps.allSatisfied" to "Все обязательные зависимости установлены (%1\$d модов проверено).",
        "deps.missingBanner" to "Найдены недостающие библиотеки: %1\$d.",
        "deps.missingSummaryTitle" to "Недостающие библиотеки (%1\$d): %2\$s",
        "deps.installAllButton" to "Доустановить все (%1\$d)",
        "deps.installing" to "Установка библиотек…",
        "deps.installedDone" to "Недостающие библиотеки установлены: %1\$d.",
        "deps.missingForMod" to "Не хватает: %1\$s",
        "deps.error" to "Не удалось проверить зависимости: %1\$s",
        "clone.button" to "Клонировать сборку",
        "clone.shortButton" to "Клонировать",
        "clone.dialogTitle" to "Клонировать сборку",
        "clone.dialogSubtitle" to "Создаёт независимую копию «%1\$s» со всеми модами, шейдерами, ресурспаками и настройками.",
        "clone.newNameLabel" to "Новое имя сборки",
        "clone.newNamePlaceholder" to "Введите название копии",
        "clone.copySuffix" to "копия",
        "clone.includeSaves" to "Копировать миры (saves)",
        "clone.includeSavesHint" to "По умолчанию выключено, чтобы не дублировать гигабайты сохранений.",
        "clone.includeSavesSize" to "Размер папки saves: %1\$d МБ",
        "clone.action" to "Клонировать",
        "clone.cloningProgress" to "Копирование файлов (%1\$d)…",
        "clone.doneBanner" to "Сборка «%1\$s» клонирована.",
        "clone.cancelledBanner" to "Клонирование сборки отменено.",
        "clone.error" to "Не удалось клонировать сборку: %1\$s",
        "memory.recommendedZone" to "Рекомендуемая зона: %1\$s ГБ",
        "memory.systemInfo" to "ОЗУ ПК: %1\$s ГБ · резерв системе: %2\$s ГБ · модов: %3\$d",
        "memory.pickOptimal" to "Подобрать оптимально",
        "memory.optimalApplied" to "Подобран оптимальный объём ОЗУ: %1\$d МБ (%2\$s ГБ).",
        "jvmPreset.label" to "Пресет аргументов JVM",
        "jvmPreset.standard" to "Стандартные",
        "jvmPreset.aikar" to "Aikar's (G1GC — меньше фризов)",
        "jvmPreset.zgc" to "ZGC (для Java 21+)",
        "jvmPreset.zgcFallbackWarning" to "Для ZGC нужна Java 21+, а выбрана Java %1\$d. Выполнен безопасный откат к Aikar's (G1GC).",
        "extImport.button" to "Импорт из другого лаунчера",
        "extImport.dialogTitle" to "Импорт сборки из другого лаунчера",
        "extImport.dialogSubtitle" to "Находит сборки Official, Prism/MultiMC, Modrinth App и TLauncher только для чтения. Файлы аккаунтов и токены никогда не копируются.",
        "extImport.scanning" to "Поиск сборок других лаунчеров…",
        "extImport.refresh" to "Пересканировать",
        "extImport.pickFolder" to "Выбрать папку",
        "extImport.pickArchive" to "Выбрать .mrpack / .zip",
        "extImport.pickFolderTitle" to "Выберите папку сборки Minecraft",
        "extImport.emptyDetected" to "Сборки в стандартных путях не найдены. Выберите папку или архив .mrpack / .zip вручную.",
        "extImport.sourceOfficial" to "Официальный лаунчер",
        "extImport.sourcePrism" to "Лаунчер Prism / MultiMC",
        "extImport.sourceModrinth" to "Приложение Modrinth",
        "extImport.sourceTLauncher" to "Профиль TLauncher",
        "extImport.sourceCustomFolder" to "Папка вручную",
        "extImport.sourceMrpack" to "Архив .mrpack",
        "extImport.sourceZip" to "Архив .zip",
        "extImport.profileMeta" to "MC %1\$s · %2\$s · модов: %3\$d",
        "extImport.vanilla" to "Ванильная",
        "extImport.nameLabel" to "Имя новой сборки",
        "extImport.namePlaceholder" to "Введите название сборки",
        "extImport.optionMods" to "Перенести моды",
        "extImport.optionConfig" to "Перенести конфиги",
        "extImport.optionSaves" to "Перенести миры",
        "extImport.optionSavesSize" to "Размер миров: %1\$d МБ",
        "extImport.action" to "Импортировать",
        "extImport.progressScanning" to "Подготовка импорта «%1\$s»…",
        "extImport.progressCopying" to "Копирование файлов: %1\$d из %2\$d",
        "extImport.progressDownloading" to "Загрузка модпака: %1\$d из %2\$d (%3\$s)",
        "extImport.doneBanner" to "Сборка «%1\$s» импортирована (файлов: %2\$d, загружено: %3\$d).",
        "extImport.doneWithSkippedSecrets" to "Сборка «%1\$s» импортирована (файлов: %2\$d, загружено: %3\$d; пропущено секретных файлов: %4\$d).",
        "extImport.cancelled" to "Импорт сборки отменён.",
        "extImport.error" to "Не удалось импортировать сборку: %1\$s",
        "extImport.noOptionsSelected" to "Выберите хотя бы один пункт для переноса (моды, конфиги или миры).",
        "servers.refreshStatuses" to "Обновить статусы",
        "servers.refreshingStatuses" to "Обновление…",
        "servers.playOnServer" to "Играть на сервере",
        "servers.boundInstanceLabel" to "Привязанная сборка",
        "servers.boundInstanceActive" to "Активная сборка (по умолчанию)",
        "servers.boundInstanceTag" to "Сборка: %1\$s",
        "servers.pingQualityGood" to "Отличный пинг",
        "servers.pingQualityMedium" to "Средний пинг",
        "servers.pingQualityPoor" to "Высокий пинг",
        "servers.invalidAddress" to "Некорректный адрес или порт сервера.",
        "announcement.badge" to "Анонс",
        "announcement.openLink" to "Подробнее",
        "announcement.dismiss" to "Скрыть",
        "announcement.cardTitle" to "Анонс на Главной",
        "announcement.cardSubtitle" to "Показывается всем пользователям на экране «Главная» в виде компактной плашки.",
        "announcement.activeLabel" to "Активный анонс",
        "announcement.noneActive" to "Сейчас на Главной нет активного анонса.",
        "announcement.titlePlaceholder" to "Заголовок (до 80 символов)",
        "announcement.bodyPlaceholder" to "Текст анонса (до 280 символов)",
        "announcement.ctaLabelPlaceholder" to "Подпись кнопки (опц., до 32)",
        "announcement.ctaUrlPlaceholder" to "Ссылка https://... (опц.)",
        "announcement.publish" to "Опубликовать",
        "announcement.publishing" to "Публикация…",
        "announcement.clearActive" to "Снять текущий анонс",
        "announcement.publishedBanner" to "Анонс опубликован на Главной.",
        "announcement.clearedBanner" to "Текущий анонс снят с Главной.",
        "announcement.invalidUrl" to "Ссылка кнопки должна быть публичным адресом https://.",
        "announcement.invalidFields" to "Укажите заголовок и текст анонса.",
        "share.codeBadge" to "Код сборки: %1\$s (v%2\$d)",
        "share.updateCodeButton" to "Обновить код (v%1\$d)",
        "share.updatingCode" to "Обновление кода…",
        "share.updatedBanner" to "Код %1\$s обновлён до версии v%2\$d.",
        "share.updateError" to "Не удалось обновить код сборки.",
        "share.checkSyncButton" to "Проверить обновления сборки",
        "share.syncDialogTitle" to "Синхронизация сборки с автором",
        "share.syncChecking" to "Проверяем обновления сборки у автора…",
        "share.syncVersionCompare" to "Код %1\$s · локально v%2\$d → у автора v%3\$d",
        "share.syncUpToDate" to "Сборка уже соответствует последней версии автора (v%1\$d).",
        "share.syncAddedHeader" to "Будут добавлены (%1\$d):",
        "share.syncUpdatedHeader" to "Будут обновлены (%1\$d):",
        "share.syncRemovedHeader" to "Будут удалены (%1\$d):",
        "share.syncBackupHint" to "Перед синхронизацией текущие .jar будут сохранены в .backup-mods/.",
        "share.syncConfirmButton" to "Синхронизировать с автором",
        "share.syncing" to "Синхронизация…",
        "share.syncStageBackup" to "Создаём резервную копию модов (%1\$d) в .backup-mods/…",
        "share.syncStageRemoving" to "Удаление %1\$d/%2\$d: %3\$s",
        "share.syncStageInstalling" to "Установка %1\$d/%2\$d: %3\$s",
        "share.syncDoneTitle" to "Сборка синхронизирована: v%1\$d → v%2\$d",
        "share.syncDoneStats" to "Добавлено/обновлено: %1\$d · удалено: %2\$d · в бэкапе: %3\$d",
        "share.syncDoneBanner" to "Сборка %1\$s синхронизирована до v%2\$d (бэкап в .backup-mods/).",
        "share.syncSkipped" to "Не удалось установить: %1\$s",
    )

    private val enText = mapOf(
        "ui.0001" to "Could not check the CurseForge key store.",
        "ui.0002" to "Could not save the theme: %1\$s",
        "ui.0003" to "Theme reset to default.",
        "ui.0004" to "Could not export the theme: %1\$s",
        "ui.0005" to "Theme saved to %1\$s",
        "ui.0006" to "Not a Lumen theme file: %1\$s",
        "ui.0007" to "Theme imported.",
        "ui.0008" to "PNG, JPG, JPEG, WebP and GIF are supported.",
        "ui.0009" to "Could not copy the image: %1\$s",
        "ui.0010" to "Could not read the theme — default applied.",
        "ui.0011" to "Settings",
        "ui.0012" to "Sign-in failed. Check your connection and try again.",
        "ui.0013" to "Could not load instances: %1\$s",
        "ui.0014" to "Instance name cannot be empty.",
        "ui.0015" to "Instance \"%1\$s\" created.",
        "ui.0016" to "Select a loader version.",
        "ui.0017" to "Installing instance profile…",
        "ui.0018" to "Profile not installed. Click \"Retry installation\".",
        "ui.0019" to "Instance \"%1\$s\" saved.",
        "ui.0020" to "Could not save the instance: %1\$s",
        "ui.0021" to "Installing %1\$s…",
        "ui.0022" to "Installing %1\$s %2\$s…",
        "ui.0023" to "Profile installed.",
        "ui.0024" to "Instance target rolled back.",
        "ui.0025" to "Settings saved.",
        "ui.0026" to "Instance \"%1\$s\" deleted.",
        "ui.0027" to "Select an instance first.",
        "ui.0028" to "Instance exported: %1\$s.",
        "ui.0029" to "Instance \"%1\$s\" imported (%2\$s",
        "ui.0030" to "Create instance",
        "ui.0031" to "Preparing…",
        "ui.0032" to "Checking session…",
        "ui.0033" to "Sign in or enable offline mode first.",
        "ui.0034" to "Reading profile %1\$s…",
        "ui.0035" to "Checking files…",
        "ui.0036" to "Checking Java…",
        "ui.0037" to "Backing up worlds…",
        "ui.0038" to "Launching Minecraft…",
        "ui.0039" to "Game exited with code %1\$s. %2\$s",
        "ui.0040" to "Could not launch the game: %1\$s",
        "ui.0041" to "Saved ID removed; the ID from LUMEN_DISCORD_CLIENT_ID is in effect.",
        "ui.0042" to "Discord application ID cleared: activity is not shown in Discord.",
        "ui.0043" to "Microsoft client ID cleared: Microsoft sign-in is unavailable.",
        "ui.0044" to "Microsoft client ID saved.",
        "ui.0045" to "CurseForge key saved.",
        "ui.0046" to "Saved key removed; the environment key is in effect.",
        "ui.0047" to "Saved key removed; the built-in key is in effect.",
        "ui.0048" to "CurseForge key removed: the CurseForge catalogue is unavailable.",
        "ui.0049" to "Environment CurseForge key revoked. Update LUMEN_CF_API_KEY ",
        "ui.0050" to "and restart the launcher.",
        "ui.0051" to "Built-in CurseForge key revoked. Enter your key in settings — ",
        "ui.0052" to "it takes priority over the built-in key.",
        "ui.0053" to "CurseForge key revoked. Enter a new key in settings or update the launcher.",
        "ui.0054" to "Open settings",
        "ui.0055" to "Discord Rich Presence has no application ID: create an app at ",
        "ui.0056" to "discord.com/developers/applications and paste its ID below — or set ",
        "ui.0057" to "the LUMEN_DISCORD_CLIENT_ID variable.",
        "ui.0058" to "Discord is not running or is unresponsive: activity is not shown.",
        "ui.0059" to "Playing Minecraft",
        "ui.0060" to "On the home screen",
        "ui.0061" to "Library · mods",
        "ui.0062" to "Library · shaders",
        "ui.0063" to "Library · resource packs",
        "ui.0064" to "Library · installed",
        "ui.0065" to "Library",
        "ui.0066" to "Servers · my",
        "ui.0067" to "Servers · public",
        "ui.0068" to "Servers · LAN",
        "ui.0069" to "Servers · history",
        "ui.0070" to "Servers",
        "ui.0071" to "Diagnostics",
        "ui.0072" to "Sign in to account",
        "ui.0073" to "Version file preparation did not finish.",
        "ui.0074" to "Microsoft session expired and could not be renewed. Sign in again.",
        "ui.0075" to "World backup created.",
        "ui.0076" to "World restored from %1\$s.",
        "ui.0077" to "Could not open the folder: %1\$s",
        "ui.0078" to "Search failed: %1\$s",
        "ui.0079" to "Resolving version…",
        "ui.0080" to "\"%1\$s\" has no version for %2\$s. ",
        "ui.0081" to "Change the game version or loader.",
        "ui.0082" to "This mod's dependencies cannot be resolved.",
        "ui.0083" to "Downloading %1\$s",
        "ui.0084" to "Installing %1\$s",
        "ui.0085" to "Done: %1\$s file(s)",
        "ui.0086" to "\"%1\$s\" installed in %2\$s.",
        "ui.0087" to "Installation failed: %1\$s",
        "ui.0088" to "\"%1\$s\" removed.",
        "ui.0089" to "mods folder",
        "ui.0090" to "shaderpacks folder",
        "ui.0091" to "resourcepacks folder",
        "ui.0092" to "Source unknown for \"%1\$s\" — reinstall manually.",
        "ui.0093" to "Looking for an update…",
        "ui.0094" to "Could not find \"%1\$s\" in the catalogue — the source may have moved.",
        "ui.0095" to "\"%1\$s\" is already up to date.",
        "ui.0096" to "\"%1\$s\" updated to %2\$s ",
        "ui.0097" to "in %1\$s.",
        "ui.0098" to "Update failed: %1\$s",
        "ui.0099" to "No entries of this type have a known source.",
        "ui.0100" to "Checking updates: %1\$s…",
        "ui.0101" to "No updates for this type.",
        "ui.0102" to "1 update found · Update all",
        "ui.0103" to "%1\$s updates found · Update all",
        "ui.0104" to "Server added.",
        "ui.0105" to "Server updated.",
        "ui.0106" to "Could not scan the local network: %1\$s",
        "ui.0107" to "LAN world",
        "ui.0108" to "LAN",
        "ui.0109" to "Retry",
        "ui.0110" to "Sign in again",
        "ui.0111" to "Install Java",
        "ui.0112" to "Open folder",
        "ui.0113" to "Logs",
        "ui.0114" to "Select version",
        "ui.0115" to "Check files",
        "ui.0116" to "Find mod",
        "ui.0117" to "Disable %1\$s",
        "ui.0118" to "Allocate %1\$s MB",
        "ui.0119" to "Java installed.",
        "ui.0120" to "Crash report not found — check the crash-reports folder.",
        "ui.0121" to "Memory increased to %1\$s MB.",
        "ui.0122" to "Integrity confirmed: %1\$s file(s) checked.",
        "ui.0123" to "Damaged or missing: %1\$s. Redownload these files.",
        "ui.0124" to "Bisect needs at least two enabled mods.",
        "ui.0125" to "Nothing to retry: these file errors are not transient.",
        "ui.0126" to "Retrying %1\$s file(s) of task \"%2\$s\"…",
        "ui.0127" to "Culprit found: %1\$s.",
        "ui.0128" to "Issue not reproduced — the mod is not at fault.",
        "ui.0129" to "Answers contradict each other — start the search over.",
        "ui.0130" to "Offline account",
        "ui.0131" to "Not selected",
        "ui.0132" to "Unexpected error.",
        "ui.0133" to "Worlds and backups",
        "ui.0134" to "Back up now",
        "ui.0135" to "This instance has no worlds yet.",
        "ui.0136" to "%1\$s min",
        "ui.0137" to "Seed: %1\$s · Time: %2\$s · %3\$s",
        "ui.0138" to "%1\$s achievements",
        "ui.0139" to "Backups: %1\$s (latest — %2\$s)",
        "ui.0140" to "Restore %1\$s",
        "ui.0141" to "Schematics",
        "ui.0142" to "size unknown",
        "ui.0143" to "%1\$s · %2\$s · %3\$s · %4\$s block(s)",
        "ui.0144" to "mode unknown",
        "ui.0145" to "Instance export and import",
        "ui.0146" to "Lumen ZIP or Modrinth .mrpack. Export excludes worlds unless selected.",
        "ui.0147" to " Import reads version, loader and file list, but not accounts or tokens.",
        "ui.0148" to "Include worlds in export",
        "ui.0149" to "Export instance",
        "ui.0150" to "Import archive",
        "ui.0151" to "Latest crash report",
        "ui.0152" to "Report not found — check the crash-reports folder in the instance.",
        "ui.0153" to "Suspected mods: %1\$s",
        "ui.0154" to "Memory: %1\$s → %2\$s MB",
        "ui.0155" to "Find mod by search",
        "ui.0156" to "Open logs",
        "ui.0157" to "Mod bisect",
        "ui.0158" to "Bisect disables half the mods, launches the game and asks whether the issue ",
        "ui.0159" to "remains. This finds a mod missing from the stack trace.",
        "ui.0160" to "Start search",
        "ui.0161" to "Enabled files: %1\$s of %2\$s. ",
        "ui.0162" to "Launch the instance and report whether the issue remains.",
        "ui.0163" to "Issue still occurs",
        "ui.0164" to "Fixed",
        "ui.0165" to "Back",
        "ui.0166" to "Close",
        "ui.0167" to "Run: did the issue remain?",
        "ui.0168" to "Culprit found: %1\$s",
        "ui.0169" to "Answers contradict each other",
        "ui.0170" to "Issue not reproduced",
        "ui.0171" to "Launch history",
        "ui.0172" to "No completed launches for this instance yet.",
        "ui.0173" to "%.0f s",
        "ui.0174" to "%.1f min",
        "ui.0175" to "success",
        "ui.0176" to "code %1\$s",
        "ui.0177" to "no log",
        "ui.0178" to "Task centre",
        "ui.0179" to "Installs and updates with progress, per-file errors and single-task retry.",
        "ui.0180" to "No tasks yet.",
        "ui.0181" to "done",
        "ui.0182" to "error",
        "ui.0183" to "cancelled",
        "ui.0184" to "running",
        "ui.0185" to "%1\$s/%2\$s file(s)",
        "ui.0186" to " · failed: %1\$s",
        "ui.0187" to "Retry files",
        "ui.0188" to "Mods, shaders, resource packs",
        "ui.0189" to "Source: Modrinth",
        "ui.0190" to "Source: CurseForge",
        "ui.0191" to "no instance",
        "ui.0192" to "Optional dependencies for \"%1\$s\"",
        "ui.0193" to "Install selected",
        "ui.0194" to "Continue without them",
        "ui.0195" to "These mods are optional: %1\$s works without them, but some ",
        "ui.0196" to "features may be unavailable. Select what you need.",
        "ui.0197" to "Instance",
        "ui.0198" to "No instances — create one in settings.",
        "ui.0199" to "Edit",
        "ui.0200" to "Mods",
        "ui.0201" to "Shaders",
        "ui.0202" to "Resource packs",
        "ui.0203" to "Installed",
        "ui.0204" to "Clear",
        "ui.0205" to "Shader",
        "ui.0206" to "Resource pack",
        "datapack.tab" to "Datapacks",
        "datapack.badge" to "Datapack",
        "datapack.folder" to "world's datapacks folder",
        "datapack.activity" to "Library · datapacks",
        "datapack.worldLabel" to "World:",
        "datapack.noWorlds" to "This instance has no worlds yet — create a world in-game to install datapacks.",
        "datapack.selectWorldError" to "Select a world in the current instance to install this datapack.",
        "datapack.worldPrefix" to "World: %1\$s",
        "ui.0207" to "No description.",
        "ui.0208" to "Installing…",
        "ui.0209" to "Installed",
        "ui.0210" to "This instance has no content yet.",
        "ui.0211" to "Install a mod, shader or resource pack — or place a file in the instance folder.",
        "ui.0212" to "Total: %1\$s",
        "ui.0213" to "Check %1\$s",
        "ui.0214" to " · not registered",
        "ui.0215" to "Update",
        "ui.0216" to "Delete",
        "ui.0217" to "Reading instance…",
        "ui.0218" to "Searching the catalogue…",
        "ui.0219" to "Nothing matched your query.",
        "ui.0220" to "Nothing in this category yet.",
        "ui.0221" to "Clear the query or switch the source.",
        "ui.0222" to "Try another catalogue source.",
        "ui.0223" to "Reset filters",
        "ui.0224" to "source unknown",
        "ui.0225" to "%.1f M",
        "ui.0226" to "%.0f K",
        "ui.0227" to "Search…",
        "ui.0228" to "Find worlds",
        "ui.0229" to "My servers",
        "ui.0230" to "Public",
        "ui.0231" to "History",
        "ui.0232" to "Favourite servers",
        "ui.0233" to "Where to play",
        "ui.0234" to "LAN worlds",
        "ui.0235" to "Recent connections",
        "ui.0236" to "The list is empty",
        "ui.0237" to "Add a server by address and port — or play on a public one.",
        "ui.0238" to "Add server",
        "ui.0239" to "Public list not loaded",
        "ui.0240" to "The public server catalogue is bundled with the launcher and will appear here after a restart.",
        "ui.0241" to "Connect by address",
        "ui.0242" to "If a world does not advertise itself, enter its address and port manually.",
        "ui.0243" to "Play",
        "ui.0244" to "Scanning the local network…",
        "ui.0245" to "No open worlds found. Start a world with multiplayer enabled ",
        "ui.0246" to "or open it to LAN from the pause menu.",
        "ui.0247" to "History is empty",
        "ui.0248" to "Servers that answered a status check will appear here.",
        "ui.0249" to "Check now",
        "ui.0250" to "Online",
        "ui.0251" to "Offline",
        "ui.0252" to "last seen %1\$s",
        "ui.0253" to "%1\$s ms",
        "ui.0254" to "No response",
        "ui.0255" to "Public",
        "ui.0256" to "Own",
        "ui.0257" to "Address cannot contain spaces.",
        "ui.0258" to "Enter an address without http:// — host only.",
        "ui.0259" to "Port must be a number.",
        "ui.0260" to "Port must be between 1 and 65535.",
        "ui.0261" to "New server",
        "ui.0262" to "Edit server",
        "ui.0263" to "Name",
        "ui.0264" to "My server",
        "ui.0265" to "Address",
        "ui.0266" to "Port",
        "ui.0267" to "Group",
        "ui.0268" to "Save",
        "ui.0269" to "Game",
        "ui.0270" to "Automation",
        "ui.0271" to "Appearance",
        "ui.0272" to "Network",
        "ui.0273" to "Accounts",
        "ui.0274" to "Memory",
        "ui.0277" to "%1\$s MB",
        "ui.0278" to "From %1\$s to %2\$s MB",
        "ui.0279" to "Lumen never requires system Java: the runtime is downloaded into the launcher folder.",
        "ui.0280" to "Open",
        "ui.0281" to "Install Java 21",
        "ui.0282" to "Game folder%1\$s",
        "ui.0283" to "Edit instance",
        "ui.0284" to "The instance path is assigned by the launcher and cannot be edited manually — so files cannot ",
        "ui.0285" to "end up outside their instance.",
        "ui.0286" to "Automatic mod dependency resolution",
        "ui.0287" to "Install required libraries with a mod",
        "ui.0288" to "Check mod updates",
        "ui.0289" to "When opening the library",
        "ui.0290" to "Back up worlds before launch",
        "ui.0291" to "Keep the last 7 copies of each world",
        "ui.0292" to "The default language comes from the Windows locale.",
        "ui.0293" to "Stream mode",
        "ui.0294" to "Hide sensitive information on screen",
        "ui.0295" to "Paths, server addresses and world seeds are masked",
        "ui.0296" to "Enable before streaming. The mode is not saved between launches: a hidden screen ",
        "ui.0297" to "after a restart would look broken.",
        "ui.0298" to "Show game activity in Discord",
        "ui.0299" to "Only the instance name and version are sent — nothing personal",
        "ui.0300" to "Discord application ID",
        "ui.0301" to "ID set",
        "ui.0302" to "ID not set",
        "ui.0303" to "Application ID is not included in the instance",
        "ui.0304" to "An application ID belongs to one Discord app, and any other app's ID ",
        "ui.0305" to "is rejected by Discord — so it is not included. Create an app at ",
        "ui.0306" to "discord.com/developers/applications, upload an icon and paste the application ID ",
        "ui.0307" to "here, or set the LUMEN_DISCORD_CLIENT_ID environment variable. Without an ID ",
        "ui.0308" to "activity is not shown, and the switch above reflects that.",
        "ui.0309" to "The built-in key can be overridden with your own; the key itself is never shown.",
        "ui.0310" to "The CurseForge catalogue works only with a key issued to your ",
        "ui.0311" to "application. Paste it below or set the LUMEN_CF_API_KEY environment variable ",
        "ui.0312" to "(or CURSEFORGE_API_KEY) and restart the launcher. Without a key, the Modrinth catalogue ",
        "ui.0313" to "keeps working.",
        "ui.0314" to "CurseForge API key",
        "ui.0315" to "Save key",
        "ui.0316" to "CurseForge key revoked or invalid. Enter your key above or ",
        "ui.0317" to "update the environment variable; Modrinth keeps working.",
        "ui.0318" to "The saved key is not shown again or written to logs, the support ",
        "ui.0319" to "bundle or telemetry.",
        "ui.0320" to "All connections use HTTPS; certificate errors are fatal. A shared HTTP client, ",
        "ui.0321" to "retries and rate limiting are enabled.",
        "ui.0322" to "Account",
        "ui.0323" to "Active",
        "ui.0324" to "Microsoft application (client) ID",
        "ui.0325" to "Save ID",
        "ui.0326" to "Sign-in configured",
        "ui.0327" to "Sign-in not configured",
        "ui.0328" to "Client ID of your own Azure app with personal Microsoft accounts enabled ",
        "ui.0329" to "and \"Allow public client flows\" enabled (portal.azure.com → App registrations). ",
        "ui.0330" to "Do not use someone else's client ID, including the official launcher's. ",
        "ui.0331" to "Without it, Microsoft sign-in is unavailable; offline accounts still work.",
        "ui.0332" to "Skins and capes",
        "ui.0333" to "Skin profile is pulled from Microsoft services. Skin and cape display ",
        "ui.0334" to "is available after Microsoft sign-in — offline mode has neither.",
        "skin.empty" to "No skin",
        "skin.front" to "Front",
        "skin.back" to "Back",
        "skin.classic" to "Classic (Steve)",
        "skin.slim" to "Slim (Alex)",
        "skin.choosePng" to "Choose PNG…",
        "skin.upload" to "Upload to profile",
        "skin.refresh" to "Refresh",
        "skin.reset" to "Reset",
        "skin.capes" to "Capes",
        "skin.hideCape" to "Hide cape",
        "skin.selectedFile" to "Selected: %1\$s",
        "skin.uploaded" to "Skin uploaded to your Microsoft profile.",
        "skin.resetDone" to "Skin reset to default.",
        "skin.capeUpdated" to "Cape updated.",
        "skin.offlineHint" to "Local PNG preview works offline; uploading to your profile requires Microsoft sign-in.",
        "skin.loadProfileError" to "Could not load skin profile.",
        "skin.invalidPngError" to "Invalid skin PNG file.",
        "skin.readFileError" to "Could not read skin file.",
        "skin.uploadError" to "Could not upload skin to your profile.",
        "skin.capeError" to "Could not update cape.",
        "skin.resetError" to "Could not reset skin.",
        "skin.choosePngDialog" to "Select skin PNG",
        "cfKey.env" to "Environment key",
        "cfKey.user" to "Custom key (encrypted)",
        "cfKey.bundled" to "Built-in key",
        "cfKey.none" to "Key not set",
        "contentType.mod" to "Mod",
        "contentType.shader" to "Shader",
        "contentType.resourcepack" to "Resource pack",
        "contentType.datapack" to "Datapack",
        "contentType.modsPlural" to "mods",
        "contentType.shadersPlural" to "shaders",
        "contentType.resourcepacksPlural" to "resource packs",
        "contentType.datapacksPlural" to "datapacks",
        "ui.0335" to "Instance %1\$s · %2\$s · version file %3\$s",
        "ui.0336" to "Windows 10/11 only. All data is in %%APPDATA%%\\Lumen; nothing is written to ",
        "ui.0337" to "Program Files. The full activity log is in the folder below.",
        "ui.0338" to "unknown error",
        "ui.0339" to "your instance",
        "ui.0275" to "Allocated to \"%1\$s\" at launch. The ceiling is physical RAM minus a 1 GB Windows reserve.",
        "ui.0276" to "Applied to a new instance. The ceiling is physical RAM minus a 1 GB Windows reserve.",
        "unit.mb" to "MB",
        "window.minimize" to "Minimize",
        "window.restore" to "Restore",
        "window.maximize" to "Maximize",
        "window.close" to "Close",
        "theme.backgroundChristmasTree" to "Christmas tree (animated)",
        "theme.backgroundGradient" to "Gradient",
        "theme.backgroundSolid" to "Solid colour",
        "theme.backgroundCustom" to "Custom gradient",
        "theme.backgroundImage" to "Custom image / GIF",
        "theme.snowCalm" to "Calm",
        "theme.snowNormal" to "Normal",
        "theme.snowBlizzard" to "Blizzard",
        "theme.accentCustom" to " · custom accent",
        "theme.presetLumen" to "Dark (current)",
        "theme.presetMidnight" to "Midnight",
        "theme.presetNeon" to "Neon",
        "theme.presetForest" to "Forest",
        "theme.presetLight" to "Light",
        "window.unsupportedTitle" to "Lumen — unsupported system",
        "error.unsupportedPlatform" to "Lumen Launcher runs only on Windows 10/11.",
        "theme.title" to "Theme",
        "theme.subtitle" to "Applied immediately and saved between launches.",
        "theme.preview" to "Preview",
        "theme.ready" to "Ready",
        "theme.accentTitle" to "Accent colour",
        "theme.accentSubtitle" to "Replaces the mint accent across the interface: buttons, pills, sliders.",
        "theme.presetAccent" to "Preset accent",
        "theme.fromPreset" to "From preset",
        "theme.customAccent" to "Custom accent",
        "theme.backgroundTitle" to "Background",
        "theme.backgroundSubtitle" to "Animated Christmas tree by default, gradient, solid colour, or a custom image / GIF.",
        "theme.christmasTreeHint" to "Deep winter night sky with soft aurora tuned to your theme and a festive tree with twinkling lights.",
        "theme.gradientHint" to "The signature vertical gradient. Colours follow the theme, so the Midnight, Neon and Forest presets look different without separate settings.",
        "theme.color" to "Colour",
        "theme.top" to "Top",
        "theme.bottom" to "Bottom",
        "theme.chooseImage" to "Choose image or GIF",
        "theme.replaceImage" to "Replace image or GIF",
        "theme.resetBackground" to "Reset background",
        "theme.backgroundResetDone" to "Background reset to default.",
        "theme.scale" to "Scaling",
        "theme.scaleFill" to "Fill",
        "theme.scaleFit" to "Fit",
        "theme.imageFilterLabel" to "Images & GIF (*.png;*.jpg;*.jpeg;*.webp;*.gif)",
        "theme.allFilesFilterLabel" to "All files (*.*)",
        "theme.chooseImageDialogTitle" to "Choose a background image or GIF",
        "theme.imageDecodeError" to "Could not decode the image or GIF — the file is damaged or unsupported.",
        "theme.imageMissingBanner" to "Custom background file is missing or damaged — showing the default background.",
        "theme.noImage" to "No file selected — showing the default background",
        "theme.blur" to "Blur",
        "theme.darken" to "Darken",
        "theme.position" to "Position",
        "theme.topPos" to "top",
        "theme.bottomPos" to "bottom",
        "theme.center" to "centre",
        "theme.typographyTitle" to "Typography and corners",
        "theme.typographySubtitle" to "The scale applies to token styles — the styles themselves are not redefined.",
        "theme.textSize" to "Text size",
        "theme.corners" to "Corners",
        "theme.snowTitle" to "Winter styling",
        "theme.snowSubtitle" to "Window-wide snowfall, snow caps on buttons and cards, and a Santa hat on the avatar.",
        "theme.snowfall" to "Snowfall",
        "theme.snowHint" to "Full-window snow with a light semi-transparent foreground layer over cards",
        "theme.reduceMotionHint" to "When Windows reduce-motion is enabled, snowfall is replaced by three static glowing dots. The setting stays visible, but everything that moves really stops, as the system option requires.",
        "theme.fileTitle" to "Theme file",
        "theme.fileSubtitle" to "JSON: move the look to another computer or save it before experimenting.",
        "editor.specifyPath" to "Specify path",
        "dialog.worlds" to "Worlds",
        "dialog.noWorlds" to "No worlds yet.",
        "dialog.backup" to "Back up",
        "dialog.snapshotKind" to "snapshot",
        "home.serverCount" to "Servers: %1\$d",
        "home.modsTitle" to "Mods",
        "home.serversTitle" to "Servers",
        "login.step" to "STEP 1 OF 2",
        "login.title" to "Sign in to account",
        "login.hint" to "Official Microsoft sign-in. The password is typed only on the Microsoft page — the launcher never sees it.",
        "login.waiting" to "Waiting for sign-in…",
        "login.nickname" to "Nickname",
        "login.offline" to "Sign in offline",
        "login.offlineBadge" to "Offline mode",
        "login.noPasswords" to "No passwords on our side",
        "login.openingBrowser" to "Opening browser",
        "login.browserOpened" to "Microsoft sign-in page is already open",
        "login.enterCode" to "Enter the code on the page",
        "login.codeValid" to "The code is valid for 15 minutes",
        "login.returnToLauncher" to "Return to the launcher",
        "login.profileSynced" to "Profile and skins will be pulled automatically",
        "servers.search" to "Search…",
        "servers.findWorlds" to "Find worlds",
        "servers.tabMine" to "My servers",
        "servers.tabPublic" to "Public",
        "servers.tabLan" to "LAN",
        "servers.tabHistory" to "History",
        "servers.headingMine" to "Favourite servers",
        "servers.headingPublic" to "Where to play",
        "servers.headingLan" to "LAN worlds",
        "servers.headingHistory" to "Recent connections",
        "servers.emptyTitle" to "The list is empty",
        "servers.emptyBody" to "Add a server by address and port — or play on one of the public ones.",
        "servers.publicEmptyTitle" to "Public list not loaded",
        "servers.publicEmptyBody" to "The public server catalogue is bundled with the launcher and will appear here after a restart.",
        "servers.connectByAddress" to "Connect by address",
        "servers.manualHint" to "If a world does not advertise itself, enter its address and port manually.",
        "servers.pollingLan" to "Scanning the local network…",
        "servers.noLan" to "No open worlds found. Start a world with multiplayer enabled or open it to LAN from the pause menu.",
        "servers.historyEmptyTitle" to "History is empty",
        "servers.historyEmptyBody" to "Servers that answered a status check will appear here.",
        "servers.checkNow" to "Check now",
        "servers.offline" to "Offline",
        "servers.noResponse" to "No response",
        "servers.seen" to "last seen %1\$s",
        "servers.latency" to "%1\$d ms",
        "servers.public" to "Public",
        "servers.own" to "Own",
        "servers.validationSpace" to "Address cannot contain spaces.",
        "servers.validationHttp" to "Enter an address without http:// — host only.",
        "servers.validationPortNumber" to "Port must be a number.",
        "servers.validationPortRange" to "Port must be between 1 and 65535.",
        "servers.newServer" to "New server",
        "servers.editServer" to "Edit server",
        "servers.myServer" to "My server",
        "servers.address" to "Address",
        "servers.port" to "Port",
        "servers.group" to "Group",
        "servers.myServers" to "My servers",
        "servers.searchPlaceholder" to "Search by name, mode or enter an IP address…",
        "servers.clearSearch" to "Clear search",
        "servers.loadingCatalog" to "Loading server catalog…",
        "servers.catalogCount" to "Catalog: %1\$d servers",
        "servers.refreshCatalog" to "Refresh catalog",
        "servers.filterAll" to "All",
        "servers.filterOnline" to "Online",
        "servers.sortPlayers" to "By players",
        "servers.sortPing" to "By ping",
        "servers.sortName" to "By name",
        "servers.directTitle" to "Direct address check",
        "servers.directOnline" to "Server is online",
        "servers.directOffline" to "Server did not respond",
        "servers.addToMine" to "Add to my servers",
        "servers.addedToMine" to "In favourites",
        "servers.resultsCount" to "Found: %1\$d",
        "servers.searchEmptyTitle" to "Nothing found",
        "servers.searchEmptyBody" to "Try another query, a game mode name, or enter a server IP address.",
        "settings.trayOnClose" to "Minimize to tray on close",
        "settings.trayOnCloseHint" to "Closing hides the launcher in the system tray; Exit in the tray terminates the program.",
        "tray.minimizeToTray" to "Minimize to tray",
        "tray.exit" to "Exit",
        "theme.snowCaps" to "Snow on buttons and cards",
        "theme.snowCapsHint" to "Snow caps along main buttons and a subtle snow overhang on card tops",
        "theme.santaHat" to "Santa hat on avatar",
        "theme.santaHatHint" to "Vector Santa hat perched over the avatar in the sidebar and Accounts",
        "nav.home" to "Home",
        "nav.library" to "Library",
        "nav.servers" to "Servers",
        "nav.monitoring" to "Monitoring",
        "nav.settings" to "Settings",
        "catalog.prevPage" to "← Back",
        "catalog.nextPage" to "Next →",
        "catalog.pageOf" to "Page %1\$d of %2\$d",
        "catalog.pageNumber" to "Page %1\$d",
        "catalog.resultsCount" to "Found: %1\$d",
        "catalog.loadingPage" to "Loading page %1\$d…",
        "webInstall.title" to "Install from the web",
        "webInstall.urlPlaceholder" to "Modrinth, CurseForge, or direct .jar / .zip / .mrpack URL…",
        "webInstall.install" to "Install",
        "webInstall.installing" to "Installing…",
        "webInstall.openBrowser" to "Find in browser",
        "webInstall.autoWatch" to "Auto-detect from Downloads",
        "webInstall.autoWatchHint" to "Download a mod in your browser — the launcher will offer to install it into your instance",
        "webInstall.pendingTitle" to "File found: %1\$s",
        "webInstall.installInto" to "Install into %1\$s",
        "webInstall.hide" to "Hide",
        "webInstall.kindMod" to "Mod",
        "webInstall.kindShader" to "Shader",
        "webInstall.kindResourcepack" to "Resource pack",
        "webInstall.kindDatapack" to "Datapack",
        "webInstall.kindModpack" to "Modpack",
        "webInstall.dropTitle" to "Drop file to install",
        "webInstall.dropHint" to "Supports .jar, .zip (shaders, resource packs, datapacks) and .mrpack",
        "webInstall.selectInstanceFirst" to "Select an instance first to install.",
        "webInstall.depsSuffix" to " (+%1\$d dependencies)",
        "webInstall.installedBanner" to "Installed into \"%1\$s\": %2\$s%3\$s",
        "webInstall.modpackReady" to "Modpack \"%1\$s\" is ready to import from %2\$s",
        "webInstall.badUrl" to "Invalid URL.",
        "webInstall.unsupportedFile" to "Unsupported file type. Supported formats: .jar, .zip, and .mrpack.",
        "webInstall.incompatibleVersion" to "No compatible version found for this Minecraft version.",
        "webInstall.incompatibleLoader" to "This file is incompatible with the selected instance's loader.",
        "webInstall.notFound" to "Project or file was not found at this URL.",
        "webInstall.distributionForbidden" to "The author disabled third-party launcher downloads. Download it in your browser instead.",
        "webInstall.sizeLimit" to "File exceeds the maximum allowed size for automatic installation.",
        "webInstall.networkError" to "Network error while downloading the file. Check your connection and retry.",
        "webInstall.ioError" to "Could not save the file to disk.",
        "settings.updates" to "Updates",
        "update.cardTitle" to "Launcher updates",
        "update.cardSubtitle" to "GitHub Releases checks with SHA-256 integrity verification.",
        "update.currentVersion" to "Current version: %1\$s",
        "update.channelBeta" to "Beta channel",
        "update.channelStable" to "Stable channel",
        "update.includePrereleases" to "Include beta updates",
        "update.includePrereleasesHint" to "Receive prerelease builds (-beta, -rc) from GitHub Releases.",
        "update.checkButton" to "Check for updates",
        "update.checking" to "Checking for updates…",
        "update.upToDate" to "You are on the latest version (%1\$s).",
        "update.availableTitle" to "New version %1\$s is available",
        "update.availableBanner" to "Lumen Launcher %1\$s update is available",
        "update.openDetails" to "Details",
        "update.whatsNew" to "What's new",
        "update.noNotes" to "No release notes were provided.",
        "update.updateNow" to "Update now",
        "update.remindLater" to "Remind me later",
        "update.downloadBrowser" to "Download manually in browser",
        "update.downloading" to "Downloading: %1\$d%% (%2\$s / %3\$s)",
        "update.downloadingUnknown" to "Downloading: %1\$s…",
        "update.verifying" to "Verifying SHA-256 integrity…",
        "update.installing" to "Launching update installer…",
        "update.cancelled" to "Update download cancelled.",
        "update.errorOffline" to "Cannot reach GitHub. Check your internet connection or download manually.",
        "update.errorRateLimited" to "GitHub API rate limit reached. Try again later or download manually.",
        "update.errorNotFound" to "No releases are published for this repository yet.",
        "update.errorParse" to "Could not parse the GitHub Releases response.",
        "update.errorTooOld" to "Manual reinstall required — download the latest installer in your browser.",
        "update.errorGeneric" to "Could not check for updates. Try again later.",
        "update.errorIntegrity" to "SHA-256 checksum mismatch — downloaded file was deleted. Download manually in browser.",
        "update.errorLaunch" to "Could not launch the update installer: %1\$s",
        "update.sha256Badge" to "SHA-256",
        "support.title" to "Support & feedback",
        "support.subtitle" to "Export a sanitized ZIP bundle (logs, latest crash, OS, RAM, Java) with tokens and username stripped.",
        "support.exportBundle" to "Export Support Bundle (ZIP)",
        "support.exporting" to "Building archive…",
        "support.exportSuccess" to "Support bundle saved: %1\$s",
        "support.exportFailed" to "Could not export support bundle: %1\$s",
        "support.reportIssue" to "Report an issue",
        "support.saveDialogTitle" to "Save Support Bundle",
        "update.titleBarPill" to "Update to v%1\$s",
        "playtime.hoursMinutes" to "%1\$dh %2\$dm",
        "playtime.minutesOnly" to "%1\$dm",
        "modUpdate.checkButton" to "Check mod updates",
        "modUpdate.checking" to "Checking mods…",
        "modUpdate.noLoader" to "A mod loader (Fabric, Forge, NeoForge, or Quilt) is required to check mod updates.",
        "modUpdate.noneFound" to "All mods are up to date.",
        "modUpdate.foundCount" to "Mod updates found: %1\$d.",
        "modUpdate.checkError" to "Could not check mod updates: %1\$s",
        "modUpdate.updateAllCount" to "Update all (%1\$d)",
        "modUpdate.autoBackupWorlds" to "Backup worlds",
        "modUpdate.backingUpWorlds" to "Backing up worlds before updating mods…",
        "modUpdate.backingUp" to "Backing up %1\$d/%2\$d: %3\$s…",
        "modUpdate.downloading" to "Updating %1\$d/%2\$d: %3\$s…",
        "modUpdate.doneAll" to "Updated mods: %1\$d. Backup saved.",
        "modUpdate.donePartial" to "Updated: %1\$d, failed: %2\$d. Old files are preserved in the backup.",
        "modUpdate.batchError" to "Batch mod update failed: %1\$s",
        "modUpdate.rollback" to "Roll back",
        "modUpdate.rollingBack" to "Rolling back the latest mod update…",
        "modUpdate.rollbackDone" to "Restored mods: %1\$d (backup %2\$s).",
        "modUpdate.rollbackError" to "Could not roll back mods: %1\$s",
        "modUpdate.openBackupFolder" to "Backup folder",
        "preset.sectionTitle" to "Optimization presets",
        "preset.lowEnd.title" to "Low-end PC",
        "preset.lowEnd.desc" to "Sodium, Lithium, FerriteCore and equivalents",
        "preset.graphics.title" to "Beautiful graphics",
        "preset.graphics.desc" to "Optimization + Iris / Oculus for shaders",
        "preset.pvp.title" to "PvP",
        "preset.pvp.desc" to "High FPS with minimal visual effects",
        "preset.starting" to "Resolving preset mods…",
        "preset.resolving" to "Resolving %1\$d/%2\$d: %3\$s…",
        "preset.installing" to "Installing %1\$d/%2\$d: %3\$s…",
        "preset.noLoader" to "Select a loader (Fabric, Forge, NeoForge, or Quilt) to install a preset.",
        "preset.done" to "Preset applied: %1\$d installed, %2\$d already present.",
        "preset.doneWithSkipped" to "Preset applied: %1\$d installed, %2\$d already present. Skipped: %3\$s.",
        "preset.error" to "Could not apply preset: %1\$s",
        "screenshots.title" to "Screenshots",
        "screenshots.refresh" to "Refresh",
        "screenshots.openFolder" to "Open folder",
        "screenshots.empty" to "No screenshots found in the screenshots folder yet.",
        "screenshots.loadingThumb" to "Loading…",
        "screenshots.open" to "Open",
        "screenshots.copyShort" to "Copy to clipboard",
        "screenshots.copied" to "Screenshot copied to clipboard: %1\$s",
        "screenshots.copyError" to "Could not copy screenshot to clipboard.",
        "worlds.backupSingle" to "ZIP backup",
        "worlds.backingUp" to "Backing up…",
        "worlds.backupSingleSuccess" to "Backup of world \"%1\$s\" saved: %2\$s",
        "worlds.notFound" to "Selected world not found.",
        "worlds.autoBackupBeforeModUpdate" to "Auto-backup worlds before batch mod updates",
        "nav.help" to "Help",
        "cloud.presence" to "In Lumen Cloud help",
        "cloud.screenTitle" to "Support & AI Assistant",
        "cloud.statusOnline" to "Online",
        "cloud.statusOffline" to "Offline",
        "cloud.statusNotConfigured" to "Not connected",
        "cloud.notConfigured" to "Cloud service is not connected yet",
        "cloud.notConfiguredHint" to "Set your Lumen Cloud URL in Settings → Accounts or restore the default address.",
        "cloud.openSettings" to "Open settings",
        "cloud.urlInvalid" to "Invalid Lumen Cloud URL. Use https:// (or http://127.0.0.1 for local testing).",
        "cloud.urlSaved" to "Lumen Cloud URL saved.",
        "cloud.urlDisabled" to "Lumen Cloud disabled.",
        "cloud.urlReset" to "Restored default Lumen Cloud URL.",
        "cloud.tab.ai" to "AI Assistant",
        "cloud.tab.tickets" to "Tickets",
        "cloud.tab.ticketsUnread" to "Tickets (%1\$d)",
        "cloud.tab.staff" to "Helper panel",
        "cloud.tab.team" to "Team",
        "cloud.role.user" to "Player",
        "cloud.role.helper" to "Helper",
        "cloud.role.owner" to "Owner",
        "cloud.ticketStatus.open" to "Open",
        "cloud.ticketStatus.in_progress" to "In progress",
        "cloud.ticketStatus.closed" to "Closed",
        "cloud.signInTitle" to "Sign in to Lumen Cloud",
        "cloud.registerTitle" to "Create Lumen Cloud account",
        "cloud.authSubtitle" to "Single support account for the AI assistant and tickets. Your session token is protected by Windows DPAPI.",
        "cloud.usernamePlaceholder" to "Username (3–24 characters)",
        "cloud.passwordPlaceholder" to "Password (8+ characters)",
        "cloud.signIn" to "Sign in",
        "cloud.register" to "Create account",
        "cloud.signOut" to "Sign out",
        "cloud.switchToRegister" to "Need an account? Register",
        "cloud.switchToSignIn" to "Already registered? Sign in",
        "cloud.privacyNotice" to "Logs and crash reports are automatically scrubbed of tokens and user paths before upload.",
        "cloud.signedInAs" to "Signed in to Lumen Cloud as @%1\$s.",
        "cloud.authValidationHint" to "Enter a username (3+ characters) and password (8+ characters).",
        "cloud.authRequired" to "Sign in to your Lumen Cloud account to continue.",
        "cloud.errorOffline" to "Could not reach Lumen Cloud. Check your connection and try again.",
        "cloud.errorBadCredentials" to "Invalid username or password.",
        "cloud.errorSessionExpired" to "Session expired. Please sign in again.",
        "cloud.errorBadBootstrapSecret" to "Invalid owner bootstrap secret.",
        "cloud.errorForbidden" to "You do not have permission for this action.",
        "cloud.errorNotFound" to "The requested record was not found.",
        "cloud.errorUsernameTaken" to "This username is already taken.",
        "cloud.errorOwnerAlreadyClaimed" to "This server already has an owner account.",
        "cloud.errorTicketClosed" to "This ticket is closed. Reopen it before replying.",
        "cloud.errorConflict" to "State conflict. Refresh and try again.",
        "cloud.errorTooLarge" to "The attachment exceeds the server size limit.",
        "cloud.errorRateLimited" to "Too many requests. Please wait a moment and try again.",
        "cloud.errorAiLimit" to "Daily AI request limit reached. Try again tomorrow.",
        "cloud.errorAiNotConfigured" to "The AI assistant is not configured on the Lumen Cloud server yet.",
        "cloud.errorValidation" to "Please check the entered values.",
        "cloud.errorGeneric" to "Lumen Cloud request failed. Please try again later.",
        "cloud.ai.assistantName" to "Lumen AI Assistant",
        "cloud.ai.you" to "You",
        "cloud.ai.contextPill" to "MC %1\$s · %2\$s · %3\$d mods",
        "cloud.ai.remainingToday" to "Remaining today: %1\$d",
        "cloud.ai.clearChat" to "Clear chat",
        "cloud.ai.quickCrash" to "Why won't it launch?",
        "cloud.ai.quickFps" to "How to boost FPS?",
        "cloud.ai.quickMods" to "Suggest mods for this pack",
        "cloud.ai.emptyTitle" to "Ask about mods, FPS, or crashes",
        "cloud.ai.emptyHint" to "Active instance context is shared safely without tokens or private paths.",
        "cloud.ai.thinking" to "AI is thinking…",
        "cloud.ai.inputPlaceholder" to "Type a question… (Enter to send)",
        "cloud.ai.send" to "Send",
        "cloud.ai.analyzeCrash" to "Analyze crash with AI",
        "cloud.ai.crashAutoPrompt" to "Analyze the attached Minecraft crash log: explain the root cause and suggest concrete steps to fix it.",
        "cloud.ai.signInForCrash" to "Sign in to Lumen Cloud and the AI assistant will analyze your latest crash log automatically.",
        "cloud.ai.noCrashFound" to "No crash logs found for the active instance. Launch the game or open the logs folder.",
        "cloud.tickets.create" to "New ticket",
        "cloud.tickets.createTitle" to "Create support ticket",
        "cloud.tickets.subjectPlaceholder" to "Subject (e.g., crash on pack launch)",
        "cloud.tickets.messagePlaceholder" to "Describe the issue and steps to reproduce…",
        "cloud.tickets.attachBundle" to "Attach sanitized Support Bundle / logs",
        "cloud.tickets.submit" to "Submit ticket",
        "cloud.tickets.submitting" to "Submitting…",
        "cloud.tickets.cancel" to "Cancel",
        "cloud.tickets.validationError" to "Enter a subject (3+ characters) and a message.",
        "cloud.tickets.created" to "Ticket #%1\$d created.",
        "cloud.tickets.empty" to "You have no tickets yet.",
        "cloud.tickets.selectHint" to "Select a ticket on the left to view the conversation.",
        "cloud.tickets.attachmentHeader" to "Attachment: %1\$s",
        "cloud.tickets.showAttachment" to "Show log",
        "cloud.tickets.hideAttachment" to "Hide log",
        "cloud.tickets.replyPlaceholder" to "Write a reply…",
        "cloud.tickets.sendReply" to "Reply",
        "cloud.tickets.close" to "Close ticket",
        "cloud.tickets.reopen" to "Reopen",
        "cloud.tickets.closedNotice" to "This ticket is closed. Reopen it to continue replying.",
        "cloud.tickets.closedBanner" to "Ticket #%1\$d closed.",
        "cloud.tickets.reopenedBanner" to "Ticket #%1\$d reopened.",
        "cloud.staff.empty" to "No tickets match the selected status filter.",
        "cloud.staff.authorOnly" to "Author: @%1\$s",
        "cloud.staff.authorAndHelper" to "@%1\$s · assigned to @%2\$s",
        "cloud.staff.assignedTo" to "Assigned: @%1\$s",
        "cloud.staff.claim" to "Claim ticket",
        "cloud.staff.claimedBanner" to "Ticket #%1\$d assigned to you.",
        "cloud.team.title" to "Team management",
        "cloud.team.subtitle" to "Promote or remove helper permissions directly from the launcher.",
        "cloud.team.searchPlaceholder" to "Search users by username…",
        "cloud.team.empty" to "No users found.",
        "cloud.team.promoteHelper" to "Promote to helper",
        "cloud.team.revokeHelper" to "Revoke role",
        "cloud.team.confirmTitle" to "Confirm role change",
        "cloud.team.confirmPromoteBody" to "Grant helper access (staff ticket queue) to @%1\$s?",
        "cloud.team.confirmDemoteBody" to "Remove helper permissions from @%1\$s?",
        "cloud.team.promoted" to "@%1\$s is now a helper.",
        "cloud.team.demoted" to "Helper permissions removed from @%1\$s.",
        "cloud.ownerClaimed" to "Owner role activated successfully.",
        "cloud.ownerBootstrapTitle" to "Owner role activation (one-time OWNER_BOOTSTRAP_SECRET)",
        "cloud.ownerBootstrapPlaceholder" to "Owner bootstrap secret…",
        "cloud.ownerBootstrapButton" to "Activate",
        "cloud.settings.title" to "Support account (Lumen Cloud)",
        "cloud.settings.subtitle" to "Access the AI assistant, tickets, and helper panel. Token stored in Windows DPAPI.",
        "cloud.settings.openHelp" to "Open Help",
        "cloud.settings.urlLabel" to "Lumen Cloud server URL",
        "cloud.settings.urlPlaceholder" to "https://lumen-cloud.example.workers.dev",
        "cloud.settings.saveUrl" to "Save URL",
        "cloud.settings.resetUrl" to "Reset URL",
        "share.shareButton" to "Share code",
        "share.importButton" to "Import code",
        "share.dialogTitle" to "Lumen Share — share modpack",
        "share.dialogSubtitle" to "Only a clean manifest is uploaded: MC version, loader, and Modrinth/CurseForge mod IDs. Paths, worlds, and keys are never shared.",
        "share.instanceSummary" to "%1\$s · %2\$s %3\$s",
        "share.generate" to "Generate code",
        "share.generating" to "Generating…",
        "share.codeReadyLabel" to "Share code",
        "share.copyCode" to "Copy code",
        "share.copied" to "Code %1\$s copied to clipboard.",
        "share.copyError" to "Could not copy code.",
        "share.modsIncluded" to "Mods in manifest: %1\$d",
        "share.omittedLocal" to "Local-only mods omitted: %1\$s",
        "share.signInRequired" to "Sign in to Lumen Cloud (Help section) to share a modpack.",
        "share.createdBanner" to "Modpack shared! Code: %1\$s",
        "share.createError" to "Could not share modpack.",
        "share.importTitle" to "Import modpack by code",
        "share.importSubtitle" to "Enter a short LMN-XXXX code. Lumen will create a new instance and download compatible mods.",
        "share.codePlaceholder" to "LMN-XXXX",
        "share.customNamePlaceholder" to "Custom instance name (optional)",
        "share.importAction" to "Import",
        "share.importing" to "Importing…",
        "share.invalidCode" to "Invalid code. Expected format LMN-XXXX.",
        "share.notFound" to "Shared modpack %1\$s was not found.",
        "share.stageFetching" to "Fetching manifest %1\$s…",
        "share.stageCreating" to "Creating instance \"%1\$s\" (%2\$s %3\$s)…",
        "share.stageInstalling" to "Downloading mod %1\$d/%2\$d: %3\$s…",
        "share.importDone" to "Imported \"%1\$s\": installed %2\$d mods.",
        "share.importDonePartial" to "Imported \"%1\$s\": installed %2\$d, skipped %3\$d.",
        "share.importResultTitle" to "Ready: \"%1\$s\" (%2\$s)",
        "share.importInstalledCount" to "Installed mods: %1\$d",
        "share.importSkippedList" to "Unavailable mods: %1\$s",
        "rpc.menuDetails" to "In Lumen Launcher menu",
        "rpc.playingDetails" to "Playing %1\$s • %2\$s %3\$s",
        "rpc.playingState" to "Minecraft · Lumen Launcher",
        "skin.uploadCustomPng" to "Upload custom PNG skin",
        "skin.localSaved" to "Local skin saved: %1\$s",
        "skin.previewFlipHint" to "Click the preview to flip front/back. Supports 64×64 and 64×32 PNG skins.",
        "skin.offlineLocalHint" to "For offline accounts the skin is saved locally in %%APPDATA%%\\Lumen\\skins\\. Click the preview to flip front/back.",
        "catalog.sourceAll" to "All sources",
        "catalog.versionFilterInstance" to "MC version: %1\$s",
        "catalog.versionFilterAll" to "All MC versions",
        "shaderPrompt.title" to "Shader loader required",
        "shaderPrompt.bodyWithLoader" to "Shader \"%1\$s\" requires %5\$s in instance \"%2\$s\" (%3\$s %4\$s). Install it automatically along with the shader?",
        "shaderPrompt.bodyNoLoader" to "Instance \"%2\$s\" (Minecraft %3\$s) has no mod loader (Fabric, NeoForge, Quilt, or Forge), so Iris/Oculus cannot be installed automatically. You can still download shader \"%1\$s\" into shaderpacks/.",
        "shaderPrompt.installAuto" to "Install %1\$s automatically",
        "shaderPrompt.shaderOnly" to "Download shader only",
        "shaderPrompt.installingLoader" to "Installing %1\$s…",
        "shaderPrompt.loaderUnavailable" to "Shader installed, but no compatible %1\$s build was found for MC %2\$s.",
        "shaderPrompt.installedBoth" to "Installed \"%1\$s\" and %2\$s.",
        "instanceContent.cardTitle" to "Instance shaders & resource packs",
        "instanceContent.shadersTab" to "Shaders (%1\$d)",
        "instanceContent.resourcepacksTab" to "Resource packs (%1\$d)",
        "instanceContent.emptyShaders" to "No shaders are installed in this instance yet.",
        "instanceContent.emptyResourcepacks" to "No resource packs are installed in this instance yet.",
        "instanceContent.openShadersFolder" to "Open shaderpacks",
        "instanceContent.openResourcepacksFolder" to "Open resourcepacks",
        "instanceContent.openModsFolder" to "Open mods",
        "installed.filterAll" to "All (%1\$d)",
        "installed.filterMods" to "Mods (%1\$d)",
        "installed.filterShaders" to "Shaders (%1\$d)",
        "installed.filterResourcepacks" to "Resource packs (%1\$d)",
        "installed.filterDatapacks" to "Datapacks (%1\$d)",
        "modToggle.on" to "On",
        "modToggle.off" to "Off",
        "modToggle.conflictError" to "Mod filename conflict: both enabled and .disabled files exist in the folder (%1\$s).",
        "deps.checkButton" to "Check dependencies",
        "deps.checking" to "Checking dependencies…",
        "deps.allSatisfied" to "All required dependencies are installed (%1\$d mods checked).",
        "deps.missingBanner" to "Missing required libraries found: %1\$d.",
        "deps.missingSummaryTitle" to "Missing libraries (%1\$d): %2\$s",
        "deps.installAllButton" to "Install missing (%1\$d)",
        "deps.installing" to "Installing libraries…",
        "deps.installedDone" to "Missing libraries installed: %1\$d.",
        "deps.missingForMod" to "Missing: %1\$s",
        "deps.error" to "Could not check dependencies: %1\$s",
        "clone.button" to "Clone instance",
        "clone.shortButton" to "Clone",
        "clone.dialogTitle" to "Clone instance",
        "clone.dialogSubtitle" to "Creates an independent copy of \"%1\$s\" with all mods, shaders, resource packs, and settings.",
        "clone.newNameLabel" to "New instance name",
        "clone.newNamePlaceholder" to "Enter copy name",
        "clone.copySuffix" to "copy",
        "clone.includeSaves" to "Copy worlds (saves)",
        "clone.includeSavesHint" to "Off by default to avoid duplicating gigabytes of world saves.",
        "clone.includeSavesSize" to "Saves folder size: %1\$d MB",
        "clone.action" to "Clone",
        "clone.cloningProgress" to "Copying files (%1\$d)…",
        "clone.doneBanner" to "Instance \"%1\$s\" cloned.",
        "clone.cancelledBanner" to "Instance cloning cancelled.",
        "clone.error" to "Could not clone instance: %1\$s",
        "memory.recommendedZone" to "Recommended zone: %1\$s GB",
        "memory.systemInfo" to "System RAM: %1\$s GB · OS reserve: %2\$s GB · mods: %3\$d",
        "memory.pickOptimal" to "Pick optimal",
        "memory.optimalApplied" to "Optimal RAM selected: %1\$d MB (%2\$s GB).",
        "jvmPreset.label" to "JVM arguments preset",
        "jvmPreset.standard" to "Standard",
        "jvmPreset.aikar" to "Aikar's (G1GC — fewer freezes)",
        "jvmPreset.zgc" to "ZGC (for Java 21+)",
        "jvmPreset.zgcFallbackWarning" to "ZGC requires Java 21+, while Java %1\$d is active. Safely fell back to Aikar's (G1GC).",
        "extImport.button" to "Import from another launcher",
        "extImport.dialogTitle" to "Import instance from another launcher",
        "extImport.dialogSubtitle" to "Auto-detects Official, Prism/MultiMC, Modrinth App, and TLauncher profiles in read-only mode. Account files and tokens are never copied.",
        "extImport.scanning" to "Scanning installed launchers…",
        "extImport.refresh" to "Rescan",
        "extImport.pickFolder" to "Choose folder",
        "extImport.pickArchive" to "Choose .mrpack / .zip",
        "extImport.pickFolderTitle" to "Select Minecraft instance folder",
        "extImport.emptyDetected" to "No profiles were auto-detected in standard folders. Choose an instance folder or .mrpack / .zip archive manually.",
        "extImport.sourceOfficial" to "Official Launcher",
        "extImport.sourcePrism" to "Prism / MultiMC",
        "extImport.sourceModrinth" to "Modrinth App",
        "extImport.sourceTLauncher" to "TLauncher Profile",
        "extImport.sourceCustomFolder" to "Manual folder",
        "extImport.sourceMrpack" to ".mrpack archive",
        "extImport.sourceZip" to ".zip archive",
        "extImport.profileMeta" to "MC %1\$s · %2\$s · mods: %3\$d",
        "extImport.vanilla" to "Vanilla",
        "extImport.nameLabel" to "New instance name",
        "extImport.namePlaceholder" to "Enter instance name",
        "extImport.optionMods" to "Import mods",
        "extImport.optionConfig" to "Import configs",
        "extImport.optionSaves" to "Import worlds",
        "extImport.optionSavesSize" to "Worlds size: %1\$d MB",
        "extImport.action" to "Import",
        "extImport.progressScanning" to "Preparing import of \"%1\$s\"…",
        "extImport.progressCopying" to "Copying files: %1\$d of %2\$d",
        "extImport.progressDownloading" to "Downloading modpack: %1\$d of %2\$d (%3\$s)",
        "extImport.doneBanner" to "Instance \"%1\$s\" imported (files: %2\$d, downloaded: %3\$d).",
        "extImport.doneWithSkippedSecrets" to "Instance \"%1\$s\" imported (files: %2\$d, downloaded: %3\$d; secret files skipped: %4\$d).",
        "extImport.cancelled" to "Instance import cancelled.",
        "extImport.error" to "Could not import instance: %1\$s",
        "extImport.noOptionsSelected" to "Select at least one category to import (mods, configs, or worlds).",
        "servers.refreshStatuses" to "Refresh statuses",
        "servers.refreshingStatuses" to "Refreshing…",
        "servers.playOnServer" to "Play on server",
        "servers.boundInstanceLabel" to "Bound instance",
        "servers.boundInstanceActive" to "Active instance (default)",
        "servers.boundInstanceTag" to "Instance: %1\$s",
        "servers.pingQualityGood" to "Great ping",
        "servers.pingQualityMedium" to "Fair ping",
        "servers.pingQualityPoor" to "High ping",
        "servers.invalidAddress" to "Invalid server address or port.",
        "announcement.badge" to "Announcement",
        "announcement.openLink" to "Learn more",
        "announcement.dismiss" to "Dismiss",
        "announcement.cardTitle" to "Home Announcement",
        "announcement.cardSubtitle" to "Shown to all users as a compact banner on the Home screen.",
        "announcement.activeLabel" to "Active announcement",
        "announcement.noneActive" to "No active announcement on Home right now.",
        "announcement.titlePlaceholder" to "Title (up to 80 chars)",
        "announcement.bodyPlaceholder" to "Announcement text (up to 280 chars)",
        "announcement.ctaLabelPlaceholder" to "Button label (opt., up to 32)",
        "announcement.ctaUrlPlaceholder" to "Link https://... (opt.)",
        "announcement.publish" to "Publish",
        "announcement.publishing" to "Publishing…",
        "announcement.clearActive" to "Clear active announcement",
        "announcement.publishedBanner" to "Announcement published to Home.",
        "announcement.clearedBanner" to "Active announcement removed from Home.",
        "announcement.invalidUrl" to "Button link must be a public https:// URL.",
        "announcement.invalidFields" to "Enter both announcement title and text.",
        "share.codeBadge" to "Share code: %1\$s (v%2\$d)",
        "share.updateCodeButton" to "Update code (v%1\$d)",
        "share.updatingCode" to "Updating code…",
        "share.updatedBanner" to "Share code %1\$s updated to v%2\$d.",
        "share.updateError" to "Could not update the share code.",
        "share.checkSyncButton" to "Check pack updates",
        "share.syncDialogTitle" to "Sync pack with author",
        "share.syncChecking" to "Checking for author updates…",
        "share.syncVersionCompare" to "Code %1\$s · local v%2\$d → author v%3\$d",
        "share.syncUpToDate" to "Instance already matches the author's latest version (v%1\$d).",
        "share.syncAddedHeader" to "To be added (%1\$d):",
        "share.syncUpdatedHeader" to "To be updated (%1\$d):",
        "share.syncRemovedHeader" to "To be removed (%1\$d):",
        "share.syncBackupHint" to "Current .jar files will be backed up to .backup-mods/ before syncing.",
        "share.syncConfirmButton" to "Sync with author",
        "share.syncing" to "Syncing…",
        "share.syncStageBackup" to "Backing up current mods (%1\$d) to .backup-mods/…",
        "share.syncStageRemoving" to "Removing %1\$d/%2\$d: %3\$s",
        "share.syncStageInstalling" to "Installing %1\$d/%2\$d: %3\$s",
        "share.syncDoneTitle" to "Pack synced: v%1\$d → v%2\$d",
        "share.syncDoneStats" to "Added/updated: %1\$d · removed: %2\$d · backed up: %3\$d",
        "share.syncDoneBanner" to "Pack %1\$s synced to v%2\$d (backup saved in .backup-mods/).",
        "share.syncSkipped" to "Could not install: %1\$s",
    )

    /** Key-based lookup for UI strings migrated after the typed catalog was introduced. */
    fun tr(key: String): String = when (key) {
        "diagnostics" -> strings.diagnostics
        "gameRunning" -> strings.gameRunning
        "preparing" -> strings.preparing
        "splashHint" -> strings.splashHint
        "memoryHintInstance" -> strings.memoryHintInstance
        "memoryHintNew" -> strings.memoryHintNew
        "memoryRange" -> strings.memoryRange
        else -> if (isRussian) ruText[key] ?: error("Unknown RU string key: $key") else enText[key] ?: error("Unknown EN string key: $key")
    }

    private val log = com.lumen.launcher.util.Log.get("Localization")

    /** Format a keyed string with positional arguments, falling back safely on invalid specifiers. */
    fun format(key: String, vararg args: Any?): String {
        val template = tr(key)
        return formatTemplate(template, *args, keyHint = key)
    }

    /** Format an arbitrary localized template string without crashing the UI on invalid specifiers. */
    fun formatTemplate(template: String, vararg args: Any?, keyHint: String = "<template>"): String =
        try {
            template.format(*args)
        } catch (e: java.util.IllegalFormatException) {
            log.warn("Invalid format string for {}: {}", keyHint, e.message)
            template
        }

    fun select(language: String) {
        val code = if (language.equals("ru", ignoreCase = true)) "ru" else "en"
        current = if (code == "ru") RussianStrings else EnglishStrings
        currentCode = code
    }

    /** Exposed to unit tests to enforce 1-to-1 RU/EN key parity and placeholder consistency. */
    internal fun ruCatalogForTest(): Map<String, String> = ruText

    internal fun enCatalogForTest(): Map<String, String> = enText

    val available: List<Pair<String, String>> = listOf("ru" to "Русский", "en" to "English")
}
