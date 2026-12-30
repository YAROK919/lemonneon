package com.lumen.launcher.util

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI

/**
 * URL and host validation guards against SSRF, plaintext HTTP downgrades, private-network probing,
 * and dangerous OS URI schemes (such as `file://` or `ms-msdt:`).
 */
object UrlSafety {

    /** Trusted CDN and project hosts for mod/shader/resourcepack/mrpack/Lumen Share downloads. */
    val TRUSTED_CONTENT_DOMAINS: Set<String> = setOf(
        "modrinth.com",
        "cdn.modrinth.com",
        "cdn-raw.modrinth.com",
        "api.modrinth.com",
        "curseforge.com",
        "forgecdn.net",
        "mojang.com",
        "minecraft.net",
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
        "github-releases.githubusercontent.com",
        "raw.githubusercontent.com",
    )

    /** Trusted GitHub hosts for launcher self-updates and checksum manifests. */
    val TRUSTED_GITHUB_UPDATE_DOMAINS: Set<String> = setOf(
        "github.com",
        "api.github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
        "github-releases.githubusercontent.com",
    )

    /** Trusted Mojang and Ely.by hosts for skin/cape textures. */
    val TRUSTED_SKIN_DOMAINS: Set<String> = setOf(
        "textures.minecraft.net",
        "sessionserver.mojang.com",
        "api.minecraftservices.com",
        "ely.by",
        "skinsystem.ely.by",
        "elycdn.com",
    )

    /** Trusted hosts for managed Temurin Java runtime downloads. */
    val TRUSTED_RUNTIME_DOMAINS: Set<String> = setOf(
        "api.adoptium.net",
        "adoptium.net",
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
        "github-releases.githubusercontent.com",
    )

    private val INTEGER_HOST_REGEX = Regex("""^(?:0x[0-9a-fA-F]+|0[0-7]+|\d+)$""")

    /** True when [rawUrl] is an HTTPS URL on [TRUSTED_CONTENT_DOMAINS] and not a private host/IP. */
    fun isTrustedContentUrl(rawUrl: String, allowLoopbackHttp: Boolean = false): Boolean =
        isTrustedUrl(rawUrl, TRUSTED_CONTENT_DOMAINS, allowLoopbackHttp = allowLoopbackHttp)

    /** True when [rawUrl] is an HTTPS URL on [TRUSTED_GITHUB_UPDATE_DOMAINS]. */
    fun isTrustedGitHubUpdateUrl(rawUrl: String, allowLoopbackHttp: Boolean = false): Boolean =
        isTrustedUrl(rawUrl, TRUSTED_GITHUB_UPDATE_DOMAINS, allowLoopbackHttp = allowLoopbackHttp)

    /** True when [rawUrl] is an HTTPS URL on [TRUSTED_SKIN_DOMAINS]. */
    fun isTrustedSkinUrl(rawUrl: String, allowLoopbackHttp: Boolean = false): Boolean =
        isTrustedUrl(rawUrl, TRUSTED_SKIN_DOMAINS, allowLoopbackHttp = allowLoopbackHttp)

    /** True when [rawUrl] is an HTTPS URL on [TRUSTED_RUNTIME_DOMAINS]. */
    fun isTrustedRuntimeUrl(rawUrl: String, allowLoopbackHttp: Boolean = false): Boolean =
        isTrustedUrl(rawUrl, TRUSTED_RUNTIME_DOMAINS, allowLoopbackHttp = allowLoopbackHttp)

    /**
     * True when [rawUrl] is safe to hand to `Desktop.browse(...)`: strictly `https://` or `http://`,
     * with a valid non-empty host, no embedded credentials, and no control characters.
     */
    fun isSafeBrowserUrl(rawUrl: String): Boolean {
        val uri = parseStrictUri(rawUrl) ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        if (scheme != "https" && scheme != "http") return false
        if (uri.rawUserInfo != null) return false
        val host = uri.host?.lowercase()?.trim().orEmpty()
        return host.isNotEmpty()
    }

    /** True when [rawUrl] is a public `https://` URL (no loopback/private IP, no credentials). */
    fun isSafePublicHttpsUrl(rawUrl: String): Boolean {
        val uri = parseStrictUri(rawUrl) ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        if (uri.rawUserInfo != null) return false
        val host = stripBrackets(uri.host?.lowercase()?.trim().orEmpty())
        if (host.isEmpty()) return false
        return !isBlockedHost(host)
    }

    /**
     * Validate [rawUrl] against HTTPS-only transport, non-private host/IP rules, and [allowedDomains].
     *
     * When [allowLoopbackHttp] is true (unit tests with local loopback mock servers), `http://127.0.0.1:...`
     * and `http://localhost:...` are permitted.
     */
    fun isTrustedUrl(
        rawUrl: String,
        allowedDomains: Set<String>,
        allowLoopbackHttp: Boolean = false,
    ): Boolean {
        val uri = parseStrictUri(rawUrl) ?: return false
        if (uri.rawUserInfo != null) return false
        val scheme = uri.scheme?.lowercase() ?: return false
        val rawHost = uri.host?.lowercase()?.trim().orEmpty()
        if (rawHost.isEmpty()) return false
        val host = stripBrackets(rawHost)

        if (allowLoopbackHttp && scheme == "http" && isLoopbackHost(host)) {
            return true
        }
        if (scheme != "https") return false
        if (isBlockedHost(host)) return false
        return matchesDomainAllowlist(host, allowedDomains)
    }

