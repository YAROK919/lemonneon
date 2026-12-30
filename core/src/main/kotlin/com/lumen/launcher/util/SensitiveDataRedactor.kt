package com.lumen.launcher.util

import ch.qos.logback.classic.pattern.MessageConverter
import ch.qos.logback.classic.pattern.ThrowableProxyConverter
import ch.qos.logback.classic.spi.ILoggingEvent
import com.lumen.launcher.mods.BundledCurseForgeKey

/**
 * Automatic scrubber for secrets and Windows PII across logs, crash reports, and support bundles.
 *
 * Every external bug report is shared publicly in Discord or GitHub Issues, so masking runs
 * centrally here instead of relying on individual call sites to remember every header or path.
 */
object SensitiveDataRedactor {

    private val xApiKeyHeader = Regex("""(?i)(\bx-api-key\s*[:=]\s*)([^\s,;'"}\]]+)""")
    private val authHeader =
        Regex("""(?i)(\bauthorization\s*[:=]\s*(?:(?:bearer|basic|token|xbl3\.0)\s+)?)([^\s,;'"}\]]+)""")
    private val standaloneBearer = Regex("""(?i)(\bBearer\s+)([A-Za-z0-9._~+/=-]{8,})""")
    private val xblToken = Regex("""(?i)(XBL3\.0\s+x=)([^;\s'"]+)(;)([^\s,;'"}\]]+)""")
    private val cliAccessToken = Regex("""(?i)(--accessToken\s+)(\S+)""")
    private val sessionToken = Regex("""(?i)(\btoken:)([^:\s'"]+)(:[0-9a-f-]{32,36})""")
    private val cloudSessionToken = Regex("""\blmn_[0-9a-fA-F]{32,}\b""")
    private val curseForgeBcryptKey = Regex("""\$2[aby]\$\d{2}\$[./A-Za-z0-9]{40,}""")
    private val providerApiKey = Regex("""\bsk-[A-Za-z0-9_-]{16,}\b""")
    private val jsonSecretField = Regex(
        """(?i)("(?:access_token|refresh_token|accessToken|refreshToken|identityToken|rpsTicket|api_key|apiKey|x-api-key|password|passwd|secret|client_secret|owner_bootstrap_secret|bootstrapSecret|session_token|cloud_token|ai_api_key)"\s*:\s*")([^"]+)(")""",
    )
    private val kvSecretField = Regex(
        """(?i)(\b(?:access_token|refresh_token|api_key|password|passwd|client_secret|owner_bootstrap_secret|bootstrapSecret|session_token|cloud_token|ai_api_key)\s*[:=]\s*)([^\s&;,'"]+)""",
    )
    private val jwtPattern = Regex("""\beyJ[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}\b""")
    private val windowsUsersPath = Regex("""(?i)([A-Z]:[/\\]Users[/\\])([^/\\\r\n:"*?<>|]+)""")
    private val unixHomePath = Regex("""(/Users/|/home/)([^/\r\n:"*?<>|]+)""")

    /**
     * Scrub API keys, auth headers, tokens, passwords, and local OS usernames from [input].
     *
     * [extraSecrets] allows tests or callers to supply additional secret values to redact
     * without mutating global state.
     */
    fun redact(
        input: String,
        extraSecrets: Collection<String> = emptyList(),
        bundledKey: String = BundledCurseForgeKey.key,
        environment: Map<String, String> = System.getenv(),
        userHome: String? = System.getProperty("user.home"),
    ): String {
        if (input.isEmpty()) return input
        var text = input

        // 1. Exact literal secrets first so keys containing regex characters or short prefixes
        // never leak even when logged outside an HTTP header.
        val literalSecrets = buildList {
            bundledKey.trim().takeIf { it.length >= 6 }?.let(::add)
            listOf(
                "LUMEN_CF_API_KEY",
                "LUMEN_CF_BUNDLED_KEY",
                "CURSEFORGE_API_KEY",
                "LUMEN_CLOUD_TOKEN",
                "OWNER_BOOTSTRAP_SECRET",
                "AI_API_KEY",
            ).forEach { envKey ->
                environment[envKey]?.trim()?.takeIf { it.length >= 6 }?.let(::add)
            }
            extraSecrets.forEach { secret ->
                secret.trim().takeIf { it.length >= 6 }?.let(::add)
            }
        }
        for (secret in literalSecrets) {
            if (text.contains(secret)) {
                text = text.replace(secret, "<REDACTED_SECRET>")
            }
        }

        // 2. Structured HTTP headers, CLI flags, known key prefixes, JSON/query secrets, and JWTs.
        text = xApiKeyHeader.replace(text) { "${it.groupValues[1]}<REDACTED>" }
        text = xblToken.replace(text) { "${it.groupValues[1]}<REDACTED>${it.groupValues[3]}<REDACTED>" }
        text = authHeader.replace(text) { "${it.groupValues[1]}<REDACTED>" }
        text = standaloneBearer.replace(text) { "${it.groupValues[1]}<REDACTED>" }
        text = cliAccessToken.replace(text) { "${it.groupValues[1]}<REDACTED>" }
        text = sessionToken.replace(text) { "${it.groupValues[1]}<REDACTED>${it.groupValues[3]}" }
        text = cloudSessionToken.replace(text, "<REDACTED_TOKEN>")
        text = curseForgeBcryptKey.replace(text, "<REDACTED_API_KEY>")
        text = providerApiKey.replace(text, "<REDACTED_API_KEY>")
        text = jsonSecretField.replace(text) { "${it.groupValues[1]}<REDACTED>${it.groupValues[3]}" }
        text = kvSecretField.replace(text) { "${it.groupValues[1]}<REDACTED>" }
        text = jwtPattern.replace(text, "<REDACTED_JWT>")

        // 3. Exact user.home replacement (handles non-standard profile roots with Cyrillic/spaces).
        val home = userHome?.trim()?.takeIf { it.length >= 4 }
        if (home != null) {
            val normalizedSlash = home.replace('\\', '/')
            val normalizedBack = home.replace('/', '\\')
            val drivePrefix = if (normalizedBack.length >= 2 && normalizedBack[1] == ':') {
                normalizedBack.substring(0, 2)
            } else {
                ""
            }
            val backPlaceholder = if (drivePrefix.isNotEmpty()) "$drivePrefix\\Users\\<USER>" else "<USER_HOME>"
            val slashPlaceholder = if (drivePrefix.isNotEmpty()) "$drivePrefix/Users/<USER>" else "<USER_HOME>"
            text = text.replace(normalizedBack, backPlaceholder, ignoreCase = true)
            text = text.replace(normalizedSlash, slashPlaceholder, ignoreCase = true)
        }

        // 4. Generic Windows and POSIX user profile paths (handles arbitrary usernames / Cyrillic / spaces).
        text = windowsUsersPath.replace(text) { "${it.groupValues[1]}<USER>" }
        text = unixHomePath.replace(text) { "${it.groupValues[1]}<USER>" }

        return text
    }
}

/** Logback `%redactedMsg` converter that scrubs every log line before it hits disk or console. */
class RedactingMessageConverter : MessageConverter() {
    override fun convert(event: ILoggingEvent): String =
        SensitiveDataRedactor.redact(super.convert(event).orEmpty())
}

/** Logback `%redactedEx` converter that scrubs exception messages and stack traces as well. */
class RedactingThrowableProxyConverter : ThrowableProxyConverter() {
    override fun convert(event: ILoggingEvent): String =
        SensitiveDataRedactor.redact(super.convert(event).orEmpty())
}
