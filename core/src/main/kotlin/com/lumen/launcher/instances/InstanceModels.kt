package com.lumen.launcher.instances

import com.lumen.launcher.db.InstanceRow
import com.lumen.launcher.loaders.gameVersionFromProfileId
import com.lumen.launcher.mods.LoaderKind
import java.nio.file.Path
import java.nio.file.Paths
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/** User-facing instance settings, decoupled from the database row. */
data class Instance(
    val id: Long,
    val name: String,
    val gameDir: Path,
    /** Profile id used by `versions/<id>`: either a vanilla id or a loader profile id. */
    val versionId: String,
    /** Plain Minecraft version used for mod compatibility and content lookups. */
    val gameVersion: String,
    val loaderKind: LoaderKind?,
    val loaderVersion: String?,
    /** Saved target before the latest edit, so an incomplete change can be rolled back. */
    val previousGameVersion: String? = null,
    val previousLoaderKind: LoaderKind? = null,
    val previousLoaderVersion: String? = null,
    val memoryMb: Int,
    val jvmArgs: List<String>,
    val windowWidth: Int? = null,
    val windowHeight: Int? = null,
    val javaPath: Path? = null,
    val accountUuid: String? = null,
    val offlineNickname: String? = null,
    val iconPath: Path? = null,
    val shareCode: String? = null,
    val shareVersion: Int? = null,
    val isShareOwner: Boolean = false,
) {
    /** Target inferred from the persisted fields. */
    fun target(): InstanceTarget = InstanceTarget(gameVersion, loaderKind, loaderVersion)

    /** Profile id for launching; null when a loader build is not selected yet. */
    fun profileId(): String? = target().profileId()
}

/** Input for creating a new instance; the id and directory are allocated by [InstanceService]. */
data class InstanceDraft(
    val name: String,
    val versionId: String,
    val loaderKind: LoaderKind? = null,
    val loaderVersion: String? = null,
    val memoryMb: Int = 6144,
    val jvmArgs: List<String> = emptyList(),
    val offlineNickname: String? = null,
)

/** Column order used when the DB stores the arguments as a JSON array. */
private val jvmArgsSerializer = ListSerializer(String.serializer())

/** Encode JVM arguments for the `instances.jvm_args` column. */
fun encodeJvmArgs(args: List<String>): String = Json.encodeToString(jvmArgsSerializer, args)

/**
 * Decode the `instances.jvm_args` column. Newer rows hold a JSON array; anything else is
 * treated as a legacy space/line separated list so old databases keep working.
 */
fun decodeJvmArgs(raw: String?): List<String> {
    if (raw.isNullOrBlank()) return emptyList()
    val trimmed = raw.trim()
    if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
        runCatching {
            return Json.decodeFromString(jvmArgsSerializer, trimmed).filter { it.isNotBlank() }
        }
    }
    return trimmed.split(' ', '\n', '\t', '\r').map { it.trim() }.filter { it.isNotBlank() }
}

/** Map a persisted row onto the in-memory model. */
fun InstanceRow.toInstance(): Instance = Instance(
    id = id,
    name = name,
    gameDir = Paths.get(gameDir),
    versionId = versionId,
    gameVersion = gameVersion
        ?: gameVersionFromProfileId(versionId, LoaderKind.fromStored(loaderKind)),
    loaderKind = LoaderKind.fromStored(loaderKind),
    loaderVersion = loaderVersion,
    previousGameVersion = previousGameVersion,
    previousLoaderKind = LoaderKind.fromStored(previousLoaderKind),
    previousLoaderVersion = previousLoaderVersion,
    memoryMb = memoryMb,
    jvmArgs = decodeJvmArgs(jvmArgs),
    windowWidth = windowWidth,
    windowHeight = windowHeight,
    javaPath = javaPath?.let(Paths::get),
    accountUuid = accountUuid,
    offlineNickname = offlineNickname,
    iconPath = iconPath?.let(Paths::get),
    shareCode = shareCode,
    shareVersion = shareVersion,
    isShareOwner = isShareOwner,
)