    /** True when [host] is loopback (`localhost`, `127.x.x.x`, `::1`). */
    fun isLoopbackHost(rawHost: String): Boolean {
        val host = stripBrackets(rawHost.trim().lowercase())
        if (host == "localhost" || host.endsWith(".localhost") || host == "::1") return true
        val ipv4 = parseIpv4Bytes(host)
        if (ipv4 != null) return (ipv4[0].toInt() and 0xFF) == 127
        return false
    }

    /**
     * True when [rawHost] is a loopback, link-local, RFC1918 private, CGNAT, multicast, or
     * local-network hostname/IP that external downloads must never contact.
     */
    fun isBlockedHost(rawHost: String): Boolean {
        val host = stripBrackets(rawHost.trim().lowercase().trimEnd('.'))
        if (host.isEmpty()) return true
        if (host.any { it.isWhitespace() || it.code < 0x20 || it == '\u007F' }) return true
        if (host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local") ||
            host.endsWith(".internal") || host == "ip6-localhost" || host == "ip6-loopback"
        ) {
            return true
        }
        // Reject integer/hex/octal obfuscated IPv4 host representations such as 2130706433 or 0x7f000001.
        if (INTEGER_HOST_REGEX.matches(host)) return true

        val ipv4 = parseIpv4Bytes(host)
        if (ipv4 != null) return isBlockedIpv4(ipv4)

        if (':' in host) {
            val addr = runCatching { InetAddress.getByName(host) }.getOrNull() ?: return true
            return isBlockedAddress(addr)
        }
        return false
    }

    /** True when a resolved [InetAddress] points to loopback, link-local, RFC1918, CGNAT, or ULA. */
    fun isBlockedAddress(addr: InetAddress): Boolean {
        if (addr.isAnyLocalAddress || addr.isLoopbackAddress || addr.isLinkLocalAddress ||
            addr.isSiteLocalAddress || addr.isMulticastAddress
        ) {
            return true
        }
        return when (addr) {
            is Inet4Address -> isBlockedIpv4(addr.address)
            is Inet6Address -> {
                val bytes = addr.address
                if (bytes.size != 16) return true
                val first = bytes[0].toInt() and 0xFF
                // Unique local IPv6 (fc00::/7) and link-local (fe80::/10)
                if ((first and 0xFE) == 0xFC) return true
                if (first == 0xFE && ((bytes[1].toInt() and 0xC0) == 0x80)) return true
                // IPv4-mapped IPv6 (::ffff:a.b.c.d)
                val isMapped = (0 until 10).all { bytes[it].toInt() == 0 } &&
                    (bytes[10].toInt() and 0xFF) == 0xFF &&
                    (bytes[11].toInt() and 0xFF) == 0xFF
                if (isMapped) {
                    isBlockedIpv4(byteArrayOf(bytes[12], bytes[13], bytes[14], bytes[15]))
                } else {
                    false
                }
            }
            else -> true
        }
    }

    /** Resolve [host] via DNS and return true if any returned IP falls in a blocked/private range. */
    fun resolvesToBlockedAddress(rawHost: String): Boolean {
        val host = stripBrackets(rawHost.trim().lowercase())
        if (isBlockedHost(host)) return true
        val resolved = runCatching { InetAddress.getAllByName(host) }.getOrNull() ?: return false
        return resolved.any { isBlockedAddress(it) }
    }

    fun matchesDomainAllowlist(host: String, allowedDomains: Set<String>): Boolean {
        val normalized = stripBrackets(host.trim().lowercase().trimEnd('.'))
        if (normalized.isEmpty()) return false
        return allowedDomains.any { allowed ->
            val domain = allowed.lowercase()
            normalized == domain || normalized.endsWith(".$domain")
        }
    }

    private fun parseStrictUri(rawUrl: String): URI? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty() || trimmed.length > 4096) return null
        if (trimmed.any { it.code < 0x20 || it == '\u007F' || it.isWhitespace() }) return null
        return runCatching { URI(trimmed) }.getOrNull()
    }

    private fun stripBrackets(host: String): String =
        if (host.startsWith("[") && host.endsWith("]")) host.substring(1, host.length - 1) else host

    private fun parseIpv4Bytes(host: String): ByteArray? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        val out = ByteArray(4)
        for (i in 0..3) {
            val part = parts[i]
            if (part.isEmpty()) return null
            val parsed = when {
                part.startsWith("0x", ignoreCase = true) -> part.substring(2).toIntOrNull(16)
                part.length > 1 && part.startsWith("0") -> part.toIntOrNull(8)
                else -> part.toIntOrNull(10)
            } ?: return null
            if (parsed !in 0..255) return null
            out[i] = parsed.toByte()
        }
        return out
    }

    private fun isBlockedIpv4(bytes: ByteArray): Boolean {
        if (bytes.size != 4) return true
        val a = bytes[0].toInt() and 0xFF
        val b = bytes[1].toInt() and 0xFF
        return when {
            a == 0 -> true                                // 0.0.0.0/8
            a == 10 -> true                               // 10.0.0.0/8 (RFC 1918)
            a == 100 && b in 64..127 -> true              // 100.64.0.0/10 (CGNAT)
            a == 127 -> true                              // 127.0.0.0/8 (loopback)
            a == 169 && b == 254 -> true                  // 169.254.0.0/16 (link-local / metadata)
            a == 172 && b in 16..31 -> true               // 172.16.0.0/12 (RFC 1918)
            a == 192 && b == 168 -> true                  // 192.168.0.0/16 (RFC 1918)
            a == 192 && b == 0 -> true                    // 192.0.0.0/24 & 192.0.2.0/24
            a >= 224 -> true                              // multicast & reserved
            else -> false
        }
    }
}
