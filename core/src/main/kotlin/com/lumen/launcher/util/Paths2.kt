package com.lumen.launcher.util

import java.nio.file.Path
import java.nio.file.Paths

/** Small `Path` utilities that `java.nio.file.Path` lacks. */
object Paths2 {
    fun sibling(path: Path, name: String): Path = path.parent?.resolve(name) ?: Paths.get(name)

    fun of(vararg parts: String): Path = Paths.get(parts.first(), *parts.drop(1).toTypedArray())

    /** Replace the file extension (keeps the dot). `a.jar` -> `a.jar.disabled`. */
    fun appendToName(path: Path, suffix: String): Path = sibling(path, path.fileName.toString() + suffix)

    /** Strip the trailing extension, e.g. `mod-1.0.jar` -> `mod-1.0`. */
    fun nameWithoutExtension(path: Path): String =
        path.fileName.toString().substringBeforeLast('.', path.fileName.toString())

    fun extension(path: Path): String = path.fileName.toString().substringAfterLast('.', "")
}