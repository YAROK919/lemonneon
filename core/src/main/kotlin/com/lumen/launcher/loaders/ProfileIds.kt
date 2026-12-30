package com.lumen.launcher.loaders

import com.lumen.launcher.mods.LoaderKind

/**
 * Canonical profile id for one loader build.
 *
 * Keeping this in one place matters: the installer writes `versions/<id>/<id>.json`, while the
 * instance row must point at that exact id at launch. Deriving it in two call sites lets the two
 * drift apart after a loader changes its naming convention.
 */
fun loaderProfileId(
    kind: LoaderKind,
    gameVersion: String,
    loaderVersion: String,
): String = when (kind) {
    LoaderKind.FABRIC -> "fabric-loader-$loaderVersion-$gameVersion"
    LoaderKind.QUILT -> "quilt-loader-$loaderVersion-$gameVersion"
    LoaderKind.FORGE -> "$gameVersion-forge-$loaderVersion"
    LoaderKind.NEOFORGE -> "neoforge-$loaderVersion"
    else -> "${kind.name.lowercase()}-$loaderVersion-$gameVersion"
}

/**
 * Old rows only have `version_id`. Vanilla ids are game versions; loader ids carry a suffix that
 * differs per loader, so the game version is recovered by trying the known profile shapes.
 */
fun gameVersionFromProfileId(profileId: String, kind: LoaderKind?): String {
    if (kind == null) return profileId
    val version = when (kind) {
        LoaderKind.FABRIC, LoaderKind.QUILT ->
            profileId.substringAfter("-loader-", "").substringAfterLast('-', "")
        LoaderKind.FORGE -> profileId.substringBefore("-forge-")
        LoaderKind.NEOFORGE -> profileId.substringAfter("neoforge-", "")
        else -> profileId.substringBefore('-')
    }
    return version.takeIf { it.isNotEmpty() } ?: profileId.substringBefore('-')
}
