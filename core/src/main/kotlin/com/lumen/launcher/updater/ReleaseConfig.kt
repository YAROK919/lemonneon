package com.lumen.launcher.updater

import java.net.URI

/**
 * Central release and feedback endpoint configuration.
 *
 * Keeping the repository slug, issue-tracker URL, and Lumen Cloud URL here lets a fork or beta
 * build override them through JVM system properties or environment variables without touching UI
 * or service code.
 */
object ReleaseConfig {

    /** Default GitHub repository in `OWNER/REPO` format used for GitHub Releases checks. */
    const val DEFAULT_GITHUB_REPO: String = "YAROK919/lemonneon"

    /** Default bug-tracker URL opened by the "Report an issue" button. */
    const val DEFAULT_BUG_TRACKER_URL: String = "https://github.com/YAROK919/lemonneon/issues"

    /** Default deployed Lumen Cloud Worker base URL. */
    const val DEFAULT_CLOUD_URL: String = "https://lumen-cloud.lumenstudio-by.workers.dev"

    /** Default Discord application ID (empty until registered in Discord Developer Portal). */
    const val DEFAULT_DISCORD_CLIENT_ID: String = ""

    /** Beta builds opt into prerelease updates by default; users can toggle this in Settings. */
    const val DEFAULT_INCLUDE_PRERELEASES: Boolean = true

    /** Resolved `OWNER/REPO` slug, normalised so a full GitHub URL or `.git` suffix also works. */
    fun githubRepo(
        property: String? = System.getProperty("lumen.update.repo"),
        env: String? = System.getenv("LUMEN_UPDATE_REPO"),
    ): String {
        val raw = property?.trim()?.takeIf { it.isNotEmpty() }
            ?: env?.trim()?.takeIf { it.isNotEmpty() }
            ?: DEFAULT_GITHUB_REPO
        return normalizeRepoSlug(raw) ?: DEFAULT_GITHUB_REPO
    }

    /** GitHub Releases REST API endpoint returning recent releases (including prereleases). */
    fun releasesApiUrl(repo: String = githubRepo()): String =
        "https://api.github.com/repos/$repo/releases?per_page=20"

    /** Human-readable GitHub Releases page opened when the user chooses manual browser download. */
    fun releasesPageUrl(repo: String = githubRepo()): String =
        "https://github.com/$repo/releases"

    /** Issue tracker or feedback chat URL opened by the "Report an issue" button. */
    fun bugTrackerUrl(
        property: String? = System.getProperty("lumen.bugTrackerUrl"),
        env: String? = System.getenv("LUMEN_BUG_TRACKER_URL"),
        repo: String = githubRepo(),
    ): String {
        val explicit = property?.trim()?.takeIf { it.startsWith("https://", ignoreCase = true) }
            ?: env?.trim()?.takeIf { it.startsWith("https://", ignoreCase = true) }
        if (explicit != null) return explicit
        return if (repo == DEFAULT_GITHUB_REPO) DEFAULT_BUG_TRACKER_URL else "https://github.com/$repo/issues"
    }

    /**
     * Resolved Lumen Cloud base URL, or an empty string when explicitly disabled/invalid.
     *
     * Priority: saved user override -> `-Dlumen.cloud.url` -> `LUMEN_CLOUD_URL` -> [defaultUrl].
     * Setting any explicit override to `"none"`, `"off"`, `"disabled"`, or `"false"` returns `""`
     * so the disconnected state works cleanly without touching code.
     */
    fun cloudUrl(
        storedOverride: String? = null,
        property: String? = System.getProperty("lumen.cloud.url"),
        env: String? = System.getenv("LUMEN_CLOUD_URL"),
        defaultUrl: String = DEFAULT_CLOUD_URL,
    ): String {
        val raw = storedOverride?.trim()?.takeIf { it.isNotEmpty() }
            ?: property?.trim()?.takeIf { it.isNotEmpty() }
            ?: env?.trim()?.takeIf { it.isNotEmpty() }
            ?: defaultUrl
        if (raw.equals("none", ignoreCase = true) ||
            raw.equals("off", ignoreCase = true) ||
            raw.equals("disabled", ignoreCase = true) ||
            raw.equals("false", ignoreCase = true)
        ) {
            return ""
        }
        return normalizeCloudUrl(raw)
    }

