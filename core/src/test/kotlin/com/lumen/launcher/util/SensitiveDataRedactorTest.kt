package com.lumen.launcher.util

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SensitiveDataRedactorTest {

    @Test
    fun `redacts api keys, authorization headers, tokens, passwords, and windows usernames`() {
        val fakeBundledKey = "CF_BUNDLED_SUPER_SECRET_KEY_123456"
        val fakeAccessToken = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.abcDEF1234567890"
        val raw = """
            Loading config from C:\Users\Ярослав Тест\AppData\Roaming\Lumen\lumen.db
            Alternate path C:/Users/John Doe/Downloads/mod.jar
            Request header x-api-key: cf_live_header_secret_987
            Request header Authorization: Bearer secret_bearer_token_abc
            Xbox header Authorization: XBL3.0 x=123456789;xbox_secret_token_xyz
            Bundled key leaked: $fakeBundledKey
            CLI args: --username Steve --accessToken super_secret_mc_token --uuid 1234
            Legacy session: token:my_session_secret:00000000-0000-0000-0000-000000000001
            JSON body: {"access_token":"tok_1","refresh_token":"ref_2","password":"my_password_99"}
            JWT value: $fakeAccessToken
        """.trimIndent()

        val scrubbed = SensitiveDataRedactor.redact(
            input = raw,
            bundledKey = fakeBundledKey,
            userHome = "C:\\Users\\Ярослав Тест",
        )

        assertFalse(scrubbed.contains("Ярослав Тест"), "Cyrillic Windows username leaked: $scrubbed")
        assertFalse(scrubbed.contains("John Doe"), "Windows username with space leaked: $scrubbed")
        assertFalse(scrubbed.contains("cf_live_header_secret_987"), "x-api-key leaked")
        assertFalse(scrubbed.contains("secret_bearer_token_abc"), "Bearer token leaked")
        assertFalse(scrubbed.contains("xbox_secret_token_xyz"), "XBL token leaked")
        assertFalse(scrubbed.contains(fakeBundledKey), "Bundled CurseForge key leaked")
        assertFalse(scrubbed.contains("super_secret_mc_token"), "CLI accessToken leaked")
        assertFalse(scrubbed.contains("my_session_secret"), "Legacy token leaked")
        assertFalse(scrubbed.contains("tok_1"), "JSON access_token leaked")
        assertFalse(scrubbed.contains("ref_2"), "JSON refresh_token leaked")
        assertFalse(scrubbed.contains("my_password_99"), "JSON password leaked")
        assertFalse(scrubbed.contains(fakeAccessToken), "JWT leaked")

        assertTrue(scrubbed.contains("C:\\Users\\<USER>\\AppData\\Roaming\\Lumen\\lumen.db"))
        assertTrue(scrubbed.contains("C:/Users/<USER>/Downloads/mod.jar"))
        assertTrue(scrubbed.contains("x-api-key: <REDACTED>"))
        assertTrue(scrubbed.contains("Authorization: Bearer <REDACTED>"))
        assertTrue(scrubbed.contains("--accessToken <REDACTED>"))
    }

    @Test
    fun `redacts cloud tokens, curseforge bcrypt keys, owner bootstrap secret, standalone bearer, and ai keys`() {
        val fakeCloudToken = "lmn_" + "a1b2c3d4".repeat(8)
        val fakeCurseForgeBcrypt = "\$2a\$10\$" + "AbCdEfGhIjKlMnOpQrStUvWxYz0123456789./AbCdEfGhIjKlM"
        val fakeBootstrapSecret = "owner-super-bootstrap-secret-999"
        val fakeAiKey = "sk-proj-testkey1234567890abcdef"
        val raw = """
            Cloud session: $fakeCloudToken
            CurseForge bcrypt: $fakeCurseForgeBcrypt
            Bootstrap kv: OWNER_BOOTSTRAP_SECRET=$fakeBootstrapSecret
            Bootstrap json: {"bootstrapSecret":"another_bootstrap_val_123"}
            Standalone: Bearer standAloneSecretToken_998877
            OpenAI key: $fakeAiKey
        """.trimIndent()

        val scrubbed = SensitiveDataRedactor.redact(
            input = raw,
            environment = mapOf("OWNER_BOOTSTRAP_SECRET" to fakeBootstrapSecret),
        )

        assertFalse(scrubbed.contains(fakeCloudToken), "Cloud token leaked: $scrubbed")
        assertFalse(scrubbed.contains(fakeCurseForgeBcrypt), "CurseForge bcrypt key leaked: $scrubbed")
        assertFalse(scrubbed.contains(fakeBootstrapSecret), "OWNER_BOOTSTRAP_SECRET leaked: $scrubbed")
        assertFalse(scrubbed.contains("another_bootstrap_val_123"), "bootstrapSecret JSON leaked: $scrubbed")
        assertFalse(scrubbed.contains("standAloneSecretToken_998877"), "Standalone Bearer leaked: $scrubbed")
        assertFalse(scrubbed.contains(fakeAiKey), "AI API key leaked: $scrubbed")
    }
}
