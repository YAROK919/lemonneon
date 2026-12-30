package com.lumen.launcher.instances

import com.lumen.launcher.loaders.loaderProfileId
import com.lumen.launcher.mods.LoaderKind

/** What is actually launched: vanilla, or vanilla with one specific loader build. */
data class InstanceTarget(
    val gameVersion: String,
    val loaderKind: LoaderKind? = null,
    val loaderVersion: String? = null,
) {
    /**
     * Profile id under `versions/`. A loader without a selected version has no profile yet, so
     * the instance remains editable but cannot be launched.
     */
    fun profileId(): String? = when {
        loaderKind == null -> gameVersion.takeIf { it.isNotBlank() }
        loaderVersion.isNullOrBlank() -> null
        else -> loaderProfileId(loaderKind, gameVersion, loaderVersion)
    }

    val isComplete: Boolean get() = profileId() != null
}