    /**
     * Normalize a user- or env-supplied Lumen Cloud URL.
     *
     * Strips accidental surrounding brackets (`[https://...<sub...>]`), trailing slashes, and a
     * trailing `/api` suffix. Only `https://` is accepted for remote hosts; plain `http://` is
     * restricted to loopback addresses for local `wrangler dev` and unit tests.
     */
    fun normalizeCloudUrl(raw: String?): String {
        var cleaned = raw?.trim().orEmpty()
        if (cleaned.isEmpty()) return ""
        cleaned = cleaned.replace("<", "").replace(">", "").trim()
        cleaned = cleaned.trimEnd('/')
        if (cleaned.endsWith("/api", ignoreCase = true)) {
            cleaned = cleaned.dropLast(4).trimEnd('/')
        }
        // Handle markdown/bracketed URLs whether brackets wrap the host or the full URL.
        if (cleaned.startsWith("[") && cleaned.contains("]")) {
            cleaned = cleaned.removePrefix("[").replaceFirst("]", "").trim()
        }
        cleaned = cleaned.trimEnd('/')
        if (cleaned.endsWith("/api", ignoreCase = true)) {
            cleaned = cleaned.dropLast(4).trimEnd('/')
        }
        if (cleaned.isEmpty()) return ""
        val uri = runCatching { URI(cleaned) }.getOrNull() ?: return ""
        val scheme = uri.scheme?.lowercase() ?: return ""
        val host = uri.host?.lowercase() ?: return ""
        val isLoopback = host == "127.0.0.1" || host == "localhost" || host == "::1" || host == "[::1]"
        if (scheme != "https" && !(scheme == "http" && isLoopback)) return ""
        if (uri.rawQuery != null || uri.rawFragment != null) return ""
        return cleaned
    }

    /**
     * Resolve the Discord application ID for Rich Presence, or `""` when unconfigured.
     *
     * Priority: saved Settings override -> `-Dlumen.discord.clientId` -> `LUMEN_DISCORD_CLIENT_ID`
     * -> [defaultId]. Only valid 17–20 digit snowflakes pass.
     */
    fun discordClientId(
        storedOverride: String? = null,
        property: String? = System.getProperty("lumen.discord.clientId"),
        env: String? = System.getenv("LUMEN_DISCORD_CLIENT_ID"),
        defaultId: String = DEFAULT_DISCORD_CLIENT_ID,
    ): String {
        val candidates = listOf(storedOverride, property, env, defaultId)
        return candidates
            .mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }
            .firstOrNull { com.lumen.launcher.rpc.isDiscordApplicationId(it) }
            .orEmpty()
    }

    /** Extract a valid `owner/repo` pair from either a bare slug or a `https://github.com/...` URL. */
    fun normalizeRepoSlug(raw: String): String? {
        var s = raw.trim().removeSuffix("/")
        if (s.endsWith(".git", ignoreCase = true)) s = s.dropLast(4)
        val prefixes = listOf(
            "https://github.com/",
            "http://github.com/",
            "https://api.github.com/repos/",
        )
        for (prefix in prefixes) {
            if (s.startsWith(prefix, ignoreCase = true)) {
                s = s.substring(prefix.length)
                break
            }
        }
        val parts = s.split('/').filter { it.isNotBlank() }
        if (parts.size < 2) return null
        val owner = parts[0]
        val repo = parts[1]
        val valid = { token: String ->
            token.all { it.isLetterOrDigit() || it == '-' || it == '_' || it == '.' }
        }
        return if (valid(owner) && valid(repo)) "$owner/$repo" else null
    }
}
