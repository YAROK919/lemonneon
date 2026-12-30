package com.lumen.launcher.loaders

import com.lumen.launcher.mods.LoaderKind

/**
 * A single selectable loader build for one game version.
 *
 * `loaderVersion` is the loader's own version string (`0.16.9` for Fabric, `47.2.0` for
 * Forge, `21.1.80` for NeoForge); the pair (kind, loaderVersion, gameVersion) identifies
 * exactly one installable profile.
 */
data class LoaderVersion(
    val kind: LoaderKind,
    val loaderVersion: String,
    val gameVersion: String,
    val stable: Boolean,
    /** Maven coordinate of the loader module, when the provider publishes one. */
    val maven: String? = null,
) {
    /**
     * Version id written under `versions/<id>/`. Matches the convention the loader installers
     * themselves use, so a profile installed by Lumen looks identical to one installed by
     * the loader's own installer.
     */
    val versionId: String get() = loaderProfileId(kind, gameVersion, loaderVersion)

    val displayName: String get() = "${kind.displayName} $loaderVersion"
}

/** What the user picked in the launcher before installation starts. */
data class LoaderChoice(
    val kind: LoaderKind,
    val gameVersion: String,
    val loaderVersion: String,
)

/** Stages reported while a loader is installed. */
enum class LoaderStage(val message: String) {
    RESOLVING("Определение версии загрузчика…"),
    DOWNLOADING_PROFILE("Загрузка профиля загрузчика…"),
    DOWNLOADING_LIBRARIES("Загрузка библиотек загрузчика…"),
    EXTRACTING_INSTALLER("Распаковка установщика…"),
    RUNNING_PROCESSORS("Подготовка файлов загрузчика…"),
    WRITING_VERSION("Запись профиля версии…"),
    DONE("Готово"),
}

/** Progress of a loader install, additive over [LoaderStage]. */
data class LoaderInstallProgress(
    val stage: LoaderStage,
    val current: Int = 0,
    val total: Int = 0,
    val detail: String = "",
) {
    val fraction: Float get() = if (total > 0) current.toFloat() / total else 0f
}