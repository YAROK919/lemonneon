package com.lumen.launcher.util

import java.nio.file.Path

/**
 * Centralised path-traversal and Windows reserved-device-name guards shared by all archive
 * extractors, downloaders, watchers, and local file importers.
 */
object SafePaths {

    private val ILLEGAL_WINDOWS_CHARS = setOf('<', '>', ':', '"', '|', '?', '*')

    private val WINDOWS_RESERVED_NAMES = setOf(
        "CON", "PRN", "AUX", "NUL",
        "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
        "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9",
    )

    /** True when [segment] maps to a Windows DOS device name such as `CON`, `NUL`, or `AUX.txt`. */
    fun isWindowsReservedName(segment: String): Boolean {
        val trimmed = segment.trim().trimEnd('.', ' ')
        if (trimmed.isEmpty()) return false
        val base = trimmed.substringBefore('.').uppercase()
        return base in WINDOWS_RESERVED_NAMES
    }

    /**
     * Validate a relative archive or manifest path and return its clean path segments.
     *
     * Rejects empty paths, leading slashes, Windows drive prefixes, `..`/`.` traversal,
     * control characters, illegal Windows filename characters, and DOS device names.
     */
    fun validateRelativePath(rawEntry: String, allowTrailingSlash: Boolean = false): List<String> {
        if (rawEntry.isEmpty()) {
            throw SecurityException("Empty path entry is not allowed.")
        }
        if (rawEntry.any { it.code < 0x20 || it == '\u007F' }) {
            throw SecurityException("Control characters are not allowed in path: $rawEntry")
        }
        val normalized = rawEntry.replace('\\', '/')
        if (normalized.startsWith("/") || normalized.contains(':')) {
            throw SecurityException("Absolute or drive-prefixed path is not allowed: $rawEntry")
        }
        val stripped = if (allowTrailingSlash) normalized.trimEnd('/') else normalized
        if (stripped.isEmpty()) {
            throw SecurityException("Empty path entry is not allowed.")
        }
        val segments = stripped.split('/')
        for (segment in segments) {
            validateSegment(segment, rawEntry)
        }
        return segments
    }

    /**
     * Resolve an untrusted relative path [rawEntry] under [baseDir], throwing [SecurityException]
     * if it attempts Zip Slip, path traversal, absolute escaping, or targets a Windows device name.
     */
    fun resolveUnder(
        baseDir: Path,
        rawEntry: String,
        allowTrailingSlash: Boolean = false,
    ): Path {
        val segments = validateRelativePath(rawEntry, allowTrailingSlash = allowTrailingSlash)
        val root = baseDir.toAbsolutePath().normalize()
        var current = root
        for (segment in segments) {
            current = current.resolve(segment)
        }
        val resolved = current.toAbsolutePath().normalize()
        if (resolved == root || !resolved.startsWith(root)) {
            throw SecurityException("Path escapes target directory: $rawEntry")
        }
        return resolved
    }

    /**
     * Resolve a single untrusted filename directly inside [baseDir] (no subdirectories allowed).
     */
    fun resolveLeafFile(baseDir: Path, rawFileName: String): Path {
        if (rawFileName.isEmpty() || '/' in rawFileName || '\\' in rawFileName) {
            throw SecurityException("Subdirectory separators are not allowed in filename: $rawFileName")
        }
        val segments = validateRelativePath(rawFileName, allowTrailingSlash = false)
        if (segments.size != 1) {
            throw SecurityException("Expected a single filename segment: $rawFileName")
        }
        val root = baseDir.toAbsolutePath().normalize()
        val resolved = root.resolve(segments[0]).toAbsolutePath().normalize()
        if (resolved.parent != root || !resolved.startsWith(root)) {
            throw SecurityException("Filename escapes target directory: $rawFileName")
        }
        return resolved
    }

    /** True when [rawEntry] resolves cleanly inside [baseDir] without escaping. */
    fun isSafeRelativePath(rawEntry: String, allowTrailingSlash: Boolean = false): Boolean =
        runCatching { validateRelativePath(rawEntry, allowTrailingSlash = allowTrailingSlash) }.isSuccess

    private fun validateSegment(segment: String, fullEntry: String) {
        if (segment.isEmpty() || segment == "." || segment == "..") {
            throw SecurityException("Path traversal segment is not allowed: $fullEntry")
        }
        if (segment.endsWith(".") || segment.endsWith(" ")) {
            throw SecurityException("Trailing dot or space is not allowed on Windows: $fullEntry")
        }
        if (ILLEGAL_WINDOWS_CHARS.any { it in segment }) {
            throw SecurityException("Illegal filename character in path: $fullEntry")
        }
        if (isWindowsReservedName(segment)) {
            throw SecurityException("Reserved Windows device name is not allowed: $fullEntry")
        }
    }
}
