package com.lumen.launcher.auth

import com.lumen.launcher.db.Database
import com.lumen.launcher.db.Db
import com.lumen.launcher.util.LumenException
import io.ktor.client.HttpClient
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * The account survives a restart, and exactly one account is active.
 *
 * "Restart" is simulated by building a second [AuthManager] over the same database and the
 * same credential store — that is all the next process would have.
 */
class AccountPersistenceTest {

    private val client = HttpClient()

    @AfterEach
    fun tearDown() {
        client.close()
    }

    private fun manager(db: Db, store: CredentialStore) =
        AuthManager(client = client, db = db, store = store)

    private fun microsoftSession() = AuthSession(
        accessToken = "mc-token",
        refreshToken = "ms-refresh",
        expiresAt = System.currentTimeMillis() + 3_600_000L,
        profile = MinecraftProfile(uuid = "0123456789abcdef0123456789abcdef", name = "Notch"),
    )

    @Test
    fun `an offline account survives a restart with the same uuid`() {
        val db = Database.openInMemory()
        val store = InMemoryCredentialStore()
        val created = manager(db, store).offline("Steve")

        val restored = manager(db, store).state()

        assertTrue(restored is AuthState.SignedIn, "the account must still be signed in")
        val session = (restored as AuthState.SignedIn).session
        assertEquals("Steve", session.profile.name)
        assertEquals(created.profile.uuid, session.profile.uuid)
        assertEquals(OfflineAccount("Steve").uuidHex, session.profile.uuid)
        assertEquals("legacy", session.userType)
        assertEquals("0", session.accessToken)
    }

    @Test
    fun `signing in offline replaces a stored Microsoft session`() {
        val db = Database.openInMemory()
        val store = InMemoryCredentialStore()
        MicrosoftAuthService(client, store = store).persist(microsoftSession())

        manager(db, store).offline("Alex")

        assertNull(store.load(MicrosoftAuthService.KEY_SESSION), "the old token must be gone")
        val state = manager(db, store).state()
        assertTrue(state is AuthState.SignedIn)
        assertEquals("Alex", (state as AuthState.SignedIn).session.profile.name)
    }

    @Test
    fun `a Microsoft session wins over a remembered offline nickname`() {
        val db = Database.openInMemory()
        val store = InMemoryCredentialStore()
        manager(db, store).offline("Alex")
        MicrosoftAuthService(client, store = store).persist(microsoftSession())

        val state = manager(db, store).state()

        assertEquals("Notch", (state as AuthState.SignedIn).session.profile.name)
    }

    @Test
    fun `the same nickname is one account, not two`() {
        val db = Database.openInMemory()
        val store = InMemoryCredentialStore()
        val first = manager(db, store).offline("Steve")
        val second = manager(db, store).offline("Steve")

        assertEquals(first.profile.uuid, second.profile.uuid)
        val rows = db.conn.createStatement().use { st ->
            st.executeQuery("SELECT COUNT(*) FROM meta WHERE key = 'auth.offline.account'").use { rs ->
                rs.next()
                rs.getInt(1)
            }
        }
        assertEquals(1, rows)
    }

    @Test
    fun `signing out forgets the offline account`() {
        val db = Database.openInMemory()
        val store = InMemoryCredentialStore()
        val auth = manager(db, store)
        auth.offline("Steve")

        runBlocking { auth.signOut() }

        assertTrue(auth.state() is AuthState.Offline)
        assertTrue(manager(db, store).state() is AuthState.Offline, "and it stays gone")
    }

    @Test
    fun `an invalid nickname changes nothing`() {
        val db = Database.openInMemory()
        val store = InMemoryCredentialStore()
        val auth = manager(db, store)
        auth.offline("Steve")

        val error = runCatching { auth.offline("Steve!") }.exceptionOrNull()

        assertTrue(error is LumenException)
        assertEquals("Steve", (auth.state() as AuthState.SignedIn).session.profile.name)
    }
}
