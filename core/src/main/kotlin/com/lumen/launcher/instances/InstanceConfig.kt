package com.lumen.launcher.instances

import com.lumen.launcher.util.Files2
import com.lumen.launcher.util.Log
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** Serializable snapshot of an instance, stored in `instance.json` next to the game directory. */
@Serializable
data class InstanceConfigSchema(
    val id: Long,
    val name: String,
    val gameDir: String,
    val versionId: String,
    val gameVersion: String? = null,
    val loaderKind: String? = null,
    val loaderVersion: String? = null,
    val memoryMb: Int = 6144,
    val jvmArgs: List<String> = emptyList(),
    val windowWidth: Int? = null,
    val windowHeight: Int? = null,
    val javaPath: String? = null,
    val accountUuid: String? = null,
    val offlineNickname: String? = null,
    val iconPath: String? = null,
    val shareCode: String? = null,
    val shareVersion: Int? = null,
    val isShareOwner: Boolean = false,
) {
    companion object {
        /** File name of the snapshot inside the instance directory. */
        const val FILE_NAME = "instance.json"

        private const val BACKUP_SUFFIX = ".bak"

        /** Reserved for future schema windows; unused today. */
        private val log = Log.get("InstanceConfig")
        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            prettyPrint = true
        }

        /** Build a serializable snapshot from the in-memory model. */
        fun from(instance: Instance): InstanceConfigSchema = InstanceConfigSchema(
            id = instance.id,
            name = instance.name,
            gameDir = instance.gameDir.toString(),
            versionId = instance.versionId,
            gameVersion = instance.gameVersion,
            loaderKind = instance.loaderKind?.name,
            loaderVersion = instance.loaderVersion,
            memoryMb = instance.memoryMb,
            jvmArgs = instance.jvmArgs,
            windowWidth = instance.windowWidth,
            windowHeight = instance.windowHeight,
            javaPath = instance.javaPath?.toString(),
            accountUuid = instance.accountUuid,
            offlineNickname = instance.offlineNickname,
            iconPath = instance.iconPath?.toString(),
            shareCode = instance.shareCode,
            shareVersion = instance.shareVersion,
            isShareOwner = instance.isShareOwner,
        )

        /** Path of the snapshot that belongs to [instance]. */
        fun path(instance: Instance): Path = instance.gameDir.resolve(FILE_NAME)

        /** Write the snapshot atomically; a reader never observes a half-written file. */
        fun write(instance: Instance): Path {
            val target = path(instance)
            Files2.ensureParent(target)
            val part = Files2.partFile(target)
            Files2.ensureFile(part)
            Files.writeString(part, json.encodeToString(serializer(), from(instance)))
            Files2.atomicMove(part, target)
            return target
        }

        /**
         * Read the snapshot of an instance.
         * A corrupted file is renamed to `instance.json.bak` and `null` is returned: the
         * database row remains the source of truth, so the launcher keeps starting.
         */
        fun read(instance: Instance): InstanceConfigSchema? = read(path(instance))

        /** Read a snapshot by path, quarantining a corrupted file instead of throwing. */
        fun read(file: Path): InstanceConfigSchema? {
            if (!Files.isRegularFile(file)) return null
            return try {
                json.decodeFromString(serializer(), Files.readString(file))
            } catch (e: SerializationException) {
                quarantine(file, "некорректный JSON")
                null
            } catch (e: IllegalArgumentException) {
                quarantine(file, "некорректная структура")
                null
            } catch (e: java.io.IOException) {
                quarantine(file, "ошибка чтения")
                null
            } catch (t: Throwable) {
                if (t is java.nio.channels.ClosedByInterruptException) throw t
                quarantine(file, t::class.simpleName ?: "ошибка")
                null
            }
        }

        private fun quarantine(file: Path, reason: String) {
            log.warn("Снимок {} нельзя разобрать ({}), переносим в {}.", file, reason, file.fileName.toString() + BACKUP_SUFFIX)
            runCatching {
                val backup = file.resolveSibling(file.fileName.toString() + BACKUP_SUFFIX)
                Files.move(file, backup, StandardCopyOption.REPLACE_EXISTING)
            }.onFailure { System.err.println("quarantine failed for $file") }
        }
    }
}
