package com.lumen.launcher.mods

import com.lumen.launcher.util.ErrorCode
import com.lumen.launcher.util.RecoveryAction
import com.lumen.launcher.util.SafePaths
import com.lumen.launcher.util.lumenError
import java.nio.file.Path

/** Helpers for turning untrusted repository file names into safe local paths. */
object ModFileName {

    private val ILLEGAL_WINDOWS = setOf('<', '>', ':', '"', '|', '?', '*')

    /**
     * Basename only: rejects traversal, absolute paths, Windows drive/UNC prefixes and
     * reserved device names. Throws a user-facing error instead of ever returning a path
     * outside the mods directory.
     */
    fun sanitize(raw: String): String {
        val normalized = raw.trim().replace('\\', '/')
        if (normalized.isEmpty()) {
            throw lumenError(ErrorCode.INCOMPATIBLE, "Имя файла мода пустое.")
        }
        if ('/' in normalized || normalized == "." || normalized == ".." ||
            normalized.startsWith("..") || normalized.any { it.code < 0x20 || it == '\u007F' } ||
            normalized.endsWith(".") || normalized.endsWith(" ")
        ) {
            throw lumenError(
                ErrorCode.INCOMPATIBLE,
                "Недопустимое имя файла мода: путь или переход в родительскую папку запрещены.",
            )
        }
        if (ILLEGAL_WINDOWS.any { it in normalized }) {
            throw lumenError(ErrorCode.INCOMPATIBLE, "Недопустимое имя файла мода: запрещённые символы.")
        }
        val name = normalized.substringAfterLast('/')
        val stem = name.substringBeforeLast('.').trim().trimEnd('.', ' ')
        if (stem.isEmpty() || SafePaths.isWindowsReservedName(name)) {
            throw lumenError(ErrorCode.INCOMPATIBLE, "Недопустимое имя файла мода.")
        }
        return name
    }

    /** Strip a trailing `.disabled` marker (case-insensitive) to recover the logical filename. */
    fun enabledName(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.endsWith(".disabled", ignoreCase = true)) {
            trimmed.substring(0, trimmed.length - ".disabled".length)
        } else {
            trimmed
        }
    }

    /** True when [raw] is safe to join with a mods directory. */
    fun isValid(raw: String): Boolean = runCatching { sanitize(raw) }.isSuccess

    /** Join a sanitised file name to [dir] through [SafePaths], verifying the result stays inside it. */
    fun resolveIn(dir: Path, raw: String): Path {
        val sanitized = sanitize(raw)
        val target = try {
            SafePaths.resolveLeafFile(dir, sanitized)
        } catch (sec: SecurityException) {
            throw lumenError(
                ErrorCode.INCOMPATIBLE,
                "Invalid content filename: $raw",
                RecoveryAction.None,
                sec,
            )
        }
        val dirRoot = dir.toAbsolutePath().normalize()
        if (!target.startsWith(dirRoot) || target.parent != dirRoot) {
            throw lumenError(
                ErrorCode.PERMISSION_DENIED,
                "Target file escaped directory bounds.",
                RecoveryAction.None,
            )
        }
        return target
    }

    /**
     * Atomically toggle `<name>.ext` <-> `<name>.ext.disabled` inside [dir].
     *
     * Validates both filenames through [SafePaths.resolveLeafFile] and refuses to overwrite when
     * both `<name>.ext` and `<name>.ext.disabled` already exist on disk (name conflict guard).
     */
    fun toggle(dir: Path, rawFileName: String, enabled: Boolean): Path {
        val logicalName = sanitize(enabledName(rawFileName))
        val disabledName = sanitize("$logicalName.disabled")
        val livePath = try {
            SafePaths.resolveLeafFile(dir, logicalName)
        } catch (sec: SecurityException) {
            throw lumenError(ErrorCode.INCOMPATIBLE, "Unsafe filename: $rawFileName", cause = sec)
        }
        val disabledPath = try {
            SafePaths.resolveLeafFile(dir, disabledName)
        } catch (sec: SecurityException) {
            throw lumenError(ErrorCode.INCOMPATIBLE, "Unsafe filename: $disabledName", cause = sec)
        }

        val liveExists = java.nio.file.Files.exists(livePath, java.nio.file.LinkOption.NOFOLLOW_LINKS)
        val disabledExists = java.nio.file.Files.exists(disabledPath, java.nio.file.LinkOption.NOFOLLOW_LINKS)
        if ((liveExists && java.nio.file.Files.isSymbolicLink(livePath)) ||
            (disabledExists && java.nio.file.Files.isSymbolicLink(disabledPath))
        ) {
            throw lumenError(
                ErrorCode.PERMISSION_DENIED,
                "Symbolic links cannot be toggled in content directories: $logicalName",
            )
        }
        if (liveExists && disabledExists) {
            throw lumenError(
                ErrorCode.INCOMPATIBLE,
                "Name conflict: both $logicalName and $disabledName already exist.",
            )
        }

        return try {
            if (enabled) {
                when {
                    disabledExists -> {
                        com.lumen.launcher.util.Files2.atomicMoveNoReplace(disabledPath, livePath)
                        livePath
                    }
                    liveExists -> livePath
                    else -> throw lumenError(ErrorCode.NOT_FOUND, "File not found: $disabledName")
                }
            } else {
                when {
                    liveExists -> {
                        com.lumen.launcher.util.Files2.atomicMoveNoReplace(livePath, disabledPath)
                        disabledPath
                    }
                    disabledExists -> disabledPath
                    else -> throw lumenError(ErrorCode.NOT_FOUND, "File not found: $logicalName")
                }
            }
        } catch (e: java.nio.file.FileAlreadyExistsException) {
            throw lumenError(
                ErrorCode.INCOMPATIBLE,
                "Name conflict: both $logicalName and $disabledName already exist.",
                cause = e,
            )
        }
    }

    private fun reserved(stem: String): Boolean =
        stem.uppercase().substringBefore('.') in setOf(
            "CON", "PRN", "AUX", "NUL",
            "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
            "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9",
        )

    /** Basename of a path, also used when interpreting an installed mod file name. */
    fun basename(path: Path): String = path.fileName?.toString() ?: ""
}
