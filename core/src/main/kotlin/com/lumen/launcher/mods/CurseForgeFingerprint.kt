package com.lumen.launcher.mods

import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path

/**
 * CurseForge fingerprint (MurmurHash2-32, seed 1) of a local mod jar.
 *
 * CurseForge identifies a file by this 32-bit hash, not by SHA-1: the official client and Prism
 * Launcher compute it so a jar found on disk can be matched to a catalogue project without a
 * name search, which is how "which project is this file?" becomes exact. The hash is defined
 * over the file bytes *with tab, LF, CR and space removed* — those four bytes are stripped
 * before hashing, and forgetting that step produces a value that never matches anything.
 *
 * Only the algorithm lives here: the lookup itself goes through [CurseForgeRepository], so the
 * same shared HTTP client and API key serve it.
 */
object CurseForgeFingerprint {

    /** Bytes CurseForge drops before hashing: tab, LF, CR and space. */
    private val STRIPPED: Set<Int> = setOf(9, 10, 13, 32)

    private const val M = 0x5bd1e995
    private const val R = 24

    /** MurmurHash2 (32-bit) with seed 1, as CurseForge and Prism Launcher compute it. */
    fun murmurHash2(bytes: ByteArray, seed: Int = 1): Long {
        var len = bytes.size
        var h = (seed xor len).toLong() and 0xFFFFFFFFL
        var i = 0
        while (len >= 4) {
            var k = (bytes[i].toLong() and 0xFF) or
                ((bytes[i + 1].toLong() and 0xFF) shl 8) or
                ((bytes[i + 2].toLong() and 0xFF) shl 16) or
                ((bytes[i + 3].toLong() and 0xFF) shl 24)
            k = k and 0xFFFFFFFFL
            k = (k * M) and 0xFFFFFFFFL
            k = (k xor (k ushr R)) and 0xFFFFFFFFL
            k = (k * M) and 0xFFFFFFFFL
            h = (h * M) and 0xFFFFFFFFL
            h = (h xor k) and 0xFFFFFFFFL
            i += 4
            len -= 4
        }
        // Хвост применяется каскадом, как в эталоне: остаток 3 требует и обработку байта 2, и
// байта 1, и байта 0. Здесь именно отдельные `if`, а не `when`: `when` выполнил бы только
// одну ветку, и хэши для длин 2 и 3 молча разошлись бы с CurseForge.
        if (len == 3) h = (h xor ((bytes[i + 2].toLong() and 0xFF) shl 16)) and 0xFFFFFFFFL
        if (len >= 2) h = (h xor ((bytes[i + 1].toLong() and 0xFF) shl 8)) and 0xFFFFFFFFL
        if (len >= 1) {
            h = (h xor (bytes[i].toLong() and 0xFF)) and 0xFFFFFFFFL
            h = (h * M) and 0xFFFFFFFFL
        }
        // Последние три шага применяются всегда, независимо от длины остатка: пропустить их для
        // len==0 — самая частая ошибка реализации, и именно она даёт вечно несовпадающий хэш.
        h = (h xor (h ushr 13)) and 0xFFFFFFFFL
        h = (h * M) and 0xFFFFFFFFL
        h = (h xor (h ushr 15)) and 0xFFFFFFFFL
        return h and 0xFFFFFFFFL
    }

    /** Fingerprint of raw bytes, with the four whitespace bytes removed first. */
    fun ofBytes(bytes: ByteArray): Long {
        val filtered = ByteArray(bytes.size)
        var n = 0
        for (b in bytes) {
            if ((b.toInt() and 0xFF) !in STRIPPED) filtered[n++] = b
        }
        return murmurHash2(filtered.copyOf(n))
    }

    /**
     * Fingerprint of a file.
     *
     * The jar is read in full into a bounded buffer because MurmurHash2 seeds itself with
     * `seed xor length`, so the length must be known before the first block is mixed — a true
     * streaming hash would need two passes over the file, which costs more than one bounded read.
     * Returns 0 for a missing or unreadable file: 0 is never a valid fingerprint for a real
     * jar, so callers can treat it as "unknown" without a separate null path.
     */
    fun ofFile(file: Path): Long = try {
        Files.newInputStream(file).use { input -> ofStream(input) }
    } catch (_: java.io.IOException) {
        0L
    } catch (_: SecurityException) {
        0L
    }

    private fun ofStream(input: InputStream): Long {
        val buffer = java.io.ByteArrayOutputStream()
        val chunk = ByteArray(64 * 1024)
        var read = input.read(chunk)
        while (read >= 0) {
            buffer.write(chunk, 0, read)
            read = input.read(chunk)
        }
        return ofBytes(buffer.toByteArray())
    }
}