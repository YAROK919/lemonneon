package com.lumen.launcher.util

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class SingleInstanceLockTest {

    @Test
    fun `second instance fails to acquire lock and wakes the primary instance`(@TempDir dir: Path) {
        val woken = CountDownLatch(1)
        val primary = SingleInstanceLock(dir)
        val secondary = SingleInstanceLock(dir)
        try {
            assertTrue(primary.acquire(onActivate = { woken.countDown() }))
            assertFalse(secondary.acquire())
            assertTrue(woken.await(3, TimeUnit.SECONDS), "Primary instance should receive wakeup signal")
        } finally {
            secondary.close()
            primary.close()
        }

        // After closing the primary lock, a fresh launch acquires cleanly.
        val replacement = SingleInstanceLock(dir)
        try {
            assertTrue(replacement.acquire())
        } finally {
            replacement.close()
        }
    }

    @Test
    fun `rejects oversized wake line and invalid nonce without activating primary`(@TempDir dir: Path) {
        val woken = CountDownLatch(1)
        val primary = SingleInstanceLock(dir)
        try {
            assertTrue(primary.acquire(onActivate = { woken.countDown() }))
            val endpoint = java.nio.file.Files.readString(dir.resolve("lumen.instance")).trim()
            val port = endpoint.substringBefore(':').toInt()

            // Send an oversized payload (> 256 bytes) without newline: must be dropped safely.
            java.net.Socket("127.0.0.1", port).use { sock ->
                sock.soTimeout = 1000
                sock.getOutputStream().write("A".repeat(4096).toByteArray())
                sock.getOutputStream().flush()
            }
            // Send wrong nonce: must not trigger callback.
            java.net.Socket("127.0.0.1", port).use { sock ->
                sock.soTimeout = 1000
                sock.getOutputStream().write("WAKE wrong-nonce\n".toByteArray())
                sock.getOutputStream().flush()
            }
            assertFalse(woken.await(300, TimeUnit.MILLISECONDS), "Invalid wake messages must not activate primary")
        } finally {
            primary.close()
        }
    }
}
