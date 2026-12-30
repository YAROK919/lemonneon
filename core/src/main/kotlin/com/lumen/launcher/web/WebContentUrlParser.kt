package com.lumen.launcher.web

import com.lumen.launcher.mods.ModFileName
import com.lumen.launcher.mods.ModProjectType
import com.lumen.launcher.util.UrlSafety
import java.net.URI

/**
 * Parser for links a user pastes from a browser address bar.
 *
 * Project pages are recognised by host and path; everything else that looks like an HTTP(S) URL
 * is treated as a direct file link so a CDN redirect or a hand-copied download URL still works.
 * Fragments, query strings and trailing slashes are ignored, and URL path segments are decoded
 * before use.
 */
object WebContentUrlParser {

    private val DIRECT_EXTENSIONS = setOf(".jar", ".zip", ".mrpack")

    fun parse(raw: String, allowLoopbackHttp: Boolean = false): WebContentUrl {
        val trimmed = raw.trim().trim('"', '<', '>')
        val uri = runCatching { URI(trimmed) }.getOrNull()
            ?: throw WebInstallException(WebInstallErrorCode.BAD_URL, "Некорректная ссылка.")
        val scheme = uri.scheme?.lowercase()
        val host = uri.host?.lowercase().orEmpty()
        if (host.isEmpty()) {
            throw WebInstallException(WebInstallErrorCode.BAD_URL, "В ссылке нет домена.")
        }
        val loopbackAllowed = allowLoopbackHttp && scheme == "http" && UrlSafety.isLoopbackHost(host)
        if (scheme != "https" && !loopbackAllowed) {
            throw WebInstallException(WebInstallErrorCode.BAD_URL, "Поддерживаются только защищённые ссылки https://.")
        }
        if (!UrlSafety.isTrustedContentUrl(trimmed, allowLoopbackHttp = allowLoopbackHttp)) {
            throw WebInstallException(
                WebInstallErrorCode.BAD_URL,
                "Домен ссылки не входит в доверенный список (Modrinth, CurseForge, Mojang, GitHub Releases).",
            )
        }
        val segments = uri.rawPath.orEmpty().split('/').filter { it.isNotBlank() }
            .map { runCatching { URI(null, null, "/$it", null, null).path.removePrefix("/") }.getOrDefault(it) }
        val fileName = segments.lastOrNull()?.takeIf { it.contains('.') }

        // A file link wins over a project-page path even on modrinth.com or curseforge.com
        // (e.g. a CDN URL ending in .jar), because its extension tells us exactly what to fetch.
        if (fileName != null && hasDirectExtension(fileName)) {
            if (!ModFileName.isValid(fileName)) {
                throw WebInstallException(WebInstallErrorCode.BAD_URL, "Недопустимое имя файла в ссылке.")
            }
            return WebContentUrl.DirectFile(trimmed, fileName)
        }

        val modrinthType = modrinthType(segments)
        if (isModrinthHost(host) && modrinthType != null) {
            val slug = segments.getOrNull(1).orEmpty()
            if (slug.isNotBlank()) {
                return WebContentUrl.ModrinthProject(slug, modrinthType, trimmed)
            }
        }

        val curseForgeType = curseForgeType(segments)
        if (isCurseForgeHost(host) && curseForgeType != null) {
            // [segments] has no leading empty element: `/minecraft/<category>/<slug>`.
            val slug = segments.getOrNull(2).orEmpty()
            if (slug.isNotBlank()) {
                return WebContentUrl.CurseForgeProject(slug, curseForgeType, trimmed)
            }
        }

        throw WebInstallException(
            WebInstallErrorCode.BAD_URL,
            "Ссылка не распознана: ожидалась страница Modrinth/CurseForge или прямой файл .jar/.zip/.mrpack.",
        )
    }

    /** Best-effort basename from a URL path, before any redirect is followed. */
    fun fileNameOf(url: String): String? = runCatching {
        val path = URI(url).path.orEmpty()
        val leaf = path.substringAfterLast('/')
        leaf.takeIf { it.isNotBlank() && it.contains('.') }
    }.getOrNull()

    fun hasDirectExtension(fileName: String): Boolean =
        DIRECT_EXTENSIONS.any { fileName.lowercase().endsWith(it) }

    private fun isModrinthHost(host: String): Boolean =
        host == "modrinth.com" || host.endsWith(".modrinth.com")

    private fun isCurseForgeHost(host: String): Boolean =
        host == "curseforge.com" || host.endsWith(".curseforge.com")

    /** Modrinth: `/mod|shader|resourcepack|datapack|modpack/<slug>` (segments start at 0). */
    private fun modrinthType(segments: List<String>): ModProjectType? = when (segments.getOrNull(0)?.lowercase()) {
        "mod" -> ModProjectType.MOD
        "shader" -> ModProjectType.SHADER
        "resourcepack" -> ModProjectType.RESOURCEPACK
        "datapack" -> ModProjectType.DATAPACK
        "modpack" -> ModProjectType.MOD
        else -> null
    }

    /** CurseForge: `/minecraft/mc-mods|shaders|texture-packs|data-packs|modpacks/<slug-or-id>`. */
    private fun curseForgeType(segments: List<String>): ModProjectType? {
        // [segments] has no leading empty element, so `/minecraft/...` starts at index 0.
        if (segments.getOrNull(0)?.lowercase() != "minecraft") return null
        return when (segments.getOrNull(1)?.lowercase()) {
            "mc-mods" -> ModProjectType.MOD
            "shaders" -> ModProjectType.SHADER
            "texture-packs" -> ModProjectType.RESOURCEPACK
            "data-packs" -> ModProjectType.DATAPACK
            "modpacks" -> ModProjectType.MOD
            else -> null
        }
    }
}
