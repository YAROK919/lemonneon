package com.lumen.launcher.auth

import java.nio.charset.StandardCharsets
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Offline identity and session lifecycle. The offline UUID must be exactly the scheme servers
 * have always used, because anything else would make a Lumen offline player a different
 * player from the same nickname launched elsewhere.
 */
class OfflineAccountTest {

    @Test
    fun `offline uuid matches the documented name-based v3 scheme`() {
        // Known values from the long-standing offline scheme: UUID.nameUUIDFromBytes("OfflinePlayer:<name>").
        val steve = OfflineAccount("Steve")
        val expected = UUID.nameUUIDFromBytes("OfflinePlayer:Steve".toByteArray(StandardCharsets.UTF_8))
        assertEquals(expected, steve.uuid)
        assertEquals(expected.toString().replace("-", ""), steve.uuidHex)
    }

    @Test
    fun `uuid is a version 3 UUID`() {
        assertEquals(3, OfflineAccount("Notch").uuid.version())
    }

    @Test
    fun `different names produce different uuids`() {
        assertNotEquals(OfflineAccount("Steve").uuid, OfflineAccount("Alex").uuid)
    }

    @Test
    fun `case matters, matching the reference implementation`() {
        assertNotEquals(OfflineAccount("Steve").uuid, OfflineAccount("steve").uuid)
    }

    @Test
    fun `the undashed form is 32 hex characters`() {
        val hex = OfflineAccount("Player").uuidHex
        assertEquals(32, hex.length)
        assertTrue(hex.all { it in "0123456789abcdef" })
    }
}

class AuthSessionTest {

    private fun session(expiresAt: Long, token: String = "t") = AuthSession(
        accessToken = token,
        refreshToken = "refresh",
        expiresAt = expiresAt,
        profile = MinecraftProfile(uuid = "0".repeat(32), name = "Steve"),
    )

    @Test
    fun `a session well inside its lifetime is not expired`() {
        assertFalse(session(System.currentTimeMillis() + 10 * 60_000L).isExpired)
    }

    @Test
    fun `a session inside the safety margin is already treated as expired`() {
        assertTrue(session(System.currentTimeMillis() + 30_000L).isExpired)
    }

    @Test
    fun `a session past its deadline is expired`() {
        assertTrue(session(System.currentTimeMillis() - 1_000L).isExpired)
    }

    @Test
    fun `refreshableAt is the deadline minus the margin`() {
        val deadline = 1_000_000L
        assertEquals(deadline - AuthSession.EXPIRY_MARGIN_MS, session(deadline).refreshableAt)
    }

    @Test
    fun `refreshableAt never goes negative`() {
        assertEquals(0L, session(100L).refreshableAt)
    }

    @Test
    fun `an offline session is never treated as expired`() {
        val offline = AuthSession.neverExpiring("0", MinecraftProfile("0".repeat(32), "Steve"))
        assertFalse(offline.isExpired)
        assertEquals(Long.MAX_VALUE, offline.expiresAt)
        assertEquals("legacy", offline.userType)
    }

    @Test
    fun `a session round-trips through the credential JSON shape`() {
        val original = session(System.currentTimeMillis() + 3_600_000L).copy(xuid = "123", userHash = "abc")
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val text = json.encodeToString(AuthSession.serializer(), original)
        val back = json.decodeFromString(AuthSession.serializer(), text)
        assertEquals(original, back)
    }
}

class AuthStateTest {

    @Test
    fun `the three states are distinct`() {
        val offline: AuthState = AuthState.Offline
        val signedIn: AuthState = AuthState.SignedIn(
            AuthSession.neverExpiring("0", MinecraftProfile("0".repeat(32), "Steve")),
        )
        val pending: AuthState = AuthState.DeviceCodePending("ABCD-1234", "https://microsoft.com/link", 900)

        assertTrue(offline is AuthState.Offline)
        assertTrue(signedIn is AuthState.SignedIn)
        assertTrue(pending is AuthState.DeviceCodePending)
        assertNotEquals(offline, signedIn)
    }
}