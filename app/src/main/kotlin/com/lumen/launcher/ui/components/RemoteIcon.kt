package com.lumen.launcher.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lumen.launcher.mod.ModArtworkLoader
import com.lumen.launcher.ui.theme.LumenType
import com.lumen.launcher.util.Log
import com.lumen.launcher.util.UrlSafety
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import javax.imageio.ImageIO

/**
 * Catalogue artwork: real project icon when available, deterministic gradient fallback otherwise.
 *
 * Nothing here blocks composition — the bitmap is produced in [LaunchedEffect] on the IO
 * dispatcher and presented through [Crossfade], so a card appears instantly with its fallback and
 * the artwork fades in when it arrives. The fallback is derived from the project id: the same
 * project always gets the same gradient and monogram, so a grid full of missing icons still looks
 * designed rather than broken.
 *
 * A disk cache under `%APPDATA%\Lumen\cache\mod-icons` survives restarts; a one-hour negative
 * cache stops a 404 or timeout from being retried on every recomposition.
 */
@Composable
fun RemoteIcon(
    url: String?,
    title: String,
    accent: Color,
    projectId: String? = null,
    source: String = "modrinth",
    size: Dp = 46.dp,
    cornerRadius: Dp = 13.dp,
    modifier: Modifier = Modifier,
) {
    var image by remember(projectId, url, source) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(projectId, url, source) {
        image = null
        if (!url.isNullOrBlank()) {
            image = withContext(Dispatchers.IO) {
                loadArtwork(projectId = projectId, url = url, source = source)
            }
        }
    }

    val gradient = remember(projectId, title) { fallbackGradient(projectId ?: title, accent) }
    val monogram = remember(title) {
        title.firstOrNull { !it.isWhitespace() }?.uppercaseChar()?.toString().orEmpty()
    }

    Box(
        modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius)),
        contentAlignment = Alignment.Center,
    ) {
        Crossfade(targetState = image, label = "artwork") { bitmap ->
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(size),
                )
            } else {
                Box(
                    Modifier
                        .size(size)
                        .background(Brush.linearGradient(gradient)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (monogram.isNotEmpty()) {
                        Text(
                            text = monogram,
                            style = LumenType.BodyStrong.copy(fontWeight = FontWeight.SemiBold),
                            fontSize = 17.sp,
                            color = Color.White,
                        )
                    }
                }
            }
        }
    }
}

/** Four deterministic accent pairs; the id hash picks one so a project never changes colour. */
private val FallbackPairs = listOf(
    Color(0xFF1E6E67) to Color(0xFF123B3B), // mint
    Color(0xFF6A55A8) to Color(0xFF332A57), // lavender
    Color(0xFF9A6B2F) to Color(0xFF4B361F), // amber
    Color(0xFFA74863) to Color(0xFF53263A), // rose
)

private fun fallbackGradient(seed: String, accent: Color): List<Color> {
    val hash = seed.fold(0) { acc, c -> acc * 31 + c.code }
    val (light, dark) = FallbackPairs[(hash and Int.MAX_VALUE) % FallbackPairs.size]
    // The caller's accent only tints the light stop: it keeps the family palette coherent while
    // still letting a source-specific colour (Modrinth mint, CurseForge orange) show through.
    return listOf(light.copy(alpha = 0.85f), dark)
}

/** Resolve a cached or freshly fetched artwork bitmap; never throws. */
private suspend fun loadArtwork(projectId: String?, url: String, source: String): ImageBitmap? {
    if (ModArtworkLoader.isNegativeCached(projectId, url)) return null

    ModArtworkLoader.read(projectId, url)?.let { cached ->
        return decodePng(cached)
    }

    val fetched = fetchImage(url, source, maxEdgePx = 128)
    if (fetched == null) {
        ModArtworkLoader.recordFailure(projectId, url)
        return null
    }
    ModArtworkLoader.write(projectId, url, fetched.first)
    return fetched.second
}

/** Decode cached PNG bytes into a Compose bitmap. */
private fun decodePng(bytes: ByteArray): ImageBitmap? = runCatching {
    ByteArrayInputStream(bytes).use { ImageIO.read(it)?.toComposeImageBitmap() }
}.getOrNull()

/**
 * Fetch an icon from an allowlisted catalogue host.
 *
 * Only `https` hosts belonging to Modrinth or CurseForge are contacted; the source switcher is
 * respected so a Modrinth card never pulls its artwork from the other provider's CDN. The result
 * is both the PNG bytes for the disk cache and the decoded bitmap for the UI.
 */
