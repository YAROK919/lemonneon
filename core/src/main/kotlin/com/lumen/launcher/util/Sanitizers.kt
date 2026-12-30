package com.lumen.launcher.util

/**
 * Input sanitisers shared by the manifest cache, the loader installer and the version picker.
 *
 * They live in `util` rather than on the repository so a unit test can pin them without
 * constructing an HTTP client or a database.
 */
object Sanitizers {

    /**
     * A Minecraft version id is used verbatim as a directory name under `versions/`, so it is
     * restricted to the characters Mojang and the loaders actually emit. Blank, over-long and
     * anything containing a path separator or a dot-dot sequence is refused with `null`.
     */
    fun versionId(id: String): String? {
        val trimmed = id.trim()
        if (trimmed.isEmpty() || trimmed.length > 96) return null
        if (trimmed == "." || trimmed == ".." || trimmed.contains("..")) return null
        if (trimmed.endsWith(".") || SafePaths.isWindowsReservedName(trimmed)) return null
        val allowed = trimmed.all { ch ->
            ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' ||
                ch == '.' || ch == '-' || ch == '_' || ch == '+'
        }
        return trimmed.takeIf { allowed }
    }

    /** A single path segment for an instance directory: lowercase-safe, no separators. */
    fun instanceSlug(name: String): String {
        val slug = name.trim()
            .map { ch -> if (ch.isLetterOrDigit() || ch == '-' || ch == '_') ch else '_' }
            .joinToString("")
            .trim('_')
            .lowercase()
            .take(48)
            .ifEmpty { "instance" }
        return if (SafePaths.isWindowsReservedName(slug)) "instance_$slug" else slug
    }

    /** A file name a repository supplied, reduced to a safe basename (no directories). */
    fun fileName(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.any { it.code < 0x20 || it == '\u007F' }) return null
        val base = trimmed.replace('\\', '/').substringAfterLast('/').trimEnd('.', ' ')
        if (base.isEmpty() || base == "." || base == ".." || ':' in base) return null
        if (base.any { it in "<>\"|?*" } || SafePaths.isWindowsReservedName(base)) return null
        return base.take(160)
    }
}