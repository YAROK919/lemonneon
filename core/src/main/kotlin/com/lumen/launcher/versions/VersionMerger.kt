package com.lumen.launcher.versions

import com.lumen.launcher.util.lumenError
import com.lumen.launcher.util.ErrorCode

/**
 * Merges a loader's version JSON (which has `inheritsFrom` pointing at a vanilla version)
 * with its parent. Fabric/Quilt overlay is simple: parent + overlay libraries, parent + overlay
 * arguments, overlay mainClass wins. Forge/NeoForge additionally inject processor-generated
 * arguments, which are added by the loader installer before this merge runs.
 *
 * Keeping this pure (no I/O, no network) is what makes it unit-testable.
 */
object VersionMerger {

    /**
     * Produce the final launchable version: parent fields the child omits are inherited;
     * libraries are unioned (child overrides parent by coordinates); arguments are
     * concatenated (jvm first from parent, then child — flags later on the command line win).
     */
    fun merge(parent: MinecraftVersion, child: MinecraftVersion): MinecraftVersion {
        if (!child.inheritsFrom.isNullOrBlank() && child.inheritsFrom != parent.id) {
            throw lumenError(
                ErrorCode.CORRUPT_MANIFEST,
                "Загрузчик ссылается на неизвестную базовую версию ${child.inheritsFrom}.",
            )
        }

        val mergedLibraries = VersionJsonWriter.mergeLibraries(parent.libraries, child.libraries)

        val mergedArgs: VersionArguments = mergeArguments(parent.arguments, child.arguments)

        // A child without explicit game arguments but with a parent's legacy string inherits it.
        val legacyArgs = child.minecraftArguments ?: parent.minecraftArguments?.takeIf { child.arguments == null }

        return parent.copy(
            id = child.id,
            type = child.type ?: parent.type,
            mainClass = child.mainClass ?: parent.mainClass,
            minecraftArguments = legacyArgs,
            arguments = mergedArgs.takeIf { it.game.isNotEmpty() || it.jvm.isNotEmpty() },
            assetIndex = child.assetIndex ?: parent.assetIndex,
            assets = child.assets ?: parent.assets,
            downloads = mergeDownloads(parent.downloads, child.downloads),
            libraries = mergedLibraries,
            javaVersion = child.javaVersion ?: parent.javaVersion,
            releaseTime = child.releaseTime ?: parent.releaseTime,
            time = child.time ?: parent.time,
            complianceLevel = maxOf(parent.complianceLevel, child.complianceLevel),
            inheritsFrom = null,
            jar = child.jar ?: parent.jar,
            logging = child.logging ?: parent.logging,
            minimumLauncherVersion = child.minimumLauncherVersion ?: parent.minimumLauncherVersion,
        )
    }

    private fun mergeArguments(parent: VersionArguments?, child: VersionArguments?): VersionArguments {
        val p = parent ?: VersionArguments()
        val c = child ?: VersionArguments()
        return VersionArguments(
            game = p.game + c.game,
            jvm = p.jvm + c.jvm,
        )
    }

    private fun mergeDownloads(parent: VersionDownloads, child: VersionDownloads): VersionDownloads =
        VersionDownloads(
            client = child.client ?: parent.client,
            server = child.server ?: parent.server,
            clientMappings = child.clientMappings ?: parent.clientMappings,
            serverMappings = child.serverMappings ?: parent.serverMappings,
        )

    /**
     * True when the version is a loader overlay that still needs resolving against its parent.
     */
    fun needsInheritance(version: MinecraftVersion): Boolean = !version.inheritsFrom.isNullOrBlank()
}