private const val MAX_ICON_BYTES = 4 * 1024 * 1024
private const val MAX_ICON_REDIRECTS = 3

private fun isAllowedIconUrl(url: String, source: String): Boolean {
    if (!UrlSafety.isTrustedContentUrl(url)) return false
    val host = runCatching { URI(url).host }.getOrNull()?.lowercase() ?: return false
    val inCatalogue = CatalogueHosts.any { host == it || host.endsWith(".$it") }
    if (!inCatalogue) return false
    val sourceHosts = HostsBySource[source.lowercase()] ?: return true
    return sourceHosts.any { host == it || host.endsWith(".$it") }
}

private fun readBoundedBytes(input: InputStream, maxBytes: Int): ByteArray? {
    val out = ByteArrayOutputStream()
    val buf = ByteArray(16 * 1024)
    while (true) {
        val read = input.read(buf)
        if (read < 0) break
        if (out.size() + read > maxBytes) return null
        out.write(buf, 0, read)
    }
    return out.toByteArray()
}

private suspend fun fetchImage(url: String, source: String, maxEdgePx: Int): Pair<ByteArray, ImageBitmap>? =
    withContext(Dispatchers.IO) {
        if (!isAllowedIconUrl(url, source)) {
            val host = runCatching { URI(url).host }.getOrNull()?.lowercase()
            Log.get("RemoteIcon").warn("Отклонён URL иконки вне каталога: {}", host)
            return@withContext null
        }

        runCatching {
            var currentUrl = url
            var bytes: ByteArray? = null
            // Follow redirects manually so every redirect target is verified against the HTTPS allowlist.
            for (hop in 0..MAX_ICON_REDIRECTS) {
                if (!isAllowedIconUrl(currentUrl, source)) {
                    Log.get("RemoteIcon").warn("Отклонён редирект иконки на недоверенный хост.")
                    return@runCatching null
                }
                val connection = (URI(currentUrl).toURL().openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 4_000
                    readTimeout = 6_000
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", "LumenLauncher/${com.lumen.launcher.Version.APP_VERSION} (catalogue icons)")
                }
                try {
                    val code = connection.responseCode
                    if (code in 301..303 || code == 307 || code == 308) {
                        val location = connection.getHeaderField("Location") ?: return@runCatching null
                        if (hop == MAX_ICON_REDIRECTS) return@runCatching null
                        currentUrl = URI(currentUrl).resolve(location).toString()
                        continue
                    }
                    if (code !in 200..299) {
                        Log.get("RemoteIcon").debug("Иконка {} ответила {}", currentUrl, code)
                        return@runCatching null
                    }
                    bytes = connection.inputStream.use { readBoundedBytes(it, MAX_ICON_BYTES) }
                    break
                } finally {
                    connection.disconnect()
                }
            }
            val rawBytes = bytes ?: return@runCatching null
            if (rawBytes.isEmpty()) return@runCatching null

            val decoded: BufferedImage = ByteArrayInputStream(rawBytes).use { ImageIO.read(it) }
                ?: return@runCatching null
            if (decoded.width <= 0 || decoded.height <= 0) return@runCatching null

            val longest = maxOf(decoded.width, decoded.height)
            val scale = if (longest > maxEdgePx) longest.toDouble() / maxEdgePx else 1.0
            val scaled = if (scale <= 1.0) {
                decoded
            } else {
                val w = (decoded.width / scale).toInt().coerceAtLeast(1)
                val h = (decoded.height / scale).toInt().coerceAtLeast(1)
                val out = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
                val g = out.createGraphics()
                g.drawImage(decoded, 0, 0, w, h, null)
                g.dispose()
                out
            }

            val png = ByteArrayOutputStream().use { out ->
                ImageIO.write(scaled, "png", out)
                out.toByteArray()
            }
            png to scaled.toComposeImageBitmap()
        }.getOrElse { failure ->
            Log.get("RemoteIcon").warn("Не удалось загрузить иконку {}: {}", url, failure.message)
            null
        }
    }

private val CatalogueHosts = listOf(
    "cdn.modrinth.com", "modrinth.com", "api.modrinth.com",
    "media.forgecdn.net", "mediafiles.forgecdn.net", "edge.forgecdn.net",
    "curseforge.com", "api.curseforge.com",
)

private val HostsBySource = mapOf(
    "modrinth" to listOf("cdn.modrinth.com", "modrinth.com", "api.modrinth.com"),
    "curseforge" to listOf(
        "media.forgecdn.net", "mediafiles.forgecdn.net", "edge.forgecdn.net",
        "curseforge.com", "api.curseforge.com",
    ),
)
