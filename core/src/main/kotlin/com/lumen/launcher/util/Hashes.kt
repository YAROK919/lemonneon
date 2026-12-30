package com.lumen.launcher.util

import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest

/** Message-digest helpers. Minecraft uses SHA-1 everywhere; SHA-256 for self-update packaging. */
object Hashes {

    private const val HEX = "0123456789abcdef"

    fun sha1(file: Path): String = Files.newInputStream(file).use { digestHex("SHA-1", it) }

    fun sha256(file: Path): String = Files.newInputStream(file).use { digestHex("SHA-256", it) }

    fun sha512(file: Path): String = Files.newInputStream(file).use { digestHex("SHA-512", it) }

    fun sha1(bytes: ByteArray): String = digestHex("SHA-1", bytes.inputStream())

    fun sha256(bytes: ByteArray): String = digestHex("SHA-256", bytes.inputStream())

    fun sha512(bytes: ByteArray): String = digestHex("SHA-512", bytes.inputStream())

    fun sha1(input: InputStream): String = input.use { digestHex("SHA-1", it) }

    fun sha256(input: InputStream): String = input.use { digestHex("SHA-256", it) }

    fun sha512(input: InputStream): String = input.use { digestHex("SHA-512", it) }

    /** Null-safe: returns `null` when the file is missing rather than throwing. */
    fun sha1OrNull(file: Path): String? = runCatching { sha1(file) }.getOrNull()

    /** Null-safe SHA-512 digest: returns `null` when the file is missing rather than throwing. */
    fun sha512OrNull(file: Path): String? = runCatching { sha512(file) }.getOrNull()

    /** Hash the first [length] bytes — used for resume validation of a `.part` file. */
    fun digestHex(algorithm: String, input: InputStream, length: Long = Long.MAX_VALUE): String {
        val md = MessageDigest.getInstance(algorithm)
        val buffer = ByteArray(8192)
        var remaining = length
        while (remaining > 0) {
            val want = minOf(buffer.size.toLong(), remaining).toInt()
            val read = input.read(buffer, 0, want)
            if (read < 0) break
            md.update(buffer, 0, read)
            remaining -= read
        }
        return md.digest().toHex()
    }

    fun ByteArray.toHex(): String {
        val sb = StringBuilder(size * 2)
        for (b in this) {
            val v = b.toInt() and 0xFF
            sb.append(HEX[v ushr 4]).append(HEX[v and 0x0F])
        }
        return sb.toString()
    }

    /** Constant-time comparison for token/signature checks. */
    fun constantTimeEquals(a: String, b: String): Boolean {
        val aBytes = a.toByteArray(Charsets.UTF_8)
        val bBytes = b.toByteArray(Charsets.UTF_8)
        var diff = aBytes.size xor bBytes.size
        val len = maxOf(aBytes.size, bBytes.size)
        for (i in 0 until len) {
            val av = if (i < aBytes.size) aBytes[i].toInt() else 0
            val bv = if (i < bBytes.size) bBytes[i].toInt() else 0
            diff = diff or (av xor bv)
        }
        return diff == 0
    }
}